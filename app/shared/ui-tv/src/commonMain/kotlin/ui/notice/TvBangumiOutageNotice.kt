/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.foundation.BangumiOutage
import me.him188.ani.app.domain.foundation.BangumiOutageWatch
import me.him188.ani.app.domain.notice.Notices
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_notice_bangumi_outage
import me.him188.ani.app.ui.lang.tv_notice_bangumi_outage_body
import me.him188.ani.app.ui.lang.tv_notice_bangumi_outage_body_since
import me.him188.ani.app.ui.lang.tv_notice_bangumi_outage_status_page
import me.him188.ani.app.ui.lang.tv_notice_bangumi_outage_summary
import me.him188.ani.utils.platform.currentTimeMillis
import org.koin.mp.KoinPlatform
import kotlin.time.Instant

/**
 * 「Bangumi 服务器故障」: 跟着 [BangumiOutageWatch.outage] —— 应用连不上 Bangumi、Bangumi 的服务状态站也说挂着时一条, 修好了自己消失.
 * 时间是状态站说的故障开始时刻 (不知道时用第一次看到的时刻); 右栏说明是 Bangumi 自己的问题、从几点起, 状态页的码给手机扫. 只是告知, 没有操作.
 */
internal object TvBangumiOutageNotice : TvNoticeKind {
    override val id: String = "bangumi.outage"
    override val category: TvNoticeCategory = TvNoticeCategory.Service

    override fun source(): Flow<List<Notice>>? {
        val watch = KoinPlatform.getKoin().getOrNull<BangumiOutageWatch>() ?: return null
        return watch.outage.map { outage -> listOfNotNull(outage?.let(::noticeOf)) }
    }

    internal fun noticeOf(outage: BangumiOutage): Notice = Notice(
        kind = id,
        key = id,
        atMillis = outage.sinceMillis ?: Notices.UNKNOWN_TIME,
        args = buildMap {
            put(ARG_PAGE, outage.page)
            outage.sinceMillis?.let { put(ARG_SINCE, it.toString()) }
        },
    )

    override suspend fun title(notice: Notice): String = getStringOffMain(Lang.tv_notice_bangumi_outage)

    override suspend fun summary(notice: Notice): String = getStringOffMain(Lang.tv_notice_bangumi_outage_summary)

    override fun destination(notice: Notice): TvNoticeDestination? = null

    override suspend fun detail(notice: Notice): TvNoticeDetail {
        val since = notice.args[ARG_SINCE]?.toLongOrNull()
        val body = if (since != null) {
            getStringOffMain(Lang.tv_notice_bangumi_outage_body_since, outageClockText(since, currentTimeMillis(), TimeZone.currentSystemDefault()))
        } else {
            getStringOffMain(Lang.tv_notice_bangumi_outage_body)
        }
        return TvNoticeDetail(
            body = listOf(TvNoticeParagraph(body)),
            actions = emptyList(),
            qr = notice.args[ARG_PAGE]?.let { TvNoticeQr(it, getStringOffMain(Lang.tv_notice_bangumi_outage_status_page), openOnTouch = true) },
        )
    }

    private const val ARG_PAGE = "page"
    private const val ARG_SINCE = "since"
}

/** 故障开始、恢复的时刻: 今天的写「时:分」, 更早的写「月-日 时:分」, 按 [zone] 的当地时间. */
internal fun outageClockText(millis: Long, now: Long, zone: TimeZone): String {
    val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone)
    val today = Instant.fromEpochMilliseconds(now).toLocalDateTime(zone).date
    fun Int.pad() = toString().padStart(2, '0')
    val clock = "${t.hour.pad()}:${t.minute.pad()}"
    return if (t.date == today) clock else "${t.month.number.pad()}-${t.day.pad()} $clock"
}
