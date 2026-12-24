/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 不在这台电视上播了 (关了「播放到电视」、换了电视): 让它停下手机刚才那一集 (见 [TvRemoteHandoff]). 播放器马上就销毁, 所以不排进它的队列, 在这里发.
 * 又切回同一台电视时 ([cancel]) 不再停它.
 */
internal object TvRemoteStop {
    private val logger = logger<TvRemoteStop>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 每台电视 (控制台地址) 最近一次的 */
    private val running = MutableStateFlow<Map<String, Job>>(emptyMap())

    /** 让 [player] 接的电视停下它那一集 */
    fun stop(player: TvRemotePlayer) {
        val page = player.page.value ?: return // 还没开始这一集: 没叫过电视
        val starting = player.awaitingSwitch(page.first, page.second)
        val console = player.console
        val previous = player.lastOnPage?.takeIf { it != page }
        val job = scope.launch { console.pauseEpisode(page, starting, previous) }
        running.update { it + (console.root to job) }
    }

    /** 又要在 [root] 那台电视上播了: 还在等着停它的作罢, 不然它刚接着播又被停下 */
    fun cancel(root: String) {
        running.value[root]?.cancel()
    }

    /**
     * 电视在放 [page] (subjectId, episodeId) 就让它暂停. 先读再发: 停着的 (退到后台的电视自己会停) 再发暂停会把电视上的 Izuko 叫到前台,
     * 同一台电视上装着两个 Izuko 时还会把刚接手的那个挤到后台; 电视上播的是别的 (被别处换走了) 时不动它.
     *
     * 刚叫电视播这一集、它还在换过来 ([starting]) 时等它播起来 (最多 [startWait]) 再停: 这时发暂停不管用, 它装好以后照样会播.
     * 已经到了这一集、还在装 (查资源、BT 起得慢) 时一直等到它播起来, 最多 [LOAD_WAIT]: 点错了电视马上换一台时, 那台不会过一会儿自己播起来.
     * 手机刚换了集、电视还在放上一集 ([previous]) 时那一集也停下.
     */
    suspend fun TvRemoteConsole.pauseEpisode(
        page: Pair<Int, Int>,
        starting: Boolean,
        previous: Pair<Int, Int>? = null,
        startWait: Duration = START_WAIT,
    ) {
        withTimeoutOrNull(LOAD_WAIT) {
            val began = TimeSource.Monotonic.markNow()
            var giveUp = began + startWait
            var expecting = starting
            var pausedSince: TimeMark? = null
            while (true) {
                val s = player(previous = null)
                val loading = s != null && s.shows(page) && (s.status == "idle" || s.status == "opening")
                if (s != null && s.shows(page)) {
                    if (loading) {
                        // 装好就会播: 接着等
                        giveUp = TimeSource.Monotonic.markNow() + startWait
                        expecting = true
                    }
                    if (s.playWhenReady) {
                        logger.info { "Pausing episode ${page.second} on the TV (${s.status}): ${control("pause")::class.simpleName}" }
                        if (!loading) return@withTimeoutOrNull
                    } else if (!loading) {
                        if (!expecting) return@withTimeoutOrNull
                        // 刚叫它播就停着: 多半正从后台会话回到播放页, 还要一下才接着播, 等稳了才算真停着
                        val since = pausedSince ?: TimeSource.Monotonic.markNow().also { pausedSince = it }
                        if (!s.background && since.elapsedNow() > SETTLE) return@withTimeoutOrNull
                    }
                } else {
                    if (s != null && previous != null && s.shows(previous) && s.playWhenReady) {
                        logger.info { "Pausing the previous episode ${previous.second} on the TV: ${control("pause")::class.simpleName}" }
                    }
                    if (!expecting) return@withTimeoutOrNull // 连不上, 或者电视上是别的
                }
                if (!loading && giveUp.hasPassedNow()) return@withTimeoutOrNull
                delay(if (began.elapsedNow() < startWait) READ_INTERVAL else LOADING_READ_INTERVAL)
            }
        }
    }

    private fun TvPlayerSnapshot.shows(page: Pair<Int, Int>) =
        available && subjectId == page.first && (episodeId == null || episodeId == page.second)

    /** 等电视换到这一集并播起来最多这么久 (同 TvRemotePlayer.PLAY_REQUEST_WAIT) */
    private val START_WAIT = 20.seconds

    /** 电视还在装这一集时最多等这么久 */
    private val LOAD_WAIT = 3.minutes

    /** 电视刚到这一集上停着, 过这么久还停着就算真停着 */
    private val SETTLE = 3.seconds

    private val READ_INTERVAL = 500.milliseconds

    /** 等过 [START_WAIT] 还在装: 隔这么久读一次 */
    private val LOADING_READ_INTERVAL = 2.seconds
}
