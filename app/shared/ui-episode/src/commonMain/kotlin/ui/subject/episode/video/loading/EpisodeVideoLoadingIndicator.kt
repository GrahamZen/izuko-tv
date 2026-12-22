/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.video.loading

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.resolver.MediaResolveDeadline
import me.him188.ani.app.domain.media.resolver.TorrentOpenProgress
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveFailure
import me.him188.ani.app.domain.mediasource.clouddrive.cloudDriveFailure
import me.him188.ani.app.domain.player.UnsupportedFormat
import me.him188.ani.app.domain.player.VideoLoadingState
import me.him188.ani.app.domain.player.downloadSpeedFlow
import me.him188.ani.app.domain.player.httpErrorStatus
import me.him188.ani.app.domain.player.isNetworkFailure
import me.him188.ani.app.domain.player.isNotVideoResponse
import me.him188.ani.app.domain.player.seekPendingFlow
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.foundation.TextWithBorder
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_episode_video_loading_auto_selecting
import me.him188.ani.app.ui.lang.subject_episode_video_loading_bt_service_starting
import me.him188.ani.app.ui.lang.subject_episode_video_loading_buffered_ahead
import me.him188.ani.app.ui.lang.subject_episode_video_loading_buffering
import me.him188.ani.app.ui.lang.subject_episode_video_loading_buffering_bt_no_speed_try_switch
import me.him188.ani.app.ui.lang.subject_episode_video_loading_buffering_bt_too_long
import me.him188.ani.app.ui.lang.subject_episode_video_loading_buffering_too_long
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_cancelled
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_drive_error
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_drive_full
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_drive_login
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_drive_share_unavailable
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_http_error
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_http_rejected
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_network_error
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_no_matching_file
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_not_video
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_resolution_timed_out
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_unknown_error
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_unsupported_media
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_web_engine_unavailable
import me.him188.ani.app.ui.lang.subject_episode_video_loading_connecting_server
import me.him188.ani.app.ui.lang.subject_episode_video_loading_decoding_bt
import me.him188.ani.app.ui.lang.subject_episode_video_loading_decoding_cloud
import me.him188.ani.app.ui.lang.subject_episode_video_loading_decoding_data
import me.him188.ani.app.ui.lang.subject_episode_video_loading_failed_prefix
import me.him188.ani.app.ui.lang.subject_episode_video_loading_needs_manual_selection
import me.him188.ani.app.ui.lang.subject_episode_video_loading_no_media
import me.him188.ani.app.ui.lang.subject_episode_video_loading_player_error
import me.him188.ani.app.ui.lang.subject_episode_video_loading_player_error_cause
import me.him188.ani.app.ui.lang.subject_episode_video_loading_preparing_elapsed
import me.him188.ani.app.ui.lang.subject_episode_video_loading_resolve_deadline
import me.him188.ani.app.ui.lang.subject_episode_video_loading_resolve_deadline_auto_switch
import me.him188.ani.app.ui.lang.subject_episode_video_loading_resolving_source
import me.him188.ani.app.ui.lang.subject_episode_video_loading_resolving_source_short
import me.him188.ani.app.ui.lang.subject_episode_video_loading_searching_sources
import me.him188.ani.app.ui.lang.subject_episode_video_loading_torrent_metadata
import me.him188.ani.app.ui.lang.subject_episode_video_loading_torrent_metadata_magnet_only
import me.him188.ani.app.ui.lang.subject_episode_video_loading_torrent_no_peers
import me.him188.ani.app.ui.lang.subject_episode_video_loading_torrent_peers
import me.him188.ani.app.ui.lang.subject_episode_video_loading_waiting_for_network
import me.him188.ani.app.ui.lang.subject_episode_video_loading_waiting_for_sources
import me.him188.ani.app.ui.lang.subject_episode_video_loading_waiting_for_sources_more
import me.him188.ani.app.ui.subject.episode.SourceSearchProgress
import me.him188.ani.app.ui.subject.episode.SourceSearchStuck
import me.him188.ani.app.videoplayer.ui.VideoLoadingIndicator
import me.him188.ani.app.videoplayer.ui.displayStateFlow
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.datasources.api.topic.FileSize.Companion.Unspecified
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.utils.platform.currentPlatform
import me.him188.ani.utils.platform.isIos
import org.jetbrains.compose.resources.stringResource
import org.openani.mediamp.ExperimentalMediampApi
import org.openani.mediamp.MediaStatus
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.Buffering
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark

