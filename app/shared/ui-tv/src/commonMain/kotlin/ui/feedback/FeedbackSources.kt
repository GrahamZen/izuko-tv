/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.feedback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.data.models.feedback.FeedbackLogSpec
import me.him188.ani.app.data.models.feedback.FeedbackRecords
import me.him188.ani.app.domain.feedback.FeedbackTickets
import me.him188.ani.app.domain.subscription.SubscriptionRecordStore
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.concurrent.Volatile
import kotlin.time.Instant

/**
 * 故障工单附件的来源 (见 [FeedbackTickets.Sources]): 性能报告 ([FeedbackPlatform.perfReport]), 日志 ([ReproLogBundle], 日志里是本地时间),
 * 照片 ([FeedbackPhotoStore]). 应用内的反馈弹窗与 Web 控制台共用.
 */
internal object FeedbackSources : FeedbackTickets.Sources {
    private val logger = logger<FeedbackSources>()

    @Volatile
    private var swept = false

    override fun perfRow(id: String) = FeedbackPlatform.perfReport(id)?.row

    override suspend fun buildLog(spec: FeedbackLogSpec, header: List<Pair<String, String>>): ByteArray? = withContext(Dispatchers.IO_) {
        val reports = spec.perfReports.mapNotNull(FeedbackPlatform::perfReport)
        val dir = FeedbackPlatform.logsDir()
        if (dir == null && reports.isEmpty()) return@withContext null
        // 截了日志的都带上此刻的订阅记录 (网页上的说明写了): 订阅的问题常是过了一阵才发现, 要对着记录看日志
        val subscriptions = spec.window?.let { subscriptionRecords() }
        val parts = reports.map { "# ---- 性能诊断报告 ${it.id} ----\n${it.text}" } + listOfNotNull(subscriptions?.let { "# ---- 订阅记录 ----\n$it" })
        val preface = parts.takeIf { it.isNotEmpty() }?.joinToString("\n", postfix = "\n# ---- 应用日志 ----")
        val windows = listOfNotNull(spec.window).map { w -> localTime(w.from) to localTime(w.to) }
        val bundle = ReproLogBundle.build(dir, windows, header, preface = preface)
        logger.info { "ticket log: ${reports.size} reports, ${bundle.lines} log lines, ${bundle.gzip.size} bytes gzipped, truncated=${bundle.truncated}" }
        bundle.gzip
    }

    override suspend fun photo(id: String): ByteArray? = withContext(Dispatchers.IO_) { FeedbackPhotoStore.read(id) }

    /** 此刻的订阅记录 (见 [SubscriptionRecordStore.feedbackText]); 读不出来记一行、不附 */
    private suspend fun subscriptionRecords(): String? = try {
        GlobalKoin.getOrNull<SubscriptionRecordStore>()?.feedbackText()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.warn(e) { "ticket log: reading subscription records failed" }
        null
    }

    override fun deletePhoto(id: String) = FeedbackPhotoStore.delete(id)

    /**
     * 读状态前的整理: 草稿里引用的东西不在了 (报告删了、照片没了、那段日志已经滚动删掉) 就去掉;
     * 进程里第一次读时把没人用的照片 (草稿去掉了、工单删了) 清一次.
     */
    suspend fun tidy(tickets: FeedbackTickets, current: suspend () -> FeedbackRecords) = withContext(Dispatchers.IO_) {
        val earliestLogDay = FeedbackPlatform.logsDir()?.let(ReproLogBundle::earliestRolledDay)
        tickets.pruneDrafts(
            reportExists = FeedbackPlatform::hasPerfReport,
            photoExists = { FeedbackPhotoStore.file(it) != null },
            logGone = { w -> earliestLogDay != null && localTime(w.to).date < earliestLogDay },
        )
        if (swept) return@withContext
        swept = true
        val all = current()
        FeedbackPhotoStore.sweep(
            all.drafts.flatMap { d -> d.photos.map { it.id } }.toSet() + all.items.flatMap { r -> r.uploads.mapNotNull { it.photoId } },
        )
    }

    fun localTime(millis: Long): LocalDateTime = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
}
