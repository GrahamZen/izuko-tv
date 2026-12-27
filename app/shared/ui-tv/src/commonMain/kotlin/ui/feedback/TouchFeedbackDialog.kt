/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.feedback.FeedbackKind
import me.him188.ani.app.data.models.feedback.FeedbackRecord
import me.him188.ani.app.data.models.feedback.FeedbackRecords
import me.him188.ani.app.data.models.feedback.FeedbackState
import me.him188.ani.app.data.repository.feedback.FeedbackRecordRepository
import me.him188.ani.app.domain.feedback.FeedbackTickets
import me.him188.ani.app.domain.feedback.FeedbackTickets.SubmitResult
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.AniSelectionContainer
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.AniOutlinedTextField
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.AniFocusActionButton
import me.him188.ani.app.ui.foundation.widgets.AniFocusIconButton
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.foundation.widgets.aniGlassItemColor
import me.him188.ani.app.ui.foundation.widgets.aniPanelSubtitleStyle
import me.him188.ani.app.ui.foundation.widgets.aniPanelTitleStyle
import me.him188.ani.app.ui.foundation.widgets.aniVerticalScrollFade
import me.him188.ani.app.ui.foundation.widgets.platformBackIcon
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.notice.feedbackPlainText
import me.him188.ani.app.ui.lang.touch_feedback_apk_busy
import me.him188.ani.app.ui.lang.touch_feedback_apk_install
import me.him188.ani.app.ui.lang.touch_feedback_apk_permission
import me.him188.ani.app.ui.lang.touch_feedback_apk_unsupported
import me.him188.ani.app.ui.lang.touch_feedback_attachments
import me.him188.ani.app.ui.lang.touch_feedback_back
import me.him188.ani.app.ui.lang.touch_feedback_cancel
import me.him188.ani.app.ui.lang.touch_feedback_closed
import me.him188.ani.app.ui.lang.touch_feedback_delete
import me.him188.ani.app.ui.lang.touch_feedback_delete_confirm
import me.him188.ani.app.ui.lang.touch_feedback_description
import me.him188.ani.app.ui.lang.touch_feedback_description_hint
import me.him188.ani.app.ui.lang.touch_feedback_err_description_short
import me.him188.ani.app.ui.lang.touch_feedback_err_summary_long
import me.him188.ani.app.ui.lang.touch_feedback_err_summary_short
import me.him188.ani.app.ui.lang.touch_feedback_err_text_long
import me.him188.ani.app.ui.lang.touch_feedback_new
import me.him188.ani.app.ui.lang.touch_feedback_not_ready
import me.him188.ani.app.ui.lang.touch_feedback_pending
import me.him188.ani.app.ui.lang.touch_feedback_replied
import me.him188.ani.app.ui.lang.touch_feedback_reply_hint
import me.him188.ani.app.ui.lang.touch_feedback_retrying
import me.him188.ani.app.ui.lang.touch_feedback_send
import me.him188.ani.app.ui.lang.touch_feedback_submit
import me.him188.ani.app.ui.lang.touch_feedback_submitted
import me.him188.ani.app.ui.lang.touch_feedback_summary
import me.him188.ani.app.ui.lang.touch_feedback_summary_hint
import me.him188.ani.app.ui.lang.touch_feedback_test_builds
import me.him188.ani.app.ui.lang.touch_feedback_upload_again
import me.him188.ani.app.ui.lang.touch_feedback_uploading
import me.him188.ani.app.ui.lang.tv_settings_feedback_from_maintainer
import me.him188.ani.app.ui.lang.tv_settings_feedback_from_me
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.seconds
import me.him188.ani.utils.logging.info

/** 弹窗宽: 屏宽的这一份, 不超过 [PANEL_MAX_WIDTH] (会话一行字太长不好读). */
private const val PANEL_WIDTH_FRACTION = 0.62f
private val PANEL_MAX_WIDTH = 680.dp

/** 输入停下多久存一次草稿里的文字. */
private const val DRAFT_SAVE_DELAY = 800L

