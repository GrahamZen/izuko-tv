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

    /** 三个标签的名字 (跟着界面语言): 首页、追番, 与右边单独一颗的搜索。 */
    fun setTabLabels(home: String, collection: String, search: String)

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
     * 应用的深浅色设置: [INTERFACE_STYLE_SYSTEM] = 跟随系统 (原生这层不改, 照系统画), [INTERFACE_STYLE_LIGHT] / [INTERFACE_STYLE_DARK] =
     * 应用固定了浅色 / 深色 —— 整个窗口照它, 底栏、顶上那一行、常驻条、系统面板与长按菜单都与应用一致 (不然系统深色、应用浅色时
     * 系统面板是浅底白字)。跟随系统时不能改窗口: Compose 读「系统是不是深色」读的就是窗口的, 改了就再也跟不上系统。设置变了就再推一次。
     */
    fun setInterfaceStyle(style: Int)

    /**
     * 页面顶上一行按钮 (系统的导航栏画: 液态玻璃、按下去的动画、并组、红底数字都是系统的; 钉在屏幕上, 换页时不跟着页面滑, 按钮由系统淡入淡出):
     * 见 [PhoneTopButtons]; 两边都空 = 整行淡出。与底栏分开管: 播放页这类整屏的页底栏藏起来, 这一行照样跟着页面推。
     */
    fun setTopButtons(buttons: PhoneTopButtons)

    /**
     * 右滑返回的进度 (0 = 没在返回, (0, 1] = 拖到哪了): 顶上那一行跟着变淡 (同 iOS 导航栏), 不压在滑走的页面与滑进来的那一页上;
     * 回到 0 而没换页 (松手取消了) 就恢复。换页后由 [setTopButtons] 换成新的那一套。
     */
    fun setTopBackProgress(progress: Float)

    /** 顶上那一行的点按 (与 [setListener] 分开: 手机外壳不在时 —— 详情、时间表 —— 也要接)。 */
    fun setTopListener(listener: PlatformPhoneTopBarListener?)

    /** 长按海报卡出的系统菜单从哪问 (见 [PhoneCardMenuSource]); null = 不出 (卡片自己认长按)。 */
    fun setCardMenuSource(source: PhoneCardMenuSource?)

    /**
     * 搜索的筛选面板 (系统的半屏 sheet, 往上拉到全屏; 见 [PhoneFilterSheet]): 没开着就从底下升起来, 开着就原地换成 [sheet]
     * (点了一项之后外壳算好新的选中状态再推一次)。点按经 [listener] 回来。
     */
    fun showFilterSheet(sheet: PhoneFilterSheet, listener: PhoneFilterSheetListener)

    /** 收起筛选面板 (外壳不要它了); 没开着时不做什么。 */
    fun hideFilterSheet()

    /**
     * 排先后的面板 (系统的半屏 sheet, 见 [PhoneReorderSheet]): 列表一打开就在编辑态, 每行右边是系统的拖动把手, 按住拖着换位置;
     * 「完成」经 [listener] 交回排好的顺序, 「取消」或往下滑关掉不改。开着时再推来的不换 (不打断正在排的)。
     */
    fun showReorderSheet(sheet: PhoneReorderSheet, listener: PhoneReorderSheetListener)

    /** 收起排序面板; 没开着时不做什么。 */
    fun hideReorderSheet()
}

/**
 * 排序面板写什么: 导航栏左边 [cancel]、中间 [title]、右边 [done]; 一组 [items] (现在的先后), 下面一行 [reset] (排回 [defaultKeys] 的先后;
 * 已经是默认顺序时按不了)。配色同 [PhoneFilterSheet]: 底 [background]、组的底 [rowBackground] (ARGB)。
 */
data class PhoneReorderSheet(
    val title: String,
    val cancel: String,
    val done: String,
    val reset: String,
    val items: List<PhoneReorderItem>,
    val defaultKeys: List<String>,
    val background: Int = 0,
    val rowBackground: Int = 0,
)

/** 要排的一项: [key] 认它, [title] 显示的字。 */
data class PhoneReorderItem(val key: String, val title: String)

/** 排序面板上的结果。 */
interface PhoneReorderSheetListener {
    /** 点了「完成」: [keys] 是排好的先后 (每项的 key)。 */
    fun onReorderDone(keys: List<String>)

    /** 点了「取消」或往下滑关掉: 不改。 */
    fun onReorderCancel()
}

