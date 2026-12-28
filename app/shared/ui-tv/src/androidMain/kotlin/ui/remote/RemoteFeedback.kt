/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.data.models.feedback.FeedbackDevice
import me.him188.ani.app.data.models.feedback.FeedbackKind
import me.him188.ani.app.data.models.feedback.FeedbackRecords
import me.him188.ani.app.data.network.FeedbackTicketService.CreateResult
import me.him188.ani.app.data.network.FeedbackTicketService.Outcome
import me.him188.ani.app.data.repository.feedback.FeedbackRecordRepository
import me.him188.ani.app.domain.feedback.FeedbackTickets
import me.him188.ani.app.domain.feedback.FeedbackTickets.SubmitResult
import me.him188.ani.app.ui.feedback.FeedbackPerfReport
import me.him188.ani.app.ui.feedback.FeedbackPhotoStore
import me.him188.ani.app.ui.feedback.FeedbackPlatform
import me.him188.ani.app.ui.feedback.FeedbackSources
import me.him188.ani.app.ui.feedback.FeedbackTextLimits
import me.him188.ani.app.ui.feedback.FeedbackTextLimits.MAX_DESCRIPTION
import me.him188.ani.app.ui.feedback.FeedbackTextLimits.MAX_SUMMARY
import me.him188.ani.app.ui.feedback.FeedbackTextLimits.MIN_DESCRIPTION
import me.him188.ani.app.ui.feedback.FeedbackTextLimits.MIN_SUMMARY
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.foundation.lan.LanHttpResponse
import org.koin.mp.KoinPlatform
import java.io.File
import java.net.URLDecoder
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Web 控制台「设置 → 反馈」: 写反馈 (故障工单) 与这台电视提交过的反馈 (故障工单、详情页里的标题 logo / 对应作品修正请求).
 * 规则见 [FeedbackTickets]: 一条反馈的附件攒在草稿里 (新工单与每张单的补充各一份, target 0 = 新工单, 其余 = issue 号) —
 * 刚才的日志 (附上的那一刻往前几分钟) 或现场录制 (日志按录制期间截, 可以往前多截几分钟)、控制台「维护 → 性能诊断」里已有的报告 ([FeedbackPerfReport])、照片 ([FeedbackPhotoStore]).
 * 新工单必须带日志 (刚才的日志或现场录制). 列表一条一行, 点开是会话式的详情, 能接着补充 (同样能带附件).
 *
 * - `GET api/feedback`: 本机反馈编号、工单服务开没开、各项上限、正在录的那段、各份草稿的附件、可附的性能报告、记录列表.
 * - `POST api/feedback/record` (`target`, `action` = `start` / `stop` / `cancel` / `remove`): 现场录制 开始 / 结束 / 放弃 / 去掉录好的.
 * - `POST api/feedback/lead` (`target`, `minutes`): 日志从录制开始前几分钟截起.
 * - `POST api/feedback/recent` (`target`, `action` = `attach` / `range` / `remove`, `minutes`): 刚才的日志 附上 (截到此刻) / 换往前多少分钟 / 去掉.
 * - `POST api/feedback/attach` (`target`, `report`, `on` = 1 / 0): 附上 / 去掉一份性能报告.
 * - `POST api/feedback/photo?target=` (请求体是图片): 附上一张照片 (手机上压缩好, 不超过 [FeedbackPhotoStore.MAX_BYTES]);
 *   `GET api/feedback/photo/<id>`: 照片原图 (网页上的缩略); `POST api/feedback/photo/remove` (`target`, `id`): 去掉.
 * - `POST api/feedback/ticket` (`summary`, `description`): 开新工单. `POST api/feedback/reply` (`issue`, `body`): 补充.
 * - `POST api/feedback/retry` (`issue`): 重传没传上去的附件.
 * - `POST api/feedback/sync`: 现在查一次处理结果, 回同 `GET api/feedback`. `POST api/feedback/read`: 看过了, 清掉「有新回复」.
 * - `POST api/feedback/install` (`issue`, `url`): 把工单回复里的测试包交给「应用更新」卡片 ([RemoteAppUpdate.offer]), 网页随即转过去,
 *   授权、下载、安装都在那里. 只认那张单回复里列出的链接.
 */
internal object RemoteFeedback {
    private val records: FeedbackRecordRepository get() = KoinPlatform.getKoin().get()
    private val device: FeedbackDevice get() = KoinPlatform.getKoin().get()
    private val tickets: FeedbackTickets get() = KoinPlatform.getKoin().get()

    private const val PHOTO_PATH = "api/feedback/photo"

    /** 网页上「＋」里列出的性能报告最多几份 (新的在前). */
    private const val LISTED_REPORTS = 12

    /** 照片那个接口收一整张照片 (再留点余量); 其余不放宽. */
    fun maxBodyBytes(path: String): Long? = if (path == PHOTO_PATH) FeedbackPhotoStore.MAX_BYTES + 64L * 1024 else null

    /** 附件的来源 (同应用内的反馈弹窗, 见 [FeedbackSources]). */
    private val sources: FeedbackTickets.Sources get() = FeedbackSources

