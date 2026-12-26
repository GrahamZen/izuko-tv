/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.NewEpisodeNoticeTiming
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.SubscriptionBindings
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.ui.foundation.focus.rememberTvFocusScope
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.TvHeroButton
import me.him188.ani.app.ui.foundation.tv.TvTouchDialogSystemBars
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_subscribe_style_aired_confirm
import me.him188.ani.app.ui.lang.settings_subscribe_style_aired_confirm_action
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_how_touch
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_confirm_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_done_subtitle
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_aired_reminders_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_subtitle
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_finish
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_download_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_download_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_next
import me.him188.ani.app.ui.lang.tv_subscribe_guide_prev
import me.him188.ani.app.ui.lang.tv_subscribe_guide_start_subtitle
import me.him188.ani.app.ui.lang.tv_subscribe_guide_start_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_add
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_done
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_issues
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_start
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_unsubscribe
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_updates
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_versions
import me.him188.ani.app.ui.lang.tv_subscribe_guide_tracked_meaning
import me.him188.ani.app.ui.lang.tv_subscribe_guide_unsubscribe_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_download_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_download_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_updates_online_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_download_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_versions_online_title
import me.him188.ani.app.ui.lang.tv_subscribe_onboarding_skip
import me.him188.ani.app.ui.onboarding.OnboardingSurface
import me.him188.ani.app.ui.onboarding.onboardingDialogProperties
import me.him188.ani.app.ui.onboarding.StepHeader
import me.him188.ani.app.ui.settings.tv.StorageGuideDialog
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** 引导怎么结束的 (见 [TvSubscribeFlow.onboardingDone]) */
internal enum class TvSubscribeOnboardingOutcome {
    /** 最后一步按了「完成」 */
    FINISHED,

    /** 按了「跳过」或在第 1 步按返回: 各步改的照存着 (改了当场就存了); 引导自己出现的那几次提示之后去哪设置, 见 [remindsLater] */
    LATER,
}

/**
 * 引导第 1 步选的路线 (产品设计 §15「引导」), 也就是订阅方式: [AIRED]「播出提醒」(基础订阅, 四步), [ONLINE]「只在线播放」与
 * [DOWNLOAD]「需要自动下载」是「跟踪版本」(高级订阅) 的两种用法 (七步, 第 3～5 步各讲一套).
 */
internal enum class TvSubscribeGuideRoute {
    AIRED,
    ONLINE,
    DOWNLOAD,
    ;

    /** 是「跟踪版本」(高级订阅) 的路线 */
    val advanced: Boolean get() = this != AIRED

    /** 这条路线走的几步 (顶上一排进度照它写) */
    val steps: List<TvSubscribeGuideStep> get() = if (advanced) TvSubscribeGuideStep.entries else TV_SUBSCRIBE_GUIDE_AIRED_STEPS

    /** [step] 的下一步; 最后一步、不在这条路线上的为 null */
    fun next(step: TvSubscribeGuideStep): TvSubscribeGuideStep? = steps.indexOf(step).let { if (it < 0) null else steps.getOrNull(it + 1) }

    /** [step] 的上一步; 第 1 步、不在这条路线上的为 null */
    fun previous(step: TvSubscribeGuideStep): TvSubscribeGuideStep? = steps.indexOf(step).let { if (it <= 0) null else steps[it - 1] }
}

/**
 * 引导的各步: 跟踪版本走全部七步; 播出提醒走开始、[ADD]、[UPDATES]、完成四步, 进度里叫「订阅作品」「新集提醒」([aired]).
 */
internal enum class TvSubscribeGuideStep(private val label: StringResource, private val aired: StringResource = label) {
    START(Lang.tv_subscribe_guide_step_start),
    ADD(Lang.tv_subscribe_guide_step_add, Lang.tv_subscribe_guide_add_title),
    VERSIONS(Lang.tv_subscribe_guide_step_versions),
    UPDATES(Lang.tv_subscribe_guide_step_updates, Lang.tv_subscribe_guide_aired_reminders_title),
    ISSUES(Lang.tv_subscribe_guide_step_issues),
    UNSUBSCRIBE(Lang.tv_subscribe_guide_step_unsubscribe),
    DONE(Lang.tv_subscribe_guide_step_done),
    ;

