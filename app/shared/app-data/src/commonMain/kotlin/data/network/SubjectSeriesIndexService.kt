/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.AtomicInt
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import me.him188.ani.utils.platform.currentTimeMillis
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.models.subject.SplitSeason
import me.him188.ani.app.data.models.subject.SplitSeasonDetector
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.app.data.network.mapper.orBangumiPlaceholder
import me.him188.ani.app.data.persistent.database.dao.SubjectRelations
import me.him188.ani.app.data.repository.RepositoryException
import me.him188.ani.app.domain.mediasource.search.AnimeNameIndex
import me.him188.ani.app.domain.mediasource.search.ParallelMainWorks
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.source.MediaFetchHostWork
import me.him188.ani.datasources.bangumi.next.apis.SubjectBangumiNextApi
import me.him188.ani.datasources.bangumi.next.models.BangumiNextSlimSubject
import me.him188.ani.datasources.bangumi.next.models.BangumiNextSubject
import me.him188.ani.datasources.bangumi.next.models.BangumiNextSubjectType
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.ktor.ApiInvoker
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.coroutines.CoroutineContext

/**
 * 一个条目的**系列**索引: 同一条主线上的全部条目, 以及它之后的续作.
 *
 * 用途见 #1324「查询第一季时自动排除第二季的资源」, 以及 TMDB 匹配时找系列主条目名.
 */
