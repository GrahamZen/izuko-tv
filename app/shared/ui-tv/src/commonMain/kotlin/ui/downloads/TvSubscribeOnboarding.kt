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
import androidx.compose.material.icons.rounded.PowerSettingsNew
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
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.NewEpisodeNoticeTiming
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.SubscriptionBindings
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.ui.foundation.focus.rememberTvFocusScope
import me.him188.ani.app.ui.foundation.tv.TvHeroButton
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_add_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_subtitle
import me.him188.ani.app.ui.lang.tv_subscribe_guide_done_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_download_meaning
import me.him188.ani.app.ui.lang.tv_subscribe_guide_finish
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_download_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_download_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_how
import me.him188.ani.app.ui.lang.tv_subscribe_guide_issues_online_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_next
import me.him188.ani.app.ui.lang.tv_subscribe_guide_prev
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_download
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_online
import me.him188.ani.app.ui.lang.tv_subscribe_guide_start_subtitle
import me.him188.ani.app.ui.lang.tv_subscribe_guide_start_title
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_add
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_done
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_issues
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_start
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_unsubscribe
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_updates
import me.him188.ani.app.ui.lang.tv_subscribe_guide_step_versions
import me.him188.ani.app.ui.lang.tv_subscribe_guide_turn_off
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
import me.him188.ani.app.ui.onboarding.StepHeader
import me.him188.ani.app.ui.settings.tv.StorageGuideDialog
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** 引导怎么结束的 (见 [TvSubscribeFlow.onboardingDone]) */
internal enum class TvSubscribeOnboardingOutcome {
    /** 第 7 步按了「完成」 */
    FINISHED,

    /** 按了「跳过」或在第 1 步按返回: 各步改的照存着 (改了当场就存了); 引导自己出现的那两次提示之后去哪设置, 见 [remindsLater] */
    LATER,

    /** 第 1 步选了「不使用订阅」, 按了「关闭订阅功能」 */
    TURNED_OFF,
}

/** 引导第 1 步选的路线 (产品设计 §15「引导」): 第 3～5 步讲哪一套; [OFF] 只有第 1 步 */
internal enum class TvSubscribeGuideRoute(val label: StringResource?) {
    ONLINE(Lang.tv_subscribe_guide_route_online),
    DOWNLOAD(Lang.tv_subscribe_guide_route_download),
    OFF(null),
}

/** 引导的七步 (顶上一排进度照它写) */
internal enum class TvSubscribeGuideStep(val label: StringResource) {
    START(Lang.tv_subscribe_guide_step_start),
    ADD(Lang.tv_subscribe_guide_step_add),
    VERSIONS(Lang.tv_subscribe_guide_step_versions),
    UPDATES(Lang.tv_subscribe_guide_step_updates),
    ISSUES(Lang.tv_subscribe_guide_step_issues),
    UNSUBSCRIBE(Lang.tv_subscribe_guide_step_unsubscribe),
    DONE(Lang.tv_subscribe_guide_step_done),
    ;

    fun next(): TvSubscribeGuideStep? = entries.getOrNull(ordinal + 1)

    fun previous(): TvSubscribeGuideStep? = entries.getOrNull(ordinal - 1)
}

/** 一打开选中哪条路线: 两类作品的默认下载方式里有「自动下载」的选「需要自动下载」, 否则「只在线播放」 */
internal fun tvSubscribeGuideRouteOf(defaults: SubscribeDefaults): TvSubscribeGuideRoute =
    if (defaults.of(false) == DownloadMode.AUTO || defaults.of(true) == DownloadMode.AUTO) TvSubscribeGuideRoute.DOWNLOAD else TvSubscribeGuideRoute.ONLINE

