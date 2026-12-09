/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin

/**
 * 播放页此刻接哪台电视: 开着「播放到电视」时是那台的控制台地址, 否则 null (在手机上播). 播放页的会话与 ViewModel 带上它:
 * 播放页开着时切换了「播放到电视」或换了一台电视, 这一页就按新的重建, 旧页的进度交给新页 (见 TvRemoteHandoff 与
 * docs/contributing/code/tv-remote.md「中途切换」).
 */
@Composable
fun rememberTvRemotePageMode(): String? {
    val link = remember { GlobalKoin.getOrNull<TvRemoteLink>() } ?: return null
    val target by link.target.collectAsState()
    return target?.takeIf { it.enabled }?.root
}
