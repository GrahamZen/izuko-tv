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
import androidx.compose.ui.text.AnnotatedString

// 原生弹窗内容 (列表框 TvNativeListPanelView、选项框 TvNativeOptionPanelView、确认框 TvNativeConfirmPanelView) 的数据: 宿主 (Compose) 取好数据、拼好字交给视图,
// 视图按 id 报回事件 (TvNativeDialogListener).
// 同一个弹窗里各处的 id (列表项的键、签、标题行的控件) 互不相同, 落点 (TvNativeLanding) 按 id 认.

/** 胶囊是什么: 几档里选一档 / 点开一个弹窗 / 当场做一件事 (后两种描边, 跟选项一眼分得开). */
internal enum class TvNativeChipRole {
    /** 几档里的一档: 浅底, 选中的铺 secondaryContainer、字前打勾 (给了先后时写第几) */
    OPTION,

    /** 几档里的一档, 点了先开一个弹窗挑细项: 同 [OPTION], 字后面「›」 */
    PICK,

    /** 点开一个弹窗: 描边, 字后面「›」; 选中的不描边, 同选项铺底、打勾 */
    OPENS,

    /** 当场做一件事、再按一下撤回: 描边; 在做的 (loading) 字前转圈, 做完的 (选中) 同选项铺底、打勾 */
    ACTION,
}

/** 一排控件里的一项 (标题行右边、选项行里). */
@Immutable
internal sealed interface TvNativeControl {
    val id: String
}

/**
 * 一颗胶囊 (见 [TvNativeChipView]): 字 [label]、选中 [selected]、是什么 [role]; [order] = 选中时字前写的第几 (类别的先后);
 * [loading] = 字前转圈; [maxWidthPx] > 0 时整颗最宽这么宽 (宿主按 Compose 的密度换算), 字放不下截断、聚焦时走马灯;
 * [longClickable] = 长按确定键 (触屏长按) 报 [TvNativeDialogListener.onLongClick].
 */
@Immutable
internal data class TvNativeChip(
    override val id: String,
    val label: String,
    val selected: Boolean = false,
    val role: TvNativeChipRole = TvNativeChipRole.OPTION,
    val order: Int? = null,
    val loading: Boolean = false,
    val maxWidthPx: Int = 0,
    val longClickable: Boolean = false,
) : TvNativeControl

/** 控件排里一段字 ([TvNativeNote]) 的样子. */
internal enum class TvNativeNoteLook {
    /** 淡字 (bodyMedium), 至多两行, 最宽照样式里的 [TvNativeDialogStyle.noteMaxWidthPx]: 标题行右边那一段、选项行里的提示 */
    MUTED,

    /** 正文色 (bodyMedium), 一行, 放不下截尾: 选项行里照存的值 */
    PLAIN,

    /** 同胶囊一样高的淡字 (labelLarge), 一行: 那一行还没有胶囊时占着, 换成胶囊时行不变高 */
    CHIP,
}

/**
 * 控件排里的一段字 (不能聚焦, 见 [TvNativeNoteView]): 样子 [look]; [loading] = 字前转圈; [maxWidthPx] > 0 时最宽这么宽
 * (宿主按 Compose 的密度换算), 否则照 [look] 的规矩. 一排里放不下时照剩下的宽折行或截尾.
 */
@Immutable
internal data class TvNativeNote(
    override val id: String,
    val text: String,
    val look: TvNativeNoteLook = TvNativeNoteLook.MUTED,
    val loading: Boolean = false,
    val maxWidthPx: Int = 0,
) : TvNativeControl

/** 一个勾选 (见 [TvNativeCheckView]): 勾选框与字 [label], 勾着 [checked]; 按了报 [TvNativeDialogListener.onClick], 宿主改 [checked]. */
@Immutable
internal data class TvNativeCheck(
    override val id: String,
    val label: String,
    val checked: Boolean,
    /** 此刻改不了: 照常占地方、勾着的照画, 整颗压淡、拿不到焦点 (方向键走过去跳过)、点了不报 */
    val locked: Boolean = false,
) : TvNativeControl

