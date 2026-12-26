/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.NewEpisodeNoticeTiming
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SubscriptionBindings
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.ui.foundation.focus.tvWindowInitialFocus
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.tvTouchFocusOnTap
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenu
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenuItem
import me.him188.ani.app.ui.foundation.widgets.aniFocusContainerColor
import me.him188.ani.app.ui.foundation.widgets.aniFocusContentColor
import me.him188.ani.app.ui.foundation.widgets.selectedSemantics
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.settings_media_subtitle_language
import me.him188.ani.app.ui.lang.settings_storage_cache_location
import me.him188.ani.app.ui.lang.settings_subscribe_bind_none
import me.him188.ani.app.ui.lang.settings_subscribe_bind_subscribe
import me.him188.ani.app.ui.lang.settings_subscribe_bind_unsubscribe
import me.him188.ani.app.ui.lang.settings_subscribe_import
import me.him188.ani.app.ui.lang.settings_subscribe_late_action
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait
import me.him188.ani.app.ui.lang.settings_subscribe_new_episode_notice_timing
import me.him188.ani.app.ui.lang.settings_subscribe_no_download_notice
import me.him188.ani.app.ui.lang.settings_subscribe_style_aired
import me.him188.ani.app.ui.lang.settings_subscribe_style_tracked
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_after
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_after_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_after_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_after_mixed
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_series
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_tip
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_tip_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_tip_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_bind_subscribe_label
import me.him188.ani.app.ui.lang.tv_subscribe_guide_bind_subscribe_note
import me.him188.ani.app.ui.lang.tv_subscribe_guide_bind_unsubscribe_label
import me.him188.ani.app.ui.lang.tv_subscribe_guide_bind_unsubscribe_note
import me.him188.ani.app.ui.lang.tv_subscribe_guide_defaults_auto
import me.him188.ani.app.ui.lang.tv_subscribe_guide_defaults_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_download_prefs
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_new_works
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_note
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_step1
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_step1_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_step2
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_step2_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_step3
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_step3_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_step3_started
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_step3_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_step4
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_step4_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_summary_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_import_note
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_download_auto
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_download_auto_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_download_manual
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_download_manual_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_download_tip
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_download_tip_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_aired_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_tip
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_tip_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_wait
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_wait_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_when
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_when_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_aired_desc
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_aired_note
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_aired_note_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_default
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_download
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_download_desc
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_online
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_online_default
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_online_desc
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_online_desc_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_online_note
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_online_note_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_tip
import me.him188.ani.app.ui.lang.tv_subscribe_guide_unsubscribe_after
import me.him188.ani.app.ui.lang.tv_subscribe_guide_unsubscribe_after_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_unsubscribe_tip
import me.him188.ani.app.ui.lang.tv_subscribe_guide_unsubscribe_tip_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_unsubscribe_tip_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_download_behind
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_download_behind_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_download_progress
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_download_progress_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_download_timing_note
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_download_tip
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_download_tip_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_download_tip_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_notice_note
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_page
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_page_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_page_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_tip
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_tip_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_tip_aired_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_tip_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_tip_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_when
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_when_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_when_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_auto
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_auto_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_auto_watched
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_off
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_off_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_prefs
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_prefs_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_tip
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_tip_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_info
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_info_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_info_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_miss
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_miss_head
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_tip
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_tip_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_tip_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_tip_title_aired
import me.him188.ani.app.ui.lang.tv_subscribe_pref_height
import me.him188.ani.app.ui.lang.tv_subscribe_pref_height_custom
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_any
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_kinds
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_min_height
import me.him188.ani.app.ui.lang.tv_subscribe_review_note
import me.him188.ani.app.ui.lang.tv_subscribe_versions_edit_prefs
import me.him188.ani.app.ui.onboarding.ChoiceChip
import me.him188.ani.app.ui.onboarding.onboardingOptionColor
import me.him188.ani.app.ui.settings.tv.subscribeBindingLabel
import me.him188.ani.app.ui.settings.tv.subscribeDefaultClassLabel
import me.him188.ani.app.ui.settings.tv.subscribeDownloadModeLabel
import me.him188.ani.app.ui.settings.tv.subscribeDownloadModes
import me.him188.ani.app.ui.settings.tv.subscribeNoDownloadNoticeLabel
import me.him188.ani.app.ui.settings.tv.subscribeLateActionDescription
import me.him188.ani.app.ui.settings.tv.subscribeLateActionLabel
import me.him188.ani.app.ui.settings.tv.subscribeNoticeTimingLabel
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 订阅引导各步的内容 (产品设计 §15「引导」的步骤表), 照设计稿 960×540 排.
 * 第 1 步三张卡; 中间几步左边示意图 (TvSubscribeGuideMocks.kt) 与提示, 右边几段说明与这一步能改的设置; 最后一步左边小结、右边各项设置一行.
 * 播出提醒那条只有订阅作品、新集提醒、完成三步 (TvSubscribeGuideAiredSteps.kt).
 * 设置改了当场存 (同设置页), 按钮开的弹窗由外面那一层画 ([TvGuideOverlay]).
 */