    /** 走 [route] 时进度里这一步的名字 */
    fun labelOn(route: TvSubscribeGuideRoute): StringResource = if (route.advanced) label else aired
}

private val TV_SUBSCRIBE_GUIDE_AIRED_STEPS =
    listOf(TvSubscribeGuideStep.START, TvSubscribeGuideStep.ADD, TvSubscribeGuideStep.UPDATES, TvSubscribeGuideStep.DONE)

/**
 * 一打开选中哪条路线: 基础订阅选「播出提醒」; 高级订阅里两类作品的默认下载方式有「自动下载」的选「需要自动下载」, 否则「只在线播放」
 */
internal fun tvSubscribeGuideRouteOf(settings: SubscriptionSettings): TvSubscribeGuideRoute {
    val defaults = settings.defaults
    return when {
        !settings.advancedOn -> TvSubscribeGuideRoute.AIRED
        defaults.of(false) == DownloadMode.AUTO || defaults.of(true) == DownloadMode.AUTO -> TvSubscribeGuideRoute.DOWNLOAD
        else -> TvSubscribeGuideRoute.ONLINE
    }
}

/** 引导里盖在上面的弹窗: 按钮开的、第 7 步就地改的 */
internal enum class TvGuideOverlay {
    /** 导入收藏 (同设置里的: 确认后当场订上) */
    IMPORT,

    /** 版本偏好, 停在「下载」那栏 */
    PREFS,
    LATE_WAIT,

    /** 「缓存放在哪」引导 (设置「存储」里「缓存位置」那一个) */
    CACHE,
    BIND_SUBSCRIBE,
    BIND_UNSUBSCRIBE,
}

/**
 * 引导页上显示的设置: 此刻存着的 [settings] (默认下载方式、新集通知时间、断更等待时间), 收藏联动 [bindings] 与下载那套版本偏好 [downloadMedia]
 * (读出来之前为 null, 那几处先不画), 当前用户档是不是本地档 [local] (提示取消订阅那张清单多一个「取消收藏」).
 */
@Immutable
internal data class TvGuideData(
    val settings: SubscriptionSettings,
    val bindings: SubscriptionBindings?,
    val downloadMedia: TvSubscribeMediaPrefs?,
    val local: Boolean,
)

/** 引导页上的操作: 改了当场存的几项、开盖在上面的弹窗、换步与结束 */
internal interface TvGuideActions {
    /**
     * 第 1 步在卡上按了确定: 当场改成那张卡的订阅方式 (改成播出提醒时有自动下载的订阅先确认); 只在线播放把两类都设成不下载,
     * 从别的卡换到需要自动下载时把未完结作品设成自动下载
     */
    fun route(route: TvSubscribeGuideRoute)

    /** 「需要自动下载」卡里 (同时改成跟踪版本、选中这张卡)、第 7 步改了一类作品的默认下载方式 */
    fun defaultMode(finished: Boolean, mode: DownloadMode)

    fun noticeTiming(timing: NewEpisodeNoticeTiming)

    /** 第 5 步 (需要自动下载)、第 7 步改了「当前版本断更时」 */
    fun lateAction(action: LateAction)

    /** 第 4 步 (只在线播放)、第 7 步改了「不下载作品的新集通知」 */
    fun noDownloadNotice(notice: NoDownloadNotice)

    /** 收藏联动的一张清单 ([subscribe]) 勾上或去掉 [type] */
    fun binding(type: UnifiedCollectionType, subscribe: Boolean, checked: Boolean)

    fun overlay(overlay: TvGuideOverlay)

    /** 「跳过」 */
    fun skip()

    /** 「上一步」 */
    fun previous()

    /** 右下的主按钮: 下一步 / 完成 */
    fun primary()
}

/**
 * 订阅的引导 (产品设计 §15「引导」): 全屏, 分步讲订阅一部作品会经过哪些界面; 第 1 步选订阅方式与路线 ([TvSubscribeGuideRoute]),
 * 后面照路线走. 各步改的设置当场存 (同设置页); 跟踪版本那两条的「完成」记下走完了 ([TvSubscribeModel.finishOnboarding]),
 * 播出提醒那条的「完成」、「跳过」与第 1 步上按返回记下看过第 1 页 ([TvSubscribeModel.markIntroduced]); 两样都把此刻的订阅方式记成选定的.
 * 返回键退回上一步. 外框同首次引导 ([OnboardingSurface]). 窗口画出来、进场动画放完时 [onShown]
 * (从「本版新功能」接过来时, 那一页等到这时才撤); 结果存好再 [onDone].
 */
