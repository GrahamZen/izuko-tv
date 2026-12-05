/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.runtime.Composable
import me.him188.ani.app.ui.foundation.layout.currentWindowAdaptiveInfo1
import me.him188.ani.app.ui.foundation.layout.isWidthAtLeastMedium

/**
 * 手机的排法: 触屏 ([LocalTvTouchInputEnabled]) 且窗口窄于中等宽度 (600dp) —— iPhone、装了电视包的安卓手机.
 * 电视、平板 (横竖都不窄于 600dp) 为 false. 手机上底部标签栏代替侧边栏, 面板弹窗从底下升起 (见 AniCenteredPanelDialog).
 */
@Composable
fun isTouchPhone(): Boolean = LocalTvTouchInputEnabled.current && !currentWindowAdaptiveInfo1().isWidthAtLeastMedium
