/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteNotice
import me.him188.ani.app.domain.tvremote.TvRemoteNotices
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_tv_title
import me.him188.ani.app.ui.lang.tv_notice_banner_hint_more_touch
import me.him188.ani.app.ui.lang.tv_notice_banner_hint_touch
import me.him188.ani.app.ui.main.TouchTvPanel
import me.him188.ani.app.ui.main.TouchTvPanelHost
import me.him188.ani.app.ui.main.category
import me.him188.ani.app.ui.main.consolePageOf
import me.him188.ani.app.ui.main.coverImage
import org.jetbrains.compose.resources.stringResource

/**
 * 手机与平板上: 「电视」面板 ([TouchTvPanelHost]) 与电视通知的横幅, 挂在 [TvNoticeHost] 里.
 *
 * 横幅用应用自己通知的那一条 ([TvNoticeBubbles]: 手机从顶上落下, 平板在右上角): 第一行电视的名字, 第二行出了什么事、是哪一部; 点了打开面板、停在这一条
 * (反馈回复直接去控制台的反馈页, 见 [consolePageOf]).
 * 应用自己的横幅在场时等它走了再出; 「有新通知时弹出提示」关着时不弹.
 */
@Composable
internal fun TouchTvNotices() {
    TouchTvPanelHost()
    val notices = remember { GlobalKoin.getOrNull<TvRemoteNotices>() } ?: return
    val enabled by TvNotices.bubbleEnabled.collectAsState(initial = false)
    val arrivals by notices.arrivals.collectAsStateWithLifecycle()
    // 面板开着: 新来的当场列在里面
    if (!enabled || arrivals.isEmpty() || TouchTvPanel.request != null) return
    val navigator = LocalNavigator.current
    TouchTvNoticeBanner(
        arrivals,
        onOpen = { key ->
            val consolePage = notices.consolePageOf(key)
            if (consolePage != null) navigator.navigate(NavRoutes.TvWebConsole(consolePage)) else TouchTvPanel.open(key)
        },
        onDone = notices::dismissArrivals,
    )
}

@Composable
private fun TouchTvNoticeBanner(arrivals: List<TvRemoteNotice>, onOpen: (key: String) -> Unit, onDone: () -> Unit) {
    val batch = arrivals.map { it.version }
    var ready by remember(batch) { mutableStateOf(false) }
    LaunchedEffect(batch) {
        combine(TvNotices.bubbleArmed, TvNoticeBubbles.current) { armed, current -> armed && current == null }.first { it }
        ready = true
    }
    if (!ready) return
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsStateWithLifecycle()
    val known by link.known.collectAsStateWithLifecycle()
    val first = arrivals.first()
    val more = arrivals.size - 1
    val name = known.firstOrNull { it.root == target?.root }?.name?.ifBlank { null } ?: stringResource(Lang.touch_phone_tv_title)
    val hint = when {
        more > 0 -> stringResource(Lang.tv_notice_banner_hint_more_touch, more)
        else -> first.summary ?: stringResource(Lang.tv_notice_banner_hint_touch)
    }
    val cover = first.coverImage(rememberNsfwPolicy())
    DisposableEffect(batch, name, hint, cover) {
        val open = {
            onOpen(first.key)
            onDone()
        }
        val bubble = TvNoticeBubble(
            icon = first.category().icon,
            title = first.title,
            hint = hint,
            onAction = open,
            onLongAction = open,
            onDismiss = onDone,
            cover = cover,
            lead = name,
        )
        TvNoticeBubbles.show(bubble)
        onDispose { TvNoticeBubbles.hide(bubble) }
    }
}
