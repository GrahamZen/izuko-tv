/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import me.him188.ani.app.ui.foundation.dialogs.AniDialog
import me.him188.ani.app.ui.foundation.dialogs.DialogWindowDimAmount
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import kotlin.math.roundToInt
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_sheet_cancel
import org.jetbrains.compose.resources.stringResource

/**
 * 手机上 ([isTouchPhone]) 的面板弹窗 ([AniCenteredPanelDialog] 在手机上画成这个): 底部面板 —— 满宽、贴底、上面两角圆,
 * 顶上一条拖动条; 高随内容, 最高 [PHONE_PANEL_MAX_HEIGHT_FRACTION] 屏高. 面板以上那片压暗的地方点一下关 ([dismissOnClickOutside] 时),
 * 拖动条往下拖过 [PHONE_PANEL_DISMISS_DRAG] 也关. 底边让开系统导航条.
 */
@Composable
internal fun AniPhoneBottomPanel(
    onDismissRequest: () -> Unit,
    title: (@Composable () -> Unit)?,
    background: (@Composable BoxScope.() -> Unit)?,
    dismissOnClickOutside: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dismissPx = with(LocalDensity.current) { PHONE_PANEL_DISMISS_DRAG.toPx() }
    var dragPx by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        // 面板以上那片: 点了关. 与面板是兄弟 (面板盖在上面先接到点按), 点面板里的空白不会穿到这里
        Box(
            Modifier.fillMaxSize().then(
                if (dismissOnClickOutside) Modifier.pointerInput(onDismissRequest) { detectTapGestures { onDismissRequest() } } else Modifier,
            ),
        )
        Surface(
            Modifier
                .windowSizeCap()
                .fillMaxWidth()
                .fillMaxHeightAtMost(PHONE_PANEL_MAX_HEIGHT_FRACTION)
                .offset { IntOffset(0, dragPx.roundToInt()) },
            shape = PHONE_PANEL_SHAPE,
            // 不透明: 贴底的面板压在页面的内容上, 透出来的海报与字会跟面板里的混在一起 (居中面板四周有压暗, 这里只有上面一截)
            color = if (background != null) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
            // 同 CenteredPanel: 带 alpha 的底色查不到 "on" 色, 显式给
            contentColor = if (background != null) Color.White else MaterialTheme.colorScheme.onSurface,
        ) {
            ProvideAniGlassPanelContent {
                Box {
                    if (background != null) {
                        background()
                        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = PHONE_PANEL_SCRIM_ALPHA)))
                    }
                    Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                        // 拖动条: 往下拖跟手, 松开时过了一段就关, 不然弹回去
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(PHONE_PANEL_HANDLE_AREA)
                                .draggable(
                                    rememberDraggableState { delta -> dragPx = (dragPx + delta).coerceAtLeast(0f) },
                                    Orientation.Vertical,
                                    onDragStopped = {
                                        if (dragPx > dismissPx) onDismissRequest()
                                        dragPx = 0f
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(width = 36.dp, height = 4.dp)
                                    .background(LocalContentColor.current.copy(alpha = 0.3f), CircleShape),
                            )
                        }
                        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                            title?.let {
                                ProvideTextStyle(aniPanelTitleStyle) {
                                    Row(Modifier.fillMaxWidth().padding(bottom = CENTERED_PANEL_TITLE_GAP)) { it() }
                                }
                            }
                            content()
                        }
                    }
                }
            }
        }
    }
}

/** 底部面板最高占屏高的比例: 顶上留一截露出下面的页面, 看得出是从底下升起来的面板. */
private const val PHONE_PANEL_MAX_HEIGHT_FRACTION = 0.9f

/** 拖动条往下拖过这么多就关. */
private val PHONE_PANEL_DISMISS_DRAG = 96.dp

/** 拖动条那一行的高 (手指好按). */
private val PHONE_PANEL_HANDLE_AREA = 24.dp

private val PHONE_PANEL_SHAPE = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)

/** 满幅背景图上的遮罩, 同居中面板. */
private const val PHONE_PANEL_SCRIM_ALPHA = 0.45f

/**
 * 手机上 ([isTouchPhone]) 的下拉菜单 ([AniDropdownMenu] 在手机上画成这个): 底部动作列表 —— 从底下升起, 一行一项 ([content] 里的菜单项照用),
 * 下面单独一颗「取消」. 点了一项由调用方收起 (同下拉菜单); 点上面压暗的地方、拖动条往下拖、「取消」都算 [onDismissRequest].
 */
@Composable
internal fun AniPhoneMenuSheet(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!expanded) return
    AniDialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        DialogWindowDimAmount(CENTERED_PANEL_WINDOW_DIM)
        AniPhoneBottomPanel(onDismissRequest, title = null, background = null, dismissOnClickOutside = true) {
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(scroll), content = content)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            TextButton(onClick = onDismissRequest, Modifier.fillMaxWidth().height(48.dp)) {
                Text(stringResource(Lang.touch_phone_sheet_cancel), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
