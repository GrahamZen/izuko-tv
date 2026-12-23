/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import me.him188.ani.app.platform.PlatformToast
import me.him188.ani.app.platform.PlatformToastTap

/**
 * 交给系统画的 [Toaster] (见 [PlatformToast]: iPhone 与 iPad 上的顶部胶囊): 普通的只显示文字, 带动作的 ([toastWithAction]) 整条点得到。
 * 平台有 [PlatformToast] 时根上用它当 [LocalToaster]; iOS 上万一没设好 (Swift 没给) 退回画在应用里 (见 [ActionToastHost])。
 */
class PlatformToaster(private val platform: PlatformToast) : ActionToaster {
    override fun toast(text: String) {
        platform.show(text, onTap = null)
    }

    override fun toast(text: String, onClick: () -> Unit) {
        platform.show(text, PlatformToastTap(onClick))
    }
}
