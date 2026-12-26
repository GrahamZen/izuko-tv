/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import android.content.Context
import androidx.activity.ComponentActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.him188.ani.app.platform.AndroidBackgroundRefresh
import me.him188.ani.app.platform.AndroidSystemNotificationSchedule
import me.him188.ani.app.platform.AndroidSystemNotifier
import me.him188.ani.app.platform.BackgroundRefresh
import me.him188.ani.app.platform.SystemNotificationSchedule
import me.him188.ani.app.platform.SystemNotifier
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.TvInterfaceModeGate
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.notification_title
import me.him188.ani.app.ui.onboarding.TvOnboardingGate
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.toKtPath
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.dsl.module
import org.koin.mp.KoinPlatform
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds

private val logger = logger<TvSystemNotices>()
private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

@Volatile
private var attached = false

/** 正在接上 (见 [attachTabletSystemNotices]); 接好了就结束 */
@Volatile
private var attaching: Job? = null

/**
 * 平板模式接上系统通知 (见 [TvSystemNotices]、[AndroidSystemNotifier], docs/contributing/code/notices.md 7.1): 进程起来时调一次
 * (界面的 Activity 创建时、「后台保持连接」的常驻服务被系统重启时, 都经 TvRemoteControl.ensureStarted).
 * 电视模式 (没有触摸屏, 或有触摸屏但设置里选了电视界面) 不接: 电视的系统通知面板不收第三方应用的通知, Koin 里没有 [SystemNotifier], 设置里也不列.
 * 记录放在应用数据目录: 发过哪些系统通知、最近几次后台刷新.
 */
internal fun attachTabletSystemNotices(context: Context) {
    if (attached) return
    attached = true
    val app = context.applicationContext
    if (!TvInterfaceModeGate.isTabletMode(app)) return
    // 前后台要在 Activity 走到 onResume 之前开始数 (界面起来时传进来的是那个 Activity, 见 AndroidSystemNotifier.install)
    AndroidSystemNotifier.install(context)
    AndroidSystemNotificationSchedule.install(context)
    KoinPlatform.getKoin().loadModules(
        listOf(
            module {
                single<SystemNotifier> { AndroidSystemNotifier }
                single<SystemNotificationSchedule> { AndroidSystemNotificationSchedule } // 手机上订阅的播出提醒 (见 TouchSubscriptionReminders)
            },
        ),
    )
    // 通知中心在这里 (主线程) 先接上: TV 根部组合时也调它, 两边不能同时跑
    TvNotices.install()
    attaching = scope.launch {
        AndroidSystemNotifier.createChannel(getStringOffMain(Lang.notification_title))
        val dir = app.filesDir.toKtPath().inSystem
        BackgroundRefresh.install(dir.resolve("background-refresh.log"))
        TvSystemNotices.start(AndroidSystemNotifier, dir.resolve("system-notices.txt"), beforeFirstAsk = { awaitOnboardingDone(app) })
        AndroidBackgroundRefresh.install(app, scope, isActive = { AndroidSystemNotifier.appActive.value })
        logger.info { "Tablet system notices attached" }
    }
    scope.launch { TvSystemNotices.enabled.collect { BackgroundRefreshJobService.setScheduled(app, it) } }
}

/** 接好了才回 (没有界面的进程里, 后台刷新的活要等登记完才能跑). */
internal suspend fun awaitTabletSystemNotices() {
    attaching?.join()
}

/** 首次引导还没走完时等它走完 (标记在本机记录里, 隔一会儿看一次): 权限框不盖在引导上. */
private suspend fun awaitOnboardingDone(context: Context) {
    while (TvOnboardingGate.isPending(context)) delay(2.seconds)
}

/**
 * 启动页收到的 Intent 是点开系统通知来的, 就打开通知弹窗、停在那一条 (见 [AndroidSystemNotifier.handleIntent]):
 * 冷启动时的那一个与之后的 onNewIntent 都看. 启动页创建时调一次.
 */
fun attachSystemNoticeIntents(activity: ComponentActivity) {
    AndroidSystemNotifier.handleIntent(activity, activity.intent)
    activity.addOnNewIntentListener { AndroidSystemNotifier.handleIntent(activity, it) }
}
