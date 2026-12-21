/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import me.him188.ani.app.data.models.subject.CanonicalTagKind
import me.him188.ani.app.data.network.SeriesEdges
import me.him188.ani.app.data.network.SeriesGraphTableRepository
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.data.network.SubjectSeriesIndexService
import me.him188.ani.app.data.recommendation.isSeasonFormat
import me.him188.ani.app.data.network.SERIES_RELATION_PREQUEL
import me.him188.ani.app.data.network.SERIES_RELATION_SEQUEL
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.coroutines.cancellation.CancellationException

/*
 * 「同系列」(产品设计「概念」「同系列」, T1d): 一部作品的前传、续集一路走到底 (系列主线 T1c, [seriesMainLine]), 再从主线每一部往外走一层
 * (番外、衍生、相同世界观…). 订阅弹窗与订阅详情里的同系列列表列它们, 一部部订; 系列的新作通知见 SeriesNewWorks.kt.
 */

/** 「同系列作品」里一部是怎么连上的 */
enum class SeriesWorkKind {
    /** 主线: 顺前传 / 续集走到的 */
    MAIN,

    /** 主线某一部的番外篇、总集篇、全集、衍生、不同演绎、主线故事 */
    SIDE,

    /** 主线某一部的相同世界观: 默认不勾, 单独一个标签 */
    SAME_SETTING,
}

/** 「同系列作品」里的一部 */
class SeriesWork(val node: SeriesNode, val kind: SeriesWorkKind) {
    /** 类型 ([workFormat]) */
    val format: SeriesWorkFormat = node.workFormat

    /** 能当一季的 TV / WEB (见 [isSeasonFormat]): 没看过的默认勾这种 */
    val isSeason: Boolean get() = format == SeriesWorkFormat.TV && isSeasonFormat(node)
}

/** 「同系列作品」的一份结果: [works] 按播出先后; [complete] = 主线各部的关联都取过了 (false 时只有本地系列关系图的主线, 还在取) */
class SeriesWorks(val works: List<SeriesWork>, val complete: Boolean)

/**
 * [subjectId] 的「同系列作品」, 先后出两份: 本地系列关系图走出来的主线 (马上有; 表答不了这部时没有这一份, 主线只有自己时也不出),
 * 再是现场补全的主线 ([SubjectSeriesIndexService.getSubjectRelationIndex]) 各部的关联往外一层补上的 ([SeriesWorks.complete]).
 * 关联里有「主线故事」的 (番外、总集篇、自己有续集的衍生作品; [seriesMainStoryAnchors]) 从它的正篇算: 主线是正篇那条, 往外一层也从那条走,
 * 从系列里哪一部进来, 列表都一样 (只是不列自己).
 * 每部的关联一个请求, 最多同时 [SERIES_RELATED_PARALLELISM] 个; 取失败的那部跳过. [hideNsfw] = 设置里隐藏 NSFW, 这类不列.
 */
fun seriesWorksFlow(
    subjectId: Int,
    graph: SeriesGraphTableRepository,
    index: SubjectSeriesIndexService,
    hideNsfw: Boolean,
): Flow<SeriesWorks> = flow {
    val table = graph.current()
    val local = table?.let { t -> seriesMainLine(subjectId) { t.edgesOf(it) } }.orEmpty()
    val localWorks = seriesWorksOf(subjectId, local, emptyMap(), hideNsfw)
    if (localWorks.isNotEmpty()) emit(SeriesWorks(localWorks, complete = false))
    // 自己的关联下面还要取一遍 (同一份缓存): 有「主线故事」的从正篇算
    val root = seriesMainStoryAnchors(subjectId, orEmptyOnFailure { index.relatedNodesOf(subjectId) }).firstOrNull()
    val from = root?.id ?: subjectId
    val fromLocal = if (root == null) local else table?.let { t -> seriesMainLine(root.id) { t.edgesOf(it) } }.orEmpty()
    val fetched = orEmptyOnFailure { index.getSubjectRelationIndex(from).seriesMainNodes }
    val main = (listOfNotNull(root) + fromLocal + fetched).distinctBy { it.id }
    val ids = (listOf(from) + main.map { it.id }).distinct()
    val permits = Semaphore(SERIES_RELATED_PARALLELISM)
    val related = coroutineScope {
        ids.map { id -> async { id to permits.withPermit { orEmptyOnFailure { index.relatedNodesOf(id) } } } }.awaitAll()
    }.toMap()
    emit(SeriesWorks(seriesWorksOf(subjectId, main, related, hideNsfw), complete = true))
}

/**
 * 主线: 从 [subjectId] 顺「前传」「续集」两头走到底 ([edgesOf] 给邻居, 答不了的 (null) 不往下走), 按走到的先后. 自己不一定在里面
 * (节点取自邻居的列表).
 */
internal fun seriesMainLine(subjectId: Int, edgesOf: (Int) -> SeriesEdges?): List<SeriesNode> {
    val found = LinkedHashMap<Int, SeriesNode>()
    val visited = hashSetOf(subjectId)
    val walking = ArrayDeque(listOf(subjectId))
    while (walking.isNotEmpty() && found.size < SERIES_MAIN_LINE_MAX) {
        val edges = edgesOf(walking.removeFirst()) ?: continue
        for (node in edges.prequels + edges.sequels) {
            if (node.id !in found) found[node.id] = node
            if (visited.add(node.id)) walking.add(node.id)
        }
    }
    return found.values.toList()
}