/** 第 [step] 步的内容 */
@Composable
internal fun TvSubscribeGuideStepContent(
    data: TvGuideData,
    step: TvSubscribeGuideStep,
    route: TvSubscribeGuideRoute,
    actions: TvGuideActions,
) {
    if (step == TvSubscribeGuideStep.START) {
        TvGuideStartStep(data.settings, route, actions)
        return
    }
    if (!route.advanced) {
        TvGuideAiredStepContent(data, step, actions)
        return
    }
    val download = route == TvSubscribeGuideRoute.DOWNLOAD
    when (step) {
        TvSubscribeGuideStep.START -> Unit
        TvSubscribeGuideStep.ADD -> TvGuideAddStep(data, actions)
        TvSubscribeGuideStep.VERSIONS -> if (download) TvGuideReviewStep(data, actions) else TvGuideVersionsStep(data)
        TvSubscribeGuideStep.UPDATES -> if (download) TvGuideDownloadsStep(data, actions) else TvGuideUpdatesStep(data, actions)
        TvSubscribeGuideStep.ISSUES -> TvGuideIssuesStep(data, download, actions)
        TvSubscribeGuideStep.UNSUBSCRIBE -> TvGuideUnsubscribeStep(data, actions)
        TvSubscribeGuideStep.DONE -> TvGuideDoneStep(data, download, actions)
    }
}

/** 说明里的 ①②③ 上标号的颜色 (同示意图上的标号) */
internal fun tvGuideCalloutText(text: String): AnnotatedString = buildAnnotatedString {
    for (char in text) {
        if (char in TV_GUIDE_CALLOUT_MARKS) {
            withStyle(SpanStyle(color = TV_GUIDE_CALLOUT_COLOR, fontWeight = FontWeight.Bold)) { append(char) }
        } else {
            append(char)
        }
    }
}

private const val TV_GUIDE_CALLOUT_MARKS = "①②③④⑤⑥⑦⑧⑨"

// ---- 第 1 步: 你想怎样使用订阅

/**
 * 第 1 步 (标题与说明在页头): 三张路线卡 (播出提醒 / 只在线播放 / 需要自动下载; 后两张是「跟踪版本」), 在卡上按确定选中它
 * ([TvGuideActions.route], 当场改订阅方式); 「需要自动下载」卡里两行「未完结作品 / 已完结作品」的默认下载方式 (首次引导的胶囊 [ChoiceChip]),
 * 按了当场存并选中这张卡 ([TvGuideActions.defaultMode]). 落点在选中的那张卡上.
 */
