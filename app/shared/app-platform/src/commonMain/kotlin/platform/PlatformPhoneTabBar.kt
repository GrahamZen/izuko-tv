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
 * 不画自己的底栏, 只把标签、正在播放、显不显示、页面在不在顶上、按住常驻条出的菜单同步过去; 点按经 [PlatformPhoneTabBarListener] 回来。
 *
 * 只在 iPhone 且 iOS 26 起有 ([platformPhoneTabBar] 非 null); 安卓、iPad 与更早的 iOS 是 null, 外壳照旧画 Compose 的底栏。
 */
interface PlatformPhoneTabBar {
    /**
     * 手机主页 (三个标签之一) 在最上面时 true; 进了详情、播放等别的页面为 false, 底栏与常驻条都藏起来。
     * 按住常驻条出的菜单开着或正在收时 (菜单里点了跳页的项, 页面当场就换了) 要藏的, 等菜单收回常驻条再藏。
     */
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
     * 按住常驻条出的系统菜单 (iOS 的 UIContextMenu, 照 Apple Music) 写什么; 菜单开着时推来新的就原地刷新。
     * 外壳在内容变了时推, 菜单要出来那一刻 ([PlatformPhoneTabBarListener.onAccessoryMenuRequested]) 再推一次带最新进度的。
     */
    fun setAccessoryMenu(menu: PhoneAccessoryMenu)

    /**
     * 常驻条上播放键左边那颗投屏开关: [available] = 连着电视 (才显示, 常驻条收起时原生那边自己藏); [casting] = 「播放到电视」开着 (实心、强调色)。
     */
    fun setCast(available: Boolean, casting: Boolean)

    fun setListener(listener: PlatformPhoneTabBarListener?)

    /**
     * 强调色 (应用的主题色, ARGB): 底栏选中的那一项、常驻条上开着的投屏、顶上那一行开着的按钮都用它, 同应用自己画的部分一个颜色
     * (不然系统那几处是 iOS 默认的蓝)。主题色、深浅色变了就再推一次。
     */
    fun setAccentColor(argb: Int)

    /**
     * 页面顶上一行玻璃按钮 (系统的液态玻璃, 同底栏; 钉在屏幕上, 换页时不跟着页面滑, 只整行淡入淡出, 同 iOS 的导航栏): 见 [PhoneTopButtons];
     * 三样都空 = 整行淡出。与底栏分开管: 进了详情等页面底栏藏起来, 这一行照样在。
     */
    fun setTopButtons(buttons: PhoneTopButtons)

    /**
     * 右滑返回的进度 (0 = 没在返回, (0, 1] = 拖到哪了): 顶上那一行跟着变淡 (同 iOS 导航栏), 不压在滑走的页面与滑进来的那一页上;
     * 回到 0 而没换页 (松手取消了) 就恢复。换页后由 [setTopButtons] 换成新的那一套。
     */
    fun setTopBackProgress(progress: Float)

    /** 顶上那一行的点按 (与 [setListener] 分开: 手机外壳不在时 —— 详情、时间表 —— 也要接)。 */
    fun setTopListener(listener: PlatformPhoneTopBarListener?)
}

/** 顶上那一行的点按。 */
interface PlatformPhoneTopBarListener {
    /** 点了 [PhoneTopButton.key] 那一颗。 */
    fun onTopButton(key: String)
}

/**
 * 顶上那一行: 左边几颗圆钮 [left]、中间一个占满余下宽度的胶囊 [center] (首页的搜索框; null = 没有)、右边几颗圆钮 [right]。
 * 位置同 Compose 的首页顶栏那一行 (安全区下 6、高 44、左右 16、间距 10)。
 */
data class PhoneTopButtons(
    val left: List<PhoneTopButton>,
    val center: PhoneTopButton?,
    val right: List<PhoneTopButton>,
) {
    companion object {
        val Empty = PhoneTopButtons(emptyList(), null, emptyList())
    }
}

/**
 * 顶上一颗玻璃按钮: 点了报 [key]; [symbol] 是 SF Symbols 的名字; [title] 非空时是胶囊 (图标在左、字在右, 次一级的颜色, 同搜索框的占位字);
 * [badge] > 0 时右上角挂红底数字; [active] = 开着的状态 (图标用强调色, 如在投屏)。
 */
data class PhoneTopButton(
    val key: String,
    val symbol: String,
    val title: String = "",
    val badge: Int = 0,
    val active: Boolean = false,
)

/**
 * 按住常驻条出的系统菜单: 上面一张预览卡 (番名 [title] 与下面几行小字 [lines], 点了进详情页; [title] 为空 = 没得播, 不画预览卡),
 * 下面顶上一排小按钮 [topRow] (图标在上、字在下), 再往下几段 [sections] (一项一行, 可带副标题)。
 */
data class PhoneAccessoryMenu(
    val title: String,
    val lines: List<String>,
    val topRow: List<PhoneAccessoryMenuItem>,
    val sections: List<List<PhoneAccessoryMenuItem>>,
)

/**
 * 菜单里的一项: 点了经 [PlatformPhoneTabBarListener.onAccessoryMenuAction] 报 [key] (不叫 id: 到 Swift 那边会被改名成 id_);
 * [symbol] 是 SF Symbols 的名字; [destructive] 画成红的; [keepsOpen] = 点了菜单不收起 (网络检测这类, 结果在菜单里更新)。
 */
data class PhoneAccessoryMenuItem(
    val key: String,
    val title: String,
    val subtitle: String?,
    val symbol: String,
    val destructive: Boolean = false,
    val keepsOpen: Boolean = false,
)

/** 原生底栏上的点按, 外壳接。 */
interface PlatformPhoneTabBarListener {
    /** 点了第几个标签 (同 [PlatformPhoneTabBar.setSelectedTab] 的序号)。 */
    fun onTabSelected(index: Int)

    /** 点了常驻条 (右边的按钮以外): 进那一集的播放页; 没得播时什么都不做 (按住出菜单)。 */
    fun onAccessoryTap()

    /** 点了常驻条右边那颗按钮: 有会话时播放 / 暂停, 接下来播放时在后台把那一集起起来 (不进播放页)。 */
    fun onAccessoryButton()

    /** 点了常驻条上的投屏开关: 开 / 关「播放到电视」。 */
    fun onAccessoryCast()

    /** 按住常驻条, 系统要菜单了 (预览卡此刻就要画): 外壳当场推一次带最新进度的 [PlatformPhoneTabBar.setAccessoryMenu]。 */
    fun onAccessoryMenuRequested()

    /** 菜单出来了 (网络按规矩决定测不测)。 */
    fun onAccessoryMenuShown()

    /** 点了菜单里的一项 ([PhoneAccessoryMenuItem.key]), 点下去当场报 (不等菜单收完)。 */
    fun onAccessoryMenuAction(key: String)

    /** 点了菜单上面的预览卡: 进详情页, 点下去当场报 (菜单随后收回常驻条)。 */
    fun onAccessoryPreviewTapped()

    /** 常驻条左右滑翻过去了: 往左 ([older] = true) 是更早的播放记录, 往右回到新的。 */
    fun onAccessorySwipe(older: Boolean)
}

/** 平台的手机底栏; iPhone (iOS 26 起) 由 Swift 在建 Compose 页面之前设好, 其余为 null。 */
var platformPhoneTabBar: PlatformPhoneTabBar? = null