/**
 * 番外、总集篇、衍生作品这类挂在正篇下面的作品: 它关联 ([related]) 里的「主线故事」(正篇), 同系列从第一部算 (自己有续集的也一样,
 * 列表与从正篇进来的相同). 不是这类的为空.
 */
internal fun seriesMainStoryAnchors(subjectId: Int, related: List<Pair<Int, SeriesNode>>): List<SeriesNode> =
    related.filter { (relation, node) -> relation == SERIES_RELATION_MAIN_STORY && node.id != subjectId }.map { it.second }.distinctBy { it.id }

/** Bangumi 的关系 id: 「主线故事」(番外、总集篇、衍生作品指向正篇) */
private const val SERIES_RELATION_MAIN_STORY = 12

/**
 * 拼「同系列作品」: [mainLine] 是主线, [related] 是主线各部 (含自己) 那一页关联 (关系 id 与条目, 见 [SubjectSeriesIndexService.relatedNodesOf]).
 * 自己 ([subjectId]) 不列. 关联里的前传 / 续集算主线 (比本地关系图新的); 番外篇、总集篇、全集、衍生、不同演绎、主线故事算 [SeriesWorkKind.SIDE];
 * 相同世界观算 [SeriesWorkKind.SAME_SETTING]; 改编、角色出演、联动、不同世界观、其他不要; MV、PV、CM 这类宣传片不要. 一部有几种关系时按主线 > 番外 > 相同世界观.
 * [hideNsfw] 时 nsfw 的不列. 按播出日期先后, 日期未定的排最后, 同一天的照发现的先后.
 * 主线的节点多半取自本地系列关系图, 没有封面; 关联里的同一部有, 合并时补上 ([withImageFrom]).
 */
internal fun seriesWorksOf(
    subjectId: Int,
    mainLine: List<SeriesNode>,
    related: Map<Int, List<Pair<Int, SeriesNode>>>,
    hideNsfw: Boolean,
): List<SeriesWork> {
    val works = LinkedHashMap<Int, SeriesWork>()
    fun add(node: SeriesNode, kind: SeriesWorkKind) {
        if (node.id == subjectId || hideNsfw && node.nsfw || node.isPromotional()) return
        val old = works[node.id]
        works[node.id] = if (old == null || kind < old.kind) SeriesWork(node.withImageFrom(old?.node), kind) else SeriesWork(old.node.withImageFrom(node), old.kind)
    }
    mainLine.forEach { add(it, SeriesWorkKind.MAIN) }
    for (relations in related.values) {
        for ((relation, node) in relations) seriesWorkKindOf(relation)?.let { add(node, it) }
    }
    return works.values.withIndex()
        .sortedWith(compareBy<IndexedValue<SeriesWork>>({ it.value.node.airDate.isInvalid }, { it.value.node.airDate }, { it.index }))
        .map { it.value }
}

/** 同一部的另一份节点 [other] 有封面而这份没有时, 用它的 */
private fun SeriesNode.withImageFrom(other: SeriesNode?): SeriesNode =
    if (imageLarge.isEmpty() && other != null && other.imageLarge.isNotEmpty()) copy(imageLarge = other.imageLarge) else this

/** MV、PV、CM: 宣传片, 不是能订的番. 有的没标形态 (只标了「漫画改」), 名字里写着 Music Video 的也算 */
private fun SeriesNode.isPromotional(): Boolean =
    metaTags.firstOrNull { it in CanonicalTagKind.Category.values } in SERIES_PROMOTIONAL_FORMATS ||
            listOf(name, nameCn).any { it.contains("Music Video", ignoreCase = true) }

private val SERIES_PROMOTIONAL_FORMATS = setOf("MV", "PV", "CM")

/** Bangumi 的关系 id (见 `BangumiRelatedPeopleService`) 在「同系列作品」里算哪种; 不要的为 null */
private fun seriesWorkKindOf(relation: Int): SeriesWorkKind? = when (relation) {
    SERIES_RELATION_PREQUEL, SERIES_RELATION_SEQUEL -> SeriesWorkKind.MAIN
    // 总集篇、全集、番外篇、不同演绎、衍生、主线故事
    4, 5, 6, 10, 11, 12 -> SeriesWorkKind.SIDE
    // 相同世界观
    8 -> SeriesWorkKind.SAME_SETTING
    // 改编 1、角色出演 7、不同世界观 9、联动 14、其他 99
    else -> null
}

/** 取不到 (没网、限流) 当没有, 照样出结果 */
private suspend fun <T> orEmptyOnFailure(block: suspend () -> List<T>): List<T> = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    logger.info { "SeriesWorks: $e" }
    emptyList()
}

private val logger = logger("SeriesWorks")

/** 取主线各部的关联最多同时几个请求 */
private const val SERIES_RELATED_PARALLELISM = 4

/** 主线最多走多少部 (长寿系列的关系图很大) */
private const val SERIES_MAIN_LINE_MAX = 60