@Composable
private fun TvGuideStartStep(
    settings: SubscriptionSettings,
    route: TvSubscribeGuideRoute,
    actions: TvGuideActions,
) {
    val scheme = MaterialTheme.colorScheme
    // 平板 (触屏, 屏幕多是 16:10): 卡片照内容高 (几张一样高), 不撑满; 撑满时卡片中间空出一大截. 电视照旧撑满
    val rowModifier = if (LocalTvTouchInputEnabled.current) Modifier.fillMaxWidth().height(IntrinsicSize.Max) else Modifier.fillMaxSize()
    val selectedCard = remember { FocusRequester() }
    // 弹窗窗口拿到焦点时系统把焦点给第一个能落的 (第一张卡), 可能早于选中那张要的焦点: 没有方向的一律改落选中的那张. 从底下按钮按上来的照位置落
    val enterSelected = Modifier
        .focusProperties { onEnter = { if (requestedFocusDirection == FocusDirection.Enter) selectedCard.requestFocus() } }
        .focusGroup()
    Row(rowModifier.then(enterSelected), horizontalArrangement = Arrangement.spacedBy(TV_GUIDE_CARD_GAP)) {
        val downloadCard = remember { FocusRequester() }
        val airingChip = remember { FocusRequester() }
        for (each in TvSubscribeGuideRoute.entries) {
            val weight = when (each) {
                TvSubscribeGuideRoute.AIRED -> 0.9f
                TvSubscribeGuideRoute.ONLINE -> 1f
                TvSubscribeGuideRoute.DOWNLOAD -> 1.1f
            }
            val selected = each == route
            val cardModifier = Modifier.weight(weight).fillMaxHeight().tvWindowInitialFocus(enabled = selected)
                .then(if (selected) Modifier.focusRequester(selectedCard) else Modifier)
            val tracked = stringResource(Lang.settings_subscribe_style_tracked)
            when (each) {
                TvSubscribeGuideRoute.AIRED -> TvGuideRouteCard(
                    Icons.Rounded.NotificationsActive, Lang.settings_subscribe_style_aired, selected, { actions.route(each) }, cardModifier,
                    badge = stringResource(Lang.tv_subscribe_guide_route_default),
                ) {
                    TvGuideCardText(Lang.tv_subscribe_guide_route_aired_desc)
                    Spacer(Modifier.weight(1f))
                    TvGuideCardNote(Lang.tv_subscribe_guide_route_aired_note_title, Lang.tv_subscribe_guide_route_aired_note)
                }

                TvSubscribeGuideRoute.ONLINE -> TvGuideRouteCard(
                    Icons.Rounded.LiveTv, Lang.tv_subscribe_guide_route_online, selected, { actions.route(each) }, cardModifier, tag = tracked,
                ) {
                    // 「不下载作品的新集通知」选了「播出后」: 播出后提醒、播放时查找资源, 不说所选版本更新后提醒
                    TvGuideCardText(
                        if (settings.noDownloadNotice == NoDownloadNotice.AIRED) Lang.tv_subscribe_guide_route_online_desc_aired else Lang.tv_subscribe_guide_route_online_desc,
                    )
                    Spacer(Modifier.weight(1f))
                    TvGuideCardNote(Lang.tv_subscribe_guide_route_online_note_title, Lang.tv_subscribe_guide_route_online_note)
                    TvGuideNote(stringResource(Lang.tv_subscribe_guide_route_online_default))
                }

                TvSubscribeGuideRoute.DOWNLOAD -> TvGuideRouteCard(
                    Icons.Rounded.Download, Lang.tv_subscribe_guide_route_download, selected, { actions.route(each) },
                    cardModifier.focusRequester(downloadCard).focusProperties { down = airingChip }, tag = tracked,
                ) {
                    TvGuideCardText(Lang.tv_subscribe_guide_route_download_desc)
                    Spacer(Modifier.weight(1f))
                    // 垫一层页面的底色: 胶囊与卡同是中性灰, 直接放在卡上看不出来
                    Column(
                        Modifier.fillMaxWidth().background(scheme.background, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(stringResource(Lang.tv_subscribe_guide_defaults_title), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                        for (finished in listOf(false, true)) {
                            val current = settings.defaults.of(finished)
                            // 写哪一类单独一行, 两颗胶囊另起一行 (卡窄时与名字并排放不下); 字长的语言两颗也放不下时折行, 不截字
                            Text(stringResource(subscribeDefaultClassLabel(finished)), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (mode in subscribeDownloadModes) {
                                    val chosen = mode == current
                                    // 卡上按下落第一行选中的那颗, 第一行按上回卡
                                    val chip = Modifier.focusProperties { if (!finished) up = downloadCard }
                                    ChoiceChip(
                                        stringResource(tvGuideDefaultModeLabel(mode)), chosen, enabled = true,
                                        modifier = if (chosen && !finished) chip.focusRequester(airingChip) else chip,
                                    ) { actions.defaultMode(finished, mode) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 「需要自动下载」卡里一颗胶囊写什么: 上面的小标题写了是默认下载方式, 「自动下载」一档用短的一份 (英文 Auto), 两颗排得进一行 */
private fun tvGuideDefaultModeLabel(mode: DownloadMode): StringResource = when (mode) {
    DownloadMode.OFF -> subscribeDownloadModeLabel(mode)
    DownloadMode.AUTO -> Lang.tv_subscribe_guide_defaults_auto
}

/**
 * 一张路线卡, 示焦同首次引导的选项卡: 中性灰底, 聚焦铺主题色、字反色 ([onboardingOptionColor]); 图标与名字, 名字后面一颗小标签
 * ([badge]「默认」, 或 [tag] 这张卡属于哪种订阅方式; 同一行放不下时换到下一行), 选中的右上角打勾; 下面 [content].
 * 按确定选中它. 平板模式 (触屏) 没有焦点可看, 铺色跟选中走 (同 [ChoiceChip]).
 */
@Composable
private fun TvGuideRouteCard(
    icon: ImageVector,
    title: StringResource,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    badge: String? = null,
    tag: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val lit = if (LocalTvTouchInputEnabled.current) selected else focused
    Surface(
        onClick = onClick,
        modifier = modifier.selectedSemantics(selected).onFocusChanged { focused = it.isFocused }.tvTouchFocusOnTap(),
        shape = RoundedCornerShape(12.dp),
        color = onboardingOptionColor(lit),
        contentColor = if (lit) scheme.onPrimary else scheme.onSurface,
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth()) {
                // 右边留出打勾的地方 (没选中也留, 换选中时名字不挪)
                FlowRow(
                    Modifier.padding(end = TV_GUIDE_CARD_CHECK_SPACE),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(Modifier.height(TV_GUIDE_CARD_TITLE_HEIGHT), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(icon, null, Modifier.size(28.dp), tint = if (lit) scheme.onPrimary else scheme.primary)
                        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val label = badge ?: tag
                    if (label != null) {
                        Box(Modifier.height(TV_GUIDE_CARD_TITLE_HEIGHT), contentAlignment = Alignment.CenterStart) {
                            TvGuideCardTag(label, lit, emphasized = badge != null)
                        }
                    }
                }
                if (selected) {
                    Icon(
                        Icons.Rounded.Check, null, Modifier.align(Alignment.TopEnd).padding(top = 4.dp).size(20.dp),
                        tint = if (lit) scheme.onPrimary else scheme.primary,
                    )
                }
            }
            content()
        }
    }
}

/** 路线卡上的一颗小标签: 名字后面的「默认」([emphasized], 主题色一档的底) 与名字下面的订阅方式; 卡聚焦 ([lit]) 时照反色的字压一层淡底 */
@Composable
private fun TvGuideCardTag(text: String, lit: Boolean, emphasized: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val (background, color) = when {
        lit -> scheme.onPrimary.copy(alpha = 0.18f) to scheme.onPrimary
        emphasized -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    Text(
        text, Modifier.background(background, RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 2.dp),
        color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1,
    )
}

@Composable
private fun TvGuideCardText(text: StringResource) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = LocalContentColor.current.copy(alpha = 0.78f))
}

/** 路线卡下半截的一块说明 (主题色一档的底, 左边一个提示图标): 小标题 [title] 与一句 [body] */
@Composable
private fun TvGuideCardNote(title: StringResource, body: StringResource) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(scheme.primaryContainer, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Info, null, Modifier.size(20.dp), tint = scheme.onPrimaryContainer)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), color = scheme.onPrimaryContainer, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(body), color = scheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** 一句小字 (在哪改、默认是什么); 默认照所在那一块的字色压淡 */
@Composable
internal fun TvGuideNote(text: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current.copy(alpha = 0.72f)) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = color)
}

// ---- 第 2～6 步的版式

/** 一段说明: 小标题 [head] (主题色; null = 不写, 只一句时) 与正文 [body] (里面的 ①②③ 上色) */
@Immutable
internal data class TvGuideSection(val head: StringResource?, val body: StringResource)

/** 示意图下面的一块提示: 「提示 · [title]」与一句 [body] */
@Immutable
internal data class TvGuideTip(val title: StringResource, val body: StringResource)

/**
 * 中间几步的版式 (标题与在哪找在页头): 左边一栏 —— 示意图 [mock] (照剩下的高缩放, [TvGuideMockStage])、提示 [tip] (null = 不写);
 * 右边几段说明 [sections] 与这一步能改的 [footer], 放不下时右边这一栏能滚 (焦点到哪滚到哪).
 */
@Composable
internal fun TvGuideStepLayout(
    mock: @Composable () -> Unit,
    tip: TvGuideTip?,
    sections: List<TvGuideSection>,
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(TV_GUIDE_COLUMN_GAP)) {
        Column(Modifier.width(TV_GUIDE_LEFT_WIDTH).fillMaxHeight()) {
            // 示意图照剩下的高缩放, 提示紧跟在它下面
            TvGuideMockStage(Modifier.fillMaxWidth().weight(1f, fill = false)) { mock() }
            if (tip != null) {
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier.fillMaxWidth().background(scheme.secondaryContainer, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Lightbulb, null, Modifier.size(16.dp), tint = scheme.onSecondaryContainer)
                        Text(
                            stringResource(Lang.tv_subscribe_guide_tip, stringResource(tip.title)),
                            color = scheme.onSecondaryContainer, style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Text(tvGuideCalloutText(stringResource(tip.body)), color = scheme.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        TvGuideScrollColumn(Modifier.weight(1f).fillMaxHeight()) {
            for (section in sections) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    section.head?.let { Text(stringResource(it), color = scheme.primary, style = MaterialTheme.typography.labelLarge) }
                    Text(tvGuideCalloutText(stringResource(section.body)), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
            footer()
        }
    }
}

/** 右边一栏: 放不下时能滚 (焦点到哪滚到哪), 下面还有没露出来的时底边渐隐 */
@Composable
private fun TvGuideScrollColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val background = MaterialTheme.colorScheme.background
    Box(modifier) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        if (scroll.canScrollForward) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(TV_GUIDE_FADE_HEIGHT)
                    .background(Brush.verticalGradient(listOf(background.copy(alpha = 0f), background))),
            )
        }
    }
}

/** 右下那一块设置 (浅一档的底) */
@Composable
internal fun TvGuideBox(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

@Composable
internal fun TvGuideBoxTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
}

/** 收藏联动的一张清单 ([subscribe]: 提示订阅 / 提示取消订阅): 一个状态一颗, 可多选, 按了当场存; 另一张勾了的不列 */
@Composable
private fun TvGuideBindingChips(bindings: SubscriptionBindings, subscribe: Boolean, local: Boolean, actions: TvGuideActions) {
    val bound = tvGuideBound(bindings, subscribe)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (type in tvGuideBindableTypes(bindings, subscribe, local)) {
            val checked = type in bound
            ChoiceChip(stringResource(subscribeBindingLabel(type)), checked, enabled = true) { actions.binding(type, subscribe, !checked) }
        }
    }
}

/** 开一个弹窗的按钮 (字后面「›」) */
@Composable
internal fun TvGuideOpens(label: StringResource, onClick: () -> Unit) {
    TvSubscribeChip(stringResource(label), selected = false, role = TvSubscribeChipRole.OPENS, onClick = onClick)
}

// ---- 第 2 步: 订阅作品

@Composable
private fun TvGuideAddStep(data: TvGuideData, actions: TvGuideActions) {
    TvGuideStepLayout(
        mock = { TvGuideSubscribeDialogMock(tvSubscribeReviewNoteOf(data.settings) ?: Lang.tv_subscribe_review_note) },
        tip = TvGuideTip(Lang.tv_subscribe_guide_add_tip_title, if (LocalTvTouchInputEnabled.current) Lang.tv_subscribe_guide_add_tip_touch else Lang.tv_subscribe_guide_add_tip),
        sections = listOf(
            // 同系列与新作通知一句话讲完 (对着示意图的 ①②), 不写小标题
            TvGuideSection(null, Lang.tv_subscribe_guide_add_series),
            // 新订的都照「播出后」通知时写播出后通知, 不写查版本; 一类下载一类不下时两样都写
            TvGuideSection(
                Lang.tv_subscribe_guide_add_after_head,
                when (tvSubscribeNewAiredOnly(data.settings)) {
                    true -> Lang.tv_subscribe_guide_add_after_aired
                    null -> Lang.tv_subscribe_guide_add_after_mixed
                    false -> Lang.tv_subscribe_guide_add_after
                },
            ),
        ),
    ) {
        TvGuideSubscribeBindingBox(data, actions, Lang.tv_subscribe_guide_bind_subscribe_note)
    }
}

/** 订阅作品那一步右下: 提示订阅的收藏状态 (多选胶囊, 下面一句 [note] 写改了收藏会怎样) 与「导入收藏 ›」 */
@Composable
internal fun TvGuideSubscribeBindingBox(data: TvGuideData, actions: TvGuideActions, note: StringResource) {
    TvGuideBox {
        TvGuideBoxTitle(stringResource(Lang.tv_subscribe_guide_bind_subscribe_label))
        data.bindings?.let { TvGuideBindingChips(it, subscribe = true, data.local, actions) }
        TvGuideNote(stringResource(note))
        TvGuideImportRow(actions)
    }
}

/** 「导入收藏 ›」与后面一句 */
@Composable
internal fun TvGuideImportRow(actions: TvGuideActions) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TvGuideOpens(Lang.settings_subscribe_import) { actions.overlay(TvGuideOverlay.IMPORT) }
        TvGuideNote(stringResource(Lang.tv_subscribe_guide_import_note))
    }
}

// ---- 第 3 步: 查看版本

@Composable
private fun TvGuideVersionsStep(data: TvGuideData) {
    // 第 4 步选了「播出后」再回来: 示意图照旧是「找到资源后」的版本通知, 说明写收不到这条; 提示换成怎样才收得到, 不列处理没找到版本的那一段
    val aired = data.settings.noDownloadNotice == NoDownloadNotice.AIRED
    TvGuideStepLayout(
        mock = { TvGuideVersionsNoticeMock() },
        tip = if (aired) {
            TvGuideTip(Lang.tv_subscribe_guide_versions_online_tip_title_aired, Lang.tv_subscribe_guide_versions_online_tip_aired)
        } else {
            TvGuideTip(Lang.tv_subscribe_guide_versions_online_tip_title, Lang.tv_subscribe_guide_versions_online_tip)
        },
        sections = listOfNotNull(
            TvGuideSection(
                Lang.tv_subscribe_guide_versions_online_info_head,
                if (aired) Lang.tv_subscribe_guide_versions_online_info_aired else Lang.tv_subscribe_guide_versions_online_info,
            ),
            TvGuideSection(Lang.tv_subscribe_guide_versions_online_miss_head, Lang.tv_subscribe_guide_versions_online_miss).takeIf { !aired },
        ),
    )
}

/** 第 3 步 (需要自动下载): 页上列下载那套此刻的资源类型、最低分辨率、字幕语言, 下面「更改版本偏好 ›」 */
@Composable
private fun TvGuideReviewStep(data: TvGuideData, actions: TvGuideActions) {
    TvGuideStepLayout(
        mock = { TvGuideReviewMock() },
        tip = TvGuideTip(Lang.tv_subscribe_guide_versions_download_tip_title, Lang.tv_subscribe_guide_versions_download_tip),
        sections = listOf(
            TvGuideSection(
                Lang.tv_subscribe_guide_versions_download_auto_head,
                if (data.settings.downloadWatched) Lang.tv_subscribe_guide_versions_download_auto_watched else Lang.tv_subscribe_guide_versions_download_auto,
            ),
            TvGuideSection(Lang.tv_subscribe_guide_versions_download_prefs_head, Lang.tv_subscribe_guide_versions_download_prefs),
            TvGuideSection(Lang.tv_subscribe_guide_versions_download_off_head, Lang.tv_subscribe_guide_versions_download_off),
        ),
    ) {
        data.downloadMedia?.let { media ->
            TvGuideBox {
                val any = stringResource(Lang.tv_subscribe_prefs_any)
                val kindLabels = rememberTvSubscribeKindLabels()
                val subtitleLabels = TV_SUBSCRIBE_SUBTITLE_LANGUAGES.associate { (id, label) -> id to stringResource(label) }
                TvGuidePrefLine(stringResource(Lang.tv_subscribe_prefs_kinds), media.kinds?.joinToString(stringResource(Lang.list_separator)) { kindLabels[it].orEmpty() } ?: any)
                TvGuidePrefLine(stringResource(Lang.tv_subscribe_prefs_min_height), tvGuideHeightText(media))
                TvGuidePrefLine(stringResource(Lang.settings_media_subtitle_language), media.subtitles?.joinToString(stringResource(Lang.list_separator)) { subtitleLabels[it] ?: it } ?: any)
            }
        }
        TvGuideOpens(Lang.tv_subscribe_versions_edit_prefs) { actions.overlay(TvGuideOverlay.PREFS) }
    }
}

/** 最低分辨率的字: 设置里排成别的样子的写「已自定义」, 不限的写「不限」 */
@Composable
private fun tvGuideHeightText(media: TvSubscribeMediaPrefs): String = when {
    media.customResolutions -> stringResource(Lang.tv_subscribe_pref_height_custom)
    media.minHeight > 0 -> stringResource(Lang.tv_subscribe_pref_height, tvSubscribeHeightLabel(media.minHeight))
    else -> stringResource(Lang.tv_subscribe_prefs_any)
}

@Composable
private fun TvGuidePrefLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.width(TV_GUIDE_PREF_LABEL_WIDTH), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
    }
}

// ---- 第 4 步: 新集通知

/**
 * 第 4 步 (只在线播放): 不下载作品的新集通知 (二选一, 按了当场存; 下面一句写「播出后」少查资源、通知时可能还不能播).
 * 选了「播出后」时提示与订阅页那一段跟着换: 按通知是去查资源播放, 侧边栏数的是播出了没看的
 */
@Composable
private fun TvGuideUpdatesStep(data: TvGuideData, actions: TvGuideActions) {
    val aired = data.settings.noDownloadNotice == NoDownloadNotice.AIRED
    val touch = LocalTvTouchInputEnabled.current
    TvGuideStepLayout(
        mock = { TvGuideSubscriptionsPageMock(aired) },
        tip = TvGuideTip(
            Lang.tv_subscribe_guide_updates_online_tip_title,
            when {
                aired && touch -> Lang.tv_subscribe_guide_updates_online_tip_aired_touch
                aired -> Lang.tv_subscribe_guide_updates_online_tip_aired
                touch -> Lang.tv_subscribe_guide_updates_online_tip_touch
                else -> Lang.tv_subscribe_guide_updates_online_tip
            },
        ),
        sections = listOf(
            TvGuideSection(
                Lang.tv_subscribe_guide_updates_online_page_head,
                if (aired) Lang.tv_subscribe_guide_updates_online_page_aired else Lang.tv_subscribe_guide_updates_online_page,
            ),
            // 「播出后」每集播出就通知, 不要求看完前面的剧集
            TvGuideSection(
                Lang.tv_subscribe_guide_updates_online_when_head,
                if (aired) Lang.tv_subscribe_guide_updates_online_when_aired else Lang.tv_subscribe_guide_updates_online_when,
            ),
        ),
    ) {
        TvGuideBox {
            TvGuideBoxTitle(stringResource(Lang.settings_subscribe_no_download_notice))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (notice in NoDownloadNotice.entries) {
                    ChoiceChip(stringResource(subscribeNoDownloadNoticeLabel(notice)), notice == data.settings.noDownloadNotice, enabled = true) {
                        actions.noDownloadNotice(notice)
                    }
                }
            }
            TvGuideNote(stringResource(Lang.tv_subscribe_guide_updates_online_notice_note))
        }
    }
}

/** 第 4 步 (需要自动下载): 新集通知时间 (二选一, 按了当场存), 下面「缓存位置 ›」 */
@Composable
private fun TvGuideDownloadsStep(data: TvGuideData, actions: TvGuideActions) {
    TvGuideStepLayout(
        mock = { TvGuideSubscriptionDetailsMock() },
        tip = TvGuideTip(Lang.tv_subscribe_guide_updates_download_tip_title, if (LocalTvTouchInputEnabled.current) Lang.tv_subscribe_guide_updates_download_tip_touch else Lang.tv_subscribe_guide_updates_download_tip),
        sections = listOf(
            TvGuideSection(Lang.tv_subscribe_guide_updates_download_progress_head, Lang.tv_subscribe_guide_updates_download_progress),
            TvGuideSection(Lang.tv_subscribe_guide_updates_download_behind_head, Lang.tv_subscribe_guide_updates_download_behind),
        ),
    ) {
        TvGuideBox {
            TvGuideBoxTitle(stringResource(Lang.settings_subscribe_new_episode_notice_timing))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (timing in NewEpisodeNoticeTiming.entries) {
                    ChoiceChip(stringResource(subscribeNoticeTimingLabel(timing)), timing == data.settings.newEpisodeNoticeTiming, enabled = true) {
                        actions.noticeTiming(timing)
                    }
                }
            }
            TvGuideNote(stringResource(Lang.tv_subscribe_guide_updates_download_timing_note))
        }
        TvGuideOpens(Lang.settings_storage_cache_location) { actions.overlay(TvGuideOverlay.CACHE) }
    }
}

