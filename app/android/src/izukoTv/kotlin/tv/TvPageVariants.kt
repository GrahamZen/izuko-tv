/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android.tv

import me.him188.ani.app.navigation.LocalNavigator
import android.content.pm.PackageManager
import me.him188.ani.app.ui.diagnostics.TraceSection
import me.him188.ani.app.ui.download.LocalSubscriptionDetailPage
import me.him188.ani.app.ui.download.LocalSubscriptionsPage
import me.him188.ani.app.ui.download.SubscriptionDetailPage
import me.him188.ani.app.ui.download.SubscriptionsPage
import me.him188.ani.app.ui.downloads.LocalTvSubscribeFlow
import me.him188.ani.app.ui.downloads.TvSubscriptionDetailPage
import me.him188.ani.app.ui.downloads.TvSubscriptionsPage
import me.him188.ani.app.ui.downloads.TvSubscribeFlowEffects
import me.him188.ani.app.ui.downloads.rememberTvSubscribeFlow
import me.him188.ani.app.ui.feedback.TouchFeedbackHost
import me.him188.ani.app.ui.foundation.AniStartupProgress
import me.him188.ani.app.ui.foundation.tv.LocalPairedDeviceLogin
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneNoticesPage
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneWebConsolePage
import me.him188.ani.app.ui.foundation.tv.LocalTouchSubscriptionListPage
import me.him188.ani.app.ui.foundation.tv.LocalTouchTvDownloadsPage
import me.him188.ani.app.ui.foundation.tv.TouchTvDownloadsPage
import me.him188.ani.app.ui.foundation.tv.touchTextSelectionHost
import me.him188.ani.app.ui.main.TouchExternalLinksHost
import me.him188.ani.app.ui.main.TouchPhoneActionPanel
import me.him188.ani.app.ui.main.TouchPhoneChromeHost
import me.him188.ani.app.ui.main.TouchPhoneTheme
import me.him188.ani.app.ui.main.TouchPhoneWebConsolePage
import me.him188.ani.app.ui.foundation.tv.LocalTvOpenActionPanel
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import me.him188.ani.android.LaunchSplash
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.navigation.BangumiAuthorizeRedirect
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.AppTerminator
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTouchScroll
import me.him188.ani.app.ui.foundation.tv.tvTouchScroll
import me.him188.ani.app.ui.foundation.tv.forTouchPhone
import me.him188.ani.app.ui.remote.PairedDeviceLogin
import me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteCastPanelHost
import me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteDownloadsPage
import me.him188.ani.app.ui.tv.withTouchNavigation
import me.him188.ani.app.ui.foundation.tv.TvActionPanelRequests
import me.him188.ani.app.ui.notice.TouchPhoneNoticeRoute
import me.him188.ani.app.ui.notice.TvNoticeHost
import me.him188.ani.app.ui.notice.tvNoticeBannerRoute
import me.him188.ani.app.ui.notice.TvAppUpdateHost
import me.him188.ani.app.ui.notice.TvNotices
import me.him188.ani.app.ui.subject.details.layout.TvViewAllCommentsList
import me.him188.ani.app.ui.subject.details.layout.TvViewAllGalleries
import me.him188.ani.app.ui.subject.details.sections.LocalViewAllCommentsList
import me.him188.ani.app.ui.subject.details.sections.LocalViewAllGalleries
import me.him188.ani.app.ui.subject.person.LocalPeoplePreviewRows
import me.him188.ani.app.ui.subject.person.TvPeoplePreviewRows
import me.him188.ani.app.ui.foundation.LocalTvBackLongPressHost
import me.him188.ani.app.ui.foundation.LocalTvPageRefreshHost
import me.him188.ani.app.ui.foundation.LocalTvPageAdjustHost
import me.him188.ani.app.ui.foundation.LocalTvPageShuffleHost
import me.him188.ani.app.ui.foundation.LocalTvPlayLongPressHost
import me.him188.ani.app.ui.foundation.TV_PLAY_KEYS
import me.him188.ani.app.ui.foundation.TvBackLongPressHandler
import me.him188.ani.app.ui.foundation.TvBackLongPressHost
import me.him188.ani.app.ui.foundation.TvKeyLongPressHandler
import me.him188.ani.app.ui.foundation.tv.LocalTvNavKeyTracker
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.ProvideTvScrollActivity
import me.him188.ani.app.ui.foundation.tv.TvInterfaceModeGate
import me.him188.ani.app.ui.foundation.tv.TvSecondaryWindowLayerRefresh
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeMenuLayer
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeMenuHost
import me.him188.ani.app.ui.foundation.tv.nativeview.tvNativeMenuKeys
import me.him188.ani.app.ui.foundation.widgets.LocalTvNativeMenuPresenter
import me.him188.ani.app.ui.foundation.tv.TvPosterWallTheme
import me.him188.ani.app.ui.foundation.tv.TvHeroZoomHandoff
import me.him188.ani.app.ui.foundation.tv.rememberTvNavKeyTracker
import me.him188.ani.app.ui.foundation.tv.tvNavKeyInterceptor
import me.him188.ani.app.ui.foundation.tv.tvTouchKeyboardMode
import me.him188.ani.app.ui.foundation.tv.tvTouchRipple
import me.him188.ani.app.ui.foundation.TvKeyLongPressHost
import me.him188.ani.app.ui.foundation.TvPageActionHost
import me.him188.ani.app.ui.foundation.TvPageAdjustHost
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionEntry
import me.him188.ani.app.data.models.preference.TvLongPressAction
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tvKeyLongPressInterceptor
import me.him188.ani.app.ui.foundation.session.tvShellRailInset
import me.him188.ani.app.ui.foundation.widgets.SnackbarToastHost
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.rememberSnackbarToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.playback_session_none
import me.him188.ani.app.ui.main.LocalTvAdjustWindows
import me.him188.ani.app.ui.main.TvAdjustWindowHost
import me.him188.ani.app.ui.main.TvAdjustWindows
import me.him188.ani.app.ui.main.TvLowSpaceToasts
import me.him188.ani.app.ui.main.TvMarkedDoneCacheDeletionToasts
import me.him188.ani.app.ui.main.TvPlaybackHandoverToasts
import me.him188.ani.app.ui.main.TvSettingAdjustmentHost
import me.him188.ani.app.ui.main.TvQuickActionMenu
import me.him188.ani.app.ui.main.LocalTvStartupLogo
import me.him188.ani.app.ui.main.TvStartupLogo
import me.him188.ani.app.ui.main.TvStartupLogoHost
import me.him188.ani.app.ui.main.tvStartupLogoColors
import me.him188.ani.app.ui.main.TvUpNextStore
import me.him188.ani.app.ui.subject.episode.RetainedPlaybackSessionHolder
import me.him188.ani.app.ui.subject.episode.rememberRetainedPlaybackNoticeTexts
import me.him188.ani.app.ui.exploration.ExplorationPageVariant
import me.him188.ani.app.ui.exploration.LocalExplorationPageVariant
import me.him188.ani.app.ui.exploration.TvExplorationPage
import me.him188.ani.app.ui.exploration.schedule.LocalSchedulePageVariant
import me.him188.ani.app.ui.exploration.schedule.SchedulePageVariant
import me.him188.ani.app.ui.exploration.schedule.TvScheduleSlot
import me.him188.ani.app.ui.exploration.search.LocalSearchPageVariant
import me.him188.ani.app.ui.exploration.search.SearchPageVariant
import me.him188.ani.app.ui.exploration.search.TvSearchPage
import me.him188.ani.app.ui.main.LocalMainScreenShellVariant
import me.him188.ani.app.ui.main.MainScreenShellVariant
import me.him188.ani.app.ui.main.TvMainScreenLayout
import me.him188.ani.app.ui.onboarding.TvOnboardingGate
import me.him188.ani.app.ui.onboarding.TvOnboardingLogin
import me.him188.ani.app.ui.onboarding.TvOnboardingLoginHost
import me.him188.ani.app.ui.onboarding.TvOnboardingPage
import me.him188.ani.app.ui.settings.LocalSettingsScreenVariant
import me.him188.ani.app.ui.settings.SettingsScreenVariant
import me.him188.ani.app.ui.settings.tv.TvSettingsPage
import me.him188.ani.app.ui.settings.tv.ensureTvInAppUpdateDownload
import me.him188.ani.app.ui.subject.collection.CollectionPageVariant
import me.him188.ani.app.ui.subject.collection.LocalCollectionPageVariant
import me.him188.ani.app.ui.subject.collection.TvCollectionPage
import me.him188.ani.app.ui.subject.details.LocalSubjectDetailsPageVariant
import me.him188.ani.app.ui.subject.details.layout.TvPadSubjectDetailsPageVariant
import me.him188.ani.app.ui.subject.details.layout.TvSubjectDetailsPageVariant
import me.him188.ani.app.ui.subject.episode.EpisodeScreenVariant
import me.him188.ani.app.ui.subject.episode.LocalEpisodeScreenOverlay
import me.him188.ani.app.ui.subject.episode.LocalEpisodeScreenPlaceholder
import me.him188.ani.app.ui.subject.episode.LocalEpisodeScreenVariant
import me.him188.ani.app.ui.foundation.tv.LocalTvLoginSidePanel
import me.him188.ani.app.ui.foundation.tv.LocalTvOnboardingVariant
import me.him188.ani.app.ui.foundation.tv.TvOnboardingVariant
import me.him188.ani.app.ui.subject.episode.tv.TvEpisodeScreenContent
import me.him188.ani.app.ui.subject.episode.tv.tablet.TvEpisodeScreenPlaceholder
import me.him188.ani.app.ui.subject.episode.tv.source.PrepareTvDownloadPickerBackdrop
import me.him188.ani.app.ui.subject.episode.tv.source.TvDownloadSourcePanel
import me.him188.ani.app.ui.subject.episode.tv.tablet.PhonePortraitLock
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletDownloadEpisodePage
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletDownloadSourcePage
import me.him188.ani.app.ui.download.subject.LocalTvDownloadMediaPickerVariant
import me.him188.ani.app.ui.download.subject.DownloadEpisodePickerVariant
import me.him188.ani.app.ui.download.subject.LocalDownloadEpisodePickerVariant
import me.him188.ani.app.ui.download.subject.LocalTvDownloadPickerPrewarm
import me.him188.ani.app.ui.download.subject.TvDownloadMediaPickerVariant
import me.him188.ani.app.ui.remote.RegisterTvRemoteBackgroundPlayer
import me.him188.ani.app.ui.remote.TrackTvRemoteForeground
import me.him188.ani.app.ui.remote.TvRemoteControl
import me.him188.ani.app.ui.remote.TvRemoteControlDialogHost
import me.him188.ani.app.ui.remote.TvRemotePairingHost
import me.him188.ani.app.ui.together.TvTogetherHost
import me.him188.ani.app.ui.update.AppUpdateViewModel
import me.him188.ani.app.ui.update.LocalAppUpdateViewModel
import me.him188.ani.app.ui.whatsnew.TvWhatsNew
import me.him188.ani.app.ui.whatsnew.TvWhatsNewHost
import me.him188.ani.app.ui.remote.TvRemoteLoginCard
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.profile.UserProfileManager
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.pageLayoutValues
import me.him188.ani.app.ui.profile.TvProfileSwitchLandingHost
import me.him188.ani.app.ui.profile.TvUserProfilePicker
import me.him188.ani.app.ui.profile.TvUserProfilePickerHost
import me.him188.ani.app.ui.subscription.touch.TabletSubscriptionsPage
import me.him188.ani.app.ui.subscription.touch.TouchSubscriptionListPage
import me.him188.ani.app.ui.subscription.touch.TouchSubscriptionReminderHost