data class SubjectRelationIndex(
    /** 主线上的全部条目 (前传…自己…续集), 按时间先后 */
    val seriesMainSubjectIds: List<Int>,
    /** [seriesMainSubjectIds] 里每个条目的原名与中文名 (各算一个) */
    val seriesMainSubjectNames: List<String>,
    /**
     * 可以当作「系列主条目名」去 TMDB 搜的候选, 最可能的在最前 (原名与中文名各算一个).
     * 一个候选都没有时调用方回落到自己逐跳找 —— **宁可没有, 也不能给错的**.
     *
     * 三类候选, 都是锚点测试 (`ANI_TMDB_E2E=1`) 逼出来的, 改这里必须重跑:
     * 1. **祖先** (前传链). 系列主条目按定义往前找.
     * 2. **名字被自己包含的续集**. 前导篇/序章的本传恰恰是它的续集 ——
     *    `ef - a tale of memories. ~prologue~` 的本传是 `ef - a tale of memories.`,
     *    `THE IDOLM@STER Prologue SideM` 的是 `偶像大师 SideM`. 排掉它们这些条目一张图都没有.
     *
     * **兄弟续集不算**. 1600「BLEACH」是系列起点, 没有前传只有续集「千年血战篇」, 把续集当母条目
     * 会让它去搜续集、hero 与单集背景全变成续集的图. 同理 299802「総集編」的兄弟是另一部総集編.
     *
     * **「主线故事」出边也不算**, 尽管它确实指向本篇. 番外/特辑 (高达 FRAG.、艾伦特辑、
     * 哆啦A梦短片) 要走下游那条 bangumi 逐跳回溯: 那条路除了名字还会判出"这是衍生作"
     * (`BgmLineage.isDerivative`), 而这里给不出这个判断. 从索引提前给名字会把它们截走, 图就错了.
     */
    val seriesRootNames: List<String>,
    /** 自己之后的续作 (传递闭包) */
    val sequelSubjects: List<Int>,
    val sequelSubjectNames: List<String>,
    /** [seriesMainSubjectIds] 里能找到的条目节点 (自己的节点来自邻居的关系列表, 孤立条目没有). 识别拆分季用, 见 [splitSeasonOf]. */
    val seriesMainNodes: List<SeriesNode> = emptyList(),
    /** 本条目接在后面编号的本篇, 见 [findHostWork] */
    val hostWork: MediaFetchHostWork? = null,
    /** 与本条目同时播出的本篇的名字, 见 [ParallelMainWorks] */
    val parallelMainWorkNames: List<String> = emptyList(),
) {
    companion object {
        val Empty = SubjectRelationIndex(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
}

/** 存进条目的样子 ([SubjectCollectionInfo.relations], 算 [SubjectSeriesInfo] 用). */
fun SubjectRelationIndex.toSubjectRelations(): SubjectRelations = SubjectRelations(
    seriesMainSubjectIds = seriesMainSubjectIds,
    seriesMainSubjectNames = seriesMainSubjectNames,
    sequelSubjects = sequelSubjects,
    sequelSubjectNames = sequelSubjectNames,
)

/** 系列关系图里的一个条目, 即 `/p1/subjects/{id}/relations` 列出的精简条目. */
data class SeriesNode(
    val id: Int,
    val name: String,
    val nameCn: String,
    val imageLarge: String,
    /** bangumi 官方标签: 形态 (TV / WEB / 剧场版 / OVA…)、地区等. */
    val metaTags: List<String>,
    val nsfw: Boolean,
    /** 首播日期, 取自精简条目的 `info` 串 (`26话 / 2004年7月4日 / …`); 没写时为 [PackedDate.Invalid]. */
    val airDate: PackedDate,
    /** 集数, 同样取自 `info` 串; 没写时为 `null`. */
    val episodes: Int?,
    /** 本篇第一集的 sort, 只有系列关系图有; 不知道时为 `null`. 识别拆分季用, 见 [SplitSeasonDetector]. */
    val firstSort: Int? = null,
    /** 本篇中间的特别篇数, 见 [SplitSeason.Part.inlineSpecialCount]. */
    val inlineSpecialCount: Int = 0,
)

/** [SubjectSeriesIndexService.prequelChain] 的结果. */
class PrequelChain(
    /**
     * 起点条目自己. `/relations` 不含条目自己, 这份取自它前传的续集列表, 所以没有前传 (或关系只登了单向)
     * 时为 `null`.
     */
    val self: SeriesNode?,
    /** 一路经过的前传, 近的在前. */
    val prequels: List<SeriesNode>,
)

/**
 * 系列索引的客户端实现, 取代 Ani 服务端算好的那份 (`/v1/subject-relations/{id}`).
 *
 * bangumi 没有等价物, 只能顺着 `/p1/subjects/{id}/relations` 的**前传 (2) / 续集 (3)** 出边
 * 自己走一遍传递闭包. 对照 302286 (死神 千年血战篇), 走出来的结果与 Ani 那份逐条一致:
 * 主线 `[1600, 302286, 412916, 457326, 530725]`, 续作 `[412916, 457326, 530725]`.
 *
 * 每个节点的邻居先查系列关系图 ([graph], 见 [SeriesGraphTableRepository]): 表覆盖到的条目在本地走, 不发请求;
 * 比表新的条目才**每个节点一个请求** (上面那个例子 5 个). 结果按 subjectId 缓存在内存里 ——
 * 详情页与 TMDB 匹配会对同一个条目反复问.
 *
 * 每个节点的邻居另有一层缓存, 给 [prequelChain] (推荐把续作换成最早一季) 与 BFS 共用:
 * 两边走到同一个条目只发一次请求.
 */
class SubjectSeriesIndexService(
    private val bangumiSubjectApi: ApiInvoker<SubjectBangumiNextApi>,
    /**
     * BFS 的归属作用域: **不能挂在调用方协程上**.
     *
     * 这条 BFS 是直连之后新增的开销 (Ani 把 `seriesMainSubjectIds` 随条目一起下发, 零请求),
     * 长系列最多走 [MAX_NODES] 跳、每跳一个 `/p1/subjects/{id}/relations`. 而调用它的两条路
     * (详情页关联数据 / TMDB 匹配的 root 档) 都活在 `collectLatest` 底下 —— 焦点一挪就取消,
     * 十几个请求全废且什么都没缓存, 下次进来从零再来一遍. Re:Zero 家族 19 个节点, 正是重灾区.
     *
     * 同时补上**在途去重**: 原先并发问同一个条目会各跑一遍完整 BFS.
     */
    scope: CoroutineScope,
    private val ioDispatcher: CoroutineContext = Dispatchers.IO_,
    /** 系列关系图; 返回 null (没有表) 时全部现场取. */
    private val graph: (suspend () -> SeriesGraphTable?)? = null,
) {
    private val scope = scope
    private val logger = logger<SubjectSeriesIndexService>()
    private val cacheLock = Mutex()
    private val cache = LinkedHashMap<Int, SubjectRelationIndex>()

    /**
     * 上一次为某条目算索引的开销 (请求数 + 耗时), 只给日志用 (见 `TmdbImageService` 的背景图那行).
     *
     * 这条 BFS 是直连之后新增的: Ani 把 `seriesMainSubjectIds` 随条目一起下发, 零请求;
     * 现在长系列最多要走 [MAX_NODES] 跳, 每跳一个 `/p1/subjects/{id}/relations`。
     * 命中内存缓存时不记 (那次没有开销).
     */
    class ComputeStats(val requests: Int, val millis: Long)

    private val statsLock = SynchronizedObject()
    private val stats = LinkedHashMap<Int, ComputeStats>()

    fun lastStatsOf(subjectId: Int): ComputeStats? = synchronized(statsLock) { stats[subjectId] }

    /** subjectId -> 在途的 BFS. 与 [cache] 共用 [cacheLock], 临界区里不含挂起工作. */
    private val inFlight = mutableMapOf<Int, Deferred<SubjectRelationIndex>>()

    /** 每个条目的前传/续集邻居 (一个条目一个请求), 见 [edgesOf]. */
    private val edgesLock = Mutex()
    private val edgesCache = LinkedHashMap<Int, SeriesEdges>()
    private val edgesInFlight = mutableMapOf<Int, Deferred<SeriesEdges>>()

    suspend fun getSubjectRelationIndex(subjectId: Int): SubjectRelationIndex {
        cacheLock.withLock { cache[subjectId] }?.let { return it }
        var created: Deferred<SubjectRelationIndex>? = null
        val task = cacheLock.withLock {
            // 二次查: 等锁期间前一个任务可能已经算完写进缓存了
            cache[subjectId]?.let { return it }
            inFlight[subjectId] ?: newComputeTask(subjectId).also {
                inFlight[subjectId] = it
                created = it
            }
        }
        // LAZY + 出锁再 start: 任务的 finally 要拿同一把锁摘除自己
        created?.start()
        // 调用者被取消只取消这个 await, BFS 照跑完并落进缓存
        return task.await()
    }

    private fun newComputeTask(subjectId: Int): Deferred<SubjectRelationIndex> =
        scope.async(ioDispatcher, start = CoroutineStart.LAZY) {
            try {
                val startMillis = currentTimeMillis()
                val requestCount = atomic(0)
                val computed = try {
                    compute(subjectId, requestCount)
                } catch (e: Exception) {
                    throw RepositoryException.wrapOrThrowCancellation(e)
                }
                synchronized(statsLock) {
                    stats[subjectId] = ComputeStats(requestCount.value, currentTimeMillis() - startMillis)
                    while (stats.size > CACHE_SIZE) stats.remove(stats.keys.first())
                }
                logger.info {
                    "bgm-direct: seriesIndex subject=$subjectId -> main=${computed.seriesMainSubjectIds} " +
                            "sequels=${computed.sequelSubjects} rootNames=${computed.seriesRootNames.take(2)}" +
                            (computed.hostWork?.let { " host=${it.names.take(2)} (${it.episodeCount} episodes)" } ?: "")
                }
                cacheLock.withLock {
                    cache[subjectId] = computed
                    while (cache.size > CACHE_SIZE) cache.remove(cache.keys.first())
                }
                computed
            } finally {
                cacheLock.withLock { inFlight.remove(subjectId) }
            }
        }

    /**
     * 顺着「前传」一路往前走, 最多 [maxHops] 跳 (走法见 [walkPrequelChain]). 只走前传这一个方向: 找「最早的一季」
     * 用不着续集那一半, 请求数约是 [getSubjectRelationIndex] 的一半.
     *
     * @param fetched 真正发出去的请求数往这里加 (命中缓存的不算), 给调用方记账
     */
    suspend fun prequelChain(
        subjectId: Int,
        maxHops: Int,
        fetched: AtomicInt? = null,
        prefer: (SeriesNode) -> Boolean = { true },
    ): PrequelChain = walkPrequelChain(subjectId, maxHops, prefer) { edgesOf(it, fetched) }

    /**
     * 一个条目的前传/续集邻居: 按 subjectId 缓存, 并发问同一个条目只发一次请求.
     *
     * 请求归 [scope] 而不是调用方, 理由同 BFS: 调用方走开时请求照样跑完并落进缓存.
     *
     * @param fetched 这次调用真的发了请求时 +1 (命中缓存或合流到在途请求都不算), 给日志记账用
     */
    private suspend fun edgesOf(subjectId: Int, fetched: AtomicInt? = null): SeriesEdges {
        graph?.invoke()?.edgesOf(subjectId)?.let { return it }
        edgesLock.withLock { edgesCache[subjectId] }?.let { return it }
        var created: Deferred<SeriesEdges>? = null
        val task = edgesLock.withLock {
            edgesCache[subjectId]?.let { return it }
            edgesInFlight[subjectId] ?: newEdgesTask(subjectId).also {
                edgesInFlight[subjectId] = it
                created = it
            }
        }
        created?.let {
            fetched?.incrementAndGet()
            it.start()
        }
        return task.await()
    }

    private fun newEdgesTask(subjectId: Int): Deferred<SeriesEdges> =
        scope.async(ioDispatcher, start = CoroutineStart.LAZY) {
            try {
                val edges = try {
                    fetchEdges(subjectId)
                } catch (e: Exception) {
                    throw RepositoryException.wrapOrThrowCancellation(e)
                }
                edgesLock.withLock {
                    edgesCache[subjectId] = edges
                    while (edgesCache.size > EDGES_CACHE_SIZE) edgesCache.remove(edgesCache.keys.first())
                }
                edges
            } finally {
                edgesLock.withLock { edgesInFlight.remove(subjectId) }
            }
        }

    /** 每个条目那一页关联 (见 [relatedNodesOf]), 按 subjectId 缓存 */
    private val relatedLock = Mutex()
    private val relatedCache = LinkedHashMap<Int, List<Pair<Int, SeriesNode>>>()

    /**
     * 一个条目那一页关联里的动画: 关系 id 与精简条目, 照接口的顺序 (同 [fetchEdges] 取的那一页, 不止前传 / 续集). 「同系列作品」从主线每一部往外走一层用
     * (见 `seriesWorksFlow`). 按 subjectId 缓存在内存里: 订阅详情里左右换番, 同一个系列的几部常问到同样的条目.
     */
    suspend fun relatedNodesOf(subjectId: Int): List<Pair<Int, SeriesNode>> {
        relatedLock.withLock { relatedCache[subjectId] }?.let { return it }
        val fetched = withContext(ioDispatcher) {
            try {
                bangumiSubjectApi {
                    getSubjectRelations(
                        subjectID = subjectId,
                        type = BangumiNextSubjectType.Anime,
                        limit = SERIES_RELATIONS_PAGE_SIZE,
                    ).body().data.map { it.relation.id to it.subject.toSeriesNode() }
                }
            } catch (e: Exception) {
                throw RepositoryException.wrapOrThrowCancellation(e)
            }
        }
        relatedLock.withLock {
            relatedCache[subjectId] = fetched
            while (relatedCache.size > EDGES_CACHE_SIZE) relatedCache.remove(relatedCache.keys.first())
        }
        return fetched
    }

    /**
     * TMDB 匹配找系列主条目名的候选, 同 [SubjectRelationIndex.seriesRootNames], 只走用得上的那部分:
     * 祖先沿前传走完; 本传只看自己的**直接**续集 (前导篇的本传就是它的直接续集), 自己那一页关系里就有, 续集方向不再往下走.
     * 自己的名字 [selfNames] 由调用方给: 没有前传的条目, 名字只出现在续集的关系里, 不必为它再取一次.
     */
    suspend fun seriesRootNames(subjectId: Int, selfNames: List<String>): List<String> {
        val startMillis = currentTimeMillis()
        val requestCount = atomic(0)
        val edges = HashMap<Int, SeriesEdges>()
        suspend fun edgesOfNode(id: Int): SeriesEdges = edges.getOrPut(id) { edgesOf(id, requestCount) }

        val ancestors = closure(subjectId, ::edgesOfNode) { it.prequels }.toList().reversed()
        val normalizedSelf = selfNames.map { it.normalizeForNameMatch() }.filter { it.isNotEmpty() }
        val parentWorks = edgesOfNode(subjectId).sequels.filter { isParentWork(namesOf(it), normalizedSelf) }
        synchronized(statsLock) {
            stats[subjectId] = ComputeStats(requestCount.value, currentTimeMillis() - startMillis)
            while (stats.size > CACHE_SIZE) stats.remove(stats.keys.first())
        }
        return ancestors.flatMap { namesOf(it, edges) } + parentWorks.flatMap { namesOf(it) }
    }

    /** 从 [start] 起沿 [direction] 走传递闭包, 按发现顺序 (= 时间先后), 最多 [MAX_NODES] 个. */
    private suspend fun closure(
        start: Int,
        edgesOfNode: suspend (Int) -> SeriesEdges,
        direction: (SeriesEdges) -> List<SeriesNode>,
    ): LinkedHashSet<Int> {
        val result = LinkedHashSet<Int>()
        var frontier = direction(edgesOfNode(start))
        while (frontier.isNotEmpty() && result.size < MAX_NODES) {
            val next = mutableListOf<SeriesNode>()
            for (subject in frontier) {
                if (!result.add(subject.id)) continue
                next.addAll(direction(edgesOfNode(subject.id)))
            }
            frontier = next
        }
        return result
    }

    /** 名字被自己包含的续集 = 本传 (见 [SubjectRelationIndex.seriesRootNames]). [selfNames] 已归一化. */
    private fun isParentWork(names: List<String>, selfNames: List<String>): Boolean = names.any { name ->
        val normalized = name.normalizeForNameMatch()
        normalized.isNotEmpty() && selfNames.any { it != normalized && it.contains(normalized) }
    }

    private suspend fun compute(subjectId: Int, requestCount: AtomicInt): SubjectRelationIndex {
        val edges = HashMap<Int, SeriesEdges>()

        suspend fun edgesOfNode(id: Int): SeriesEdges = edges.getOrPut(id) { edgesOf(id, requestCount) }

        // 两个方向各走一遍传递闭包
        val sequels = closure(subjectId, ::edgesOfNode) { it.sequels }
        val prequels = closure(subjectId, ::edgesOfNode) { it.prequels }

        // 主线按时间先后: 最早的前传在最前, 自己在中间
        val mainLine: List<Int> = prequels.toList().reversed() + subjectId + sequels.toList()
        val ancestors = prequels.toList().reversed()
        val selfNames = namesOf(subjectId, edges).map { it.normalizeForNameMatch() }
        // 名字被自己包含的续集 = 本传 (见 seriesRootNames 的说明)
        val parentWorks = sequels.filter { sequel -> isParentWork(namesOf(sequel, edges), selfNames) }
        return SubjectRelationIndex(
            seriesMainSubjectIds = mainLine,
            seriesMainSubjectNames = mainLine.flatMap { namesOf(it, edges) },
            seriesRootNames = ancestors.flatMap { namesOf(it, edges) } +
                    parentWorks.flatMap { namesOf(it, edges) },
            sequelSubjects = sequels.toList(),
            sequelSubjectNames = sequels.toList().flatMap { namesOf(it, edges) },
            seriesMainNodes = mainLine.mapNotNull { nodeOf(it, edges) },
            hostWork = findHostWork(subjectId, isolated = mainLine.size == 1, graph?.invoke()) {
                requestCount.incrementAndGet()
                fetchMainStories(subjectId)
            },
            parallelMainWorkNames = graph?.invoke()?.let { ParallelMainWorks.namesOf(subjectId, it, AnimeNameIndex.of(it)) }.orEmpty(),
        )
    }

    /**
     * 一个条目的名字只能从**别人的**关系列表里拿到 (`/relations` 不包含条目自己).
     * 走完闭包后每个节点都至少被某个邻居提到过, 除非它是孤立的.
     */
    private fun namesOf(id: Int, edges: Map<Int, SeriesEdges>): List<String> =
        nodeOf(id, edges)?.let { namesOf(it) }.orEmpty()

    /** 几个邻居都提到它时优先取带分集数据的那份 (系列关系图里的; 现场取的关系列表没有). */
    private fun nodeOf(id: Int, edges: Map<Int, SeriesEdges>): SeriesNode? {
        val nodes = edges.values.asSequence()
            .flatMap { (it.sequels + it.prequels).asSequence() }
            .filter { it.id == id }
        return nodes.firstOrNull { it.firstSort != null } ?: nodes.firstOrNull()
    }

    private fun namesOf(subject: SeriesNode): List<String> = listOfNotNull(
        subject.name.takeIf { it.isNotBlank() },
        subject.nameCn.takeIf { it.isNotBlank() && it != subject.name },
    )

    private suspend fun fetchEdges(subjectId: Int): SeriesEdges = bangumiSubjectApi {
        val relations = getSubjectRelations(
            subjectID = subjectId,
            type = BangumiNextSubjectType.Anime,
            limit = SERIES_RELATIONS_PAGE_SIZE,
        ).body().data
        SeriesEdges(
            // 特别篇/衍生 (6/11) 不算主线, 排除资源时也不该带上
            prequels = relations.filter { it.relation.id == SERIES_RELATION_PREQUEL }.map { it.subject.toSeriesNode() },
            sequels = relations.filter { it.relation.id == SERIES_RELATION_SEQUEL }.map { it.subject.toSeriesNode() },
        )
    }

    /** 本条目的「主线故事」(番外、OVA 所依附的本篇), 见 [findHostWork]. */
    private suspend fun fetchMainStories(subjectId: Int): List<SeriesNode> = bangumiSubjectApi {
        getSubjectRelations(
            subjectID = subjectId,
            type = BangumiNextSubjectType.Anime,
            limit = SERIES_RELATIONS_PAGE_SIZE,
        ).body().data.filter { it.relation.id == SERIES_RELATION_MAIN_STORY }.map { it.subject.toSeriesNode() }
    }

    private fun BangumiNextSlimSubject.toSeriesNode() = SeriesNode(
        id = id,
        name = name,
        nameCn = nameCN,
        imageLarge = images?.large.orBangumiPlaceholder(),
        metaTags = metaTags,
        nsfw = nsfw,
        airDate = INFO_DATE.find(info)?.destructured?.let { (year, month, day) ->
            // 只写到年或年月的, 缺的部分按 1 算
            PackedDate(year.toInt(), month.toIntOrNull() ?: 1, day.toIntOrNull() ?: 1)
        } ?: PackedDate.Invalid,
        episodes = INFO_EPISODES.find(info)?.groupValues?.get(1)?.toIntOrNull(),
    )

    /** 只留字母数字并小写: 同系列条目名常只差标点与空格. */
    private fun String.normalizeForNameMatch(): String = lowercase().filter { it.isLetterOrDigit() }

    private companion object {
        /** 单个方向最多走多少个节点. 长寿系列 (高达) 的关系图很大, 而这里只关心主线. */
        const val MAX_NODES = 20

        const val CACHE_SIZE = 128

        /** 邻居缓存的条目数. 一条只有几个邻居, 推荐一次回溯百来个节点, 留几轮的量. */
        const val EDGES_CACHE_SIZE = 512

        /** 精简条目 `info` 串里的首播日期: `2004年7月4日`, 也有只写到年月或年的. */
        val INFO_DATE = Regex("""(\d{4})年(?:(\d{1,2})月(?:(\d{1,2})日)?)?""")

        /** 精简条目 `info` 串里的集数: 打头的 `26话`. */
        val INFO_EPISODES = Regex("""^\s*(\d+)话""")
    }
}

/** 关系类型「前传」: 关联条目是本条目的前传. */
internal const val SERIES_RELATION_PREQUEL = 2

/** 关系类型「续集」. */
internal const val SERIES_RELATION_SEQUEL = 3

/** 关系类型「主线故事」: 关联条目是本条目 (番外、OVA) 所依附的本篇. */
internal const val SERIES_RELATION_MAIN_STORY = 12

/**
 * 一次只取一页关联, 这么多条 (按 order、id 排). 离线出系列关系图的一方 (bangumi-sequel-seasons, 见 [SeriesGraphTable])
 * 照同样的条数截断, 查表与现场取看到的邻居才一样.
 */
internal const val SERIES_RELATIONS_PAGE_SIZE = 50

/** 一个条目的前传与续集邻居: 它那一页关联 ([SERIES_RELATIONS_PAGE_SIZE] 条) 里的前传 / 续集, 顺序照接口. */
internal class SeriesEdges(
    val prequels: List<SeriesNode>,
    val sequels: List<SeriesNode>,
)

/**
 * 顺着「前传」一路往前走, 最多 [maxHops] 跳, 邻居由 [edgesOf] 给.
 *
 * 一个条目挂着好几个前传时 (TV 续作的前传常常同时挂着剧场版) 先走 [prefer] 为真的那个, 都不是就走第一个.
 *
 * 邻居来自 [SubjectSeriesIndexService.prequelChain]: 表覆盖到的条目取自系列关系图, 比表新的取自 `/p1/subjects/{id}/relations`.
 * bangumi-sequel-seasons 给旧版客户端出「续作 → 候选季」表时走的也是这同一段.
 */
internal suspend fun walkPrequelChain(
    subjectId: Int,
    maxHops: Int,
    prefer: (SeriesNode) -> Boolean,
    edgesOf: suspend (Int) -> SeriesEdges,
): PrequelChain {
    val chain = mutableListOf<SeriesNode>()
    var self: SeriesNode? = null
    val visited = hashSetOf(subjectId)
    var current = subjectId
    while (chain.size < maxHops) {
        val edges = edgesOf(current)
        // 起点自己的精简条目只能从别人的列表里拿: 第一个前传的续集里就有它 (maxHops 为 1 时拿不到)
        if (self == null && current != subjectId) self = edges.sequels.firstOrNull { it.id == subjectId }
        val prequels = edges.prequels.filter { it.id !in visited }
        val next = prequels.firstOrNull(prefer) ?: prequels.firstOrNull() ?: break
        chain += next
        visited += next.id
        current = next.id
    }
    return PrequelChain(self, chain)
}

/**
 * 完整条目转成系列节点: 首播日与集数是现成字段, 与精简条目 `info` 串里的是同一份数据.
 * 推荐的续作换季取到换成的那一季时也用它 (见 `RecommendationRepository.fetchSeason`).
 */
internal fun BangumiNextSubject.toSeriesNode() = SeriesNode(
    id = id,
    name = name,
    nameCn = nameCN,
    imageLarge = images?.large.orBangumiPlaceholder(),
    metaTags = metaTags,
    nsfw = nsfw,
    airDate = PackedDate.parseFromDate(airtime.date),
    episodes = eps.takeIf { it > 0 },
)
