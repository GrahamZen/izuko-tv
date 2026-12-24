/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import me.him188.ani.app.domain.episode.PlaybackStartGate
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
        val progress = progressOf(subjectId, player, episodeId)
        stop(player)
        offered = Offered(subjectId, player, rootOf(player), progress, currentTimeMillis())
    }

    /** [player] (第 [subjectId] 部第 [episodeId] 集) 算不算在播: 刚切过来还没播起来的 (连着切) 照当初交给它时的, 不看它此刻的 (还没装好, 一直是停着) */
    fun isPlaying(subjectId: Int, episodeId: Int, player: MediampPlayer): Boolean =
        playingNow(player) || progressOf(subjectId, player, episodeId)?.playing == true

    private fun playingNow(player: MediampPlayer): Boolean = (player as? TvRemotePlayer)?.playingOnTv ?: player.state.value.playWhenReady

    /**
     * 新的播放页 (第 [subjectId] 部, 接 [root] 那台电视, null = 在手机上播) 建起来时调: 在场的是同一部番、接的不是同一台的旧页
     * (就是刚才切换了「播放到电视」或换了电视) 就停下它、交回它的进度; 别的情况 (没有旧页、接的同一台、别的番) 不动, 回 null.
     * 没播起来 (进度 0) 的不交进度, 照样停下; 是刚切过来还没播起来的 (连着切), 交当初交给它的那份.
     */
    fun takeOver(subjectId: Int, root: String?): Progress? {
        root?.let { TvRemoteStop.cancel(it) } // 又在这台电视上播了: 刚才切走时让它停下的作罢
        val progress = takeProgress(subjectId, root)
        handBack(subjectId, progress.takeIf { root == null })
        return progress
    }

    /** 记下交回手机的 [progress] (见 [BackOnPhone]); null = 没有 (交给了电视, 或没有进度) */
    internal fun handBack(subjectId: Int, progress: Progress?) {
        backOnPhone = progress?.let { BackOnPhone(subjectId, it, currentTimeMillis()) }
    }

    private fun takeProgress(subjectId: Int, root: String?): Progress? {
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
        val progress = progressOf(subjectId, page.player, page.episodeId())
        stop(page.player)
        return progress ?: fromSession?.progress
    }

    /** 刚交回手机的进度 (第 [subjectId] 部): 手机还没装好这一集 (进度 0) 就又切到电视时, 交出去的还是它 */
    private class BackOnPhone(val subjectId: Int, val progress: Progress, val atMillis: Long)

    @Volatile
    private var backOnPhone: BackOnPhone? = null

    /** [followNext] 记的: 哪一部、什么时候 */
    private class FollowNext(val subjectId: Int, val atMillis: Long)

    @Volatile
    private var followNext: FollowNext? = null

    /**
     * 接下来建的第 [subjectId] 部的播放页 / 会话不是用户点的播放 (进程被回收后恢复出来的播放页、退回来的播放页、跟着电视换过去的):
     * 接电视的话只跟着它, 不叫它播 ([TvRemotePlayer.markFollowOnly]). 记下之后马上就建.
     */
    fun followNext(subjectId: Int) {
        followNext = FollowNext(subjectId, currentTimeMillis())
    }

    /** 取一次就清掉 (见 [followNext]) */
    internal fun takeFollowNext(subjectId: Int): Boolean {
        val marked = followNext
        followNext = null
        return marked != null && marked.subjectId == subjectId && currentTimeMillis() - marked.atMillis < OFFER_TTL_MILLIS
    }

    /** 刚交回手机的第 [subjectId] 部在电视上是停着的: 手机上装好也停着 (见 [startGate]) */
    fun backPaused(subjectId: Int): Boolean = backOnPhone?.let { it.subjectId == subjectId && !it.progress.playing } == true

    /**
     * 新建的本机播放页 (第 [subjectId] 部, 播放器 [player], [episodeId] 是它此刻在哪一集) 装好就播之前问的: 刚从电视切回来、电视上停着的那一集装好也停着
     * (只答一次; 装好之前在手机上按了播放的照播), 别的都问 [then]. 在 [takeOver] 之后马上建.
     */
    fun startGate(subjectId: Int, player: MediampPlayer, episodeId: () -> Int, then: PlaybackStartGate): PlaybackStartGate {
        var paused: Int? = if (backPaused(subjectId)) backOnPhone?.progress?.episodeId else null
        return PlaybackStartGate {
            val stay = paused != null && paused == episodeId() && !player.state.value.playWhenReady
            paused = null
            !stay && then.admit()
        }
    }

    /** 旧的 [player] (第 [subjectId] 部, 播放页在第 [pageEpisodeId] 集) 播到哪; 没播起来时是当初交给它的那份 (见 [takeOver]), 也没有就是 null */
    private fun progressOf(subjectId: Int, player: MediampPlayer, pageEpisodeId: Int?): Progress? {
        val episodeId = episodeOf(player, pageEpisodeId) ?: return null
        // 电视还没跳到交过来的位置: 此刻的是电视自己的进度
        (player as? TvRemotePlayer)?.startAt?.takeIf { it.episodeId == episodeId }?.let { return it }
        val position = player.currentPositionMillis.value
        if (position > 0) return Progress(episodeId, position, playingNow(player))
        return backOnPhone?.takeIf {
            player !is TvRemotePlayer && it.subjectId == subjectId && it.progress.episodeId == episodeId && currentTimeMillis() - it.atMillis < BACK_ON_PHONE_TTL_MILLIS
        }?.progress
    }

    /**
     * [player] 此刻的进度是哪一集的: 接电视的用它自己认的那一集 (换集时进度清零, 电视播起这一集读到进度才有, 见 TvRemotePlayer.endSwitch),
     * 不用播放页的 [pageEpisodeId] —— 手机上点了下一集、电视还没换过去时, 播放页已经是下一集, 进度还是上一集的. 本机的照播放页.
     */
    private fun episodeOf(player: MediampPlayer, pageEpisodeId: Int?): Int? =
        if (player is TvRemotePlayer) player.page.value?.second else pageEpisodeId

    private fun stop(player: MediampPlayer) {
        if (player is TvRemotePlayer) {
            TvRemoteStop.stop(player)
            // 当场关掉它: 不再读电视、系统媒体控件跟新的 (旧页的 ViewModel 等新页建好之后才清掉, 见 tvRemotePageViewModel)
            player.close()
        } else {
            player.pause()
        }
    }

    /** 保留会话交出的进度、[followNext] 多久没人拿就作废 (正常是同一帧里就建新页) */
    private const val OFFER_TTL_MILLIS = 10_000L

    /** 交回手机的进度过了这么久手机还没播起来就不算「连着切」了 */
    private const val BACK_ON_PHONE_TTL_MILLIS = 30_000L
}