/**
 * TV 页面变体装配: 把遥控器形态的页面实现注入各共享页面的变体插槽.
 *
 * 共享代码只认识插槽 (`Local*Variant`), 不认识 TV; 是否安装变体由应用入口决定
 * (见 MainActivity 的 UI mode 判断).
 */
/** [InstallTvPageVariants] 的条件版: 非 TV 直接组合 [content], 零影响. */
@Composable
fun MaybeInstallTvPageVariants(isTv: Boolean, aniNavigator: AniNavigator, content: @Composable () -> Unit) {
    if (isTv) InstallTvPageVariants(aniNavigator, content) else content()
}

@Composable
fun InstallTvPageVariants(aniNavigator: AniNavigator, content: @Composable () -> Unit) {
    // 遥控器全局长按手势 (机制与分层见 TvKeyLongPressHost 的 KDoc): 每个键集一份跟踪器,
    // 挂在下方根 Box 上; "长按之后干什么"由在场的界面注册 (播放器收叠层在栈顶, 这里只有兜底)
    //
    // **不给作用域 = 只按系统连发计数** (2026-09-19 退回): 早先给了它, 让"按住满 TV_LONG_PRESS_HOLD
    // 当场触发"以求更跟手 (用户 2026-09-15 嫌动作面板反应慢). 但那条路的前提是"280ms 远长于正常
    // 短按", 而**主线程一卡这个前提就不成立** —— 从详情页返回时 KeyUp 挤在卡住的主线程后面,
    // 计时器先到点, 短按就被判成长按、弹出动作面板 (用户 2026-09-19). 系统连发不会凭空出现,
    // 按连发计数天然免疫这一类误判; 代价是首发连发要 ~400ms, 面板慢一点.
    val backLongPress = remember { TvBackLongPressHost() }
    val playLongPress = remember { TvKeyLongPressHost(TV_PLAY_KEYS) }
    // 小米电视上独立窗口每画一帧重录图层 (第一帧之后的更新不上屏, 见 TvSecondaryWindowLayerRefresh); 要在第一个弹窗建出来之前装
    val installContext = LocalContext.current
    remember { TvSecondaryWindowLayerRefresh.installIfNeeded(installContext.applicationContext) }
    // 下拉菜单画成主窗口里的原生视图 (见 TvNativeMenuHost): 挂在下方根 Box 上截按键, 那一层由 TvNativeMenuLayer 挂上
    val nativeMenus = rememberTvNativeMenuHost()
    // 方向键按住的真信号 (hero 文字 / 背景图 / 集信息行按住期间不换), 见 TvNavKeyTracker
    val navKeys = rememberTvNavKeyTracker()
    // 放大转场的导航规则要在详情页组合之前知道目标背景 URL: 注册进程内热表的取法 (见 TvHeroZoomHandoff.willZoom)
    val tmdbForZoom = remember { GlobalKoin.get<TmdbImageService>() }
    LaunchedEffect(tmdbForZoom) { TvHeroZoomHandoff.detailsUrlProvider = { id -> tmdbForZoom.peekBackdropUrl(id) } }
    LaunchedEffect(Unit) { ensureTvInAppUpdateDownload() }
    // 各页把自己的强制刷新动作注册进来, 给快捷菜单的「刷新本页」用
    val pageRefresh = remember { TvPageActionHost() }
    // 「换一批」: 目前只有探索页的推荐区注册
    val pageShuffle = remember { TvPageActionHost() }
    // 「调整本页」的圆钮 (海报墙大小): 海报墙三页注册, 按下开下面那个编辑窗口
    val pageAdjust = remember { TvPageAdjustHost() }
    // 页面里的调整入口打开的编辑页 (盖在页面上的全屏窗口, 见 TvAdjustWindows)
    val adjustWindows = remember { TvAdjustWindows() }
    // 触屏设备 (平板装了 TV 包) 才打开触摸适配; 电视上为 false, 相关 modifier 一个节点都不装 (见 TvTouchInput.kt).
    // 有触摸屏时用户可在设置里换成电视模式 (见 TvInterfaceModeGate), 那样也为 false
    val appContext = LocalContext.current
    val touchInput = remember(appContext) {
        appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) && !TvInterfaceModeGate.isTvMode(appContext)
    }
    // 长按海报的「订阅」与它的弹窗 (见 TvSubscribeFlow)
    val subscribeFlow = rememberTvSubscribeFlow(tablet = touchInput)
    // 触屏的详情页没有首屏大图 (见 TvPadSubjectDetailsPageVariant): 不放大
    LaunchedEffect(touchInput) { TvHeroZoomHandoff.detailsHasHero = !touchInput }
    // 原生列表的甩动与拉过头照 iOS (见 TvNativeTouchScroll): 在建出原生列表之前定下
    remember(touchInput) { TvNativeTouchScroll.enabled = touchInput }
    // 「去登录 Bangumi」在电视上都去设置页的账号那一类 (扫码登录、在电视上登录、须知都在那里), 不开单独的授权页;
    // 平板模式进整页的登录页 (触屏设置页的「登录 Bangumi」也去那里), 不改道
    remember(touchInput) {
        BangumiAuthorizeRedirect.target = if (touchInput) null else { navigator -> navigator.navigateSettings(SettingsTab.PROFILE) }
    }
    // 引导还没做过就先进引导页 (网络检测 + 手机遥控 + 登录), 见 TvOnboardingGate
    val onboardingPending = remember(appContext) { TvOnboardingGate.isPending(appContext) }
    val onboarding = remember(onboardingPending) { TvOnboardingVariantImpl(onboardingPending) }
    // 冷启动的启动页 (应用图标 + 进度条): 一打开应用就由入口的占位先画上 (见 FormFactorStartupPlaceholder), 这里接着盖同一份,
    // 首屏的封面出来了再撤; 走引导时交接给欢迎页的图标. 只在进程第一次建界面时出 (Activity 重建时图都在内存里, 没有可等的)
    val startupLogo = remember { TvStartupLogoHost.coldStart(onboarding = onboardingPending) }
    // 多用户 (见 UserProfiles): 两个以上用户时每次打开应用先选人 (设置的账号页里能关, 见 UserProfilesSave.chooseOnLaunch).
    // 刚在选人页选过、重启进来的不弹; 首次引导期间不弹 (那时只有一个用户). rememberSaveable: 休眠后进程重建恢复界面时也不再弹
    val profileManager = remember { GlobalKoin.get<UserProfileManager>() }
    var launchPickerHandled by rememberSaveable { mutableStateOf(false) }
    // 应用为换人 / 改成本地用户自己重启进来的 (见 ProfileRestartActivity)
    val profileRestart = UserProfiles.launchedBySwitch
    val pickerOnLaunch = remember(appContext) {
        val profiles = profileManager.state.value
        !launchPickerHandled && !onboardingPending && profileManager.isSupported &&
                profiles.profiles.size >= 2 && profiles.chooseOnLaunch && !profileRestart
    }
    // 新建的 Bangumi 用户第一次进来: 先弹登录那一步 (登录或跳过), 见 TvOnboardingLogin.loginOnly
    val newUserLoginPending = remember { !onboardingPending && UserProfiles.current.pendingLogin }
    val rootScope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        launchPickerHandled = true
        if (pickerOnLaunch) {
            if (startupLogo != null) {
                // 主页在启动页背后加载完再放出选人页 (那几秒主线程很忙, 进场动画会掉帧); 选人页先建好藏着, 放出来时不用再等它组合
                TvUserProfilePicker.show(held = true)
                startupLogo.handOffToPicker { TvUserProfilePicker.reveal() }
            } else {
                TvUserProfilePicker.show()
            }
            // 选了别人会重启; 选的还是自己时选人页关掉, 再接着往下
            TvUserProfilePicker.visible.first { !it }
        }
        if (newUserLoginPending) {
            TvOnboardingLogin.loginOnly = true
            TvOnboardingLogin.request.value = false
        }
    }
    // 搜索页「手机扫码输入」的常驻服务 (固定地址, 手机可加书签): 进程活着就监听, 收到提交而搜索页不在场时
    // 用 navigator 把电视带过去. 见 TvRemoteControl
    DisposableEffect(aniNavigator) {
        TvRemoteControl.install(appContext, aniNavigator)
        // 界面销毁 (退出后进程留着): 旧的导航入口作废, 见 TvRemoteControl.detachNavigator
        onDispose { TvRemoteControl.detachNavigator(aniNavigator) }
    }
    // Ani 退到后台 (屏保 / 别的应用 / 息屏) 时 Web 控制台顶上一条提示: 操作照样生效, 只是电视上看不到
    TrackTvRemoteForeground()
    PhonePortraitLock(touchInput)
    // 手机先不给订阅: 订阅的界面照电视做 (原生视图、靠方向键), 手机上用不了; 各入口拿到 null 自己不出 (见 LocalTvSubscribeFlow).
    // 平板分屏成窄窗口时也照手机算
    val phone = isTouchPhone(touchInput)
    // 触屏: 应用里的提示用 Snackbar (见 SnackbarToaster); 电视照旧用系统 Toast
    val systemToaster = LocalToaster.current
    val snackbars = if (touchInput) rememberSnackbarToaster(systemToaster) else null
    CompositionLocalProvider(
        LocalToaster provides (snackbars ?: systemToaster),
        LocalTvSubscribeFlow provides subscribeFlow.takeUnless { phone },
        // 根上挂的面板 (动作面板、系统顶栏 / 常驻条菜单开的「电视」页等) 不在导航页里, 也要能跳页
        LocalNavigator provides aniNavigator,
        LocalTvBackLongPressHost provides backLongPress,
        LocalTvNativeMenuPresenter provides nativeMenus,
        // 下发播放键宿主只为让独立窗口的桥接够得着 (处理器仍只有下面那一个)
        LocalTvPlayLongPressHost provides playLongPress,
        LocalTvPageRefreshHost provides pageRefresh,
        LocalTvNavKeyTracker provides navKeys,
        LocalTvTouchInputEnabled provides touchInput,
        // 是不是手机的排法与窗口尺寸在这里算一次, 弹窗里照它 (见 pageLayoutValues)
        *pageLayoutValues(touchInput),
        // 触屏: M3 涟漪只画按下, 不画焦点态 (见 tvTouchRipple)
        tvTouchRipple(touchInput),
        // 触屏: Compose 列表甩动照 iOS 减速、拉过头照 iOS 回弹 (见 tvTouchScroll; 原生列表见上面的 TvNativeTouchScroll)
        *tvTouchScroll(touchInput),
        // 触屏: 二级页面有带返回按钮的顶栏 (见 withTouchNavigation); 手机上有上游手机写法的弹窗照上游 (见 forTouchPhone)
        LocalAniUiBehavior provides LocalAniUiBehavior.current.let { if (touchInput) it.withTouchNavigation() else it }.forTouchPhone(touchInput),
        LocalTvPageShuffleHost provides pageShuffle,
        LocalTvPageAdjustHost provides pageAdjust,
        LocalTvAdjustWindows provides adjustWindows,
        LocalMainScreenShellVariant provides MainScreenShellVariant {
                page, selfInfo, navigator, onNavigateToPage, onNavigateToSettings,
                onNavigateToSearch, _, modifier, pageContent,
            ->
            // 退出确认弹窗的「确定」= 真退出: AppTerminator 会先收掉 torrent 服务再退进程
            // (Android 上光 finish Activity 的话 :torrent_service 进程还挂着); 开了「退出 Ani 后保留 Web 控制台」时留着进程, 见 exitTvApp
            val context = LocalContext.current
            val appTerminator = remember { KoinPlatform.getKoin().get<AppTerminator>() }
            TvMainScreenLayout(
                page, selfInfo, navigator, onNavigateToPage, onNavigateToSettings,
                onNavigateToSearch,
                onExitApp = { exitTvApp(context, appTerminator) },
                modifier = modifier, pageContent = pageContent,
            )
        },
        LocalEpisodeScreenVariant provides EpisodeScreenVariant {
                vm, page, danmakuHostState, danmakuEditorState,
                setShowEditCommentSheet, pauseOnPlaying, modifier,
            ->
            TraceSection("Izuko:EpisodePage") {
                TvEpisodeScreenContent(
                    vm, page, danmakuHostState, danmakuEditorState,
                    setShowEditCommentSheet, pauseOnPlaying, modifier,
                )
            }
        },
        // 播放页数据到之前: 平板模式先铺分栏的底 (同详情页那张模糊底), 电视上不画
        LocalEpisodeScreenPlaceholder provides { vm, modifier -> TvEpisodeScreenPlaceholder(vm, modifier) },
        LocalEpisodeScreenOverlay provides if (touchInput) ({ TvRemoteCastPanelHost() }) else null,
        // ProvideTvScrollActivity: 每个带卡片的 TV 页一份"有卡片在滚动"的信号, 低特效档下
        // hero 文字 / 集信息行据此在滚动期间隐藏, 背景图也等停稳才换 (时间表页只有后一项).
        // TvPosterWallTheme: 海报墙页面 (探索 / 搜索 / 追番三页) 换上 Apple TV 那套灰阶底色, 不留近黑的块
        LocalExplorationPageVariant provides ExplorationPageVariant { state, modifier ->
            ProvideTvScrollActivity {
                TvPosterWallTheme { TvExplorationPage(state, modifier) }
            }
        },
        // 手机的通知中心是页面导航里的一页 (电视、平板上是弹窗), 见 TouchPhoneNoticeRoute
        LocalTouchPhoneNoticesPage provides { modifier -> TouchPhoneNoticeRoute(aniNavigator, modifier) },
        // 手机里打开电视的 Web 控制台 (见 TouchPhoneWebConsolePage)
        LocalTouchPhoneWebConsolePage provides { page, modifier -> TouchPhoneWebConsolePage(aniNavigator, modifier, page) },
        // 手机与平板投屏时电视上的下载 (见 TvRemoteDownloadsPage)
        LocalTouchTvDownloadsPage provides TouchTvDownloadsPage { subjectId, insets, icon, modifier ->
            TvRemoteDownloadsPage(subjectId, aniNavigator, insets, icon, modifier)
        },
        // 手机与平板的「全部订阅」是页面导航里的一页 (见 TouchSubscriptionListPage)
        LocalTouchSubscriptionListPage provides { modifier -> TouchSubscriptionListPage(aniNavigator, modifier) },
        LocalSchedulePageVariant provides SchedulePageVariant { presentation, onRetry, modifier ->
            // 海报墙版式与触屏上的返回见 TvScheduleSlot
            TvScheduleSlot(presentation, onRetry, onBack = { aniNavigator.popBackStack() }, modifier)
        },
        LocalSearchPageVariant provides SearchPageVariant { state, onIntent, suggestionsPager, modifier ->
            ProvideTvScrollActivity {
                TvPosterWallTheme {
                    TvSearchPage(state, onIntent, suggestionsPager, modifier)
                }
            }
        },
        LocalCollectionPageVariant provides CollectionPageVariant { state, modifier ->
            ProvideTvScrollActivity {
                TvPosterWallTheme { TvCollectionPage(state, modifier) }
            }
        },
        // 这个变体有两个方法 (页面 + 首屏占位), 不能用 SAM lambda 写法
        LocalSubjectDetailsPageVariant provides if (touchInput) TvTouchSubjectDetailsPageVariant else TvSubjectDetailsPageVariant,
        LocalTvOnboardingVariant provides onboarding,
        // 登录页右侧的手机控制台码 (扫码在手机上登录); 平板模式不挂, 登录页自己给输入框 (见 BangumiDirectLoginForm)
        LocalTvLoginSidePanel provides (if (touchInput) null else ({ TvRemoteLoginCard() })),
        // 登录页的「用已登录的设备登录」
        LocalPairedDeviceLogin provides { onDismiss -> PairedDeviceLogin(onDismiss) },
        // 人物 / 角色预览弹窗与整页里的横滑行用原生实现 (长按左右连发不卡)
        LocalPeoplePreviewRows provides TvPeoplePreviewRows,
        // 「查看全部」弹窗的人物 / 作品画廊同样用原生网格
        LocalViewAllGalleries provides TvViewAllGalleries,
        // 「查看全部」评论列表也用原生 (长按连翻不卡)
        LocalViewAllCommentsList provides TvViewAllCommentsList,
        // 主页「订阅」: 订了的番的海报墙, 按更新分几个标签 (下载页是共用的那一页原样); 平板选着「播出提醒」时是 iPad 那一套
        LocalSubscriptionsPage provides SubscriptionsPage { modifier ->
            val wall: @Composable (Modifier) -> Unit = { ProvideTvScrollActivity { TvPosterWallTheme { TvSubscriptionsPage(it) } } }
            if (touchInput) TabletSubscriptionsPage(modifier, wall) else wall(modifier)
        },
        // 一部作品的订阅详情 (收藏菜单里的「订阅详情」): 同订阅页里的订阅详情, 单独一页
        LocalSubscriptionDetailPage provides SubscriptionDetailPage { subjectId, onBack, modifier ->
            ProvideTvScrollActivity {
                TvPosterWallTheme { TvSubscriptionDetailPage(subjectId, onBack, modifier) }
            }
        },
        // 缓存页的选源: 与播放器同一块选源面板; 平板模式是全屏的「下载第 N 话」(同播放页的选择数据源), 选集也是全屏那一页
        LocalTvDownloadMediaPickerVariant provides if (touchInput) {
            TvDownloadMediaPickerVariant { TabletDownloadSourcePage(it) }
        } else {
            TvDownloadMediaPickerVariant { TvDownloadSourcePanel(it) }
        },
        LocalDownloadEpisodePickerVariant provides if (touchInput) {
            DownloadEpisodePickerVariant { state, onBack, onConfirm -> TabletDownloadEpisodePage(state, onBack, onConfirm) }
        } else {
            null
        },
        // 缓存页一打开就准备选源背后的模糊背景, 按下载时不用再等 (平板模式的选源没有这层背景)
        LocalTvDownloadPickerPrewarm provides if (touchInput) null else { subjectId -> PrepareTvDownloadPickerBackdrop(subjectId) },
        // 设置页: 电视是原生三栏 (要打字的设置在手机 Web 控制台里填), 触屏是同一份清单的触屏版
        LocalSettingsScreenVariant provides SettingsScreenVariant { vm, initialTab, licenses, modifier ->
            TvSettingsPage(vm, initialTab, licenses, modifier)
        },
    ) { TouchPhoneTheme { // 手机上页面与根上挂的弹窗同一套配色 (见 TouchPhoneTheme)
        // 启动页的颜色抄一份, 下次冷启动主题读出来之前的占位用 (见 FormFactorStartupPlaceholder): 在手机的配色层里读, 手机上是手机那套浅色
        val logoContext = LocalContext.current
        val logoColors = tvStartupLogoColors()
        LaunchedEffect(logoColors) { TvStartupLogoPaletteMirror.write(logoContext, logoColors) }
        LaunchSplash.SyncEffect(logoColors.background)
        // 长按手势兜不兜、菜单开不开, 都要先看当前在哪个目的地:
        //  - 播放页: 长按返回归播放器自己 (收叠层, 注册在栈顶), 播放键本来就在播放器语义里;
        //  - 登录/授权这类流程页: 中途跳走会把没做完的流程整个丢掉, 长按保持普通语义
        // Navigation 3: 当前目的地就是返回栈栈顶那个路由对象 (原先是 currentBackStackEntry.destination).
        // runCatching 仍要留着: 返回栈由 AniAppContent 组合时才 setBackStack, 本函数在它外面, 冷启动
        // 那几帧读它会抛 (见 AniNavigator.backStack)
        val currentDestinationClaimable = {
            val route = runCatching { aniNavigator.backStack.lastOrNull() }.getOrNull()
            route != null &&
                    route !is NavRoutes.EpisodeDetail &&
                    route !is NavRoutes.OAuthAuthorize &&
                    route !is NavRoutes.TvOnboarding
        }
        // **两个长按各配各的** (设置-界面, 见 [TvLongPressAction]), 默认都开动作面板:
        //
        // - **长按播放键**几乎不存在误触 (没人会按住播放键不放), 而"长按媒体键弹出媒体面板"本身
        //   也讲得通. 它原先是"直接跳回正在播放"的盲跳, 默认改成开面板 = "先看一眼再确认";
        //   想要旧手感的人把它设回 [TvLongPressAction.Resume] 即可.
        // - **长按返回**是精简遥控器 (Chromecast 那类, 没有播放键) 唯一够得到面板的入口, 所以
        //   三档里唯独它允许 [TvLongPressAction.None] (完全不认领).
        //
        // 之所以按"每个键做什么"配而不是"哪些键能开面板"三选一: 后者有个空档 —— 选"只有返回键
        // 开面板"时长按播放键就闲置了, 而那个手势本身有用. 拆开之后还多出一个组合:
        // 返回开面板 + 播放直接回去, 两个手势分工而不是重复.
        //
        // 长按返回这条是栈底兜底 (最先注册), 播放器的"收叠层"处理器比它优先.
        var showQuickMenu by remember { mutableStateOf(false) }
        // 应用替用户打开 (开始移动缓存之后, 见 TvActionPanelRequests): 焦点落在顶上的任务那一格
        var quickMenuFocusTasks by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            TvActionPanelRequests.taskRequests.collect {
                if (currentDestinationClaimable()) {
                    quickMenuFocusTasks = true
                    showQuickMenu = true
                }
            }
        }
        val themeSettings = LocalThemeSettings.current
        val backLongPressAction by rememberUpdatedState(themeSettings.tvBackLongPress)
        val playLongPressAction by rememberUpdatedState(themeSettings.tvPlayLongPress)
        // 保留的会话与 AniAppContent 里是同一个 Activity 级 ViewModel (viewModel 同 owner 同 key
        // 返回同一实例), 这里拿它只为把把手传给面板 (读 session/progress/status + close).
        val retainSession = LocalAniUiBehavior.current.retainPlaybackSession &&
                LocalThemeSettings.current.tvRetainPlaybackSession
        val sessionHolder = viewModel { RetainedPlaybackSessionHolder() }
        val playbackEntry: PlaybackSessionEntry =
            if (retainSession) sessionHolder else PlaybackSessionEntry.None
        // Web 控制台: 播放页不在前台时, 网页上的「在电视上打开播放器」要知道回哪个会话
        val currentPlaybackEntry by rememberUpdatedState(playbackEntry)
        DisposableEffect(Unit) {
            TvRemoteControl.playbackSessionProvider = { currentPlaybackEntry.session }
            TvRemoteControl.playbackStatusProvider = { currentPlaybackEntry.status }
            // 手机上「关闭」了跟着电视的会话: 电视连后台会话一起关 (见 TvRemoteControl.closePlayer)
            TvRemoteControl.playbackSessionCloser = { currentPlaybackEntry.close() }
            // 手机「缓存」标签删正在播的那条缓存时多提示一句 (同电视缓存页的删除确认框)
            TvRemoteControl.playingCacheProvider = { currentPlaybackEntry.playingCache }
            onDispose {
                TvRemoteControl.playbackSessionProvider = null
                TvRemoteControl.playbackStatusProvider = null
                TvRemoteControl.playbackSessionCloser = null
                TvRemoteControl.playingCacheProvider = null
            }
        }
        // 后台会话的提示 (准备好了 / 出问题) 同步给 Web 控制台, 与电视上的 toast 同一份文案.
        // notices 是 SharedFlow, 与 AniAppContent 那个收集者各收各的
        val noticeTexts = rememberRetainedPlaybackNoticeTexts()
        LaunchedEffect(sessionHolder, noticeTexts) {
            sessionHolder.notices.collect { TvRemoteControl.postNotice(noticeTexts.textOf(it)) }
        }
        // 播放页不在前台时手机上照样能换源: 后台会话照常搜源解析 (见 RegisterTvRemoteBackgroundPlayer).
        // key(vm): 换会话时旧把手注销、新把手登记
        if (retainSession) {
            sessionHolder.currentViewModel?.let { vm ->
                key(vm) { RegisterTvRemoteBackgroundPlayer(vm) }
            }
        }
        // 两个键的动作走同一段逻辑, 只是各读各的设置.
        //
        // Panel 档没有会话时照样开面板 (不 toast"没有正在播放"): 面板里那张压暗的占位卡把同一句话
        // 说了, 还顺带演示了这手势是干什么的 —— 一个只在没会话时才冒出来的 toast, 恰好只有不知道
        // 这手势的人会看到, 却什么也没让他们看见.
        //
        // Resume 档没有会话时**认领 + toast**: 那一档就是"一步跳回去", 没得跳时手势不能像死了一样.
        val toaster = LocalToaster.current
        val noSessionText = stringResource(Lang.playback_session_none)
        val performLongPress: (TvLongPressAction) -> Boolean = perform@{ action ->
            if (!currentDestinationClaimable()) return@perform false
            when (action) {
                TvLongPressAction.Panel -> {
                    showQuickMenu = true
                    true
                }

                TvLongPressAction.Resume -> {
                    val session = playbackEntry.session
                    if (session != null) {
                        // force: 回到已经在播的这一集, 跳过一起看跟随模式的导航守卫
                        aniNavigator.navigateEpisodeDetails(session.subjectId, session.episodeId, force = true)
                    } else {
                        toaster.toast(noSessionText)
                    }
                    true
                }

                TvLongPressAction.None -> false
            }
        }
        TvBackLongPressHandler { performLongPress(backLongPressAction) }
        // 动作面板顶上那张卡在没有会话时显示「接下来播放」, 它的目标就由这条链算.
        // 起在根部而不是面板里: 面板要**同步**读到结果 (卡片能不能按决定了默认焦点落点),
        // 面板打开时才现算的话, 数据晚到就会把落点挪走 —— 见 TvUpNextStore 的文档
        LaunchedEffect(touchInput) { TvUpNextStore.run(touch = touchInput) }
        TvKeyLongPressHandler(playLongPress) { performLongPress(playLongPressAction) }
        // 首次启动引导的登录那一步: 盖在主页上, 做完 (登录或跳过) 才算引导做完; 返回 = 回到检测网络那一页.
        // 做完接订阅的引导 (它盖上了这一层才撤)
        TvOnboardingLoginHost(
            onFinished = { TvOnboardingGate.markDone(appContext) },
            onBack = { aniNavigator.navigate(NavRoutes.TvOnboarding) },
            onNewUserFinished = { rootScope.launch { profileManager.finishPendingLogin() } },
            next = { subscribeFlow.introAfterFirstRun(hasGuide = !phone) { TvOnboardingGate.clearSubscribeGuideDue(appContext) } },
        )
        // 选人页 (启动时或设置账号页里的「切换用户」打开)
        TvUserProfilePickerHost(aniNavigator)
        // 一起看: 跟随房主时被带到房主那一集
        TvTogetherHost(aniNavigator, playbackEntry)
        // 「Web 控制台」二维码弹窗: 侧边栏 (主页 / 搜索页 / 详情页) 与头像菜单都只调 TvRemoteControl.showDialog
        TvRemoteControlDialogHost()
        // 手机在局域网里找到这台设备、第一次连接时问要不要允许 (见 RemotePairing)
        TvRemotePairingHost()
        // 更新后第一次打开时的「本版新功能」页 / 发版后补的通知 (见 TvWhatsNew); 关掉时接订阅的「要用订阅吗」(每个档一次), 它盖上了才撤
        TvWhatsNewHost(beforeClose = { if (!phone) subscribeFlow.introAfterWhatsNew() })
        // 应用自己改用户设置时告知或询问 (见 SettingAdjustments)
        TvSettingAdjustmentHost()
        // 手机上的基础订阅: 到点的播出提醒、点开提醒进详情、第一次订阅的通知说明框 (见 TouchSubscriptionReminderHost; 电视与平板 (窗口宽时) 什么都不做)
        TouchSubscriptionReminderHost(aniNavigator)
        // 应用内通知 (反馈回复、待处理的本地收藏、发版后的通知等): 进应用时有新的就在首页打开通知弹窗 (见 TvNoticeHost)
        TvNoticeHost(
            aniNavigator,
            onMainPage = {
                startupLogo?.visible != true && runCatching { aniNavigator.backStack.lastOrNull() }.getOrNull() is NavRoutes.Main
            },
            // 通知横幅在有侧边栏的页面上弹 (首页、搜索、条目详情; 横幅位由那一页挂, 见 TvNoticeBubbleHost)
            onBannerPage = {
                startupLogo?.visible != true && tvNoticeBannerRoute(runCatching { aniNavigator.backStack.lastOrNull() }.getOrNull())
            },
        )
        // 「标记看过后删除缓存」删了缓存时弹提示 (标记可能在任何一页或 Web 控制台发生)
        TvMarkedDoneCacheDeletionToasts()
        // 存储快满、缓存下载被全部暂停时弹提示 (见 DownloadSpaceGuard)
        TvLowSpaceToasts()
        // 正在播的资源接不上了、在后台换源时弹提示 (见 PlaybackHandover)
        TvPlaybackHandoverToasts()
        // 更新后第一次打开的「本版新功能」页能不能盖上: 在首页, 而且这次不是新用户先登录 (留到下次). 见 TvWhatsNew
        val whatsNewAllowed = {
            !newUserLoginPending && runCatching { aniNavigator.backStack.lastOrNull() }.getOrNull() is NavRoutes.Main
        }
        // 打开应用时弹一次二维码 (设置-界面 / 弹窗里都能关), 见 TvRemoteControl.showDialogOnLaunch.
        // 等地址期间可能已经不在首页了 (休眠后进程重建会恢复到离开时那个页), 那就不弹;
        // 这次启动走了引导页也不弹 —— 引导的登录那一步刚给过同一个码; 先选人或新用户先登录时同理;
        // 应用为换人 / 改成本地用户自己重启进来的也不弹 —— 那不是用户打开应用
        // 进应用时的几层一个关了下一个出 (docs/contributing/code/notices.md 规则 5): 本版新功能页 (更新后第一次打开) →
        // 订阅的引导 (本版新功能关掉时接上的; 首次引导里改成本地用户、重启过来的这时接上) →
        // 控制台二维码弹窗 → 有没看过的通知就在右下角弹通知气泡 (TvNotices.startBubbles, 由 TvNoticeHost 弹)
        // 手机上不弹二维码: 控制台随时能从动作面板打开
        val launchConsoleDialog = !phone
        LaunchedEffect(Unit) {
            TvWhatsNew.prepare(appContext, onboardingPending)
            // 启动页盖着的时候先不弹, 等它撤了再说
            if (startupLogo != null) snapshotFlow { startupLogo.visible }.first { !it }
            // 冷启动进首页时启动页撤之前已经决定过, 这里拿同一个结果; 先选人的这时才决定. 盖了就等它关掉
            if (TvWhatsNew.showOnLaunch(appContext, whatsNewAllowed)) TvWhatsNew.launchContent.first { it == null }
            // 首次引导走完而订阅的引导还没接上 (见 TvOnboardingGate.subscribeGuideDue): 这时接上
            if (!onboardingPending && TvOnboardingGate.subscribeGuideDue(appContext)) {
                subscribeFlow.introAfterFirstRun(hasGuide = !phone) { TvOnboardingGate.clearSubscribeGuideDue(appContext) }
            }
            subscribeFlow.awaitOnboardingClosed()
            if (launchConsoleDialog) {
                TvRemoteControl.showDialogOnLaunch {
                    !onboardingPending && !pickerOnLaunch && !newUserLoginPending && !profileRestart &&
                            runCatching { aniNavigator.backStack.lastOrNull() }.getOrNull() is NavRoutes.Main
                }?.join()
            }
            TvNotices.startBubbles()
        }
        // 从别的页退回首页 (如看完一集): 通知取过超过一会儿就取一次, 回到首页时新的那条正好提示 (见 TvWhatsNew.refreshNoticesOnReturnHome)
        LaunchedEffect(Unit) {
            aniNavigator.awaitBackStack()
            snapshotFlow { aniNavigator.backStack.lastOrNull() is NavRoutes.Main }
                .drop(1).filter { it }.collect { TvWhatsNew.refreshNoticesOnReturnHome() }
        }
        // 应用更新的那一份状态 (查新版本、下载、安装): 挂在这一层, 走到哪一页都不停; 设置页与动作面板顶上的下载那一格经
        // LocalAppUpdateViewModel 读它 (见 TvAppUpdateHost)
        val appUpdate = viewModel { AppUpdateViewModel() }
        // 手机上是另画的一版 (正在播放、网络、控制台码, 见 TouchPhoneActionPanel.kt); 应用更新的那一格同电视读 LocalAppUpdateViewModel
        // (更新下载失败、安装被取消时应用替用户打开面板, 要看得到进度、重试与安装)
        if (showQuickMenu && isTouchPhone()) CompositionLocalProvider(LocalAppUpdateViewModel provides appUpdate) {
            TouchPhoneActionPanel(
                aniNavigator,
                playbackEntry,
                onDismissRequest = {
                    showQuickMenu = false
                    quickMenuFocusTasks = false
                },
            )
        } else if (showQuickMenu) CompositionLocalProvider(LocalAppUpdateViewModel provides appUpdate) {
            val context = LocalContext.current
            val appTerminator = remember { KoinPlatform.getKoin().get<AppTerminator>() }
            TvQuickActionMenu(
                navigator = aniNavigator,
                playback = playbackEntry,
                refreshHost = pageRefresh,
                shuffleHost = pageShuffle,
                adjustHost = pageAdjust,
                onGoHome = {
                    // 焦点交接走标志 (探索页消费, 见 TvBackLongPressHost.pendingHomeFocus);
                    // 不在 Main 上时先 pop 回去, 落在别的 tab 上由主壳看着标志补一步切换
                    backLongPress.pendingHomeFocus = true
                    val onMain = runCatching {
                        aniNavigator.backStack.lastOrNull() is NavRoutes.Main
                    }.getOrNull() == true
                    if (!onMain) aniNavigator.popBackOrNavigateToMain(MainScreenPage.Exploration)
                },
                onExitApp = { exitTvApp(context, appTerminator) },
                onDismissRequest = {
                    showQuickMenu = false
                    quickMenuFocusTasks = false
                },
                focusTasks = quickMenuFocusTasks,
                tvRemote = touchInput,
            )
        }
        // 页面里的调整入口打开的编辑窗口 (海报墙大小 / 标签顺序 / 播放器按钮). 装在这一层: 用应用的主题,
        // 不带上某一页自己的配色与局部状态
        TvAdjustWindowHost(adjustWindows)
        TvNativeMenuLayer(nativeMenus)
        if (!phone) TvSubscribeFlowEffects(subscribeFlow, aniNavigator)
        Box(
            Modifier
                // 首次启动引导的后两步盖在主页上 (独立窗口): 那个窗口刚出现的零点几秒还没接管按键, 这时按的键会落到
                // 下面的主页 (返回键弹出退出确认 / 确认键点开条目). 引导层、选人页与「本版新功能」页显示期间主页一个键都不处理; 启动页盖着时同理
                .onPreviewKeyEvent {
                    TvOnboardingLogin.request.value != null || TvUserProfilePicker.visible.value || startupLogo?.visible == true ||
                            TvWhatsNew.launchContent.value != null
                }
                .tvNativeMenuKeys(nativeMenus, backLongPress)
                .tvKeyLongPressInterceptor(backLongPress)
                .tvKeyLongPressInterceptor(playLongPress)
                .tvNavKeyInterceptor(navKeys)
                .tvTouchKeyboardMode()
                .touchTextSelectionHost(),
        ) {
            // 引导的欢迎页据此报图标位置, 启动页交接给它 (见 TvStartupLogoState.handOffToWelcome)
            // 应用更新挂在这一层 (见 TvAppUpdateHost), 首页据 LocalAppUpdateViewModel 不再挂一份
            CompositionLocalProvider(LocalTvStartupLogo provides startupLogo, LocalAppUpdateViewModel provides appUpdate) {
                if (touchInput) {
                    // 触屏设备上动作面板的入口 (侧边栏条目读它), 与两个长按走同一道"本页可认领"判据.
                    // 电视上不包这一层, content 原样组合
                    val openActionPanel = remember { { if (currentDestinationClaimable()) showQuickMenu = true } }
                    CompositionLocalProvider(LocalTvOpenActionPanel provides openActionPanel) {
                        // 手机上底栏画在应用外面一层, 推进来的页上照样在 (见 TouchPhoneChromeHost)
                        TouchPhoneChromeHost(aniNavigator, playbackEntry) {
                            content()
                            snackbars?.let { SnackbarToastHost(it, startInset = if (phone) null else tvShellRailInset()) }
                        }
                        // 搜索框里的、别的应用复制的 Bangumi 链接 (提示要点得到, 所以在这一层)
                        TouchExternalLinksHost(aniNavigator)
                    }
                    TouchFeedbackHost()
                } else {
                    content()
                }
            }
            // 播放时下好了也等退出播放再装 (见 TvAppUpdateHost)
            var inPlayer by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                aniNavigator.awaitBackStack()
                snapshotFlow { aniNavigator.backStack.lastOrNull() is NavRoutes.EpisodeDetail }.collect { inPlayer = it }
            }
            TvAppUpdateHost(appUpdate, inPlayer)
            if (startupLogo != null) {
                LaunchedEffect(Unit) {
                    // 返回栈要等应用状态读出来才有 (见 AniAppContent), 在那之前下面是空的, 先盖着.
                    // 进程重建恢复到播放器、详情页这些页时没有首屏封面可等, 栈一就位就撤
                    when (val top = aniNavigator.awaitBackStack().lastOrNull()) {
                        is NavRoutes.Main -> {
                            // 初始页设成下载、订阅: 这两页的图不记进启动进度, 不等
                            if (top.initialPage != MainScreenPage.Exploration && top.initialPage != MainScreenPage.Collection) {
                                AniStartupProgress.expectNoCovers()
                            }
                            // 打开应用先选人时由选人页那边撤 (见上面 pickerOnLaunch 那段)
                            if (!pickerOnLaunch) {
                                // 「本版新功能」页说明一到就盖上, 首屏在它背后接着加载; 启动页等首屏好了、也等这个决定, 主页不露出来
                                val whatsNew = async {
                                    TvWhatsNew.showOnLaunch(appContext, whatsNewAllowed, startupLogo::awaitFirstScreenReady)
                                }
                                startupLogo.dismissWhenFirstScreenReady(cover = { whatsNew.await() })
                            }
                        }
                        is NavRoutes.TvOnboarding -> startupLogo.handOffToWelcome()
                        else -> startupLogo.dismiss()
                    }
                }
                TvStartupLogo(startupLogo, tvStartupLogoColors())
            }
            // 换人重启进来时盖在最上面的那一帧 (与重启途中显示的是同一张), 首页封面加载好了再淡出
            TvProfileSwitchLandingHost()
        }
    } }
}

/** 首次启动引导的 TV 变体: 检测网络那一页. 登录那一步做完才记下标记 (见根部的 TvOnboardingLoginHost 与 [TvOnboardingGate]). */
private class TvOnboardingVariantImpl(override val pendingOnLaunch: Boolean) : TvOnboardingVariant {
    @Composable
    override fun Page(onFinished: () -> Unit, modifier: Modifier) {
        // 选好连接方式就换成主页, 登录层 (TvOnboardingLoginHost, 装在根部) 盖在上面, 主页在下面照常加载
        TvOnboardingPage(
            onModeChosen = { assumeViaMirror ->
                TvOnboardingLogin.request.value = assumeViaMirror
                onFinished()
            },
            modifier = modifier,
        )
    }
}

/** 平板模式 (触屏) 的详情页, 播放器内嵌的介绍页仍用 [TvSubjectDetailsPageVariant]. */
private val TvTouchSubjectDetailsPageVariant = TvPadSubjectDetailsPageVariant(TvSubjectDetailsPageVariant)
