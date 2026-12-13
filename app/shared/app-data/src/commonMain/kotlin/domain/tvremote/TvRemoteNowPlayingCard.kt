/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.subject.SubjectNsfw
import me.him188.ani.app.domain.foundation.HttpClientProvider
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.playback_history_episode_label
import me.him188.ani.app.ui.lang.touch_phone_remote_on_tv
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.StringResource
import kotlin.time.Duration.Companion.seconds

/** 系统媒体控件上那张卡的两行: [title] 番名, [subtitle] 第几集 */
class TvNowPlayingLabel(val title: String, val subtitle: String)

/**
 * 手机遥控电视时系统媒体控件 (iOS 的控制中心与锁屏 IosTvRemoteNowPlaying、安卓的媒体通知 TvRemoteMediaService) 上那张卡写什么, 两个平台共用;
 * 封面也给应用内小窗 (TvRemoteMiniVideo) 用. 照电视在播的写, 同网页控制台的锁屏控件 (手机的播放页也跟着电视换, 见 TvRemoteExtension);
 * 电视上什么也没在播 (不在播放页) 时写手机播放页这一集.
 */
object TvRemoteNowPlayingCard {
    private val logger = logger<TvRemoteNowPlayingCard>()

    /**
     * 番名与第几集: 电视在播的时候是电视给的那两行 (同网页控制台); 电视上什么也没在播时是播放页交过来的 ([TvRemotePlayer.pageLabel]);
     * 都还不知道时写「正在电视上播放」. 文案经 [strings] 读 (调用方给界面层的 getStringOffMain: 不在主线程上等资源库的锁, 这一层不直接碰资源库).
     */
    fun label(player: TvRemotePlayer, strings: suspend (StringResource, Array<out Any>) -> String): Flow<TvNowPlayingLabel> =
        combine(player.snapshot, player.pageLabel) { snapshot, pageLabel -> labelSource(snapshot, pageLabel) }
            .distinctUntilChanged()
            .map { render(it, strings) }

    /**
     * 封面 (原样的图片字节):
     * - 电视在播: 依次试电视给的候选 ([TvPlayerSnapshot.art]: 这一集的剧照, 没有就整部的横屏图, 经电视转发), 用第一张取得到的,
     *   同网页控制台的锁屏控件与播放卡片. 电视还没给候选 (第一次被问起时才去查, 几秒) 先等它 [TV_ART_WAIT], 免得先放竖封面再换成横图;
     * - 电视没给候选 / 一张都取不到: 这部番的封面 (同番剧列表那张, 见 [cover]); 电视上什么也没在播: 手机播放页那部番的封面.
     * 换集时新图到之前留着上一张 (同网页控制台: 旧图总比一块白好); 换了番而一张都取不到时不放. NSFW 作品照本机的 NSFW 设置 ([SubjectNsfw]):
     * 不是「显示」就不放 (电视那边照电视的设置, 也不给候选).
     */
    internal fun artwork(player: TvRemotePlayer): Flow<ByteArray?> = channelFlow {
        // 这两样跨过换图时的取消留下来: 上一张是哪部番的、番剧封面按番记的一份 (只记取到了的, 电视在这一集与不在之间来回时不重取)
        var shownSubject: Int? = null
        var cachedCover: Pair<Int, ByteArray>? = null
        combine(player.snapshot, player.page) { snapshot, page -> artSource(snapshot, page?.first) }
            .distinctUntilChanged()
            .collectLatest { source ->
                source ?: return@collectLatest
                if (SubjectNsfw.modeOf(source.subjectId) != NsfwMode.DISPLAY) {
                    shownSubject = source.subjectId
                    send(null)
                    return@collectLatest
                }
                val image = source.candidates.firstNotNullOfOrNull { player.console.image(it) } ?: run {
                    if (source.onTv && source.candidates.isEmpty()) delay(TV_ART_WAIT)
                    cachedCover?.takeIf { it.first == source.subjectId }?.second
                        ?: cover(source.subjectId)?.also { cachedCover = source.subjectId to it }
                }
                when {
                    image != null -> {
                        shownSubject = source.subjectId
                        send(image)
                    }

                    shownSubject != source.subjectId -> {
                        shownSubject = source.subjectId
                        send(null)
                    }
                    // 同一部番又一张都取不到: 留着上一张
                }
            }
    }

