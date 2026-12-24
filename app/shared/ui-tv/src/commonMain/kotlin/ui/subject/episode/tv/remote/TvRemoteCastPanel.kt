/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import me.him188.ani.app.ui.main.TouchPhoneTvPage

/**
 * 播放页里开的「电视」面板 ([TvRemoteCastButton] 打开). 在面板里拨「播放到电视」、换电视时播放页按新的重建, 控件层跟着卸掉;
 * 面板画在重建范围之外 ([TvRemoteCastPanelHost]), 拨完照样开着, 能接着拨.
 */
internal object TvRemoteCastPanel {
    var open: Boolean by mutableStateOf(false)
}

/** 装进播放页的 LocalEpisodeScreenOverlay */
@Composable
fun TvRemoteCastPanelHost() {
    // 离开播放页时关掉, 下次进来不自己弹出来
    DisposableEffect(Unit) { onDispose { TvRemoteCastPanel.open = false } }
    if (TvRemoteCastPanel.open) TouchPhoneTvPage(onDismiss = { TvRemoteCastPanel.open = false })
}