// ---- 第 5 步: 常见问题

/**
 * 第 5 步: 更新延迟 (需要自动下载 [download] 时连同下载失败); 下面「断更等待时间 ›」, 需要自动下载的先列「当前版本断更时」(二选一, 按了当场存, 下面写选着的那一档的后果),
 * 最后另有「更改版本偏好 ›」. 示意图里的那一条跟着选的换
 */
@Composable
private fun TvGuideIssuesStep(data: TvGuideData, download: Boolean, actions: TvGuideActions) {
    val lateAction = data.settings.lateAction
    TvGuideStepLayout(
        mock = { TvGuideLateNoticeMock(download, waitsForVersion = !download || lateAction == LateAction.NOTIFY) },
        tip = if (download) {
            TvGuideTip(Lang.tv_subscribe_guide_issues_download_tip_title, Lang.tv_subscribe_guide_issues_download_tip)
        } else {
            TvGuideTip(Lang.tv_subscribe_guide_issues_online_tip_title, Lang.tv_subscribe_guide_issues_online_tip)
        },
        sections = if (download) {
            listOf(
                TvGuideSection(Lang.tv_subscribe_guide_issues_download_auto_head, Lang.tv_subscribe_guide_issues_download_auto),
                TvGuideSection(Lang.tv_subscribe_guide_issues_download_manual_head, Lang.tv_subscribe_guide_issues_download_manual),
            )
        } else {
            listOf(
                TvGuideSection(Lang.tv_subscribe_guide_issues_online_when_head, Lang.tv_subscribe_guide_issues_online_when),
                TvGuideSection(Lang.tv_subscribe_guide_issues_online_wait_head, Lang.tv_subscribe_guide_issues_online_wait),
                TvGuideSection(Lang.tv_subscribe_guide_issues_online_aired_head, Lang.tv_subscribe_guide_issues_online_aired),
            )
        },
    ) {
        if (download) {
            TvGuideBox {
                TvGuideBoxTitle(stringResource(Lang.settings_subscribe_late_action))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (action in LateAction.entries) {
                        ChoiceChip(stringResource(subscribeLateActionLabel(action)), action == lateAction, enabled = true) { actions.lateAction(action) }
                    }
                }
                TvGuideNote(stringResource(subscribeLateActionDescription(lateAction)))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvGuideOpens(Lang.settings_subscribe_late_wait) { actions.overlay(TvGuideOverlay.LATE_WAIT) }
            if (download) TvGuideOpens(Lang.tv_subscribe_versions_edit_prefs) { actions.overlay(TvGuideOverlay.PREFS) }
        }
    }
}

