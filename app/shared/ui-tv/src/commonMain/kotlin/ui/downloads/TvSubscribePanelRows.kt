/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.query.QueryHold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import kotlin.math.abs
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_subscribe_current
import me.him188.ani.app.ui.lang.tv_subscribe_ago_days
import me.him188.ani.app.ui.lang.tv_subscribe_ago_hours
import me.him188.ani.app.ui.lang.tv_subscribe_ago_minutes
import me.him188.ani.app.ui.lang.tv_subscribe_ago_now
import me.him188.ani.app.ui.lang.tv_subscribe_versions_unanswered
import me.him188.ani.app.ui.lang.tv_subscribe_versions_unanswered_first
import me.him188.ani.app.ui.lang.tv_subscribe_versions_partial
import me.him188.ani.app.ui.lang.tv_subscribe_no_episode_releases
import me.him188.ani.app.ui.lang.tv_subscribe_hide_excluded
import me.him188.ani.app.ui.lang.tv_subscribe_listed
import me.him188.ani.app.ui.lang.tv_subscribe_listing
import me.him188.ani.app.ui.lang.tv_subscribe_listing_cached
import me.him188.ani.app.ui.lang.tv_subscribe_listing_progress
import me.him188.ani.app.ui.lang.tv_subscribe_more_below
import me.him188.ani.app.ui.lang.tv_subscribe_no_versions
import me.him188.ani.app.ui.lang.tv_subscribe_not_aired
import me.him188.ani.app.ui.lang.tv_subscribe_show_excluded
import me.him188.ani.app.ui.lang.tv_subscribe_version_auto
import me.him188.ani.app.ui.lang.tv_subscribe_version_auto_desc
import me.him188.ani.app.ui.lang.tv_subscribe_version_auto_row
import me.him188.ani.app.ui.lang.tv_subscribe_version_early_days
import me.him188.ani.app.ui.lang.tv_subscribe_version_early_hours
import me.him188.ani.app.ui.lang.tv_subscribe_version_late_days
import me.him188.ani.app.ui.lang.tv_subscribe_version_late_hours
import me.him188.ani.app.ui.lang.tv_subscribe_version_size
import me.him188.ani.app.ui.lang.tv_subscribe_version_upto
import org.jetbrains.compose.resources.stringResource

/** 列表里一行的动作 (原生列表按确定时交给页面) */
internal sealed interface TvSubscribePanelAction {
    /** 播这一集 (本机有的、在下的) */
    data class Play(val episodeId: Int) : TvSubscribePanelAction

    /** 这一集选一条下 (本机没有的), 或换一条 (卡住、没下成的): 开这一集的选版本弹窗 */
    data class Download(val episodeId: Int) : TvSubscribePanelAction

    /** 打开这一集的详情 (长按) */
    data class ShowDetails(val episodeId: Int) : TvSubscribePanelAction

    /** 打开这一集的介绍 (还没播出的集按确定: 剧照、简介, 同继续观看长按的那张) */
    data class ShowIntro(val episodeId: Int) : TvSubscribePanelAction

    /**
     * 列表最上面那行这一部卡住的集 ([attention]): 打开通知中心里这一部那一条, 焦点在第一个操作上
     */
    data class Attend(val attention: TvSubscribeAttention) : TvSubscribePanelAction

    /** 新作通知的详情里通知过的一部作品: 订阅着的进它的详情页, 没订的开它的订阅弹窗 */
    data class OpenWork(val subjectId: Int, val title: String) : TvSubscribePanelAction

    /** 列表最上面那行「已查到版本 · 查看」: 开逐部查看弹窗, 停在这一部 (见 [rememberTvSubscribeReviewRow]) */
    data object Review : TvSubscribePanelAction

    /** 列表最上面那行「自动下载已暂停」: 去能解决它的那一页 (见 [rememberTvSubscribePauseRow]) */
    data class FixPause(val pause: DevicePause) : TvSubscribePanelAction
    data object None : TvSubscribePanelAction
}

/** 每集一行打头的状态图标 */
internal enum class TvPanelIcon { WAITING, QUEUED, FINDING, DOWNLOADING, DONE, PROBLEM, LATE, REMOVED, WATCHED, EARLIER, UNWATCHED }

/** 一格字的颜色: 正文 / 次要 / 第三级 (删了、没找到这类不用管的) / 提醒 */
internal enum class TvPanelTone { Normal, Muted, Faint, Warn }