@Composable
internal fun TvSubscribeOnboardingDialog(
    model: TvSubscribeModel,
    request: TvSubscribeOnboardingRequest,
    onShown: () -> Unit = {},
    onDone: (TvSubscribeOnboardingOutcome) -> Unit,
) {
    val config by model.config.collectAsState()
    val bindingsFlow = remember { model.bindings }
    val bindings by bindingsFlow.collectAsState(null)
    val downloadPrefs by model.downloadPrefs.collectAsState()
    // 第 1 步照订阅方式与默认下载方式选卡: 读出来之前不画
    val settings = config ?: return
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(TvSubscribeGuideStep.START) }
    var routeState by remember { mutableStateOf(tvSubscribeGuideRouteOf(settings)) }
    var overlayState by remember { mutableStateOf<TvGuideOverlay?>(null) }
    // 改成播出提醒前的确认: 有几部开着自动下载 (null = 没在问)
    var airedConfirm by remember { mutableStateOf<Int?>(null) }
    var ending by remember { mutableStateOf(false) }
    val end: (TvSubscribeOnboardingOutcome) -> Unit = { outcome ->
        if (!ending) {
            ending = true
            scope.launch {
                when {
                    outcome == TvSubscribeOnboardingOutcome.FINISHED && routeState.advanced -> model.finishOnboarding()
                    else -> model.markIntroduced()
                }
                onDone(outcome)
            }
        }
    }
    val back: () -> Unit = { routeState.previous(step)?.let { step = it } ?: end(TvSubscribeOnboardingOutcome.LATER) }
    val switchToAired = {
        routeState = TvSubscribeGuideRoute.AIRED
        scope.launch { model.setAdvanced(false) }
    }
    Dialog(
        onDismissRequest = back,
        properties = onboardingDialogProperties(),
    ) {
        if (LocalTvTouchInputEnabled.current) TvTouchDialogSystemBars()
        TvSubscribeOnboardingShownEffect(onShown)
        val focus = rememberTvFocusScope()
        OnboardingSurface(focus, Modifier, onBack = back) {
            val data = TvGuideData(settings, bindings, downloadPrefs?.media, UserProfiles.current.isLocal)
            val actions = object : TvGuideActions {
                override fun route(route: TvSubscribeGuideRoute) {
                    val previous = routeState
                    if (!route.advanced) {
                        // 播出提醒: 从跟踪版本换过来时, 有开着自动下载的先确认 (同设置里改订阅方式), 确认了才换
                        if (previous.advanced) {
                            scope.launch {
                                val downloading = model.autoDownloadingCount()
                                if (downloading > 0) airedConfirm = downloading else switchToAired()
                            }
                        }
                        return
                    }
                    routeState = route
                    scope.launch {
                        if (!previous.advanced) model.setAdvanced(true)
                        when (route) {
                            // 只在线播放: 两类作品都不下载 (卡上写明了)
                            TvSubscribeGuideRoute.ONLINE -> model.updateDefaults { SubscribeDefaults() }
                            // 从别的卡换过来: 未完结作品自动下载, 已完结的不动 (一订上就整部下完的不替用户开); 已经选着这张时再按不改
                            TvSubscribeGuideRoute.DOWNLOAD -> if (route != previous) model.updateDefaults { it.with(false, DownloadMode.AUTO) }
                            TvSubscribeGuideRoute.AIRED -> Unit
                        }
                    }
                }

                override fun defaultMode(finished: Boolean, mode: DownloadMode) {
                    val wasAired = !routeState.advanced
                    routeState = TvSubscribeGuideRoute.DOWNLOAD
                    scope.launch {
                        if (wasAired) model.setAdvanced(true)
                        model.updateDefaults { it.with(finished, mode) }
                    }
                }

                override fun noticeTiming(timing: NewEpisodeNoticeTiming) {
                    scope.launch { model.setNoticeTiming(timing) }
                }

                override fun lateAction(action: LateAction) {
                    scope.launch { model.setLateAction(action) }
                }

                override fun noDownloadNotice(notice: NoDownloadNotice) {
                    scope.launch { model.setNoDownloadNotice(notice) }
                }

                override fun binding(type: UnifiedCollectionType, subscribe: Boolean, checked: Boolean) {
                    scope.launch { model.setBinding(type, subscribe, checked) }
                }

                override fun overlay(overlay: TvGuideOverlay) {
                    overlayState = overlay
                }

                override fun skip() = end(TvSubscribeOnboardingOutcome.LATER)

                override fun previous() = back()

                override fun primary() {
                    when {
                        step == TvSubscribeGuideStep.DONE -> end(TvSubscribeOnboardingOutcome.FINISHED)
                        else -> routeState.next(step)?.let { step = it }
                    }
                }
            }
            TvSubscribeGuidePage(data, step, routeState, actions)
        }
        airedConfirm?.let { downloading ->
            TvSubscribeSummaryConfirmDialog(
                title = stringResource(Lang.tv_subscribe_guide_aired_confirm_title),
                body = stringResource(Lang.settings_subscribe_style_aired_confirm, downloading),
                confirmLabel = stringResource(Lang.settings_subscribe_style_aired_confirm_action),
                onConfirm = {
                    airedConfirm = null
                    switchToAired()
                },
                onCancel = { airedConfirm = null },
            )
        }
        val dismiss = { overlayState = null }
        when (overlayState) {
            TvGuideOverlay.IMPORT -> TvSubscribeImportFromSettings(onDismiss = dismiss)
            TvGuideOverlay.PREFS -> TvSubscribeEditPrefsDialog(null, model, scope, onDismiss = dismiss, workKind = VersionPreferenceKind.DOWNLOAD)
            TvGuideOverlay.LATE_WAIT -> TvSubscribeLateWaitDialog(model, onDismiss = dismiss)
            TvGuideOverlay.CACHE -> StorageGuideDialog(dismiss)
            TvGuideOverlay.BIND_SUBSCRIBE -> TvSubscribeBindingDialog(model, subscribe = true, onDismiss = dismiss)
            TvGuideOverlay.BIND_UNSUBSCRIBE -> TvSubscribeBindingDialog(model, subscribe = false, onDismiss = dismiss)
            null -> Unit
        }
    }
}

