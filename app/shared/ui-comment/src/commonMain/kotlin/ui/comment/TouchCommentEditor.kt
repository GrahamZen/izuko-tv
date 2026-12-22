/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.comment

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatStrikethrough
import androidx.compose.material.icons.outlined.FormatUnderlined
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.SentimentSatisfied
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.domain.comment.CommentSendResult
import me.him188.ani.app.ui.foundation.widgets.ModalBottomImeAwareSheet
import me.him188.ani.app.ui.foundation.widgets.rememberModalBottomImeAwareSheetState
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.comment_add_emoji
import me.him188.ani.app.ui.lang.comment_bold
import me.him188.ani.app.ui.lang.comment_edit
import me.him188.ani.app.ui.lang.comment_image
import me.him188.ani.app.ui.lang.comment_italic
import me.him188.ani.app.ui.lang.comment_link
import me.him188.ani.app.ui.lang.comment_mask
import me.him188.ani.app.ui.lang.comment_more_editor_actions
import me.him188.ani.app.ui.lang.comment_preview
import me.him188.ani.app.ui.lang.comment_rendering
import me.him188.ani.app.ui.lang.comment_send
import me.him188.ani.app.ui.lang.comment_strikethrough
import me.him188.ani.app.ui.lang.comment_underline
import me.him188.ani.app.ui.lang.episode_comment_web_reply_hint
import me.him188.ani.app.ui.lang.episode_comment_web_write_hint
import me.him188.ani.app.ui.richtext.RichText
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds

/**
 * 触屏上写单集吐槽与回复的面板, 样子同 bilibili: 贴着键盘的一块, 打开就是输入状态 (键盘跟着出来), 点面板外面关掉.
 * 从上到下是输入框 (右上角展开成整页)、一排工具与「发送」、一排表情; 表情按钮把键盘换成整块表情, 两者一样高, 面板不跳.
 *
 * 输入框直接拿焦点, 不套遥控器的那层框 (`TvTextFieldFrame`, 焦点先落在框上, 不出键盘). 电视上不用这个.
 * [state] 的发送与草稿 (同一个目标关掉再开字还在) 见 [CommentEditorState]; 调用方展示前先 [CommentEditorState.startEdit].
 */
@Composable
fun TouchCommentEditorSheet(state: CommentEditorState, onDismiss: () -> Unit, onSendComplete: () -> Unit) {
    val sheet = rememberModalBottomImeAwareSheetState()
    ModalBottomImeAwareSheet(
        state = sheet,
        onDismiss = {
            state.toggleStickerPanelState(false)
            onDismiss()
        },
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        TouchCommentEditor(
            state,
            onSendComplete = {
                sheet.close()
                onSendComplete()
            },
        )
    }
}

