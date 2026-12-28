/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscription
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.foundation.tv.TouchSwitch
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_source_subscription_add_dialog
import me.him188.ani.app.ui.lang.settings_media_source_subscription_auto_update
import me.him188.ani.app.ui.lang.settings_media_source_subscription_copy_link
import me.him188.ani.app.ui.lang.settings_media_source_subscription_delete_subscription
import me.him188.ani.app.ui.lang.settings_media_source_subscription_link
import me.him188.ani.app.ui.lang.settings_media_source_subscription_unsupported_media_sources
import me.him188.ani.app.ui.lang.settings_media_source_subscription_update_now
import me.him188.ani.app.ui.lang.settings_media_source_subscription_updating
import me.him188.ani.app.ui.lang.settings_media_source_subscription_website
import me.him188.ani.app.ui.lang.source_manage_group_count
import me.him188.ani.app.ui.lang.source_manage_subscription_delete_hint
import me.him188.ani.app.ui.lang.source_manage_subscription_sources
import me.him188.ani.app.ui.lang.source_manage_update_all
import me.him188.ani.app.ui.lang.source_manage_restore_order
import me.him188.ani.app.ui.lang.source_manage_restore_order_description
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourcePresentation
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourceSubscriptionGroupState
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourceSubscriptionGroupTestTags
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourceSubscriptionIcon
import me.him188.ani.app.ui.settings.tabs.media.source.SubscriptionSummary
import me.him188.ani.app.ui.settings.tabs.media.source.description
import me.him188.ani.app.ui.settings.tabs.media.source.formatLastUpdated
import org.jetbrains.compose.resources.stringResource

