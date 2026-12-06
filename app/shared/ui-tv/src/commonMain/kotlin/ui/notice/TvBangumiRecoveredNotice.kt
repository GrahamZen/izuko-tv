/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.foundation.BangumiOutageNotices
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_notice_bangumi_recovered
import me.him188.ani.app.ui.lang.tv_notice_bangumi_recovered_body
import me.him188.ani.app.ui.lang.tv_notice_bangumi_recovered_body_since
import me.him188.ani.app.ui.lang.tv_notice_bangumi_recovered_summary
import me.him188.ani.app.ui.lang.tv_notice_duration_hours
import me.him188.ani.app.ui.lang.tv_notice_duration_hours_minutes
import me.him188.ani.app.ui.lang.tv_notice_duration_minutes
import me.him188.ani.utils.platform.currentTimeMillis

/**
 * 「Bangumi 服务器已恢复」: 消息 (app-data 的 [BangumiOutageNotices] 在状态站说好了时发, 又出故障时撤), 接在「Bangumi 服务器故障」
 * ([TvBangumiOutageNotice]) 后面. 摘要写故障持续了多久, 右栏写几点恢复、从几点起. 只是告知, 没有操作.
 */
internal object TvBangumiRecoveredNotice : TvNoticeKind {
    override val id: String = BangumiOutageNotices.RECOVERED_KIND
    override val category: TvNoticeCategory = TvNoticeCategory.Service

    override suspend fun title(notice: Notice): String = getStringOffMain(Lang.tv_notice_bangumi_recovered)

    /** 故障持续了多久; 不知道从几点起时没有摘要. */
    override suspend fun summary(notice: Notice): String? {
        val (since, recovered) = timesOf(notice)
        return since?.let { getStringOffMain(Lang.tv_notice_bangumi_recovered_summary, durationText(recovered - it)) }
    }

    override fun destination(notice: Notice): TvNoticeDestination? = null

    override suspend fun detail(notice: Notice): TvNoticeDetail {
        val (since, recovered) = timesOf(notice)
        val now = currentTimeMillis()
        val zone = TimeZone.currentSystemDefault()
        val body = if (since != null) {
            getStringOffMain(
                Lang.tv_notice_bangumi_recovered_body_since,
                outageClockText(recovered, now, zone), outageClockText(since, now, zone), durationText(recovered - since),
            )
        } else {
            getStringOffMain(Lang.tv_notice_bangumi_recovered_body, outageClockText(recovered, now, zone))
        }
        return TvNoticeDetail(body = listOf(TvNoticeParagraph(body)), actions = emptyList())
    }

    private fun timesOf(notice: Notice): Pair<Long?, Long> = Pair(
        notice.args[BangumiOutageNotices.ARG_SINCE]?.toLongOrNull(),
        notice.args[BangumiOutageNotices.ARG_RECOVERED]?.toLongOrNull() ?: notice.atMillis,
    )

    private suspend fun durationText(millis: Long): String {
        val (hours, minutes) = outageDuration(millis)
        return when {
            hours == 0 -> getStringOffMain(Lang.tv_notice_duration_minutes, minutes)
            minutes == 0 -> getStringOffMain(Lang.tv_notice_duration_hours, hours)
            else -> getStringOffMain(Lang.tv_notice_duration_hours_minutes, hours, minutes)
        }
    }
}

/** 持续了多久, 拆成「时」与「分」(按分钟四舍五入, 至少 1 分钟). */
internal fun outageDuration(millis: Long): Pair<Int, Int> {
    val totalMinutes = ((millis + 30_000) / 60_000).coerceAtLeast(1).toInt()
    return Pair(totalMinutes / 60, totalMinutes % 60)
}
