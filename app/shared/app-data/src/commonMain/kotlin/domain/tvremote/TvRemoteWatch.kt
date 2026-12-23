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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * 开着「播放到电视」时手机像开着网页控制台一样看着电视 (docs/contributing/code/tv-remote.md「常驻条与动作面板跟着电视」):
 * 手机上已经有接电视的播放器 (跟着电视的会话、播放页) 时由它读; 没有时 (没开过播放、在手机上关掉了) 由这里读 ([watch]),
 * 电视上有播放器 (播放页, 或退出播放页后留着的后台会话) 就报出那一集, 手机建一个跟着它的会话。
 *
 * 手机上「关闭」了的那一集 ([closeOnTv]) 不再跟: 电视关掉播放器要一会儿, 等电视上没了播放器、或换了别的一集才重新跟; 电视没关掉时照常跟回来。
 */
object TvRemoteWatch {
    private val logger = logger<TvRemoteWatch>()

    /** 手机上刚「关闭」的那一集: 哪台电视 (控制台地址) 的第几部第几集 */
    private class Dismissed(val root: String, val subjectId: Int, val episodeId: Int)

    @Volatile
    private var dismissed: Dismissed? = null

    private val detached = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 手机上「关闭」后电视没有关掉 ([closeOnTv]) 的原因 */
    sealed interface CloseFailure {
        /** 电视拒绝了 (电视上播的已经不是这一集、播放页没能退出等), [message] 是电视给的原因 (可能为空) */
        data class Refused(val message: String) : CloseFailure

        /** 电视上的 Izuko 太旧, 没有关闭接口 */
        data object Outdated : CloseFailure

        /** 连不上电视 */
        data object Unreachable : CloseFailure
    }

    private val _closeFailures = MutableSharedFlow<CloseFailure>(extraBufferCapacity = 4)

    /** 电视没关掉时报一次 (界面提示一句, 见 TvRemoteFollowEffect) */
    val closeFailures: SharedFlow<CloseFailure> = _closeFailures.asSharedFlow()

    /**
     * 手机上「关闭」了接电视的会话 [player] (第 [subjectId] 部第 [episodeId] 集): 手机显示的就是电视此刻的样子, 关掉就是不看了 ——
     * 电视也关掉播放器 ([TvRemoteConsole.closePlayer]), 这一集不再自动跟回来。播放器马上就关掉, 请求不排进它的队列, 直接发。
     * 电视没关掉 (拒绝、版本太旧、连不上) 时这一集照常跟回来 (电视还在放, 手机照实显示), 并报给 [closeFailures]。
     */
    fun closeOnTv(player: TvRemotePlayer, subjectId: Int, episodeId: Int) {
        closeOnTv(player.console, subjectId, episodeId)
    }

    internal fun closeOnTv(console: TvRemoteConsole, subjectId: Int, episodeId: Int): Job {
        val mark = dismiss(console.root, subjectId, episodeId)
        return detached.launch {
            val result = console.closePlayer(subjectId, episodeId)
            logger.info { "Closed the player on the TV (subject $subjectId episode $episodeId): ${result::class.simpleName}" }
            val failure = when (result) {
                is TvRemoteResult.Ok -> return@launch
                is TvRemoteResult.Rejected -> if (console.outdated.value) CloseFailure.Outdated else CloseFailure.Refused(result.message)
                TvRemoteResult.Unreachable -> CloseFailure.Unreachable
            }
            if (dismissed === mark) dismissed = null
            _closeFailures.tryEmit(failure)
        }
    }

    internal fun dismiss(root: String, subjectId: Int, episodeId: Int): Any =
        Dismissed(root, subjectId, episodeId).also { dismissed = it }

    /**
     * 一直读 [console] 那台电视 (支持长轮询时电视有变化才回, 同网页控制台开着), 电视上有一集可跟 ([followTarget]) 就报给 [onFollow] 并返回;
     * 连不上时隔 [RETRY_DELAY] 再读。调用方在手机有了接电视的播放器、退到后台、关了「播放到电视」时取消。
     */
    suspend fun watch(console: TvRemoteConsole, onFollow: (subjectId: Int, episodeId: Int) -> Unit) {
        var previous: TvPlayerSnapshot? = null
        while (true) {
            val snapshot = console.player(previous)
            if (snapshot == null) {
                previous = null
                delay(RETRY_DELAY)
                continue
            }
            previous = snapshot
            val target = followTarget(console.root, snapshot)
            if (target != null) {
                logger.info { "The TV is playing subject ${target.first} episode ${target.second}: following it" }
                onFollow(target.first, target.second)
                return
            }
            // 长轮询: 电视没变化时自己等着, 这里只隔一小下; 旧电视没有长轮询, 同网页控制台每 1.5 秒读一次
            delay(if (console.longPolling == true) LONG_POLL_GAP else POLL_INTERVAL)
        }
    }

    /** 问一次 [console] 那台电视上此刻是哪一集 (可跟的, 见 [followTarget]); null = 没有播放器, 或连不上 */
    suspend fun showingOn(console: TvRemoteConsole): Pair<Int, Int>? = console.player(null)?.let { followTarget(console.root, it) }

    /**
     * 读到 [root] 那台电视的 [snapshot] 后跟哪一集 (subjectId, episodeId); null = 不跟: 电视上没有播放器、不知道哪一集、
     * 是手机上刚关掉的那一集。电视上没了播放器、或换了别的一集时, 刚关掉的那一集作废 (之后再播它照样跟)。
     */
    internal fun followTarget(root: String, snapshot: TvPlayerSnapshot): Pair<Int, Int>? {
        val closed = dismissed?.takeIf { it.root == root }
        if (!snapshot.available) {
            if (closed != null) dismissed = null
            return null
        }
        val subjectId = snapshot.subjectId ?: return null
        val episodeId = snapshot.episodeId ?: return null
        if (closed != null) {
            if (closed.subjectId == subjectId && closed.episodeId == episodeId) return null
            dismissed = null
        }
        return subjectId to episodeId
    }

    /** 连不上电视时隔这么久再读 */
    private val RETRY_DELAY = 3.seconds

    /** 长轮询回来之后隔这么一小下再读 (同 TvRemotePlayer) */
    private val LONG_POLL_GAP = 100.milliseconds

    /** 电视没有长轮询时多久读一次 (同网页控制台) */
    private val POLL_INTERVAL = 1500.milliseconds
}
