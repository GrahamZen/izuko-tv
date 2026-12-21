/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import me.him188.ani.app.platform.Context

/** 电脑版只有平板这套界面 (鼠标与键盘), 没有遥控器的电视模式可切. */
actual object TvInterfaceModeGate {
    actual fun isTvMode(context: Context): Boolean = false

    actual fun setTvMode(context: Context, tvMode: Boolean) {}
}
