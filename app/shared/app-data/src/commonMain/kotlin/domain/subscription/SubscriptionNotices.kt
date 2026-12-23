/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.notice.Notices

/**
 * 订阅这边从订阅记录算出来、给通知列表的来源 (产品设计「通知」, 种类与键见 docs/contributing/code/notices.md 第 8 节; 接到 [Notices.addSource]):
 * 新作通知 (N5, [newWorksNotices]), 一个系列一条 ([newWorksKey]). 整机一份, 所有用户档看到的一样; 看过、读过照各档自己的通知记录.
 * 列的是发现以后不到 [NewWork.NOTICE_KEPT_FOR]、此刻没订阅着的几部 (见 [SubscriptionReads.newWorksToTellFlow]); 一部都不剩、关了这个系列的通知就不列.
 * 只给种类、键与参数 (系列、几部的 id 与名字), 那句话与去处在界面层的种类里.
 */
class SubscriptionNotices(private val reads: SubscriptionReads) {
    /** 此刻还要说的新作通知, 订阅变了跟着变 */
    fun newWorksNotices(): Flow<List<Notice>> =
        reads.newWorksToTellFlow.map { told -> told.map { (watch, works) -> newWorksNotice(watch, works) } }

    companion object {
        /** 系列有新作 */
        const val KIND_NEW_WORKS = "subscription.newWorks"

        /** 认系列用的那一部 ([NewWorksWatch.seriesId]) */
        const val ARG_SERIES = "series"

        /** 系列的名字 */
        const val ARG_SERIES_TITLE = "seriesTitle"

        /** 要列的几部 (先发现的在前), 逗号分隔的作品 id */
        const val ARG_SUBJECTS = "subjects"

        /** [ARG_SUBJECTS] 那几部的名字, 一行一个 (同 [ARG_SUBJECTS] 的先后) */
        const val ARG_TITLES = "titles"

        /** 系列 [seriesId] 那一条的键: 一个系列一条 */
        fun newWorksKey(seriesId: Int): String = "$KIND_NEW_WORKS:$seriesId"

        /** [watch] 那个系列的新作通知, 列 [works]; 时间是最晚发现的那一部的时刻 (又发现一部算新的) */
        internal fun newWorksNotice(watch: NewWorksWatch, works: List<NewWork>): Notice = Notice(
            kind = KIND_NEW_WORKS,
            key = newWorksKey(watch.seriesId),
            atMillis = works.maxOf { it.atMillis },
            args = mapOf(
                ARG_SERIES to watch.seriesId.toString(),
                ARG_SERIES_TITLE to watch.name,
                ARG_SUBJECTS to works.joinToString(",") { it.subjectId.toString() },
                ARG_TITLES to works.joinToString("\n") { it.name.replace('\n', ' ') },
            ),
        )

        /** [notice] 里列的几部: 作品 id 与名字 (同 [ARG_SUBJECTS] 的先后; 名字缺了的为空) */
        fun worksOf(notice: Notice): List<Pair<Int, String>> {
            val ids = notice.args[ARG_SUBJECTS].orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }
            val titles = notice.args[ARG_TITLES].orEmpty().split('\n')
            return ids.mapIndexed { index, id -> id to titles.getOrElse(index) { "" } }
        }
    }
}
