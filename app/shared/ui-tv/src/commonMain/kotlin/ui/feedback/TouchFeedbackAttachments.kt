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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.ImageFormat
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.compressImage
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.models.feedback.FeedbackDraft
import me.him188.ani.app.data.models.feedback.FeedbackRecording
import me.him188.ani.app.data.models.feedback.FeedbackWindow
import me.him188.ani.app.domain.feedback.FeedbackTickets
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.theme.AppleSystemColor
import me.him188.ani.app.ui.foundation.widgets.aniPanelItemColor
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_feedback_attach
import me.him188.ani.app.ui.lang.touch_feedback_attach_photo
import me.him188.ani.app.ui.lang.touch_feedback_attach_record
import me.him188.ani.app.ui.lang.touch_feedback_attach_record_description
import me.him188.ani.app.ui.lang.touch_feedback_attach_report
import me.him188.ani.app.ui.lang.touch_feedback_err_another_recording
import me.him188.ani.app.ui.lang.touch_feedback_err_photo_count
import me.him188.ani.app.ui.lang.touch_feedback_err_photo_large
import me.him188.ani.app.ui.lang.touch_feedback_err_photo_open
import me.him188.ani.app.ui.lang.touch_feedback_log_lead
import me.him188.ani.app.ui.lang.touch_feedback_log_only
import me.him188.ani.app.ui.lang.touch_feedback_photo_item
import me.him188.ani.app.ui.lang.touch_feedback_record_again
import me.him188.ani.app.ui.lang.touch_feedback_recorded
import me.him188.ani.app.ui.lang.touch_feedback_recording
import me.him188.ani.app.ui.lang.touch_feedback_remove
import me.him188.ani.app.ui.lang.touch_feedback_report_health
import me.him188.ani.app.ui.lang.touch_feedback_report_recording
import me.him188.ani.app.ui.lang.touch_feedback_stop
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.platform.currentTimeMillis
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.warn

/** 「性能报告」里列出的报告最多几份 (新的在前, 同 Web 控制台). */
private const val LISTED_REPORTS = 12

/** [locked] 时整块淡一档, 点了不算: 在最先的一轮把按下都吃掉, 里面的行收不到点击 */
private fun Modifier.lockedWhile(locked: Boolean): Modifier =
    if (!locked) {
        this
    } else {
        alpha(0.38f).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }

/** 日志往前多截几分钟的几档 (同 Web 控制台). */
private val LOG_LEADS = listOf(0, 1, 3, 5).filter { it <= FeedbackTickets.MAX_LOG_LEAD_MINUTES }

/**
 * 一条反馈 (新工单, 或给一张单的补充; 草稿 [target]) 的附件, 照 iOS 的表单画: 小标题「附上」, 下面一组圆角的行 ——
 *
 * - 现场录制: 没录过时写最长几分钟、怎么录, 点了开始 (弹窗关掉, 去别的页面复现, 点录制条的「结束」回来, 见 [TouchFeedbackRecordingBar]);
 *   正在给这一条录时写录了多久 + 「结束」; 录好了写多长, 右边「重新录」与去掉, 下面几行选日志截多少 (选中的打勾);
 * - 照片: 点了从相册选 (至多 [FeedbackTickets.MAX_PHOTOS] 张), 附上的每张一行、能去掉;
 * - 性能报告 (安卓上已有报告时才有): 点了展开列出最近几份, 点一份附上 / 去掉 (打勾的是附上的); 收着时附上的每份一行、能去掉.
 *
 * 发送期间 ([enabled] 为 false) 整块淡一档、点了不算: 发的是点下去那一刻的附件, 发成了整份草稿清掉, 期间附上的会丢、去掉的连文件也删了.
 */
