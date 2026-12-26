/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_source_delete_confirm
import me.him188.ani.app.ui.lang.source_manage_disable
import me.him188.ani.app.ui.lang.settings_media_source_enable
import me.him188.ani.app.ui.lang.source_manage_export
import me.him188.ani.app.ui.lang.source_manage_test
import org.jetbrains.compose.resources.stringResource

internal object SourceSelectionBarTestTags {
    const val ENABLE = "source_manage_selection_enable"
    const val DISABLE = "source_manage_selection_disable"
    const val DELETE = "source_manage_selection_delete"
}

/** 多选时底部的操作: 启用、停用、测试、导出、删除. [sources] 是选中而且此刻列着的; 一个都没有时都按不了. */
@Composable
internal fun SourceSelectionBar(
    sources: List<ManagedSource>,
    onSetEnabled: (Boolean) -> Unit,
    onTest: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp).fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
    ) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val any = sources.isNotEmpty()
            SelectionAction(Icons.Rounded.Check, stringResource(Lang.settings_media_source_enable), sources.any { !it.enabled }, Modifier.testTag(SourceSelectionBarTestTags.ENABLE)) { onSetEnabled(true) }
            SelectionAction(Icons.Rounded.Block, stringResource(Lang.source_manage_disable), sources.any { it.enabled }, Modifier.testTag(SourceSelectionBarTestTags.DISABLE)) { onSetEnabled(false) }
            SelectionAction(Icons.Rounded.NetworkCheck, stringResource(Lang.source_manage_test), any, onClick = onTest)
            SelectionAction(Icons.Rounded.Share, stringResource(Lang.source_manage_export), any, onClick = onExport)
            SelectionAction(
                Icons.Rounded.Delete, stringResource(Lang.settings_media_source_delete_confirm), any,
                Modifier.testTag(SourceSelectionBarTestTags.DELETE), MaterialTheme.colorScheme.error, onDelete,
            )
        }
    }
}

@Composable
private fun RowScope.SelectionAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    TextButton(
        onClick,
        modifier.weight(1f),
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = color),
        contentPadding = ButtonDefaults.TextButtonContentPadding,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(icon, contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
