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
 * 这台设备是不是用触屏界面的: iPhone、iPad, 以及装了电视包的安卓手机与平板模式的平板. 换成电视模式的平板算电视.
 * 照设备本身算, 哪里都能问: 给因设备而异的设置默认值用 (见 ThemeSettings.tvPosterConfirm). 界面怎么排照 LocalTvTouchInputEnabled.
 */
expect fun isTouchDevice(): Boolean