/** 第 1 步列哪几张卡: 「不使用订阅」只在「本版新功能」之后那一次 ([offersTurnOff]: 在订阅页上关掉, 人还停在侧边栏没有了的那一页) */
internal fun tvSubscribeGuideRoutes(entry: TvSubscribeOnboardingEntry): List<TvSubscribeGuideRoute> =
    if (entry.offersTurnOff) TvSubscribeGuideRoute.entries else listOf(TvSubscribeGuideRoute.ONLINE, TvSubscribeGuideRoute.DOWNLOAD)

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
    /** 第 1 步在卡上按了确定: 只在线播放把两类都设成不下载, 从别的卡换到需要自动下载时把未完结作品设成自动下载 */
    fun route(route: TvSubscribeGuideRoute)

    /** 「需要自动下载」卡里、第 7 步改了一类作品的默认下载方式 */
    fun defaultMode(finished: Boolean, mode: DownloadMode)

    fun noticeTiming(timing: NewEpisodeNoticeTiming)

    /** 第 4 步 (只在线播放)、第 7 步改了「不下载作品的新集通知」 */
    fun noDownloadNotice(notice: NoDownloadNotice)

    /** 收藏联动的一张清单 ([subscribe]) 勾上或去掉 [type] */
    fun binding(type: UnifiedCollectionType, subscribe: Boolean, checked: Boolean)

    fun overlay(overlay: TvGuideOverlay)

    /** 「跳过」 */
    fun skip()

    /** 「上一步」 */
    fun previous()

    /** 右下的主按钮: 下一步 / 完成 / 关闭订阅功能 */
    fun primary()
}

/**
 * 订阅的引导 (产品设计 §15「引导」): 全屏, 分七步讲订阅一部作品会经过哪些界面; 第 1 步选路线, 第 3～5 步照路线讲一套.
 * 各步改的设置当场存 (同设置页); 「完成」记下走完了 ([TvSubscribeModel.finishOnboarding]), 「跳过」与第 1 步上按返回记下看过第 1 页,
 * 「关闭订阅功能」关掉总开关. 返回键退回上一步. 外框同首次引导 ([OnboardingSurface]). 窗口画出来、进场动画放完时 [onShown]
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
    // 第 1 步照默认下载方式选卡: 读出来之前不画
    val settings = config ?: return
    val scope = rememberCoroutineScope()
    val routes = remember(request.entry) { tvSubscribeGuideRoutes(request.entry) }
    var step by remember { mutableStateOf(TvSubscribeGuideStep.START) }
    var routeState by remember { mutableStateOf(tvSubscribeGuideRouteOf(settings.defaults)) }
    var overlayState by remember { mutableStateOf<TvGuideOverlay?>(null) }
    var ending by remember { mutableStateOf(false) }
    val end: (TvSubscribeOnboardingOutcome) -> Unit = { outcome ->
        if (!ending) {
            ending = true
            scope.launch {
                when (outcome) {
                    TvSubscribeOnboardingOutcome.FINISHED -> model.finishOnboarding()
                    TvSubscribeOnboardingOutcome.LATER -> model.markIntroduced()
                    TvSubscribeOnboardingOutcome.TURNED_OFF -> model.turnOffFromOnboarding()
                }
                onDone(outcome)
            }
        }
    }
    val back: () -> Unit = { step.previous()?.let { step = it } ?: end(TvSubscribeOnboardingOutcome.LATER) }
    Dialog(
        onDismissRequest = back,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        TvSubscribeOnboardingShownEffect(onShown)
        val focus = rememberTvFocusScope()
        OnboardingSurface(focus, Modifier, onBack = back) {
            val data = TvGuideData(settings, bindings, downloadPrefs?.media, UserProfiles.current.isLocal)
            val actions = object : TvGuideActions {
                override fun route(route: TvSubscribeGuideRoute) {
                    val changed = route != routeState
                    routeState = route
                    when (route) {
                        // 只在线播放: 两类作品都不下载 (卡上写明了)
                        TvSubscribeGuideRoute.ONLINE -> scope.launch { model.updateDefaults { SubscribeDefaults() } }
                        // 从别的卡换过来: 未完结作品自动下载, 已完结的不动 (一订上就整部下完的不替用户开); 已经选着这张时再按不改
                        TvSubscribeGuideRoute.DOWNLOAD -> if (changed) scope.launch { model.updateDefaults { it.with(false, DownloadMode.AUTO) } }
                        TvSubscribeGuideRoute.OFF -> Unit
                    }
                }

                override fun defaultMode(finished: Boolean, mode: DownloadMode) {
                    routeState = TvSubscribeGuideRoute.DOWNLOAD
                    scope.launch { model.updateDefaults { it.with(finished, mode) } }
                }

                override fun noticeTiming(timing: NewEpisodeNoticeTiming) {
                    scope.launch { model.setNoticeTiming(timing) }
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
                        step == TvSubscribeGuideStep.START && routeState == TvSubscribeGuideRoute.OFF -> end(TvSubscribeOnboardingOutcome.TURNED_OFF)
                        step == TvSubscribeGuideStep.DONE -> end(TvSubscribeOnboardingOutcome.FINISHED)
                        else -> step.next()?.let { step = it }
                    }
                }
            }
            TvSubscribeGuidePage(data, step, routeState, routes, actions)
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
 * 引导的一页, 版式同首次引导: 页头 ([StepHeader]: 左边这一步的标题、右边七步的进度, 下面一句说明, 见 [tvSubscribeGuideHeader]),
 * 中间这一步的内容 ([TvSubscribeGuideStepContent]), 底下一排按钮: 左边「跳过」, 右边「上一步」(第 1 步没有) 与主按钮 (下一步 / 完成 / 关闭订阅功能);
 * 第 1 步两颗按钮中间一句这里的「下载」指什么.
 * 落点: 第 1 步落选中的那张卡 (回到第 1 步也是); 换步时焦点不在底下那一排 (在这一步的内容里, 换了就没了) 的落到主按钮.
 */
