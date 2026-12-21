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
 * 系统画的提示: iPhone 与 iPad 上从屏幕顶上 (灵动岛 / 刘海下面) 滑出的毛玻璃胶囊 (同系统「静音模式」那种, 见 Swift 的 PhoneToastHost), 几秒后自己收回去,
 * 往上一划提前收。由 Swift 在建 Compose 页面之前设好 ([platformToast]), 应用的 Toaster 见它在就交给它画 (见 ui-foundation 的 PlatformToaster);
 * 没有 ([platformToast] 为 null: 安卓) 时照旧用系统 Toast。
 */
interface PlatformToast {
    /**
     * 显示一条 [text]: 没在显示就滑出来, 正显示着就原地换成这条、重新计时。[onTap] 不为 null 时整条可点 (末尾一个 ›), 点了先收起再回调;
     * 为 null 时点了只收起。哪个线程调都行。
     */
    fun show(text: String, onTap: PlatformToastTap?)
}

/** [PlatformToast.show] 那一条被点了。 */
fun interface PlatformToastTap {
    fun onTap()
}

/** 当前平台的系统提示, 没有时 null (见 [PlatformToast])。 */
var platformToast: PlatformToast? = null
