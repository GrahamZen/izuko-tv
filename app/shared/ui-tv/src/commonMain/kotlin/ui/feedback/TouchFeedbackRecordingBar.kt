/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.feedback

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.him188.ani.app.data.repository.feedback.FeedbackRecordRepository
import me.him188.ani.app.domain.feedback.FeedbackTickets
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.widgets.AniFocusActionButton
import me.him188.ani.app.ui.foundation.widgets.aniGlassEdge
import me.him188.ani.app.ui.foundation.widgets.aniGlassPanelColor
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_feedback_discard
import me.him188.ani.app.ui.lang.touch_feedback_recording
import me.him188.ani.app.ui.lang.touch_feedback_stop
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_VERTICAL_PADDING
import me.him188.ani.utils.platform.currentTimeMillis
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.utils.logging.info

/**
 * 现场录制中: 屏幕上方居中浮一条 (录了多久、「结束」「放弃」), 盖在页面上、切页面也在, 只有这一条接触摸, 别处照常操作.
 * 手机上默认在顶上那一行按钮下面 (iPhone 上那一行是系统画的, 压在页面之上, 不让开会盖住这一条); 按住能拖到屏幕里任何地方 (同 iOS 的画中画),
 * 拖到哪记着 ([TouchFeedbackRecordingBarPosition]), 换页面、下一次录制都在那里.
 * 「结束」或录满 [FeedbackTickets.MAX_RECORDING] (按到点那一刻算) 后回到录给的那一条 (见 [TouchFeedback.screenOf]).
 */
@Composable
internal fun TouchFeedbackRecordingBar() {
    val repository = remember { GlobalKoin.get<FeedbackRecordRepository>() }
    val tickets = remember { GlobalKoin.get<FeedbackTickets>() }
    val recordingFlow = remember(repository) { repository.all.map { it.recording }.distinctUntilChanged() }
    val recording by recordingFlow.collectAsState(initial = null)
    val rec = recording ?: return
    val max = FeedbackTickets.MAX_RECORDING.inWholeMilliseconds
    var now by remember { mutableLongStateOf(currentTimeMillis()) }
    LaunchedEffect(rec) {
        while (true) {
            now = currentTimeMillis()
            if (now - rec.since >= max) {
                touchFeedbackLogger.info { "[TouchFeedback] 现场录制到 ${max / 1000} 秒, 自动结束 (给 ${rec.target})" }
                tickets.expireRecording()
                TouchFeedback.open(TouchFeedback.screenOf(rec.target))
                break
            }
            delay(500)
        }
    }
    // 手机上让开顶上那一行按钮 (连同上下留白), 别处离安全区上沿 12
    val top = if (isTouchPhone()) TOUCH_PHONE_HEADER_ITEM + TOUCH_PHONE_HEADER_VERTICAL_PADDING * 2 + 8.dp else 12.dp
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(top = top).padding(horizontal = 12.dp)) {
        val areaWidth = constraints.maxWidth
        val areaHeight = constraints.maxHeight
        var barSize by remember { mutableStateOf(IntSize.Zero) }
        // 拖到的位置 = 默认 (顶上居中) 加记着的偏移, 留在这块地方里面
        fun clamp(offset: Offset): Offset = clampRecordingBarOffset(offset, areaWidth, areaHeight, barSize)
        val offset = clamp(TouchFeedbackRecordingBarPosition.offset)
        TouchFeedbackRecordingPill(
            elapsed = (now - rec.since).coerceAtMost(max),
            max = max,
            onStop = {
                TouchFeedback.scope.launch {
                    touchFeedbackLogger.info { "[TouchFeedback] 现场录制点了结束 (给 ${rec.target}, 录了 ${(currentTimeMillis() - rec.since) / 1000} 秒)" }
                    tickets.stopRecording()
                    TouchFeedback.open(TouchFeedback.screenOf(rec.target))
                }
            },
            onDiscard = {
                TouchFeedback.scope.launch {
                    touchFeedbackLogger.info { "[TouchFeedback] 现场录制点了放弃 (给 ${rec.target})" }
                    tickets.cancelRecording()
                }
            },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .onSizeChanged { barSize = it }
                .offset { IntOffset(offset.x.roundToInt(), offset.y.roundToInt()) }
                .pointerInput(areaWidth, areaHeight) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        TouchFeedbackRecordingBarPosition.offset = clamp(TouchFeedbackRecordingBarPosition.offset + drag)
                    }
                },
        )
    }
}

/**
 * 现场录制条的样子: 录了 [elapsed] 毫秒、最长 [max]. 两个按钮先占够自己的宽度, 文字用剩下的;
 * 窄屏、大字号下一行放不下时, 时间换到「正在记录日志」下面一行.
 */
@Composable
internal fun TouchFeedbackRecordingPill(elapsed: Long, max: Long, onStop: () -> Unit, onDiscard: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = aniGlassPanelColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = aniGlassEdge(),
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.error, CircleShape))
            FlowRow(Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RecordingBarText(stringResource(Lang.touch_feedback_recording))
                RecordingBarText("${feedbackDuration(elapsed)} / ${feedbackDuration(max)}")
            }
            AniFocusActionButton(onClick = onStop) { RecordingBarText(stringResource(Lang.touch_feedback_stop)) }
            AniFocusActionButton(onClick = onDiscard) { RecordingBarText(stringResource(Lang.touch_feedback_discard)) }
        }
    }
}

@Composable
private fun RecordingBarText(text: String) {
    Text(text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
}

/** 现场录制条拖到哪了: 相对默认位置 (顶上居中) 的偏移 (px), 进程里记着 (换页面、下一次录制都在那里). */
internal object TouchFeedbackRecordingBarPosition {
    var offset: Offset by mutableStateOf(Offset.Zero)
}

/**
 * 录制条相对默认位置 (顶上居中) 的偏移 [offset] 夹在 [areaWidth] × [areaHeight] 这块地方里面, 条有 [bar] 那么大.
 * 窗口刚变窄 (转屏、分屏调窄) 时条还是上一次量的宽度, 可能比这块地方宽: 那时左右不能挪, 照居中放.
 */
internal fun clampRecordingBarOffset(offset: Offset, areaWidth: Int, areaHeight: Int, bar: IntSize): Offset {
    val centeredX = ((areaWidth - bar.width) / 2f).coerceAtLeast(0f)
    return Offset(
        offset.x.coerceIn(-centeredX, centeredX),
        offset.y.coerceIn(0f, (areaHeight - bar.height).coerceAtLeast(0).toFloat()),
    )
}
