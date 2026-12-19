/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState

/**
 * 确认弹窗在后台照另一套算的预览 (写进 [previews], 见 [TvSubscribeReviewState.previews]): 每一部、每一套各自一个收集.
 * [update] 交来此刻要算的 (看着的那一部在前, 再是左右相邻的): 换一部时只给新露出来的开始算, 留下的接着收、不重算;
 * 不在里面了的停下 (算好的留着, 回来直接用, 不再算). 看着的那一部先算, 别的等它有着落 (算好了、定了这一集没有能挑的, 或这一集的查询资料一时读不出
 * ([VersionPreviewState.NotReady]): 它接着收, 预览自己到点再读、读得出了接着算出来) 再开始
 * (选源器照一整部的结果跑一遍要几秒, 先顾眼前那一部). 等的是此刻看着的那一部 ([Turn]): 换了一部, 等着的跟着改等新的那一部,
 * 轮到自己看着的当场开始; 换走的那一部停下以后没有谁再等它.
 */
internal class TvSubscribeReviewPreviewJobs(
    private val scope: CoroutineScope,
    private val previews: MutableMap<Pair<Int, VersionPreferenceKind>, VersionPreviewState>,
    private val preview: (subjectId: Int, kind: VersionPreferenceKind) -> Flow<VersionPreviewState>,
) {
    private val jobs = HashMap<Pair<Int, VersionPreferenceKind>, Job>()

    /** 此刻看着的那一部 [first] (没有要算的为 null) 与有着落了的各项 [settled] (不再是在算的) */
    private data class Turn(
        val first: Pair<Int, VersionPreferenceKind>?,
        val settled: Set<Pair<Int, VersionPreferenceKind>>,
    ) {
        /** [key] 能开始算了: 它就是看着的那一部, 或看着的那一部有着落了 */
        fun opensFor(key: Pair<Int, VersionPreferenceKind>): Boolean = first == key || first in settled
    }

    private val turn = MutableStateFlow(Turn(null, emptySet()))

    fun update(targets: List<Pair<Int, VersionPreferenceKind>>) {
        for (key in jobs.keys.filter { it !in targets }) jobs.remove(key)?.cancel()
        val known = targets.filterTo(HashSet()) { key -> previews[key]?.let { it != VersionPreviewState.Pending } == true }
        turn.update { Turn(targets.firstOrNull(), it.settled + known) }
        for (key in targets) {
            if (jobs[key]?.isActive == true || previews[key] is VersionPreviewState.Ready) continue
            jobs[key] = scope.launch {
                turn.first { it.opensFor(key) }
                preview(key.first, key.second).collect { state ->
                    previews[key] = state
                    if (state != VersionPreviewState.Pending) turn.update { it.copy(settled = it.settled + key) }
                }
            }
        }
    }

    /**
     * [kind] 那一套的内容变了 (弹窗里改了偏好): 那一套算好了、此刻没在收的作废 (回来时照新的再算); 在收的照新的那一套自己重算
     * (预览的流跟着偏好变, 见 [TvSubscribeModel.versionPreview])
     */
    fun invalidate(kind: VersionPreferenceKind) {
        for (key in previews.keys.filter { it.second == kind && jobs[it]?.isActive != true }) previews.remove(key)
        turn.update { it.copy(settled = it.settled.filterTo(HashSet()) { key -> key.second != kind || jobs[key]?.isActive == true }) }
    }

    /** 弹窗关了: 都停下 */
    fun cancel() {
        for (job in jobs.values) job.cancel()
        jobs.clear()
    }
}