/** 「订阅」: 每个订阅一行 (点了看详情), 添加、全部更新, 更新时要不要恢复订阅里的顺序. */
@Composable
internal fun SubscriptionsTab(
    state: MediaSourceSubscriptionGroupState,
    sourcesOf: (subscriptionId: String) -> List<MediaSourcePresentation>,
    restoreOrder: Boolean,
    onRestoreOrder: (Boolean) -> Unit,
    onOpen: (subscriptionId: String) -> Unit,
    onAdd: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    TouchPhoneStatusBarScrollToTop(listState)
    LazyColumn(modifier.fillMaxSize(), listState, contentPadding = contentPadding, flingBehavior = tvTouchFlingBehavior()) {
        items(state.subscriptions, key = { it.subscriptionId }) { subscription ->
            val sources = sourcesOf(subscription.subscriptionId)
            SourceManageRow(
                subscription.shortName,
                Modifier.testTag(MediaSourceSubscriptionGroupTestTags.item(subscription.subscriptionId)),
                subtitleContent = { SubscriptionSummary(subscription.lastUpdated, sources.size) },
                icon = { MediaSourceSubscriptionIcon(subscription, sources) },
                onClick = { onOpen(subscription.subscriptionId) },
                trailing = { ChevronIcon() },
            )
        }
        item(key = "add") {
            SourceManageRow(
                stringResource(Lang.settings_media_source_subscription_add_dialog),
                icon = { SourceManageRowIcon(Icons.Rounded.Add, MaterialTheme.colorScheme.primary) },
                color = MaterialTheme.colorScheme.primary,
                onClick = onAdd,
            )
        }
        if (state.subscriptions.isNotEmpty()) item(key = "update-all") {
            val updating by state.isUpdateAllInProgress.collectAsStateWithLifecycle()
            val progress = state.updateProgress
            SourceManageRow(
                stringResource(Lang.source_manage_update_all),
                subtitle = progress?.takeIf { updating }?.let { (current, total) ->
                    stringResource(Lang.settings_media_source_subscription_updating, current, total)
                },
                icon = { SourceManageRowIcon(Icons.Rounded.Refresh, MaterialTheme.colorScheme.primary) },
                color = MaterialTheme.colorScheme.primary,
                onClick = { if (!updating) state.updateAll() },
                trailing = if (updating) ({ CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }) else null,
            )
        }
        item(key = "restore-order") {
            HorizontalDivider(Modifier.padding(horizontal = SourceManageEdge, vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SourceManageRow(
                stringResource(Lang.source_manage_restore_order),
                subtitle = stringResource(Lang.source_manage_restore_order_description),
                onClick = { onRestoreOrder(!restoreOrder) },
                trailing = { TouchSwitch(restoreOrder, onRestoreOrder) },
            )
        }
    }
}

/** 一个订阅的详情: 说明、主页、链接 (点了复制)、多久更新一次与「立即更新」, 「查看这个订阅的数据源」回到列表只列它的, 删除. */
@Composable
internal fun SubscriptionDetails(
    subscription: MediaSourceSubscription,
    sources: List<MediaSourcePresentation>,
    state: MediaSourceSubscriptionGroupState,
    onShowSources: () -> Unit,
    onCopyLink: () -> Unit,
    onDelete: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = contentPadding, flingBehavior = tvTouchFlingBehavior()) {
        item {
            subscription.description?.let {
                Text(
                    it,
                    Modifier.padding(horizontal = SourceManageEdge).padding(bottom = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            subscription.metadata?.websiteUrl?.ifBlank { null }?.let { url ->
                val uriHandler = LocalUriHandler.current
                SourceManageRow(
                    stringResource(Lang.settings_media_source_subscription_website),
                    subtitle = url.removePrefix("https://").removePrefix("http://"),
                    subtitleMaxLines = 1,
                    icon = { SourceManageRowIcon(Icons.Rounded.Home) },
                    onClick = { uriHandler.openUri(url) },
                    trailing = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, Modifier.size(20.dp)) },
                )
            }
            SourceManageRow(
                stringResource(Lang.settings_media_source_subscription_link),
                subtitle = subscription.url,
                subtitleMaxLines = 2,
                icon = { SourceManageRowIcon(Icons.Rounded.Link) },
                onClick = onCopyLink,
                trailing = {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(Lang.settings_media_source_subscription_copy_link), Modifier.size(20.dp))
                },
            )
            val lastUpdated = subscription.lastUpdated
            val failed = lastUpdated != null && (lastUpdated.error != null || lastUpdated.mediaSourceCount == null)
            val unsupported = lastUpdated?.unsupportedMediaSourceCount ?: 0
            val updatingThis by state.isUpdateInProgress.collectAsStateWithLifecycle()
            val updatingAll by state.isUpdateAllInProgress.collectAsStateWithLifecycle()
            SourceManageRow(
                stringResource(Lang.settings_media_source_subscription_auto_update, subscription.updatePeriod.toString()),
                subtitle = listOfNotNull(
                    formatLastUpdated(lastUpdated),
                    if (unsupported > 0) stringResource(Lang.settings_media_source_subscription_unsupported_media_sources, unsupported) else null,
                ).joinToString("\n"),
                subtitleColor = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                icon = { SourceManageRowIcon(Icons.Rounded.Schedule) },
                trailing = {
                    if (updatingThis || updatingAll) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else TextButton(onClick = { state.update(subscription.subscriptionId) }) {
                        Text(stringResource(Lang.settings_media_source_subscription_update_now))
                    }
                },
            )
            HorizontalDivider(Modifier.padding(horizontal = SourceManageEdge, vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SourceManageRow(
                stringResource(Lang.source_manage_subscription_sources),
                subtitle = stringResource(Lang.source_manage_group_count, sources.count { it.isEnabled }, sources.size),
                icon = { SourceManageRowIcon(Icons.AutoMirrored.Rounded.List) },
                onClick = onShowSources,
                trailing = { ChevronIcon() },
            )
            HorizontalDivider(Modifier.padding(horizontal = SourceManageEdge, vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SourceManageRow(
                stringResource(Lang.settings_media_source_subscription_delete_subscription),
                subtitle = stringResource(Lang.source_manage_subscription_delete_hint, sources.size),
                icon = { SourceManageRowIcon(Icons.Rounded.Delete, MaterialTheme.colorScheme.error) },
                color = MaterialTheme.colorScheme.error,
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun ChevronIcon() {
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}
