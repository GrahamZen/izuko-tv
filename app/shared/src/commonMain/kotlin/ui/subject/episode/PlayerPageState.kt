/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.subject.episode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import me.him188.ani.app.domain.tvremote.TvRemoteHandoff
import me.him188.ani.app.navigation.EpisodePageRequests
import me.him188.ani.app.navigation.NavRoutes

/**
 * 一个播放页 (返回栈里的一条) 此刻在播哪一集, 随这一条存活. 路由只写进来时那一集, 页面里换集 (选集、自动连播、跟着电视) 不改路由.
 *
 * 这一页被别的页盖住再回来时要重新认会话, 认错就会退回以前的一集、已经放着的播放器作废:
 * - 盖住的时候会话还在后台放, 可能自己换了集 (自动连播、跟着电视): 会话还在就以它此刻的一集为准 ([sessionId]);
 * - 在别处 (从播放页进的下载页、详情页…) 又点开了路由写的那一集: 回到它 ([reopened] 加一, 会话与 ViewModel 重新取), 见 [EpisodePageRequests].
 */
@Stable
class PlayerPageState internal constructor(
    episodeId: Int,
    private var seenRequest: Long?,
    reopened: Int = 0,
    /** 这一页用的会话 ([RetainedPlaybackSessionHolder.Session.id]); 不保留会话的形态没有 */
    var sessionId: Long? = null,
) {
    /** 这一页在播的一集. 页面里换了集由播放页写回来 */
    var episodeId: Int by mutableIntStateOf(episodeId)

    /** 换过集以后又被点开路由写的那一集几次. 当会话与 ViewModel 的键 */
    var reopened: Int by mutableIntStateOf(reopened)
        private set

    /** 上一次建播放器时的点开编号与接的哪台电视 (见 [onCreatePlayer]) */
    private var playedRequest: Long? = null
    private var playedMode: String? = null

    /** 这一页是这个进程里点开的 (或在这个进程里建过播放器了); 进程被回收后刚恢复出来时为 false */
    private var live = false

    /**
     * 要为第 [subjectId] 部建播放器了 (接 [mode] 那台电视, null = 在手机上播). 用户没点播放就不叫电视播: 只有刚点开的这一页、切换了「播放到电视」或换了电视的才叫;
     * 进程被回收后恢复出来的、从别的页退回来时会话已经没了的, 只跟着电视 ([TvRemoteHandoff.followNext]).
     *
     * @return 用户要播 (接电视时会叫电视播)
     */
    fun onCreatePlayer(subjectId: Int, mode: String?): Boolean {
        val wanted = live && (seenRequest != playedRequest || mode != playedMode)
        if (!wanted) TvRemoteHandoff.followNext(subjectId)
        playedRequest = seenRequest
        playedMode = mode
        live = true
        return wanted
    }

    /** 路由写的 [routeEpisodeId] 最近一次被点开的编号是 [request] */
    internal fun onRequest(request: Long?, routeEpisodeId: Int) {
        if (request != null) live = true
        if (request == null || request == seenRequest) return
        seenRequest = request
        // 本来就在播它: 接着放
        if (episodeId == routeEpisodeId) return
        episodeId = routeEpisodeId
        reopened++
    }

    internal companion object {
        val Saver: Saver<PlayerPageState, Any> = listSaver(
            save = { listOf(it.episodeId, it.seenRequest, it.reopened, it.sessionId, it.playedRequest, it.playedMode) },
            restore = {
                PlayerPageState(it[0] as Int, it[1] as Long?, it[2] as Int, it[3] as Long?).apply {
                    playedRequest = it[4] as Long?
                    playedMode = it[5] as String?
                }
            },
        )
    }
}

/** @param episodeOfSession 会话此刻在播的一集, 会话已经没了时 null (见 [RetainedPlaybackSessionHolder.episodeOf]) */
@Composable
fun rememberPlayerPageState(route: NavRoutes.EpisodeDetail, episodeOfSession: (sessionId: Long) -> Int?): PlayerPageState {
    val request = EpisodePageRequests.idOf(route)
    val page = rememberSaveable(saver = PlayerPageState.Saver) { PlayerPageState(route.episodeId, request) }
    remember(page) { page.sessionId?.let(episodeOfSession)?.let { page.episodeId = it } }
    page.onRequest(request, route.episodeId)
    return page
}