/**
 * 控件排里撑开的一段空白 (不能聚焦): 一排照给的宽排时 (列表框上方那几排), 剩下的宽都给它, 排在它后面的几颗靠右.
 * 一排横滚或照内容宽量时宽为 0.
 */
@Immutable
internal data class TvNativeGap(override val id: String) : TvNativeControl

/**
 * 一颗按钮 (见 [TvNativeButtonView]): 字 [label]. [actionEnabled] 为 false 时照样能聚焦 (转好了不跳焦点), 字压淡, 按了不报; [loading] = 字换成转圈,
 * 宽不变; [danger] = 取消订阅、删除这类 (字是错误色, 聚焦时铺错误色、字反白). 同一颗轮流写几种字的把几种都给 [widthLabels], 照最长的留宽;
 * [reserveDigits] = 字里的数字照两位留宽 (勾选时「下载 3 集」变成「下载 12 集」, 按钮不一下宽一下窄).
 */
@Immutable
internal data class TvNativeButtonSpec(
    val id: String,
    val label: String,
    val actionEnabled: Boolean = true,
    val loading: Boolean = false,
    val danger: Boolean = false,
    val widthLabels: List<String> = emptyList(),
    val reserveDigits: Boolean = true,
)

/**
 * 选项框 ([TvNativeOptionPanelView]) 里一行的说明:各档 [options] (名字同胶囊上的字) 与选中的那档 [selected] (下标, 没有为 -1);
 * 没有逐档说明的只有一句 [text], 有逐档说明时 [text] 写在各档后面.
 */
@Immutable
internal data class TvNativeOptionInfo(
    val options: List<TvNativeOptionInfoItem> = emptyList(),
    val selected: Int = -1,
    val text: String = "",
)

/** 一档的名字与说明 */
@Immutable
internal data class TvNativeOptionInfoItem(val label: String, val description: String)

/** 选项框里的一项: 一行选项或一组的小字标题; [id] 在一个选项框里唯一 (同一行换内容时 id 不变, 持焦的那颗不丢焦点). */
@Immutable
internal sealed interface TvNativeOptionItem {
    val id: String

    /**
     * 一行 (见 [TvNativeOptionRowView]): 左边写这一项 [label], 右边一排控件 [controls]. 上下按行走进这一行落 [anchor] 那颗 (选中的那颗;
     * null = 第一颗能聚焦的); 焦点在这一行时说明区写 [info] (null = 不换). [scrollable] = 一排放不下时整行横着滚 (每颗照自己的宽),
     * 否则照剩下的宽依次收窄 (排在后面的截尾). [caption] = 控件那一排下面一行淡字 (同控件那一列对齐, 一行, 放不下截尾; 空时不占地方):
     * 宿主照焦点换它的字 (见 [TvNativeDialogListener.onFocused]) 时这一行原地换, 持焦的那颗不丢焦点. [captionLoading] 时那行淡字前面转圈 (在算).
     * [disabled] = 这一行暂时用不了 (管着它的开关关着): 照常占地方, 整行压淡, 控件拿不到焦点、点了不报, 上下走跳过它;
     * 开关打开时原地变成能选, 框不变形、焦点不跳. [label] 为空时不写左边那一栏, 控件从最左排起; [alignControls] 时照样留出那一栏,
     * 控件同上下几行的控件对齐 (挂在上一行下面的一颗, 如逐部查看「下载」下面的「已全选（N 集）›」).
     */
    @Immutable
    data class Row(
        override val id: String,
        val label: String,
        val controls: List<TvNativeControl>,
        val anchor: String? = null,
        val info: TvNativeOptionInfo? = null,
        val scrollable: Boolean = false,
        val caption: String = "",
        val disabled: Boolean = false,
        val captionLoading: Boolean = false,
        val alignControls: Boolean = false,
    ) : TvNativeOptionItem