/** 一行里的一格字, 宽照 [width] 定 */
@Immutable
internal data class TvPanelCell(
    val text: String,
    val width: TvPanelCellWidth = TvPanelCellWidth.WRAP,
    val strong: Boolean = false,
    val tone: TvPanelTone = TvPanelTone.Muted,
)

/** 原生列表的一行 (字都已取好) */
@Immutable
internal sealed interface TvSubscribePanelRow {
    val key: String

    /**
     * 一行一个落点, 确定 = [action], 长按 = [longAction] (有的话); [icon] 打头的状态图标 ([iconTone] 的颜色); [tag] 靠右的一句, 聚焦时换成 [focusHint] (按确定会做什么, 有的话);
     * [entry] = 从上面进来落在这一行 (没有标的落第一行)
     */
    data class Line(
        override val key: String,
        val cells: List<TvPanelCell>,
        val action: TvSubscribePanelAction,
        val tag: TvPanelCell? = null,
        val entry: Boolean = false,
        val focusHint: String? = null,
        val icon: TvPanelIcon? = null,
        val iconTone: TvPanelTone = TvPanelTone.Muted,
        val longAction: TvSubscribePanelAction? = null,
    ) : TvSubscribePanelRow

    /** 一句说明; [loading] 时前面转圈. [focusable] = 能落焦点 (列表里只有它时, 焦点进得来、左右照样换番), 确定没反应 */
    data class Message(override val key: String, val text: String, val loading: Boolean, val focusable: Boolean = false) : TvSubscribePanelRow
}

internal val TvSubscribePanelRow.focusable: Boolean get() = this is TvSubscribePanelRow.Line || this is TvSubscribePanelRow.Message && focusable
internal val TvSubscribePanelRow.isEntry: Boolean get() = this is TvSubscribePanelRow.Line && entry

/** 换版本弹窗里版本那几行的文案 (模板里的占位符算的时候再填) */
@Immutable
internal class TvSubscribeVersionTexts(
    val listing: String,
    val listingCached: String,
    val listed: String,
    val notAired: String,
    val noVersions: String,
    val current: String,
    val auto: String,
    val autoDesc: String,
    val moreBelow: String,
    val upTo: String,
    val size: String,
    val earlyDays: String,
    val earlyHours: String,
    val lateDays: String,
    val lateHours: String,
    /** 「已查 x / y 个源」 */
    val progress: TvCountText = TvCountText(""),
    /** 「显示 / 收起已排除的版本（N）」 */
    val showExcluded: String = "",
    val hideExcluded: String = "",
    /** 多久以前查的: 「刚刚」「N 分钟前」「N 小时前」「N 天前」(见 [tvSubscribeAgo]) */
    val agoNow: String = "",
    val agoMinutes: String = "",
    val agoHours: String = "",
    val agoDays: String = "",
    /** 在查的源被全局的挡停着时写的 (同选版本那三句, 见 [TvSubscribePickingTexts]) */
    val paused: TvSubscribePickingTexts = TvSubscribePickingTexts(),
    /** 最近一次列的时候外站没答上来 ([TvSubscribeVersions.unanswered]), 接在上一次什么时候查的后面: 「刷新失败，下次打开时重试」 */
    val unanswered: String = "",
    /** 外站没答上来、没有上一次的结果 (列表里那一句, 标题下只有本机答的行时也是): 「查找失败，下次打开时重试」 */
    val unansweredFirst: String = "",
    /** 最近一次列的时候部分外站没答上来 ([TvSubscribeVersions.partial]): 「部分数据源刷新失败，下次打开时重试」(不带时间: 几个站的结果新旧不一) */
    val partial: String = "",
    /** 单集的资源列表一条都没有: 「本集暂无可用资源」 */
    val noEpisodeReleases: String = "",
)