@Composable
internal fun TvSubscribeGuidePage(
    data: TvGuideData,
    step: TvSubscribeGuideStep,
    route: TvSubscribeGuideRoute,
    routes: List<TvSubscribeGuideRoute>,
    actions: TvGuideActions,
) {
    val primaryFocus = remember { FocusRequester() }
    var barFocused by remember { mutableStateOf(false) }
    LaunchedEffect(step) {
        if (step != TvSubscribeGuideStep.START && !barFocused) runCatching { primaryFocus.requestFocus() }
    }
    val (title, description) = tvSubscribeGuideHeader(step, route)
    Column(Modifier.fillMaxSize()) {
        StepHeader(stringResource(title), stringResource(description), step.ordinal, TvSubscribeGuideStep.entries.map { stringResource(it.label) })
        Spacer(Modifier.height(TV_GUIDE_SECTION_GAP))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            TvSubscribeGuideStepContent(data, step, route, routes, actions)
        }
        Spacer(Modifier.height(TV_GUIDE_BUTTONS_GAP))
        Row(Modifier.fillMaxWidth().onFocusChanged { barFocused = it.hasFocus }, verticalAlignment = Alignment.CenterVertically) {
            TvHeroButton(stringResource(Lang.tv_subscribe_onboarding_skip), Icons.Rounded.SkipNext, filled = false, onClick = actions::skip, onFocused = {})
            // 两颗按钮中间: 第 1 步写明这里的「下载」指订阅后由应用自动管理下载
            Box(Modifier.weight(1f).padding(horizontal = TV_GUIDE_BUTTONS_GAP), contentAlignment = Alignment.Center) {
                if (step == TvSubscribeGuideStep.START) {
                    Text(
                        stringResource(Lang.tv_subscribe_guide_download_meaning),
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
                step == TvSubscribeGuideStep.START && route == TvSubscribeGuideRoute.OFF -> Lang.tv_subscribe_guide_turn_off to Icons.Rounded.PowerSettingsNew
                step == TvSubscribeGuideStep.DONE -> Lang.tv_subscribe_guide_finish to Icons.Rounded.Check
                else -> Lang.tv_subscribe_guide_next to Icons.Rounded.ChevronRight
            }
            TvHeroButton(stringResource(label), icon, filled = true, onClick = actions::primary, onFocused = {}, focusRequester = primaryFocus)
        }
    }
}

/** 第 [step] 步页头的标题与说明 (第 3～5 步照路线 [route]) */
internal fun tvSubscribeGuideHeader(step: TvSubscribeGuideStep, route: TvSubscribeGuideRoute): Pair<StringResource, StringResource> {
    val download = route == TvSubscribeGuideRoute.DOWNLOAD
    return when (step) {
        TvSubscribeGuideStep.START -> Lang.tv_subscribe_guide_start_title to Lang.tv_subscribe_guide_start_subtitle
        TvSubscribeGuideStep.ADD -> Lang.tv_subscribe_guide_add_title to Lang.tv_subscribe_guide_add_how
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