/**
 * 应用内的反馈弹窗 (触屏端, 见 [TouchFeedback]): 玻璃面板里三屏 ——「我的反馈」列表、写反馈、一条反馈的会话 (故障工单可以接着补充).
 * 写反馈与补充的逻辑都在 [FeedbackTickets] (同 Web 控制台), 附件的字节来自 [FeedbackSources]. 点面板外面关掉, 写到一半的文字留在草稿里.
 */
@Composable
internal fun TouchFeedbackDialog(screen: TouchFeedback.Screen) {
    val tickets = remember { GlobalKoin.get<FeedbackTickets>() }
    val repository = remember { GlobalKoin.get<FeedbackRecordRepository>() }
    val all by repository.all.collectAsState(initial = null)
    // 提示跟着它是哪一屏的: 换了一屏就不显示上一屏的 (提交成功后进会话, 提示带到会话那一屏)
    var note by remember { mutableStateOf<Pair<TouchFeedback.Screen, FeedbackNote>?>(null) }
    fun post(on: TouchFeedback.Screen, value: FeedbackNote?) {
        note = value?.let { on to it }
    }
    LaunchedEffect(Unit) {
        tickets.expireRecording()
        FeedbackSources.tidy(tickets) { repository.current() }
    }
    AniCenteredPanelDialog(
        onDismissRequest = TouchFeedback::close,
        widthFraction = PANEL_WIDTH_FRACTION,
        maxWidth = PANEL_MAX_WIDTH,
    ) {
        val records = all ?: return@AniCenteredPanelDialog
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val onNote: (FeedbackNote?) -> Unit = { post(screen, it) }
            when (screen) {
                TouchFeedback.Screen.New -> FeedbackNew(records, tickets, onNote, onSubmitted = { issue, text ->
                    val target = TouchFeedback.Screen.Conversation(FeedbackKind.TICKET, issue)
                    TouchFeedback.open(target)
                    post(target, FeedbackNote(text))
                })

                is TouchFeedback.Screen.Conversation -> FeedbackConversation(
                    records.touchTicketFor(screen),
                    records, tickets, onNote,
                )
            }
            note?.takeIf { it.first == screen }?.second?.let { n ->
                Text(
                    n.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (n.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 一屏的标题行: 返回 (回通知中心「我的反馈」) + 标题 / 副标题 + 右边的按钮. */
@Composable
private fun FeedbackHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        AniFocusIconButton(onClick = onBack) {
            Icon(platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack), contentDescription = stringResource(Lang.touch_feedback_back))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = aniPanelTitleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle, style = aniPanelSubtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

// ------------------------------------------------------------------ 写反馈

/**
 * 写新反馈, 照 iOS 的表单: 顶上「取消 · 写反馈 · 提交」([FeedbackFormHeader]; 取消关掉表单回「我的反馈」, 草稿留着), 问题与描述一组 (占位字写怎么填),
 * 下面附件 ([TouchFeedbackAttachments]; 必须带现场录制, 见 [FeedbackTickets.submit]). 写到一半的文字存在草稿里.
 */
@Composable
private fun ColumnScope.FeedbackNew(
    records: FeedbackRecords,
    tickets: FeedbackTickets,
    onNote: (FeedbackNote?) -> Unit,
    onSubmitted: (issue: Int, message: String) -> Unit,
) {
    val draft = records.draft(FeedbackTickets.NEW)
    val summary = rememberDraftText(tickets, FeedbackTickets.NEW, "summary", draft.texts["summary"])
    val description = rememberDraftText(tickets, FeedbackTickets.NEW, "description", draft.texts["description"])
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    // 提交交给 tickets 在后台做 (这一页关了照样做完, 见 submitInBackground), 这里只等结果; 等的时候字与附件都不能改
    suspend fun await(submission: Deferred<SubmitResult>) {
        busy = true
        onNote(null)
        val result = withTimeoutOrNull(30.seconds) { submission.await() }
        touchFeedbackLogger.info { "[TouchFeedback] 提交新反馈: ${result ?: "30 秒没回"}" }
        busy = false
        if (result is SubmitResult.Submitted) {
            // 草稿已随提交清掉: 这两个框里的字别再存回去
            summary.discard()
            description.discard()
            onSubmitted(result.issue, getStringOffMain(Lang.touch_feedback_submitted, result.issue))
        } else {
            onNote(FeedbackNote(submitFailureText(result), error = true))
        }
    }
    // 上次打开时交的还在后台交: 这一页照「正在提交」画、接着等它的结果, 不另写一份
    LaunchedEffect(tickets) { tickets.pending(FeedbackTickets.NEW)?.let { await(it) } }
    FeedbackFormHeader(
        title = stringResource(Lang.touch_feedback_new),
        onCancel = { TouchFeedback.back() },
        submitLabel = stringResource(Lang.touch_feedback_submit),
        submitting = busy,
        submitEnabled = tickets.available,
        onSubmit = {
            if (!busy) {
                scope.launch {
                    val s = summary.value.trim()
                    val d = description.value.trim()
                    val invalid = when {
                        s.length < FeedbackTextLimits.MIN_SUMMARY -> getStringOffMain(Lang.touch_feedback_err_summary_short, FeedbackTextLimits.MIN_SUMMARY)
                        s.length > FeedbackTextLimits.MAX_SUMMARY -> getStringOffMain(Lang.touch_feedback_err_summary_long, FeedbackTextLimits.MAX_SUMMARY)
                        FeedbackTextLimits.length(d) < FeedbackTextLimits.MIN_DESCRIPTION ->
                            getStringOffMain(Lang.touch_feedback_err_description_short, FeedbackTextLimits.MIN_DESCRIPTION)

                        d.length > FeedbackTextLimits.MAX_DESCRIPTION -> getStringOffMain(Lang.touch_feedback_err_text_long, FeedbackTextLimits.MAX_DESCRIPTION)
                        else -> null
                    }
                    if (invalid != null) {
                        onNote(FeedbackNote(invalid, error = true))
                        return@launch
                    }
                    await(tickets.submitInBackground(s, d, FeedbackSources))
                }
            }
        },
    )
    val scroll = rememberScrollState()
    Column(
        Modifier.weight(1f, fill = false).aniVerticalScrollFade(scroll).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        FeedbackFormGroup {
            FeedbackFormField(
                summary.value, { summary.change(it) },
                label = stringResource(Lang.touch_feedback_summary),
                placeholder = stringResource(Lang.touch_feedback_summary_hint),
                singleLine = true,
                enabled = !busy,
            )
            FeedbackFormDivider(start = 16.dp)
            FeedbackFormField(
                description.value, { description.change(it) },
                label = stringResource(Lang.touch_feedback_description),
                placeholder = stringResource(Lang.touch_feedback_description_hint),
                singleLine = false,
                modifier = Modifier.heightIn(min = 120.dp),
                enabled = !busy,
            )
        }
        // 发送期间字与附件都不能改: 发的是点下去那一刻的, 发成了整份草稿清掉, 期间改的会丢 (删掉的附件文件也没了)
        TouchFeedbackAttachments(FeedbackTickets.NEW, draft, records.recording, tickets, onNote, enabled = !busy)
    }
}

/** 表单顶上一行 (同 iOS 表单的导航栏): 左边「取消」、正中标题、右边「提交」(实心主题色; 提交中转圈, 不能提交时灰掉). */
@Composable
private fun FeedbackFormHeader(
    title: String,
    onCancel: () -> Unit,
    submitLabel: String,
    submitting: Boolean,
    submitEnabled: Boolean,
    onSubmit: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
        FilledTonalButton(onClick = onCancel, Modifier.align(Alignment.CenterStart), shape = CircleShape) {
            Text(stringResource(Lang.touch_feedback_cancel), style = MaterialTheme.typography.labelLarge)
        }
        Text(
            title,
            Modifier.align(Alignment.Center).padding(horizontal = 96.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Button(onClick = onSubmit, Modifier.align(Alignment.CenterEnd), enabled = submitEnabled && !submitting, shape = CircleShape) {
            if (submitting) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
            } else {
                Text(submitLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** 表单里的一个输入框: 没有边框与底色 (在分组的浅底上), 占位字写怎么填; [label] 给读屏. */
@Composable
private fun FeedbackFormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    singleLine: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    TextField(
        value,
        onValueChange,
        modifier.fillMaxWidth().semantics { contentDescription = label },
        enabled = enabled,
        placeholder = { Text(placeholder) },
        singleLine = singleLine,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
    )
}

// ------------------------------------------------------------------ 会话

/** 标题修正、条目修正和工单可以同号。触屏的补充面板只接受工单。 */
internal fun FeedbackRecords.touchTicketFor(screen: TouchFeedback.Screen.Conversation): FeedbackRecord? {
    if (screen.kind != FeedbackKind.TICKET) return null
    return items.firstOrNull { it.kind == screen.kind && it.issue == screen.issue }
}

/**
 * 一条反馈的会话: 描述在前, 之后维护者的回复与用户的补充按时间排, 像聊天. 故障工单还开着时下面可以接着补充 (文字与附件);
 * 没传上去的附件可以重传; 维护者给的测试包在安卓上可以直接下载安装 (iOS 上只给链接); 已结束的可以删 (只删本机的记录).
 */
@Composable
private fun ColumnScope.FeedbackConversation(
    record: FeedbackRecord?,
    records: FeedbackRecords,
    tickets: FeedbackTickets,
    onNote: (FeedbackNote?) -> Unit,
) {
    if (record == null) {
        // 删掉了 (或换了工单服务): 回通知中心「我的反馈」
        LaunchedEffect(Unit) { TouchFeedback.back() }
        return
    }
    LaunchedEffect(record.unread) { if (record.unread) tickets.markRead(record.kind, record.issue) }
    var confirmDelete by remember { mutableStateOf(false) }
    FeedbackHeader(feedbackTitle(record), feedbackHeader(record), onBack = { TouchFeedback.back(record) }) {
        if (record.state != FeedbackState.OPEN) {
            AniFocusActionButton(onClick = { confirmDelete = true }, accentColor = MaterialTheme.colorScheme.error) {
                Text(stringResource(Lang.touch_feedback_delete), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    val state = rememberLazyListState()
    // 未读标记和上传进度不影响消息正文。
    val messages = remember(record.submittedAt, record.description, record.files, record.replies) { conversationOf(record) }
    // 打开时停在最新的那条
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) state.scrollToItem(messages.lastIndex) }
    LazyColumn(
        Modifier.weight(1f, fill = false).aniVerticalScrollFade(state),
        state = state,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        flingBehavior = tvTouchFlingBehavior(),
    ) {
        items(messages.size) { i -> FeedbackBubble(messages[i], record.apks) }
        if (record.apks.isNotEmpty()) item { TestBuilds(record, onNote) }
    }
    PendingUploads(record, tickets, onNote)
    if (record.state == FeedbackState.OPEN) {
        ReplyComposer(record.issue, records, tickets, onNote)
    } else {
        Text(stringResource(Lang.touch_feedback_closed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (confirmDelete) {
        AniAlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(Lang.touch_feedback_delete_confirm)) },
            confirmButton = {
                AniTextButton(
                    onClick = {
                        confirmDelete = false
                        TouchFeedback.scope.launch {
                            val deleted = tickets.delete(record.kind, record.issue)
                            touchFeedbackLogger.info { "[TouchFeedback] 删除 ${record.kind} #${record.issue}: $deleted" }
                            if (deleted) TouchFeedback.back()
                        }
                    },
                ) { Text(stringResource(Lang.touch_feedback_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                AniTextButton(onClick = { confirmDelete = false }) { Text(stringResource(Lang.touch_feedback_cancel)) }
            },
        )
    }
}

/** 会话里的一条: [mine] = 用户自己的 (描述、补充), 靠右. */
private class FeedbackMessage(val mine: Boolean, val time: String, val body: String, val files: List<String>)

private fun conversationOf(r: FeedbackRecord): List<FeedbackMessage> = buildList {
    add(FeedbackMessage(true, feedbackTime(r.submittedAt), r.description.orEmpty(), r.files))
    for (reply in r.replies) add(FeedbackMessage(!reply.fromMaintainer, feedbackTime(reply.at), reply.body, reply.files))
}

@Composable
private fun FeedbackBubble(message: FeedbackMessage, apks: List<String>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.mine) Arrangement.End else Arrangement.Start) {
        Surface(
            Modifier.widthIn(max = 520.dp),
            shape = RoundedCornerShape(16.dp),
            color = if (message.mine) MaterialTheme.colorScheme.secondaryContainer else aniGlassItemColor(),
            contentColor = if (message.mine) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(if (message.mine) Lang.tv_settings_feedback_from_me else Lang.tv_settings_feedback_from_maintainer, message.time),
                    style = MaterialTheme.typography.labelSmall,
                )
                val text = if (message.mine) message.body.trim() else feedbackPlainText(message.body, apks)
                if (text.isNotEmpty()) AniSelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium) }
                if (message.files.isNotEmpty()) {
                    Text(stringResource(Lang.touch_feedback_attachments, message.files.joinToString(", ")), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** 维护者回复里给的测试包: 安卓上下载并安装 (同 Web 控制台「装到电视」), 装不了 APK 的端只给链接. */
@Composable
private fun TestBuilds(record: FeedbackRecord, onNote: (FeedbackNote?) -> Unit) {
    val installer = FeedbackPlatform.apkInstaller
    val status = installer?.status?.collectAsState()?.value
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Lang.touch_feedback_test_builds), style = MaterialTheme.typography.labelLarge)
        for (url in record.apks) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AniSelectionContainer { Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (installer == null) {
                    Text(stringResource(Lang.touch_feedback_apk_unsupported), style = MaterialTheme.typography.bodySmall)
                } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AniFocusActionButton(
                        onClick = {
                            TouchFeedback.scope.launch {
                                val outcome = installer.install(url, record.apkSha256[url], record.issue)
                                touchFeedbackLogger.info { "[TouchFeedback] 装测试包 (#${record.issue}): $outcome" }
                                val reason = when (outcome) {
                                    FeedbackApkInstall.STARTED -> null
                                    FeedbackApkInstall.NEED_PERMISSION -> FeedbackNote(getStringOffMain(Lang.touch_feedback_apk_permission))
                                    FeedbackApkInstall.BUSY -> FeedbackNote(getStringOffMain(Lang.touch_feedback_apk_busy), error = true)
                                    FeedbackApkInstall.NOT_READY -> FeedbackNote(getStringOffMain(Lang.touch_feedback_not_ready), error = true)
                                }
                                onNote(reason)
                            }
                        },
                    ) {
                        Text(stringResource(Lang.touch_feedback_apk_install), style = MaterialTheme.typography.labelLarge)
                    }
                    if (status?.url == url) {
                        Text(status.text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 没传上去的附件: 有几个、「重新上传」(正在传时只写「上传中」). */
@Composable
private fun PendingUploads(record: FeedbackRecord, tickets: FeedbackTickets, onNote: (FeedbackNote?) -> Unit) {
    val uploading by tickets.uploading.collectAsState()
    if (record.uploads.isEmpty()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (record.issue in uploading) {
            Text(stringResource(Lang.touch_feedback_uploading), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Row
        }
        Text(
            stringResource(Lang.touch_feedback_pending, record.uploads.size), Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
        )
        AniFocusActionButton(
            onClick = {
                TouchFeedback.scope.launch {
                    val retrying = tickets.retryUploads(record.issue, FeedbackSources)
                    touchFeedbackLogger.info { "[TouchFeedback] 重传 #${record.issue} 的附件: $retrying" }
                    if (retrying) onNote(FeedbackNote(getStringOffMain(Lang.touch_feedback_retrying)))
                }
            },
        ) {
            Text(stringResource(Lang.touch_feedback_upload_again), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** 给开着的单补充: 一段文字加附件 (都可以没有, 但不能全没有). */
@Composable
private fun ReplyComposer(issue: Int, records: FeedbackRecords, tickets: FeedbackTickets, onNote: (FeedbackNote?) -> Unit) {
    val draft = records.draft(issue)
    val body = rememberDraftText(tickets, issue, "body", draft.texts["body"])
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    // 同新反馈: 交给 tickets 在后台发 (这一页关了照样发完、记在本机), 这里只等结果
    suspend fun await(submission: Deferred<SubmitResult>) {
        busy = true
        onNote(null)
        val result = withTimeoutOrNull(30.seconds) { submission.await() }
        touchFeedbackLogger.info { "[TouchFeedback] 补充 #$issue: ${result ?: "30 秒没回"}" }
        busy = false
        if (result is SubmitResult.Submitted) {
            body.clear()
            onNote(FeedbackNote(getStringOffMain(Lang.touch_feedback_replied)))
        } else {
            onNote(FeedbackNote(submitFailureText(result), error = true))
        }
    }
    // 上次打开时发的还在后台发: 接着等它的结果
    LaunchedEffect(tickets, issue) { tickets.pending(issue)?.let { await(it) } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 发送期间字与附件都不能改 (同新反馈)
        TouchFeedbackAttachments(issue, draft, records.recording, tickets, onNote, enabled = !busy)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            AniOutlinedTextField(
                body.value, { body.change(it) }, Modifier.weight(1f).heightIn(min = 56.dp),
                placeholder = { Text(stringResource(Lang.touch_feedback_reply_hint)) },
                maxLines = 5,
                enabled = !busy,
            )
            AniFocusActionButton(
                onClick = {
                    if (busy) return@AniFocusActionButton
                    scope.launch {
                        val text = body.value.trim()
                        if (text.length > FeedbackTextLimits.MAX_DESCRIPTION) {
                            onNote(FeedbackNote(getStringOffMain(Lang.touch_feedback_err_text_long, FeedbackTextLimits.MAX_DESCRIPTION), error = true))
                            return@launch
                        }
                        await(tickets.replyInBackground(issue, text, FeedbackSources))
                    }
                },
                loading = busy,
            ) {
                Text(stringResource(Lang.touch_feedback_send), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

// ------------------------------------------------------------------ 草稿里的文字

/** 一个输入框的字: 改了停一会儿存进草稿 ([FeedbackTickets.setText]), 离开时没存的立刻存; 发出去了 ([discard] / [clear]) 就不再存. */
@Stable
private class DraftText(initial: String) {
    var value by mutableStateOf(initial)
        private set

    /** 改过、还没存. */
    var dirty = false

    /** 发出去了: 草稿已随提交清掉, 框里剩下的不再存回去. */
    var discarded = false
        private set

    fun change(text: String) {
        value = text
        dirty = true
    }

    fun discard() {
        discarded = true
    }

    /** 发出去了, 框清空接着写 (补充). */
    fun clear() {
        value = ""
        dirty = false
    }
}

@Composable
private fun rememberDraftText(tickets: FeedbackTickets, target: Int, field: String, saved: String?): DraftText {
    val text = remember(target, field) { DraftText(saved.orEmpty()) }
    LaunchedEffect(text, text.value) {
        if (!text.dirty || text.discarded) return@LaunchedEffect
        delay(DRAFT_SAVE_DELAY)
        tickets.setText(target, field, text.value)
        text.dirty = false
    }
    DisposableEffect(text) {
        onDispose {
            if (text.dirty && !text.discarded) {
                val value = text.value
                TouchFeedback.scope.launch { tickets.setText(target, field, value) }
            }
        }
    }
    return text
}
