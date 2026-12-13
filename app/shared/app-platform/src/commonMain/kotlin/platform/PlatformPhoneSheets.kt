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
 * iPhone 上几个系统画的半屏面板 (iOS 15 起; 系统的半屏 sheet, 往上拉到全屏): 搜索的筛选、追番标签的排序。Swift 实现 (见 app/ios 的 ContentView.swift 的
 * PhoneSheetsHost), 在建 Compose 页面之前设好; 有没有系统底栏都在。没有 ([platformPhoneSheets] 为 null: 安卓、iPad、iOS 15 以前) 时外壳用 Compose 照着画同一份内容 (这两个面板只在手机上出现)。
 */
interface PlatformPhoneSheets {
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

/** 当前平台的系统半屏面板, 没有时 null (见 [PlatformPhoneSheets])。 */
var platformPhoneSheets: PlatformPhoneSheets? = null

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
