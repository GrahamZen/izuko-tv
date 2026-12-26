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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.theme.AppleSystemColor
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_source_cancel
import me.him188.ani.app.ui.lang.settings_media_source_delete_confirm
import org.jetbrains.compose.resources.stringResource

/*
 * 数据源管理几页共用的样子: 左右留白、小块的底色、顶上的分段、卡片与行.
 */

/** 内容离页面左右两边 */
internal val SourceManageEdge = 16.dp

/** 小块 (搜索框、分段、组名、卡片) 的底色; 由页面照它铺在什么底上给 (见 [MediaSourceManagePage]) */
internal val LocalSourceManageBlockColor: ProvidableCompositionLocal<Color> = staticCompositionLocalOf { Color.Unspecified }

@Composable
internal fun sourceManageBlockColor(): Color = LocalSourceManageBlockColor.current.takeOrElse { MaterialTheme.colorScheme.surfaceContainerLow }

/**
 * 输入框只在手指点到它时才拿得到焦点. 收起下拉菜单时系统把焦点交回页面, 会挑中就近的输入框, 键盘跟着弹出来.
 */
@Composable
internal fun Modifier.focusOnlyWhenTouched(): Modifier {
    var touched by remember { mutableStateOf(false) }
    return onFocusChanged { if (!it.hasFocus) touched = false }
        .focusProperties { canFocus = touched }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touched = true
            }
        }
}

/** 「正常」「已登录」这类的绿字 */
@Composable
internal fun sourceManageOkColor(): Color = AppleSystemColor.Green.current

/** 顶上的分段: 点一段换一页 */
@Composable
internal fun <T> SourceManageTabs(tabs: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(sourceManageBlockColor()).padding(3.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for ((tab, title) in tabs) {
            val current = tab == selected
            val shape = RoundedCornerShape(10.dp)
            Text(
                title,
                Modifier
                    .weight(1f)
                    .then(if (current) Modifier.shadow(1.dp, shape).background(MaterialTheme.colorScheme.surface, shape) else Modifier)
                    .clip(shape)
                    .selectable(current, role = Role.Tab) { onSelect(tab) }
                    .padding(vertical = 8.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 一行: 图标 (可以没有)、标题与下面的小字 ([subtitle], 或自己画的 [subtitleContent]), 右边 [trailing]. [onClick] 为 null 时点不了.
 *
 * @param edge 离左右两边多远; 弹窗自己留了边的给 0
 */
@Composable
internal fun SourceManageRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    subtitleMaxLines: Int = Int.MAX_VALUE,
    subtitleContent: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    color: Color = LocalContentColor.current,
    edge: Dp = SourceManageEdge,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .heightIn(min = 56.dp)
            .padding(horizontal = edge, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = color)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = subtitleMaxLines, overflow = TextOverflow.Ellipsis)
            }
            if (subtitleContent != null) {
                val style = MaterialTheme.typography.bodySmall.copy(color = subtitleColor)
                CompositionLocalProvider(LocalTextStyle provides style, LocalContentColor provides subtitleColor, content = subtitleContent)
            }
        }
        trailing?.invoke(this)
    }
}

/** [SourceManageRow] 前面的图标: 与数据源的图标同宽, 文字对齐 */
@Composable
internal fun SourceManageRowIcon(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(Modifier.size(40.dp), Arrangement.Center, Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, Modifier.size(22.dp), tint = tint)
    }
}

/** 一张卡片 (一个网盘、一台服务器): 顶上图标、名字与状态, 右边 [trailing]; 下面 [content] */
@Composable
internal fun SourceManageCard(
    icon: ImageVector,
    title: String,
    status: String,
    statusColor: Color,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .padding(horizontal = SourceManageEdge, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(sourceManageBlockColor())
            .padding(top = 4.dp, bottom = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = SourceManageEdge),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(status, style = MaterialTheme.typography.bodySmall, color = statusColor)
            }
            trailing?.invoke(this)
        }
        content()
    }
}

/** 删之前问一句 */
@Composable
internal fun SourceManageDeleteDialog(
    text: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    confirmText: String = stringResource(Lang.settings_media_source_delete_confirm),
) {
    AniAlertDialog(
        onDismissRequest = onDismissRequest,
        text = { Text(text) },
        confirmButton = {
            AniTextButton(
                onClick = {
                    onDismissRequest()
                    onConfirm()
                },
            ) { Text(confirmText, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { AniTextButton(onClick = onDismissRequest) { Text(stringResource(Lang.settings_media_source_cancel)) } },
    )
}

/** 卡片底部并排的几颗按钮, 平分宽度 */
@Composable
internal fun SourceManageCardButtons(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = SourceManageEdge).padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
internal fun RowScope.SourceManageCardButton(text: String, onClick: () -> Unit, enabled: Boolean = true, destructive: Boolean = false) {
    TextButton(
        onClick,
        Modifier.weight(1f),
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.textButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        ),
    ) {
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