@Composable
internal fun TouchCommentEditor(state: CommentEditorState, onSendComplete: () -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val sending by state.sending.collectAsStateWithLifecycle(false)
    val stickers = remember(state.stickers) { commentStickersInOrder(state.stickers) }
    var moreTools by rememberSaveable { mutableStateOf(false) }
    val showKeyboard: () -> Unit = {
        state.toggleStickerPanelState(false)
        focus.requestFocus()
        keyboard?.show()
    }
    // 面板在自己的窗口里: 窗口还没拿到焦点时弹键盘会被系统忽略, 先等它. 从预览回来也接着写
    val window = LocalWindowInfo.current
    LaunchedEffect(state.previewing) {
        if (state.previewing) return@LaunchedEffect
        withTimeoutOrNull(WINDOW_FOCUS_TIMEOUT) { snapshotFlow { window.isWindowFocused }.first { it } }
        showKeyboard()
    }
    val editable = !sending && !state.previewing
    Column(modifier.fillMaxWidth().then(if (state.editExpanded) Modifier.fillMaxHeight().statusBarsPadding() else Modifier)) {
        Row(Modifier.fillMaxWidth().then(if (state.editExpanded) Modifier.weight(1f) else Modifier)) {
            Box(Modifier.weight(1f).padding(start = 16.dp, top = 16.dp, bottom = 8.dp)) {
                if (state.previewing) {
                    LaunchedEffect(Unit) { state.renderPreview() }
                    CommentPreview(state)
                } else {
                    CommentInput(state, enabled = !sending, onPress = { state.toggleStickerPanelState(false) }, Modifier.focusRequester(focus))
                }
            }
            ToolButton(
                if (state.editExpanded) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                description = null,
                Modifier.padding(top = 4.dp, end = 4.dp),
                iconSize = 18.dp,
            ) { state.editExpanded = !state.editExpanded }
        }
        (state.sendResult as? CommentSendResult.Error)?.let {
            Text(
                renderCommentSendError(it),
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            ToolButton(
                if (state.showStickerPanel) Icons.Outlined.Keyboard else Icons.Outlined.SentimentSatisfied,
                stringResource(Lang.comment_add_emoji),
                enabled = editable,
            ) {
                if (state.showStickerPanel) {
                    showKeyboard()
                } else {
                    state.toggleStickerPanelState(true)
                    keyboard?.hide()
                }
            }
            ToolButton(Icons.Outlined.VisibilityOff, stringResource(Lang.comment_mask), enabled = editable) { state.wrapSelectionWith("[mask][/mask]", 6) }
            ToolButton(Icons.Outlined.Image, stringResource(Lang.comment_image), enabled = editable) { state.wrapSelectionWith("[img][/img]", 5) }
            ToolButton(Icons.Outlined.AddCircleOutline, stringResource(Lang.comment_more_editor_actions)) { moreTools = !moreTools }
            Spacer(Modifier.weight(1f))
            SendButton(enabled = !sending && state.currentSendTarget != null && state.content.text.isNotBlank(), sending = sending) {
                state.toggleStickerPanelState(false)
                keyboard?.hide()
                scope.launch {
                    if (state.send()) onSendComplete() else if (state.sendResult is CommentSendResult.Error) showKeyboard()
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        if (moreTools) {
            FormatRow(
                state,
                enabled = editable,
                onPreview = {
                    state.toggleStickerPanelState(false)
                    keyboard?.hide()
                    state.togglePreview()
                },
            )
        }
        val stickerRow = @Composable {
            LazyRow(Modifier.fillMaxWidth().height(EXTRA_ROW_HEIGHT), contentPadding = PaddingValues(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                items(stickers, key = { it.id }) { StickerCell(it, enabled = editable) { state.insertSticker(it) } }
            }
        }
        KeyboardArea(stickers = state.showStickerPanel, row = stickerRow.takeIf { !moreTools }) { barHeight ->
            LazyVerticalGrid(
                GridCells.Adaptive(STICKER_CELL),
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 8.dp + barHeight),
            ) {
                items(stickers, key = { it.id }) { StickerCell(it, enabled = editable) { state.insertSticker(it) } }
            }
        }
    }
}

/** 输入框: 没写字时是提示 (写评论 / 回复谁, 见 [CommentEditorState.inputHint]); 收着时最多 [INPUT_MAX_LINES] 行, 展开后占满. [onPress] 是点了输入框 (键盘由它自己叫回来). */
@Composable
private fun CommentInput(state: CommentEditorState, enabled: Boolean, onPress: () -> Unit, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.bodyLarge
    val expanded = state.editExpanded
    val interactions = remember { MutableInteractionSource() }
    val currentOnPress by rememberUpdatedState(onPress)
    LaunchedEffect(interactions) {
        interactions.interactions.collect { if (it is PressInteraction.Press) currentOnPress() }
    }
    BasicTextField(
        value = state.content,
        onValueChange = { state.setContent(it) },
        modifier = modifier.fillMaxWidth().then(if (expanded) Modifier.fillMaxHeight() else Modifier.heightIn(min = INPUT_MIN_HEIGHT)),
        enabled = enabled,
        textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        maxLines = if (expanded) Int.MAX_VALUE else INPUT_MAX_LINES,
        interactionSource = interactions,
        decorationBox = { input ->
            Box {
                if (state.content.text.isEmpty()) {
                    Text(
                        state.inputHint?.let { stringResource(Lang.episode_comment_web_reply_hint, it) } ?: stringResource(Lang.episode_comment_web_write_hint),
                        color = MaterialTheme.colorScheme.outline,
                        style = style,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                input()
            }
        },
    )
}

/** 预览占着输入框的位置 (高矮也同它), 底色就是面板的: 看着是同一段字换成发出去的样子. 长了上下滚. */
@Composable
private fun CommentPreview(state: CommentEditorState) {
    val height = if (state.editExpanded) Modifier.fillMaxHeight() else Modifier.heightIn(INPUT_MIN_HEIGHT, PREVIEW_MAX_HEIGHT)
    Box(Modifier.fillMaxWidth().then(height).verticalScroll(rememberScrollState())) {
        state.previewContent?.let { RichText(it.elements) }
            ?: Text(stringResource(Lang.comment_rendering), color = MaterialTheme.colorScheme.outline)
    }
}

/** 「更多」开着时换下那一排表情的: 文字格式与预览 (预览着时按钮写「编辑」, 点了回来接着写). */
@Composable
private fun FormatRow(state: CommentEditorState, enabled: Boolean, onPreview: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(EXTRA_ROW_HEIGHT).padding(start = 6.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolButton(Icons.Outlined.FormatBold, stringResource(Lang.comment_bold), enabled = enabled) { state.wrapSelectionWith("[b][/b]", 3) }
        ToolButton(Icons.Outlined.FormatItalic, stringResource(Lang.comment_italic), enabled = enabled) { state.wrapSelectionWith("[i][/i]", 3) }
        ToolButton(Icons.Outlined.FormatUnderlined, stringResource(Lang.comment_underline), enabled = enabled) { state.wrapSelectionWith("[u][/u]", 3) }
        ToolButton(Icons.Outlined.FormatStrikethrough, stringResource(Lang.comment_strikethrough), enabled = enabled) { state.wrapSelectionWith("[s][/s]", 3) }
        ToolButton(Icons.Outlined.Link, stringResource(Lang.comment_link), enabled = enabled) { state.wrapSelectionWith("[url=][/url]", 5) }
        Spacer(Modifier.weight(1f))
        TextButton(onPreview, Modifier.focusProperties { canFocus = false }) {
            Text(stringResource(if (state.previewing) Lang.comment_edit else Lang.comment_preview))
        }
    }
}

/** 工具按钮. 不接焦点: 点它时焦点留在输入框里, 键盘不收. */
@Composable
private fun ToolButton(
    icon: ImageVector,
    description: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconSize: Dp = 24.dp,
    onClick: () -> Unit,
) {
    IconButton(
        onClick,
        modifier.size(TOOL_SIZE).focusProperties { canFocus = false },
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
    ) {
        Icon(icon, description, Modifier.size(iconSize))
    }
}

@Composable
private fun SendButton(enabled: Boolean, sending: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Button(
        onClick,
        Modifier.height(36.dp).focusProperties { canFocus = false },
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(disabledContainerColor = scheme.primary.copy(alpha = 0.35f), disabledContentColor = scheme.onSurface.copy(alpha = 0.6f)),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) {
        if (sending) CircularProgressIndicator(Modifier.size(18.dp), color = scheme.onSurface, strokeWidth = 2.dp) else Text(stringResource(Lang.comment_send))
    }
}

@Composable
private fun StickerCell(sticker: EditCommentSticker, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(STICKER_CELL)
            .clip(CircleShape)
            .focusProperties { canFocus = false }
            .clickable(enabled = enabled, onClickLabel = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = stickerCode(sticker) },
        contentAlignment = Alignment.Center,
    ) {
        sticker.drawableRes?.let { Image(painterResource(it), contentDescription = null, Modifier.size(28.dp)) }
    }
}

/**
 * 面板最底下让给键盘的那一块: 平时跟着键盘的高度 (没有键盘时让出系统导航栏), 上面还有一排 [row] (可以没有).
 * 表情面板 ([stickers]) 开着时, 键盘连同那一排的地方画 [content] (参数是底下系统导航栏的高度); 换回键盘时等键盘升到位再撤, 上面的输入框不动.
 */
@Composable
private fun KeyboardArea(stickers: Boolean, row: (@Composable () -> Unit)?, content: @Composable (barHeight: Dp) -> Unit) {
    val density = LocalDensity.current
    val ime = WindowInsets.ime.getBottom(density)
    val bar = WindowInsets.navigationBars.getBottom(density)
    var keyboardHeight by rememberSaveable { mutableIntStateOf(0) }
    val currentIme by rememberUpdatedState(ime)
    LaunchedEffect(Unit) { snapshotFlow { currentIme }.collect { if (it > keyboardHeight) keyboardHeight = it } }
    var held by remember { mutableStateOf(stickers) }
    LaunchedEffect(stickers) {
        if (!stickers && held) withTimeoutOrNull(KEYBOARD_RETURN_TIMEOUT) { snapshotFlow { currentIme }.first { it > 0 && it >= keyboardHeight } }
        held = stickers
    }
    val shown = stickers || held
    val panelHeight = if (shown) maxOf(keyboardHeight, with(density) { STICKER_PANEL_MIN_HEIGHT.roundToPx() } + bar) else 0
    if (!shown) row?.invoke()
    val rowHeight = if (shown && row != null) EXTRA_ROW_HEIGHT else 0.dp
    Box(Modifier.fillMaxWidth().height(with(density) { maxOf(ime, bar, panelHeight).toDp() } + rowHeight)) {
        if (shown) content(with(density) { bar.toDp() })
    }
}

private fun CommentEditorState.insertSticker(sticker: EditCommentSticker) {
    val code = stickerCode(sticker)
    insertTextAt(code, code.length)
}

/** Bangumi 的表情代码 */
private fun stickerCode(sticker: EditCommentSticker): String = "(bgm${sticker.id})"

/** 表情的先后: 常用的小电视 (编号 [FIRST_TV_STICKER] 起) 在前, 最早那 23 个颜文字在后. */
internal fun commentStickersInOrder(stickers: List<EditCommentSticker>): List<EditCommentSticker> = stickers.sortedBy { it.id < FIRST_TV_STICKER }

private const val FIRST_TV_STICKER = 24
private const val INPUT_MAX_LINES = 6
private val INPUT_MIN_HEIGHT = 64.dp
private val PREVIEW_MAX_HEIGHT = 240.dp
private val TOOL_SIZE = 44.dp
private val EXTRA_ROW_HEIGHT = 52.dp
private val STICKER_CELL = 48.dp
private val STICKER_PANEL_MIN_HEIGHT = 240.dp
private val WINDOW_FOCUS_TIMEOUT = 500.milliseconds
private val KEYBOARD_RETURN_TIMEOUT = 600.milliseconds
