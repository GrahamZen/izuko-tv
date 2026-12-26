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
import androidx.compose.runtime.remember
import kotlin.time.Instant
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.episode.episodeTimeline
import me.him188.ani.app.domain.episode.premiereTimes
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.tv_subscribe_pause_bt_service
import me.him188.ani.app.ui.lang.tv_subscribe_pause_drive_login
import me.him188.ani.app.ui.lang.tv_subscribe_pause_drive_space
import me.him188.ani.app.ui.lang.tv_subscribe_pause_low_space
import me.him188.ani.app.ui.lang.tv_subscribe_pause_low_space_hint
import me.him188.ani.app.ui.lang.tv_subscribe_pause_unreachable
import me.him188.ani.app.ui.lang.tv_subscribe_pause_unreachable_hint
import me.him188.ani.app.ui.lang.tv_subscribe_remind_hint
import me.him188.ani.app.ui.lang.tv_subscribe_remind_storage_hint
import me.him188.ani.app.ui.lang.tv_subscribe_remind_storage_missing
import me.him188.ani.app.ui.lang.tv_subscribe_remind_storage_unusable
import me.him188.ani.app.ui.lang.tv_subscribe_review_dialog_title
import me.him188.ani.app.ui.lang.tv_subscribe_review_row
import me.him188.ani.datasources.api.EpisodeType
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 订阅详情列表最上面的提醒行. 要提醒什么由 TvSubscribeStatus.kt 判 ([tvSubscribeAttention] / [tvSubscribePause]), 这里只管怎么写:
 * - 自动下载已暂停 ([rememberTvSubscribePauseRow]): 这台电视或网络的事, 被它挡着的订阅各写一行, 按确定去能解决它的那一页;
 * - 这一部要处理的 ([rememberTvSubscribeAttentionRow]): 写原因名与涉及的集, 按确定处理通知里对应的那一条 (一个操作的直接开,
 *   几个的打开通知中心、焦点在第一个操作上; 说明与操作见 TvSubscribeNoticeDetails.kt);
 * - 这一部在「已查到版本」里还没看过 ([rememberTvSubscribeReviewRow]): 「已查到版本 · 查看」, 按确定开逐部查看.
 */

/**
 * 到 [now] 已经开播了 (照首发): 条目的首播, 或哪一集正片、特别篇 (SP / OVA / OAD) 不晚于它. 都不知道 (续作刚公布、日期未定) 或都还没到的算没开播;
 * PV、OP、ED 这些 (调试设置「显示所有剧集」开着时也在条目里) 写了过去的日期也不算: 续作刚公布时常常先出 PV.
 */
internal fun SubjectCollectionInfo.hasPremiered(now: Instant): Boolean {
    if (premiereTimes()?.isReleased(now) == true) return true
    val timeline = episodeTimeline()
    return episodes.any { episode ->
        (episode.episodeInfo.type ?: EpisodeType.MainStory) in PREMIERE_EPISODE_TYPES &&
            timeline.isReleased(episode.episodeId, now)
    }
}

/** 算开播的分集类型: 正片与特别篇 (同默认的分集类型过滤) */
private val PREMIERE_EPISODE_TYPES = setOf(EpisodeType.MainStory, EpisodeType.SP, EpisodeType.OVA, EpisodeType.OAD)

/**
 * 提醒里说哪几集: 集号 [sorts] (照列出的先后) 里挨着的连号并成一段写「01–24」(集号照原样写, 同右栏的「第 01 集」), 段与段用 [separator] 连起来;
 * 不是数字的集号 (特别篇) 自成一段. 多于 [TV_SUBSCRIBE_REMIND_RUNS_SHOWN] 段为 null, 标题改写一共几集 (见 [tvSubscribeAttentionHeading]).
 */
internal fun tvSubscribeReminderSorts(sorts: List<String>, separator: String): String? {
    val runs = mutableListOf<MutableList<String>>()
    for (sort in sorts) {
        val run = runs.lastOrNull()
        val previous = run?.last()?.toFloatOrNull()
        val number = sort.toFloatOrNull()
        if (run != null && previous != null && number != null && number - previous == 1f) run += sort else runs += mutableListOf(sort)
    }
    if (runs.size > TV_SUBSCRIBE_REMIND_RUNS_SHOWN) return null
    return runs.joinToString(separator) { run -> if (run.size == 1) run.single() else "${run.first()}–${run.last()}" }
}

/** 自动下载已暂停的那一句 (订阅详情最上面一行、订阅页标签栏下面那一行、弹的提示都写它) */
internal fun tvSubscribePauseText(pause: DevicePause): StringResource = when (pause) {
    DevicePause.STORAGE_MISSING -> Lang.tv_subscribe_remind_storage_missing
    DevicePause.STORAGE_UNUSABLE -> Lang.tv_subscribe_remind_storage_unusable
    DevicePause.LOW_SPACE -> Lang.tv_subscribe_pause_low_space
    DevicePause.BT_SERVICE -> Lang.tv_subscribe_pause_bt_service
    DevicePause.DRIVE_LOGIN -> Lang.tv_subscribe_pause_drive_login
    DevicePause.DRIVE_SPACE -> Lang.tv_subscribe_pause_drive_space
    DevicePause.UNREACHABLE -> Lang.tv_subscribe_pause_unreachable
}