// ---- 第 6 步: 取消订阅

@Composable
private fun TvGuideUnsubscribeStep(data: TvGuideData, actions: TvGuideActions) {
    TvGuideStepLayout(
        mock = { TvGuideUnsubscribeMock() },
        tip = TvGuideTip(Lang.tv_subscribe_guide_unsubscribe_tip_title, if (LocalTvTouchInputEnabled.current) Lang.tv_subscribe_guide_unsubscribe_tip_touch else Lang.tv_subscribe_guide_unsubscribe_tip),
        sections = listOf(TvGuideSection(Lang.tv_subscribe_guide_unsubscribe_after_head, Lang.tv_subscribe_guide_unsubscribe_after)),
    ) {
        TvGuideBox {
            TvGuideBoxTitle(stringResource(Lang.tv_subscribe_guide_bind_unsubscribe_label))
            data.bindings?.let { TvGuideBindingChips(it, subscribe = false, data.local, actions) }
            TvGuideNote(stringResource(Lang.tv_subscribe_guide_bind_unsubscribe_note))
        }
    }
}

// ---- 第 7 步: 确认订阅设置

/**
 * 第 7 步: 左边「订阅一部作品的流程」四步小结与新作通知; 右边标题、一句说明、设置各一行 (行尾写此刻的值, 选中就地改: 二选一的下拉菜单,
 * 版本偏好、断更等待时间、收藏联动开弹窗), 下面一句之后在哪改. 「下载偏好」「新集通知时间」「当前版本断更时」只在需要自动下载 ([download]) 时列,
 * 「不下载作品的新集通知」只在只在线播放时列.
 */
