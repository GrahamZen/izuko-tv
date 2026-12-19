/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.schedule.NEW_EPISODE_BATCH_WINDOW
import me.him188.ani.app.domain.episode.AiringProgress
import me.him188.ani.app.domain.media.cache.location.SelectedCacheLocationState
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.subscription.NewEpisodeMark
import me.him188.ani.app.domain.subscription.schedule.batchFrom
import me.him188.ani.app.domain.subscription.schedule.firstUnwatchedBatch
import me.him188.ani.datasources.api.EpisodeSort
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/*
 * 通知的纯判法: 新剧集通知 (N4) 与已完结通知 (N8, 同一条, [newEpisodeNoticeOf]), 整机挡着下载的那一条 (N6, [devicePauseOf]).
 * 界面那一半 (作品名、读模型、怎么画) 在 ui-tv.
 */

/**
 * 一部作品能看了的一集 (新剧集通知看的): [atMillis] 能看的时刻 (用的那一路上找到的时刻), 当前用户档看过 [watched], 本机确实下好了 [downloaded] (已下载, 或本机有一份下完了; 不看下载开关).
 */
data class WatchableEpisode(val episodeId: Int, val sort: String, val atMillis: Long, val watched: Boolean, val downloaded: Boolean = false)

/**
 * 一部作品的新剧集通知: 这一批里能看而没看的集 [episodes] (分集与集号, 照集的先后), 时间 [atMillis] 是这一批最早那一集能看的时刻 (留着期间不变);
 * [downloaded] = 这几集本机都确实下好了 (不看下载开关; 说明写「第 N 集已下载。」, 不然写「已找到资源」).
 * [finished] = 这一条是已完结通知 (N8, 产品设计 11.2): [episodes] 是此刻没看的全部正片, [atMillis] 是完结 (没追平) 或最后一批能看了 (追平) 的时刻.
 */
data class NewEpisodeNotice(
    val subjectId: Int,
    val episodes: List<Pair<Int, String>>,
    val atMillis: Long,
    val downloaded: Boolean,
    val finished: Boolean = false,
) {
    /** 该为它记下的那一条: 它实际包含的集、它的时间、是不是已完结 (见 [NewEpisodeMark]) */
    val mark: NewEpisodeMark get() = NewEpisodeMark(episodes.map { it.first }, atMillis, finished)
}

/**
 * 一部作品此刻的新剧集通知, 没有为 null:
 * - 留着一条 ([mark]): 照它实际通知过的那几集算, 去掉这个档看过的, 还剩的照旧留着, 时间不变, 不再看能不能看 (打开下载以后在下的、
 *   先行配信还没正式播出的都还是它); 同一批 (同一时刻前后一起播出的) 里后来也能看了、没看的集并进来, 不算新的.
 *   没通知过、还不能看的集不照放送表补进来. 之后的批出了不管 (留着通知的作品不发新的).
 * - 没有留着的 (或通知过的那几集都看完了): 能看而没看的都是该盯的新剧集 ([tracked]: 最早没看的那一批里订上那天起播出的; 没追平时为空) 时发一条;
 *   没追平、还没有能看的不发.
 * 一部作品至多一条. 完结了的 ([finishedAtMillis] 不为 null; 产品设计 11.2) 换成已完结通知, 包含此刻没看的全部正片:
 * - 留着一条已完结通知: 照它, 时间不变, 正片都看完才没有 (之后最后一集能看了、下好了都不另发);
 * - 没追平 (最早没看的那一批不是最后一批): 当场发, 时间是 [finishedAtMillis]; 留着的新剧集通知 (前面那一批的) 换成它;
 * - 追平了: 照上面新剧集通知的判法等最后一批能看, 那一条包含最后一集时换成已完结通知, 时间照它.
 *
 * @param progress 这一部的放送进度 (本地条目读出来的)
 * @param watchables 能看了的集 (用的那一路上找到了的, 见 [WatchableEpisode])
 * @param sortText 集号怎么写 (留着的那一批里此刻不能看的集照它写, 同 [WatchableEpisode.sort])
 * @param finishedAtMillis 这部作品照已完结通知算完结了的时刻 (最后一集正片播出; 完结以前订上的、这个进程里对过进度的才给), 不算为 null
 * @param everyEpisode 每集播出就提醒 (「播出后」通知的不下载作品、基础订阅, 产品设计 11.1a): 新剧集通知换成 [everyEpisodeNoticeOf] 的判法 (不要求追平),
 *   [tracked] 是最近播出的那一批与下一批; 已完结通知照旧
 */
