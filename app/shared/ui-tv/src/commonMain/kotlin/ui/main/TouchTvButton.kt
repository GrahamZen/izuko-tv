/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteNotices
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.session.TvNavRailItem
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_tv_title
import org.jetbrains.compose.resources.stringResource

/**
 * 全局那一份「电视」面板 ([TouchPhoneTvPage]) 开没开: 头像旁边的「电视」按钮 (手机顶上那一行、平板侧边栏) 与电视通知的横幅打开它, 画在根上 ([TouchTvPanelHost]).
 * 面板自己会重建、或要盖住别的层的几处 (播放页、常驻条的菜单、动作面板) 各画各的.
 */
internal object TouchTvPanel {
    /** [noticeKey] = 直接翻到电视的这一条通知 */
    class Request(val noticeKey: String?)

    var request: Request? by mutableStateOf(null)
        private set

    fun open(noticeKey: String? = null) {
        request = Request(noticeKey)
    }

    fun close() {
        request = null
    }
}

@Composable
internal fun TouchTvPanelHost() {
    TouchTvPanel.request?.let { TouchPhoneTvPage(onDismiss = TouchTvPanel::close, noticeKey = it.noticeKey) }
}

/** 开着「播放到电视」: 「电视」按钮亮着 (主题色) */
@Composable
internal fun rememberCastingToTv(): Boolean {
    val link = remember { GlobalKoin.getOrNull<TvRemoteLink>() } ?: return false
    return link.target.collectAsStateWithLifecycle().value?.enabled == true
}

/** 「电视」按钮上的数字: 电视上没看过的通知有几条 (手机自己也会通知的不算, 见 [TvRemoteNotices.unseenCount]) */
@Composable
internal fun rememberTvRemoteNoticeCount(): Int {
    val notices = remember { GlobalKoin.getOrNull<TvRemoteNotices>() } ?: return 0
    return notices.unseenCount.collectAsStateWithLifecycle().value
}

/** 手机各标签顶上头像左边的「电视」(没绑定过电视时也在, 面板里能添加): 点了开「电视」面板, 电视上有没看过的通知时带数字, 开着「播放到电视」时亮着. */
@Composable
internal fun TouchPhoneTvButton(modifier: Modifier = Modifier) {
    val count = rememberTvRemoteNoticeCount()
    TouchPhoneGlassCircle(onClick = { TouchTvPanel.open() }, modifier, onClickLabel = stringResource(Lang.touch_phone_tv_title)) {
        BadgedBox(badge = { if (count > 0) Badge { Text(count.toString()) } }) { TouchTvGlyph() }
    }
}

/** 平板侧边栏头像下面第一项「电视」, 同手机的 [TouchPhoneTvButton] */
@Composable
internal fun touchTvRailItem(): TvNavRailItem = TvNavRailItem(
    icon = Icons.Rounded.Tv,
    label = stringResource(Lang.touch_phone_tv_title),
    iconContent = { TouchTvGlyph() },
    badgeCount = { rememberTvRemoteNoticeCount() },
    keepFocusOnClick = true,
    onClick = { TouchTvPanel.open() },
)

@Composable
private fun TouchTvGlyph() {
    Icon(
        Icons.Rounded.Tv,
        contentDescription = null,
        tint = if (rememberCastingToTv()) MaterialTheme.colorScheme.primary else LocalContentColor.current,
    )
}
