/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ios

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.SystemFileSystem
import me.him188.ani.app.data.persistent.database.DeviceAniDatabase
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.data.repository.user.UserRepository
import me.him188.ani.app.domain.foundation.BangumiEchTransport
import me.him188.ani.app.domain.foundation.HttpClientProvider
import me.him188.ani.app.domain.foundation.IosEchTransport
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.domain.media.cache.engine.AlwaysUseTorrentEngineAccess
import me.him188.ani.app.domain.media.cache.engine.HttpMediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.TorrentEngineAccess
import me.him188.ani.app.domain.media.cache.storage.MediaSaveDirProvider
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.hls.HlsPlaybackPreparer
import me.him188.ani.app.domain.media.hls.PlatformHlsPlaybackPreparer
import me.him188.ani.app.domain.media.resolver.ApiVideoMediaResolver
import me.him188.ani.app.domain.media.resolver.HttpStreamingMediaResolver
import me.him188.ani.app.domain.media.resolver.IosWebMediaResolver
import me.him188.ani.app.domain.media.resolver.LocalFileUriMediaResolver
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.app.domain.media.resolver.CloudDriveMediaResolver
import me.him188.ani.app.domain.media.range.ParallelRangePlayback
import me.him188.ani.app.domain.mediasource.web.captcha.CaptchaBrowserFactory
import me.him188.ani.app.domain.mediasource.web.captcha.ImageCaptchaRecognizer
import me.him188.ani.app.domain.mediasource.web.captcha.WkWebViewCaptchaBrowserFactory
import me.him188.ani.app.domain.profile.UserProfileRegistry
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.FollowSeriesMode
import me.him188.ani.app.domain.subscription.SubscriptionFollowSeries
import me.him188.ani.app.domain.torrent.DefaultTorrentManager
import me.him188.ani.app.domain.torrent.TorrentManager
import me.him188.ani.app.domain.torrent.engines.PikPakEngine
import me.him188.ani.app.domain.tvremote.TvDownloadsMediaResolver
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.BrowserNavigator
import me.him188.ani.app.navigation.IosBrowserNavigator
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.platform.AniHostingUIViewController
import me.him188.ani.app.platform.AppDataEraser
import me.him188.ani.app.platform.AppRestarter
import me.him188.ani.app.platform.AppStartupTasks
import me.him188.ani.app.platform.DevSwitches
import me.him188.ani.app.platform.GrantedPermissionManager
import me.him188.ani.app.platform.IosContext
import me.him188.ani.app.platform.IosContextFiles
import me.him188.ani.app.platform.IosSystemNotificationSchedule
import me.him188.ani.app.platform.IosSystemNotifier
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.platform.ManualRelaunchRestarter
import me.him188.ani.app.platform.PermissionManager
import me.him188.ani.app.platform.StartupTimeMonitor
import me.him188.ani.app.platform.StepName
import me.him188.ani.app.platform.SystemNotificationSchedule
import me.him188.ani.app.platform.SystemNotifier
import me.him188.ani.app.platform.createAppRootCoroutineScope
import me.him188.ani.app.platform.getCommonKoinModule
import me.him188.ani.app.platform.platformToast
import me.him188.ani.app.platform.rememberPlatformWindow
import me.him188.ani.app.platform.startCommonKoinModule
import me.him188.ani.app.platform.torrentMediaResolvers
import me.him188.ani.app.platform.trace.recordAppStart
import me.him188.ani.app.tools.update.IosUpdateInstaller
import me.him188.ani.app.tools.update.UpdateInstaller
import me.him188.ani.app.ui.debugconsole.startIosDebugConsole
import me.him188.ani.app.ui.remote.startIosSyncOnlyServer
import me.him188.ani.app.ui.foundation.TestGlobalLifecycleOwner
import me.him188.ani.app.ui.foundation.layout.LocalPlatformWindow
import me.him188.ani.app.ui.foundation.layout.ProvideBoundedLayers
import me.him188.ani.app.ui.foundation.navigation.LocalOnBackPressedDispatcherOwner
import me.him188.ani.app.ui.foundation.navigation.LocalPlatformBackGesture
import me.him188.ani.app.ui.foundation.navigation.SkikoOnBackPressedDispatcherOwner
import me.him188.ani.app.ui.foundation.tv.tvTouchPlatformScroll
import me.him188.ani.app.ui.foundation.widgets.ActionToastState
import me.him188.ani.app.ui.foundation.widgets.ActionToastHost
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.PlatformToaster
import me.him188.ani.app.ui.foundation.widgets.rememberActionToastState
import me.him188.ani.app.ui.main.AniApp
import me.him188.ani.app.ui.main.AniAppContent
import me.him188.ani.app.ui.main.InstallTvTouchPageVariants
import me.him188.ani.app.ui.main.TouchPhoneLaunch
import me.him188.ani.app.ui.main.TouchPhoneLaunchPlaceholder
import me.him188.ani.app.ui.main.TvTouchAniUiBehavior
import me.him188.ani.app.videoplayer.player.AniAVKitMediampPlayerFactory
import me.him188.ani.utils.analytics.Analytics
import me.him188.ani.utils.httpdownloader.HttpDownloader
import me.him188.ani.utils.io.SystemCacheDir
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.SystemSupportDir
import me.him188.ani.utils.io.absolutePath
import me.him188.ani.utils.io.createDirectories
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.logging.IosLoggingConfigurator
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.annotations.TestOnly
import org.koin.core.context.startKoin
import org.koin.dsl.module
import org.openani.mediamp.MediampPlayerFactory
import org.openani.mediamp.ffmpeg.FFmpegKit
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.UIKit.NSLayoutConstraint
import platform.UIKit.UIDevice
import platform.UIKit.UIUserInterfaceIdiomPhone
import platform.UIKit.UIViewController
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.getUnhandledExceptionHook
import kotlin.native.setUnhandledExceptionHook
import kotlin.native.terminateWithUnhandledException

