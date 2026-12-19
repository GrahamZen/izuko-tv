/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * 平台把 BT 服务再起一次 (安卓 TV 版是 app 模块 izukoTv 的 `AndroidTorrentServiceRevive`, 经 Koin 给; 没有的平台不起).
 * 服务起来时发出启动广播, 停在等那条广播上的连接接着绑上. 起了返回 true; 此刻系统不让起 (安卓 12 起应用在后台) 返回 false.
 */
fun interface TorrentServiceRevive {
    fun revive(): Boolean
}

/**
 * 订阅要着 BT 服务却一直没连上时, 隔多久再起一次: 要着而没连上满 1 分钟起第一次, 之后隔 2 分钟、5 分钟, 再往后每 5 分钟一次;
 * 连上了、不要了就从头算 (见 [reviveBtWhileStuck]).
 */
internal object BtRevivePolicy {
    private val WAITS = listOf(1.minutes, 2.minutes, 5.minutes)

    /** 已经起过 [tries] 次时, 离上一次 (还没起过时离开始等) 要隔多久再起 */
    fun waitBefore(tries: Int): Duration = WAITS[tries.coerceIn(0, WAITS.lastIndex)]
}

/**
 * [wanted] (订阅要着 BT 服务: 有没下完的 BT、开着后台运行) 而 [connected] 是 false、BT 连接那边也还在后台连着 ([connectsInBackground],
 * 见 `TorrentServiceKeepAlive`) 时, 照 [BtRevivePolicy] 调 [revive] 再起一次 BT 服务, 系统不让起的那一次也照样往后隔;
 * 连上了、不要了、连接那边停下了就停, 下次碰上从头算. 连接那边停下的那几种 (用户在通知里按了停止、前台服务在后台跑满了系统给的时长、
 * 一遍遍被系统杀掉) 不起, 等它放开 (应用回到前台); 启动停在等服务起来的那条广播上的 (没记成没连住) 连接那边照旧在连, 照样再起.
 * 订阅不用 BT 时不管 (BT 服务照应用自己的规矩起停).
 */
internal suspend fun reviveBtWhileStuck(
    wanted: Flow<Boolean>,
    connected: Flow<Boolean>,
    connectsInBackground: Flow<Boolean>,
    revive: () -> Boolean,
) {
    combine(wanted, connected, connectsInBackground) { want, up, background -> want && !up && background }
        .distinctUntilChanged()
        .collectLatest { stuck ->
            if (!stuck) return@collectLatest
            var tries = 0
            while (true) {
                delay(BtRevivePolicy.waitBefore(tries))
                val started = revive()
                tries++
                logger.info { "Subscription: the BT service is wanted but not connected, started it again (#$tries, started=$started)" }
            }
        }
}

private val logger = logger<BtRevivePolicy>()
