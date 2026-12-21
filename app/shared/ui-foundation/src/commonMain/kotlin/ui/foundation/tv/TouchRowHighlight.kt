/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.launch

/**
 * 触屏上列表行的按下效果, 照 iOS 的列表 (UITableViewCell 选中时的高亮): 按住时整行垫一层灰, 松手后 [FADE_MILLIS] 淡掉; 不画水波纹。
 * 灰色叠在行的底色上, 浅色与深色界面下都看得出 (浅色下变浅灰, 深色下略亮一点)。
 * 用法: `Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = TouchRowHighlight) { … }`。
 */
object TouchRowHighlight : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = HighlightNode(interactionSource)

    override fun hashCode(): Int = -1

    override fun equals(other: Any?): Boolean = other === this

    private class HighlightNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
        private val shown = Animatable(0f)

        override fun onAttach() {
            coroutineScope.launch {
                val presses = mutableSetOf<PressInteraction.Press>()
                source.interactions.collect { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> presses += interaction
                        is PressInteraction.Release -> presses -= interaction.press
                        is PressInteraction.Cancel -> presses -= interaction.press
                    }
                    if (presses.isNotEmpty()) {
                        launch { shown.snapTo(1f) }
                    } else {
                        launch { shown.animateTo(0f, tween(FADE_MILLIS)) }
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            val alpha = shown.value
            if (alpha > 0f) drawRect(HIGHLIGHT.copy(alpha = HIGHLIGHT.alpha * alpha))
        }
    }

    /** 叠上去的那层灰 (同 iOS 浅色下 systemGray4 叠在白底上的深浅) */
    private val HIGHLIGHT = Color(0x40808080)

    private const val FADE_MILLIS = 250
}