/**
 * 引导的一页, 版式同首次引导: 页头 ([StepHeader]: 左边这一步的标题、右边这条路线各步的进度, 下面一句说明, 见 [tvSubscribeGuideHeader]),
 * 中间这一步的内容 ([TvSubscribeGuideStepContent]), 底下一排按钮: 左边「跳过」, 右边「上一步」(第 1 步没有) 与主按钮 (下一步 / 完成);
 * 第 1 步两颗按钮中间一句选后两张卡就是「跟踪版本」.
 * 落点: 第 1 步落选中的那张卡 (回到第 1 步也是); 换步时焦点不在底下那一排 (在这一步的内容里, 换了就没了) 的落到主按钮.
 */
@Composable
internal fun TvSubscribeGuidePage(
    data: TvGuideData,
    step: TvSubscribeGuideStep,
    route: TvSubscribeGuideRoute,
    actions: TvGuideActions,
) {
    val primaryFocus = remember { FocusRequester() }
    var barFocused by remember { mutableStateOf(false) }
    LaunchedEffect(step) {
        if (step != TvSubscribeGuideStep.START && !barFocused) runCatching { primaryFocus.requestFocus() }
    }
    val (title, description) = tvSubscribeGuideHeader(step, route, touch = LocalTvTouchInputEnabled.current)
    val steps = route.steps
    Column(Modifier.fillMaxSize()) {
        StepHeader(stringResource(title), stringResource(description), steps.indexOf(step), steps.map { stringResource(it.labelOn(route)) })
        Spacer(Modifier.height(TV_GUIDE_SECTION_GAP))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            TvSubscribeGuideStepContent(data, step, route, actions)
        }
        Spacer(Modifier.height(TV_GUIDE_BUTTONS_GAP))
        Row(Modifier.fillMaxWidth().onFocusChanged { barFocused = it.hasFocus }, verticalAlignment = Alignment.CenterVertically) {
            TvHeroButton(stringResource(Lang.tv_subscribe_onboarding_skip), Icons.Rounded.SkipNext, filled = false, onClick = actions::skip, onFocused = {})
            // 两颗按钮中间: 第 1 步写明后两张卡是「跟踪版本」
            Box(Modifier.weight(1f).padding(horizontal = TV_GUIDE_BUTTONS_GAP), contentAlignment = Alignment.Center) {
                if (step == TvSubscribeGuideStep.START) {
                    Text(
                        stringResource(Lang.tv_subscribe_guide_tracked_meaning),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center, maxLines = 2,
                    )
                }
            }
            if (step != TvSubscribeGuideStep.START) {
                TvHeroButton(stringResource(Lang.tv_subscribe_guide_prev), Icons.Rounded.ChevronLeft, filled = false, onClick = actions::previous, onFocused = {})
                Spacer(Modifier.width(10.dp))
            }
            val (label, icon) = when {
                step == TvSubscribeGuideStep.DONE -> Lang.tv_subscribe_guide_finish to Icons.Rounded.Check
                else -> Lang.tv_subscribe_guide_next to Icons.Rounded.ChevronRight
            }
            TvHeroButton(stringResource(label), icon, filled = true, onClick = actions::primary, onFocused = {}, focusRequester = primaryFocus)
        }
    }
}

