/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.serialization.Serializable
import me.him188.ani.app.data.network.SeriesEdges
import me.him188.ani.app.data.network.SeriesNode
import kotlin.time.Duration.Companion.days

/*
 * 系列的新作通知 (产品设计「新作通知」, T1e): 开着的系列, 后台每天对一次系列关系表 (见 [SubscriptionAutomation.checkSeries]),
 * 主线上新出现的作品 (什么类型都算) 记下来发通知, 不订阅.
 *
 * 这里都是纯函数: 邻居由 `edgesOf` 给 (本地系列关系表, 只有前传与续集; 答不了的条目 (null) 当它没有邻居).
 */

/** 发现过的一部新作 [subjectId] ([name]), 在 [atMillis] 发现 */
@Serializable
data class NewWork(val subjectId: Int, val name: String, val atMillis: Long) {
    companion object {
        /** 通知列多久: 过了就不再列 (订阅页卡的详情里照样列) */
        val NOTICE_KEPT_FOR = 30.days
    }
}

/**
 * 开着的一份新作通知 (一个系列一份, 整机一份).
 *
 * @property seriesId 认这个系列用的作品: 开的时候系列主线上的一部, 对的时候从它顺前传 / 续集走出主线
 * @property name 系列的名字: 开的时候主线上首播最早的那一部的名字 (「「葬送的芙莉莲」系列」)
 * @property sinceMillis 开的时刻
 * @property known 主线上已经见过的作品 (开的那一刻已有的、之后发现过的): 不在里面的才算新作. null = 开的时候系列关系表还答不了,
 *   下一次对的时候只记下, 不算新作
 * @property found 发现过的新作 (先后), 通知与订阅页卡的详情照它列
 */
@Serializable
data class NewWorksWatch(
    val seriesId: Int,
    val name: String,
    val sinceMillis: Long,
    val known: Set<Int>? = null,
    val found: List<NewWork> = emptyList(),
) {
    /** [subjectId] 在这个系列里: 认系列用的那一部, 或见过的主线作品 */
    operator fun contains(subjectId: Int): Boolean = subjectId == seriesId || known?.contains(subjectId) == true

    /** 通知里还要列的: 发现以后不到 [NewWork.NOTICE_KEPT_FOR]、此刻没订阅着 ([subscribed]) 的 */
    fun toTell(now: Long, subscribed: (Int) -> Boolean): List<NewWork> =
        found.filter { now - it.atMillis < NewWork.NOTICE_KEPT_FOR.inWholeMilliseconds && !subscribed(it.subjectId) }
}

/** [watches] 里 [subjectIds] (同一个系列里的几部) 所在系列的那一份; 没开为 null */
fun List<NewWorksWatch>.seriesOf(subjectIds: Collection<Int>): NewWorksWatch? = firstOrNull { watch -> subjectIds.any { it in watch } }

/**
 * 你关掉的一个系列的新作通知 (新作通知三态里的「你关的」; 没开过也没关过的是「没定过」, 开着的见 [NewWorksWatch]), 整机一份.
 *
 * @property seriesId 认这个系列用的作品: 关的时候开着的那一份认系列用的那一部, 没开过的是关的时候那一部
 * @property known 关的那一刻主线上的作品 (认系列用; 系列关系表答不了为 null)
 * @property atMillis 关的时刻
 */
@Serializable
data class NewWorksOff(val seriesId: Int, val known: Set<Int>? = null, val atMillis: Long) {
    /** [subjectId] 在这个系列里 (同 [NewWorksWatch.contains]) */
    operator fun contains(subjectId: Int): Boolean = subjectId == seriesId || known?.contains(subjectId) == true
}

/** [subjectIds] 里有一部在其中的那一份 (你关掉的); 没有为 null */
fun List<NewWorksOff>.offSeriesOf(subjectIds: Collection<Int>): NewWorksOff? = firstOrNull { off -> subjectIds.any { it in off } }

/** 开新作通知那一刻的样子: 主线上已有的作品 [known] (系列关系表答不了为 null) 与系列的名字 [name] (主线上最早那一部的; 答不了为 null) */
internal class NewWorksStart(val known: Set<Int>?, val name: String?)

/**
 * 从 [subjectId] (系列主线上的一部) 开新作通知那一刻: 主线 (含它自己) 上已有的作品都算见过; 名字取主线上首播最早的那一部
 * (日期未定的在后), 没有中文名的用原名.
 */
internal fun newWorksStart(subjectId: Int, nodeOf: (Int) -> SeriesNode?, edgesOf: (Int) -> SeriesEdges?): NewWorksStart {
    if (edgesOf(subjectId) == null) return NewWorksStart(null, null)
    val main = listOfNotNull(nodeOf(subjectId)) + seriesMainLine(subjectId, edgesOf)
    val earliest = main.sortedWith(compareBy<SeriesNode>({ it.airDate.isInvalid }, { it.airDate })).firstOrNull()
    return NewWorksStart(main.mapTo(HashSet()) { it.id } + subjectId, earliest?.let { it.nameCn.ifBlank { it.name } })
}

/** 一份新作通知这一次对出来的: [due] = 新出现、要通知的作品 (按首播先后), [known] = 对完以后见过的主线作品 */
internal class NewWorksCheck(val due: List<SeriesNode>, val known: Set<Int>)

/**
 * 对一份新作通知 [watch]: 系列主线上不在 [NewWorksWatch.known] 里的是新作, 都记成见过; 其中不是设置里隐藏的 NSFW ([hideNsfw]) 的要通知
 * (已经订阅着的由调用方只记不报). [NewWorksWatch.known] 为 null (开的时候表还答不了) 时这一次只记下主线, 不算新作.
 * 系列关系表答不了 [NewWorksWatch.seriesId] 时为 null (这一次不对).
 */
internal fun checkNewWorks(watch: NewWorksWatch, hideNsfw: Boolean, edgesOf: (Int) -> SeriesEdges?): NewWorksCheck? {
    if (edgesOf(watch.seriesId) == null) return null
    val main = seriesMainLine(watch.seriesId, edgesOf)
    val seen = main.mapTo(HashSet()) { it.id } + watch.seriesId
    val known = watch.known ?: return NewWorksCheck(emptyList(), seen)
    val due = main.filter { it.id !in known && !(hideNsfw && it.nsfw) }
        .sortedWith(compareBy<SeriesNode>({ it.airDate.isInvalid }, { it.airDate }))
    return NewWorksCheck(due, known + seen)
}