@Composable
private fun TvGuideDoneStep(data: TvGuideData, download: Boolean, actions: TvGuideActions) {
    val settings = data.settings
    // 平板模式 (触屏) 没有确定键: 第 1、3 条换成点按的说法. 第 2–4 条跟着右边的设置换: 只在线播放选了「播出后」写播出后通知、不查版本、不提醒更新延迟;
    // 需要自动下载选了「开始下载时」写开始下载就通知
    val touch = LocalTvTouchInputEnabled.current
    // 两类作品默认都不下载、选了「播出后」(两条路线都看此刻的设置, 见 tvSubscribeNewAiredOnly)
    val aired = tvSubscribeNewAiredOnly(settings) == true
    val started = download && settings.newEpisodeNoticeTiming == NewEpisodeNoticeTiming.DOWNLOAD_STARTED
    val steps = listOf(
        if (touch) Lang.tv_subscribe_guide_done_step1_touch else Lang.tv_subscribe_guide_done_step1,
        if (aired) Lang.tv_subscribe_guide_done_step2_aired else Lang.tv_subscribe_guide_done_step2,
        when {
            aired -> Lang.tv_subscribe_guide_done_step3_aired
            started -> Lang.tv_subscribe_guide_done_step3_started
            touch -> Lang.tv_subscribe_guide_done_step3_touch
            else -> Lang.tv_subscribe_guide_done_step3
        },
        if (aired) Lang.tv_subscribe_guide_done_step4_aired else Lang.tv_subscribe_guide_done_step4,
    )
    TvGuideDoneLayout(steps, extra = Lang.tv_subscribe_guide_done_new_works, footer = { TvGuideNote(stringResource(Lang.tv_subscribe_guide_done_note)) }) {
        for (finished in listOf(false, true)) {
            TvGuideChoiceRow(
                stringResource(subscribeDefaultClassLabel(finished)), subscribeDownloadModes, settings.defaults.of(finished),
                label = { stringResource(subscribeDownloadModeLabel(it)) },
            ) { mode -> actions.defaultMode(finished, mode) }
        }
        if (download) {
            TvGuideSettingRow(
                stringResource(Lang.tv_subscribe_guide_done_download_prefs),
                data.downloadMedia?.let { tvGuidePrefsSummary(it) }.orEmpty(),
            ) { actions.overlay(TvGuideOverlay.PREFS) }
            TvGuideChoiceRow(
                stringResource(Lang.settings_subscribe_new_episode_notice_timing), NewEpisodeNoticeTiming.entries, settings.newEpisodeNoticeTiming,
                label = { stringResource(subscribeNoticeTimingLabel(it)) },
            ) { timing -> actions.noticeTiming(timing) }
        } else {
            TvGuideChoiceRow(
                stringResource(Lang.settings_subscribe_no_download_notice), NoDownloadNotice.entries, settings.noDownloadNotice,
                label = { stringResource(subscribeNoDownloadNoticeLabel(it)) },
            ) { notice -> actions.noDownloadNotice(notice) }
        }
        TvGuideSettingRow(stringResource(Lang.settings_subscribe_late_wait), tvGuideLateWaitSummary(settings)) { actions.overlay(TvGuideOverlay.LATE_WAIT) }
        if (download) {
            TvGuideChoiceRow(
                stringResource(Lang.settings_subscribe_late_action), LateAction.entries, settings.lateAction,
                label = { stringResource(subscribeLateActionLabel(it)) },
            ) { action -> actions.lateAction(action) }
        }
        TvGuideBindingRows(data, actions)
    }
}