fun newEpisodeNoticeOf(
    subjectId: Int,
    progress: AiringProgress,
    watchables: List<WatchableEpisode>,
    tracked: Set<Int>,
    mark: NewEpisodeMark?,
    sortText: (EpisodeSort) -> String = { it.toString() },
    finishedAtMillis: Long? = null,
    everyEpisode: Boolean = false,
): NewEpisodeNotice? {
    // 已完结通知: 此刻没看的全部正片 (都看完了没有)
    fun finishedNotice(atMillis: Long): NewEpisodeNotice? {
        val sorts = watchables.associate { it.episodeId to it.sort }
        val unwatched = progress.mains.drop(progress.watchedIndex + 1).map { main ->
            val id = main.episodeInfo.episodeId
            id to (sorts[id] ?: sortText(main.episodeInfo.sort))
        }
        return if (unwatched.isEmpty()) null else NewEpisodeNotice(subjectId, unwatched, atMillis, downloaded = false, finished = true)
    }
    if (mark?.finished == true) return finishedNotice(mark.atMillis)
    val regular = if (everyEpisode) everyEpisodeNoticeOf(subjectId, watchables, tracked, mark) else regularNoticeOf(subjectId, progress, watchables, tracked, mark, sortText)
    if (finishedAtMillis == null) return regular
    val batch = progress.firstUnwatchedBatch()
    if (batch.isEmpty() || progress.mains.lastIndex !in batch) return finishedNotice(finishedAtMillis)
    // 追平了: 最后一批能看了 (新剧集通知那一条包含最后一集) 才换成已完结通知
    val last = progress.mains.last().episodeInfo.episodeId
    return if (regular != null && regular.episodes.any { it.first == last }) finishedNotice(regular.atMillis) else regular
}

/**
 * 每集播出就提醒 (产品设计 11.1a「通知」) 的新剧集通知: 能看了的、该盯的集 ([tracked]: 最近播出的那一批与下一批里订上那天起播出的) 里, 最晚能看的那一集
 * 与它之前 [NEW_EPISODE_BATCH_WINDOW] 以内能看的算这一批, 这一批里没看的发一条, 不要求追平.
 * - 留着的那一条 ([mark]) 是这一批的 (记着的集里有这一批的): 照这一批此刻没看的, 时间不变 (同一批后来能看的并进来); 都看过了没有;
 * - 留着的是更早那一批的: 换成这一批的 (时间是这一批最早那一集能看的时刻), 旧的那条不留;
 * - 这一批都看过了 (别处先看了) 不发; 隔了几批才算: 只有最晚的那一批;
 * - 该盯的集里还没有能看的 (这个进程里还没对过进度时不交 [tracked]; 下一批刚首发、资源大概还没出): 留着的那一条照旧.
 */
private fun everyEpisodeNoticeOf(
    subjectId: Int,
    watchables: List<WatchableEpisode>,
    tracked: Set<Int>,
    mark: NewEpisodeMark?,
): NewEpisodeNotice? {
    val fresh = watchables.filter { it.episodeId in tracked }.ifEmpty { watchables.filter { it.episodeId in mark?.episodeIds.orEmpty() } }
    if (fresh.isEmpty()) return null
    val latest = fresh.maxOf { it.atMillis }
    val batch = fresh.filter { latest - it.atMillis < NEW_EPISODE_BATCH_WINDOW.inWholeMilliseconds }
    val unwatched = batch.filter { !it.watched }
    if (unwatched.isEmpty()) return null
    val sameBatch = mark != null && mark.episodeIds.any { id -> batch.any { it.episodeId == id } }
    val atMillis = if (sameBatch) checkNotNull(mark).atMillis else unwatched.minOf { it.atMillis }
    return NewEpisodeNotice(subjectId, unwatched.map { it.episodeId to it.sort }, atMillis, downloaded = unwatched.all { it.downloaded })
}

/** 新剧集通知 (N4) 本身的判法, 见 [newEpisodeNoticeOf] */
private fun regularNoticeOf(
    subjectId: Int,
    progress: AiringProgress,
    watchables: List<WatchableEpisode>,
    tracked: Set<Int>,
    mark: NewEpisodeMark?,
    sortText: (EpisodeSort) -> String,
): NewEpisodeNotice? {
    val indexOf = progress.mains.withIndex().associate { (index, main) -> main.episodeInfo.episodeId to index }
    fun notice(list: List<WatchableEpisode>, atMillis: Long) =
        NewEpisodeNotice(subjectId, list.map { it.episodeId to it.sort }, atMillis, downloaded = list.all { it.downloaded })
    // 留着的那一条: 照它通知过的那几集, 去掉看过的; 同一批里后来能看了的并进来; 时间不变
    val notified = mark?.episodeIds.orEmpty()
    if (mark != null && notified.isNotEmpty()) {
        val byId = watchables.associateBy { it.episodeId }
        val infoOf = progress.mains.associate { it.episodeInfo.episodeId to it.episodeInfo }
        fun seen(episodeId: Int): Boolean = byId[episodeId]?.watched ?: (indexOf[episodeId]?.let { it <= progress.watchedIndex } == true)
        val kept = notified.filterNot(::seen).map { id ->
            byId[id] ?: WatchableEpisode(id, infoOf[id]?.sort?.let(sortText).orEmpty(), mark.atMillis, watched = false)
        }
        val batch = notified.mapNotNull { indexOf[it] }.minOrNull()?.let(progress::batchFrom) ?: IntRange.EMPTY
        val joined = watchables.filter { !it.watched && it.episodeId !in notified && indexOf[it.episodeId]?.let { index -> index in batch } == true }
        val standing = (kept + joined).sortedBy { indexOf[it.episodeId] ?: Int.MAX_VALUE }
        if (standing.isNotEmpty()) return notice(standing, mark.atMillis)
    }
    val unwatched = watchables.filter { !it.watched }
    if (unwatched.isEmpty()) return null
    val batch = progress.firstUnwatchedBatch()
    if (unwatched.any { it.episodeId !in tracked || indexOf[it.episodeId] !in batch }) return null
    return notice(unwatched, unwatched.minOf { it.atMillis })
}

