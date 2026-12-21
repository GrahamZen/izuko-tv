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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.him188.ani.utils.platform.currentTimeMillis
import org.openani.mediamp.MediampPlayer
import kotlin.concurrent.Volatile

/**
 * 切换了「播放到电视」或换了一台电视后再进播放页 (或播放页开着时切换, 这一页按新的重建; 见 docs/contributing/code/tv-remote.md「中途切换」):
 * 旧播放器的进度交给新的.
 *
 * 「接哪台」用控制台地址表示, null = 在手机上播 ([rootOf]). 旧播放器从两处来: 在场的播放页登记 ([attach]) 的它的播放器与此刻在播哪一集;
 * 退出播放页后还保留在后台的会话因接的不是同一台被换掉时交出的 ([offer]). 新的播放页建播放器时 ([TvRemoteSession.open]) 拿走 ([takeOver])
 * 同一部番、接的不是同一台的那个: 旧的停下 (本机的暂停; 接电视的让那台电视暂停), 进度交给新的 —— 接电视的等这台电视播起这一集后跳过去,
 * 回本机的写进本机的播放记录, 本机开播时照它续播.
 */
object TvRemoteHandoff {
    /** 一个在场的播放页: [episodeId] 是它此刻在播哪一集 (还不知道时 null) */
    class Page(val subjectId: Int, val player: MediampPlayer, val episodeId: () -> Int?)

    /** 交过来的: 第 [episodeId] 集播到了 [positionMillis], 交之前在不在播 ([playing]) */
    data class Progress(val episodeId: Int, val positionMillis: Long, val playing: Boolean = false)

    @Volatile
    private var current: Page? = null

    fun attach(page: Page) {
        current = page
    }

    fun detach(page: Page) {
        if (current === page) current = null
    }

    /**
     * 保留会话交出来的 (见 [offer]): 第 [subjectId] 部、旧播放器 [player] 与它接的哪台 ([rootOf])、交出的进度、什么时候交的.
     * 播放页还开着时它的播放器就是这一个 ([takeOver] 里认出来, 用交出时记的: 交的时候已经停下, 再读是暂停的)
     */
    private class Offered(val subjectId: Int, val player: MediampPlayer, val root: String?, val progress: Progress?, val atMillis: Long)

    /** [player] 接的哪台电视 (控制台地址); 本机的播放器是 null */
    private fun rootOf(player: MediampPlayer): String? = (player as? TvRemotePlayer)?.console?.root

    @Volatile
    private var offered: Offered? = null

    /**
     * 保留着的会话 (退出播放页后还在后台的那一集) 因为「播放到电视」切换了、换了电视而不再接着用时 (见 RetainedPlaybackSessionHolder.openSession):
     * 停下它的播放器、记下它播到哪, 马上建起来的新播放页 ([takeOver]) 拿走.
     */
    fun offer(subjectId: Int, episodeId: Int, player: MediampPlayer) {
        val position = player.currentPositionMillis.value
        val playing = player.state.value.playWhenReady
        stop(player)
        offered = Offered(
            subjectId,
            player,
            root = rootOf(player),
            progress = Progress(episodeOf(player, episodeId) ?: episodeId, position, playing).takeIf { position > 0 },
            atMillis = currentTimeMillis(),
        )
    }

    /**
     * 新的播放页 (第 [subjectId] 部, 接 [root] 那台电视, null = 在手机上播) 建起来时调: 在场的是同一部番、接的不是同一台的旧页
     * (就是刚才切换了「播放到电视」或换了电视) 就停下它、交回它的进度; 别的情况 (没有旧页、接的同一台、别的番) 不动, 回 null.
     * 没播起来 (进度 0) 的不交进度, 照样停下.
     */
    fun takeOver(subjectId: Int, root: String?): Progress? {
        // 保留会话交出来的: 就是这一刻交的 (建新页之前), 过了一会儿还没人拿的作废
        val fromSession = offered?.takeIf {
            it.subjectId == subjectId && it.root != root && currentTimeMillis() - it.atMillis < OFFER_TTL_MILLIS
        }
        offered = null
        val page = current?.takeIf { it.subjectId == subjectId && rootOf(it.player) != root }
            ?: return fromSession?.progress
        current = null
        // 在场的播放页用的就是刚交出的那个播放器 (保留会话的播放页还开着): 已经停过, 用交出时记的 (再读一次是暂停的, 新的一接手就会停下)
        if (fromSession != null && fromSession.player === page.player) return fromSession.progress
        val episodeId = episodeOf(page.player, page.episodeId())
        val position = page.player.currentPositionMillis.value
        val playing = page.player.state.value.playWhenReady
        stop(page.player)
        return episodeId?.takeIf { position > 0 }?.let { Progress(it, position, playing) } ?: fromSession?.progress
    }

    /**
     * [player] 此刻的进度是哪一集的: 接电视的用它自己认的那一集 (换集时进度清零, 电视播起这一集读到进度才有, 见 TvRemotePlayer.endSwitch),
     * 不用播放页的 [pageEpisodeId] —— 手机上点了下一集、电视还没换过去时, 播放页已经是下一集, 进度还是上一集的. 本机的照播放页.
     */
    private fun episodeOf(player: MediampPlayer, pageEpisodeId: Int?): Int? =
        if (player is TvRemotePlayer) player.page.value?.second else pageEpisodeId

    private fun stop(player: MediampPlayer) {
        if (player is TvRemotePlayer) {
            // 旧页马上就销毁 (播放器的作用域跟着取消), 暂停不排进它的队列, 直接发. 当场关掉它: 不再读电视、系统媒体控件跟新的
            // (旧页的 ViewModel 等新页建好之后才清掉, 见 tvRemotePageViewModel).
            // 先读一下那台电视, 它在放才发: 电视在后台时收到播放器操作会把自己叫到前台, 停着的 (退到后台的电视自己会停) 再发暂停
            // 只会叫醒不再用的那台; 同一台电视上装着两个 Izuko 时, 还会把刚接手的那个挤到后台
            val console = player.console
            detached.launch { if (console.player(previous = null)?.playWhenReady == true) console.control("pause") }
            player.close()
        } else {
            player.pause()
        }
    }

    private val detached = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 保留会话交出的进度多久没人拿就作废 (正常是交出后同一帧里就建新页) */
    private const val OFFER_TTL_MILLIS = 10_000L
}
