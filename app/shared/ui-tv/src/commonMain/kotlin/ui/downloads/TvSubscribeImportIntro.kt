/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.SeriesWorkFormat
import me.him188.ani.app.domain.subscription.estimateAiring
import me.him188.ani.app.domain.subscription.workFormat
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.toLocalDateOrNull

/**
 * 导入收藏里长按一部开的简介 (样子同订阅弹窗「同系列作品」那一排长按开的 [TvWorkIntroDialog]): 看的是 [shown], 上下键在长按时那一格的几部 [siblings] 里换
 * ([step], 同那一排的换法). 条目 (名字、封面、类型、集数) 与剧情简介、评分一起读一次 ([TvSubscribeModel.subjectIntroOf]), 第一次读最多等
 * [TV_SERIES_INTRO_WAIT] 再弹 (弹出来就是最终的样子); 读的时候顺手读前后两部. 一部只读一次 (读着的不再发).
 */
@Stable
internal class TvImportIntroState(private val model: TvSubscribeModel, private val scope: CoroutineScope) {
    /** 开着的那一部; 没开为 null */
    var shown: Int? by mutableStateOf(null)
        private set

    /** 换部的范围: 长按时那一格的几部 (照那一格的先后) */
    var siblings: List<Int> by mutableStateOf(emptyList())
        private set

    /** 读出来的条目 (作品 → 条目) */
    val infos = mutableStateMapOf<Int, SubjectInfo>()

    /** 读出来的剧情简介与评分 (作品 → 读到 / 读不到; 读着的不在里面) */
    val contents = mutableStateMapOf<Int, TvWorkIntroContent>()

    private val reading = HashMap<Int, Job>()
    private var opening: Job? = null

    /** 长按了 [subjectId] (那一格是 [siblings]): 先读它 (最多等 [TV_SERIES_INTRO_WAIT]) 再开 */
    fun open(subjectId: Int, siblings: List<Int>) {
        opening?.cancel()
        opening = scope.launch {
            read(subjectId)?.let { job -> withTimeoutOrNull(TV_SERIES_INTRO_WAIT) { job.join() } }
            this@TvImportIntroState.siblings = siblings
            shown = subjectId
            readNeighbors()
        }
    }

    /** 换成往后 [by] 部 (负数往前; [held] = 按住的连发): 新按下的首尾循环, 按住的到头停住 ([tvCarouselTarget]) */
    fun step(by: Int, held: Boolean) {
        val current = shown ?: return
        val target = tvCarouselTarget(siblings.indexOf(current), siblings.size, by, held) ?: return
        val subjectId = siblings[target]
        read(subjectId)
        shown = subjectId
        readNeighbors()
    }

    /** 按了返回: 关掉, 导入收藏回来 */
    fun close() {
        opening?.cancel()
        shown = null
    }

    private fun readNeighbors() {
        val index = siblings.indexOf(shown ?: return)
        for (by in listOf(-1, 1)) tvCarouselTarget(index, siblings.size, by, held = false)?.let { read(siblings[it]) }
    }

    /** 读 [subjectId] 的条目与简介; 读到过的为 null, 读着的给那一次 */
    private fun read(subjectId: Int): Job? {
        if (contents[subjectId] is TvWorkIntroContent.Loaded) return null
        reading[subjectId]?.takeIf { it.isActive }?.let { return it }
        return scope.launch {
            val info = model.subjectIntroOf(subjectId)
            if (info != null) infos[subjectId] = info
            contents[subjectId] = info?.let { TvWorkIntroContent.Loaded(it.summary, it.ratingInfo) } ?: TvWorkIntroContent.Failed
        }.also { reading[subjectId] = it }
    }
}

/**
 * 导入收藏里一部 [row] 在简介里写的: 读出了条目 ([info]) 照它 (名字、原名、封面、类型、首播、集数, 播到哪照 [today] 推算);
 * 没读出来时续作照它自己带的类型与首播, 收藏里的只有名字 (类型照 TV, 不写首播与播到哪以外的)
 */
internal fun tvImportIntroEntry(row: TvImportRow, info: SubjectInfo?, today: LocalDate): TvSeriesEntry {
    if (info != null) {
        val format = info.workFormat
        @Suppress("DEPRECATION")
        val start = info.airDate.toLocalDateOrNull()
        val episodes = info.totalEpisodes.takeIf { it > 0 }
        return TvSeriesEntry(
            row.subjectId, info.displayName.ifBlank { row.title }, format, estimateAiring(start, episodes, format, today),
            info.airDate, episodes, info.name, info.imageLarge,
        )
    }
    return when (row) {
        is TvImportRow.Sequel -> {
            val item = row.item
            TvSeriesEntry(item.subjectId, item.title, item.format, estimateAiring(item.airDate.toLocalDateOrNull(), null, item.format, today), item.airDate)
        }

        is TvImportRow.Collected -> TvSeriesEntry(row.subjectId, row.title, SeriesWorkFormat.TV, AiringState.FINISHED, PackedDate.Invalid)
    }
}

/**
 * 导入收藏开着的简介 ([state] 见 [TvImportIntroState]): [rowOf] 认回那一部是哪一行, 勾没勾 [isPicked], 「选择 / 取消选择」按了 [onToggle]
 * (同在网格里按那一部); 没有「查看详情」(导入收藏开在设置、收藏通知上, 去详情页再回来这一层就没了). 按返回关掉.
 */
@Composable
internal fun TvImportIntroDialog(
    state: TvImportIntroState,
    rowOf: (Int) -> TvImportRow?,
    isPicked: (TvImportRow) -> Boolean,
    onToggle: (TvImportRow) -> Unit,
    today: LocalDate,
) {
    val subjectId = state.shown ?: return
    val row = rowOf(subjectId) ?: return
    val siblings = state.siblings
    val index = siblings.indexOf(subjectId)
    TvWorkIntroDialog(
        tvImportIntroEntry(row, state.infos[subjectId], today),
        pager = index.takeIf { siblings.size > 1 && it >= 0 }?.let { TvWorkIntroPager(siblings.size, it, onStep = state::step) },
        content = state.contents[subjectId],
        focusDetails = false,
        onDetails = null,
        pick = TvWorkIntroPick(isPicked(row)) { onToggle(row) },
        onDismiss = state::close,
    )
}
