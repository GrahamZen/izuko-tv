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
 * 手机底栏交给平台自己画时的把手: iPhone 上 iOS 26 起是系统的标签栏 + 常驻条 (UITabBarController 与 bottomAccessory,
 * 液态玻璃、往下滚收起都是系统的), 由 Swift 实现 (见 app/ios 的 ContentView.swift)。手机外壳 (TouchPhoneShell) 拿到它时
 * 不画自己的底栏, 只把标签、正在播放、显不显示、页面在不在顶上同步过去; 点按经 [PlatformPhoneTabBarListener] 回来。
 *
 * 只在 iPhone 且 iOS 26 起有 ([platformPhoneTabBar] 非 null); 安卓、iPad 与更早的 iOS 是 null, 外壳照旧画 Compose 的底栏。
 */
interface PlatformPhoneTabBar {
    /** 手机主页 (三个标签之一) 在最上面时 true; 进了详情、播放等别的页面为 false, 底栏与常驻条都藏起来。 */
    fun setVisible(visible: Boolean)

    /** 选中第几个标签: 0 首页、1 追番、2 我的。 */
    fun setSelectedTab(index: Int)

    /** 三个标签的名字 (跟着界面语言)。 */
    fun setTabLabels(home: String, collection: String, me: String)

    /**
     * 常驻条上写的: 番名 [title]、「第 N 集 · 状态」[subtitle]、左边那张图的地址 [artworkUrl] (null = 没有图或要打码, 画占位),
     * 右边那颗按钮 [button]: 0 不画、1 播放 (停着的会话接着播, 或接下来播放在后台起播)、2 暂停。
     */
    fun setNowPlaying(title: String, subtitle: String, artworkUrl: String?, button: Int)

    /** 常驻条还能不能往右 ([canNewer], 回到更新的) / 往左 ([canOlder], 更早的播放记录) 翻; 不能的那边拉不动 (回弹)。 */
    fun setPaging(canNewer: Boolean, canOlder: Boolean)

    /** 当前页面是不是滚在最顶上 (往下拉才弹得回来、展开收起的底栏; 不在顶上时中途往回滚不展开)。 */
    fun setContentAtTop(atTop: Boolean)

    /**
     * 藏起 / 露出常驻条 (连同它的玻璃外壳): 动作面板从常驻条长出来、盖住它的那段时间藏起来 (标签栏同时压暗), 面板缩回去时再露出来。
     */
    fun setAccessoryHidden(hidden: Boolean)

    fun setListener(listener: PlatformPhoneTabBarListener?)
}

/** 原生底栏上的点按, 外壳接。 */
interface PlatformPhoneTabBarListener {
    /** 点了第几个标签 (同 [PlatformPhoneTabBar.setSelectedTab] 的序号)。 */
    fun onTabSelected(index: Int)

    /** 点了常驻条 (右边那颗按钮以外): 进那一集的播放页; 没得播时开动作面板。 */
    fun onAccessoryTap()

    /**
     * 按住常驻条: 开动作面板, 从常驻条长出来。[x] [y] [width] [height] 是常驻条在 Compose 页面里的位置与大小 (点, 同 Compose 的 dp)。
     */
    fun onAccessoryLongPress(x: Double, y: Double, width: Double, height: Double)

    /** 点了常驻条右边那颗按钮: 有会话时播放 / 暂停, 接下来播放时在后台把那一集起起来 (不进播放页)。 */
    fun onAccessoryButton()

    /** 常驻条左右滑翻过去了: 往左 ([older] = true) 是更早的播放记录, 往右回到新的。 */
    fun onAccessorySwipe(older: Boolean)
}

/** 平台的手机底栏; iPhone (iOS 26 起) 由 Swift 在建 Compose 页面之前设好, 其余为 null。 */
var platformPhoneTabBar: PlatformPhoneTabBar? = null
