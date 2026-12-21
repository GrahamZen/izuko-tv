/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeEdgeStepView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPagesView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelView
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeDialogStyle

@Composable
internal actual fun TvSubscribeReviewPanel(
    content: TvNativeOptionPanelContent,
    pages: List<TvNativeOptionPanelContent>,
    listener: TvNativeDialogListener,
    onStep: (forward: Boolean, held: Boolean) -> Unit,
    modifier: Modifier,
) {
    val style = rememberTvNativeDialogStyle()
    val currentListener by rememberUpdatedState(listener)
    val currentStep by rememberUpdatedState(onStep)
    AndroidView(
        factory = { context ->
            val pagesView = TvNativeOptionPagesView(context, style)
            pagesView.panel.listener = object : TvNativeDialogListener {
                override fun onClick(id: String) = currentListener.onClick(id)
                override fun onLongClick(id: String) = currentListener.onLongClick(id)
                override fun onFocused(id: String?) = currentListener.onFocused(id)
                override fun onTabSelected(id: String) = currentListener.onTabSelected(id)
                override fun onPage(id: String, index: Int) = currentListener.onPage(id, index)
            }
            TvNativeEdgeStepView(context, pagesView).also { view -> view.onStep = { forward, held -> currentStep(forward, held) } }
        },
        // 单独一层: 原生树每次失效只重录这一层
        modifier = modifier.fillMaxWidth().graphicsLayer(),
        update = { view ->
            val pagesView = view.child as TvNativeOptionPagesView
            pagesView.applyStyle(style)
            pagesView.submit(content, pages)
        },
    )
}
