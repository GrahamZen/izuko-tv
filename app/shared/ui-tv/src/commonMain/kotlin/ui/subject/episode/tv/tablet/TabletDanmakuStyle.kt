/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import me.him188.ani.app.ui.danmaku.DanmakuSendStyle
import me.him188.ani.app.ui.danmaku.DanmakuStyleButton
import me.him188.ani.app.ui.danmaku.DanmakuStylePanel
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.danmaku_send_style
import org.jetbrains.compose.resources.stringResource

/**
 * 触屏发弹幕时选颜色与位置: 输入框最前面的按钮 (画着选中的位置与颜色), 点了开一层面板 (竖着的手机从屏底升起, 其余在中间)。
 * 面板放在弹窗里而不是浮在输入框上方: 横着的手机弹着键盘时, 输入框上面剩的高度放不下它。选了当场生效, 面板留着接着调。
 *
 * 面板开着时键盘要收起、关掉时弹回来, 由 [TabletDanmakuKeyboardEffect] 照同一个 [open] 做。
 */
@Composable
internal fun TabletDanmakuStylePicker(
    style: DanmakuSendStyle,
    onStyleChange: (DanmakuSendStyle) -> Unit,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    // 按钮上的弹幕条用选中的颜色画 (默认白): 字是深色的那种输入框 (浅色主题的页面上) 底色也浅, 给按钮垫一块深底才看得见
    val onLight = contentColor.luminance() < 0.5f
    CompositionLocalProvider(LocalContentColor provides if (onLight) Color.White else contentColor) {
        DanmakuStyleButton(
            style,
            onClick = { onOpenChange(true) },
            modifier.then(if (onLight) Modifier.background(LIGHT_INPUT_BUTTON_BACKGROUND, CircleShape) else Modifier),
        )
    }
    if (open) {
        AniCenteredPanelDialog(
            onDismissRequest = { onOpenChange(false) },
            title = { Text(stringResource(Lang.danmaku_send_style)) },
            heightFraction = 0.92f,
            maxWidth = STYLE_PANEL_WIDTH + 56.dp,
        ) {
            Box(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                DanmakuStylePanel(style, onStyleChange, Modifier.width(STYLE_PANEL_WIDTH))
            }
        }
    }
}

/**
 * 发弹幕输入框的键盘: 展开时聚焦并弹出, 键盘被收起 (多半是输入法自己吃了返回键) 就 [onCollapse] 收回胶囊。
 * 样式面板开着时 ([styleOpen]) 键盘是让给面板的, 不算收起; 面板关掉后回到输入框、键盘弹回来。
 */
@Composable
internal fun TabletDanmakuKeyboardEffect(
    styleOpen: Boolean,
    imeVisible: State<Boolean>,
    focusRequester: FocusRequester,
    onCollapse: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val window = LocalWindowInfo.current
    val collapse by rememberUpdatedState(onCollapse)
    LaunchedEffect(styleOpen) {
        if (styleOpen) {
            keyboard?.hide()
            return@LaunchedEffect
        }
        // 样式面板的窗口刚关掉时焦点还没回到这一层, 这时弹键盘会被系统忽略
        window.awaitFocus()
        focusRequester.requestFocus()
        keyboard?.show()
        snapshotFlow { imeVisible.value }.first { it }
        snapshotFlow { imeVisible.value }.first { !it }
        collapse()
    }
}

/** 面板的宽: 三块位置缩略屏 (84dp) 加两个间距 (8dp), 下面的颜色格子按同样的宽排, 两边对齐。 */
private val STYLE_PANEL_WIDTH = 268.dp

/** 浅色输入框里那个按钮的深底。 */
private val LIGHT_INPUT_BUTTON_BACKGROUND = Color(0xFF3A3A3C)
