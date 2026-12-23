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
 * 长按海报卡出系统菜单 (卡片抬起成预览、下面系统的菜单) 的把手, 给没有系统底栏的 iPad 与 iOS 26 以前的 iPhone 用 (iOS 14 起), 由 Swift 实现 (见 app/ios 的 ContentView.swift)。
 * iPhone 上同样的事在 [PlatformPhoneTabBar] 里 (那一层同时管底栏); 卡片怎么登记、菜单写什么两边是同一份 (见 ui-tv 的 TvWallCardSystemMenu)。
 *
 * iPad 与 iOS 26 以前的 iPhone 有 ([platformCardMenu] 非 null); 安卓与 iOS 26 起的 iPhone (菜单挂在系统底栏那一层, 见 PlatformPhoneTabBar) 是 null。
 */
interface PlatformCardMenu {
    /** 长按海报卡出的系统菜单从哪问; null = 不出 (卡片自己认长按)。 */
    fun setCardMenuSource(source: PhoneCardMenuSource?)

    /**
     * 弹窗画在主界面上面另一层, 主界面上挂的菜单收不到那里的长按: 弹窗里有卡片时在那一层 ([layerView], iOS 的 UIView) 也挂一份,
     * 卡片从 [source] 问; null = 收回。同一层再给一次换成新的 [source]。
     */
    fun setLayerCardMenuSource(layerView: Any, source: PhoneCardMenuSource?)

    /** 应用的主题色 (ARGB): 预览上的评分用它。主题色、深浅色变了就再推一次。 */
    fun setAccentColor(argb: Int)

    /** 应用的深浅色设置 ([INTERFACE_STYLE_SYSTEM] / [INTERFACE_STYLE_LIGHT] / [INTERFACE_STYLE_DARK]): 系统画的预览与菜单照它。 */
    fun setInterfaceStyle(style: Int)
}

/** 平台的卡片系统菜单; iPad 与 iOS 26 以前的 iPhone 由 Swift 在建 Compose 页面之前设好, 其余为 null。 */
var platformCardMenu: PlatformCardMenu? = null
