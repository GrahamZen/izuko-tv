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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.episode.displayName
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.episode.EpisodeSession
import me.him188.ani.app.domain.episode.PlaybackStartHold
import me.him188.ani.app.domain.media.fetch.MediaFetchSession
import me.him188.ani.app.domain.media.fetch.MediaFetcherConfig
import me.him188.ani.app.domain.media.fetch.MediaSourceMediaFetcher
import me.him188.ani.app.domain.player.extension.EpisodePlayerExtensionFactory
import me.him188.ani.app.domain.player.extension.ExtensionBackgroundTaskScope
import me.him188.ani.app.domain.player.extension.PlayerExtension
import me.him188.ani.app.domain.player.extension.PlayerExtensionContext
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import org.koin.core.Koin
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.PlaybackSpeed
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 播放页在遥控模式下换掉的那几样 (EpisodeViewModel 建的时候问 [open], 不是遥控模式时为 null, 照常):
 * - 播放器: [TvRemotePlayer];
 * - 扩展: 只有 [TvRemoteExtension] (选源、记进度、标看过、自动连播都是电视的事, 手机上不做);
 * - 查询会话: [emptyFetchSession], 不查任何数据源 (选源在电视上).
 *
 * 播放页开着时切换了「播放到电视」, 这一页按新模式重建, 旧页的进度经 [TvRemoteHandoff] 交过来 (见 [open]).
 */
class TvRemoteSession private constructor(val player: TvRemotePlayer) {
    /** @param speedRequests 播放页上调的倍速 (没调过是 null), 发给电视 */
    fun extensions(speedRequests: Flow<Float?>): List<EpisodePlayerExtensionFactory<*>> = listOf(
        EpisodePlayerExtensionFactory { context, koin ->
            TvRemoteExtension(
                context,
                player,
                speedRequests,
                danmakuEnabled = koin.get<SettingsRepository>().danmakuEnabled.flow,
            )
        },
    )

    @Suppress("RedundantSuspendModifier")
    suspend fun emptyFetchSession(request: MediaFetchRequest): MediaFetchSession =
        MediaSourceMediaFetcher({ MediaFetcherConfig.Default }, mediaSources = emptyList()).newSession(request)

    companion object {
        private val logger = logger<TvRemoteSession>()

        /**
         * 第 [subjectId] 部的播放页建起来时调: 开着「播放到电视」就接电视, 否则 null (照常在本机播).
         * 是刚切换了「播放到电视」或换了电视重建的这一页 ([TvRemoteHandoff.takeOver]) 时: 接电视的记下旧页播到哪, 电视播起来后跳过去;
         * 回本机的把电视播到的位置写进本机的播放记录, 本机开播时照它续播, 电视上停着的装好也停着 ([TvRemoteHandoff.startGate]).
         */
        fun open(koin: Koin, parentCoroutineContext: CoroutineContext, subjectId: Int): TvRemoteSession? {
            val console = koin.getOrNull<TvRemoteLink>()?.activeConsole()
            val handedOver = TvRemoteHandoff.takeOver(subjectId, root = console?.root)
            val followOnly = TvRemoteHandoff.takeFollowNext(subjectId) && handedOver == null
            if (console == null) {
                handedOver?.let { progress ->
                    logger.info { "Back to the phone at episode ${progress.episodeId} ${progress.positionMillis} ms, playing=${progress.playing}" }
                    // 在电视上播着的接着播, 不算新打开的一集 (「打开时先不播放」不停它)
                    if (progress.playing) PlaybackStartHold.openedRemotely(subjectId, progress.episodeId)
                    CoroutineScope(parentCoroutineContext).launch {
                        koin.get<EpisodePlayHistoryRepository>().saveOrUpdate(progress.episodeId, progress.positionMillis, subjectId = subjectId)
                    }
                }
                return null
            }
            handedOver?.let { logger.info { "To the TV at episode ${it.episodeId} ${it.positionMillis} ms" } }
            return TvRemoteSession(
                TvRemotePlayer(console, parentCoroutineContext, sourceOf = { koin.getOrNull<TvCastSource>()?.sourceOf(it) }).also {
                    it.startAt = handedOver
                    if (followOnly) it.markFollowOnly()
                },
            )
        }

        /**
         * [player] 跟此刻接哪台电视对得上 (还没有播放器也算): 「播放到电视」开没开、接的是不是同一台 (控制台地址) 都要一样.
         * 对不上的保留会话不能接着用 (不然换了电视还在控制原来那台), 见 RetainedPlaybackSessionHolder.
         */
        fun matchesMode(koin: Koin, player: MediampPlayer?): Boolean =
            player == null || (player as? TvRemotePlayer)?.console?.root == koin.getOrNull<TvRemoteLink>()?.activeConsole()?.root
    }
}

