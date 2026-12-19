/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal actual fun TvNativeOptionPanel(
    content: TvNativeOptionPanelContent,
    listener: TvNativeDialogListener,
    modifier: Modifier,
) {
    val style = rememberTvNativeDialogStyle()
    val current by rememberUpdatedState(listener)
    AndroidView(
        factory = { context ->
            TvNativeOptionPanelView(context, style).also { view ->
                view.listener = object : TvNativeDialogListener {
                    override fun onClick(id: String) = current.onClick(id)
                    override fun onLongClick(id: String) = current.onLongClick(id)
                    override fun onFocused(id: String?) = current.onFocused(id)
                    override fun onTabSelected(id: String) = current.onTabSelected(id)
                }
            }
        },
        // 单独一层: 原生树每次失效只重录这一层
        modifier = modifier.fillMaxWidth().graphicsLayer(),
        update = { view ->
            view.applyStyle(style)
            view.submit(content)
        },
    )
}