/**
 * 最后一步的版式: 左边「订阅一部作品的流程」小结 [summary] (一条一个序号; [extra] 不为 null 时最后多一条「+」), 右边设置各一行 [rows]
 * (垫一块底, 放不下时能滚), 下面 [footer].
 */
@Composable
internal fun TvGuideDoneLayout(
    summary: List<StringResource>,
    extra: StringResource?,
    footer: @Composable ColumnScope.() -> Unit,
    rows: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(TV_GUIDE_COLUMN_GAP)) {
        // 左边小结: 电视上撑满一栏高; 平板 (触屏) 照内容高, 不然下面空一大截
        val summaryHeight = if (LocalTvTouchInputEnabled.current) Modifier else Modifier.fillMaxHeight()
        Column(
            Modifier.width(TV_GUIDE_LEFT_WIDTH).then(summaryHeight).background(scheme.surfaceContainer, RoundedCornerShape(14.dp)).padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(Lang.tv_subscribe_guide_done_summary_head), style = MaterialTheme.typography.titleMedium)
            summary.forEachIndexed { index, text -> TvGuideSummaryLine((index + 1).toString(), stringResource(text), scheme.primary, scheme.onPrimary) }
            extra?.let { TvGuideSummaryLine("+", stringResource(it), scheme.outline, scheme.surface) }
        }
        TvGuideScrollColumn(Modifier.weight(1f).fillMaxHeight()) {
            // 底色比下拉菜单 (surfaceContainerHigh, 不画阴影) 暗一档: 同色时菜单与这一块融成一片, 菜单项像直接压在各行上
            Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer, RoundedCornerShape(10.dp)).padding(4.dp), content = rows)
            footer()
        }
    }
}