/**
 * 筛选面板写什么: 导航栏左边 [cancel]、中间 [title]、右边 [done]; 第一组 [rows] (排序、最低评分、年份、季度), 第二组标题 [tagsTitle] 下面
 * 各标签维度 [tagRows]; 最下面一行 [reset] (没有可重置的 ([resetEnabled] = false) 时按不了)。
 * 配色照 App (同头像面板): 底 [background]、各组的底 [rowBackground] (ARGB); 半屏、全屏都是这一套, 字与打勾是正文色。
 */
data class PhoneFilterSheet(
    val title: String,
    val cancel: String,
    val done: String,
    val reset: String,
    val resetEnabled: Boolean,
    val rows: List<PhoneFilterRow>,
    val tagsTitle: String,
    val tagRows: List<PhoneFilterRow>,
    val background: Int = 0,
    val rowBackground: Int = 0,
)

/**
 * 一行: 左边 [title], 右边现在选的 [value] (多选写选中的几个, 没选写「不限」), 点了推一页 [options] 列表 (选中的打勾);
 * [multiple] = 多选 (点一项切换, 留在那一页), 否则单选 (点了选它并退回来)。[key] 认这一行。
 */
data class PhoneFilterRow(
    val key: String,
    val title: String,
    val value: String,
    val options: List<PhoneFilterOption>,
    val multiple: Boolean,
)

/** 选项: [key] 认它, [title] 显示的字, [selected] 选着 (打勾)。 */
data class PhoneFilterOption(val key: String, val title: String, val selected: Boolean)

/** 筛选面板上的点按。 */
interface PhoneFilterSheetListener {
    /** 点了 [rowKey] 那一行的 [optionKey] (单选 = 选它, 多选 = 切换)。 */
    fun onFilterOption(rowKey: String, optionKey: String)

    /** 点了「重置」。 */
    fun onFilterReset()

    /** 点了「完成」: 应用并收起。 */
    fun onFilterDone()

    /** 点了「取消」或往下滑关掉: 不应用。 */
    fun onFilterCancel()
}

/**
 * 长按海报卡出的系统菜单 (同 iOS 自带的 app: 卡片抬起成一张预览、背景变糊、下面一个液态玻璃菜单)。卡片是 Compose 画的, 不是一个个原生视图,
 * 系统在整个 Compose 视图上挂一个长按菜单, 长按时按位置问这里是哪张卡。坐标都是 Compose 视图里的点 (pt)。
 * 同一个视图上还挂着拖放: 按住卡片拖出去是这部的分享链接 ([PhoneCardMenu.shareUrl])。
 */
interface PhoneCardMenuSource {
    /** 点 ([x], [y]) 落在哪张卡上: 那张卡; 不在卡上 null (不出菜单、拖不出东西, 照常交给 Compose)。 */
    fun cardAt(x: Double, y: Double): PhoneCardMenu?

    /** [key] 那张卡此刻的框; 已经不在屏上了 null。菜单收起时卡片落回这里 (列表滚过了就跟着落到新位置, 没有了就原地淡出)。 */
    fun frameOf(key: String): PhoneCardFrame?

    /** 预览上的详细信息 (要查条目), 查好了在主线程交给 [callback]; 查不到不交。 */
    fun details(key: String, callback: PhoneCardDetailsCallback)

    /** 菜单的内容 (要查现在是哪种收藏), 查好了在主线程交给 [callback]。 */
    fun menu(key: String, callback: PhoneCardMenuCallback)

    /** 点了菜单里的 [itemKey]; 点了预览本身是 [PhoneCardMenu.PREVIEW]。 */
    fun onCardMenuAction(key: String, itemKey: String)
}

/**
 * 一张卡: [key] 认这张卡; 预览先写 [title] 与 [subtitle] (卡片上的那两行), 详细信息到了换成 [PhoneCardDetails];
 * 预览的封面先用卡片的样子, [coverUrl] 的图取到了换上; [frame] 卡片 (封面) 的框、[cornerRadius] 圆角 (pt);
 * 拖出去是 [shareUrl] (落到只收文字的地方是 [shareText])。
 */
data class PhoneCardMenu(
    val key: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String,
    val frame: PhoneCardFrame,
    val cornerRadius: Double,
    val shareUrl: String,
    val shareText: String,
) {
    companion object {
        /** 点了抬起后的预览本身 (Swift 那边照写这个字) */
        const val PREVIEW = "preview"
    }
}

/** 一个框 (pt)。 */
data class PhoneCardFrame(val x: Double, val y: Double, val width: Double, val height: Double)

/**
 * 预览上的详细信息: [originalTitle] 原名 (同标题时为空), [meta] 季度、连载到第几话、共几话, [score] 评分 (没人评过为空),
 * [ratingSummary] 排名与评分人数, [coverUrl] 大图 (空 = 照旧用卡片上的), [summary] Bangumi 上的简介 (空白收成一个空格; 没有为空)。
 */
