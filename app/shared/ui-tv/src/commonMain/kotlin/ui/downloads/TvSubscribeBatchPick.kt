/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonSpec
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheck
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheckItemLook
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipRole
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGap
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGlassTab
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListNav
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListRow
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNote
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_dl_filter_label
import me.him188.ani.app.ui.lang.tv_subscribe_import_select_tab
import me.him188.ani.app.ui.lang.tv_subscribe_import_tab_count
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * 批量勾选弹窗的一个标签: [key] 认是哪一格 (列表后到时选中的格不变), [label] 带个数 (调用方拼好), 这一格列的 [items] (标签上的数照它);
 * [subTabs] 这一格的第二层分类 (导入收藏: 这个收藏状态的作品、续作 · TV、续作 · 剧场版…), 有的时候网格列选着的那一类
 */
@Immutable
internal class TvBatchPickTab<T>(
    val key: Any,
    val label: String,
    val items: List<T>,
    val subTabs: List<TvBatchPickSubTab<T>> = emptyList(),
)

/** 批量勾选弹窗一个标签里的一类 (见 [TvBatchPickTab.subTabs]): [key] 认是哪一类, 写 [label] (后面接项数), 列的 [items] */
@Immutable
internal class TvBatchPickSubTab<T>(val key: Any, val label: String, val items: List<T>)

/** 批量勾选弹窗「全选」旁边的一颗动作 (选集里的「只选未看剧集」): [id] 认是哪一颗, 写 [label], 按了 [onClick] */
internal class TvBatchPickAction(val id: String, val label: String, val onClick: () -> Unit)

/** 批量勾选弹窗底部确认按钮左边的一个勾选框 (导入收藏的「有新作时通知我」): [id] 认是哪一个, 写 [label], 勾着 [checked], 按了 [onToggle] */
internal class TvBatchPickOption(val id: String, val label: String, val checked: Boolean, val onToggle: () -> Unit)

/**
 * 从很多项里勾几项的弹窗 (导入收藏、选集、删除下载共用), 内容是原生的勾选网格列表框 ([TvNativeListPanel], [TvNativeListNav.PICK]): 这里取数据、
 * 拼好字交过去, 按了哪一项由 id 认回来.
 * - 标题 [title] 与一行说明 [description] ([loading] 时前面转圈); 一排标签 [tabs] (筛下面的网格, 后面写项数; 一打开停在 [initialTab], 没给是第一个;
 *   换到哪个标签告诉 [onTab]; 只有一个时不画这一行: 挑一部作品的集时作品名写在说明里; 焦点到哪就换到哪), 分隔线下「全选本分类」与本分类能勾的勾了几项
 *   (字照 [selectAllLabel] / [countLabel]: 列的不是作品时换成自己的); 「全选」后面接着 [actions] 各一颗 (左右键走到);
 *   这一格有第二层分类 ([TvBatchPickTab.subTabs]) 时标签下面先一排, 一类一颗「收藏 110」「续作 · TV 12」(一次选一类, 进这一格先选第一类),
 *   网格只列选着的那一类, 「全选本分类」与勾了几项只算这一类; 换一类、换标签时别的类勾着的照样勾着 (确认时一起算);
 * - 网格 [columns] 列 ([dense] 紧凑行), 一项一格: 勾选框 (勾不勾照 [isPicked])、[label]、[detail] (次要色); [locked] 的改不了: 压淡、焦点不落
 *   (按键走的时候跳过)、按不动, 「全选」和勾了几项都不算它; 列表空、不再转圈时写 [empty]; 有几个标签时照项最多的那个标签留高, 换标签时弹窗不变尺寸.
 * - 分隔线下底部: 左边 [footer] (一句写按确认会做什么), 右边 [confirmLabel] ([confirmEnabled] 为 false 或 [busy] 时照样能聚焦, 按了不做事;
 *   [busy] 时转圈), 它左边 [options] 各一个勾选框 (确认上按左走到). 关掉按返回.
 * - 按键见 tvNativePickMove: 网格左边、上边出去到「全选本分类」, 右边、下边出去到 [confirmLabel], 回来落刚才那一项; 「全选本分类」按上落选着的标签.
 * - 落点在能勾的第一项 (还没有、一项都勾不了时在「全选本分类」上, 出来了再挪过去); 之后换标签不抢焦点.
 * - 给了 [onLongClick] 的, 一项上长按交给它, 连同此刻网格列着的几项 (选集里开这一集的介绍, 导入收藏里开这一部的简介; 长按只认新按下的, 同别处); 没给的项不认长按.
 */
