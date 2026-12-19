/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelContent

/**
 * 确认弹窗的内容: 看着的那一部 [content] 画在原生选项框 ([TvNativeOptionPanelView]) 里, 高照这几部 [pages] 里最高的那部定 ([TvNativeOptionPagesView]:
 * 换部不跳, 不空一大块); 外面包一层 [TvNativeEdgeStepView]: 左右键在一行里到了头再按换作品 ([onStep]: forward = 下一部, held = 按住的连发), 别的按键照选项框的规矩.
 * 样子与内容的交法同选项框的宿主 TvNativeOptionPanel (视图只建一次, 内容走 update, 焦点与滚动位置不丢).
 */
@Composable
internal expect fun TvSubscribeReviewPanel(
    content: TvNativeOptionPanelContent,
    pages: List<TvNativeOptionPanelContent>,
    listener: TvNativeDialogListener,
    onStep: (forward: Boolean, held: Boolean) -> Unit,
    modifier: Modifier = Modifier,
)
