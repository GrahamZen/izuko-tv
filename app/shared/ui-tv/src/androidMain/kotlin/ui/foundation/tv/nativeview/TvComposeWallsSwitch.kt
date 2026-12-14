/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.runtime.Composable
import me.him188.ani.app.platform.DevSwitches
import me.him188.ani.app.ui.foundation.tv.isTouchPhone

/**
 * 海报墙、详情页横排、全部选集画 Compose 版 (iOS 上那一套, 见 foundation/tv/wall), 不画原生 View 版.
 *
 * 手机 ([isTouchPhone]) 一直用 Compose 版: 手机的版式 (三列网格、满宽大图卡、露出下一张的横排) 只做在 Compose 版里, 安卓手机与 iPhone 画同一套.
 * 电视与平板照常用原生版; 调试开关 [DevSwitches.tvComposeWalls] 打开时也换成 Compose 版对照.
 */
internal val useComposeWalls: Boolean
    @Composable get() = DevSwitches.tvComposeWalls.value || isTouchPhone()
