/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.foundation.tv.TouchSwitch
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_source_custom
import me.him188.ani.app.ui.lang.source_manage_clear_search
import me.him188.ani.app.ui.lang.source_manage_enable_group
import me.him188.ani.app.ui.lang.source_manage_enable_source
import me.him188.ani.app.ui.lang.source_manage_filter_all
import me.him188.ani.app.ui.lang.source_manage_filter_disabled
import me.him188.ani.app.ui.lang.source_manage_filter_enabled
import me.him188.ani.app.ui.lang.source_manage_from_subscription
import me.him188.ani.app.ui.lang.source_manage_group_collapse
import me.him188.ani.app.ui.lang.source_manage_group_count
import me.him188.ani.app.ui.lang.source_manage_group_expand
import me.him188.ani.app.ui.lang.source_manage_group_none
import me.him188.ani.app.ui.lang.source_manage_group_origin
import me.him188.ani.app.ui.lang.source_manage_group_tier
import me.him188.ani.app.ui.lang.source_manage_group_tier_none
import me.him188.ani.app.ui.lang.source_manage_group_type
import me.him188.ani.app.ui.lang.source_manage_grouping
import me.him188.ani.app.ui.lang.source_manage_no_match
import me.him188.ani.app.ui.lang.source_manage_none
import me.him188.ani.app.ui.lang.source_manage_reorder
import me.him188.ani.app.ui.lang.source_manage_search
import me.him188.ani.app.ui.lang.source_manage_type_drive
import me.him188.ani.app.ui.lang.settings_media_source_bt
import me.him188.ani.app.ui.lang.settings_media_source_kind_web
import me.him188.ani.app.ui.lang.settings_media_source_location_lan
import me.him188.ani.app.ui.lang.settings_media_source_location_local
import me.him188.ani.app.ui.lang.tv_settings_source_failed
import me.him188.ani.app.ui.lang.tv_settings_source_ok
import me.him188.ani.app.ui.settings.framework.ConnectionTestResult
import me.him188.ani.app.ui.settings.framework.ConnectionTester
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourceIconTile
import org.jetbrains.compose.resources.stringResource

internal object SourceListTestTags {
    const val SEARCH = "source_manage_search"
    fun row(id: String): String = "source_manage_row_$id"
    fun switch(id: String): String = "source_manage_switch_$id"
    fun group(key: ManagedSourceGroupKey): String = "source_manage_group_${key.id}"
    fun handle(id: String): String = "source_manage_handle_$id"
}

/**
 * 「列表」: 所有数据源在一张表里 (订阅来的与自己添加的), 先后就是优先级. 顶上搜索、筛选、分组 (随列表往上滑走), 右边的开关当场启用、停用;
 * 点一行打开它的操作 ([onOpen]), 长按进多选. 多选时行首是勾选框、没有开关, 组名左边的勾选框选中整组 (平时是整组启用、停用).
 */