class AniIosApplication(
    val context: IosContext,
    val aniNavigator: AniNavigator,
    val onBackPressedDispatcherOwner: SkikoOnBackPressedDispatcherOwner,
    private val scope: CoroutineScope,
) {
    /**
     * 处理从应用外面交进来的链接 (见 openIosUrl). 由 Swift 的 `onOpenURL` 调用.
     *
     * @return 是否识别了这个链接
     */
    @Suppress("unused") // used in Swift
    fun openUrl(url: String): Boolean = openIosUrl(url)
}

// Called from Swift
@Suppress("unused")
fun startIosApp(): AniIosApplication {
    IosDataEraser.eraseIfRequested() // 要在打开任何文件之前
    val startupTimeMonitor = StartupTimeMonitor()
    val scope = createAppRootCoroutineScope()

    val context = IosContext(
        IosContextFiles(
            cacheDir = SystemCacheDir.apply { createDirectories() },
            dataDir = SystemSupportDir.apply { createDirectories() },
        ),
    )
    startupTimeMonitor.mark(StepName.WindowAndContext)

    AppStartupTasks.printVersions()
    IosLoggingConfigurator.configure(context.files.logsDir.path, SystemFileSystem)
    installUnhandledExceptionHook()
    initializeIosFfmpegRuntime()

    // 画中画/后台播放需要 playback 音频会话, 必须在任何播放开始前激活.
    // (原为音量管理器 IosAudioManager 的懒加载副作用, 时序不可靠)
    @OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
    fun activateAudioSession() {
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, error = null)
        session.setActive(true, withOptions = 0uL, error = null)
    }
    activateAudioSession()
    startupTimeMonitor.mark(StepName.Logging)

    // 调试开关的状态先在这里建好 (见 DevSwitches): 后台线程与组合第一次同时访问时, 组合一读就抛
    DevSwitches.all
    // 本进程属于哪个用户: 在建数据库与配置 (startKoin) 之前从文件读出来, 见 UserProfiles. iPad 上只有 1 号用户, 记的是它改没改成本地用户
    UserProfiles.install(UserProfileRegistry.load(context.files.dataDir.resolve(UserProfileRegistry.FILE_NAME)))

    val koin = startKoin {
        modules(getCommonKoinModule({ context }, scope))
        modules(getIosModules(context, context.files.dataDir.resolve("torrent"), scope))
    }.startCommonKoinModule(context, scope).koin
    startupTimeMonitor.mark(StepName.Modules)
    // iPhone 与 iPad 上订阅就是连同系列一起跟: 不等界面, 连着电视时应用一起来就同步
    koin.get<SubscriptionFollowSeries>().mode = FollowSeriesMode.Always
    val userRepository = koin.get<UserRepository>()
    runBlocking { applyInitialPadUiScale(context, koin.get()) } // 界面一出来就按它排

    val analyticsInitializer = scope.launch {
        val settingsRepository = koin.get<SettingsRepository>()
        val settings = settingsRepository.analyticsSettings.flow.first()
        settingsRepository.analyticsSettings.update { settings }
        if (settings.isBugReportEnabled) {
            AppStartupTasks.initializeSentry(settings.deviceId)
        }
//        if (settings.isAnalyticsEnabled) {
//            AppStartupTasks.initializeAnalytics {
//                AnalyticsImpl(
//                    AnalyticsConfig.create(),
//                    settings.deviceId,
//                    userId = { userRepository.selfInfoFlow.first()?.id },
//                    AnalyticsSecrets(
//                        apiSecret = AniBuildConfigIos.firebaseGAApiSecret,
//                        firebaseAppId = AniBuildConfigIos.firebaseGAAppId,
//                    ),
//                    scope.coroutineContext,
//                ).apply {
//                    init()
//                }
//            }
//        }
    }

    koin.get<TorrentManager>() // start sharing, connect to DHT now
    startIosDebugConsole(context.files.dataDir, context.files.logsDir) // debug 包: 开发机经局域网调试本机 (见 DebugConsole)
    startIosSyncOnlyServer(context.files.dataDir, scope) // 给别的手机、平板同步用的小服务 (见 SyncOnlyServer)
    startIosSystemNotices(context.files.dataDir, scope) // 系统通知与后台刷新 (见 IosSystemNotices)
    startIosTvRemoteNowPlaying(scope) // 手机遥控电视时控制中心跟着电视 (见 IosTvRemoteNowPlaying)
    startIosLocalNowPlaying(scope) // 本机播放时控制中心与锁屏跟着这台设备的播放器 (见 IosLocalNowPlaying)
    startIosQuickActions(scope) // 桌面图标长按的快捷操作 (见 IosQuickActions)

    val aniNavigator = AniNavigator()
    val onBackPressedDispatcherOwner = SkikoOnBackPressedDispatcherOwner(
        aniNavigator,
        @OptIn(TestOnly::class)
        TestGlobalLifecycleOwner, // TODO: ios lifecycle
    )

    runBlocking { analyticsInitializer.join() }
    startupTimeMonitor.mark(StepName.Analytics)

    scope.launch {
        analyticsInitializer.join()
        Analytics.recordAppStart(startupTimeMonitor)
    }

    return AniIosApplication(
        context = context,
        aniNavigator = aniNavigator,
        onBackPressedDispatcherOwner = onBackPressedDispatcherOwner,
        scope = scope,
    )
}