    /** 收发文件的那几个接口 (照片的上传与原图); 别的回 `null`, 交给 [handle]. */
    fun handleFile(request: LanHttpRequest): LanHttpResponse? {
        val get = request.method == "GET" || request.method == "HEAD"
        if (get && request.path.startsWith("$PHOTO_PATH/")) {
            val file = FeedbackPhotoStore.file(request.path.removePrefix("$PHOTO_PATH/")) ?: return LanHttpResponse.status(404, "Not Found")
            val type = when (FeedbackPhotoStore.typeOf(file)) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                else -> "image/jpeg"
            }
            return LanHttpResponse.fileSnapshot(File(file.path.toString()), type)
        }
        if (request.method == "POST" && request.path == PHOTO_PATH) {
            return LanHttpResponse.bytes(addPhoto(request).toString().toByteArray(), "application/json; charset=utf-8")
        }
        return null
    }

    fun handle(request: LanHttpRequest): JsonObject? {
        if (request.method == "GET" || request.method == "HEAD") return if (request.path == "api/feedback") state() else null
        if (request.method != "POST") return null
        val fields = request.formFields()
        val target = fields["target"]?.toIntOrNull() ?: FeedbackTickets.NEW
        return when (request.path) {
            "api/feedback/record" -> record(target, fields["action"])
            "api/feedback/lead" -> ok { tickets.setLogLead(target, fields["minutes"]?.toIntOrNull() ?: 0) }
            "api/feedback/recent" -> recentLog(target, fields["action"], fields["minutes"]?.toIntOrNull())
            "api/feedback/text" -> ok { tickets.setText(target, fields["field"].orEmpty(), fields["value"].orEmpty()) }
            "api/feedback/attach" -> attach(target, fields["report"].orEmpty(), fields["on"] == "1")
            "api/feedback/photo/remove" -> fields["id"].orEmpty().let { id ->
                ok { tickets.removePhoto(target, id) }.also { FeedbackPhotoStore.delete(id) }
            }

            "api/feedback/ticket" -> submit(fields["summary"].orEmpty().trim(), fields["description"].orEmpty().trim())
            "api/feedback/reply" -> reply(fields["issue"]?.toIntOrNull(), fields["body"].orEmpty().trim())
            "api/feedback/retry" -> retry(fields["issue"]?.toIntOrNull())
            "api/feedback/sync" -> sync()
            "api/feedback/read" -> ok { tickets.markRead() }
            "api/feedback/install" -> offerApk(fields["issue"]?.toIntOrNull(), fields["url"].orEmpty())
            "api/feedback/delete" -> delete(FeedbackKind.entries.firstOrNull { it.name == fields["kind"] }, fields["issue"]?.toIntOrNull())
            else -> null
        }
    }

    private fun record(target: Int, action: String?): JsonObject {
        if (!tickets.available) return result(false, tr("故障反馈尚未开放"))
        when (action) {
            "start" -> if (blocking(5.seconds) { tickets.startRecording(target) } != true) {
                return result(false, tr("另一条反馈正在记录日志，请先结束"))
            }

            "stop" -> blocking(5.seconds) { tickets.stopRecording() }
            "cancel" -> blocking(5.seconds) { tickets.cancelRecording() }
            "remove" -> blocking(5.seconds) { tickets.removeRecorded(target) }
            else -> return result(false, "")
        }
        return result(true, "")
    }

    private fun recentLog(target: Int, action: String?, minutes: Int?): JsonObject {
        if (!tickets.available) return result(false, tr("故障反馈尚未开放"))
        return when (action) {
            "attach" -> if (blocking(5.seconds) { tickets.attachRecentLog(target) } == true) result(true, "") else result(false, tr("正在记录日志，请先点「结束」"))
            "range" -> ok { tickets.setRecentLogMinutes(target, minutes ?: 0) }
            "remove" -> ok { tickets.removeRecentLog(target) }
            else -> result(false, "")
        }
    }

    private fun attach(target: Int, reportId: String, on: Boolean): JsonObject {
        if (on && FeedbackPlatform.perfReport(reportId) == null) return result(false, tr("此报告已不存在"))
        return ok { tickets.attachPerf(target, reportId, on) }
    }

    private fun addPhoto(request: LanHttpRequest): JsonObject {
        val target = request.query.split('&').firstNotNullOfOrNull { kv ->
            kv.split('=', limit = 2).takeIf { it.size == 2 && it[0] == "target" }?.get(1)?.let { URLDecoder.decode(it, "UTF-8").toIntOrNull() }
        } ?: FeedbackTickets.NEW
        val bytes = request.body
        if (bytes.size > FeedbackPhotoStore.MAX_BYTES) {
            return result(false, tr("这张照片过大（{0}），无法上传，最多 {1}", sizeText(bytes.size.toLong()), sizeText(FeedbackPhotoStore.MAX_BYTES.toLong())))
        }
        val photo = FeedbackPhotoStore.save(bytes) ?: return result(false, tr("只能附 JPEG、PNG 或 WebP 图片"))
        if (blocking(5.seconds) { tickets.addPhoto(target, photo) } != true) {
            FeedbackPhotoStore.delete(photo.id)
            return result(false, tr("每条最多添加 {0} 张照片", FeedbackTickets.MAX_PHOTOS))
        }
        return result(true, "")
    }

    private fun submit(summary: String, description: String): JsonObject {
        if (!tickets.available) return result(false, tr("故障反馈尚未开放"))
        if (summary.length < MIN_SUMMARY) return result(false, tr("「问题」至少需要 {0} 个字", MIN_SUMMARY))
        if (summary.length > MAX_SUMMARY) return result(false, tr("「问题」最多 {0} 个字，详细情况请写在「描述」中", MAX_SUMMARY))
        if (FeedbackTextLimits.length(description) < MIN_DESCRIPTION) {
            return result(false, tr("「描述」至少需要 {0} 个字，请说明操作步骤和实际现象", MIN_DESCRIPTION))
        }
        if (description.length > MAX_DESCRIPTION) return result(false, tr("「描述」最多 {0} 个字", MAX_DESCRIPTION))
        return when (val submitted = blocking(30.seconds) { tickets.submit(summary, description, sources) }) {
            is SubmitResult.Submitted -> buildJsonObject {
                put("ok", true)
                put("issue", submitted.issue)
                put("message", tr("反馈已提交（#{0}），正在上传附件", submitted.issue))
            }

            else -> result(false, failure(submitted))
        }
    }

    private fun reply(issue: Int?, body: String): JsonObject {
        issue ?: return result(false, "")
        if (body.length > MAX_DESCRIPTION) return result(false, tr("最多 {0} 个字", MAX_DESCRIPTION))
        return when (val sent = blocking(30.seconds) { tickets.reply(issue, body, sources) }) {
            is SubmitResult.Submitted -> result(true, tr("已补充"))
            else -> result(false, failure(sent))
        }
    }

    private fun failure(result: SubmitResult?): String = when (result) {
        null -> tr("无法连接反馈服务，请检查电视的网络后重试")
        is SubmitResult.Submitted -> ""
        SubmitResult.NoLog -> tr("提交新反馈需要日志：问题刚发生过选「刚才的日志」，能重现选「记录日志」")
        SubmitResult.StillRecording -> tr("正在记录日志，请先点「结束」")
        SubmitResult.Empty -> tr("请输入补充说明或添加附件")
        is SubmitResult.NotSent -> when (result.outcome) {
            Outcome.CONFLICT -> tr("此反馈已关闭，无法继续补充")
            Outcome.RATE_LIMITED -> tr("提交过于频繁，请稍后重试")
            Outcome.UNREACHABLE -> tr("无法连接反馈服务，请检查电视的网络后重试")
            Outcome.OK, Outcome.REJECTED, Outcome.FAILED -> tr("反馈服务出错，请稍后重试")
        }

        is SubmitResult.NotCreated -> when (val reason = result.reason) {
            CreateResult.Blocked -> tr("这台电视暂时不能提交故障反馈")
            is CreateResult.TooManyOpen -> tr("还有 {0} 条反馈正在处理，处理完成后才能提交新的", reason.issues.size)
            CreateResult.RateLimited -> tr("提交过于频繁，请稍后重试")
            is CreateResult.Rejected -> when (reason.error) {
                "summary_too_short" -> tr("「问题」至少需要 {0} 个字", MIN_SUMMARY)
                "description_too_short" -> tr("「描述」至少需要 {0} 个字，请说明操作步骤和实际现象", MIN_DESCRIPTION)
                "file_too_large", "too_many_photos" -> tr("附件过大或过多，请减少后重试")
                else -> tr("无法提交反馈（{0}）", reason.error)
            }

            CreateResult.Unreachable -> tr("无法连接反馈服务，请检查电视的网络后重试")
            CreateResult.Failed, is CreateResult.Created -> tr("反馈服务出错，请稍后重试")
        }
    }

    private fun retry(issue: Int?): JsonObject {
        issue ?: return result(false, "")
        val started = blocking(5.seconds) { tickets.retryUploads(issue, sources) } == true
        return if (started) result(true, tr("正在重新上传附件")) else result(false, tr("此反馈没有待上传的附件"))
    }

    private fun offerApk(issue: Int?, url: String): JsonObject {
        val record = blocking(3.seconds) { records.current() }?.items
            ?.firstOrNull { it.kind == FeedbackKind.TICKET && it.issue == issue && url in it.apks }
            ?: return result(false, tr("反馈的回复中已没有这个测试包"))
        RemoteAppUpdate.offer(url, record.apkSha256[url], record.issue)
        return result(true, tr("测试包已交给「应用更新」，在那里下载并安装"))
    }

    private fun delete(kind: FeedbackKind?, issue: Int?): JsonObject {
        if (kind == null || issue == null) return result(false, "")
        val deleted = blocking(5.seconds) { tickets.delete(kind, issue) } == true
        return if (deleted) result(true, "") else result(false, tr("只能删除已结束的反馈"))
    }

    private fun sync(): JsonObject {
        val ok = blocking(30.seconds) { tickets.syncNow() } == true
        return buildJsonObject {
            for ((k, v) in state()) put(k, v)
            if (!ok) put("message", tr("部分处理结果查询失败，请检查电视的网络后重试"))
        }
    }

    private fun state(): JsonObject {
        blocking(3.seconds) { tickets.expireRecording() }
        // 草稿里引用的东西不在了 (报告删了、照片没了、那段日志滚动删掉了) 就去掉, 没人用的照片清一次
        blocking(3.seconds) { FeedbackSources.tidy(tickets) { records.current() } }
        val all = blocking(3.seconds) { records.current() } ?: FeedbackRecords.Empty
        val uploading = tickets.uploading.value
        val now = System.currentTimeMillis()
        return buildJsonObject {
            put("ok", true)
            put("device", device.shortId)
            put("tickets", tickets.available)
            putJsonObject("limits") {
                put("recordMs", FeedbackTickets.MAX_RECORDING.inWholeMilliseconds)
                put("maxLead", FeedbackTickets.MAX_LOG_LEAD_MINUTES)
                putJsonArray("recentMinutes") { FeedbackTickets.RECENT_LOG_MINUTES.forEach { add(it) } }
                put("recentDefault", FeedbackTickets.DEFAULT_RECENT_LOG_MINUTES)
                put("maxPhotos", FeedbackTickets.MAX_PHOTOS)
                put("photoBytes", FeedbackPhotoStore.MAX_BYTES)
                put("minSummary", MIN_SUMMARY)
                put("minDescription", MIN_DESCRIPTION)
            }
            all.recording?.let { rec ->
                putJsonObject("recording") {
                    put("target", rec.target)
                    put("elapsed", (now - rec.since).coerceAtLeast(0))
                }
            }
            putJsonObject("drafts") {
                for (d in all.drafts) putJsonObject(d.target.toString()) {
                    d.recorded?.let { w ->
                        putJsonObject("recorded") {
                            put("from", w.from)
                            put("to", w.to)
                        }
                    }
                    put("lead", d.logLeadMinutes)
                    d.recentLog?.let { r ->
                        putJsonObject("recent") {
                            put("at", r.at)
                            put("minutes", r.minutes)
                        }
                    }
                    putJsonArray("reports") {
                        for (r in d.perfReports.mapNotNull(FeedbackPlatform::perfReport)) addJsonObject { putReport(r) }
                    }
                    putJsonArray("photos") {
                        for (p in d.photos) addJsonObject {
                            put("id", p.id)
                            put("size", p.size)
                        }
                    }
                    putJsonObject("texts") { for ((field, text) in d.texts) put(field, text) }
                }
            }
            putJsonArray("reports") {
                for (r in FeedbackPlatform.perfReports(LISTED_REPORTS)) addJsonObject { putReport(r) }
            }
            put("checkedAt", all.ticketsCheckedAt)
            putJsonArray("items") {
                for (r in all.items) addJsonObject {
                    put("kind", r.kind.name)
                    put("issue", r.issue)
                    put("subjectId", r.subjectId)
                    put("name", r.subjectName)
                    put("language", r.language)
                    put("summary", r.summary)
                    put("state", r.state.name)
                    put("at", r.submittedAt)
                    put("joined", r.joinedExisting)
                    put("url", r.kind.publicRepository?.let { "https://github.com/$it/issues/${r.issue}" })
                    put("unread", r.unread)
                    putJsonArray("replies") {
                        for (reply in r.replies) addJsonObject {
                            put("maintainer", reply.fromMaintainer)
                            put("at", reply.at)
                            put("body", reply.body)
                            putJsonArray("files") { for (f in reply.files) add(f) }
                        }
                    }
                    if (r.kind != FeedbackKind.TICKET) return@addJsonObject
                    put("description", r.description)
                    putJsonArray("files") { for (f in r.files) add(f) }
                    putJsonArray("pending") { for (u in r.uploads) add(u.name) }
                    put("uploading", r.issue in uploading)
                    putJsonArray("apks") { for (apk in r.apks) add(apk) }
                }
            }
        }
    }

    private fun JsonObjectBuilder.putReport(r: FeedbackPerfReport) {
        put("id", r.id)
        put("kind", r.kind)
        put("seconds", r.seconds)
        put("page", r.page)
        put("time", r.time)
        put("headline", r.headline)
    }

    private fun sizeText(bytes: Long): String =
        if (bytes >= 1024 * 1024) "%.1f MB".format(bytes / 1024.0 / 1024.0) else "${(bytes + 1023) / 1024} KB"

    private fun ok(block: suspend () -> Unit): JsonObject {
        blocking(5.seconds) { block() }
        return result(true, "")
    }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }

    private fun <T> blocking(timeout: Duration, block: suspend () -> T): T? = runBlocking { withTimeoutOrNull(timeout) { block() } }
}

/** 反馈的图标 (对话气泡里一个感叹号): 设置分类列表那一行与顶栏的按钮用. */
private const val FEEDBACK_ICON_PATH = "M20 2H4c-1.1 0-1.99.9-1.99 2L2 22l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-7 12h-2v-2h2v2zm0-4h-2V6h2v4z"

/** 设置标签分类列表里「反馈」那一行. */
internal const val FEEDBACK_SET_ROW =
    """<button type="button" class="set-nav-row" data-group="feedback"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="$FEEDBACK_ICON_PATH"/></svg><span class="set-nav-txt"><b>反馈</b><small>故障反馈，以及标题 logo、对应作品修正的处理进度</small><small class="set-nav-note" hidden></small></span><span class="set-nav-go">›</span></button>"""

/** 「反馈」那一组的容器, 卡片由 [FEEDBACK_SCRIPT] 画 (详情页、「＋」菜单、录制条挂在 body 下). */
internal const val FEEDBACK_SET_GROUP =
    "<div class=\"set-group\" data-group=\"feedback\" hidden>\n<h2 class=\"set-group-h\">反馈</h2>\n<div id=\"set-feedback\"></div>\n</div>"

