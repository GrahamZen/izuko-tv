/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.runtime.Immutable

/*
 * 原生弹窗面板 (列表框、选项框、确认框, 视图在安卓那边) 收的整份内容与签: 公共代码照这些拼内容, 经 [TvNativeListPanel]、[TvNativeOptionPanel]、
 * [TvNativeConfirmPanel] 交给视图.
 */

/**
 * 交给列表框 ([TvNativeListPanelView]) 的整份内容: 标题行 [header]; 一行一项时列表下面正中的翻页圆点 [dots] (null = 没有; 几部作品一部一页时看的是哪一部,
 * 见 [TvNativePagerDotsView]); 一句说明 [hint]; 签上面的几行 [pinned] (一行一项时: 哪个签都看得到的,
 * 如版本列表的「自动」); 签 [tabs] (空 = 不出签那一排), 选着的 [selectedTab]; 提醒色的几行 [alerts]; 列表 [items]; 落点 [landing]; 按键规矩 [nav].
 * 勾选网格 ([TvNativeListNav.PICK]) 另有: 网格上方的几排控件 [above] (其中「全选」的 id [head], 网格左边、上边出去落它); 网格正上方一句淡字 [note]
 * (列表空时写的); 网格 [columns] 列、一项的样子 [look]、至少留 [minItems] 项的高 (几个签筛同一个网格时给最多的那个签的项数), [fullHeight] 时照能长到的最高
 * 定高 (取整到整行; 几项都一样高, 项少时下面留空, 多了在里面按整行滚, 见 [TvNativePanelGridView.alignWholeRows]); 底部左边一句
 * [summary]、按钮左边一排控件 [footerRow] (勾选框, 如导入收藏的「有新作时通知我」; 走的时候同按钮算一排, 先这一排再按钮) 与右边按钮 [buttons]
 * (最后一颗是主操作; 都没有时没有底部与分隔线). 底部那一排只有勾选网格量、排、走得到: 一行一项的列表
 * ([TvNativeListNav.CHOOSE]) 给了 [summary] / [footerRow] / [buttons] 不画也落不上焦点, 所以不收 (要一颗「不要了」之类的, 做成列表的一行).
 */
@Immutable
internal data class TvNativeListPanelContent(
    val header: TvNativeDialogHeader,
    val items: List<TvNativeListItem>,
    val hint: String? = null,
    val pinned: List<TvNativeListItem.Choice> = emptyList(),
    val tabs: List<TvNativeGlassTab> = emptyList(),
    val selectedTab: String? = null,
    val alerts: List<String> = emptyList(),
    val landing: TvNativeLanding? = null,
    val nav: TvNativeListNav = TvNativeListNav.CHOOSE,
    val above: List<TvNativeListRow> = emptyList(),
    val head: String? = null,
    val note: String? = null,
    val columns: Int = 1,
    val look: TvNativeCheckItemLook = TvNativeCheckItemLook.REGULAR,
    val minItems: Int = 0,
    val fullHeight: Boolean = false,
    val summary: String? = null,
    val footerRow: TvNativeListRow? = null,
    val buttons: List<TvNativeButtonSpec> = emptyList(),
    val dots: TvPagerDots? = null,
) {
    init {
        require(nav == TvNativeListNav.PICK || (buttons.isEmpty() && summary == null && footerRow == null)) {
            "summary / footerRow / buttons are only laid out for PICK lists"
        }
    }
}

/**
 * 交给选项框 ([TvNativeOptionPanelView]) 的整份内容: 标题行 [header] (右边的「说明」也在它的那一排里); 底部那一排正中的翻页圆点 [dots] (null = 没有;
 * 几部作品一部一页时看的是哪一部, 见 [TvNativePagerDotsView]); 标题行下面一排平签 [tabs] (空 = 没有;
 * 选中 [selectedTab], 焦点到哪个签停一下就换到哪个, 报 [TvNativeDialogListener.onTabSelected]); 一项一行 [rows] (与组的小字标题);
 * 说明区放哪 [layout] —— 各行下面的对比卡只在 [details] 时画, 右边一栏总在; 对比卡一档一行的写法 [infoFormat] (%1$s 是名字, %2$s 是说明);
 * 各行下面那一排 [below] (空 = 没有; [belowInFooter] 时放在底部左边, 替掉那一句); 底部左边一句 [summary] (前面转圈 [summaryLoading]) 与右边按钮 [buttons]
 * (从左到右, 最右那颗是主按钮; 都没有时没有底部与分隔线); 落点 [landing]. 行区至少留 [reserveRows] 排出来那么高 (只量不画, 如另一个签的各行:
 * 换签时弹窗不变高).
 */
@Immutable
internal data class TvNativeOptionPanelContent(
    val header: TvNativeDialogHeader,
    val rows: List<TvNativeOptionItem>,
    val layout: TvNativeOptionLayout = TvNativeOptionLayout.CARD,
    val details: Boolean = false,
    val infoFormat: String = TV_NATIVE_OPTION_INFO_FORMAT,
    val below: List<TvNativeControl> = emptyList(),
    val summary: String? = null,
    val summaryLoading: Boolean = false,
    val buttons: List<TvNativeButtonSpec> = emptyList(),
    val landing: TvNativeLanding? = null,
    val tabs: List<TvNativeGlassTab> = emptyList(),
    val selectedTab: String? = null,
    val dots: TvPagerDots? = null,
    val belowInFooter: Boolean = false,
    val reserveRows: List<TvNativeOptionItem> = emptyList(),
)

/**
 * 交给确认框 ([TvNativeConfirmPanelView]) 的整份内容: 标题行 [header]; 几句说明 [lines] (淡字); 说明下面错误色的几句 [warnings] (会删掉什么); 几个勾选 [checks] (一个一行) 与它们下面一句
 * [note] (空 = 不写); 按钮 [buttons] 排一行靠右, 照给的先后从左往右 (「取消」在前, 要做的那件事放最后、在最右); 落点 [landing]
 * (没给要落哪一颗时落第一颗按钮).
 */
@Immutable
internal data class TvNativeConfirmPanelContent(
    val header: TvNativeDialogHeader,
    val lines: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val checks: List<TvNativeCheck> = emptyList(),
    val note: String = "",
    val buttons: List<TvNativeButtonSpec> = emptyList(),
    val landing: TvNativeLanding? = null,
)

/** 对比卡一档一行的默认写法 (宿主照语言另给) */
internal const val TV_NATIVE_OPTION_INFO_FORMAT = "%1\$s: %2\$s"

/** 标签栏上的一个签: 键 [id]、字 [label]、跟在后面的小字 [detail] (数量、日期)、有没看过的 ([fresh], 选中的不画红点). */
@Immutable
internal data class TvNativeGlassTab(
    val id: String,
    val label: String,
    val detail: String? = null,
    val fresh: Boolean = false,
)
