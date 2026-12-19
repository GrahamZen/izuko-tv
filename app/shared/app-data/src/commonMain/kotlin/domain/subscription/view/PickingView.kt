/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.view

import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.domain.subscription.schedule.SelectionItem
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.schedule.SelectionProgress

/**
 * 一部作品在选版本里的样子, 以「部」为单位 (订阅页的卡、订阅详情「版本」那一行照它写).
 *
 * @property kind 为什么给它选版本 (新订阅 / 重查)
 * @property userAsked 用户按的 (播放中照查; 没网、内存低时同样停)
 * @property pausedBy 它此刻停着的原因 (见 [PickingView.pausedBy]); 用户按的那部只在没网、内存低时停; 没停为 null
 */
sealed interface SubjectPicking {
    val kind: SelectionKind
    val userAsked: Boolean
    val pausedBy: QueryHold?

    /** 正在查: 源查完 [sourcesChecked] 个 / 共 [sourcesTotal] 个 (还不知道要查几个时为 0) */
    data class Checking(
        override val kind: SelectionKind,
        override val userAsked: Boolean,
        val sourcesChecked: Int,
        val sourcesTotal: Int,
        override val pausedBy: QueryHold? = null,
    ) : SubjectPicking

    /**
     * 排着: 第 [position] 个轮到, 一共 [total] 部 (正在查的算在前面); [retryAtMillis] 不为 0 时上次查不成, 这一刻以后再来.
     */
    data class Queued(
        override val kind: SelectionKind,
        override val userAsked: Boolean,
        val position: Int,
        val total: Int,
        val retryAtMillis: Long = 0,
        override val pausedBy: QueryHold? = null,
    ) : SubjectPicking
}

/**
 * 订阅的选版本进度 (读模型): 每部一项 [subjects] (不在查、不排着的不在里面), 整批停着的原因 [pausedBy], 协调器给的原样 [progress]
 * (动作面板的任务格照它写小字与进度条). 只从协调器的选版本进度来, 不读查询中心的排队: 别处交给查询中心的查询 (版本列表里按刷新、播放) 不算进来.
 *
 * @property pausedBy 整批停着的原因, 只取三样全局的挡: 没网、内存低 (全停)、播放中 (只挡后台的, 用户按的那部照查).
 *   按源的挡 (网盘登录过期、站点额度) 只挡那几个源, 不算整批停着
 */
data class PickingView(
    val subjects: Map<Int, SubjectPicking> = emptyMap(),
    val pausedBy: QueryHold? = null,
    val progress: SelectionProgress = SelectionProgress(),
)

/**
 * 协调器的选版本进度 [progress] 换成以「部」为单位的读模型 (见 [PickingView]). 先后照协调器排的 (规则定的): 正在查的在前, 排着的照轮到的先后,
 * 第几个与一共几部把正在查的算进去 (「排第 2 / 共 3」).
 */
fun pickingViewOf(progress: SelectionProgress): PickingView {
    val hold = progress.pausedBy?.takeIf { it.pausesBatch }
    fun pausedFor(item: SelectionItem): QueryHold? = when {
        hold == null -> null
        hold == QueryHold.Offline || hold == QueryHold.LowMemory -> hold
        item.userAsked -> null
        else -> hold
    }

    val total = progress.current.size + progress.queued.size
    val subjects = LinkedHashMap<Int, SubjectPicking>()
    for (item in progress.current) {
        subjects[item.subjectId] = SubjectPicking.Checking(item.kind, item.userAsked, item.sourcesChecked, item.sourcesTotal, pausedFor(item))
    }
    progress.queued.forEachIndexed { index, item ->
        if (item.subjectId in subjects) return@forEachIndexed
        subjects[item.subjectId] = SubjectPicking.Queued(
            item.kind, item.userAsked, position = progress.current.size + index + 1, total = total,
            retryAtMillis = item.retryAtMillis, pausedBy = pausedFor(item),
        )
    }
    return PickingView(subjects, hold, progress)
}

/** 这一种挡算不算整批停着: 没网、播放中、内存低算; 按源的 (网盘登录、额度) 不算 */
private val QueryHold.pausesBatch: Boolean
    get() = when (this) {
        QueryHold.Offline, QueryHold.Playing, QueryHold.LowMemory -> true
        is QueryHold.DriveLogin, is QueryHold.Budget -> false
    }