/** 最后一步两张收藏状态清单各一行 (行尾写勾着的, 按确定开勾选弹窗) */
@Composable
internal fun TvGuideBindingRows(data: TvGuideData, actions: TvGuideActions) {
    for (subscribe in listOf(true, false)) {
        TvGuideSettingRow(
            stringResource(if (subscribe) Lang.settings_subscribe_bind_subscribe else Lang.settings_subscribe_bind_unsubscribe),
            data.bindings?.let { tvGuideBindingSummary(it, subscribe, data.local) }.orEmpty(),
        ) { actions.overlay(if (subscribe) TvGuideOverlay.BIND_SUBSCRIBE else TvGuideOverlay.BIND_UNSUBSCRIBE) }
    }
}

/** 小结里的一行: 圆里写 [mark], 后面一句 */
@Composable
private fun TvGuideSummaryLine(mark: String, text: String, markColor: Color, markText: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(22.dp).background(markColor, CircleShape), contentAlignment = Alignment.Center) {
            Text(mark, color = markText, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

/** 「BT、网盘 · 1080P 及以上」(第 7 步「下载偏好」行尾) */
@Composable
private fun tvGuidePrefsSummary(media: TvSubscribeMediaPrefs): String {
    val kindLabels = rememberTvSubscribeKindLabels()
    val kinds = media.kinds?.joinToString(stringResource(Lang.list_separator)) { kindLabels[it].orEmpty() } ?: stringResource(Lang.tv_subscribe_prefs_any)
    return "$kinds · ${tvGuideHeightText(media)}"
}

/** 收藏联动一张清单勾着的几个状态, 按清单的先后; 都没勾写「未选择」 */
@Composable
private fun tvGuideBindingSummary(bindings: SubscriptionBindings, subscribe: Boolean, local: Boolean): String {
    val bound = tvGuideBound(bindings, subscribe)
    val listed = tvGuideBindableTypes(bindings, subscribe, local).filter { it in bound }
    return if (listed.isEmpty()) stringResource(Lang.settings_subscribe_bind_none) else listed.map { stringResource(subscribeBindingLabel(it)) }.joinToString(stringResource(Lang.list_separator))
}

/**
 * 第 7 步的一行: 左边名字, 右边此刻的值与「›」, 一行放不下时值另起一行写在名字下面 (都写全, 不截字); 聚焦铺实底 (同菜单的聚焦), 实底就是整行 (不留 Material 的最小点击高度:
 * 留了的话行与行之间空出一截, 实底只占中间一条). 按确定 [onClick].
 */
@Composable
internal fun TvGuideSettingRow(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val container = aniFocusContainerColor()
    val content = aniFocusContentColor()
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            shape = RoundedCornerShape(8.dp),
            color = if (focused) container else Color.Transparent,
            contentColor = if (focused) content else LocalContentColor.current,
        ) {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = TV_GUIDE_ROW_PADDING_V),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(label, Modifier.padding(end = TV_GUIDE_ROW_VALUE_GAP), style = MaterialTheme.typography.bodyMedium)
                Text("$value ›", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** 第 7 步二选一的一行: 按确定在这一行下面弹下拉菜单, 当前那档打勾, 选了当场存 */
@Composable
private fun <T> TvGuideChoiceRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TvGuideSettingRow(title, label(selected)) { expanded = true }
        AniDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            for (option in options) {
                AniDropdownMenuItem(
                    text = { Text(label(option)) },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                    selected = option == selected,
                )
            }
        }
    }
}

/** 第 7 步一行里名字与值之间至少空这么多 */
private val TV_GUIDE_ROW_VALUE_GAP: Dp = 16.dp

/** 第 7 步一行的上下内边距 (聚焦的实底就这么高) */
private val TV_GUIDE_ROW_PADDING_V: Dp = 10.dp

/** 左边一栏 (示意图与提示) 多宽、两栏之间 (同首次引导的两栏) */
private val TV_GUIDE_LEFT_WIDTH: Dp = 400.dp
private val TV_GUIDE_COLUMN_GAP: Dp = 40.dp

/** 第 1 步路线卡之间 */
private val TV_GUIDE_CARD_GAP: Dp = 16.dp

/** 路线卡名字那一行多高 (同图标), 右边给打勾留多宽 */
private val TV_GUIDE_CARD_TITLE_HEIGHT: Dp = 28.dp
private val TV_GUIDE_CARD_CHECK_SPACE: Dp = 26.dp

/** 右边一栏放不下时底边渐隐多高 */
private val TV_GUIDE_FADE_HEIGHT: Dp = 28.dp

/** 第 3 步版本偏好那几行左边的名字 */
private val TV_GUIDE_PREF_LABEL_WIDTH: Dp = 84.dp