@Composable
internal fun rememberTvSubscribeVersionTexts(): TvSubscribeVersionTexts {
    val s = "%1\$s"
    val d = "%1\$d"
    val listing = stringResource(Lang.tv_subscribe_listing)
    val listingCached = stringResource(Lang.tv_subscribe_listing_cached)
    val listed = stringResource(Lang.tv_subscribe_listed)
    val notAired = stringResource(Lang.tv_subscribe_not_aired)
    val noVersions = stringResource(Lang.tv_subscribe_no_versions)
    val current = stringResource(Lang.tv_subscribe_current, s)
    val auto = stringResource(Lang.tv_subscribe_version_auto_row)
    val autoDesc = stringResource(Lang.tv_subscribe_version_auto_desc)
    val moreBelow = stringResource(Lang.tv_subscribe_more_below, d)
    val upTo = stringResource(Lang.tv_subscribe_version_upto, s)
    val size = stringResource(Lang.tv_subscribe_version_size, s)
    val earlyDays = stringResource(Lang.tv_subscribe_version_early_days, d)
    val earlyHours = stringResource(Lang.tv_subscribe_version_early_hours, d)
    val lateDays = stringResource(Lang.tv_subscribe_version_late_days, d)
    val lateHours = stringResource(Lang.tv_subscribe_version_late_hours, d)
    val progress = tvCountText(Res.plurals.tv_subscribe_listing_progress, d, "%2\$d")
    val showExcluded = stringResource(Lang.tv_subscribe_show_excluded, d)
    val hideExcluded = stringResource(Lang.tv_subscribe_hide_excluded, d)
    val agoNow = stringResource(Lang.tv_subscribe_ago_now)
    val agoMinutes = stringResource(Lang.tv_subscribe_ago_minutes, d)
    val agoHours = stringResource(Lang.tv_subscribe_ago_hours, d)
    val agoDays = stringResource(Lang.tv_subscribe_ago_days, d)
    val paused = rememberTvSubscribePickingTexts()
    val unanswered = stringResource(Lang.tv_subscribe_versions_unanswered)
    val unansweredFirst = stringResource(Lang.tv_subscribe_versions_unanswered_first)
    val partial = stringResource(Lang.tv_subscribe_versions_partial)
    val noEpisodeReleases = stringResource(Lang.tv_subscribe_no_episode_releases)
    return remember(listing, current, upTo, earlyDays, progress, showExcluded, auto, agoHours, paused, unanswered, unansweredFirst, partial, noEpisodeReleases) {
        TvSubscribeVersionTexts(
            listing, listingCached, listed, notAired, noVersions, current, auto, autoDesc, moreBelow,
            upTo, size, earlyDays, earlyHours, lateDays, lateHours, progress, showExcluded, hideExcluded,
            agoNow, agoMinutes, agoHours, agoDays, paused, unanswered, unansweredFirst, partial, noEpisodeReleases,
        )
    }
}

/** 填模板里的位置占位符 (`%1$s` / `%1$d` / `%2$…`) */
internal fun tvFill(template: String, vararg args: Any): String {
    var out = template
    args.forEachIndexed { i, arg ->
        val n = i + 1
        out = out.replace("%$n\$s", arg.toString()).replace("%$n\$d", arg.toString())
    }
    return out
}

/**
 * 版本列到哪了 (版本列表标题下那一行): 存着的清单写什么时候查的 (「3 小时前查的」), 在重列时接「正在更新…」; 头一回列写「正在查找版本…」;
 * 在列时接真发请求的源查完了几个 (「已搜索 x / y 个数据源」, 见 [tvSubscribeListingProgress]); 在列的源被没网、内存低这类全局的挡停着时
 * 写为什么 (「内存不足，稍后继续」); 最近一次外站没答上来的 ([TvSubscribeVersions.unanswered]) 写上一次什么时候查的, 接「刷新失败，下次打开时重试」
 * (没列成过而有本机答的行时只写「查找失败，下次打开时重试」; 一行都没有的只在列表里写, 见 [tvSubscribeVersionListRows]); 部分外站没答上来的 ([TvSubscribeVersions.partial]) 只写「部分数据源刷新失败，下次打开时重试」
 * (不带时间: 几个站的结果新旧不一). 整部没查的 (还没开播; 首播过了却没有能查的集, [TvSubscribeVersions.unlisted]) 没有列完的时刻, 不写什么时候查的.
 * [nowMillis] 是此刻.
 */