/**
 * 照此刻的通知 [notices] (作品 → 通知) 该改的记录 (作品 → 新的那一条, null = 清掉): 新发的记下; 留着的那一条包含的集变了 (同一批里并进来的、
 * 看过去掉的) 照它改, 时间不变; 通知过的都看完了的清掉. 没变的不在里面.
 * [stored] 是此刻记着的 (在盯新剧集、本地条目读得出来的作品才在里面; 读不出来的不动, 不知道看没看完).
 */
fun newEpisodeMarkChanges(stored: Map<Int, NewEpisodeMark?>, notices: Map<Int, NewEpisodeNotice>): Map<Int, NewEpisodeMark?> = buildMap {
    for ((subjectId, current) in stored) {
        val wanted = notices[subjectId]?.mark
        if (wanted != current) put(subjectId, wanted)
    }
}

/** 整机为什么挡着订阅的下载 (不属于哪一部订阅, 不是资源的错); 按声明顺序, 同时有几样时说前面那个 */
enum class DevicePause {
    /** 「缓存位置」选的盘没接上 */
    STORAGE_MISSING,

    /** 「缓存位置」选的盘接着, 但放不了新缓存 */
    STORAGE_UNUSABLE,

    /** 放缓存的盘剩余空间不够 */
    LOW_SPACE,

    /** BT 服务连不上 */
    BT_SERVICE,

    /** 网盘没登录或登录已失效 */
    DRIVE_LOGIN,

    /** 网盘空间不够 */
    DRIVE_SPACE,

    /** 数据源都查不成 (报错、被拦), 不是没有资源 */
    UNREACHABLE,
}

/** BT 服务连着这么久连不上才说 (偶尔一次不算) */
val DEVICE_PAUSE_BT_AFTER: Duration = 30.minutes

/** 连着这么久没有一个源答上来才说「数据源都连不上」 */
val DEVICE_PAUSE_UNREACHABLE_AFTER: Duration = 1.hours

/**
 * 下载此刻被设备、账号或网络的事挡着的原因 (整机一个原因一条, 解决了就没了); 没有为 null. 只在有订阅真的被它挡着 ([held]) 时才算.
 * - 缓存位置用不了: 照此刻的盘 ([location]) 判, 盘一接上当场就不算; 盘看着能用而下载监督报放不了 ([DeviceHold.STORAGE]) 的算放不了新缓存;
 * - 空间不够、BT 服务连不上、网盘的事: 照下载监督的设备挡 ([deviceHold], 从 [holdSinceMillis] 起); BT 服务连着 [DEVICE_PAUSE_BT_AFTER] 才算;
 * - 数据源都查不成: 从 [unreachableSinceMillis] 起连着 [DEVICE_PAUSE_UNREACHABLE_AFTER] 没有一个源答上来 (答上来过为 0).
 */
fun devicePauseOf(
    location: SelectedCacheLocationState,
    deviceHold: DeviceHold?,
    holdSinceMillis: Long,
    unreachableSinceMillis: Long,
    nowMillis: Long,
    held: (DevicePause) -> Boolean,
): DevicePause? {
    val storage = when (location) {
        SelectedCacheLocationState.READY -> null
        SelectedCacheLocationState.NOT_CONNECTED -> DevicePause.STORAGE_MISSING
        SelectedCacheLocationState.UNUSABLE -> DevicePause.STORAGE_UNUSABLE
    }
    if (storage != null && held(storage)) return storage
    val fromHold = when (deviceHold) {
        DeviceHold.STORAGE -> DevicePause.STORAGE_UNUSABLE
        DeviceHold.LOW_SPACE -> DevicePause.LOW_SPACE
        DeviceHold.BT_SERVICE -> DevicePause.BT_SERVICE.takeIf { nowMillis - holdSinceMillis >= DEVICE_PAUSE_BT_AFTER.inWholeMilliseconds }
        DeviceHold.DRIVE_LOGIN -> DevicePause.DRIVE_LOGIN
        DeviceHold.DRIVE_SPACE -> DevicePause.DRIVE_SPACE
        null -> null
    }
    if (fromHold != null && held(fromHold)) return fromHold
    if (unreachableSinceMillis > 0 && nowMillis - unreachableSinceMillis >= DEVICE_PAUSE_UNREACHABLE_AFTER.inWholeMilliseconds && held(DevicePause.UNREACHABLE)) {
        return DevicePause.UNREACHABLE
    }
    return null
}
