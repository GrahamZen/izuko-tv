/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

/**
 * 这台设备是不是手机 (iPhone、装了电视包的安卓手机), 照设备本身算, 不看此刻的窗口与界面缩放, 哪里都能问.
 * 界面怎么排照 isTouchPhone.
 */
expect fun isPhoneDevice(): Boolean

/** 能折叠的设备 (看有没有铰链): 合上时可能是手机、展开是平板, [isPhoneDevice] 会变. 只有安卓有 */
expect fun isFoldableDevice(): Boolean
