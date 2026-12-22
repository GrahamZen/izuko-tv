/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import me.him188.ani.app.ui.foundation.animation.AniAnimatedVisibility

/**
 * 控制条现在的不透明度 (0 ~ 1), 由 [TabletControlsVisibility] 给. Compose 画的不用管, 它们跟着整层一起淡;
 * 叠在画面上面的系统原生按钮 (隔空播放, 见 [TabletAirPlayButton]) 不受整层透明度影响, 要照这个数自己设.
 */
internal val LocalTabletControlsAlpha = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(1f) }

/** 播放器的控制条整层淡入淡出 */
@Composable
internal fun TabletControlsVisibility(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AniAnimatedVisibility(visible, modifier, enter = fadeIn(FADE_SPEC), exit = fadeOut(FADE_SPEC)) {
        val alpha = transition.animateFloat({ FADE_SPEC }, label = "tabletControlsAlpha") {
            if (it == EnterExitState.Visible) 1f else 0f
        }
        CompositionLocalProvider(LocalTabletControlsAlpha provides alpha, content = content)
    }
}

/** 整层与原生按钮用同一条, 两边才同步 */
private val FADE_SPEC = spring<Float>(stiffness = Spring.StiffnessMediumLow)
