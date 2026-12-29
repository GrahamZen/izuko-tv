/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network.schedule

import androidx.datastore.core.DataStore
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import me.him188.ani.app.data.repository.subject.SubjectNsfw
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.app.data.network.mapper.orBangumiPlaceholder
import me.him188.ani.app.domain.foundation.GitHubFileSources
import me.him188.ani.app.domain.foundation.RemoteFetch
import me.him188.ani.app.domain.foundation.RepoFile
import me.him188.ani.app.domain.foundation.RepoFileStamp
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * 时间表的三份数据都在这里, 且**一律先读缓存, 过期了才发请求**:
 *
 * 1. **在播名册**: `next.bgm.tv/p1/calendar` (bangumi 自己的每日放送), 按星期分 7 组.
 *    手写请求而不是走生成代码: 它的响应是 `Map<String, List<...>>`, 生成器对这个形状会产出
 *    不带类型参数的 `List` 而编译不过 (见 `datasource/bangumi/build.gradle.kts` 的 keepPaths).
 * 2. **播出时刻**: bangumi-data 的按月文件里的 `broadcast` (`R/<起始时刻>/P7D`). bangumi 自己
 *    只给日期不给时刻, 而时间表页是按时刻排序并画"现在"这条线的.
 *    按月取: 条目的首播月由它的分集播出日期反推, 不需要把整个 bangumi-data (5.8 MB) 拉下来.
 *    近期开播的月份读过以后, 由 [BroadcastTimesSync][me.him188.ani.app.data.repository.subject.BroadcastTimesSync] 跟着它的更新重读.
 * 3. **分集**: v0 的公开分集接口. 一个条目一次, 之后按 [EPISODES_TTL] 复用.
 */