/**
 * 加载提示里"进行到哪了"的细节, 都可以没有 (没有就照旧只写阶段): 选源时查了几个源、解析这一轮最多再等几秒.
 */
@Immutable
data class EpisodeLoadingDetails(
    val sourceSearch: SourceSearchProgress? = null,
    val resolveDeadline: MediaResolveDeadline? = null,
    /** 超时 / 失败后会不会自动换源: 决定倒数时要不要说「超时自动换源」. */
    val autoSwitchesOnFailure: Boolean = false,
    /** 在加载的是 BT 资源. */
    val loadingBt: Boolean = false,
    /** BT 服务已经起来了. 没起来时解析 BT 资源其实是在等它启动. */
    val btServiceConnected: Boolean = true,
    /** BT 资源在等种子信息时连上了几个节点. */
    val torrentOpen: TorrentOpenProgress? = null,
    /** 加载的 BT 资源只有磁力链接 (只有 btih, 没有种子文件、没有 tracker): 取种子信息时写明是从 BT 网络取. */
    val bareMagnet: Boolean = false,
    /** 缓冲时已经缓冲到当前位置之后多少毫秒, 不知道为 `null`. */
    val bufferedAheadMillis: Long? = null,
) {
    companion object {
        val None = EpisodeLoadingDetails()
    }
}

@Composable // see preview
fun EpisodeVideoLoadingIndicator(
    playerState: MediampPlayer,
    videoLoadingState: VideoLoadingState,
    optimizeForFullscreen: Boolean,
    modifier: Modifier = Modifier,
    details: EpisodeLoadingDetails = EpisodeLoadingDetails.None,
) {
    val state by remember(playerState) { playerState.displayStateFlow() }.collectAsStateWithLifecycle(playerState.state.value)

    val speed by remember(playerState) {
        playerState.downloadSpeedFlow()
    }.collectAsStateWithLifecycle(FileSize.Unspecified)
    val seekPending by remember(playerState) {
        if (currentPlatform().isIos()) playerState.seekPendingFlow() else flowOf(false)
    }.collectAsStateWithLifecycle(false)

    if (shouldShowVideoLoadingIndicator(videoLoadingState, state.isBuffering || seekPending, state.mediaStatus is MediaStatus.Error)) {
        // 已缓冲了多少只在缓冲 (地址交给播放器之后) 时显示, 也只在这时订阅
        val bufferedAheadMillis = if (videoLoadingState is VideoLoadingState.Succeed) {
            val bufferedAheadFlow = remember(playerState) { playerState.bufferedAheadMillisFlow() }
            bufferedAheadFlow.collectAsStateWithLifecycle(null).value
        } else {
            null
        }
        EpisodeVideoLoadingIndicator(
            videoLoadingState,
            speedProvider = { speed },
            optimizeForFullscreen = optimizeForFullscreen,
            playerError = state.mediaStatus is MediaStatus.Error,
            unsupportedFormat = unsupportedFormatOf(state.mediaStatus),
            playerErrorCause = playerErrorCauseOf(state.mediaStatus),
            modifier = modifier,
            details = details.copy(bufferedAheadMillis = bufferedAheadMillis),
        )
    }
}

fun shouldShowVideoLoadingIndicator(state: VideoLoadingState, buffering: Boolean, playerError: Boolean): Boolean =
    buffering || playerError || state !is VideoLoadingState.Succeed

/**
 * 已经缓冲到当前位置之后多少毫秒 (播放器报的已缓冲位置 - 当前位置), 按 [BUFFERED_AHEAD_STEP_MILLIS] 取整后去重:
 * 播放器上报得很勤, 不取整的话缓冲提示每报一次都要重组. 播放器不支持 [Buffering] 或报不出 (负数) 时为 `null`.
 */
