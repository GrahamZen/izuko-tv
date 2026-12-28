/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.him188.ani.android.tv.InstallTvPageVariants
import me.him188.ani.android.tv.RemoteKeepAliveService
import me.him188.ani.android.tv.TvHomeChannels
import me.him188.ani.android.tv.TvRemoteMediaService
import me.him188.ani.android.tv.TvStartupLogoPaletteMirror
import me.him188.ani.android.tv.attachSharedLinkIntents
import me.him188.ani.android.tv.deleteInstallerLeftovers
import me.him188.ani.android.tv.installTorrentServiceRevive
import me.him188.ani.app.domain.mediasource.web.captcha.BackgroundBrowserGate
import me.him188.ani.app.domain.subscription.FollowSeriesMode
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.platform.isPhoneDevice
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.PreloadStringResourcesWhenIdle
import me.him188.ani.app.ui.foundation.tv.TvInterfaceModeGate
import me.him188.ani.app.ui.foundation.tv.TvPageBackgroundTheme
import me.him188.ani.app.ui.main.TvStartupLogo
import me.him188.ani.app.ui.main.TvStartupLogoHost
import me.him188.ani.app.ui.notice.attachSystemNoticeIntents
import me.him188.ani.app.ui.onboarding.TvOnboardingGate
import me.him188.ani.app.ui.remote.SubscriptionWakeAlarm
import me.him188.ani.app.ui.remote.TvRemoteControl
import me.him188.ani.app.ui.tv.TvAniUiBehavior
import org.koin.android.ext.android.getKoin

/*
 * 形态适配接缝 (tv 变体): 与 src/phone 下的同名文件一一对应, MainActivity 只调用它.
 * 遥控器形态的全部差异都收在这里 —— 界面行为开关 + 页面变体 + 主屏频道初始化.
 */

/** 应用的主进程刚起来, 什么都还没初始化 (日志也没有): 后台运行的保底唤醒闹钟在这里排, 见 [SubscriptionWakeAlarm]. */
internal fun onFormFactorProcessStart(context: Context) = SubscriptionWakeAlarm.guardProcessStart(context)

/** 遥控器设备的界面行为. */
internal val formFactorUiBehavior: AniUiBehavior get() = TvAniUiBehavior

/**
 * 首次引导还没走完: 这时按屏幕真实大小定一次界面缩放 (盒子 densityDpi 报大时画布不够, 见 AutoUiScale).
 * 手机 (不是电视、最短边不到 600dp) 不定: 手机的排法按手机本来的 density 设计 (见 isTouchPhone), 缩到电视画布那么大字就太小了.
 */
internal fun formFactorAutoUiScaleEligible(context: Context): Boolean {
    val configuration = context.resources.configuration
    val television = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
    if (!television && configuration.smallestScreenWidthDp < 600) return false
    return TvOnboardingGate.isPending(context)
}

/** 平板模式 (见 [TvInterfaceModeGate]): 因设备而异的设置默认值照它定 (见 isTouchDevice). */
internal fun formFactorTabletMode(context: Context): Boolean = TvInterfaceModeGate.isTabletMode(context)

/** 这台设备上订阅是不是连同系列一起跟: 手机总是; 平板选着「播出提醒」时是; 电视、平板用着电视模式时在订阅弹窗里勾. */
internal fun formFactorFollowSeries(context: Context): FollowSeriesMode = when {
    isPhoneDevice() -> FollowSeriesMode.Always
    TvInterfaceModeGate.isTabletMode(context) -> FollowSeriesMode.WhenBasic
    else -> FollowSeriesMode.Never
}

/**
 * 把遥控器形态的页面实现注入共享页面的变体插槽, 并换上电视端的页面底色 (浅色下整屏同海报墙的浅灰, 见 [TvPageBackgroundTheme]).
 * [aniNavigator] 供「长按返回回主页」兜底用.
 */
@Composable
internal fun InstallFormFactorUi(aniNavigator: AniNavigator, content: @Composable () -> Unit) =
    TvPageBackgroundTheme {
        PreloadStringResourcesWhenIdle()
        InstallTvPageVariants(aniNavigator, content)
    }

/**
 * 应用状态 (主题等设置) 读出来之前画的东西: 冷启动一打开应用就先画上启动页 (颜色用上次记下的, 见 [TvStartupLogoPaletteMirror]),
 * 读出来之后根部 (InstallTvPageVariants) 接着盖同一份 (见 [TvStartupLogoHost]).
 */
@Composable
internal fun FormFactorStartupPlaceholder() {
    val context = LocalContext.current
    val logo = remember { TvStartupLogoHost.coldStart(onboarding = TvOnboardingGate.isPending(context)) } ?: return
    val colors = remember { TvStartupLogoPaletteMirror.read(context) }
    TvStartupLogo(logo, colors)
}

/**
 * 主屏预览频道 (热门动画 / 继续观看): 延迟到启动高峰之后开始, 之后"继续观看"行一直跟着收藏库变化重写
 * (只写一次的话, 用户把番标成"看过"后主屏还会挂着它; 应用退到后台时才写, 跟着进程走, 见 TvHomeChannels.keepUpdated).
 */
internal fun onFormFactorActivityCreated(activity: ComponentActivity) {
    LaunchSplash.handOff(activity)
    // Web 控制台随 Activity 起, 不等界面组合 (息屏时被重启的进程要到亮屏才组合); 「退出 Ani 后保留」的常驻服务在本模块
    val app = activity.applicationContext
    // 电视上自动解验证码不开 WebView: 主线程一卡几秒, 又几乎解不出来 (见 BackgroundBrowserGate)
    BackgroundBrowserGate.autoSolveWithBrowser = false
    TvRemoteControl.keepAliveService = { on -> RemoteKeepAliveService.set(app, on) }
    installTorrentServiceRevive(app)
    TvRemoteControl.onActivityCreated(activity)
    // 手机遥控电视: 播放页接着电视时起系统媒体控件 (通知栏、锁屏)
    TvRemoteMediaService.follow(activity)
    // 平板模式点开系统通知进来的: 打开通知弹窗停在那一条 (电视模式不发系统通知, 不会有这种 Intent)
    attachSystemNoticeIntents(activity)
    // 别的应用分享来的 Bangumi 链接
    attachSharedLinkIntents(activity)
    activity.lifecycleScope.launch(Dispatchers.IO) { deleteInstallerLeftovers(app) }
    activity.lifecycleScope.launch {
        delay(TV_HOME_CHANNELS_DELAY_MILLIS)
        // 需要 activity context 才能弹出添加频道的系统确认框
        TvHomeChannels.keepUpdated(activity, activity.getKoin())
    }
}

private const val TV_HOME_CHANNELS_DELAY_MILLIS = 10_000L