internal fun tvSubscribeListingText(versions: TvSubscribeVersions, texts: TvSubscribeVersionTexts, nowMillis: Long): String {
    val ago = versions.listedAtMillis.takeIf { it > 0 }?.let { tvSubscribeAgo(nowMillis - it, texts) }
    val paused = when (versions.pausedBy.takeIf { versions.listing }) {
        QueryHold.Offline -> texts.paused.offline
        QueryHold.LowMemory -> texts.paused.lowMemory
        QueryHold.Playing -> texts.paused.playing
        else -> null
    }
    val state = when {
        paused != null -> listOfNotNull(ago?.let { tvFill(texts.listed, it) }, paused).joinToString(" · ")
        ago != null && versions.listing -> tvFill(texts.listingCached, ago)
        versions.listing -> texts.listing
        versions.unanswered && ago != null -> tvFill(texts.listed, ago) + " · " + texts.unanswered
        versions.unanswered && !versions.choices.isEmpty -> texts.unansweredFirst
        versions.partial -> texts.partial
        ago != null -> tvFill(texts.listed, ago)
        else -> ""
    }
    return listOf(state, tvSubscribeListingProgress(versions, texts.progress)).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** 一段时长写成几小时 ([days] 为 false) 或几天 ([days] 为 true), 数是 [amount] (见 [tvSubscribeSpanOf]、[tvSubscribeSpanAround]) */
@Immutable
internal data class TvSubscribeSpan(val amount: Long, val days: Boolean)

/**
 * 已经过了的一段时长 [millis] 写成几小时或几天: 不到 24 小时写小时 (向下取整, 至少 1 小时), 满 24 小时写天 (向下取整).
 * 「第 N 集已延迟 N 天」「已播出 N 天」「N 天前」同一个判法. 估计的、还没到的用 [tvSubscribeSpanAround].
 */
internal fun tvSubscribeSpanOf(millis: Long): TvSubscribeSpan {
    val hours = (millis.coerceAtLeast(0) / HOUR_MILLIS).coerceAtLeast(1)
    return if (hours < 24) TvSubscribeSpan(hours, days = false) else TvSubscribeSpan(hours / 24, days = true)
}

/**
 * 估计的或还没到的一段时长 [millis] 写成几小时或几天: 四舍五入到整小时 (至少 1 小时), 满 24 小时的四舍五入到整天
 * (通常晚 42 小时写 2 天, 写 1 天会让人以为过了一天还没有就是晚了).
 * 「通常播出 N 天后更新」「N 天后查找其他版本」「N 天后提醒」与版本列表里的「通常在电视播出后 N 天更新」同一个判法.
 */
internal fun tvSubscribeSpanAround(millis: Long): TvSubscribeSpan {
    val duration = millis.coerceAtLeast(0)
    val hours = ((duration + HOUR_MILLIS / 2) / HOUR_MILLIS).coerceAtLeast(1)
    return if (hours < 24) TvSubscribeSpan(hours, days = false)
    else TvSubscribeSpan(((duration + DAY_MILLIS / 2) / DAY_MILLIS).coerceAtLeast(1), days = true)
}

private const val HOUR_MILLIS = 3_600_000L
private const val DAY_MILLIS = 24 * HOUR_MILLIS

/**
 * 过了 [elapsedMillis] 是多久以前: 不到 1 分钟「刚刚」, 不到 1 小时「N 分钟前」, 再久照 [tvSubscribeSpanOf] 写「N 小时前」「N 天前」
 */
internal fun tvSubscribeAgo(elapsedMillis: Long, texts: TvSubscribeVersionTexts): String {
    val minutes = elapsedMillis.coerceAtLeast(0) / 60_000
    if (minutes < 1) return texts.agoNow
    if (minutes < 60) return tvFill(texts.agoMinutes, minutes)
    val span = tvSubscribeSpanOf(elapsedMillis)
    return tvFill(if (span.days) texts.agoDays else texts.agoHours, span.amount)
}

/**
 * 在列时真发请求的源查完几个 / 共几个 (按 [template] 写; 照存着的结果出的、开查时就在冷却里的不算, 见 [TvSubscribeVersions.fetching]);
 * 没在列、还没开查、一个源都不用发请求 (全照存着的出) 为空
 */
internal fun tvSubscribeListingProgress(versions: TvSubscribeVersions, template: TvCountText): String {
    if (!versions.listing || versions.fetching <= 0) return ""
    return tvFill(template.of(versions.fetching), versions.fetched, versions.fetching)
}

/**
 * 版本列表里这个版本这一集比电视晚多久 ([delayHours]) 换成记进计划的毫秒数 ([VersionChoice.Pinned.lagMillis]): 比电视早的为负
 * (引擎照它的上下限截, 见 SourcePrepLimits.versionLeadMax); 不知道为 0
 */
internal fun tvSubscribeVersionLagMillis(delayHours: Double?): Long = ((delayHours ?: 0.0) * 3_600_000).toLong()

/** 这个版本这一集比电视早 / 晚多久: 满 24 小时写天, 不到写小时, 四舍五入 ([tvSubscribeSpanAround]) */
internal fun tvSubscribeVersionTiming(delayHours: Double?, texts: TvSubscribeVersionTexts): String {
    delayHours ?: return ""
    val span = tvSubscribeSpanAround((abs(delayHours) * HOUR_MILLIS).toLong())
    val early = delayHours < 0
    return if (span.days) tvFill(if (early) texts.earlyDays else texts.lateDays, span.amount)
    else tvFill(if (early) texts.earlyHours else texts.lateHours, span.amount)
}