@OptIn(ExperimentalMediampApi::class)
fun MediampPlayer.bufferedAheadMillisFlow(): Flow<Long?> {
    val buffering = features[Buffering] ?: return flowOf(null)
    return combine(buffering.bufferedPositionMillis, currentPositionMillis) { buffered, current ->
        if (buffered < 0) {
            null
        } else {
            (buffered - current).coerceAtLeast(0L) / BUFFERED_AHEAD_STEP_MILLIS * BUFFERED_AHEAD_STEP_MILLIS
        }
    }.distinctUntilChanged()
}

@Composable
fun EpisodeVideoLoadingIndicator(
    state: VideoLoadingState,
    speedProvider: () -> FileSize,
    optimizeForFullscreen: Boolean,
    playerError: Boolean = false,
    /** 播放器报错的原因是设备放不了这个视频的编码格式时是哪种, 提示里说清楚 */
    unsupportedFormat: UnsupportedFormat? = null,
    /** 播放器报错时认得出的原因 (见 [playerErrorCauseOf]), 提示里写上 */
    playerErrorCause: String? = null,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.labelLarge,
    details: EpisodeLoadingDetails = EpisodeLoadingDetails.None,
) {
    val playerErrorText = stringResource(Lang.subject_episode_video_loading_player_error)
    val autoSelectingText = stringResource(Lang.subject_episode_video_loading_auto_selecting)
    val resolvingSourceText = stringResource(Lang.subject_episode_video_loading_resolving_source)
    val decodingDataText = stringResource(Lang.subject_episode_video_loading_decoding_data)
    val decodingBtText = stringResource(Lang.subject_episode_video_loading_decoding_bt)
    val decodingCloudText = stringResource(Lang.subject_episode_video_loading_decoding_cloud)
    val bufferingText = stringResource(Lang.subject_episode_video_loading_buffering)
    val bufferingBtTooLongText = stringResource(Lang.subject_episode_video_loading_buffering_bt_too_long)
    val bufferingNoSpeedTrySwitchText =
        stringResource(Lang.subject_episode_video_loading_buffering_bt_no_speed_try_switch)
    val bufferingTooLongText = stringResource(Lang.subject_episode_video_loading_buffering_too_long)
    val failedPrefix = stringResource(Lang.subject_episode_video_loading_failed_prefix)
    val causeLabels = videoLoadingCauseLabels()
    val sourceSearch = details.sourceSearch.takeIf { state == VideoLoadingState.Initial }
    // 选源时画定量的环 (查完几个源); 查完却没选中时不画 —— 那时已经不是在等了
    val searching = sourceSearch?.takeIf { it.stuck == null && it.total > 0 }
    VideoLoadingIndicator(
        showProgress = state is VideoLoadingState.Progressing || searching != null,
        progress = searching?.let { search -> { search.finished.toFloat() / search.total } },
        text = {
            if (playerError) {
                val text = unsupportedFormat?.let { unsupportedFormatError(it) }
                    ?: playerErrorCause?.let { stringResource(Lang.subject_episode_video_loading_player_error_cause, it) }
                    ?: playerErrorText
                TextWithBorder(text, color = MaterialTheme.colorScheme.error)
                return@VideoLoadingIndicator
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                when (state) {
                    VideoLoadingState.Initial -> {
                        if (sourceSearch != null) {
                            SourceSearchText(sourceSearch)
                        } else {
                            TextWithBorder(autoSelectingText)
                        }
                    }

                    VideoLoadingState.ResolvingSource -> {
                        val deadline = details.resolveDeadline
                        when {
                            // 解析 BT 资源先要等 BT 服务起来 (第一次十几秒), 这时说「正在解析资源链接」是假话
                            details.loadingBt && !details.btServiceConnected -> TextWithBorder(
                                stringResource(Lang.subject_episode_video_loading_bt_service_starting),
                                textAlign = TextAlign.Center,
                            )

                            deadline != null -> ResolveDeadlineText(deadline, details.autoSwitchesOnFailure)

                            else -> TextWithBorder(
                                resolvingSourceText,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    is VideoLoadingState.DecodingData -> {
                        val engineKey = state.engineKey
                        val torrentOpen = details.torrentOpen
                        when {
                            // 云盘按需取流, 没有等种子信息、找节点这一步
                            engineKey != null && !engineKey.isCloud && torrentOpen != null -> TorrentMetadataText(torrentOpen, details.bareMagnet)
                            engineKey != null && !engineKey.isCloud -> TextWithBorder(
                                if (details.bareMagnet) stringResource(Lang.subject_episode_video_loading_torrent_metadata_magnet_only) else decodingBtText,
                                textAlign = TextAlign.Center,
                            )
                            engineKey != null -> PreparingVideoText(state, decodingCloudText, speedProvider)
                            else -> PreparingVideoText(state, decodingDataText, speedProvider)
                        }
                    }

                    is VideoLoadingState.Succeed -> {
                        var tooLong by rememberSaveable {
                            mutableStateOf(false)
                        }
                        val speed by remember { derivedStateOf(speedProvider) }
                        val speedIsZero by remember { derivedStateOf { speed == FileSize.Zero } }
                        if (speedIsZero) {
                            LaunchedEffect(true) {
                                delay(15.seconds)
                                tooLong = true
                            }
                        }
                        val bufferedAheadText = details.bufferedAheadMillis?.let {
                            stringResource(Lang.subject_episode_video_loading_buffered_ahead, formatTenthsOfSecond(it))
                        }
                        val bufferedAhead by rememberUpdatedState(bufferedAheadText)
                        val text by remember {
                            derivedStateOf {
                                buildString {
                                    append(bufferingText)
                                    // 第二行: 已缓冲多少 · 下载速度 (各自可能不知道)
                                    val speedText = if (speed != FileSize.Unspecified) "$speed/s" else null
                                    val progressLine = listOfNotNull(bufferedAhead, speedText).joinToString(" · ")
                                    if (progressLine.isNotEmpty()) {
                                        appendLine()
                                        append(progressLine)
                                    }

                                    if (tooLong) {
                                        appendLine()
                                        // 云盘和 WEB 一样是按需取流, 没有找节点这一步要解释, 用通用文案.
                                        val engineKey = state.engineKey
                                        if (engineKey != null && !engineKey.isCloud) {
                                            append(bufferingBtTooLongText)
                                            appendLine()
                                            append(bufferingNoSpeedTrySwitchText)
                                        } else {
                                            append(bufferingTooLongText)
                                        }
                                    }
                                }
                            }
                        }

                        TextWithBorder(text, textAlign = TextAlign.Center)
                    }

                    VideoLoadingState.WaitingForNetwork -> {
                        TextWithBorder(
                            stringResource(Lang.subject_episode_video_loading_waiting_for_network),
                            textAlign = TextAlign.Center,
                        )
                    }

                    is VideoLoadingState.Failed -> {
                        TextWithBorder(
                            "$failedPrefix${renderCause(state, causeLabels)}",
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        },
        modifier = modifier,
        textStyle = textStyle,
    )
}

/**
 * 选源时那行字: 查了几个源、找到几条; 查得慢时点名还在等的源; 全部查完却没选中时说清是没结果还是要手选.
 */
@Composable
private fun SourceSearchText(search: SourceSearchProgress) {
    // 查得慢才点名: 一般两三秒就全回来了, 一开始就列名字只是晃眼 (被墙的源要等满 60 秒连接超时)
    var showPending by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SOURCE_SEARCH_NAME_PENDING_AFTER)
        showPending = true
    }
    // 查完没选中要稳一会儿才说: 全部查完到自动选源拿主意之间有一瞬, 那时说「请手动选择」是误报
    var stuck by remember { mutableStateOf<SourceSearchStuck?>(null) }
    LaunchedEffect(search.stuck) {
        stuck = null
        val next = search.stuck ?: return@LaunchedEffect
        delay(SOURCE_SEARCH_STUCK_SETTLE)
        stuck = next
    }
    val text = when (stuck) {
        SourceSearchStuck.NoMedia -> stringResource(Lang.subject_episode_video_loading_no_media, search.total)
        SourceSearchStuck.NeedsManualSelection ->
            stringResource(Lang.subject_episode_video_loading_needs_manual_selection, search.found)

        null -> {
            val progressLine = stringResource(
                Lang.subject_episode_video_loading_searching_sources,
                search.finished,
                search.total,
                search.found,
            )
            val names = search.pendingNames.joinToString(" / ")
            val more = search.pendingCount - search.pendingNames.size
            val pendingLine = when {
                !showPending || search.pendingNames.isEmpty() -> null
                more > 0 -> stringResource(Lang.subject_episode_video_loading_waiting_for_sources_more, names, more)
                else -> stringResource(Lang.subject_episode_video_loading_waiting_for_sources, names)
            }
            if (pendingLine == null) progressLine else "$progressLine\n$pendingLine"
        }
    }
    TextWithBorder(
        text,
        color = if (stuck == SourceSearchStuck.NoMedia) MaterialTheme.colorScheme.error else Color.Unspecified,
        textAlign = TextAlign.Center,
    )
}

/** 解析时那两行: 正在解析 + 这一轮最多再等几秒 (会自动换源的话一并说). */
@Composable
private fun ResolveDeadlineText(deadline: MediaResolveDeadline, autoSwitchesOnFailure: Boolean) {
    var remainingSeconds by remember(deadline) { mutableIntStateOf(deadline.remainingWholeSeconds()) }
    LaunchedEffect(deadline) {
        while (true) {
            remainingSeconds = deadline.remainingWholeSeconds()
            delay(RESOLVE_COUNTDOWN_TICK)
        }
    }
    val title = stringResource(Lang.subject_episode_video_loading_resolving_source_short)
    val countdown = if (autoSwitchesOnFailure) {
        stringResource(Lang.subject_episode_video_loading_resolve_deadline_auto_switch, remainingSeconds)
    } else {
        stringResource(Lang.subject_episode_video_loading_resolve_deadline, remainingSeconds)
    }
    TextWithBorder("$title\n$countdown", textAlign = TextAlign.Center)
}

/** 向上取整到秒, 至少 1: 到点那一刻状态就会变成失败, 不写「再等 0 秒」. */
private fun MediaResolveDeadline.remainingWholeSeconds(): Int =
    ((remainingMillis() + 999) / 1000).toInt().coerceAtLeast(1)

/**
 * BT 资源等种子信息时那几行: 正在获取种子信息 (只有磁力链接时 ([bareMagnet]) 写明是从 BT 网络取) + 连上几个节点、等了多久;
 * 一直没有节点时建议换源 —— 等元数据没有超时, 没有节点的话可能永远等不来.
 */
@Composable
private fun TorrentMetadataText(progress: TorrentOpenProgress, bareMagnet: Boolean) {
    // 按开始时刻计时: 节点数每秒报一次会换一个新对象, 按整个对象当键的话计时会被反复重置
    var elapsedSeconds by remember(progress.startedAt) { mutableIntStateOf(0) }
    LaunchedEffect(progress.startedAt) {
        while (true) {
            elapsedSeconds = progress.startedAt.elapsedNow().inWholeSeconds.toInt()
            delay(1.seconds)
        }
    }
    val lines = listOfNotNull(
        stringResource(
            if (bareMagnet) Lang.subject_episode_video_loading_torrent_metadata_magnet_only else Lang.subject_episode_video_loading_torrent_metadata,
        ),
        stringResource(Lang.subject_episode_video_loading_torrent_peers, progress.peers, elapsedSeconds),
        if (progress.peers == 0 && elapsedSeconds >= TORRENT_NO_PEERS_HINT_AFTER.inWholeSeconds) {
            stringResource(Lang.subject_episode_video_loading_torrent_no_peers)
        } else {
            null
        },
    )
    TextWithBorder(lines.joinToString("\n"), textAlign = TextAlign.Center)
}

/**
 * 地址交给播放器之后、能播之前那几行: 正在准备视频; 等得久了加一行等了多久. 还没收到数据时说在连接服务器 ——
 * 连接超时按每个地址算, 域名解析出好几个地址又都连不上时要一个个等满, 光写「正在准备」看着像卡死了.
 */
@Composable
private fun PreparingVideoText(
    state: VideoLoadingState.DecodingData,
    title: String,
    speedProvider: () -> FileSize,
) {
    var elapsedSeconds by remember(state.startedAt) { mutableIntStateOf(state.startedAt.elapsedWholeSeconds()) }
    LaunchedEffect(state.startedAt) {
        while (true) {
            elapsedSeconds = state.startedAt.elapsedWholeSeconds()
            delay(1.seconds)
        }
    }
    val speed = speedProvider()
    val waitLine = when {
        elapsedSeconds < PREPARING_VIDEO_WAIT_HINT_AFTER.inWholeSeconds -> null
        speed == FileSize.Unspecified || speed == FileSize.Zero ->
            stringResource(Lang.subject_episode_video_loading_connecting_server, elapsedSeconds)

        else -> stringResource(Lang.subject_episode_video_loading_preparing_elapsed, elapsedSeconds, "$speed/s")
    }
    TextWithBorder(if (waitLine == null) title else "$title\n$waitLine", textAlign = TextAlign.Center)
}

private fun TimeMark.elapsedWholeSeconds(): Int = elapsedNow().inWholeSeconds.toInt()

/** 毫秒写成带一位小数的秒, 如 1500 → "1.5" (公共代码里没有 String.format). */
private fun formatTenthsOfSecond(millis: Long): String {
    val tenths = millis / 100
    return "${tenths / 10}.${tenths % 10}"
}

/** 已缓冲时长的取整粒度. */
private const val BUFFERED_AHEAD_STEP_MILLIS = 500L

/** 准备视频满这么久才加一行等了多久: 正常几秒就开播, 一开始就数秒只是晃眼. */
private val PREPARING_VIDEO_WAIT_HINT_AFTER = 5.seconds

/** 等种子信息满这么久还一个节点都没有, 才建议换源. */
private val TORRENT_NO_PEERS_HINT_AFTER = 30.seconds

/** 查了这么久还没查完, 才点名还在等的源. */
private val SOURCE_SEARCH_NAME_PENDING_AFTER = 8.seconds

/** 全部查完却没选中, 要稳住这么久才说「没结果 / 请手选」. */
private val SOURCE_SEARCH_STUCK_SETTLE = 2.seconds

private val RESOLVE_COUNTDOWN_TICK = 250.milliseconds

/**
 * 每种失败原因的一句话说明.
 *
 * 抽出来是因为不止画面上要说: 后台会话的提示 (`RetainedPlaybackNoticeTexts`) 说的是同一批原因,
 * 两处各写一遍必然写岔.
 */
data class VideoLoadingCauseLabels(
    val resolutionTimedOut: String,
    val unknownError: String,
    val unsupportedMedia: String,
    val noMatchingFile: String,
    val webEngineUnavailable: String,
    val cancelled: String,
    val networkError: String,
    /** 服务器回 4xx 时的句子, 状态码处是 [HTTP_STATUS_PLACEHOLDER]. */
    val httpRejected: String,
    /** 服务器回 5xx 时的句子, 状态码处是 [HTTP_STATUS_PLACEHOLDER]. */
    val httpError: String,
    /** 网盘没登录 (播网盘里的文件要登录, 分享的要转存). */
    val driveLoginRequired: String,
    /** 网盘空间不够, 分享里的文件转存不进去; 文件大小处是 [FILE_SIZE_PLACEHOLDER]. */
    val driveFull: String,
    /** 网盘分享打不开 (已取消、被封或要提取码). */
    val driveShareUnavailable: String,
    /** 网盘报了别的错; 网盘的说法处是 [MESSAGE_PLACEHOLDER]. */
    val driveError: String,
    /** 视频地址回的不是视频 (链接失效、防盗链后回了网页). */
    val notVideo: String,
) {
    /** 把每句原因再包一层 (例如套进"后台播放遇到问题: ……"的模板). */
    inline fun map(transform: (String) -> String) = VideoLoadingCauseLabels(
        resolutionTimedOut = transform(resolutionTimedOut),
        unknownError = transform(unknownError),
        unsupportedMedia = transform(unsupportedMedia),
        noMatchingFile = transform(noMatchingFile),
        webEngineUnavailable = transform(webEngineUnavailable),
        cancelled = transform(cancelled),
        networkError = transform(networkError),
        httpRejected = transform(httpRejected),
        httpError = transform(httpError),
        driveLoginRequired = transform(driveLoginRequired),
        driveFull = transform(driveFull),
        driveShareUnavailable = transform(driveShareUnavailable),
        driveError = transform(driveError),
        notVideo = transform(notVideo),
    )
}

@Composable
fun videoLoadingCauseLabels(): VideoLoadingCauseLabels = VideoLoadingCauseLabels(
    resolutionTimedOut = stringResource(Lang.subject_episode_video_loading_cause_resolution_timed_out),
    unknownError = stringResource(Lang.subject_episode_video_loading_cause_unknown_error),
    unsupportedMedia = stringResource(Lang.subject_episode_video_loading_cause_unsupported_media),
    noMatchingFile = stringResource(Lang.subject_episode_video_loading_cause_no_matching_file),
    webEngineUnavailable = stringResource(Lang.subject_episode_video_loading_cause_web_engine_unavailable),
    cancelled = stringResource(Lang.subject_episode_video_loading_cause_cancelled),
    networkError = stringResource(Lang.subject_episode_video_loading_cause_network_error),
    httpRejected = stringResource(Lang.subject_episode_video_loading_cause_http_rejected, HTTP_STATUS_PLACEHOLDER),
    httpError = stringResource(Lang.subject_episode_video_loading_cause_http_error, HTTP_STATUS_PLACEHOLDER),
    driveLoginRequired = stringResource(Lang.subject_episode_video_loading_cause_drive_login),
    driveFull = stringResource(Lang.subject_episode_video_loading_cause_drive_full, FILE_SIZE_PLACEHOLDER),
    driveShareUnavailable = stringResource(Lang.subject_episode_video_loading_cause_drive_share_unavailable),
    driveError = stringResource(Lang.subject_episode_video_loading_cause_drive_error, MESSAGE_PLACEHOLDER),
    notVideo = stringResource(Lang.subject_episode_video_loading_cause_not_video),
)

/** [VideoLoadingCauseLabels.httpRejected] 里状态码的位置: 先按它取出句子, 渲染原因时换成真正的状态码. */
private const val HTTP_STATUS_PLACEHOLDER = "%%ANI_HTTP_STATUS%%"

/** [VideoLoadingCauseLabels.driveFull] 里文件大小的位置. */
private const val FILE_SIZE_PLACEHOLDER = "%%ANI_FILE_SIZE%%"

/** [VideoLoadingCauseLabels.driveError] 里网盘说法的位置. */
private const val MESSAGE_PLACEHOLDER = "%%ANI_MESSAGE%%"

/** 未知错误里认得出的原因 (见 [knownCauseOf]), 其余照旧是「未知错误」. */
private fun renderUnknownError(error: Throwable, labels: VideoLoadingCauseLabels): String =
    knownCauseOf(error, labels) ?: labels.unknownError

/**
 * 异常里认得出的原因: 网盘那一层的 (没登录、满了、分享失效、网盘的说法) / 连不上网 / 服务器回了 HTTP 错误 / 地址回的不是视频; 认不出为 null.
 * 打开时的失败 ([VideoLoadingState.UnknownError]) 与播到一半播放器报的错共用.
 */
fun knownCauseOf(error: Throwable, labels: VideoLoadingCauseLabels): String? {
    when (val drive = error.cloudDriveFailure()) {
        CloudDriveFailure.LoginRequired -> return labels.driveLoginRequired
        is CloudDriveFailure.Full -> return labels.driveFull.replace(FILE_SIZE_PLACEHOLDER, drive.requiredBytes.bytes.toString())
        CloudDriveFailure.ShareUnavailable -> return labels.driveShareUnavailable
        is CloudDriveFailure.Other -> return labels.driveError.replace(MESSAGE_PLACEHOLDER, drive.message)
        null -> {}
    }
    if (error.isNetworkFailure()) return labels.networkError
    error.httpErrorStatus()?.let { status ->
        return (if (status >= 500) labels.httpError else labels.httpRejected).replace(HTTP_STATUS_PLACEHOLDER, status.toString())
    }
    if (error.isNotVideoResponse()) return labels.notVideo
    return null
}

fun renderCause(cause: VideoLoadingState.Failed, labels: VideoLoadingCauseLabels): String = when (cause) {
    is VideoLoadingState.ResolutionTimedOut -> labels.resolutionTimedOut
    is VideoLoadingState.UnknownError -> renderUnknownError(cause.cause, labels)
    is VideoLoadingState.UnsupportedMedia -> labels.unsupportedMedia
    VideoLoadingState.NoMatchingFile -> labels.noMatchingFile
    VideoLoadingState.WebEngineUnavailable -> labels.webEngineUnavailable
    VideoLoadingState.Cancelled -> labels.cancelled
    VideoLoadingState.NetworkError -> labels.networkError
}

@Preview(name = "Selecting Media")
@Composable
private fun PreviewEpisodeVideoLoadingIndicator() {
    ProvideCompositionLocalsForPreview {
        EpisodeVideoLoadingIndicator(
            VideoLoadingState.Initial,
            speedProvider = { 0.3.bytes },
            optimizeForFullscreen = false,
        )
    }
}

@Preview(name = "Selecting Media")
@Composable
private fun PreviewEpisodeVideoLoadingIndicatorFullscreen() {
    ProvideCompositionLocalsForPreview {
        EpisodeVideoLoadingIndicator(
            VideoLoadingState.Initial,
            speedProvider = { 0.3.bytes },
            optimizeForFullscreen = true,
        )
    }
}

@Preview(name = "ResolvingSource")
@Composable
private fun PreviewEpisodeVideoLoadingIndicator2() {
    ProvideCompositionLocalsForPreview {
        EpisodeVideoLoadingIndicator(
            VideoLoadingState.ResolvingSource,
            speedProvider = { 0.3.bytes },
            optimizeForFullscreen = false,
        )
    }
}

@Preview(name = "ResolvingSource")
@Composable
private fun PreviewEpisodeVideoLoadingIndicator5() {
    ProvideCompositionLocalsForPreview {
        EpisodeVideoLoadingIndicator(
            VideoLoadingState.DecodingData(MediaCacheEngineKey.Anitorrent),
            speedProvider = { 0.3.bytes },
            optimizeForFullscreen = false,
        )
    }
}

private fun successState() = VideoLoadingState.Succeed(MediaCacheEngineKey.Anitorrent)

@Preview(name = "Buffering")
@Composable
private fun PreviewEpisodeVideoLoadingIndicator3() {
    ProvideCompositionLocalsForPreview {
        EpisodeVideoLoadingIndicator(
            successState(),
            speedProvider = { 0.3.bytes },
            optimizeForFullscreen = false,
        )
    }
}

@Preview(name = "Failed")
@Composable
private fun PreviewEpisodeVideoLoadingIndicator7() {
    ProvideCompositionLocalsForPreview {
        EpisodeVideoLoadingIndicator(
            VideoLoadingState.ResolutionTimedOut,
            speedProvider = { Unspecified },
            optimizeForFullscreen = false,
        )
    }
}

@Preview(name = "Buffering - No Speed")
@Composable
private fun PreviewEpisodeVideoLoadingIndicator4() {
    ProvideCompositionLocalsForPreview {
        EpisodeVideoLoadingIndicator(
            successState(),
            speedProvider = { Unspecified },
            optimizeForFullscreen = false,
        )
    }
}