/**
 * Persists the original exception using the currently configured writers before delegating
 * to the previous hook or terminating the process.
 */
@OptIn(ExperimentalNativeApi::class)
internal fun installUnhandledExceptionHook() {
    val previous = getUnhandledExceptionHook()
    setUnhandledExceptionHook { throwable ->
        try {
            logger("AniIos").error(throwable) { "Uncaught Kotlin exception, terminating" }
            IosLoggingConfigurator.flush()
        } catch (_: Throwable) {
            // Never let logging failures hide the original exception.
        }
        if (previous != null) {
            previous(throwable)
        } else {
            terminateWithUnhandledException(throwable)
        }
    }
}

private fun initializeIosFfmpegRuntime() {
    val resourcePath = NSBundle.mainBundle.resourcePath ?: return
    val runtimePath = "$resourcePath/FFmpegRuntime"
    if (NSFileManager.defaultManager.fileExistsAtPath(runtimePath)) {
        FFmpegKit.initialize(runtimePath)
    }
}

@Suppress("FunctionName", "unused") // used in Swift
fun MainViewController(app: AniIosApplication): UIViewController {
    // iPhone 冷启动的开屏从这一刻起盖着, 首屏好了才撤 (见 TouchPhoneLaunchCover)
    if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPhone) TouchPhoneLaunch.begin()
    // 画布不透明的话每帧先整张清成白 (浅色) 再画页面; 转屏时画布先变成新的大小、页面还按旧尺寸排着, 没画到的地方就是一大片白。
    // 不透明关掉: 没画到的地方是透明的, 露出底下垫黑的那层 (见 Swift 的 MyUIViewController.blackenPage)。平时页面整屏都画满, 看不出区别
    val contentViewController = ComposeUIViewController(configure = { opaque = false }) {
        // 弹窗、菜单开出来的每一层都有大小上限、跟着界面缩放 (见 ProvideBoundedLayers)
        ProvideIosResourceEnvironment { ProvideBoundedLayers {
            CompositionLocalProvider(
                LocalOnBackPressedDispatcherOwner provides app.onBackPressedDispatcherOwner,
                LocalContext provides app.context,
                // 左边缘右滑返回: Compose 自带, 返回前要先做别的页面也接 (见 PlatformBackGesture)
                LocalPlatformBackGesture provides IosBackGesture,
            ) {
                // 电视界面 (同电视包装在平板上的样子, 见 InstallTvTouchPageVariants; 配色在那里面换, 见 TouchTheme)
                // 主题读出来之前接住系统开屏页 (同一张: 底色与正中的图标, 见 TouchPhoneLaunchCover)
                AniApp(uiBehavior = TvTouchAniUiBehavior, loadingPlaceholder = { TouchPhoneLaunchPlaceholder() }) {
                    val platformWindow = rememberPlatformWindow()
                    CompositionLocalProvider(
                        LocalPlatformWindow provides platformWindow,
                    ) {
                        Box(
                            Modifier.background(color = MaterialTheme.colorScheme.surfaceContainerLowest)
                                .fillMaxSize(),
                        ) {
                            Box(Modifier.fillMaxSize()) {
                                val paddingByWindowSize by animateDpAsState(0.dp)

                                // toast: 交给系统样子的顶部胶囊 (Swift 的 PhoneToastHost, 见 PlatformToast), 带点按动作的 (后台播放的提示) 点得到;
                                // Swift 没设好时退回画在应用里 (ActionToastState, 有原生的就不建)
                                val nativeToast = platformToast
                                val toaster = if (nativeToast != null) remember(nativeToast) { PlatformToaster(nativeToast) } else rememberActionToastState(plain = null)

                                CompositionLocalProvider(
                                    LocalNavigator provides app.aniNavigator,
                                    LocalToaster provides toaster,
                                    *tvTouchPlatformScroll(),
                                ) {
                                    Box(Modifier.padding(all = paddingByWindowSize)) {
                                        InstallTvTouchPageVariants(app.aniNavigator) { AniAppContent(app.aniNavigator) }
                                        (toaster as? ActionToastState)?.let { ActionToastHost(it) }
                                        // 改成本地用户等要重开应用时: 请用户从后台关掉再打开 (iOS 应用不能自己重开)
                                        ManualRelaunchPrompt()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } }
    }

    return AniHostingUIViewController().apply {
        addChildViewController(contentViewController)
        view.addSubview(contentViewController.view)
        fillMaxSize(this, contentViewController)
    }
}

private fun fillMaxSize(container: AniHostingUIViewController, contentViewController: UIViewController) {
    contentViewController.didMoveToParentViewController(container)
    contentViewController.view.translatesAutoresizingMaskIntoConstraints = false

    NSLayoutConstraint.activateConstraints(
        listOf(
            contentViewController.view.topAnchor.constraintEqualToAnchor(container.view.topAnchor),
            contentViewController.view.bottomAnchor.constraintEqualToAnchor(container.view.bottomAnchor),
            contentViewController.view.leadingAnchor.constraintEqualToAnchor(container.view.leadingAnchor),
            contentViewController.view.trailingAnchor.constraintEqualToAnchor(container.view.trailingAnchor),
        ),
    )
}

fun getIosModules(
    context: IosContext,
    defaultTorrentCacheDir: SystemPath,
    coroutineScope: CoroutineScope,
) = module {
    single<TorrentEngineAccess> { AlwaysUseTorrentEngineAccess }

    single<PermissionManager> {
        GrantedPermissionManager
    }
    single<BrowserNavigator> { IosBrowserNavigator() }
    single<AppDataEraser> { IosDataEraser } // 「调试」里的清除所有数据
    single<AppRestarter> { ManualRelaunchRestarter } // 改成本地用户等: 改完请用户手动重开 (见 ManualRelaunchPrompt)
    single<SystemNotifier> { IosSystemNotifier } // 系统通知 (见 TvSystemNotices)
    single<SystemNotificationSchedule> { IosSystemNotificationSchedule } // 订阅的播出提醒 (见 TouchSubscriptionReminders)
    single<BangumiEchTransport> { IosEchTransport(get(), lazy { get() }) } // bangumi 加密直连
    // WKWebView: Bangumi 应用内登录 (授权页的回调在浏览器里拦下) 与网页源的人机验证
    single<CaptchaBrowserFactory> { WkWebViewCaptchaBrowserFactory }
    single<ImageCaptchaRecognizer> { IosOnnxImageCaptchaRecognizer() }
    single<TorrentManager> {
        DefaultTorrentManager.create(
            coroutineScope.coroutineContext,
            settingsRepository = get(),
            client = get<HttpClientProvider>().get(),
            subscriptionRepository = get(),
            meteredNetworkDetector = get(),
            baseSaveDir = { defaultTorrentCacheDir },
            pikpak = get<PikPakEngine>(),
        )
    }
    single<HttpMediaCacheEngine> {
        @Suppress("DEPRECATION")
        HttpMediaCacheEngine(
            dao = get<DeviceAniDatabase>().database.httpCacheDownloadStateDao(),
            mediaSourceId = MediaDownloadManager.LOCAL_FS_MEDIA_SOURCE_ID,
            downloader = get<HttpDownloader>(),
            saveDir = context.files.defaultMediaCacheBaseDir
                .resolve(HttpMediaCacheEngine.MEDIA_CACHE_DIR).path,
            mediaResolver = get<MediaResolver>(),
        )
    }
    single<MediampPlayerFactory<*>> {
        AniAVKitMediampPlayerFactory()
    }
    single<HlsPlaybackPreparer> { PlatformHlsPlaybackPreparer(get()) }
    single { ParallelRangePlayback(get()) }
    single<MediaSaveDirProvider> {
        object : MediaSaveDirProvider {
            override val saveDir: String
                get() = context.files.defaultMediaCacheBaseDir.absolutePath
        }
    }

    factory<MediaResolver> {
        MediaResolver.from(
            listOf<MediaResolver>(CloudDriveMediaResolver(get()), TvDownloadsMediaResolver(get<TvRemoteLink>()))
                .plus(torrentMediaResolvers(get<TorrentManager>().engines, get()))
                .plus(LocalFileUriMediaResolver())
                .plus(HttpStreamingMediaResolver())
                .plus(ApiVideoMediaResolver(get<MediaSourceManager>().apiVideoResolverLoader))
                .plus(
                    IosWebMediaResolver(
                        get<MediaSourceManager>().webVideoMatcherLoader,
                        context,
                        get<SettingsRepository>(),
                    ),
                ),
        )
    }
    single<UpdateInstaller> { IosUpdateInstaller }
}