@Composable
internal fun <T> TvSubscribeBatchPickDialog(
    title: String,
    description: String,
    loading: Boolean,
    tabs: List<TvBatchPickTab<T>>,
    key: (T) -> Any,
    isPicked: (T) -> Boolean,
    onToggle: (T) -> Unit,
    onPickAll: (items: List<T>, pick: Boolean) -> Unit,
    label: (T) -> String,
    detail: (T) -> String,
    empty: String?,
    confirmLabel: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    columns: Int,
    maxWidth: Dp,
    footer: String,
    dense: Boolean = false,
    busy: Boolean = false,
    locked: (T) -> Boolean = { false },
    initialTab: Any? = null,
    onTab: (key: Any) -> Unit = {},
    onLongClick: ((item: T, shown: List<T>) -> Unit)? = null,
    selectAllLabel: StringResource = Lang.tv_subscribe_import_select_tab,
    countLabel: StringResource = Lang.tv_subscribe_import_tab_count,
    actions: List<TvBatchPickAction> = emptyList(),
    options: List<TvBatchPickOption> = emptyList(),
) {
    var tabKey by remember { mutableStateOf(initialTab) }
    val tab = tabs.firstOrNull { it.key == tabKey } ?: tabs.firstOrNull()
    // 这一格的第二层分类; 选着的那一类, 换标签时回到第一类
    val subTabs = tab?.subTabs.orEmpty()
    var subKey by remember(tab?.key) { mutableStateOf<Any?>(null) }
    val subTab = subTabs.firstOrNull { it.key == subKey } ?: subTabs.firstOrNull()
    val shown = subTab?.items ?: tab?.items.orEmpty()
    LaunchedEffect(tab?.key) { tab?.key?.let(onTab) }
    val selectable = shown.filterNot(locked)
    val allShown = selectable.isNotEmpty() && selectable.all(isPicked)
    val itemId = { item: T -> tvBatchPickItemId(key(item)) }
    val byId = shown.associateBy(itemId)
    val tabbed = tabs.size > 1

    val content = TvNativeListPanelContent(
        header = TvNativeDialogHeader(title, description, loading = loading),
        items = shown.map { item ->
            TvNativeListItem.Check(
                itemId(item), label(item), checked = isPicked(item), detail = detail(item), locked = locked(item),
                longClickable = onLongClick != null,
            )
        },
        tabs = if (tabbed) tabs.map { TvNativeGlassTab(tvBatchPickTabId(it.key), it.label, detail = it.items.size.toString()) } else emptyList(),
        selectedTab = tab?.key?.let(::tvBatchPickTabId)?.takeIf { tabbed },
        above = listOfNotNull(
            subTabs.takeIf { it.isNotEmpty() }?.let { subs ->
                TvNativeListRow(
                    TV_BATCH_PICK_SUB_ROW,
                    subs.mapIndexed { index, sub ->
                        TvNativeChip(tvBatchPickSubTabId(index), stringResource(Lang.tv_subscribe_dl_filter_label, sub.label, sub.items.size), selected = sub === subTab)
                    },
                )
            },
            TvNativeListRow(
                TV_BATCH_PICK_ROW,
                buildList {
                    add(TvNativeCheck(TV_BATCH_PICK_SELECT_ALL, stringResource(selectAllLabel), allShown))
                    for (action in actions) add(TvNativeChip(tvBatchPickActionId(action.id), action.label, role = TvNativeChipRole.ACTION))
                    add(TvNativeGap(TV_BATCH_PICK_GAP))
                    add(TvNativeNote(TV_BATCH_PICK_COUNT, stringResource(countLabel, selectable.count(isPicked), selectable.size)))
                },
            ),
        ),
        head = TV_BATCH_PICK_SELECT_ALL,
        note = empty?.takeIf { shown.isEmpty() && !loading },
        columns = columns,
        look = if (dense) TvNativeCheckItemLook.DENSE else TvNativeCheckItemLook.REGULAR,
        minItems = tabs.maxOfOrNull { tab -> maxOf(tab.items.size, tab.subTabs.maxOfOrNull { it.items.size } ?: 0) } ?: 0,
        summary = footer,
        footerRow = options.takeIf { it.isNotEmpty() }?.let { list ->
            TvNativeListRow(TV_BATCH_PICK_OPTIONS_ROW, list.map { TvNativeCheck(tvBatchPickOptionId(it.id), it.label, it.checked) })
        },
        buttons = listOf(TvNativeButtonSpec(TV_BATCH_PICK_CONFIRM, confirmLabel, actionEnabled = confirmEnabled && !busy, loading = busy)),
        // 落能勾的第一项; 还没有时先落「全选」, 项来了再挪过去 (按了键就不挪)
        landing = TvNativeLanding(target = null, fallback = listOf(TV_BATCH_PICK_SELECT_ALL), token = Unit),
        nav = TvNativeListNav.PICK,
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            when (id) {
                TV_BATCH_PICK_SELECT_ALL -> onPickAll(selectable, !allShown)
                TV_BATCH_PICK_CONFIRM -> onConfirm()
                else -> subTabs.withIndex().firstOrNull { tvBatchPickSubTabId(it.index) == id }?.value?.let { sub -> subKey = sub.key }
                    ?: actions.firstOrNull { tvBatchPickActionId(it.id) == id }?.onClick?.invoke()
                    ?: options.firstOrNull { tvBatchPickOptionId(it.id) == id }?.onToggle?.invoke()
                    ?: byId[id]?.let { item -> if (!locked(item)) onToggle(item) }
            }
        }

        override fun onLongClick(id: String) {
            byId[id]?.let { item -> onLongClick?.invoke(item, shown) }
        }

        override fun onTabSelected(id: String) {
            tabs.firstOrNull { tvBatchPickTabId(it.key) == id }?.let { tabKey = it.key }
        }
    }

    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        // 标题行在原生内容里
        title = null,
        maxWidth = maxWidth,
    ) {
        TvNativeListPanel(content, listener)
    }
}