internal val FEEDBACK_STYLE = """
.fb-list { display: flex; flex-direction: column; }
.fb-item { position: relative; display: flex; align-items: flex-start; gap: 10px; padding: 10px 0; cursor: pointer; -webkit-tap-highlight-color: transparent; }
/* 每行包在可左滑的 .sw.flat 里 (贴满卡片左右): 分隔线画在行上、缩回卡片内边距, 跟着行一起滑 */
.fb-list > .sw + .sw > .fb-item::before { content: ""; position: absolute; top: 0; left: 16px; right: 16px; border-top: 1px solid var(--line); }
.fb-list > .sw.gone { margin-top: 0; }
.fb-kind { flex: none; font-size: 12px; font-weight: 600; padding: 2px 8px; border-radius: 999px; background: var(--chip); color: var(--sub); margin-top: 1px; }
.fb-kind.ticket { background: var(--err-bg); color: var(--err-fg); }
.fb-main { flex: 1; min-width: 0; }
.fb-main > b { display: block; font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.fb-main > small { display: block; font-size: 12px; color: var(--mute); margin-top: 2px; }
.fb-state { flex: none; font-size: 12px; color: var(--sub); margin-top: 2px; text-align: right; }
.fb-state.open { color: var(--p); }
.fb-new { display: block; margin-top: 4px; font-size: 11px; color: var(--on-p); background: var(--p); padding: 1px 6px; border-radius: 8px; }
.fb-go { flex: none; align-self: center; width: 20px; height: 20px; background: var(--mute);
  -webkit-mask: var(--chev) center / contain no-repeat; mask: var(--chev) center / contain no-repeat; transform: rotate(-90deg); }
.fb-device { margin-top: 12px; }
.fb-head { display: flex; align-items: center; gap: 8px; }
.fb-head .set-title { flex: 1; }
.fb-head small { font-size: 12px; color: var(--mute); }
/* 「刷新」: 同订阅卡片的「立即更新」; 刷过一次后一分钟内灰着 (电视上也是一分钟最多真查一次) */
.fb-refresh { flex: none; box-sizing: border-box; height: 30px; background: var(--chip); color: var(--on-chip); padding: 0 10px; border-radius: 9px; font-size: 13px; }
.fb-refresh > svg { width: 16px; height: 16px; }
.fb-refresh:disabled { opacity: .5; }
.fb-link { background: none; color: var(--p); padding: 0; font-size: 13px; font-weight: 600; }
#set-feedback button:disabled, #fb-sheet button:disabled { opacity: .45; }
/* 写反馈: 文字 + 附件 + 「＋」 */
.fb-atts { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 10px; }
.fb-chip { display: inline-flex; align-items: center; gap: 6px; max-width: 100%; min-height: 30px; box-sizing: border-box; font-size: 13px; padding: 2px 2px 2px 10px; border-radius: 15px; background: var(--chip); color: var(--on-chip); }
.fb-chip > span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.fb-chip > button { flex: none; width: 26px; height: 26px; border-radius: 13px; background: none; color: var(--sub); font-size: 17px; line-height: 1; padding: 0; }
.fb-chip.rec { padding-right: 10px; }
.fb-chip.rec::before { content: ""; flex: none; width: 8px; height: 8px; border-radius: 50%; background: var(--err); animation: fb-blink 1.4s ease-in-out infinite; }
.fb-chip.photo { padding-left: 2px; }
.fb-chip.photo img { width: 26px; height: 26px; border-radius: 13px; object-fit: cover; }
.fb-atts select { height: 30px; font: inherit; font-size: 13px; border-radius: 15px; padding: 0 8px; border: 1px solid var(--outline); background: var(--field); color: var(--fg); max-width: 100%; }
/* 新反馈还没附日志时的两个选项 */
.fb-ways { display: flex; flex-wrap: wrap; gap: 8px; }
.fb-ways button { flex: 1 1 200px; min-width: 0; text-align: left; padding: 10px 14px; border-radius: 14px; background: var(--chip); color: var(--on-chip); font-size: 15px; font-weight: 600; }
.fb-ways small { display: block; margin-top: 2px; font-size: 12px; font-weight: 400; color: var(--sub); }
.fb-bar { display: flex; align-items: center; gap: 10px; margin-top: 12px; }
.fb-plus { flex: none; width: 42px; height: 42px; border-radius: 21px; background: var(--chip); color: var(--on-chip); font-size: 26px; font-weight: 400; line-height: 1; padding: 0; }
.fb-bar small { flex: 1; min-width: 0; font-size: 12px; color: var(--mute); }
.fb-bar .primary { flex: none; padding: 11px 22px; }
@keyframes fb-blink { 50% { opacity: .25; } }
/* 「＋」菜单: 从底下弹出 */
.fb-menu { position: fixed; inset: 0; z-index: 70; background: rgba(0,0,0,.35); display: flex; align-items: flex-end; justify-content: center; }
.fb-menu[hidden] { display: none; }
.fb-menu-card { width: 100%; max-width: 560px; max-height: 80vh; overflow-y: auto; box-sizing: border-box; background: var(--card); border-radius: 18px 18px 0 0; padding: 8px 16px calc(16px + env(safe-area-inset-bottom)); }
.fb-menu-h { display: flex; align-items: center; gap: 8px; font-size: 16px; font-weight: 700; padding: 8px 0; }
.fb-menu-h > span { flex: 1; }
.fb-menu-i { display: flex; align-items: center; gap: 12px; width: 100%; text-align: left; background: none; color: var(--fg); padding: 12px 0; border-top: 1px solid var(--line); font-size: 15px; }
.fb-menu-i > span { flex: 1; min-width: 0; }
.fb-menu-i small { display: block; font-size: 12px; color: var(--mute); margin-top: 2px; overflow-wrap: anywhere; }
.fb-menu-i > b { flex: none; font-size: 13px; color: var(--mute); font-weight: 400; }
.fb-menu-i > b.on { color: var(--p); font-weight: 700; }
.fb-menu-i:disabled { opacity: .45; }
.fb-menu .hint { margin: 8px 0; }
/* 现场录制的悬浮条: 切到别的标签也在 */
.fb-recbar { position: fixed; left: 12px; right: 12px; bottom: calc(66px + env(safe-area-inset-bottom)); z-index: 60; display: flex; align-items: center; gap: 10px;
  padding: 10px 14px; border-radius: 16px; background: var(--raised); color: var(--fg); box-shadow: 0 4px 18px var(--shadow-lg); }
.fb-recbar[hidden] { display: none; }
.fb-recbar::before { content: ""; flex: none; width: 10px; height: 10px; border-radius: 50%; background: var(--err); animation: fb-blink 1.4s ease-in-out infinite; }
.fb-recbar > span { flex: 1; min-width: 0; font-size: 14px; font-weight: 600; }
.fb-recbar > span small { display: block; font-size: 12px; font-weight: 400; color: var(--mute); }
.fb-recbar button { flex: none; background: none; color: var(--p); font-weight: 700; padding: 6px 4px; font-size: 15px; }
/* 详情: 会话 */
.fb-chat { display: flex; flex-direction: column; gap: 10px; padding: 8px 0 4px; }
.fb-msg { max-width: 86%; box-sizing: border-box; padding: 8px 12px; border-radius: 16px; font-size: 14px; line-height: 1.5; overflow-wrap: anywhere; }
.fb-msg.them { align-self: flex-start; background: var(--chip); border-bottom-left-radius: 4px; }
.fb-msg.me { align-self: flex-end; background: color-mix(in srgb, var(--p) 16%, var(--card)); border-bottom-right-radius: 4px; }
.fb-msg > small { display: block; font-size: 12px; color: var(--mute); margin-bottom: 2px; }
.fb-msg > div { white-space: pre-wrap; }
.fb-msg a { color: var(--p); }
.fb-files { display: flex; flex-wrap: wrap; gap: 4px; margin-top: 6px; }
.fb-files > span { font-size: 12px; padding: 1px 8px; border-radius: 999px; background: var(--card); color: var(--sub); }
.fb-files > span.pending { color: var(--err); }
.fb-apks { align-self: flex-start; display: flex; flex-direction: column; gap: 6px; max-width: 86%; }
.fb-apks button { text-align: left; }
.fb-status { margin: 4px 0 0; font-size: 13px; color: var(--sub); }
.fb-reply-box { margin-top: 12px; padding-top: 12px; border-top: 1px solid var(--line); }
""".trimIndent()

/**
 * 「反馈」那一组: 写反馈 (文字 + 日志 (刚才的日志或现场录制, 新反馈必须有, 没附时两个选项直接列在卡片上) + 「＋」里的性能报告、照片) 与「我的反馈」列表 (一条一行, 点开是会话式的详情页,
 * 能接着补充). 现场录制时底部浮一条录制条, 切到别的标签也在, 录满上限自动结束. 照片在手机上压缩后再传, 太大的提示传不了.
 * 从哪个标签都能进: 顶栏铃铛与「?」之间的「反馈」按钮 (有新回复时带红点), 或设置分类列表里「反馈」那一行.
 * 进这一组时读一次 (`window.loadFeedback`, 由 SETTINGS_SCRIPT 调), 读完清掉「有新回复」; 页面打开时也读一次 (顶栏的红点、分类行的提示、录制条);
 * 录制中、附件在传时隔几秒再读.
 */