/** 暂停那一行按确定去哪 (聚焦时行尾写它); 没有能去的地方 (BT 服务连不上) 为 null, 那一行只是说明 */
internal fun tvSubscribePauseHint(pause: DevicePause): StringResource? = when (pause) {
    DevicePause.STORAGE_MISSING, DevicePause.STORAGE_UNUSABLE -> Lang.tv_subscribe_remind_storage_hint
    DevicePause.LOW_SPACE -> Lang.tv_subscribe_pause_low_space_hint
    DevicePause.BT_SERVICE -> null
    DevicePause.UNREACHABLE, DevicePause.DRIVE_LOGIN, DevicePause.DRIVE_SPACE -> Lang.tv_subscribe_pause_unreachable_hint
}

/**
 * 订阅详情列表最上面那行「自动下载已暂停」([pause], 这部订阅被它挡着时才给, 见 [tvSubscribeHeldBy]): 提醒色一句 ([tvSubscribePauseText]),
 * 按确定去能解决它的那一页 ([TvSubscribePanelAction.FixPause]: 缓存位置去设置的「存储」, 空间不够去下载页, 数据源查不成去设置的数据源);
 * 没有要写的为 null
 */
@Composable
internal fun rememberTvSubscribePauseRow(pause: DevicePause?): TvSubscribePanelRow.Line? {
    pause ?: return null
    val text = stringResource(tvSubscribePauseText(pause))
    val hint = tvSubscribePauseHint(pause)?.let { stringResource(it) }
    return remember(pause, text, hint) {
        TvSubscribePanelRow.Line(
            key = TV_SUBSCRIBE_PAUSE_ROW_KEY,
            cells = listOf(TvPanelCell(text, TvPanelCellWidth.FILL, tone = TvPanelTone.Warn)),
            action = if (hint != null) TvSubscribePanelAction.FixPause(pause) else TvSubscribePanelAction.None,
            focusHint = hint,
            icon = TvPanelIcon.PROBLEM,
            iconTone = TvPanelTone.Warn,
        )
    }
}

/**
 * 订阅详情列表最上面那行这一部卡住的集 ([attention]): 写最早那一集的原因与同一种原因的几集 ([tvSubscribeAttentionHeading]), 用提醒色;
 * 按确定打开通知中心里这一部那一条 ([TvSubscribePanelAction.Attend]), 焦点在第一个操作上, 行尾写「在通知中处理」; 没有卡住的为 null
 */
@Composable
internal fun rememberTvSubscribeAttentionRow(attention: TvSubscribeAttention?): TvSubscribePanelRow.Line? {
    attention ?: return null
    val heading = tvSubscribeAttentionHeading(attention, stringResource(Lang.list_separator))
    val text = stringResource(heading.resource, *heading.args.toTypedArray())
    // 操作有几个 (更换资源、更改版本…): 去通知中心挑
    val hint = stringResource(Lang.tv_subscribe_remind_hint)
    val tone = TvPanelTone.Warn
    return remember(attention, text, hint, tone) {
        TvSubscribePanelRow.Line(
            key = TV_SUBSCRIBE_ATTENTION_ROW_KEY,
            cells = listOf(TvPanelCell(text, TvPanelCellWidth.FILL, tone = tone)),
            action = TvSubscribePanelAction.Attend(attention),
            focusHint = hint,
            icon = TvPanelIcon.PROBLEM,
            iconTone = tone,
        )
    }
}

/**
 * 订阅详情列表最上面那行 (产品设计 §12): 这一部在「已查到版本」里还没看过 ([listed]) 时写「已查到版本 · 查看」, 按确定开逐部查看弹窗停在这一部
 * ([TvSubscribePanelAction.Review]), 行尾写「逐部查看」; 不在为 null
 */
@Composable
internal fun rememberTvSubscribeReviewRow(listed: Boolean): TvSubscribePanelRow.Line? {
    if (!listed) return null
    val text = stringResource(Lang.tv_subscribe_review_row)
    val hint = stringResource(Lang.tv_subscribe_review_dialog_title)
    return remember(text, hint) {
        TvSubscribePanelRow.Line(
            key = TV_SUBSCRIBE_REVIEW_ROW_KEY,
            cells = listOf(TvPanelCell(text, TvPanelCellWidth.FILL)),
            action = TvSubscribePanelAction.Review,
            focusHint = hint,
            icon = TvPanelIcon.QUEUED,
        )
    }
}

/** 提醒里最多写出几段集号 (一段是一集, 或挨着的连号) */
private const val TV_SUBSCRIBE_REMIND_RUNS_SHOWN = 3

/** 「自动下载已暂停」那一行的行键 (按确定去别的页, 返回时回到这一行) */
internal const val TV_SUBSCRIBE_PAUSE_ROW_KEY = "pause"

/** 这一部要处理的那一行的行键 */
internal const val TV_SUBSCRIBE_ATTENTION_ROW_KEY = "attention"

/** 「已查到版本 · 查看」那一行的行键 */
internal const val TV_SUBSCRIBE_REVIEW_ROW_KEY = "review"