class BangumiScheduleSource(
    private val client: ScopedHttpClient,
    private val store: DataStore<AnimeScheduleCache>,
    private val clock: () -> Long = { currentTimeMillis() },
) {
    private val logger = logger<BangumiScheduleSource>()
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    /** 读 bangumi-data 的月文件时拿着: 同一个月不同时下两遍, 重读到一半不插进照旧的一版读的月份. 里面会拿 [lock], 不能反过来. */
    private val bangumiDataLock = Mutex()

    /**
     * 在播名册, 星期一到星期日 (1..7).
     */
    suspend fun calendar(): Map<Int, List<ScheduleSubject>> {
        cached { it.calendar.takeIf { c -> c.isNotEmpty() && !it.calendarFetchedAt.isStale(CALENDAR_TTL) } }
            ?.let { return it }

        val fetched = try {
            val body = client.use { get("$NEXT_BASE_URL/p1/calendar").bodyAsText() }
            json.decodeFromString(CalendarResponseSerializer, body)
        } catch (e: Exception) {
            logger.warn(e) { "Failed to fetch bangumi calendar" }
            // 拉不到就用旧的 (哪怕过期), 总比空白强
            return store.data.first().calendar
        }

        val roster = fetched.mapNotNull { (key, items) ->
            val weekday = key.toIntOrNull()?.takeIf { it in 1..7 } ?: return@mapNotNull null
            weekday to items.map { item ->
                SubjectNsfw.record(item.subject.id, item.subject.nsfw)
                ScheduleSubject(
                    id = item.subject.id,
                    name = item.subject.name,
                    nameCn = item.subject.nameCN,
                    imageLarge = item.subject.images?.large.orBangumiPlaceholder(),
                    weekday = weekday,
                )
            }
        }.toMap()
        logger.info { "bgm-direct: schedule 名册回源 -> ${roster.values.sumOf { it.size }} 部" }
        update { it.copy(calendar = roster, calendarFetchedAt = clock()) }
        return roster
    }

    /**
     * 缓存里已有的分集与播出时刻, **不发任何请求**.
     *
     * 时间表进页面时先用它把整屏画出来: 热启动 (一天内来过) 时全部命中, 一个请求都不发.
     */
    suspend fun cachedEpisodesAndRules(subjectIds: Collection<Int>): CachedScheduleData {
        val cache = store.data.first()
        val ids = subjectIds.toSet()
        return CachedScheduleData(
            episodes = ids.mapNotNull { id ->
                cache.episodes[id]?.takeIf { !it.fetchedAt.isStale(EPISODES_TTL) }?.let { id to it.list }
            }.toMap(),
            rules = ids.mapNotNull { id -> cache.broadcastRules[id]?.let { id to it } }.toMap(),
        )
    }

    /**
     * 一批条目的分集. 缓存命中的直接给, 其余**并发**回源 ([FETCH_CONCURRENCY] 条并行, 按 [subjectIds] 的先后排队)
     * 再**一次性**落盘; 中途被取消 (离开了页面) 时, 已经取到的照样落盘.
     *
     * 每一部定下来 (缓存命中、取到、取失败退回旧缓存) 就交给 [onEach], 不等整批: bgm 偶尔有请求挂到超时,
     * 等整批的话, 早就回来的那些也要陪着它等.
     *
     * 一天的名册有十几部, 逐个串行取要十几个来回 (电视上够看见一天一天慢慢填); 而逐个落盘意味着
     * 每取一部就把整份缓存重写一遍 —— 一次冷加载写上百次, 全在 TV 那块慢闪存上.
     *
     * @param onEach 会在多个协程里同时调用
     */
    suspend fun episodesOfMany(
        subjectIds: Collection<Int>,
        onEach: suspend (subjectId: Int, episodes: List<ScheduleEpisode>) -> Unit = { _, _ -> },
    ): Map<Int, List<ScheduleEpisode>> = coroutineScope {
        val cache = store.data.first()
        val result = mutableMapOf<Int, List<ScheduleEpisode>>()
        val missing = mutableListOf<Int>()
        for (id in subjectIds.toSet()) {
            val hit = cache.episodes[id]?.takeIf { !it.fetchedAt.isStale(EPISODES_TTL) }
            if (hit != null) {
                result[id] = hit.list
                onEach(id, hit.list)
            } else {
                missing += id
            }
        }
        if (missing.isEmpty()) return@coroutineScope result

        val semaphore = Semaphore(FETCH_CONCURRENCY)
        val toStore = atomic(emptyMap<Int, CachedEpisodes>())
        try {
            val fetched = missing.map { id ->
                async {
                    val list = semaphore.withPermit { fetchEpisodes(id) }
                    if (list != null) toStore.update { it + (id to CachedEpisodes(list, clock())) }
                    // 取失败的退回旧缓存 (哪怕过期), 总比这一部整天不出现强
                    val settled = list ?: cache.episodes[id]?.list.orEmpty()
                    onEach(id, settled)
                    id to settled
                }
            }.awaitAll()
            result.putAll(fetched)
        } finally {
            val stored = toStore.value
            if (stored.isNotEmpty()) {
                withContext(NonCancellable) {
                    logger.info { "bgm-direct: schedule 分集回源 ${stored.size} 部 (并发 $FETCH_CONCURRENCY)" }
                    update { it.copy(episodes = it.episodes + stored) }
                }
            }
        }
        result
    }

    /** 回源取一个条目的分集; 失败返回 `null` (与"确实没有分集"区分开, 后者是空列表). */
    private suspend fun fetchEpisodes(subjectId: Int): List<ScheduleEpisode>? {
        return try {
            val body = client.use {
                get("$V0_BASE_URL/v0/episodes") {
                    url.parameters.append("subject_id", subjectId.toString())
                    url.parameters.append("type", "0") // 只要正片
                    url.parameters.append("limit", "100")
                }.bodyAsText()
            }
            json.decodeFromString(V0EpisodePage.serializer(), body).data.map {
                ScheduleEpisode(
                    id = it.id,
                    name = it.name,
                    nameCn = it.nameCn,
                    sort = it.sort.toSortString(),
                    ep = it.ep?.toSortString(),
                    airDate = it.airdate,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Failed to fetch episodes of subject $subjectId for schedule" }
            null
        }
    }

    /**
     * 条目的播出周期 (起始时刻 + 间隔). 找不到返回 `null`.
     *
     * [firstAirDate] 是条目第一集的播出日期 (`yyyy-MM-dd`), 用来定位 bangumi-data 的月文件.
     */
    suspend fun recurrenceOf(subjectId: Int, firstAirDate: String?): SubjectRecurrence? =
        broadcastRuleOf(subjectId, firstAirDate)?.toRecurrence()

    suspend fun broadcastRuleOf(subjectId: Int, firstAirDate: String?): BroadcastRule? {
        cached { it.broadcastRules[subjectId] }?.let { return it }
        val month = firstAirDate?.toYearMonthOrNull() ?: return null
        loadBangumiDataMonth(month)
        return store.data.first().broadcastRules[subjectId]
    }

    /**
     * 各配信站点与电视首播差多少 (见 [SiteTimes]); 不在 bangumi-data 里的当没有站点.
     *
     * [firstAirDate] 同 [recurrenceOf].
     */
    suspend fun siteTimesOf(subjectId: Int, firstAirDate: String?): SiteTimes {
        val month = firstAirDate?.toYearMonthOrNull()
        cached { cache -> cache.takeIf { subjectId in it.streamLeads && (month == null || month.key in it.siteMonths) } }?.let { return it.siteTimesOf(subjectId) }
        if (month != null) loadBangumiDataMonth(month)
        return store.data.first().siteTimesOf(subjectId)
    }

    /** 从 bangumi-data 读到的各部的时刻; 内容或它的版本变了就发 (每个收集者先收到存着的那一份). */
    internal val bangumiDataTimes: Flow<BangumiDataTimes>
        get() = store.data.map { BangumiDataTimes(it.broadcastRules, it.streamLeads, it.siteOffsets, it.bangumiData?.commit) }.distinctUntilChanged()

    /** 存着的月份是照 bangumi-data 的哪一版读的; 一个要跟着更新的月份 ([followedMonths]) 都没有时 [BangumiDataHeld.followed] 为 false. */
    internal suspend fun heldBangumiData(): BangumiDataHeld =
        store.data.first().let { BangumiDataHeld(it.bangumiData, followed = followedMonths(it).isNotEmpty()) }

    /** 确认过 bangumi-data 没变: 只更新记录. */
    internal suspend fun confirmBangumiData(stamp: RepoFileStamp) = update { it.copy(bangumiData = stamp) }

    /** bangumi-data 有了新的一版 [stamp]: 要跟着更新的月份全部照它重读, 连同记录一次写下. 有一个月没读到就什么都不写, 返回 false. */
    internal suspend fun rereadBangumiData(stamp: RepoFileStamp): Boolean = bangumiDataLock.withLock {
        val read = followedMonths(store.data.first()).map { fetchBangumiDataMonth(it, stamp)?.value ?: return@withLock false }
        update { cache -> read.fold(cache.copy(bangumiData = stamp)) { updated, month -> updated.with(month) } }
        true
    }

    /**
     * 跟着 bangumi-data 的更新重读的月份: 读过的里近 [BANGUMI_DATA_FOLLOWED] 开播的 (连播两季的也还在里面).
     * 更早的改了也没有要算时刻的集.
     */
    private fun followedMonths(cache: AnimeScheduleCache): List<YearMonth> {
        val since = followedSinceKey()
        return cache.bangumiDataMonths.keys.filter { it >= since }.sorted().mapNotNull { it.toYearMonthOrNull() }
    }

    private fun followedSinceKey(): String =
        Instant.fromEpochMilliseconds(clock() - BANGUMI_DATA_FOLLOWED.inWholeMilliseconds).toLocalDateTime(TimeZone.UTC).let { YearMonth(it.year, it.month.number).key }

    /** 一个月上次没读到: 照的是哪一版、什么时候, [absent] = 那一版里没有这个月 (还没建的下一季). */
    private class MissedMonth(val stamp: RepoFileStamp?, val at: Long, val absent: Boolean)

    /** 没读到的月份. 在 [bangumiDataLock] 里读写. */
    private val missedMonths = HashMap<String, MissedMonth>()

    /**
     * 把 bangumi-data 一个月的文件读进缓存. 月文件不大 (季度首月 ~150 KB, 其余几 KB). 近期开播的月份读过就不在这里再读
     * ([rereadBangumiData] 跟着更新), 更早的 [BANGUMI_DATA_TTL] 以后才再读. 没读到的, 那一版里没有的同一版不再问, 没连上的隔
     * [BANGUMI_DATA_RETRY] 再试 (同一个月的几部一起来查时, 不一部部排着各等一遍超时).
     */
    private suspend fun loadBangumiDataMonth(month: YearMonth): Unit = bangumiDataLock.withLock {
        val key = month.key
        val cache = store.data.first()
        val readAt = cache.bangumiDataMonths[key]
        if (readAt != null && key in cache.siteMonths && (key >= followedSinceKey() || !readAt.isStale(BANGUMI_DATA_TTL))) return
        val stamp = cache.bangumiData
        missedMonths[key]?.let { if (it.stamp == stamp && (it.absent || !it.at.isStale(BANGUMI_DATA_RETRY))) return }

        var absent = false
        val fetched = fetchBangumiDataMonth(month, stamp) { absent = true }
        if (fetched == null) {
            missedMonths[key] = MissedMonth(stamp, clock(), absent)
            return
        }
        update {
            it.with(fetched.value).copy(bangumiData = it.bangumiData ?: RepoFileStamp(source = fetched.source, checkedAt = clock()))
        }
    }

    /** 照 [stamp] 那一版 (没有版本号时照分支) 下一个月的文件. 没下到返回 null, 有入口答了没有这个文件时调 [onAbsent]. */
    private suspend fun fetchBangumiDataMonth(month: YearMonth, stamp: RepoFileStamp?, onAbsent: () -> Unit = {}): RemoteFetch.Fetched<BangumiDataMonth>? {
        val ref = stamp?.commit ?: BANGUMI_DATA.branch
        val urls = GitHubFileSources.urls(BANGUMI_DATA.repository, "${BANGUMI_DATA.path}/${month.path}", ref)
        // jsDelivr 各节点与 raw 依次试 (只认一个节点的话, 它不通时整月的放送时刻都没有)
        return RemoteFetch.first("bangumi-data ${month.key}", urls, { client }) { _, status, body ->
            if (status == HttpStatusCode.NotFound) onAbsent()
            if (!status.isSuccess()) null
            else runCatching { json.decodeFromString(ListSerializer(BangumiDataItem.serializer()), body) }.getOrNull()?.let { monthOf(month.key, it) }
        }
    }

    private fun monthOf(key: String, items: List<BangumiDataItem>): BangumiDataMonth {
        val rules = HashMap<Int, BroadcastRule>()
        val leads = HashMap<Int, Long>()
        val offsets = HashMap<Int, Long>()
        for (item in items) {
            val id = item.sites.firstOrNull { it.site == "bangumi" }?.id?.toIntOrNull() ?: continue
            leads[id] = item.streamLead().inWholeMilliseconds
            item.siteOffset()?.let { offsets[id] = it.inWholeMilliseconds }
            rules[id] = item.broadcast?.toBroadcastRuleOrNull() ?: continue
        }
        logger.info { "Loaded ${rules.size} broadcast rules from bangumi-data $key, ${leads.count { it.value > 0 }} streamed earlier than TV" }
        return BangumiDataMonth(key, rules, leads, offsets)
    }

    private fun AnimeScheduleCache.with(month: BangumiDataMonth) = copy(
        broadcastRules = broadcastRules - month.leads.keys + month.rules,
        streamLeads = streamLeads + month.leads,
        siteOffsets = siteOffsets - month.leads.keys + month.offsets,
        siteMonths = siteMonths + month.key,
        bangumiDataMonths = bangumiDataMonths + (month.key to clock()),
    )

    private suspend fun <T : Any> cached(select: (AnimeScheduleCache) -> T?): T? = select(store.data.first())

    private suspend fun update(block: (AnimeScheduleCache) -> AnimeScheduleCache) {
        lock.withLock { store.updateData { block(it) } }
    }

    private fun Long.isStale(ttl: Duration): Boolean = clock() - this > ttl.inWholeMilliseconds

    companion object {
        private const val NEXT_BASE_URL = "https://next.bgm.tv"
        private const val V0_BASE_URL = "https://api.bgm.tv"

        /** 每日放送变化不快, 但新番开播那天要能当天看到. */
        private val CALENDAR_TTL = 6.hours

        /** 分集列表变化很慢 (补录/改名), 一天一次足够. */
        private val EPISODES_TTL = 1.days

        /** bangumi-data 早就开播的月份基本不动. */
        private val BANGUMI_DATA_TTL = 7.days

        /** 一个月没连上以后, 隔多久再试 */
        private val BANGUMI_DATA_RETRY = 1.minutes

        /** 多久以内开播的月份跟着 bangumi-data 的更新重读 (见 [followedMonths]). */
        internal val BANGUMI_DATA_FOLLOWED = 183.days

        /**
         * 一批分集同时在飞的上限. 往大了调能更快填满一天, 但 bgm 会开始回 429 ——
         * 那比慢更糟 (429 会被当成"这部没有分集"缓存进去).
         */
        private const val FETCH_CONCURRENCY = 6
    }
}

// region 缓存模型

@Serializable
data class AnimeScheduleCache(
    val calendar: Map<Int, List<ScheduleSubject>> = emptyMap(),
    val calendarFetchedAt: Long = 0,
    val episodes: Map<Int, CachedEpisodes> = emptyMap(),
    val broadcastRules: Map<Int, BroadcastRule> = emptyMap(),
    /** bangumi-data 已经读过的月份 -> 读取时间, 键是 `"2026-07"`. */
    val bangumiDataMonths: Map<String, Long> = emptyMap(),
    /** 条目 -> 配信站点比电视首播早多少毫秒 ([BangumiDataItem.streamLead]); 没有更早的站点为 0. */
    val streamLeads: Map<Int, Long> = emptyMap(),
    /** 条目 -> 资源跟着发的站点比电视首播晚多少毫秒 ([BangumiDataItem.siteOffset], 早的是负数); 没有这样的站点的不在里面. */
    val siteOffsets: Map<Int, Long> = emptyMap(),
    /** 已经记了 [streamLeads] 与 [siteOffsets] 的月份. 只有 [bangumiDataMonths] 的月份是早先的版本读的, 没记全, 要再读一次. */
    val siteMonths: Set<String> = emptySet(),
    /** 近期开播的月份是照 bangumi-data 的哪一版读的 (见 [BangumiScheduleSource.rereadBangumiData]); 还没读过为 null. */
    val bangumiData: RepoFileStamp? = null,
) {
    companion object {
        val Empty = AnimeScheduleCache()
    }
}

@Serializable
data class ScheduleSubject(
    val id: Int,
    val name: String,
    val nameCn: String,
    val imageLarge: String,
    /** 1 = 星期一 */
    val weekday: Int,
)

@Serializable
data class ScheduleEpisode(
    val id: Int,
    val name: String,
    val nameCn: String,
    val sort: String,
    val ep: String?,
    /** `yyyy-MM-dd`, 可能是空串 (未定档) */
    val airDate: String,
)

/** @see BangumiScheduleSource.cachedEpisodesAndRules */
class CachedScheduleData(
    val episodes: Map<Int, List<ScheduleEpisode>>,
    val rules: Map<Int, BroadcastRule>,
)

@Serializable
data class CachedEpisodes(
    val list: List<ScheduleEpisode>,
    val fetchedAt: Long,
)

@Serializable
data class BroadcastRule(
    /** ISO 8601 时刻 */
    val startTime: String,
    val intervalDays: Int,
)

internal fun BroadcastRule.toRecurrence() = SubjectRecurrence(
    startTime = Instant.parse(startTime),
    interval = intervalDays.days,
)

/** @see BangumiScheduleSource.bangumiDataTimes */
internal data class BangumiDataTimes(
    val rules: Map<Int, BroadcastRule>,
    val streamLeads: Map<Int, Long>,
    val siteOffsets: Map<Int, Long>,
    /** 照的是哪一版; 新的一版里可能多了原来没有的月份, 所以内容一样也算变了 */
    val commit: String?,
)

/** @see BangumiScheduleSource.heldBangumiData */
internal class BangumiDataHeld(val stamp: RepoFileStamp?, val followed: Boolean)

// endregion

// region 网络 DTO (只声明用得上的字段)

@Serializable
internal class CalendarItem(val subject: CalendarSubject)

@Serializable
internal class CalendarSubject(
    val id: Int,
    val name: String,
    val nameCN: String,
    val images: CalendarImages? = null,
    val nsfw: Boolean = false,
)

@Serializable
internal class CalendarImages(val large: String? = null)

/** 响应是 `{"1": [...], ..., "7": [...]}`, 键是星期几. */
internal val CalendarResponseSerializer = MapSerializer(
    String.serializer(),
    ListSerializer(CalendarItem.serializer()),
)

@Serializable
internal class V0EpisodePage(val data: List<V0Episode> = emptyList())

@Serializable
internal class V0Episode(
    val id: Int,
    val name: String = "",
    @kotlinx.serialization.SerialName("name_cn") val nameCn: String = "",
    /** **数字**不是字符串 (`"sort": 1`), 而且可能是小数 (补录的 5.5 话). */
    val sort: Double = 0.0,
    val ep: Double? = null,
    val airdate: String = "",
)

/** 整数别带 `.0`: 这个串会进 `EpisodeSort`, 也会显示成"第 N 集". */
internal fun Double.toSortString(): String =
    if (this == toLong().toDouble()) toLong().toString() else toString()

@Serializable
internal class BangumiDataItem(
    /** 电视首播时刻 (ISO 8601) */
    val begin: String? = null,
    val broadcast: String? = null,
    val sites: List<BangumiDataSite> = emptyList(),
)

/** @property begin 这个站点开始配信的时刻 (ISO 8601); 资料站、资源站没有 */
@Serializable
internal class BangumiDataSite(val site: String = "", val id: String = "", val begin: String? = null)

// endregion

// region 解析

/** bangumi-data 的仓库 */
internal const val BANGUMI_DATA_REPOSITORY = "bangumi-data/bangumi-data"

/** bangumi-data 放各月文件的文件夹: 问它的版本号, 哪个月改了都算变了 */
internal val BANGUMI_DATA = RepoFile(BANGUMI_DATA_REPOSITORY, "data/items", branch = "master")

private class YearMonth(val year: Int, val month: Int) {
    private val monthText get() = month.toString().padStart(2, '0')

    /** 补了零, 按字面比就是先后 */
    val key get() = "$year-$monthText"

    /** 在 [BANGUMI_DATA] 里的位置 */
    val path get() = "$year/$monthText.json"
}

/** 从 bangumi-data 一个月的文件里读出来的. [leads] 里有这个月的全部作品, 其余两样只有写明了的. */
private class BangumiDataMonth(val key: String, val rules: Map<Int, BroadcastRule>, val leads: Map<Int, Long>, val offsets: Map<Int, Long>)

private fun String.toYearMonthOrNull(): YearMonth? {
    val parts = split('-')
    if (parts.size < 2) return null
    val year = parts[0].toIntOrNull() ?: return null
    val month = parts[1].toIntOrNull() ?: return null
    if (month !in 1..12) return null
    return YearMonth(year, month)
}

/**
 * `R/2026-07-01T13:00:00.000Z/P7D` -> 起始时刻 + 间隔天数.
 *
 * **间隔必须落在 1..60**: bangumi-data 里存在 `P0D` (播出规则不明的条目), 而下游会拿 interval
 * 当除数算"第几集", 0 会直接崩. 解析不出来就当没有这条规则, 让调用方回落.
 */
internal fun String.toBroadcastRuleOrNull(): BroadcastRule? {
    val match = BROADCAST_REGEX.matchEntire(this) ?: return null
    val days = match.groupValues[2].toIntOrNull() ?: return null
    if (days !in 1..60) return null
    return BroadcastRule(startTime = match.groupValues[1], intervalDays = days)
}

private val BROADCAST_REGEX = Regex("""^R/(.+)/P(\d+)D$""")

// endregion