internal val FEEDBACK_SCRIPT = """
(function () {
  var box = document.getElementById('set-feedback');
  if (!box) return;
  // 顶栏的「反馈」(铃铛与「?」之间): 点了进设置里的这一组; 有新回复时带红点, 进过这一组就灭 (同分类行的「有新回复」)
  var headBtn = document.createElement('button');
  headBtn.type = 'button';
  headBtn.className = 'head-btn';
  headBtn.id = 'feedback-btn';
  headBtn.setAttribute('aria-label', T('反馈'));
  headBtn.title = T('反馈');
  headBtn.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="$FEEDBACK_ICON_PATH"/></svg><span class="head-dot" hidden></span>';
  document.querySelector('header').insertBefore(headBtn, document.getElementById('help-btn'));
  var headDot = headBtn.querySelector('.head-dot');
  headBtn.addEventListener('click', function () { window.goSetGroup('feedback'); });
  var KIND = { TICKET: T('故障工单'), LOGO: T('标题 logo'), ENTRY: T('对应作品') };
  var STATE = { OPEN: T('处理中'), ACCEPTED: T('已采纳'), REJECTED: T('未采纳'), CLOSED: T('已结束') };
  var TICKET_STATE = { OPEN: T('处理中'), ACCEPTED: T('已解决'), REJECTED: T('不处理'), CLOSED: T('已结束') };
  var LANG = { ja: T('日文'), zh: T('中文'), en: T('英文') };
  var LEADS = [0, 1, 3, 5];
  // 各条反馈里打到一半的字 (按 target: 0 = 新工单, 其余 = issue 号): 重画时填回去
  var texts = {};
  // last: 上次读到的状态; detail: 打开的详情 {kind, issue}; menu: 开着的「＋」菜单 {target, view}
  var last = null, seen = false, detail = null, menu = null, pollTimer = 0, recTick = 0, recBase = null, pickTarget = 0;
  /** 「刷新」: 正在查 / 这一刻之前别再点 (同电视上的一分钟限制) */
  var syncing = false, syncUntil = 0;
  var SYNC_COOLDOWN = 60000;

  function pad(n) { return ('0' + n).slice(-2); }
  function day(ms) { var d = new Date(ms); return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()); }
  function clock(ms) { var d = new Date(ms); return pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + ' ' + pad(d.getHours()) + ':' + pad(d.getMinutes()); }
  /** 日志截到的时刻: 今天的只写几点几分 */
  function until(ms) { return day(ms) === day(Date.now()) ? clock(ms).slice(-5) : clock(ms); }
  function mmss(ms) { var s = Math.max(0, Math.round(ms / 1000)); return Math.floor(s / 60) + ':' + pad(s % 60); }
  function size(b) { return b >= 1048576 ? (b / 1048576).toFixed(1) + ' MB' : Math.max(1, Math.round(b / 1024)) + ' KB'; }
  function linkify(s) {
    return esc(s).replace(/https?:\/\/[^\s<>"']+/g, function (u) { return '<a href="' + u + '" target="_blank" rel="noopener">' + u + '</a>'; });
  }
  function title(x) {
    if (x.kind === 'TICKET') return x.summary || KIND.TICKET;
    if (x.kind === 'LOGO') {
      return (x.name ? T('《{0}》的标题 logo', x.name) : T('条目 {0} 的标题 logo', x.subjectId)) +
        (x.language ? T('（{0}）', LANG[x.language] || x.language) : '');
    }
    return x.name ? T('《{0}》对应的 TMDB 作品', x.name) : T('条目 {0} 对应的 TMDB 作品', x.subjectId);
  }
  function draftOf(d, target) { return (d.drafts || {})[target] || { lead: 0, reports: [], photos: [] }; }
  /** 报告属于哪一类: health = 设备体检, network = 网络体检 (含自动的), record = 录制 */
  function reportView(r) { return r.kind === 'health' ? 'health' : (r.kind === 'network' || r.kind === 'netauto') ? 'network' : 'record'; }
  function reportLabel(r) {
    var v = reportView(r);
    return (v === 'health' ? T('设备体检') : v === 'network' ? (r.kind === 'netauto' ? T('自动网络体检') : T('网络体检'))
      : T('录制 {0} 秒', r.seconds) + (r.page ? ' · ' + r.page : '')) + ' · ' + r.time;
  }
  // 附件名 → 给人看的: log.gz = 日志, photo-2.jpg = 照片 2 (补充里的带 r<k>- 前缀)
  function fileLabel(name) {
    var n = name.replace(/^r\d+-/, ''), m = /^photo-(\d)/.exec(n);
    return m ? T('照片 {0}', m[1]) : T('日志');
  }

  // ---------------- 写反馈 (新工单与补充共用)
  function chip(text, act, target, id) {
    return '<span class="fb-chip"><span>' + esc(text) + '</span><button type="button" data-act="' + act + '" data-target="' + target + '"' +
      (id ? ' data-id="' + esc(id) + '"' : '') + ' aria-label="' + T('移除') + '">×</button></span>';
  }
  function attachments(d, target) {
    var dr = draftOf(d, target), h = '';
    if (d.recording && d.recording.target == target) h += '<span class="fb-chip rec">' + T('正在记录日志') + '</span>';
    if (dr.recorded) {
      h += chip(T('已记录日志 {0}', mmss(dr.recorded.to - dr.recorded.from)), 'unrec', target) +
        '<select data-lead="' + target + '" aria-label="' + T('日志范围') + '">' + LEADS.filter(function (n) { return n <= (d.limits || {}).maxLead; }).map(function (n) {
          return '<option value="' + n + '"' + (n === dr.lead ? ' selected' : '') + '>' +
            (n ? T('包含开始记录前 {0} 分钟的日志', n) : T('只包含记录期间的日志')) + '</option>';
        }).join('') + '</select>';
    }
    if (dr.recent) {
      h += chip(T('{0} 为止的日志', until(dr.recent.at)), 'unrecent', target) +
        '<select data-recent="' + target + '" aria-label="' + T('日志范围') + '">' + ((d.limits || {}).recentMinutes || [dr.recent.minutes]).map(function (n) {
          return '<option value="' + n + '"' + (n === dr.recent.minutes ? ' selected' : '') + '>' + (n < 60 ? T('往前 {0} 分钟', n) : T('往前 {0} 小时', n / 60)) + '</option>';
        }).join('') + '</select>';
    }
    dr.reports.forEach(function (r) { h += chip(reportLabel(r), 'detach', target, r.id); });
    dr.photos.forEach(function (p) {
      h += '<span class="fb-chip photo"><img src="api/feedback/photo/' + esc(p.id) + '" alt=""><span>' + size(p.size) + '</span>' +
        '<button type="button" data-act="unphoto" data-target="' + target + '" data-id="' + esc(p.id) + '" aria-label="' + T('移除') + '">×</button></span>';
    });
    return h ? '<div class="fb-atts">' + h + '</div>' : '';
  }
  /** 点「刚才的日志」会截多久: 附着过就照选好的长短; 日志里都带着订阅记录 */
  function recentHint(d, dr) {
    var m = dr.recent ? dr.recent.minutes : (d.limits || {}).recentDefault || 10;
    return m < 60 ? T('适用于刚发生过的问题：附上最近 {0} 分钟的日志和订阅记录', m) : T('适用于刚发生过的问题：附上最近 {0} 小时的日志和订阅记录', m / 60);
  }
  function composer(d, target) {
    var isNew = target == 0, dr = draftOf(d, target), recHere = !!(d.recording && d.recording.target == target);
    var h = isNew
      ? '<label class="f"><span>' + T('问题') + '</span><input type="text" maxlength="80" data-text="0.summary" placeholder="' +
        T('简要说明问题，如：播放 4K 视频十分钟后黑屏') + '"></label>' +
        '<label class="f"><span>' + T('描述') + '</span><textarea rows="4" maxlength="4000" data-text="0.description" placeholder="' +
        T('请描述操作步骤、实际现象，以及是否每次都会出现') + '"></textarea></label>'
      : '<textarea rows="3" maxlength="4000" data-text="' + target + '.body" placeholder="' + T('补充已尝试的方法或新发现的情况…') + '"></textarea>';
    h += attachments(d, target);
    if (isNew && !dr.recorded && !dr.recent && !recHere) {
      h += '<p class="hint">' + T('新反馈要附上日志，选一种：') + '</p><div class="fb-ways">' +
        '<button type="button" data-act="recent" data-target="0">' + T('刚才的日志') + '<small>' + recentHint(d, dr) + '</small></button>' +
        '<button type="button" data-act="rec-start" data-target="0"' + (d.recording ? ' disabled' : '') + '>' + T('记录日志') +
        '<small>' + T('适用于可以重现的问题：在电视上重现问题，附上这段日志和订阅记录') + '</small></button></div>';
    }
    return h + '<div class="fb-bar"><button type="button" class="fb-plus" data-act="plus" data-target="' + target + '" aria-label="' + T('附上') + '">+</button>' +
      '<small>' + T('日志、性能报告、照片') + '</small>' +
      '<button type="button" class="primary" data-act="send" data-target="' + target + '"' + (recHere ? ' disabled' : '') + '>' +
      (isNew ? T('提交') : T('发送')) + '</button></div>';
  }

  // ---------------- 列表
  function gist(x) {
    if (x.kind !== 'TICKET') return '';
    var parts = [], n = (x.replies || []).filter(function (r) { return r.maintainer; }).length;
    if (n) parts.push(T('{0} 条回复', n));
    if ((x.apks || []).length) parts.push(T('有测试包'));
    if ((x.pending || []).length) parts.push(x.uploading ? T('附件上传中…') : T('附件上传失败'));
    return parts.length ? ' · ' + parts.join(' · ') : '';
  }
  // 已结束的可以左滑删除 (只删这台电视上的记录); 处理中的要靠它查回复, 滑不动
  function row(x) {
    var ticket = x.kind === 'TICKET', states = ticket ? TICKET_STATE : STATE;
    var del = x.state === 'OPEN' ? '' : '<button type="button" class="sw-btn del" data-act="del" data-kind="' + x.kind + '" data-issue="' + x.issue + '">' +
      window.ICONS.trash + T('删除') + '</button>';
    return window.swRow('', del, '<div class="fb-item sw-row" data-act="open" data-kind="' + x.kind + '" data-issue="' + x.issue + '" role="button" tabindex="0">' +
      '<span class="fb-kind' + (ticket ? ' ticket' : '') + '">' + esc(KIND[x.kind] || x.kind) + '</span>' +
      '<div class="fb-main"><b>' + esc(title(x)) + '</b><small>' + esc('#' + x.issue + ' · ' + day(x.at) + gist(x)) + '</small></div>' +
      '<span class="fb-state' + (x.state === 'OPEN' ? ' open' : '') + '">' + esc(states[x.state] || x.state) +
      (x.unread ? '<span class="fb-new">' + T('新回复') + '</span>' : '') + '</span><span class="fb-go"></span></div>', 'flat');
  }
  function mainHtml(d) {
    var items = d.items || [], tickets = items.some(function (x) { return x.kind === 'TICKET' ? d.tickets : x.state === 'OPEN'; });
    var h = '<div class="card set-card"><div class="set-title">' + T('写反馈') + '</div><p class="hint">' +
      T('遇到闪退、播放出错、卡顿这类问题时，写清楚问题，附上出问题时的日志（还可以附性能报告和照片）交给维护者；回复会出现在下面「我的反馈」里。') + '</p>';
    h += d.tickets ? composer(d, 0)
      : '<div class="row"><button type="button" class="primary" disabled>' + T('提交故障反馈') + '</button></div><p class="hint">' + T('即将开放') + '</p>';
    h += '</div><div class="card set-card"><div class="fb-head"><div class="set-title">' + T('我的反馈') + '</div>' +
      (tickets ? '<small>' + (d.checkedAt ? T('{0} 更新', clock(d.checkedAt)) : '') + '</small>' +
        '<button type="button" class="fb-refresh ic" data-act="sync"' + (syncing || Date.now() < syncUntil ? ' disabled' : '') + '>' +
        window.ICONS.refresh + (syncing ? T('刷新中…') : T('刷新')) + '</button>' : '') + '</div>' +
      (items.length ? '<div class="fb-list">' + items.map(row).join('') + '</div>'
        : '<p class="hint">' + T('还没有提交过反馈。在详情页「反馈」中更改标题 logo、对应的作品，也会显示在这里。') + '</p>') +
      '<p class="hint fb-device">' + T('本机反馈编号：{0}', esc(d.device || '')) + '</p></div>';
    return h;
  }

  // ---------------- 详情页 (会话)
  var sheet = document.createElement('div');
  sheet.className = 'sheet';
  sheet.id = 'fb-sheet';
  sheet.hidden = true;
  sheet.innerHTML = '<div class="sheet-head"><button type="button" class="sheet-btn" data-act="close" aria-label="' + T('返回') + '">' +
    '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15.41 7.41 14 6l-6 6 6 6 1.41-1.41L10.83 12z"/></svg></button>' +
    '<div class="sheet-title"></div></div><div class="sheet-body"></div>';
  document.body.appendChild(sheet);
  var sheetTitle = sheet.querySelector('.sheet-title'), sheetBody = sheet.querySelector('.sheet-body');
  sheet.addEventListener('sheetclose', function () { detail = null; });
  function msg(mine, meta, html, files, pending) {
    var f = (files || []).map(function (n) {
      return '<span' + (pending.indexOf(n) >= 0 ? ' class="pending"' : '') + '>' + esc(fileLabel(n)) + '</span>';
    }).join('');
    return '<div class="fb-msg ' + (mine ? 'me' : 'them') + '"><small>' + esc(meta) + '</small>' + (html ? '<div>' + html + '</div>' : '') +
      (f ? '<div class="fb-files">' + f + '</div>' : '') + '</div>';
  }
  function detailHtml(d, x) {
    var states = x.kind === 'TICKET' ? TICKET_STATE : STATE, state = states[x.state] || x.state;
    if (x.kind !== 'TICKET') {
      return '<div class="fb-chat">' + msg(true, T('我') + ' · ' + day(x.at), esc(title(x)), [], []) +
        (x.replies || []).map(function (r) { return msg(false, T('维护者') + ' · ' + clock(Date.parse(r.at)), linkify(r.body), [], []); }).join('') + '</div>' +
        '<p class="fb-status">' + T('状态：{0}', esc(state)) + (x.joined ? ' · ' + T('同一处已有人反馈过') : '') + '</p>' +
        (x.url ? '<p class="fb-status"><a href="' + esc(x.url) + '" target="_blank" rel="noopener">' + T('在 GitHub 上看') + '</a></p>' : '');
    }
    var pending = x.pending || [];
    var h = '<div class="fb-chat">' + msg(true, T('我') + ' · ' + clock(x.at), '<b>' + esc(x.summary || '') + '</b>' + (x.description ? '\n' + linkify(x.description) : ''), x.files, pending);
    (x.replies || []).forEach(function (r) {
      h += msg(!r.maintainer, (r.maintainer ? T('维护者') : T('我')) + ' · ' + clock(Date.parse(r.at)), r.body ? linkify(r.body) : '', r.files, pending);
      // 结束了的单不给装: 关单后测试包会被删掉 (工单仓库的「关单删测试包」)
      var apks = r.maintainer && x.state === 'OPEN' ? (x.apks || []).filter(function (u) { return r.body.indexOf(u) >= 0; }) : [];
      if (apks.length) {
        h += '<div class="fb-apks">' + apks.map(function (u) {
          return '<button type="button" class="ghost" data-act="install" data-issue="' + x.issue + '" data-url="' + esc(u) + '">' +
            T('把测试包装到电视：{0}', esc(u.split('/').pop())) + '</button>';
        }).join('') + '</div>';
      }
    });
    h += '</div><p class="fb-status">' + T('状态：{0}', esc(state)) + '</p>';
    if (pending.length) {
      h += '<p class="fb-status">' + (x.uploading ? T('附件上传中…')
        : T('{0} 个附件上传失败。', pending.length) + ' <button type="button" class="fb-link" data-act="retry" data-issue="' + x.issue + '">' + T('重新上传') + '</button>') + '</p>';
    }
    h += x.state === 'OPEN' ? '<div class="fb-reply-box">' + composer(d, x.issue) + '</div>' : '<p class="hint">' + T('此反馈已关闭，无法继续补充。') + '</p>';
    return h;
  }
  function find(d, kind, issue) {
    return (d.items || []).filter(function (x) { return x.kind === kind && x.issue == issue; })[0];
  }

  // ---------------- 「＋」菜单
  var menuEl = document.createElement('div');
  menuEl.className = 'fb-menu';
  menuEl.hidden = true;
  document.body.appendChild(menuEl);
  function menuHtml(d) {
    var t = menu.target, dr = draftOf(d, t), lim = d.limits || {}, maxPhotos = lim.maxPhotos || 4;
    var head = function (text, back) {
      return '<div class="fb-menu-h">' + (back ? '<button type="button" class="sheet-btn" data-act="menu-back" aria-label="' + T('返回') + '">‹</button>' : '') +
        '<span>' + text + '</span><button type="button" class="sheet-btn" data-act="menu-close" aria-label="' + T('关闭') + '">×</button></div>';
    };
    if (menu.view === 'root') {
      var reports = d.reports || [], count = function (v) { return reports.filter(function (r) { return reportView(r) === v; }).length; };
      var item = function (act, text, sub, extra, disabled) {
        return '<button type="button" class="fb-menu-i" data-act="' + act + '"' + (disabled ? ' disabled' : '') + '><span>' + text +
          (sub ? '<small>' + sub + '</small>' : '') + '</span>' + (extra ? '<b>' + extra + '</b>' : '') + '</button>';
      };
      return '<div class="fb-menu-card">' + head(T('附上')) +
        item('recent', T('刚才的日志'), recentHint(d, dr), dr.recent ? T('重新截到现在') : '', !!(d.recording && d.recording.target == t)) +
        item('rec-start', T('记录日志'), T('开始后在电视上重现问题，再点「结束」，最长 {0} 分钟', Math.round((lim.recordMs || 300000) / 60000)),
          dr.recorded ? T('重新记录') : '', !!d.recording) +
        item('view-health', T('设备体检报告'), T('「维护 → 性能诊断」里做过的体检'), String(count('health'))) +
        item('view-network', T('网络体检报告'), T('「维护 → 性能诊断」里做过的网络体检，含自动做的'), String(count('network'))) +
        item('view-record', T('性能录制报告'), T('「维护 → 性能诊断」里录过的'), String(count('record'))) +
        item('photo', T('照片'), T('最多 {0} 张，每张压缩后不超过 {1}', maxPhotos, size(lim.photoBytes || 5242880)),
          dr.photos.length ? dr.photos.length + '/' + maxPhotos : '', dr.photos.length >= maxPhotos) + '</div>';
    }
    var list = (d.reports || []).filter(function (r) { return reportView(r) === menu.view; });
    var on = {};
    dr.reports.forEach(function (r) { on[r.id] = true; });
    var title = menu.view === 'health' ? T('设备体检报告') : menu.view === 'network' ? T('网络体检报告') : T('性能录制报告');
    return '<div class="fb-menu-card">' + head(title, true) +
      (list.length ? list.map(function (r) {
        return '<button type="button" class="fb-menu-i" data-act="toggle-report" data-id="' + esc(r.id) + '" data-on="' + (on[r.id] ? '0' : '1') + '"><span>' +
          esc(reportLabel(r)) + (r.headline ? '<small>' + esc(r.headline) + '</small>' : '') + '</span>' +
          (on[r.id] ? '<b class="on">' + T('已附上') + '</b>' : '<b>' + T('附上') + '</b>') + '</button>';
      }).join('') : '<p class="hint">' + T('还没有这类报告，请先在「设置 → 维护 → 性能诊断」中生成。') + '</p>') + '</div>';
  }

  // ---------------- 现场录制的悬浮条
  var bar = document.createElement('div');
  bar.className = 'fb-recbar';
  bar.hidden = true;
  bar.innerHTML = '<span></span><button type="button" data-act="rec-stop">' + T('结束') + '</button><button type="button" data-act="rec-cancel">' + T('放弃') + '</button>';
  document.body.appendChild(bar);
  var barText = bar.querySelector('span');
  function paintBar() {
    if (!recBase) { bar.hidden = true; clearInterval(recTick); recTick = 0; return; }
    var ms = Math.min(recBase.elapsed + Date.now() - recBase.at, recBase.max);
    barText.innerHTML = esc(T('正在记录日志 {0} / {1}', mmss(ms), mmss(recBase.max))) + '<small>' +
      esc(recBase.target == 0 ? T('新反馈：在电视上重现问题，然后点「结束」') : T('反馈 #{0} 的补充：重现问题后点「结束」', recBase.target)) + '</small>';
    bar.hidden = false;
    // 到点了服务端会按到点结束: 再读一次
    if (ms >= recBase.max && !recBase.ended) { recBase.ended = true; load(); }
  }

  // ---------------- 画
  function render(d) {
    if (!d || !d.ok) return;
    last = d;
    var items = d.items || [];
    var open = items.filter(function (x) { return x.state === 'OPEN'; }).length;
    var unread = items.filter(function (x) { return x.unread; }).length;
    headDot.hidden = !unread || seen;
    window.setNote('feedback', 0, unread ? T('有新回复') : d.recording ? T('正在记录日志') : open ? T('{0} 条处理中', open) : '', !!unread || !!d.recording);
    recBase = d.recording ? { target: d.recording.target, elapsed: d.recording.elapsed, at: Date.now(), max: (d.limits || {}).recordMs || 300000 } : null;
    // 写到一半的文字存在电视的草稿里: 这个页面还没取过的那几张单从电视上取 (刷新、换手机都接得上); 取过之后以这边输入的为准
    Object.keys(d.drafts || {}).forEach(function (t) {
      if (!(t in texts)) texts[t] = Object.assign({}, d.drafts[t].texts || {});
    });
    if (recBase && !recTick) recTick = setInterval(paintBar, 1000);
    paintBar();
    var focused = document.activeElement, focusKey = focused && focused.getAttribute ? focused.getAttribute('data-text') : null;
    // 有行左滑开着 / 正在拖时先不重画列表 (上传中、录制中每 4 秒读一次), 不然行被弹回去
    var changed = window.swBusy(box) ? false : window.setHtml(box, mainHtml(d));
    window.swPeek(box, 'feedback', '.sw-acts.r + .sw-row');
    // 从 #settings/feedback/<种类>-<单号> 进来 (电视上「在手机上补充」的二维码): 第一次读到时直接打开这张单
    if (window.pendingFeedback) {
      var want = window.pendingFeedback.split('-');
      window.pendingFeedback = null;
      if (find(d, want[0], want[1])) {
        detail = { kind: want[0], issue: want[1] };
        window.sheets.open(sheet);
        sheetBody.scrollTop = 0;
      }
    }
    if (detail) {
      var x = find(d, detail.kind, detail.issue);
      if (x) {
        sheetTitle.textContent = (x.kind === 'TICKET' ? '#' + x.issue + ' ' : '') + title(x);
        if (window.setHtml(sheetBody, detailHtml(d, x))) changed = true;
      }
    }
    if (menu) menuEl.innerHTML = menuHtml(d);
    if (changed) {
      document.querySelectorAll('[data-text]').forEach(function (el) {
        var k = el.getAttribute('data-text').split('.');
        el.value = (texts[k[0]] || {})[k[1]] || '';
      });
      if (focusKey) {
        var again = document.querySelector('[data-text="' + focusKey + '"]');
        if (again) again.focus();
      }
    }
    clearTimeout(pollTimer);
    if (d.recording || items.some(function (x) { return x.uploading; })) pollTimer = setTimeout(load, 4000);
    if (seen && unread) window.post('api/feedback/read', {}).catch(function () {});
  }
  function load() { return window.getJson('api/feedback').then(render).catch(function () {}); }
  function after(r) {
    if (r && r.message) window.toast(r.message);
    return load();
  }

  // ---------------- 照片: 手机上压缩 (长边 2048, JPEG), 太大的不传
  var picker = document.createElement('input');
  picker.type = 'file';
  picker.accept = 'image/*';
  picker.multiple = true;
  picker.hidden = true;
  document.body.appendChild(picker);
  function compress(file, side, quality) {
    return new Promise(function (resolve, reject) {
      if (!/^image\//.test(file.type || '')) { reject(T('「{0}」不是图片', file.name)); return; }
      var url = URL.createObjectURL(file), img = new Image();
      img.onload = function () {
        var k = Math.min(1, side / Math.max(img.naturalWidth, img.naturalHeight));
        var c = document.createElement('canvas');
        c.width = Math.max(1, Math.round(img.naturalWidth * k));
        c.height = Math.max(1, Math.round(img.naturalHeight * k));
        c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
        URL.revokeObjectURL(url);
        c.toBlob(function (b) { b ? resolve(b) : reject(T('无法打开「{0}」', file.name)); }, 'image/jpeg', quality);
      };
      img.onerror = function () { URL.revokeObjectURL(url); reject(T('无法打开「{0}」', file.name)); };
      img.src = url;
    });
  }
  function addPhotos(target, files) {
    var lim = (last && last.limits) || {}, max = lim.maxPhotos || 4, maxBytes = lim.photoBytes || 5242880;
    var room = max - draftOf(last || {}, target).photos.length;
    if (files.length > room) { window.toast(T('每条最多添加 {0} 张照片', max)); files = files.slice(0, Math.max(0, room)); }
    var chain = Promise.resolve();
    files.forEach(function (f) {
      chain = chain.then(function () {
        return compress(f, 2048, 0.85).then(function (b) { return b.size > maxBytes ? compress(f, 1600, 0.7) : b; }).then(function (b) {
          if (b.size > maxBytes) throw T('「{0}」压缩后仍有 {1}，超过 {2} 的上限，无法上传', f.name, size(b.size), size(maxBytes));
          return window.fetchT('api/feedback/photo?target=' + target, { method: 'POST', body: b, headers: { 'Content-Type': 'image/jpeg' } }, 60000)
            .then(function (r) { return r.json(); }).then(function (r) { if (!r.ok) throw r.message; });
        }).catch(function (e) { window.toast(typeof e === 'string' ? e : T('照片上传失败，请确认手机与电视在同一网络后重试')); });
      });
    });
    chain.then(load);
  }
  picker.addEventListener('change', function () {
    var files = [].slice.call(picker.files || []);
    picker.value = '';
    if (files.length) addPhotos(pickTarget, files);
  });

  // ---------------- 操作
  function send(target, btn) {
    var t = texts[target] || {};
    if (target == 0) {
      var s = (t.summary || '').trim(), desc = (t.description || '').trim(), dr = draftOf(last, 0), lim = last.limits || {};
      var minS = lim.minSummary || 4, minD = lim.minDescription || 5;
      if (s.length < minS) { window.toast(T('「问题」至少需要 {0} 个字', minS)); return; }
      if (Array.from(desc).length < minD) { window.toast(T('「描述」至少需要 {0} 个字，请说明操作步骤和实际现象', minD)); return; }
      if (!dr.recorded && !dr.recent) { window.toast(T('提交新反馈需要日志：问题刚发生过选「刚才的日志」，能重现选「记录日志」')); return; }
      btn.disabled = true;
      window.post('api/feedback/ticket', { summary: s, description: desc }).then(function (r) {
        btn.disabled = false;
        if (r && r.ok) dropTexts(0);
        after(r);
      }).catch(function () { btn.disabled = false; window.fail(); });
      return;
    }
    btn.disabled = true;
    window.post('api/feedback/reply', { issue: target, body: (t.body || '').trim() }).then(function (r) {
      btn.disabled = false;
      if (r && r.ok) dropTexts(target);
      after(r);
    }).catch(function () { btn.disabled = false; window.fail(); });
  }
  function closeMenu() { menu = null; menuEl.hidden = true; }
  function onClick(e) {
    if (e.currentTarget === menuEl && e.target === menuEl) { closeMenu(); return; }
    var el = e.target.closest('[data-act]');
    if (!el || el.disabled) return;
    var act = el.getAttribute('data-act'), target = el.getAttribute('data-target'), issue = el.getAttribute('data-issue');
    var call = function (path, data) { return window.post(path, data).then(after).catch(function () { window.fail(); }); };
    if (act === 'plus') { menu = { target: target, view: 'root' }; menuEl.innerHTML = menuHtml(last); menuEl.hidden = false; }
    else if (act === 'menu-close') closeMenu();
    else if (act === 'menu-back') { menu.view = 'root'; menuEl.innerHTML = menuHtml(last); }
    else if (act === 'view-health' || act === 'view-network' || act === 'view-record') { menu.view = act.substring(5); menuEl.innerHTML = menuHtml(last); }
    else if (act === 'toggle-report') call('api/feedback/attach', { target: menu.target, report: el.getAttribute('data-id'), on: el.getAttribute('data-on') });
    else if (act === 'rec-start' || act === 'recent') {
      // 卡片上的选项自己带着是哪一份, 「＋」菜单里的照菜单
      var to = target != null ? target : menu.target;
      closeMenu();
      call('api/feedback/' + (act === 'recent' ? 'recent' : 'record'), { target: to, action: act === 'recent' ? 'attach' : 'start' });
    } else if (act === 'photo') {
      pickTarget = menu.target;
      closeMenu();
      picker.click();
    } else if (act === 'rec-stop' || act === 'rec-cancel') call('api/feedback/record', { action: act === 'rec-stop' ? 'stop' : 'cancel' });
    else if (act === 'unrec') call('api/feedback/record', { target: target, action: 'remove' });
    else if (act === 'unrecent') call('api/feedback/recent', { target: target, action: 'remove' });
    else if (act === 'detach') call('api/feedback/attach', { target: target, report: el.getAttribute('data-id'), on: '0' });
    else if (act === 'unphoto') call('api/feedback/photo/remove', { target: target, id: el.getAttribute('data-id') });
    else if (act === 'send') send(target, el);
    else if (act === 'open') {
      detail = { kind: el.getAttribute('data-kind'), issue: issue };
      window.sheets.open(sheet);
      sheetBody.scrollTop = 0;
      render(last);
    } else if (act === 'close') window.sheets.close(sheet);
    else if (act === 'del') {
      var sw = el.closest('.sw');
      window.post('api/feedback/delete', { kind: el.getAttribute('data-kind'), issue: issue }).then(function (r) {
        if (!r.ok) { if (r.message) window.toast(r.message); window.swClose(sw); load(); return; }
        sw.style.height = sw.offsetHeight + 'px';
        void sw.offsetHeight;
        sw.classList.add('gone');
        setTimeout(load, 260);
      }).catch(function () { window.swClose(sw); window.fail(); });
    }
    else if (act === 'retry') call('api/feedback/retry', { issue: issue });
    else if (act === 'sync') {
      syncing = true;
      render(last);
      var done = function (r) {
        syncing = false;
        syncUntil = Date.now() + SYNC_COOLDOWN;
        setTimeout(function () { render(last); }, SYNC_COOLDOWN + 50);
        render(r && r.ok ? r : last);
      };
      window.post('api/feedback/sync', {}).then(function (r) { if (r && r.message) window.toast(r.message); done(r); }).catch(function () { done(null); window.fail(); });
    } else if (act === 'install') {
      el.disabled = true;
      window.post('api/feedback/install', { issue: issue, url: el.getAttribute('data-url') }).then(function (r) {
        el.disabled = false;
        if (r && r.message) window.toast(r.message);
        if (r && r.ok) {
          window.sheets.close(sheet);
          if (window.openSetGroup) window.openSetGroup('maintain');
        }
      }).catch(function () { el.disabled = false; window.fail(); });
    }
  }
  [box, sheet, menuEl, bar].forEach(function (root) {
    root.addEventListener('click', onClick);
    root.addEventListener('input', function (e) {
      var k = e.target.getAttribute && e.target.getAttribute('data-text');
      if (!k) return;
      k = k.split('.');
      (texts[k[0]] = texts[k[0]] || {})[k[1]] = e.target.value;
      saveText(k[0] + '.' + k[1]);
    });
    root.addEventListener('change', function (e) {
      var target = e.target.getAttribute && e.target.getAttribute('data-lead');
      if (target != null) window.post('api/feedback/lead', { target: target, minutes: e.target.value }).then(after).catch(function () { window.fail(); });
      var recent = e.target.getAttribute && e.target.getAttribute('data-recent');
      if (recent != null) window.post('api/feedback/recent', { target: recent, action: 'range', minutes: e.target.value }).then(after).catch(function () { window.fail(); });
    });
    root.addEventListener('keydown', function (e) {
      var el = e.target;
      if (el.getAttribute && el.getAttribute('data-act') === 'open' && (e.key === 'Enter' || e.key === ' ')) { e.preventDefault(); el.click(); }
    });
  });
  // 输入停下 0.8 秒存一次到电视的草稿; 切走页面 / 关掉时把还没存的立刻送出去 (sendBeacon 在页面关掉后也会发)
  var saveTimers = {};
  function sendText(key) {
    var k = key.split('.'), data = { target: k[0], field: k[1], value: (texts[k[0]] || {})[k[1]] || '' };
    if (document.hidden && navigator.sendBeacon && navigator.sendBeacon('api/feedback/text', new URLSearchParams(data))) return;
    window.post('api/feedback/text', data).catch(function () {});
  }
  function saveText(key) {
    clearTimeout(saveTimers[key]);
    saveTimers[key] = setTimeout(function () { delete saveTimers[key]; sendText(key); }, 800);
  }
  function flushTexts() {
    Object.keys(saveTimers).forEach(function (key) { clearTimeout(saveTimers[key]); delete saveTimers[key]; sendText(key); });
  }
  /** 发出去了: 这张单还没存的文字不再存 (电视上的草稿已经清掉). */
  function dropTexts(target) {
    texts[target] = {};
    Object.keys(saveTimers).forEach(function (key) {
      if (key.split('.')[0] === String(target)) { clearTimeout(saveTimers[key]); delete saveTimers[key]; }
    });
  }
  document.addEventListener('visibilitychange', function () { if (document.hidden) flushTexts(); });
  window.addEventListener('pagehide', flushTexts);
  window.loadFeedback = function () { seen = true; headDot.hidden = true; load(); };
  load();
})();
""".trimIndent()