/**
 * 遥控模式下播放页的一集: 让电视播这一集 (电视本来就在播时不动它), 之后电视换到别的 (电视上按了下一集、自动连播、
 * 网页控制台上换的、在电视上另点了一部、手机的系统媒体控件上按了上一集 / 下一集) 手机跟过去, 同网页控制台「电视播什么就是什么」:
 * 这部番的另一集就地换集, 别的番报给播放器 ([TvRemotePlayer.followTo]), 由界面那层换页 (ui 的 TvRemoteFollowEffect).
 * 播放页上调的倍速、切的弹幕开关发给电视; 这一集的番名与集交给播放器 ([TvRemotePlayer.setPageLabel], 电视上什么也没在播时系统媒体控件写它).
 *
 * 播放页换集时会先暂停播放器再换 (EpisodeFetchSelectPlayState.switchEpisode), 那一下不发给电视 ([TvRemotePlayer.beginSwitch]):
 * 跟着电视换集时电视已经在播新的一集了; 手机上换集时电视收到新的一集自己会接着播.
 */
class TvRemoteExtension(
    private val context: PlayerExtensionContext,
    private val player: TvRemotePlayer,
    private val speedRequests: Flow<Float?>,
    /** 手机上的弹幕开关 (设置里的那一项): 开页之后在手机上切了就发给电视, 不拿手机的值去改电视原来的 */
    private val danmakuEnabled: Flow<Boolean>,
) : PlayerExtension("TvRemote") {
    private val logger = logger<TvRemoteExtension>()

    override fun onStart(episodeSession: EpisodeSession, backgroundTaskScope: ExtensionBackgroundTaskScope) {
        val episodeId = episodeSession.episodeId
        player.endSwitch(context.subjectId, episodeId)
        if (player.startAt?.episodeId != episodeId) player.startAt = null
        backgroundTaskScope.launch("TvRemotePlay") {
            val startedAt = currentTimeMillis()
            val before = ensurePlaying(episodeId, startedAt)
            if (player.startAt != null) jumpToStart(episodeId, startedAt)
            // 电视换到别的了: 跟过去
            val (subjectId, next) = player.snapshot.awaitTvMovedAway(context.subjectId to episodeId, before)
            if (subjectId == context.subjectId) {
                logger.info { "TV moved to episode $next, following" }
                player.beginSwitch()
                player.markFollowOnly(next)
                context.switchEpisode(next)
            } else {
                logger.info { "TV moved to subject $subjectId episode $next, following" }
                player.followTo(subjectId, next)
            }
        }
        backgroundTaskScope.launch("TvRemotePageLabel") {
            episodeSession.infoBundleFlow.filterNotNull().collect { bundle ->
                if (bundle.episodeId != episodeId) return@collect
                player.setPageLabel(
                    TvRemotePlayer.PageLabel(
                        subjectId = context.subjectId,
                        episodeId = episodeId,
                        subjectTitle = bundle.subjectInfo.displayName,
                        episodeSort = bundle.episodeInfo.sort.toString(),
                        episodeName = bundle.episodeInfo.displayName,
                    ),
                )
            }
        }
        backgroundTaskScope.launch("TvRemoteSwitchGuard") {
            // 这一集的作用域被取消 = 播放页要换集或退出了: 接下来那一下暂停不发给电视
            try {
                awaitCancellation()
            } finally {
                player.beginSwitch()
            }
        }
        backgroundTaskScope.launch("TvRemoteSpeed") {
            speedRequests.filterNotNull().distinctUntilChanged().collect { speed ->
                player.features[PlaybackSpeed]?.set(speed)
            }
        }
        backgroundTaskScope.launch("TvRemoteDanmaku") {
            danmakuEnabled.distinctUntilChanged().drop(1).collect { enabled ->
                val result = player.console.setDanmakuEnabled(enabled)
                logger.info { "Danmaku ${if (enabled) "on" else "off"} on TV: ${result::class.simpleName}" }
            }
        }
    }

    /**
     * 电视此刻不在播这一集就让它播; 等电视换过来 (最多 [SWITCH_WAIT]) 再开始跟电视换集. 电视换成了别的 (不是这一集、也不是叫它之前那一样,
     * 比如电视接着播了这部番它自己记的那一集) 就不等了, 接着照电视的跟.
     * 电视上这一集只是退出播放页后留着的后台会话 ([TvPlayerSnapshot.background]) 也叫一次: 电视把播放页打开, 接着放.
     * @return 叫电视之前电视在播的那一样 (之后不跟回它, 见 [awaitTvMovedAway]); 电视本来就在播这一集时 null
     */
    private suspend fun ensurePlaying(episodeId: Int, startedAt: Long): TvPlayerSnapshot? {
        // 手机建来跟着电视的会话 (TvRemotePlayer.markFollowOnly): 电视上本来就是这一集, 不叫它 (后台会话也不叫回前台)
        if (player.takeFollowOnly(episodeId)) {
            logger.info { "Following the TV on subject ${context.subjectId} episode $episodeId: not asking it to play" }
            return null
        }
        val first = withTimeoutOrNull(FIRST_READ_WAIT) { player.snapshot.filterNotNull().first() }
        if (first != null && first.isShowing(context.subjectId, episodeId)) return null
        var before = first
        // 读得到电视、只有叫它播这一下没成 (电视回了错、回的读不懂) 的次数
        var failedWhileReachable = 0
        // 连不上 (电视睡着、电视上的 Izuko 退到后台读不到) 时等连上了再叫一次: 不然连上时电视还在播原来那一集, 手机会跟着它换过去
        while (true) {
            // 早就不是用户刚点的了 (点的时候电视睡着、连不上, 或手机上的应用被系统挂起过): 不叫, 电视在播什么就跟什么;
            // 用户还要播时在视频框上点「在电视上播放此集」
            if (currentTimeMillis() - startedAt > PLAY_WISH_KEEP.inWholeMilliseconds) {
                logger.info { "The TV was unreachable for too long, no longer asking it to play episode $episodeId" }
                player.startAt = null
                return null
            }
            when (val result = player.askToPlay(context.subjectId, episodeId)) {
                is TvRemoteResult.Ok -> logger.info { "Asked TV to play subject ${context.subjectId} episode $episodeId" }
                is TvRemoteResult.Rejected -> logger.warn { "TV refused to play episode $episodeId: ${result.message}" }
                TvRemoteResult.Unreachable -> {
                    // 状态读得到: 不是连不上, 是电视那边这个请求一直出错. 隔得越来越久再叫, [PLAY_ATTEMPTS] 次还不成就算了 (同电视拒了),
                    // 不一直叫下去; 用户在视频框上点「在电视上播放此集」再叫
                    if (player.reachable.value == true) {
                        failedWhileReachable++
                        if (failedWhileReachable >= PLAY_ATTEMPTS) {
                            logger.warn { "TV kept failing to play episode $episodeId ($failedWhileReachable attempts) though it answers, giving up" }
                            break
                        }
                        logger.warn { "TV failed to play episode $episodeId though it answers, retrying ($failedWhileReachable)" }
                        delay(PLAY_RETRY_DELAY * failedWhileReachable)
                        continue
                    }
                    failedWhileReachable = 0
                    logger.warn { "TV unreachable when asking to play episode $episodeId, retrying once it is back" }
                    delay(PLAY_RETRY_DELAY)
                    player.reachable.first { it == true }
                    before = player.snapshot.value
                    if (before?.isShowing(context.subjectId, episodeId) == true) return null
                    continue
                }
            }
            break
        }
        val beforeShown = before?.shownEpisode()
        withTimeoutOrNull(SWITCH_WAIT) {
            player.snapshot.filterNotNull().first { s ->
                s.isShowing(context.subjectId, episodeId) || s.shownEpisode().let { it != null && it != beforeShown }
            }
        }
        return before
    }

    /**
     * 从本机切过来的: 等电视播起这一集 (有了时长; 电视开播时先按它自己的播放记录续播) 再跳到手机播到的位置, 最多等 [SWITCH_WAIT].
     * 跳完照手机上原来的样子: 在播的让电视接着播 (电视原来停着时不会自己播), 停着的让电视停下 (电视换过来这一集时自己会播起来).
     */
    private suspend fun jumpToStart(episodeId: Int, startedAt: Long) {
        val ready = withTimeoutOrNull(SWITCH_WAIT) {
            player.snapshot.filterNotNull().first {
                it.isPlaying(context.subjectId, episodeId) && it.durationMillis > 0 && it.status == "ready"
            }
        }
        val progress = player.startAt ?: return
        player.startAt = null
        if (ready == null) {
            logger.info { "The TV did not start episode $episodeId within $SWITCH_WAIT, not jumping to the phone's position" }
            return
        }
        // 应用被系统挂起过 (刚切换就锁屏): 电视这期间一直在播, 不能拽回当时的位置
        if (currentTimeMillis() - startedAt > (PLAY_WISH_KEEP + SWITCH_WAIT * 2).inWholeMilliseconds) {
            logger.info { "Switched too long ago, not jumping episode $episodeId to the phone's position" }
            return
        }
        val target = progress.positionMillis.coerceAtMost(ready.durationMillis - END_MARGIN_MILLIS).coerceAtLeast(0)
        logger.info { "Jumping the TV to $target ms (from the phone, playing=${progress.playing})" }
        player.seekTo(target)
        if (progress.playing) player.play() else player.pause()
    }

    private fun TvPlayerSnapshot.isPlaying(subjectId: Int, episodeId: Int) =
        available && this.subjectId == subjectId && this.episodeId == episodeId

    /** 电视在播这一集, 而且播放页在电视前台 (不是退出播放页后留着的后台会话) */
    private fun TvPlayerSnapshot.isShowing(subjectId: Int, episodeId: Int) = isPlaying(subjectId, episodeId) && !background

    private companion object {
        val FIRST_READ_WAIT = 5.seconds
        val SWITCH_WAIT = 30.seconds

        /** 用户点了播放后多久内连上电视还叫它播 (点完去把电视打开); 再久就不算刚点的 */
        val PLAY_WISH_KEEP = 1.minutes

        /** 叫电视播时连不上, 隔这么久 (且又读得到电视了) 再叫 */
        val PLAY_RETRY_DELAY = 2.seconds

        /** 读得到电视而叫它播一直出错时最多叫几次 (第 n 次没成隔 n 倍 [PLAY_RETRY_DELAY] 再叫) */
        const val PLAY_ATTEMPTS = 4

        /** 跳过去的位置离片尾至少留这么多 (手机上播到了最后几秒时不直接跳到片尾) */
        const val END_MARGIN_MILLIS = 5_000L
    }
}

/**
 * 等电视上的播放页换到 [page] (subjectId, episodeId) 以外的一集, 返回那一集. 手机叫电视播 [page] 却没换成、电视还停在原来那一样上
 * ([initial] 那一刻在播的) 时不算 (不然刚点开的一集马上被拽回去), 等电视换到别的 (含先退出播放页、再播回原来那一样) 才算.
 */
internal suspend fun Flow<TvPlayerSnapshot?>.awaitTvMovedAway(page: Pair<Int, Int>, initial: TvPlayerSnapshot?): Pair<Int, Int> {
    var stale = initial?.shownEpisode()?.takeIf { it != page }
    return filterNotNull().map { it.shownEpisode() }.first { shown ->
        if (shown != stale) stale = null
        shown != null && shown != page && stale == null
    }!!
}

/** 电视上的播放页此刻是哪一集 (subjectId, episodeId); 没有播放页 / 还不知道是哪一集时 null */
private fun TvPlayerSnapshot.shownEpisode(): Pair<Int, Int>? =
    if (available) subjectId?.let { s -> episodeId?.let { s to it } } else null
