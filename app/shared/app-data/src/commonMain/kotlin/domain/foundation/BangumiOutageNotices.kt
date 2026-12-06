/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.notice.Notices

/**
 * 「Bangumi 服务器已恢复」消息. 故障那一条跟着 [BangumiOutageWatch.outage] (界面在 ui-tv 的 TvBangumiOutageNotice), 它消失时换成这一条:
 * 弹一次提示, 看过留在「之前的」里; 下次再出故障时撤掉, 换回故障那一条 —— 同一时间列表里最多一条说 Bangumi 的.
 * 只在状态站明确说好了时发 ([BangumiOutageWatch.recoveries]); 状态站问不到、进程被收掉丢了故障时不发.
 */
object BangumiOutageNotices {
    /** 种类 id, 同 [Notice.kind]; 键也是它 (只有一条, 下次恢复替换上一次的). */
    const val RECOVERED_KIND: String = "bangumi.recovered"

    /** 参数: 故障从什么时候起 (毫秒); 不知道时没有. */
    const val ARG_SINCE: String = "since"

    /** 参数: 确认恢复的时刻 (毫秒). */
    const val ARG_RECOVERED: String = "recovered"

    fun recoveredNotice(recovery: BangumiRecovery): Notice = Notice(
        kind = RECOVERED_KIND,
        key = RECOVERED_KIND,
        atMillis = recovery.recoveredAt,
        args = buildMap {
            put(ARG_RECOVERED, recovery.recoveredAt.toString())
            recovery.sinceMillis?.let { put(ARG_SINCE, it.toString()) }
        },
    )

    /** 一直看着 [watch]: 恢复了发一条 (替换上一次的), 又出故障撤掉. */
    suspend fun follow(watch: BangumiOutageWatch, notices: Notices): Nothing = coroutineScope {
        launch { watch.outage.filterNotNull().collect { notices.retract(RECOVERED_KIND) } }
        watch.recoveries.collect { notices.post(recoveredNotice(it)) }
    }
}
