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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.notice.Notices
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.ui.downloads.TvSubscribeHeld
import me.him188.ani.app.ui.downloads.TvSubscribeNoticeSources
import me.him188.ani.app.ui.downloads.tvSubscribeFixPause
import me.him188.ani.app.ui.downloads.tvSubscribePauseText
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_notice_subscribe_paused_held
import me.him188.ani.app.ui.lang.tv_notice_subscribe_paused_resumes

/**
 * 下载被设备、账号或网络的事挡着 (跟着状态, 产品设计「下载遇到的问题」): 存储设备没接上、放不了新缓存、空间不够、BT 服务连不上、网盘没登录或空间满、
 * 数据源都连不上, 整机的事, 每个用户档都列 (整机的下载计划有被挡着的就算, 见 TvSubscribeNoticeSources.kt). 标题同订阅页标签栏下面那一行, 下面一行写挡着
 * 几部作品几集 (这个用户档的) 与问题解决后自动继续; 去处同那一行按确定去的那一页 ([tvSubscribeFixPause]: 设置的「存储」、下载页、设置的数据源), BT 服务连不上的没有去处;
 * 解决了自己消失. 键是原因.
 */
internal object TvSubscribePausedNotice : TvNoticeKind {
    override val id: String = "subscription.paused"

    override val category: TvNoticeCategory = TvNoticeCategory.Download

    override fun source(): Flow<List<Notice>> =
        TvSubscribeNoticeSources.state.filterNotNull().map { noticesOf(it.pause, it.held) }.distinctUntilChanged()

    /** 挡着的那个原因一条, 记着挡着几部作品几集 ([held]); 什么时候起的不知道, 用第一次看到的时刻 */
    internal fun noticesOf(pause: DevicePause?, held: TvSubscribeHeld = TvSubscribeHeld()): List<Notice> =
        if (pause == null) emptyList()
        else listOf(
            Notice(
                id, "$id:${pause.name.lowercase()}", Notices.UNKNOWN_TIME,
                buildMap {
                    put(ARG_REASON, pause.name)
                    if (held.episodes > 0) {
                        put(ARG_WORKS, held.works.toString())
                        put(ARG_EPISODES, held.episodes.toString())
                    }
                },
            ),
        )

    private fun pauseOf(notice: Notice): DevicePause? =
        notice.args[ARG_REASON]?.let { name -> DevicePause.entries.firstOrNull { it.name == name } }

    override suspend fun title(notice: Notice): String? = pauseOf(notice)?.let { getStringOffMain(tvSubscribePauseText(it)) }

    /**
     * 挡着几部作品的几集, 接半句解决了自己接着做 (产品设计「设备、账号或网络挡着」: 受影响的先停下, 解决了自己接着做);
     * 这个用户档没有被挡着的集时只写后半句
     */
    override suspend fun summary(notice: Notice): String? {
        val works = notice.args[ARG_WORKS]?.toIntOrNull()
        val episodes = notice.args[ARG_EPISODES]?.toIntOrNull()
        return if (works != null && episodes != null) getStringOffMain(Lang.tv_notice_subscribe_paused_held, works, episodes)
        else getStringOffMain(Lang.tv_notice_subscribe_paused_resumes)
    }

    override fun destination(notice: Notice): TvNoticeDestination? {
        val pause = pauseOf(notice)?.takeIf { it != DevicePause.BT_SERVICE } ?: return null
        return TvNoticeDestination.Page { tvSubscribeFixPause(it, pause) }
    }

    override fun consoleHref(notice: Notice): String? = pauseOf(notice)?.let(::tvSubscribePausedConsoleHref)

    private const val ARG_REASON = "reason"
    private const val ARG_WORKS = "works"
    private const val ARG_EPISODES = "episodes"
}
