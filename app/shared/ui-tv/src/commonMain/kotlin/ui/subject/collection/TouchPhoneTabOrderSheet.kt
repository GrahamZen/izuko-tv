/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.preference.resolveSavedOrder
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.PhoneReorderItem
import me.him188.ani.app.platform.PhoneReorderSheet
import me.him188.ani.app.platform.PhoneReorderSheetListener
import me.him188.ani.app.platform.platformPhoneTabBar
import me.him188.ani.app.ui.exploration.search.TvDetailsColors
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.collection_tv_progress_tab
import me.him188.ani.app.ui.lang.collection_tv_tab_order_reset
import me.him188.ani.app.ui.lang.collection_tv_tab_order_title
import me.him188.ani.app.ui.lang.touch_phone_tab_order_cancel
import me.him188.ani.app.ui.lang.touch_phone_tab_order_done
import me.him188.ani.app.ui.main.AccountGroup
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.burnoutcrew.reorderable.ReorderableItem
import org.burnoutcrew.reorderable.detectReorder
import org.burnoutcrew.reorderable.rememberReorderableLazyListState
import org.burnoutcrew.reorderable.reorderable
import org.jetbrains.compose.resources.stringResource

/**
 * 手机上追番页标签的排序面板 (照 iOS「音乐」资料库的「编辑」: 列表一打开就能排, 每行右边一个拖动把手, 按住把手上下拖): 顶上 取消 / 标题 / 完成,
 * 一组标签 (「追更」与各分类一起排), 下面「恢复默认顺序」(已经是默认顺序时按不了)。点完成才写设置, 写的与电视的排序页 ([TvCollectionTabOrderPage])
 * 是同两项 ([ThemeSettings.tvCollectionTabOrder] 与 [ThemeSettings.tvCollectionProgressTabIndex]); 取消或往下滑关掉不改。
 * 入口: 长按追番页的分类胶囊, 或动作面板「自定义标签顺序」。
 *
 * iPhone (iOS 26 起) 由系统画 (PlatformPhoneTabBar.showReorderSheet: 编辑态的列表, 拖起来的抬起与震动是系统的), 别处用 Compose 照着画
 * ([TouchPhoneTabOrderPanel]); 两边画的是同一份内容 ([PhoneReorderSheet])。
 */
@Composable
internal fun TouchPhoneTabOrderSheet(onDismiss: () -> Unit) {
    val settings = remember { GlobalKoin.get<SettingsRepository>() }
    val scope = rememberCoroutineScope()
    val theme = LocalThemeSettings.current
    // 打开那一刻的顺序 (开着时不跟设置变): 完成时与它不同才写
    val initial = remember {
        tvCollectionRailTabs(resolveSavedOrder(theme.tvCollectionTabOrder, TV_COLLECTION_TABS), theme.tvCollectionProgressTabIndex)
    }
    val progressTitle = stringResource(Lang.collection_tv_progress_tab)
    val titles = TV_COLLECTION_RAIL_TABS.associateWith { it?.displayTextTv() ?: progressTitle }
    val sheet = PhoneReorderSheet(
        title = stringResource(Lang.collection_tv_tab_order_title),
        cancel = stringResource(Lang.touch_phone_tab_order_cancel),
        done = stringResource(Lang.touch_phone_tab_order_done),
        reset = stringResource(Lang.collection_tv_tab_order_reset),
        items = initial.map { PhoneReorderItem(tabOrderKey(it), titles.getValue(it)) },
        defaultKeys = TV_COLLECTION_RAIL_TABS.map(::tabOrderKey),
    )
    val currentDismiss by rememberUpdatedState(onDismiss)
    val listener = remember {
        object : PhoneReorderSheetListener {
            override fun onReorderDone(keys: List<String>) {
                val byKey = TV_COLLECTION_RAIL_TABS.associateBy(::tabOrderKey)
                val order = keys.filter { it in byKey }.map { byKey.getValue(it) }
                if (order.size == initial.size && order.toSet() == initial.toSet() && order != initial) {
                    // 分类的先后与「追更」的位置分两份存 (同电视的排序页); 不随面板的组合一起取消: 写入正发生在关面板的那一刻
                    val categories = order.filterNotNull()
                    val progressIndex = order.indexOf(null).coerceAtLeast(0)
                    scope.launch(NonCancellable) {
                        settings.themeSettings.update { copy(tvCollectionTabOrder = categories, tvCollectionProgressTabIndex = progressIndex) }
                    }
                }
                currentDismiss()
            }

            override fun onReorderCancel() = currentDismiss()
        }
    }
    val bar = platformPhoneTabBar
    if (bar != null) {
        // 系统画的面板照 App 的配色 (同筛选面板)
        val colors = TvDetailsColors()
        val native = sheet.copy(background = colors.first, rowBackground = colors.second)
        LaunchedEffect(bar) { bar.showReorderSheet(native, listener) }
        DisposableEffect(bar) { onDispose { bar.hideReorderSheet() } }
    } else {
        TouchPhoneTabOrderPanel(sheet, listener)
    }
}

