/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_remote_title
import me.him188.ani.app.ui.main.TouchPhoneTvPage
import me.him188.ani.app.ui.subject.episode.tv.TvPlayerOverlayState
import me.him188.ani.app.ui.subject.episode.tv.tablet.ReportPopupWhile
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletControlSizes
import me.him188.ani.app.ui.subject.episode.tv.tablet.tabletAccent
import org.jetbrains.compose.resources.stringResource

/**
 * 触屏播放页右上角的「播放到电视」(同别的视频应用画面右上那颗投屏): 手机与平板 (iPad、安卓平板的触屏模式) 都有, 遥控器用的电视界面没有。
 * 点了开「电视」面板 (TouchPhoneTvPage: 当前电视与「播放到电视」开关、绑定过的电视点一台换过去、扫码添加), 拨的就是那同一个开关,
 * 这一页随之按新的重建、进度交过去 (见 docs/contributing/code/tv-remote.md「中途切换」)。开着「播放到电视」时图标换成亮着的那颗 (主题色)。
 */
@Composable
internal fun TvRemoteCastButton(overlay: TvPlayerOverlayState, sizes: TabletControlSizes) {
    if (!LocalTvTouchInputEnabled.current) return
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    var tvPage by remember { mutableStateOf(false) }
    // 面板开着时控件不自动隐藏
    ReportPopupWhile(overlay, tvPage)
    if (tvPage) TouchPhoneTvPage(onDismiss = { tvPage = false })
    val casting = target?.enabled == true
    IconButton(onClick = { tvPage = true }, Modifier.size(sizes.button)) {
        Icon(
            if (casting) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
            contentDescription = stringResource(Lang.touch_phone_remote_title),
            Modifier.size(sizes.icon),
            tint = if (casting) tabletAccent else Color.White,
        )
    }
}
