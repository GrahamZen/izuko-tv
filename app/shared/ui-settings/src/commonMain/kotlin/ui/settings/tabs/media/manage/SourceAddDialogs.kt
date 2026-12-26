/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.settings.tabs.media.WebDavServerAddDialog
import me.him188.ani.app.ui.settings.tabs.media.source.AddSubscriptionDialog
import me.him188.ani.app.ui.settings.tabs.media.source.EditMediaSourceState
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourceGroupState
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourceImportDialog
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourceImportItem
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourceSubscriptionGroupState
import me.him188.ani.app.ui.settings.tabs.media.source.SelectMediaSourceTemplateDialog
import me.him188.ani.app.ui.settings.tabs.media.source.addableByHand

/** 「+」打开的是哪一种 */
internal enum class SourceAdding { TEMPLATE, IMPORT, SUBSCRIPTION, WEBDAV }

@Composable
internal fun SourceAddDialogs(
    adding: SourceAdding?,
    onChange: (SourceAdding?) -> Unit,
    sources: MediaSourceGroupState,
    subscriptions: MediaSourceSubscriptionGroupState,
    edit: EditMediaSourceState,
) {
    when (adding) {
        null -> {}
        SourceAdding.TEMPLATE -> {
            val scope = rememberCoroutineScope()
            SelectMediaSourceTemplateDialog(
                templates = sources.availableMediaSourceTemplates.addableByHand(),
                header = { MediaSourceImportItem(onClick = { onChange(SourceAdding.IMPORT) }) },
                onClick = { template ->
                    // 有自己的编辑页的那几种不在这里列 (见 addableByHand). 要填的由 EditMediaSourceDialog 接着问, 没有要填的直接加上
                    val editing = edit.startAdding(template)
                    scope.launch {
                        if (template.parameters.list.isEmpty()) edit.confirmEdit(editing).join()
                        onChange(null)
                    }
                },
                onDismissRequest = { onChange(null) },
            )
        }

        SourceAdding.IMPORT -> MediaSourceImportDialog(onDismissRequest = { onChange(null) })
        SourceAdding.SUBSCRIPTION -> AddSubscriptionDialog(subscriptions, onDismissRequest = { onChange(null) })
        SourceAdding.WEBDAV -> WebDavServerAddDialog(onDismissRequest = { onChange(null) })
    }
}
