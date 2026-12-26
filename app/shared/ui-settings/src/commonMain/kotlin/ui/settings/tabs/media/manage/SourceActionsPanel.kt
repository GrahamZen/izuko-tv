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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.tv.TouchSwitch
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_source_delete_confirm
import me.him188.ani.app.ui.lang.settings_media_source_edit
import me.him188.ani.app.ui.lang.settings_media_source_test_connection
import me.him188.ani.app.ui.lang.settings_media_source_view_config
import me.him188.ani.app.ui.lang.source_deep_test
import me.him188.ani.app.ui.lang.source_manage_channel_tiers
import me.him188.ani.app.ui.lang.source_manage_copy
import me.him188.ani.app.ui.lang.source_manage_copy_hint
import me.him188.ani.app.ui.lang.source_manage_deep_test_hint
import me.him188.ani.app.ui.lang.source_manage_enable_source
import me.him188.ani.app.ui.lang.source_manage_export
import me.him188.ani.app.ui.lang.touch_phone_filter_separator
import me.him188.ani.app.ui.settings.framework.ConnectionTester
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourceIconTile
import me.him188.ani.app.ui.settings.tabs.media.source.SourceProfileLine
import org.jetbrains.compose.resources.stringResource

/** 一个数据源能做的事; 为 null 的不列 */
internal class SourceActions(
    val test: () -> Unit,
    val deepTest: (() -> Unit)?,
    /** 打开配置页; 订阅来的只能看 */
    val openConfig: (() -> Unit)?,
    /** 复制一份自己添加的 (订阅来的才有) */
    val copy: (() -> Unit)?,
    val export: (() -> Unit)?,
    /** 自己添加的才有 */
    val delete: (() -> Unit)?,
)

/**
 * 「列表」里点一行打开的面板: 开关、说明与各条线路的层级、实际表现 ([SourceProfileLine]), 下面是操作.
 *
 * @param channelTiers 各条线路的层级 (线路名到层级), 配置里写了才有
 */
@Composable
internal fun SourceActionsPanel(
    source: ManagedSource,
    mediaSourceId: String,
    tester: ConnectionTester,
    channelTiers: Map<String, Int>,
    actions: SourceActions,
    onSetEnabled: (Boolean) -> Unit,
    onDismissRequest: () -> Unit,
) {
    AniCenteredPanelDialog(
        onDismissRequest,
        heightFraction = null,
        maxWidth = 520.dp,
        title = {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                MediaSourceIconTile(source.info)
                Column(Modifier.weight(1f)) {
                    Text(source.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        sourceSummary(source, showOrigin = true),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val label = stringResource(Lang.source_manage_enable_source, source.name)
                TouchSwitch(source.enabled, onSetEnabled, Modifier.semantics { contentDescription = label })
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            val separator = stringResource(Lang.touch_phone_filter_separator)
            val notes = listOfNotNull(
                source.info.description?.ifBlank { null },
                channelTiers.takeIf { it.isNotEmpty() }?.let { tiers ->
                    stringResource(Lang.source_manage_channel_tiers, tiers.entries.joinToString(separator) { (name, tier) -> "$name T$tier" })
                },
            )
            if (notes.isNotEmpty()) Text(
                notes.joinToString("\n"),
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SourceProfileLine(mediaSourceId, Modifier.padding(bottom = 8.dp))

            fun closing(action: () -> Unit): () -> Unit = {
                onDismissRequest()
                action()
            }
            SourceManageRow(
                stringResource(Lang.settings_media_source_test_connection),
                edge = 0.dp,
                icon = { SourceManageRowIcon(Icons.Rounded.NetworkCheck) },
                onClick = actions.test,
                trailing = { SourceTestResult(tester) },
            )
            actions.deepTest?.let {
                SourceManageRow(
                    stringResource(Lang.source_deep_test),
                    edge = 0.dp,
                    subtitle = stringResource(Lang.source_manage_deep_test_hint),
                    icon = { SourceManageRowIcon(Icons.Rounded.Search) },
                    onClick = closing(it),
                )
            }
            actions.openConfig?.let {
                val custom = source.subscriptionId == null
                SourceManageRow(
                    stringResource(if (custom) Lang.settings_media_source_edit else Lang.settings_media_source_view_config),
                    edge = 0.dp,
                    icon = { SourceManageRowIcon(if (custom) Icons.Rounded.Edit else Icons.Rounded.Visibility) },
                    onClick = closing(it),
                )
            }
            actions.copy?.let {
                SourceManageRow(
                    stringResource(Lang.source_manage_copy),
                    edge = 0.dp,
                    subtitle = stringResource(Lang.source_manage_copy_hint),
                    icon = { SourceManageRowIcon(Icons.Rounded.ContentCopy) },
                    onClick = closing(it),
                )
            }
            actions.export?.let {
                SourceManageRow(
                    stringResource(Lang.source_manage_export),
                    edge = 0.dp,
                    icon = { SourceManageRowIcon(Icons.Rounded.Share) },
                    onClick = closing(it),
                )
            }
            actions.delete?.let {
                SourceManageRow(
                    stringResource(Lang.settings_media_source_delete_confirm),
                    edge = 0.dp,
                    icon = { SourceManageRowIcon(Icons.Rounded.Delete, MaterialTheme.colorScheme.error) },
                    color = MaterialTheme.colorScheme.error,
                    onClick = closing(it),
                )
            }
        }
    }
}