/**
 * 第 [step] 步页头的标题与说明 (跟踪版本第 3～5 步照路线 [route]; 播出提醒的新集提醒与完成两步另写).
 * [touch] = 触屏: 详情页的「订阅」是单独一颗按钮, 不在收藏菜单里.
 */
internal fun tvSubscribeGuideHeader(
    step: TvSubscribeGuideStep,
    route: TvSubscribeGuideRoute,
    touch: Boolean = false,
): Pair<StringResource, StringResource> {
    if (route == TvSubscribeGuideRoute.AIRED) {
        when (step) {
            TvSubscribeGuideStep.UPDATES -> return Lang.tv_subscribe_guide_aired_reminders_title to Lang.tv_subscribe_guide_aired_reminders_how
            TvSubscribeGuideStep.DONE -> return Lang.tv_subscribe_guide_done_title to Lang.tv_subscribe_guide_aired_done_subtitle
            else -> Unit
        }
    }
    val download = route == TvSubscribeGuideRoute.DOWNLOAD
    return when (step) {
        TvSubscribeGuideStep.START -> Lang.tv_subscribe_guide_start_title to Lang.tv_subscribe_guide_start_subtitle
        TvSubscribeGuideStep.ADD -> Lang.tv_subscribe_guide_add_title to
            if (touch) Lang.tv_subscribe_guide_add_how_touch else Lang.tv_subscribe_guide_add_how
        TvSubscribeGuideStep.VERSIONS -> if (download) {
            Lang.tv_subscribe_guide_versions_download_title to Lang.tv_subscribe_guide_versions_download_how
        } else {
            Lang.tv_subscribe_guide_versions_online_title to Lang.tv_subscribe_guide_versions_online_how
        }

        TvSubscribeGuideStep.UPDATES -> if (download) {
            Lang.tv_subscribe_guide_updates_download_title to Lang.tv_subscribe_guide_updates_download_how
        } else {
            Lang.tv_subscribe_guide_updates_online_title to Lang.tv_subscribe_guide_updates_online_how
        }

        TvSubscribeGuideStep.ISSUES -> if (download) {
            Lang.tv_subscribe_guide_issues_download_title to Lang.tv_subscribe_guide_issues_download_how
        } else {
            Lang.tv_subscribe_guide_issues_online_title to Lang.tv_subscribe_guide_issues_online_how
        }

        TvSubscribeGuideStep.UNSUBSCRIBE -> Lang.tv_subscribe_guide_step_unsubscribe to Lang.tv_subscribe_guide_unsubscribe_how
        TvSubscribeGuideStep.DONE -> Lang.tv_subscribe_guide_done_title to Lang.tv_subscribe_guide_done_subtitle
    }
}

/** 引导的窗口画出来、进场动画放完时叫 [onShown] 一次 (安卓: 等窗口第一帧, 再等窗口进场动画). */
@Composable
internal expect fun TvSubscribeOnboardingShownEffect(onShown: () -> Unit)

/** 页头与内容之间、内容与底下一排按钮之间 (1080p 电视约 960×540dp, 外框四周的边距同首次引导) */
private val TV_GUIDE_SECTION_GAP = 20.dp
private val TV_GUIDE_BUTTONS_GAP = 16.dp
