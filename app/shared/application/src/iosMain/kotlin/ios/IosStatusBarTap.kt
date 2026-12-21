/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ios

import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBar
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

private val logger = logger("IosStatusBarTap")

/** 点了状态栏: 前台那一页的主列表滚回顶上。没有系统底栏的设备 (iPad、iOS 26 之前的 iPhone) 由 Swift 直接调; 有的经 PlatformPhoneTabBarListener 报。 */
fun onIosStatusBarTap() {
    logger.info { "Status bar tapped: foreground page scrolls to top" }
    TouchPhoneStatusBar.tap()
}