data class PhoneCardDetails(
    val originalTitle: String,
    val meta: String,
    val score: String,
    val ratingSummary: String,
    val coverUrl: String,
    val summary: String,
)

/** [PhoneCardMenuSource.details] 查好了交回来。 */
interface PhoneCardDetailsCallback {
    fun onDetails(details: PhoneCardDetails)
}

/**
 * 菜单: [states] 几种收藏 (现在是哪种打勾, 点了改成那种); [remove] 取消追番 (只有能取消时才有: 本地用户且收藏着)。
 */
data class PhoneCardMenuContent(
    val states: List<PhoneAccessoryMenuItem>,
    val remove: PhoneCardRemoveItem?,
)

/** 「[title]」点开是一行要再点一下的「[confirmTitle]」(说明 [note]), 点了是 [key]。 */
data class PhoneCardRemoveItem(
    val key: String,
    val title: String,
    val confirmTitle: String,
    val note: String,
)

/** [PhoneCardMenuSource.menu] 查好了交回来。 */
interface PhoneCardMenuCallback {
    fun onMenu(content: PhoneCardMenuContent)
}

/** 顶上那一行的点按。 */
interface PlatformPhoneTopBarListener {
    /** 点了 [PhoneTopButton.key] 那一颗。 */
    fun onTopButton(key: String)
}

/**
 * 顶上那一行: 左边几颗 [left] (返回)、右边几颗 [right] (从左到右)。按钮中心同 Compose 的首页顶栏那一行 (安全区下 6、高 44 的正中)。
 */
data class PhoneTopButtons(
    val left: List<PhoneTopButton>,
    val right: List<PhoneTopButton>,
    /** 中间的标题 (系统导航栏的标题: 同两边按钮一条中线, 夹在两边之间截断); 空 = 不写。换了由系统淡入淡出。 */
    val title: String = "",
) {
    companion object {
        val Empty = PhoneTopButtons(emptyList(), emptyList())
    }
}

/**
 * 顶上一颗按钮: 点了报 [key]; [symbol] 是 SF Symbols 的名字; [badge] > 0 时挂红底数字; [active] = 开着的状态 (图标用强调色, 如在投屏);
 * [imageUrl] 非空时画成圆形的图 (头像; 取到之前先画 [symbol]); 同一边挨着的几颗 [group] 相同 (非 0) 时共用一块胶囊玻璃 (同 iOS 顶栏里并成一组的几颗),
 * 别的各自一块。
 */
data class PhoneTopButton(
    val key: String,
    val symbol: String,
    val badge: Int = 0,
    val active: Boolean = false,
    val imageUrl: String? = null,
    val group: Int = 0,
)

/**
 * 按住常驻条出的系统菜单: 上面一张预览卡 (番名 [title] 与下面几行小字 [lines], 再往下几行灰字简介 [summary] (空 = 不排); 点了进详情页;
 * [title] 为空 = 没得播, 不画预览卡), 下面顶上一排小按钮 [topRow] (图标在上、字在下), 再往下几段 [sections] (一项一行, 可带副标题)。
 */
data class PhoneAccessoryMenu(
    val title: String,
    val lines: List<String>,
    val topRow: List<PhoneAccessoryMenuItem>,
    val sections: List<List<PhoneAccessoryMenuItem>>,
    val summary: String = "",
)

/**
 * 菜单里的一项 (常驻条与海报卡的系统菜单共用): 点了报 [key] (不叫 id: 到 Swift 那边会被改名成 id_);
 * [symbol] 是 SF Symbols 的名字 (空 = 不带图标); [destructive] 画成红的; [keepsOpen] = 点了菜单不收起; [checked] = 打勾 (当前选的那一项)。
 */
data class PhoneAccessoryMenuItem(
    val key: String,
    val title: String,
    val subtitle: String?,
    val symbol: String,
    val destructive: Boolean = false,
    val keepsOpen: Boolean = false,
    val checked: Boolean = false,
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

    /** 点了状态栏 (iOS 的「点顶上回到最上面」): 在前台的那一页滚回顶上。 */
    fun onStatusBarTap()
}

/** 平台的手机底栏; iPhone (iOS 26 起) 由 Swift 在建 Compose 页面之前设好, 其余为 null。 */
var platformPhoneTabBar: PlatformPhoneTabBar? = null

/** [PlatformPhoneTabBar.setInterfaceStyle] 的三种取值。 */
const val INTERFACE_STYLE_SYSTEM = 0
const val INTERFACE_STYLE_LIGHT = 1
const val INTERFACE_STYLE_DARK = 2
