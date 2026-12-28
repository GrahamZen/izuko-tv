/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

actual fun isTouchDevice(): Boolean = isPhoneDevice() || TabletMode.on

/** 安卓上现在是不是平板模式 (见 ui-tv 的 TvInterfaceModeGate): 换模式要重启应用, 进程起来时记一次. */
object TabletMode {
    var on: Boolean = false
        private set

    /** 进程起来时调一次, 要在读任何设置之前. */
    fun install(tablet: Boolean) {
        on = tablet
    }
}