/** 一个标签在面板上的 key: 分类用它的名字, 「追更」(null) 单独一个。 */
private fun tabOrderKey(type: UnifiedCollectionType?): String = type?.name ?: "progress"

/**
 * Compose 画的排序面板 (没有系统画的时候: 安卓手机、iOS 26 以前), 照 iOS 编辑态列表的样子: 顶上 取消 / 标题 / 完成, 一组行 (左边名字, 右边 ≡ 把手,
 * 按住把手上下拖换位置, 拖着的那一行浮起来), 下面「恢复默认顺序」。配色同头像面板。
 */
@Composable
private fun TouchPhoneTabOrderPanel(sheet: PhoneReorderSheet, listener: PhoneReorderSheetListener) {
    var items by remember { mutableStateOf(sheet.items) }
    val isDefault = items.map { it.key } == sheet.defaultKeys
    val reorder = rememberReorderableLazyListState(
        onMove = { from, to -> items = items.toMutableList().apply { add(to.index, removeAt(from.index)) } },
    )
    TvDetailsTheme {
        AniCenteredPanelDialog(
            onDismissRequest = listener::onReorderCancel,
            heightFraction = null,
            title = {
                Box(Modifier.fillMaxWidth().height(TAB_ORDER_BAR), contentAlignment = Alignment.Center) {
                    TextButton(onClick = listener::onReorderCancel, Modifier.align(Alignment.CenterStart)) { Text(sheet.cancel) }
                    TextButton(onClick = { listener.onReorderDone(items.map { it.key }) }, Modifier.align(Alignment.CenterEnd)) {
                        Text(sheet.done, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        sheet.title,
                        Modifier.padding(horizontal = TAB_ORDER_TITLE_INSET),
                        textAlign = TextAlign.Center,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AccountGroup {
                    // 行数固定且不多: 列表定高 (每行一样高), 不在里面滚, 只拖
                    LazyColumn(
                        Modifier.fillMaxWidth().height(TAB_ORDER_ROW * items.size).reorderable(reorder),
                        state = reorder.listState,
                        userScrollEnabled = false,
                    ) {
                        itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                            ReorderableItem(reorder, key = item.key) { dragging ->
                                TabOrderRow(item.title, divider = index > 0 && !dragging, dragging = dragging, handle = Modifier.detectReorder(reorder))
                            }
                        }
                    }
                }
                AccountGroup {
                    Text(
                        sheet.reset,
                        Modifier.fillMaxWidth()
                            .clickable(enabled = !isDefault) { items = sheet.defaultKeys.mapNotNull { key -> sheet.items.firstOrNull { it.key == key } } }
                            .padding(vertical = 14.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary.let { if (isDefault) it.copy(alpha = 0.4f) else it },
                    )
                }
            }
        }
    }
}

/** 一行: 左边名字, 右边 ≡ 把手 ([handle] 挂拖动); 拖着时浮起来 (投影), 上沿的分隔线让开。 */
@Composable
private fun TabOrderRow(title: String, divider: Boolean, dragging: Boolean, handle: Modifier) {
    val elevation by animateDpAsState(if (dragging) 8.dp else 0.dp, label = "tabOrderLift")
    val colors = MaterialTheme.colorScheme
    val line = colors.outlineVariant.copy(alpha = 0.5f)
    Row(
        Modifier.fillMaxWidth().height(TAB_ORDER_ROW)
            .shadow(elevation)
            .background(colors.surfaceContainer)
            .drawBehind {
                if (divider) drawLine(line, Offset(16.dp.toPx(), 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
            }
            .padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(handle.size(TAB_ORDER_ROW), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.DragHandle, contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}

/** 顶上一行的高、标题两边让开的宽 (同筛选面板); 一行的高 (也是把手的点按区见方)。 */
private val TAB_ORDER_BAR = 48.dp
private val TAB_ORDER_TITLE_INSET = 72.dp
private val TAB_ORDER_ROW = 48.dp