@Composable
internal fun SourceListTab(
    sources: List<ManagedSource>,
    state: SourceListState,
    testerOf: (id: String) -> ConnectionTester?,
    onSetEnabled: (ids: List<String>, enabled: Boolean) -> Unit,
    onOpen: (ManagedSource) -> Unit,
    onReorder: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val visible = sources.filterSources(state.filter, state.query, state.subscriptionId)
    val groups = visible.groupSources(state.grouping)
    val listState = rememberLazyListState()
    TouchPhoneStatusBarScrollToTop(listState)
    LazyColumn(modifier.fillMaxSize(), listState, contentPadding = contentPadding, flingBehavior = tvTouchFlingBehavior()) {
        item(key = "tools") { SourceListTools(sources, state, onReorder) }
        if (visible.isEmpty()) item(key = "empty") {
            Text(
                stringResource(if (sources.isEmpty()) Lang.source_manage_none else Lang.source_manage_no_match),
                Modifier.padding(horizontal = SourceManageEdge, vertical = 24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.grouping == ManagedSourceGrouping.NONE) {
            sourceRows(visible, state, showOrigin = true, testerOf, onSetEnabled, onOpen)
        } else for (group in groups) {
            item(key = group.key.id) { SourceGroupHeader(group, state, onSetEnabled) }
            if (!state.isFolded(group.key)) {
                sourceRows(group.sources, state, showOrigin = state.grouping != ManagedSourceGrouping.ORIGIN, testerOf, onSetEnabled, onOpen)
            }
        }
    }
}

private fun LazyListScope.sourceRows(
    sources: List<ManagedSource>,
    state: SourceListState,
    showOrigin: Boolean,
    testerOf: (id: String) -> ConnectionTester?,
    onSetEnabled: (ids: List<String>, enabled: Boolean) -> Unit,
    onOpen: (ManagedSource) -> Unit,
) = items(sources, key = { it.id }) { source ->
    val selected = state.selected
    val tester = testerOf(source.id)
    SourceRow(
        source,
        showOrigin,
        Modifier
            .testTag(SourceListTestTags.row(source.id))
            .background(if (selected != null && source.id in selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(
                onLongClick = { if (selected == null) state.startSelecting(listOf(source.id)) else state.toggleSelected(source.id) },
                onClick = { if (selected == null) onOpen(source) else state.toggleSelected(source.id) },
            ),
        leading = if (selected == null) null else {
            { Checkbox(source.id in selected, onCheckedChange = { state.toggleSelected(source.id) }) }
        },
    ) {
        tester?.let { SourceTestResult(it) }
        if (selected == null) {
            val label = stringResource(Lang.source_manage_enable_source, source.name)
            TouchSwitch(
                source.enabled,
                { onSetEnabled(listOf(source.id), it) },
                Modifier.testTag(SourceListTestTags.switch(source.id)).semantics { contentDescription = label },
            )
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = SourceManageEdge), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

/** 搜索与「调整顺序」, 下面筛选与分组方式. 多选时没有「调整顺序」. */
@Composable
private fun SourceListTools(sources: List<ManagedSource>, state: SourceListState, onReorder: () -> Unit) {
    Column(Modifier.padding(bottom = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = SourceManageEdge, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SourceSearchField(state.query, { state.query = it }, Modifier.weight(1f).padding(end = 4.dp))
            if (state.selected == null && sources.size > 1) TextButton(onClick = onReorder) {
                Icon(Icons.Rounded.SwapVert, contentDescription = null, Modifier.size(18.dp))
                Text(stringResource(Lang.source_manage_reorder), Modifier.padding(start = 4.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = SourceManageEdge, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 从订阅详情过来的: 点掉就看全部
                val subscriptionId = state.subscriptionId
                val shown = if (subscriptionId == null) sources else sources.filter { it.subscriptionId == subscriptionId }
                if (subscriptionId != null) InputChip(
                    selected = true,
                    onClick = { state.subscriptionId = null },
                    label = { Text(stringResource(Lang.source_manage_from_subscription, shown.firstOrNull()?.subscriptionName.orEmpty()), maxLines = 1) },
                    trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, Modifier.size(18.dp)) },
                )
                val enabled = shown.count { it.enabled }
                SourceFilterChip(state, ManagedSourceFilter.ALL, stringResource(Lang.source_manage_filter_all, shown.size))
                SourceFilterChip(state, ManagedSourceFilter.ENABLED, stringResource(Lang.source_manage_filter_enabled, enabled))
                SourceFilterChip(state, ManagedSourceFilter.DISABLED, stringResource(Lang.source_manage_filter_disabled, shown.size - enabled))
            }
            SourceGroupingButton(state)
        }
    }
}

@Composable
private fun SourceFilterChip(state: SourceListState, filter: ManagedSourceFilter, label: String) {
    FilterChip(selected = state.filter == filter, onClick = { state.filter = filter }, label = { Text(label, maxLines = 1) })
}

@Composable
private fun SourceGroupingButton(state: SourceListState) {
    var expanded by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Box(Modifier.padding(end = 4.dp)) {
        TextButton(
            onClick = {
                focus.clearFocus()
                expanded = true
            },
        ) {
            Text(
                if (state.grouping == ManagedSourceGrouping.NONE) stringResource(Lang.source_manage_grouping) else groupingLabel(state.grouping),
                maxLines = 1,
            )
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, Modifier.size(18.dp))
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            for (grouping in ManagedSourceGrouping.entries) DropdownMenuItem(
                text = {
                    Text(
                        groupingLabel(grouping),
                        color = if (grouping == state.grouping) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    )
                },
                onClick = {
                    expanded = false
                    state.grouping = grouping
                },
            )
        }
    }
}

@Composable
private fun groupingLabel(grouping: ManagedSourceGrouping): String = stringResource(
    when (grouping) {
        ManagedSourceGrouping.NONE -> Lang.source_manage_group_none
        ManagedSourceGrouping.ORIGIN -> Lang.source_manage_group_origin
        ManagedSourceGrouping.TIER -> Lang.source_manage_group_tier
        ManagedSourceGrouping.TYPE -> Lang.source_manage_group_type
    },
)

@Composable
private fun SourceSearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    val hint = stringResource(Lang.source_manage_search)
    BasicTextField(
        value,
        onValueChange,
        modifier.focusOnlyWhenTouched().testTag(SourceListTestTags.SEARCH).semantics { contentDescription = hint },
        singleLine = true,
        textStyle = LocalTextStyle.current.merge(MaterialTheme.typography.bodyLarge).copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    ) { field ->
        Row(
            Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(12.dp)).background(sourceManageBlockColor()).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                if (value.isEmpty()) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            if (value.isNotEmpty()) IconButton({ onValueChange("") }, Modifier.size(40.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(Lang.source_manage_clear_search), Modifier.size(18.dp))
            }
        }
    }
}

/** 组名: 左边整组启用、停用 (多选时选中整组), 右边收起、展开. */
@Composable
private fun SourceGroupHeader(group: ManagedSourceGroup, state: SourceListState, onSetEnabled: (ids: List<String>, enabled: Boolean) -> Unit) {
    val title = groupTitle(group.key)
    val folded = state.isFolded(group.key)
    val selected = state.selected
    val ids = group.sources.map { it.id }
    val checked = if (selected == null) group.enabledState else group.selectedState(selected)
    val description = stringResource(Lang.source_manage_enable_group, title)
    Row(
        Modifier
            .testTag(SourceListTestTags.group(group.key))
            .fillMaxWidth()
            .background(sourceManageBlockColor())
            .clickable(role = Role.Button) { state.toggleFolded(group.key) }
            .heightIn(min = 52.dp)
            .padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TriStateCheckbox(
            checked,
            onClick = {
                val all = checked != ToggleableState.On
                if (selected == null) onSetEnabled(ids, all) else state.setSelected(ids, all)
            },
            if (selected == null) Modifier.semantics { contentDescription = description } else Modifier,
        )
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                Modifier.weight(1f, fill = false).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                " · " + stringResource(Lang.source_manage_group_count, group.enabledCount, group.sources.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Icon(
            if (folded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
            contentDescription = stringResource(if (folded) Lang.source_manage_group_expand else Lang.source_manage_group_collapse),
            Modifier.padding(12.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun groupTitle(key: ManagedSourceGroupKey): String = when (key) {
    is ManagedSourceGroupKey.Origin -> if (key.subscriptionId == null) stringResource(Lang.settings_media_source_custom) else key.name.orEmpty()
    is ManagedSourceGroupKey.Tier -> key.tier?.let { "T$it" } ?: stringResource(Lang.source_manage_group_tier_none)
    is ManagedSourceGroupKey.Type -> sourceTypeLabel(key.type)
}

/** 一行: 图标、名字、「类型 · 层级 · 来源」, 右边 [trailing]. 停用的灰着. */
@Composable
internal fun SourceRow(
    source: ManagedSource,
    showOrigin: Boolean,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit,
) {
    val alpha = if (source.enabled) 1f else DISABLED_ROW_ALPHA
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = if (leading == null) SourceManageEdge else 4.dp, end = SourceManageEdge),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            leading?.invoke()
            MediaSourceIconTile(source.info, Modifier.alpha(alpha))
        }
        Column(Modifier.weight(1f).alpha(alpha)) {
            Text(source.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                sourceSummary(source, showOrigin),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
    }
}

/** 「在线 · T1 · 某某订阅」 */
@Composable
internal fun sourceSummary(source: ManagedSource, showOrigin: Boolean): String = listOfNotNull(
    sourceTypeLabel(source.type),
    source.tier?.let { "T$it" },
    if (!showOrigin) null else if (source.subscriptionId == null) stringResource(Lang.settings_media_source_custom) else source.subscriptionName?.ifBlank { null },
).joinToString(" · ")

@Composable
internal fun sourceTypeLabel(type: ManagedSourceType): String = stringResource(
    when (type) {
        ManagedSourceType.ONLINE -> Lang.settings_media_source_kind_web
        ManagedSourceType.DRIVE -> Lang.source_manage_type_drive
        ManagedSourceType.BT -> Lang.settings_media_source_bt
        ManagedSourceType.LAN -> Lang.settings_media_source_location_lan
        ManagedSourceType.LOCAL -> Lang.settings_media_source_location_local
    },
)

/** 测试连接的结果: 正在测时转圈, 测完写「正常」或「连接失败」; 没测过不画. */
@Composable
internal fun SourceTestResult(tester: ConnectionTester, modifier: Modifier = Modifier) {
    if (tester.isTesting) {
        CircularProgressIndicator(modifier.size(18.dp), strokeWidth = 2.dp)
        return
    }
    val failed = when (tester.result) {
        ConnectionTestResult.SUCCESS -> false
        ConnectionTestResult.FAILED -> true
        else -> return
    }
    Text(
        stringResource(if (failed) Lang.tv_settings_source_failed else Lang.tv_settings_source_ok),
        modifier,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Medium,
        color = if (failed) MaterialTheme.colorScheme.error else sourceManageOkColor(),
        maxLines = 1,
    )
}

private const val DISABLED_ROW_ALPHA = 0.5f
