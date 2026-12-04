/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.feedback

import kotlinx.io.Buffer
import me.him188.ani.app.data.models.feedback.FeedbackKind
import me.him188.ani.app.data.models.feedback.FeedbackRecord
import me.him188.ani.app.data.models.feedback.FeedbackState
import me.him188.ani.utils.io.DigestAlgorithm
import me.him188.ani.utils.io.readAndDigest
import kotlin.time.Instant

/**
 * 工单的门铃: 维护者回复或关单后, 有开着的单的电视一小时左右就去取, 不用等每 20 小时一次的查.
 *
 * 工单仓库的「门铃」工作流 (`tools/ticket-worker/tickets-repo/.github/workflows/ring-bell.yml`) 在维护者回复、关单时,
 * 把近 30 天有维护者动作的单写进本项目仓库 release `notices` 的说明文字, 放在 HTML 注释里 (release 页面上看不到):
 * ```
 * <!-- izuko-bells
 * 2b8c72eca8081ef0 2026-12-04T10:21:33Z
 * -->
 * ```
 * 一行一张单: 摘要 ([digest]) 与维护者最后一次回复或关单的时刻 (GitHub 的时间). 摘要只有拿着这张单凭证的电视算得出, 外人对不上是哪张单, 也倒推不出凭证;
 * 不写单号、设备号、回复内容 (这个 release 是公开的).
 *
 * 加密通知问 release 信息时说明文字跟着回来 (SealedNoticesRepository.releaseNotes), 不多发请求. 开着的单里有一张的门铃比本机记的
 * 工单服务更新时间 ([FeedbackRecord.remoteUpdated], 同为 GitHub 的时间) 晚, 就是那之后维护者动过 ([rung]), 去工单服务查一次.
 * 问不了 GitHub 接口时看不到门铃, 照旧每 20 小时查.
 */
internal object FeedbackBells {
    private const val BLOCK_START = "<!-- izuko-bells"
    private const val BLOCK_END = "-->"

    /** 凭证 [token] 的门铃摘要: SHA-256("izuko-bell:" + 凭证) 的前 16 位十六进制 (同工作流的 ring_bell.py). */
    fun digest(token: String): String =
        Buffer().apply { write("izuko-bell:$token".encodeToByteArray()) }.readAndDigest(DigestAlgorithm.SHA256)
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
            .take(16)

    /** release 说明 [notes] 里的门铃: 摘要 → 时刻 (毫秒). 没有门铃那一段为空; 认不出的行跳过. */
    fun parse(notes: String): Map<String, Long> {
        val start = notes.indexOf(BLOCK_START)
        if (start < 0) return emptyMap()
        val end = notes.indexOf(BLOCK_END, start + BLOCK_START.length).takeIf { it >= 0 } ?: notes.length
        return notes.substring(start + BLOCK_START.length, end).lineSequence()
            .mapNotNull { line ->
                val parts = line.trim().split(' ')
                if (parts.size != 2) return@mapNotNull null
                val at = parseMillis(parts[1]) ?: return@mapNotNull null
                parts[0] to at
            }
            .toMap()
    }

    /** [records] 里门铃响了的: 开着、有凭证的故障工单, 门铃的时刻比本机记的更新时间晚 (还没查到过的也算). */
    fun rung(records: List<FeedbackRecord>, bells: Map<String, Long>): List<FeedbackRecord> {
        if (bells.isEmpty()) return emptyList()
        return records.filter { r ->
            val token = r.token
            if (r.kind != FeedbackKind.TICKET || r.state != FeedbackState.OPEN || token == null) return@filter false
            val bell = bells[digest(token)] ?: return@filter false
            val known = r.remoteUpdated?.let(::parseMillis)
            known == null || bell > known
        }
    }

    private fun parseMillis(iso: String): Long? = runCatching { Instant.parse(iso).toEpochMilliseconds() }.getOrNull()
}