    /** 这部番的封面 (同番剧列表那张), 经应用的网络客户端取 (Bangumi 的图照应用配的线路走); 没有封面或取不到时 null. */
    private suspend fun cover(subjectId: Int): ByteArray? = try {
        withTimeoutOrNull(COVER_TIMEOUT) {
            val url = GlobalKoin.get<SubjectCollectionRepository>().subjectCollectionFlow(subjectId).first().subjectInfo.imageLarge
            if (url.isBlank()) return@withTimeoutOrNull null
            GlobalKoin.get<HttpClientProvider>().get().use {
                val response = get(url)
                if (response.status.isSuccess()) response.readRawBytes() else null
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.info { "Now playing cover of subject $subjectId not loaded: ${e.message}" }
        null
    }

    private suspend fun render(source: LabelSource, strings: suspend (StringResource, Array<out Any>) -> String): TvNowPlayingLabel = when (source) {
        is LabelSource.FromTv -> TvNowPlayingLabel(source.title, source.episode)
        is LabelSource.FromPage -> TvNowPlayingLabel(
            source.title.ifBlank { strings(Lang.touch_phone_remote_on_tv, emptyArray()) },
            // 同电视给的那一行: 「第几集」与集名之间两个空格
            listOfNotNull(source.sort.takeIf { it.isNotBlank() }?.let { strings(Lang.playback_history_episode_label, arrayOf(it)) }, source.name)
                .filter { it.isNotBlank() }
                .joinToString("  "),
        )

        LabelSource.Unknown -> TvNowPlayingLabel(strings(Lang.touch_phone_remote_on_tv, emptyArray()), "")
    }

    private val COVER_TIMEOUT = 15.seconds

    /** 电视在播这一集却还没给封面候选时, 先等它这么久再用番剧封面 (电视查剧照最多 5 秒, 见 ui-tv 的 RemoteEpisodeArt) */
    private val TV_ART_WAIT = 6.seconds
}

/** 系统控件上那两行从哪来 (见 [TvRemoteNowPlayingCard.label]) */
internal sealed interface LabelSource {
    data class FromTv(val title: String, val episode: String) : LabelSource
    data class FromPage(val title: String, val sort: String, val name: String) : LabelSource
    data object Unknown : LabelSource
}

/** [snapshot] 是电视此刻的样子, [page] 是播放页交过来的这一集 */
internal fun labelSource(snapshot: TvPlayerSnapshot?, page: TvRemotePlayer.PageLabel?): LabelSource = when {
    snapshot != null && snapshot.available && !snapshot.title.isNullOrBlank() -> LabelSource.FromTv(snapshot.title, snapshot.episodeText.orEmpty())
    page != null -> LabelSource.FromPage(page.subjectTitle, page.episodeSort, page.episodeName)
    else -> LabelSource.Unknown
}

/** 封面从哪来: 第 [subjectId] 部; [onTv] = 电视在播它, [candidates] 是电视给的候选 */
internal data class ArtSource(val subjectId: Int, val onTv: Boolean, val candidates: List<String>)

/** [snapshot] 是电视此刻的样子; [pageSubjectId] 是播放页那部番 (电视上什么也没在播时用它) */
internal fun artSource(snapshot: TvPlayerSnapshot?, pageSubjectId: Int?): ArtSource? {
    val tvSubject = snapshot?.takeIf { it.available }?.subjectId
    return when {
        tvSubject != null -> ArtSource(tvSubject, onTv = true, snapshot.art)
        pageSubjectId != null -> ArtSource(pageSubjectId, onTv = false, emptyList())
        else -> null
    }
}
