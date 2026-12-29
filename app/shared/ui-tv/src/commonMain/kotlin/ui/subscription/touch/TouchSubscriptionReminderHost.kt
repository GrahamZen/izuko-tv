/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.him188.ani.app.data.repository.subject.BroadcastTimesSync
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.platform.DevSwitches
import me.him188.ani.app.platform.basicSubscriptionsOnly
import me.him188.ani.app.platform.SystemNotifier
import me.him188.ani.app.ui.downloads.LocalTvSubscribeFlow
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_subscribe_permission_body
import me.him188.ani.app.ui.lang.touch_subscribe_permission_continue
import me.him188.ani.app.ui.lang.touch_subscribe_permission_later
import me.him188.ani.app.ui.lang.touch_subscribe_permission_title
import me.him188.ani.app.ui.main.awaitTouchMain
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.stringResource
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds

/**
 * 基础订阅挂在根上的那一份 (没有电视那套订阅界面的地方; 电视、安卓平板、电脑版什么都不做). 只有基础订阅的设备上 (手机与 iPad, 见 [basicSubscriptionsOnly]):
 * - 起来时这台设备的数据照高级订阅的切回基础 ([TouchSubscriptions.ensureBasic]);
 * - 应用回到前台、订着的或看过的集变了、动态刷新完时跟系统对一遍提醒 (见 [TouchSubscriptions.reconcile]), 回到前台时重读通知权限、
 *   对一次系列有没有新作 ([TouchSubscriptions.checkSeries]);
 * - 点开到点的那条系统通知: 进那部作品的详情页.
 *
 * 安卓平板分屏成窄窗口时界面照手机排, 「订阅方式」与提醒照旧是平板的 (通知中心发), 上面几样都不做. 两种都有的:
 * - 第一次订上、系统还没问过通知权限时出说明框 ([TouchSubscriptionPermissionSheet]);
 * - 单独取消一部、而它在电视上开着自动下载时先问一句 ([TouchSubscriptionTvCancelDialog]).
 */
@Composable
fun TouchSubscriptionReminderHost(navigator: AniNavigator) {
    if (!touchBasicSubscriptionsAvailable || LocalTvSubscribeFlow.current != null || !LocalTvTouchInputEnabled.current) return
    if (remember { basicSubscriptionsOnly }) TouchSubscriptionReminders(navigator)
    TouchSubscriptionTvCancelDialog()
    val ask by TouchSubscriptions.permissionAsk.collectAsState()
    val scope = rememberCoroutineScope()
    if (ask) {
        TouchSubscriptionPermissionSheet(
            onContinue = { scope.launch { TouchSubscriptions.requestPermission() } },
            onLater = { TouchSubscriptions.permissionAsk.value = false },
        )
    }
}

/** [TouchSubscriptionReminderHost] 里只有基础订阅的设备才做的几样 */
@Composable
private fun TouchSubscriptionReminders(navigator: AniNavigator) {
    val notifier = remember { GlobalKoin.getOrNull<SystemNotifier>() } ?: return
    DisposableEffect(Unit) {
        TouchSubscriptions.active.value = true
        onDispose { TouchSubscriptions.active.value = false }
    }
    LaunchedEffect(Unit) { TouchSubscriptions.ensureBasic() }
    val state by TouchSubscriptions.state.collectAsState()
    val appActive by notifier.appActive.collectAsState()
    LaunchedEffect(appActive) {
        if (!appActive) return@LaunchedEffect
        TouchSubscriptions.refreshAuthorization()
        // 订着的作品所在的系列有没有新作 (只读本机的关系表)
        TouchSubscriptions.checkSeries()
    }
    // 只在订着的、看过的集变了, 动态刷新完 (分集可能多了、播出日期可能改了), 或放送时刻换了一版时对 (每分钟重算出来的一样就不动)
    val testSeconds = DevSwitches.touchReminderTestSeconds.value
    val refreshed by TouchSubscriptions.refreshed.collectAsState()
    val times by remember { GlobalKoin.getOrNull<BroadcastTimesSync>()?.revision ?: MutableStateFlow(0) }.collectAsState()
    val trigger = state?.let { s -> listOf(s.subscribed, s.lines.map { it.subjectId to it.watched }, testSeconds, refreshed, times) }
    LaunchedEffect(trigger, appActive) {
        val current = state ?: return@LaunchedEffect
        if (!appActive) return@LaunchedEffect
        // 冷启动、刚回前台时几样一起到: 等一下再对
        delay(RECONCILE_DELAY)
        TouchSubscriptions.reconcile(current.subscribed.toSet(), current.lines.associate { it.subjectId to it.title })
    }
    val phone = isTouchPhone()
    LaunchedEffect(notifier, navigator, phone) { openTouchReminders(notifier.opened, navigator, phone) }
}

/** 点开了到点的提醒 ([opened], 冷启动时点开的那条也在里面): 等主页起好了 (见 [awaitTouchMain]) 进那部作品的详情页; 还在等时又点开一条的, 只开后点的. */
internal suspend fun openTouchReminders(opened: Flow<String>, navigator: AniNavigator, phone: Boolean) =
    opened.collectLatest { payload ->
        val subjectId = TouchReminderKeys.subjectOf(payload) ?: return@collectLatest
        // 点开的那条会重放给后来的收集者 (见 SystemNotifier.opened): 一条只开一次
        if (payload == lastOpened) return@collectLatest
        navigator.awaitTouchMain(phone)
        lastOpened = payload
        logger.info { "Opened basic subscription reminder $payload" }
        navigator.navigateSubjectDetails(subjectId, placeholder = null)
    }

@Volatile
private var lastOpened: String? = null

private val RECONCILE_DELAY = 1.seconds

private val logger = logger("TouchSubscriptionReminderHost")

/**
 * 第一次订上时的说明框 (系统还没问过通知权限): 说清提醒什么、什么时候, 点「继续」紧接着弹系统的权限框; 「以后再说」不问 (订阅照样订上了,
 * 订阅页顶上挂着通知关着的那一条). 手机上从底下升起, iPad 上在正中.
 */
@Composable
internal fun TouchSubscriptionPermissionSheet(onContinue: () -> Unit, onLater: () -> Unit) {
    AniCenteredPanelDialog(onDismissRequest = onLater, maxWidth = 420.dp, heightFraction = null) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier.size(56.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
            }
            Text(stringResource(Lang.touch_subscribe_permission_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(Lang.touch_subscribe_permission_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Text(stringResource(Lang.touch_subscribe_permission_continue))
            }
            TextButton(onClick = onLater, modifier = Modifier.fillMaxWidth().height(44.dp)) {
                Text(stringResource(Lang.touch_subscribe_permission_later))
            }
        }
    }
}