    /** 一组选项的小字标题 (行多时分几组); 不是第一项的往下错开一点, 跟上一组分开 */
    @Immutable
    data class GroupTitle(override val id: String, val text: String) : TvNativeOptionItem
}

/** 选项框的说明区放哪: 各行下面一张对比卡 / 各行右边一栏 */
internal enum class TvNativeOptionLayout { CARD, SIDE }

/**
 * 弹窗的标题行 (见 [TvNativeDialogHeaderView]): 大字 [title]; 底下一行小字 [subtitle] (淡, 至多两行; [loading] 时前面转圈);
 * 右边一排 [trailing] (淡字与胶囊).
 */
@Immutable
internal data class TvNativeDialogHeader(
    val title: String,
    val subtitle: String = "",
    val loading: Boolean = false,
    val trailing: List<TvNativeControl> = emptyList(),
)

/**
 * 焦点落到哪 (见 [TvNativeDialogBodyView]): [token] 换了才落一次. 落 [target] 那一项 (null = 列表里第一个能聚焦的); 它还没有 (列表还空着、
 * 还没排出来) 时先落 [fallback] 里第一个有的, 挂着等它来了再落; 用户按了方向键或确定键就作废.
 */
@Immutable
internal data class TvNativeLanding(
    val target: String?,
    val fallback: List<String> = emptyList(),
    val token: Any,
)

/** 列表框里的一项 (见 [TvNativeListPanelView]); [key] 在列表里唯一, 列表补全时同一项的键不变 (焦点留在原来那一行). */
@Immutable
internal sealed interface TvNativeListItem {
    val key: String

    /**
     * 能选的一行 (见 [TvNativeChoiceRowView]): 名字 [label] (半粗)、底下一行小字 [detail]、靠右的标签 [tag];
     * [dim] = 没聚焦时字压淡, [highlighted] = 没聚焦也铺一层浅底; [longClickable] = 长按报 [TvNativeDialogListener.onLongClick].
     * [aside] = 单行的排法 (版本列表): 小字不排在名字底下, 挪到右边 (标签左边) 折成至多两行、右对齐 (`\n` 处换行, 没写的照宽度均匀折),
     * 名字只一行、放不下截断, 聚焦时跑马灯; 行高照两行小字算, 不再是名字加一行小字. 单行排法里名字下面还能有一行淡字 [under]
     * (单集资源列表写标题里认出的集数): 名字与它一起竖着居中, 行高照这两行与右边的小字取高的.
     * 折起来的那一行 (「显示不符合偏好的版本」) 也是它.
     */
    @Immutable
    data class Choice(
        override val key: String,
        val label: String,
        val detail: String = "",
        val tag: String = "",
        val dim: Boolean = false,
        val highlighted: Boolean = false,
        val longClickable: Boolean = false,
        val aside: Boolean = false,
        val under: String = "",
    ) : TvNativeListItem

    /** 一节的标题 (淡字, 不能聚焦; 上下走的时候跳过). */
    @Immutable
    data class Section(override val key: String, val label: String) : TvNativeListItem

    /** 列表里的一句话 (一项都没有时写的, 淡字, 不能聚焦). */
    @Immutable
    data class Empty(override val key: String, val text: String) : TvNativeListItem

    /**
     * 勾选网格里的一项 (见 [TvNativeCheckItemView]): 勾选框、名字 [label] 与同一行接着的 [detail]; [second] = 第二行 (可带几段别的颜色,
     * 只有两行的样子 [TvNativeCheckItemLook.TWO_LINES] 画它); 勾着 [checked] (改不了的也照它画); [locked] = 改不了的 (勾选框与字压淡,
     * 在网格里占着格子, 焦点不落、按键走的时候跳过, 触屏点了、长按都没反应); [longClickable] = 长按报 [TvNativeDialogListener.onLongClick].
     */
    @Immutable
    data class Check(
        override val key: String,
        val label: String,
        val checked: Boolean,
        val detail: String = "",
        val second: AnnotatedString? = null,
        val locked: Boolean = false,
        val longClickable: Boolean = false,
    ) : TvNativeListItem

