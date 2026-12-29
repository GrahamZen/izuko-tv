/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

/** 用户认得出的这台设备的名字: 安卓是系统设置里的设备名 (没有就是型号), iPhone、iPad 是系统给的名字, 电脑是计算机名 */
expect fun Context.deviceDisplayName(): String
