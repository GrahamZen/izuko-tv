/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_source_sort
import me.him188.ani.app.ui.lang.source_manage_reorder_note
import me.him188.ani.app.ui.lang.source_manage_reorder_note_kept
import me.him188.ani.app.ui.lang.source_manage_reorder_note_restored
import org.burnoutcrew.reorderable.ReorderableItem
import org.burnoutcrew.reorderable.detectReorder
import org.burnoutcrew.reorderable.rememberReorderableLazyListState
import org.burnoutcrew.reorderable.reorderable
import org.jetbrains.compose.resources.stringResource

/**
 * 「调整顺序」: 全部数据源 (停用的也在) 混在一起, 按住右边的把手拖. 拖动只改 [SourceListState.order], 点完成才存.
 *
 * @param restoredBySubscriptions 开着「更新时恢复订阅里的顺序」: 顶上的说明写会被恢复
 * @param paneColor 页面底色; 拖着的那一行要不透明
 */
@Composable
internal fun SourceOrderList(
    sources: List<ManagedSource>,
    state: SourceListState,
    restoredBySubscriptions: Boolean,
    paneColor: Color,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val byId = sources.associateBy { it.id }
    val rows = state.order.orEmpty().mapNotNull { byId[it] }
    val existing by rememberUpdatedState(byId.keys)
    val reorder = rememberReorderableLazyListState(
        onMove = { from, to ->
            // 按下标换: 拖动库记的是拖着的那一行此刻的下标, 一帧里换两次时它给的 key 还是上一次排版的. 别处刚删掉的先去掉, 下标才对得上
            val order = state.order.orEmpty().filterTo(mutableListOf()) { it in existing }
            if (from.index in order.indices && to.index in order.indices) {
                order.add(to.index, order.removeAt(from.index))
                state.order = order
            }
        },
    )
    // 列表平时按 key 认住最上面那一行, 拖到它前面的就被顶出屏幕; 换过顺序以后停在原来的位置
    DisposableEffect(state.order) {
        reorder.listState.run { requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset) }
        onDispose {}
    }
    // 手指按在把手上时列表不滚: 一下拖得快, 第一下移动就过了滚动的门槛, 列表会抢在拖动前面当成滚动
    var holding by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        Text(
            stringResource(Lang.source_manage_reorder_note) +
                stringResource(if (restoredBySubscriptions) Lang.source_manage_reorder_note_restored else Lang.source_manage_reorder_note_kept),
            Modifier.padding(horizontal = SourceManageEdge).padding(bottom = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyColumn(
            Modifier.weight(1f).reorderable(reorder),
            reorder.listState,
            contentPadding = contentPadding,
            userScrollEnabled = !holding,
        ) {
            items(rows, key = { it.id }) { source ->
                ReorderableItem(reorder, key = source.id) { dragging ->
                    val elevation by animateDpAsState(if (dragging) 12.dp else 0.dp)
                    SourceRow(source, showOrigin = true, Modifier.shadow(elevation).background(paneColor)) {
                        Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = stringResource(Lang.settings_media_source_sort),
                            Modifier.testTag(SourceListTestTags.handle(source.id))
                                .minimumInteractiveComponentSize()
                                .whileHeld { holding = it }
                                .detectReorder(reorder),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 手指按下时报 true, 抬起 (或这一行没了) 报 false; 不消费事件. */
private fun Modifier.whileHeld(onChange: (Boolean) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        onChange(true)
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
        } finally {
            onChange(false)
        }
    }
}