    /**
     * 跳转网格里的一项 (见 [TvNativeCellItemView]; 样子同勾选网格的一项, 没有勾选框): 名字 [label]、靠右的淡字 [tag];
     * [highlighted] = 没聚焦也铺一层浅主色 (正看着的那一个); [longClickable] = 长按报 [TvNativeDialogListener.onLongClick].
     */
    @Immutable
    data class Cell(
        override val key: String,
        val label: String,
        val tag: String = "",
        val highlighted: Boolean = false,
        val longClickable: Boolean = false,
    ) : TvNativeListItem

    /**
     * 一行几颗胶囊 (见 [TvNativeChipRowView]): 左边一栏名字 [label] 与底下一行淡字 [detail], 右边一颗颗 [chips] (放不下横着滚).
     * 这一行自己不能聚焦, 焦点在胶囊上; 按了、长按报胶囊的 id.
     */
    @Immutable
    data class Chips(
        override val key: String,
        val label: String,
        val detail: String = "",
        val chips: List<TvNativeChip>,
    ) : TvNativeListItem
}

/** 列表项里焦点能落的 (一行一项的整行、改得了的勾选格、跳转格; 胶囊行有胶囊时) */
internal val TvNativeListItem.focusable: Boolean
    get() = when (this) {
        is TvNativeListItem.Choice, is TvNativeListItem.Cell -> true
        is TvNativeListItem.Check -> !locked
        is TvNativeListItem.Chips -> chips.isNotEmpty()
        is TvNativeListItem.Section, is TvNativeListItem.Empty -> false
    }

/** 勾选网格一项的样子 (见 [TvNativeCheckItemView]): 一般一行 / 紧凑一行 (选项上百的) / 两行 (第二行写状态). */
internal enum class TvNativeCheckItemLook { REGULAR, DENSE, TWO_LINES }

/**
 * 列表框里列表上方的一排控件 (见 [TvNativeControlRowView], 照列表的宽排, [TvNativeGap] 撑开): [id] 认是哪一排; [wide] = 几样不同的东西并排
 * (勾选与胶囊), 隔得宽一点; [divider] = 这一排下面画一道分隔线.
 */
@Immutable
internal data class TvNativeListRow(
    val id: String,
    val controls: List<TvNativeControl>,
    val wide: Boolean = false,
    val divider: Boolean = false,
)

/**
 * 列表框的按键规矩: [CHOOSE] = 一行一项、按确定选一个 (版本列表); [PICK] = 勾选网格 (多列、按确定勾选、底部主操作, 见 tvNativePickMove).
 */
internal enum class TvNativeListNav { CHOOSE, PICK }

/** 原生弹窗内容报给宿主的事件 (都在主线程); id 见各数据类. */
internal interface TvNativeDialogListener {
    /** 按了 [id] (确定键抬起、触屏点): 列表项、胶囊、勾选、按钮. */
    fun onClick(id: String)

    /** 长按了 [id] (确定键按住到阈值、触屏长按), 只有标了能长按的才报. */
    fun onLongClick(id: String) {}

    /** 换到了签 [id] (视图已经换过去了, 宿主记下来换列表). */
    fun onTabSelected(id: String) {}

    /** 触屏点了翻页圆点 [id] 里的第 [index] 个 (不是当前那个; 见 [TvNativePagerDotsView]): 宿主换到那一部. */
    fun onPage(id: String, index: Int) {}

    /**
     * 焦点挪到了 [id] (列表项、控件、按钮; 挪到没有 id 的地方或离开了为 null). 列表框与选项框报它 (选项框换内容时焦点暂停在自己身上那一下不报),
     * 宿主照焦点换字时用.
     */
    fun onFocused(id: String?) {}
}