/** 「反馈」页的文案 (见 [RemoteFeedback], 译文表见 [REMOTE_I18N_TABLE]). */
internal fun feedbackTexts() = listOf(
    RemoteText("反馈", "Feedback", "反饋", "回饋"),
    RemoteText("故障反馈，以及标题 logo、对应作品修正的处理进度", "Bug reports, and progress on title logo and matched-title corrections", "故障反饋，以及標題 logo、對應作品修正的處理進度", "故障回饋，以及標題 logo、對應作品修正的處理進度"),
    RemoteText("故障工单", "Bug ticket", "故障工單", "故障工單"),
    RemoteText("标题 logo", "Title logo", "標題 logo", "標題 logo"),
    RemoteText("对应作品", "Matched title", "對應作品", "對應作品"),
    RemoteText("处理中", "In progress", "處理中", "處理中"),
    RemoteText("已采纳", "Accepted", "已採納", "已採納"),
    RemoteText("未采纳", "Not accepted", "未採納", "未採納"),
    RemoteText("已结束", "Closed", "已結束", "已結束"),
    RemoteText("已解决", "Fixed", "已解決", "已解決"),
    RemoteText("不处理", "Won't fix", "不處理", "不處理"),
    RemoteText("《{0}》的标题 logo", "Title logo of “{0}”", "《{0}》的標題 logo", "《{0}》的標題 logo"),
    RemoteText("条目 {0} 的标题 logo", "Title logo of subject {0}", "條目 {0} 的標題 logo", "條目 {0} 的標題 logo"),
    RemoteText("《{0}》对应的 TMDB 作品", "TMDB title matched to “{0}”", "《{0}》對應的 TMDB 作品", "《{0}》對應的 TMDB 作品"),
    RemoteText("条目 {0} 对应的 TMDB 作品", "TMDB title matched to subject {0}", "條目 {0} 對應的 TMDB 作品", "條目 {0} 對應的 TMDB 作品"),
    RemoteText("同一处已有人反馈过", "Already reported by someone", "同一處已有人反饋過", "同一處已有人回饋過"),
    RemoteText("在 GitHub 上看", "View on GitHub", "在 GitHub 上看", "在 GitHub 上看"),
    RemoteText("{0} 条处理中", "{0} in progress", "{0} 條處理中", "{0} 條處理中"),
    RemoteText("有新回复", "New reply", "有新回覆", "有新回覆"),
    RemoteText("新回复", "New", "新回覆", "新回覆"),
    RemoteText("{0} 条回复", "{0} replies", "{0} 條回覆", "{0} 條回覆"),
    RemoteText("有测试包", "Test build available", "有測試包", "有測試包"),
    RemoteText("附件上传中…", "Uploading attachments…", "附件上傳中…", "附件上傳中…"),
    RemoteText("附件上传失败", "Attachments not uploaded", "附件上傳失敗", "附件上傳失敗"),
    // 写反馈
    RemoteText("写反馈", "Report a problem", "寫反饋", "寫回饋"),
    RemoteText(
        "遇到闪退、播放出错、卡顿这类问题时，写清楚问题，附上出问题时的日志（还可以附性能报告和照片）交给维护者；回复会出现在下面「我的反馈」里。",
        "When the app crashes, playback fails or things stutter, describe the problem and attach the log from when it happened (performance reports and photos too, if useful) for the maintainer. Replies show up under My feedback below.",
        "遇到閃退、播放出錯、卡頓這類問題時，寫清楚問題，附上出問題時的日誌（還可以附性能報告和照片）交給維護者；回覆會出現在下面「我的反饋」裡。",
        "遇到閃退、播放出錯、卡頓這類問題時，寫清楚問題，附上出問題時的日誌（還可以附效能報告和照片）交給維護者；回覆會出現在下面「我的回饋」裡。",
    ),
    RemoteText("提交故障反馈", "Report a bug", "提交故障反饋", "提交故障回饋"),
    RemoteText("即将开放", "Coming soon", "即將開放", "即將開放"),
    RemoteText("问题", "Problem", "問題", "問題"),
    RemoteText("简要说明问题，如：播放 4K 视频十分钟后黑屏", "In one line, e.g. the screen goes black ten minutes into a 4K video", "簡要說明問題，如：播放 4K 視頻十分鐘後黑屏", "簡要說明問題，如：播放 4K 影片十分鐘後黑屏"),
    RemoteText(
        "请描述操作步骤、实际现象，以及是否每次都会出现",
        "What you did, what you saw when it went wrong, and whether it happens every time",
        "請描述操作步驟、實際現象，以及是否每次都會出現",
        "請描述操作步驟、實際現象，以及是否每次都會出現",
    ),
    RemoteText("补充已尝试的方法或新发现的情况…", "Add a note: what you tried, anything new you noticed…", "補充已嘗試的方法或新發現的情況…", "補充已嘗試的方法或新發現的情況…"),
    RemoteText("新反馈要附上日志，选一种：", "A new report needs a log. Choose one:", "新反饋要附上日誌，選一種：", "新回饋要附上日誌，選一種："),
    RemoteText("刚才的日志", "Recent log", "剛才的日誌", "剛才的日誌"),
    RemoteText(
        "适用于刚发生过的问题：附上最近 {0} 分钟的日志和订阅记录",
        "If it just happened: attaches the log of the last {0} minutes and your subscription records",
        "適用於剛發生過的問題：附上最近 {0} 分鐘的日誌和訂閱記錄",
        "適用於剛發生過的問題：附上最近 {0} 分鐘的日誌和訂閱記錄",
    ),
    RemoteText(
        "适用于刚发生过的问题：附上最近 {0} 小时的日志和订阅记录",
        "If it just happened: attaches the log of the last {0} hours and your subscription records",
        "適用於剛發生過的問題：附上最近 {0} 小時的日誌和訂閱記錄",
        "適用於剛發生過的問題：附上最近 {0} 小時的日誌和訂閱記錄",
    ),
    RemoteText(
        "适用于可以重现的问题：在电视上重现问题，附上这段日志和订阅记录",
        "If you can make it happen again: reproduce it on the TV. Attaches that log and your subscription records",
        "適用於可以重現的問題：在電視上重現問題，附上這段日誌和訂閱記錄",
        "適用於可以重現的問題：在電視上重現問題，附上這段日誌和訂閱記錄",
    ),
    RemoteText("附上", "Attach", "附上", "附上"),
    RemoteText("日志、性能报告、照片", "Log, performance reports, photos", "日誌、性能報告、照片", "日誌、效能報告、照片"),
    RemoteText("提交", "Submit", "提交", "提交"),
    RemoteText("正在记录日志", "Recording log", "正在記錄日誌", "正在記錄日誌"),
    RemoteText("已记录日志 {0}", "Log recorded {0}", "已記錄日誌 {0}", "已記錄日誌 {0}"),
    RemoteText("{0} 为止的日志", "Log up to {0}", "{0} 為止的日誌", "{0} 為止的日誌"),
    RemoteText("往前 {0} 分钟", "Last {0} min", "往前 {0} 分鐘", "往前 {0} 分鐘"),
    RemoteText("往前 {0} 小时", "Last {0} h", "往前 {0} 小時", "往前 {0} 小時"),
    RemoteText("日志范围", "Log range", "日誌範圍", "日誌範圍"),
    RemoteText("只包含记录期间的日志", "Only the log from the recording", "只包含記錄期間的日誌", "只包含記錄期間的日誌"),
    RemoteText("包含开始记录前 {0} 分钟的日志", "Plus the log from {0} min before it", "包含開始記錄前 {0} 分鐘的日誌", "包含開始記錄前 {0} 分鐘的日誌"),
    RemoteText("照片 {0}", "Photo {0}", "照片 {0}", "照片 {0}"),
    // 「＋」菜单
    RemoteText("记录日志", "Record a log", "記錄日誌", "記錄日誌"),
    RemoteText("开始后在电视上重现问题，再点「结束」，最长 {0} 分钟", "Reproduce the problem on the TV after it starts, then tap “Stop”. Up to {0} min", "開始後在電視上重現問題，再點「結束」，最長 {0} 分鐘", "開始後在電視上重現問題，再點「結束」，最長 {0} 分鐘"),
    RemoteText("重新记录", "Record again", "重新記錄", "重新記錄"),
    RemoteText("重新截到现在", "Take again up to now", "重新截到現在", "重新截到現在"),
    RemoteText("设备体检报告", "Device check reports", "設備體檢報告", "裝置體檢報告"),
    RemoteText("「维护 → 性能诊断」里做过的体检", "Checks run under Maintenance → Performance diagnostics", "「維護 → 性能診斷」裡做過的體檢", "「維護 → 效能診斷」裡做過的體檢"),
    RemoteText("性能录制报告", "Performance recordings", "性能錄製報告", "效能錄製報告"),
    RemoteText("「维护 → 性能诊断」里录过的", "Recorded under Maintenance → Performance diagnostics", "「維護 → 性能診斷」裡錄過的", "「維護 → 效能診斷」裡錄過的"),
    RemoteText("照片", "Photos", "照片", "照片"),
    RemoteText("最多 {0} 张，每张压缩后不超过 {1}", "Up to {0}, each at most {1} after compression", "最多 {0} 張，每張壓縮後不超過 {1}", "最多 {0} 張，每張壓縮後不超過 {1}"),
    RemoteText("已附上", "Attached", "已附上", "已附上"),
    RemoteText("还没有这类报告，请先在「设置 → 维护 → 性能诊断」中生成。", "No such report yet. Run one under Settings → Maintenance → Performance diagnostics first.", "還沒有這類報告，請先在「設置 → 維護 → 性能診斷」中生成。", "還沒有這類報告，請先在「設定 → 維護 → 效能診斷」中產生。"),
    // 录制条
    RemoteText("结束", "Stop", "結束", "結束"),
    RemoteText("放弃", "Discard", "放棄", "放棄"),
    RemoteText("正在记录日志 {0} / {1}", "Recording log {0} / {1}", "正在記錄日誌 {0} / {1}", "正在記錄日誌 {0} / {1}"),
    RemoteText("新反馈：在电视上重现问题，然后点「结束」", "New report: reproduce the problem on the TV, then tap “Stop”", "新反饋：在電視上重現問題，然後點「結束」", "新回饋：在電視上重現問題，然後點「結束」"),
    RemoteText("反馈 #{0} 的补充：重现问题后点「结束」", "Note for report #{0}: tap “Stop” when done", "反饋 #{0} 的補充：重現問題後點「結束」", "回饋 #{0} 的補充：重現問題後點「結束」"),
    // 照片
    RemoteText("每条最多添加 {0} 张照片", "Up to {0} photos per message", "每條最多添加 {0} 張照片", "每條最多加入 {0} 張照片"),
    RemoteText("「{0}」不是图片", "“{0}” is not an image", "「{0}」不是圖片", "「{0}」不是圖片"),
    RemoteText("无法打开「{0}」", "Can't open “{0}”", "無法打開「{0}」", "無法開啟「{0}」"),
    RemoteText("「{0}」压缩后仍有 {1}，超过 {2} 的上限，无法上传", "“{0}” is still {1} after compression, over {2}. Can't upload it", "「{0}」壓縮後仍有 {1}，超過 {2} 的上限，無法上傳", "「{0}」壓縮後仍有 {1}，超過 {2} 的上限，無法上傳"),
    RemoteText("照片上传失败，请确认手机与电视在同一网络后重试", "The photo wasn't uploaded. Make sure the phone and TV are on the same network and try again", "照片上傳失敗，請確認手機與電視在同一網絡後重試", "照片上傳失敗，請確認手機與電視在同一網路後重試"),
    // 我的反馈 / 详情
    RemoteText("我的反馈", "My feedback", "我的反饋", "我的回饋"),
    RemoteText("{0} 更新", "Updated {0}", "{0} 更新", "{0} 更新"),
    RemoteText("刷新中…", "Refreshing…", "刷新中…", "重新整理中…"),
    RemoteText(
        "还没有提交过反馈。在详情页「反馈」中更改标题 logo、对应的作品，也会显示在这里。",
        "No feedback yet. Title logo and matched-title corrections sent from a details page's Feedback also show up here.",
        "還沒有提交過反饋。在詳情頁「反饋」中更改標題 logo、對應的作品，也會顯示在這裡。",
        "還沒有提交過回饋。在詳情頁「回饋」中更改標題 logo、對應的作品，也會顯示在這裡。",
    ),
    RemoteText("本机反馈编号：{0}", "This TV's feedback ID: {0}", "本機反饋編號：{0}", "本機回饋編號：{0}"),
    RemoteText("我", "Me", "我", "我"),
    RemoteText("维护者", "Maintainer", "維護者", "維護者"),
    RemoteText("状态：{0}", "Status: {0}", "狀態：{0}", "狀態：{0}"),
    RemoteText("把测试包装到电视：{0}", "Install test build on TV: {0}", "把測試包裝到電視：{0}", "把測試包裝到電視：{0}"),
    RemoteText("{0} 个附件上传失败。", "{0} attachments weren't uploaded.", "{0} 個附件上傳失敗。", "{0} 個附件上傳失敗。"),
    RemoteText("重新上传", "Upload again", "重新上傳", "重新上傳"),
    RemoteText("此反馈已关闭，无法继续补充。", "This report is closed and can't take more notes.", "此反饋已關閉，無法繼續補充。", "此回饋已關閉，無法繼續補充。"),
    // 服务端回的提示
    RemoteText("故障反馈尚未开放", "Bug reports aren't open yet", "故障反饋尚未開放", "故障回饋尚未開放"),
    RemoteText("另一条反馈正在记录日志，请先结束", "Another report is recording a log. Stop that one first", "另一條反饋正在記錄日誌，請先結束", "另一條回饋正在記錄日誌，請先結束"),
    RemoteText("此报告已不存在", "This report no longer exists", "此報告已不存在", "此報告已不存在"),
    RemoteText("只能删除已结束的反馈", "Only finished feedback can be deleted", "只能刪除已結束的反饋", "只能刪除已結束的回饋"),
    RemoteText("这张照片过大（{0}），无法上传，最多 {1}", "This photo is too large ({0}). The limit is {1}", "這張照片過大（{0}），無法上傳，最多 {1}", "這張照片過大（{0}），無法上傳，最多 {1}"),
    RemoteText("只能附 JPEG、PNG 或 WebP 图片", "Only JPEG, PNG or WebP images can be attached", "只能附 JPEG、PNG 或 WebP 圖片", "只能附 JPEG、PNG 或 WebP 圖片"),
    RemoteText("「问题」至少需要 {0} 个字", "Write at least {0} characters for the problem", "「問題」至少需要 {0} 個字", "「問題」至少需要 {0} 個字"),
    RemoteText("「问题」最多 {0} 个字，详细情况请写在「描述」中", "The problem can be at most {0} characters; put details in the description", "「問題」最多 {0} 個字，詳細情況請寫在「描述」中", "「問題」最多 {0} 個字，詳細情況請寫在「描述」中"),
    RemoteText(
        "「描述」至少需要 {0} 个字，请说明操作步骤和实际现象",
        "Write at least {0} characters in the description: what you did and what you saw when it went wrong",
        "「描述」至少需要 {0} 個字，請說明操作步驟和實際現象",
        "「描述」至少需要 {0} 個字，請說明操作步驟和實際現象",
    ),
    RemoteText("「描述」最多 {0} 个字", "The description can be at most {0} characters", "「描述」最多 {0} 個字", "「描述」最多 {0} 個字"),
    RemoteText("反馈已提交（#{0}），正在上传附件", "Submitted (#{0}). Uploading attachments", "反饋已提交（#{0}），正在上傳附件", "回饋已提交（#{0}），正在上傳附件"),
    RemoteText("最多 {0} 个字", "At most {0} characters", "最多 {0} 個字", "最多 {0} 個字"),
    RemoteText("已补充", "Note added", "已補充", "已補充"),
    RemoteText("无法连接反馈服务，请检查电视的网络后重试", "Can't reach the feedback service. Check the TV's network and try again", "無法連接反饋服務，請檢查電視的網絡後重試", "無法連線到回饋服務，請檢查電視的網路後重試"),
    RemoteText("部分处理结果查询失败，请检查电视的网络后重试", "Some results couldn't be checked. Check the TV's network and try again", "部分處理結果查詢失敗，請檢查電視的網絡後重試", "部分處理結果查詢失敗，請檢查電視的網路後重試"),
    RemoteText(
        "提交新反馈需要日志：问题刚发生过选「刚才的日志」，能重现选「记录日志」",
        "A new report needs a log: choose Recent log if it just happened, or Record a log if you can reproduce it",
        "提交新反饋需要日誌：問題剛發生過選「剛才的日誌」，能重現選「記錄日誌」",
        "提交新回饋需要日誌：問題剛發生過選「剛才的日誌」，能重現選「記錄日誌」",
    ),
    RemoteText("正在记录日志，请先点「结束」", "Still recording the log. Tap “Stop” first", "正在記錄日誌，請先點「結束」", "正在記錄日誌，請先點「結束」"),
    RemoteText("请输入补充说明或添加附件", "Enter a note or add an attachment first", "請輸入補充說明或添加附件", "請輸入補充說明或加入附件"),
    RemoteText("此反馈已关闭，无法继续补充", "This report is closed and can't take more notes", "此反饋已關閉，無法繼續補充", "此回饋已關閉，無法繼續補充"),
    RemoteText("提交过于频繁，请稍后重试", "Too many requests. Try again in a moment", "提交過於頻繁，請稍後重試", "提交過於頻繁，請稍後重試"),
    RemoteText("反馈服务出错，请稍后重试", "The feedback service ran into an error. Try again later", "反饋服務出錯，請稍後重試", "回饋服務出錯，請稍後重試"),
    RemoteText("这台电视暂时不能提交故障反馈", "This TV can't send bug reports for now", "這部電視暫時不能提交故障反饋", "這台電視暫時不能提交故障回饋"),
    RemoteText("还有 {0} 条反馈正在处理，处理完成后才能提交新的", "{0} reports are still in progress. Submit a new one after they're handled", "還有 {0} 條反饋正在處理，處理完成後才能提交新的", "還有 {0} 條回饋正在處理，處理完成後才能提交新的"),
    RemoteText("附件过大或过多，请减少后重试", "Attachments are too large or too many. Remove some and try again", "附件過大或過多，請減少後重試", "附件過大或過多，請減少後重試"),
    RemoteText("无法提交反馈（{0}）", "The report wasn't accepted ({0})", "無法提交反饋（{0}）", "無法提交回饋（{0}）"),
    RemoteText("正在重新上传附件", "Uploading attachments again", "正在重新上傳附件", "正在重新上傳附件"),
    RemoteText("此反馈没有待上传的附件", "This report has no attachments waiting to upload", "此反饋沒有待上傳的附件", "此回饋沒有待上傳的附件"),
    RemoteText("反馈的回复中已没有这个测试包", "This test build is no longer in the report's replies", "反饋的回覆中已沒有這個測試包", "回饋的回覆中已沒有這個測試包"),
    RemoteText(
        "测试包已交给「应用更新」，在那里下载并安装",
        "The test build was handed to App update. Download and install it there",
        "測試包已交給「應用更新」，在那裡下載並安裝",
        "測試包已交給「應用更新」，在那裡下載並安裝",
    ),
    // 「应用更新」卡片里的测试包 (见 RemoteAppUpdate.offer)
    RemoteText("测试包（反馈 #{0}）：{1}", "Test build (report #{0}): {1}", "測試包（反饋 #{0}）：{1}", "測試包（回饋 #{0}）：{1}"),
    RemoteText("下载并安装测试包", "Download and install the test build", "下載並安裝測試包", "下載並安裝測試包"),
    RemoteText(
        "测试包已不存在，请回到「反馈」页重新点「装到电视」",
        "The test build is gone. Go back to Feedback and tap “Install on TV” again",
        "測試包已不存在，請回到「反饋」頁重新點「裝到電視」",
        "測試包已不存在，請回到「回饋」頁重新點「裝到電視」",
    ),
)