@Composable
internal fun TouchFeedbackAttachments(
    target: Int,
    draft: FeedbackDraft,
    recording: FeedbackRecording?,
    tickets: FeedbackTickets,
    onNote: (FeedbackNote?) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scope = rememberCoroutineScope()
    val reports by produceState(emptyList<FeedbackPerfReport>()) {
        value = withContext(Dispatchers.IO_) { FeedbackPlatform.perfReports(LISTED_REPORTS) }
    }
    var showReports by remember { mutableStateOf(false) }
    val photoPicker = rememberFilePickerLauncher(type = FileKitType.Image) { file ->
        if (file != null) scope.launch { onNote(attachPhoto(file, target, tickets)) }
    }
    val tooManyPhotos = stringResource(Lang.touch_feedback_err_photo_count, FeedbackTickets.MAX_PHOTOS)
    val anotherRecording = stringResource(Lang.touch_feedback_err_another_recording)
    val startRecording: () -> Unit = {
        scope.launch {
            // 弹窗关掉, 去别的页面复现; 录制条在屏幕上方
            val started = tickets.startRecording(target)
            touchFeedbackLogger.info { "[TouchFeedback] 开始现场录制 (给 $target): ${if (started) "开始" else "已有别的录制"}" }
            if (started) TouchFeedback.close() else onNote(FeedbackNote(anotherRecording, error = true))
        }
    }
    Column(modifier.lockedWhile(!enabled)) {
        Text(
            stringResource(Lang.touch_feedback_attach),
            Modifier.padding(start = 16.dp, bottom = 6.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FeedbackFormGroup {
            // 现场录制
            val recorded = draft.recorded
            when {
                recording?.target == target -> RecordingNowRow(recording, tickets)
                recorded != null -> RecordedRows(target, recorded, draft.logLeadMinutes, tickets, onRecordAgain = startRecording)
                else -> FeedbackFormRow(
                    icon = Icons.Rounded.FiberManualRecord,
                    tint = FEEDBACK_RECORD_TINT,
                    title = stringResource(Lang.touch_feedback_attach_record),
                    subtitle = stringResource(Lang.touch_feedback_attach_record_description, FeedbackTickets.MAX_RECORDING.inWholeMinutes.toInt()),
                    onClick = startRecording,
                )
            }
            FeedbackFormDivider()
            // 照片
            FeedbackFormRow(
                icon = Icons.Rounded.Image,
                tint = FEEDBACK_PHOTO_TINT,
                title = stringResource(Lang.touch_feedback_attach_photo),
                onClick = {
                    if (draft.photos.size >= FeedbackTickets.MAX_PHOTOS) onNote(FeedbackNote(tooManyPhotos, error = true)) else photoPicker.launch()
                },
            )
            draft.photos.forEachIndexed { i, photo ->
                FeedbackFormDivider()
                FeedbackAttachedRow(stringResource(Lang.touch_feedback_photo_item, i + 1, feedbackSize(photo.size))) {
                    scope.launch {
                        tickets.removePhoto(target, photo.id)
                        FeedbackPhotoStore.delete(photo.id)
                    }
                }
            }
            // 性能报告
            if (reports.isNotEmpty()) {
                FeedbackFormDivider()
                FeedbackFormRow(
                    icon = Icons.Rounded.Speed,
                    tint = FEEDBACK_REPORT_TINT,
                    title = stringResource(Lang.touch_feedback_attach_report),
                    expanded = showReports,
                    onClick = { showReports = !showReports },
                )
                if (showReports) {
                    for (r in reports) {
                        val attached = r.id in draft.perfReports
                        FeedbackFormDivider()
                        FeedbackPickRow(reportLabel(r), checked = attached) { scope.launch { tickets.attachPerf(target, r.id, !attached) } }
                    }
                } else {
                    // 这里只画标签: 先用列表里读过的摘要; 不在列表里的 (更早的报告) 才去读整份, 在后台读
                    val older by produceState(emptyMap<String, FeedbackPerfReport>(), draft.perfReports, reports) {
                        val missing = draft.perfReports.filter { id -> reports.none { it.id == id } }
                        if (missing.isNotEmpty()) {
                            value = withContext(Dispatchers.IO_) { missing.mapNotNull(FeedbackPlatform::perfReport).associateBy { it.id } }
                        }
                    }
                    val attached = draft.perfReports.mapNotNull { id -> reports.firstOrNull { it.id == id } ?: older[id] }
                    for (report in attached) {
                        FeedbackFormDivider()
                        FeedbackAttachedRow(reportLabel(report)) { scope.launch { tickets.attachPerf(target, report.id, false) } }
                    }
                }
            }
        }
    }
}

/** 弹窗是在给这一条录的时候打开的: 红点 + 录了多久 + 「结束」(同录制条). */
@Composable
private fun RecordingNowRow(recording: FeedbackRecording, tickets: FeedbackTickets) {
    val scope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(currentTimeMillis()) }
    LaunchedEffect(recording) {
        while (true) {
            now = currentTimeMillis()
            delay(1000)
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = FEEDBACK_FORM_ROW_HEIGHT).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(FEEDBACK_RECORD_TINT, CircleShape))
        Text(
            stringResource(
                Lang.touch_feedback_recording,
                feedbackDuration(now - recording.since), feedbackDuration(FeedbackTickets.MAX_RECORDING.inWholeMilliseconds),
            ),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
        )
        Button(onClick = { scope.launch { tickets.stopRecording() } }, shape = CircleShape) {
            Text(stringResource(Lang.touch_feedback_stop), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** 录好的那段: 多长、右边「重新录」与去掉; 下面几行选日志截多少 (只要录制期间 / 往前多截几分钟, 选中的打勾). */
@Composable
private fun RecordedRows(target: Int, window: FeedbackWindow, lead: Int, tickets: FeedbackTickets, onRecordAgain: () -> Unit) {
    val scope = rememberCoroutineScope()
    Row(
        Modifier.fillMaxWidth().heightIn(min = FEEDBACK_FORM_ROW_HEIGHT).padding(start = 16.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedbackFormIcon(Icons.Rounded.FiberManualRecord, FEEDBACK_RECORD_TINT)
        Text(
            stringResource(Lang.touch_feedback_recorded, feedbackDuration(window.to - window.from)),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = onRecordAgain) { Text(stringResource(Lang.touch_feedback_record_again)) }
        IconButton(onClick = { scope.launch { tickets.removeRecorded(target) } }) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(Lang.touch_feedback_remove), Modifier.size(18.dp))
        }
    }
    // 日志截多少: 几档各一行, 选中的打勾 (同 iOS 的单选列表)
    for (minutes in LOG_LEADS) {
        FeedbackFormDivider()
        FeedbackPickRow(
            if (minutes == 0) stringResource(Lang.touch_feedback_log_only) else stringResource(Lang.touch_feedback_log_lead, minutes),
            checked = lead == minutes,
        ) { scope.launch { tickets.setLogLead(target, minutes) } }
    }
}

/** 表单里的一组 (同 iOS「设置」的圆角分组): 圆角浅底, 里面一行一行 (行之间 [FeedbackFormDivider]). */
@Composable
internal fun FeedbackFormGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(FEEDBACK_FORM_GROUP_SHAPE)
            .background(aniPanelItemColor(MaterialTheme.colorScheme.surfaceContainerHigh)),
        content = content,
    )
}

/** 组里两行之间的细线, 从字那一栏起 (同 iOS 的分组列表). */
@Composable
internal fun FeedbackFormDivider(start: Dp = FEEDBACK_FORM_TEXT_START) {
    HorizontalDivider(Modifier.padding(start = start), thickness = 0.5.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
}

/** 一行: 左边彩色方块里的白色图标, 标题与 (有的话) 下面一行说明, 右边 ›; [expanded] 非 null 时右边的箭头朝下 / 朝右表示展开没有. */
@Composable
private fun FeedbackFormRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    expanded: Boolean? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = FEEDBACK_FORM_ROW_HEIGHT)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedbackFormIcon(icon, tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            Modifier.size(20.dp).rotate(if (expanded == true) 90f else 0f),
            tint = MaterialTheme.colorScheme.outline,
        )
    }
}