/** 批量勾选弹窗里一个标签的 id (标签的 [key] 是作品 id、收藏状态或「全部」) */
internal fun tvBatchPickTabId(key: Any): String = "tab:$key"

/** 批量勾选弹窗里一项的 id (项的键是分集 id、作品 id 或「以后播出的剧集」) */
internal fun tvBatchPickItemId(key: Any): String = "item:$key"

/** 批量勾选弹窗「全选」旁边一颗动作的 id */
internal fun tvBatchPickActionId(id: String): String = "action:$id"

/** 批量勾选弹窗底部一个勾选框的 id */
internal fun tvBatchPickOptionId(id: String): String = "option:$id"

/** 批量勾选弹窗第二层分类第 [index] 类那一颗的 id (见 [TvBatchPickTab.subTabs]) */
internal fun tvBatchPickSubTabId(index: Int): String = "sub:$index"

/** 「全选本分类」那一排、「全选本分类」、撑开的空白、勾了几项、确认按钮的 id (项与标签的 id 带前缀, 不会撞上) */
private const val TV_BATCH_PICK_ROW = "select-all-row"
private const val TV_BATCH_PICK_SELECT_ALL = "select-all"
private const val TV_BATCH_PICK_GAP = "select-all-gap"
private const val TV_BATCH_PICK_COUNT = "select-all-count"
private const val TV_BATCH_PICK_CONFIRM = "confirm"
private const val TV_BATCH_PICK_OPTIONS_ROW = "options-row"
private const val TV_BATCH_PICK_SUB_ROW = "sub-row"