/** 附上的一项: 缩进到字那一栏, 字 + 去掉. */
@Composable
private fun FeedbackAttachedRow(text: String, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = FEEDBACK_FORM_TEXT_START, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = onRemove) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(Lang.touch_feedback_remove), Modifier.size(18.dp))
        }
    }
}

/** 展开的列表里挑的一项: 缩进到字那一栏, 字 + 附上了的打勾; 点了换. */
@Composable
private fun FeedbackPickRow(text: String, checked: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Checkbox, onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(start = FEEDBACK_FORM_TEXT_START, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (checked) Icon(Icons.Rounded.Check, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

/** 行左边的彩色圆角方块 (同 iOS「设置」), 白色图标. */
@Composable
private fun FeedbackFormIcon(icon: ImageVector, tint: Color) {
    Box(Modifier.size(30.dp).background(tint, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, Modifier.size(17.dp), tint = Color.White)
    }
}

@Composable
private fun reportLabel(r: FeedbackPerfReport): String =
    if (r.health) stringResource(Lang.touch_feedback_report_health, r.time) else stringResource(Lang.touch_feedback_report_recording, r.seconds, r.time)

/** 表单分组的圆角 */
private val FEEDBACK_FORM_GROUP_SHAPE = RoundedCornerShape(22.dp)

/** 表单一行最矮多高 */
private val FEEDBACK_FORM_ROW_HEIGHT = 52.dp

/** 字那一栏离行左边多远 (左留白 16 + 方块 30 + 间距 12): 附上的项与细线从这里起 */
private val FEEDBACK_FORM_TEXT_START = 58.dp

/** 几个方块的颜色 (同 iOS 的系统色): 录制红、照片蓝、报告灰 */
private val FEEDBACK_RECORD_TINT = AppleSystemColor.Red.light
private val FEEDBACK_PHOTO_TINT = AppleSystemColor.Blue.light
private val FEEDBACK_REPORT_TINT = Color(0xFF8E8E93)

/**
 * 从相册选的一张照片附到 [target]: 同 Web 控制台, 压成长边 2048 的 JPEG, 还超过 [FeedbackPhotoStore.MAX_BYTES] 再压一次 (1600 / 0.7),
 * 还超就不附. 附上了回 null, 否则回给用户看的原因.
 */
private suspend fun attachPhoto(file: PlatformFile, target: Int, tickets: FeedbackTickets): FeedbackNote? = withContext(Dispatchers.IO_) {
    val first = runCatching {
        FileKit.compressImage(file, imageFormat = ImageFormat.JPEG, quality = 85, maxWidth = 2048, maxHeight = 2048)
    }.onFailure { e -> touchFeedbackLogger.warn(e) { "[TouchFeedback] 照片解不开 (给 $target)" } }
        .getOrNull() ?: return@withContext FeedbackNote(getStringOffMain(Lang.touch_feedback_err_photo_open), error = true)
    val bytes = if (first.size <= FeedbackPhotoStore.MAX_BYTES) first else runCatching {
        FileKit.compressImage(first, imageFormat = ImageFormat.JPEG, quality = 70, maxWidth = 1600, maxHeight = 1600)
    }.getOrDefault(first)
    touchFeedbackLogger.info { "[TouchFeedback] 照片 (给 $target): 压成 ${first.size} 字节${if (bytes !== first) ", 再压 ${bytes.size}" else ""}" }
    if (bytes.size > FeedbackPhotoStore.MAX_BYTES) {
        return@withContext FeedbackNote(
            getStringOffMain(Lang.touch_feedback_err_photo_large, feedbackSize(bytes.size.toLong()), feedbackSize(FeedbackPhotoStore.MAX_BYTES.toLong())),
            error = true,
        )
    }
    val photo = FeedbackPhotoStore.save(bytes) ?: return@withContext FeedbackNote(getStringOffMain(Lang.touch_feedback_err_photo_open), error = true)
    if (!tickets.addPhoto(target, photo)) {
        touchFeedbackLogger.info { "[TouchFeedback] 照片已满 ${FeedbackTickets.MAX_PHOTOS} 张, 没附上" }
        FeedbackPhotoStore.delete(photo.id)
        return@withContext FeedbackNote(getStringOffMain(Lang.touch_feedback_err_photo_count, FeedbackTickets.MAX_PHOTOS), error = true)
    }
    null
}
