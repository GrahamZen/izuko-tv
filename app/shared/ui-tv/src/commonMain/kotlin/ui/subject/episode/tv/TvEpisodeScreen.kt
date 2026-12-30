/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv

import me.him188.ani.app.data.models.preference.TabletDoubleTap
import me.him188.ani.app.domain.media.selection.TorrentInfoEase
import me.him188.ani.app.domain.media.selection.torrentInfoEaseOf
import me.him188.ani.app.ui.diagnostics.TraceSection
import me.him188.ani.app.ui.foundation.focus.tvSwallowKeysWhenLeaving
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.panpf.sketch.LocalPlatformContext
import com.github.panpf.sketch.cache.CachePolicy
import com.github.panpf.sketch.request.ImageRequest
import com.github.panpf.sketch.resize.Precision
import com.github.panpf.sketch.resize.Scale
import com.github.panpf.sketch.util.Size as SketchSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.ui.subject.episode.tv.remote.tvRemotePlayerStats
import me.him188.ani.app.utils.formatSpeedValue
import me.him188.ani.app.ui.foundation.LocalSketch
import me.him188.ani.app.ui.subject.details.sections.episodeStillImageUrl
import me.him188.ani.app.ui.subject.details.SubjectDetailsLoadState
import me.him188.ani.app.data.models.preference.DarkMode
import me.him188.ani.app.data.models.preference.TvPlayerChromeItem
import me.him188.ani.app.domain.player.VideoLoadingState
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.ui.danmaku.DanmakuEditorState
import me.him188.ani.app.ui.foundation.LocalImageViewerHandler
import me.him188.ani.app.ui.foundation.LocalTvPlayPauseHandler
import me.him188.ani.app.ui.foundation.RegisterTvPlayPauseHandler
import me.him188.ani.app.ui.foundation.TV_PLAY_PAUSE_KEYS
import me.him188.ani.app.ui.foundation.TvBackLongPressHandler
import me.him188.ani.app.ui.foundation.consumeHeldConfirmKey
import me.him188.ani.app.ui.foundation.isAutoRepeat
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.tvTouchPressSignal
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import me.him188.ani.app.ui.foundation.animation.AniAnimatedVisibility
import me.him188.ani.app.ui.foundation.theme.AniTheme
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.focus.TvFocusKey
import me.him188.ani.app.ui.foundation.focus.rememberTvFocusScope
import me.him188.ani.app.ui.foundation.focus.tvFocusAnchor
import me.him188.ani.app.ui.foundation.focus.tvFocusNavSignal
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.navigation.OnReturnToForeground
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subject.episode.list.arrangeSpecials
import me.him188.ani.app.ui.subject.episode.sourceSearchProgress
import me.him188.ani.app.ui.subject.episode.tv.source.PrewarmTvSourcePanelStrings
import me.him188.ani.app.ui.subject.episode.tv.source.PrewarmTvSourcePanelView
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.ui.subject.episode.tv.source.TvPlayerSourcePanel
import me.him188.ani.app.ui.subject.episode.tv.tablet.LocalTabletCommentComposer
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletBelowVideo
import me.him188.ani.app.ui.subject.episode.tv.remote.rememberTvRemoteVolumeLevel
import me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteHandoffEffect
import me.him188.ani.app.ui.subject.episode.tv.remote.tvRemoteVideoBackdrop
import me.him188.ani.app.ui.subject.episode.tv.remote.tvRemoteVideoStatus
import me.him188.ani.app.ui.subject.episode.tv.tablet.TABLET_DOUBLE_TAP_SEEK_STEP_MILLIS
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletEpisodeStill
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletKeyboardPlayback
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletLandscapeLock
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletRotateToFullScreen
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletPlayerBackKeys
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletPlayerControls
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletPlayerFrame
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletPlayerState
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletSeekStreakIndicator
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletSeekStreakState
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletSideColumn
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletStartHoldButton
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletStartHoldEffects
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletTapZone
import me.him188.ani.app.ui.subject.episode.tv.tablet.rememberTabletBackdropUrl
import me.him188.ani.app.ui.subject.episode.tv.tablet.rememberTabletLevelGestures
import me.him188.ani.app.ui.subject.episode.tv.tablet.TouchCommentWebLoginHost
import me.him188.ani.app.ui.subject.episode.tv.tablet.rememberPlayerCommentComposer
import me.him188.ani.app.ui.subject.episode.tv.tablet.rememberTabletPictureInPicture
import me.him188.ani.app.ui.subject.episode.tv.tablet.rememberTabletStartHeld
import me.him188.ani.app.ui.subject.episode.tv.tablet.rememberTabletSubjectTheme
import me.him188.ani.app.ui.subject.episode.tv.tablet.tabletTapZone
import me.him188.ani.app.ui.subject.episode.tv.source.TvSearchStutterGuard
import me.him188.ani.app.ui.subject.episode.tv.source.TvSourcePanelController
import me.him188.ani.app.ui.subject.episode.video.SkipOpEdKind
import me.him188.ani.app.ui.subject.episode.video.SkipOpEdTip
import me.him188.ani.app.ui.subject.episode.video.components.EpisodeVideoSideSheetPage
import me.him188.ani.app.ui.subject.episode.video.loading.EpisodeLoadingDetails
import me.him188.ani.app.ui.subject.episode.video.loading.EpisodeVideoLoadingIndicator
import me.him188.ani.app.ui.subject.episode.video.loading.shouldShowVideoLoadingIndicator
import me.him188.ani.app.ui.main.LocalTvAdjustWindows
import me.him188.ani.app.ui.main.TvAdjustWindow
import me.him188.ani.app.videoplayer.ui.PlayerStatsOverlay
import me.him188.ani.app.videoplayer.ui.LocalSubtitleObstructionTop
import me.him188.ani.app.videoplayer.ui.VideoPlayer
import me.him188.ani.app.videoplayer.ui.hasPageAsState
import me.him188.ani.app.videoplayer.ui.playerKeyFocusHost
import me.him188.ani.app.videoplayer.ui.progress.PlayerProgressSliderState
import me.him188.ani.app.videoplayer.ui.progress.rememberMediaProgressSliderState
import me.him188.ani.app.videoplayer.ui.rememberPlayerStatsState
import me.him188.ani.app.videoplayer.ui.rememberVideoSideSheetsController
import me.him188.ani.danmaku.ui.DanmakuHostState
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.openani.mediamp.MediaStatus
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.PlaybackSpeed
import org.openani.mediamp.togglePlayWhenReady

/** 遥控器左右键单次快进/快退步长. 也是长按拖拽预览的起步步长, 见 [TV_SCRUB_MAX_SPEEDUP]. */
internal const val TV_PLAYER_SEEK_STEP_MILLIS = 5_000L

/**
 * 长按左右键挪圆点时步长的最大倍率 (相对 [TV_PLAYER_SEEK_STEP_MILLIS]).
 *
 * 按住越久走得越快 (与常见流媒体一致), 松手即归零回到起步步长 —— 恒速的话找远处的位置要按很久,
 * 而一上来就很快又没法微调.
 */
private const val TV_SCRUB_MAX_SPEEDUP = 12f

/**
 * 每多少发连发把倍率加 1. 遥控器按住约 50ms 一发, 所以 8 发 ≈ 0.4 秒加一档,
 * 到顶 ([TV_SCRUB_MAX_SPEEDUP]) 约 4.4 秒.
 */
private const val TV_SCRUB_RAMP_REPEATS = 8

/**
 * 加速到顶时, 至少也要这么多发连发才走得完整条时间轴.
 *
 * 倍率是相对固定步长的, 而节目长度差很远: 12 倍 (60 秒一发) 对两小时的电影正合适, 对 3 分钟的
 * PV 却是一发就冲到头. 按总时长再压一道上限, 短片才留得住可控性 (60 发 ≈ 3 秒走完全程).
 */
private const val TV_SCRUB_MIN_REPEATS_ACROSS = 60

/**
 * 长按挪圆点时这一发该走多少毫秒.
 *
 * [repeats] = 本次按住已收到的第几发 (1 = 刚按下, 松手归零). 第一发恒为
 * [TV_PLAYER_SEEK_STEP_MILLIS] —— 单按与长按起手的手感要和中央那个"5 秒"反馈图标对得上.
 */
private fun scrubStepMillis(totalDurationMillis: Long, repeats: Int): Long {
    val speedup = (1f + (repeats - 1).coerceAtLeast(0) / TV_SCRUB_RAMP_REPEATS.toFloat())
        .coerceAtMost(TV_SCRUB_MAX_SPEEDUP)
    val ramped = TV_PLAYER_SEEK_STEP_MILLIS * speedup
    // 按总时长压的那道上限不能反过来把起步步长压小 (短到 5 分钟以内的片子)
    val cap = (totalDurationMillis.toFloat() / TV_SCRUB_MIN_REPEATS_ACROSS)
        .coerceAtLeast(TV_PLAYER_SEEK_STEP_MILLIS.toFloat())
    return ramped.coerceAtMost(cap).toLong()
}

/** 控制层自动隐藏延时 (播放中且无面板/弹层/输入时, Prime 行为). */
internal const val TV_PLAYER_AUTO_HIDE_MILLIS = 5_000L

/** 那条进度条的底轨: 与控制层进度条同值 (见 TvPlayerProgressRow 的 colors). */
private val TV_IDLE_PROGRESS_TRACK_COLOR = Color.White.copy(alpha = 0.3f)

/** 剧照预取的起始延迟: 让首帧起播先用完带宽. */
private const val TV_STILL_PREFETCH_DELAY_MILLIS = 2_000L

/** 等待 TMDB 剧照索引到达的上限: 无图条目 (未匹配到 TMDB) 永远等不到, 到点放弃. */
private const val TV_STILL_PREFETCH_WAIT_MILLIS = 30_000L

/** 预取当前集之后的集数 (往后是主要浏览方向; 选集条一屏 4 张, 多备几张够翻一屏). */
private const val TV_STILL_PREFETCH_AHEAD = 6

/** 详情层淡入时长 (毫秒). */
private const val TV_DETAILS_FADE_IN_MS = 300

/** 详情层淡出时长 (毫秒): 放慢一档, 瞬时/快速移除观感像闪切. */
private const val TV_DETAILS_FADE_OUT_MS = 500

/** 选源面板进出的时长. */
private const val TV_SOURCES_FADE_MS = 220

/** 选源面板进出时竖移面板高度的几分之一 (从上沿落下来一小段, 不是整块飞进来). */
private const val TV_SOURCES_SLIDE_DIVISOR = 12

/**
 * TV 播放器界面 (Prime Video 风格):
 *
 * - 纯视频态 (HIDDEN): 只有画面和弹幕. 确认/暂停键切换播放并唤出控制层, 上下键仅唤出,
 *   左右键快进退但**不唤出** (中央浮现快进退图标作反馈).
 * - 控制层 (CONTROLS): 顶部标题/时钟, 底部 [胶囊按钮行 + 进度条 + 图标行];
 *   聚焦胶囊按钮时其上方浮出对应面板 (弹幕列表/相关推荐/本集评论), 面板条目吸附底部,
 *   从下往上导航.
 * - 详情页 (DETAILS): 图标行按下键唤出, 隐藏全部播放器组件, 视频画面作为详情页背景.
 *
 * 所有按键语义集中在本文件的唯一路由 (根 onPreviewKeyEvent), 层级切换集中在
 * [TvPlayerOverlayState]; 各行容器只通过 onFocusChanged 上报焦点区域, 不各自处理按键.
 */
@Composable
fun TvEpisodeScreenContent(
    vm: EpisodeViewModel,
    page: EpisodePageState,
    danmakuHostState: DanmakuHostState,
    danmakuEditorState: DanmakuEditorState,
    /**
     * 平板模式下评论面板里写评论 / 回复时弹出上游那个底部编辑框 (见 rememberPlayerCommentComposer).
     * TV 上不用: 回复评论走自己那个大弹窗 ([TvCommentReplyDialog]).
     */
    setShowEditCommentSheet: (Boolean) -> Unit,
    /**
     * 平板模式下在一整楼里回复时先暂停 (同上游). TV 上不用: 各个浮出层 (弹幕列表、推荐、评论及其完整评论弹窗) 一律不动播放状态, 边看边翻.
     */
    pauseOnPlaying: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // rememberSaveable: 从面板点开人物预览、再从预览跳到条目详情页时本页被销毁, 返回要回到
    // 离开前那一层 (控制层/面板) 而不是复位成纯视频. 存哪些字段与为什么见 [TvPlayerOverlayState.Saver]
    val overlay = rememberSaveable(saver = TvPlayerOverlayState.Saver) { TvPlayerOverlayState() }
    // 平板模式 (触屏且没选电视模式) 的分栏 / 全屏状态 (见 TabletPlayerFrame); 电视上为 null, 播放页照原来的样子摆
    val tablet = if (LocalTvTouchInputEnabled.current) {
        rememberSaveable(saver = TabletPlayerState.Saver) { TabletPlayerState() }
    } else {
        null
    }
    // 平板模式画面上的纵向拖动 (左亮度 / 右音量, 见 TabletLevelGestures); 遥控模式下只有右边调电视的音量
    val levelGestures = if (tablet != null) {
        rememberTabletLevelGestures(rememberTvRemoteVolumeLevel(vm), brightness = vm.player !is TvRemotePlayer)
    } else {
        null
    }
    // 平板模式的系统小窗 (见 TabletPictureInPicture)
    val pictureInPicture = if (tablet != null && vm.player !is TvRemotePlayer) rememberTabletPictureInPicture(vm) else null
    // 开着播放页切换「播放到电视」时新页从这里接过进度 (见 TvRemoteHandoff)
    TvRemoteHandoffEffect(vm)
    // 平板模式的「打开时先不播放」: 停着时视频框里是剧照 + 正中一颗播放键 (见 TabletStartHold)
    if (tablet != null) TabletStartHoldEffects(vm, page.episodePresentation.episodeId)
    val startHeld = tablet != null && vm.player !is TvRemotePlayer && rememberTabletStartHeld(vm, page.episodePresentation.episodeId)
    // 平板模式全屏时锁横屏 (竖着拿点全屏也转成横的, 见 TabletLandscapeLock); 小窗里不锁
    if (tablet != null) TabletLandscapeLock(tablet.fullScreen && pictureInPicture?.occupiesWindow != true)
    // 手机上 (iPhone 与安卓手机) 横过手机进全屏、竖回来退出 (见 TabletRotateToFullScreen)
    if (tablet != null) TabletRotateToFullScreen(tablet, enabled = pictureInPicture?.occupiesWindow != true)
    val seekFlash = remember { TvSeekFlashState() }
    val sheetsController = rememberVideoSideSheetsController<EpisodeVideoSideSheetPage>()
    val anySheetVisible by sheetsController.hasPageAsState()
    val imageViewer = LocalImageViewerHandler.current
    // 选源面板 (TvPlayerLayer.SOURCES) 的把手: 根路由经它问焦点、交返回键
    val sourcePanel = remember { TvSourcePanelController() }

    // 播放/暂停键的落点: 只切播放状态, **不碰焦点也不碰控制层**. 提供给整棵组合 (含各个独立窗口,
    // 见 LocalTvPlayPauseHandler) —— 覆盖在画面上的东西没有一个该吃掉这个键, 视频就在它们后面放着.
    // 反馈由画面中央的暂停图标给 (TvPauseFlash 监听播放器状态流, 与触发来源无关)
    val togglePlayPause: () -> Unit = remember(vm) { { vm.player.togglePlayWhenReady() } }
    // 挂在应用根部的弹层 (一起看等) 不在这棵组合里, 经它拿到
    RegisterTvPlayPauseHandler(togglePlayPause)

    SideEffect { vm.onUIReady() }

    // Web 控制台的「播放器」标签: 页面在组合里时登记, 手机才能读候选、切数据源 (见 RegisterTvRemotePlayer)
    RegisterPlayerOnRemoteConsole(vm, page)
    // Web 控制台的「截图」读这个播放器的画面与字幕 (见 TvPlayerScreenshot)
    RegisterPlayerScreenshotOnRemoteConsole(vm.player)

    // 预载条目详情 (TMDB 剧照/时长/简介, 详情层内容, 角色/制作人员): 详情层与选集条的增量信息共用同一 loader
    // (有"已加载"守卫, 不会重复请求). 分集列表本身不等它, 见 EpisodeViewModel.episodeListUiStateFlow.
    // 条目 id 必须用 vm.subjectId, 原因见 ensureTvSubjectDetails
    LaunchedEffect(Unit) {
        vm.ensureTvSubjectDetails()
    }

    // 「边下边播」关着、往回跳要重新下载时提醒去开
    TvDiskCacheHint(vm.player)

    // 预热 uiState: 它是 WhileSubscribed(5000) 的惰性流, 而读它的详情层只在被唤出时才组合 ——
    // 在那之前没有任何收集者, 上游根本没启动. 实测控制层隔 6.4 秒才唤出的那次, loader 早在
    // +0.8s 就 Ok 了, 页面数据却一直等到 +6.49s 才脱离占位, 白等 5.7 秒.
    // 挂一个空收集者让它跟起播一起预热: 数据仍由各处 UI 自己读, 这里只负责把上游拉起来.
    LaunchedEffect(Unit) {
        vm.episodeDetailsState.subjectDetailsStateLoader.state
            .filterIsInstance<SubjectDetailsLoadState.Ok>().first()
            .value.uiState.collect { }
    }

    // 预取选集条卡片的剧照.
    //
    // 卡片行只在展开态组合 (见 TvPlayerEpisodeStrip), 不预取的话按下键那一刻才发请求, 首屏是
    // 一排空卡; 反向也一样 —— 从播放器退回详情页往下翻, 图同样是冷的. 两处的请求由
    // episodeStillImageUrl 钉成同一个 URL, 所以这里预取落盘的字节两边都能直接命中.
    //
    // 放在进屏 (而不是控制层出现时): 用户可能一直看片、从没展开过选集条就退出去了, 那时按
    // 控制层触发就还是冷的. 延迟一下避开首帧起播的带宽争抢 —— 一屏几张 w780 约几十 KB 一张,
    // 对能流视频的连接微不足道, 但没必要跟起播抢.
    val sketch = LocalSketch.current
    val platformContext = LocalPlatformContext.current
    val specialsPlacement by rememberUpdatedState(LocalThemeSettings.current.tvEpisodeSpecials)
    LaunchedEffect(Unit) {
        delay(TV_STILL_PREFETCH_DELAY_MILLIS)
        val detailsState = vm.episodeDetailsState
        val ok = detailsState.subjectDetailsStateLoader.state
            .filterIsInstance<SubjectDetailsLoadState.Ok>().first().value
        // 无图条目 (TMDB 未匹配到) 会一直等不到非空, 由外层超时收场
        val stills = withTimeoutOrNull(TV_STILL_PREFETCH_WAIT_MILLIS) {
            ok.tmdbEpisodeStillsFlow.first { it.isNotEmpty() }
        } ?: return@LaunchedEffect
        // 分集列表与选集条同源 (播放器自己那条): 详情状态的 presentation 此刻可能还是占位值,
        // 读它会拿到空列表, 于是一张都不预取
        // 必须与选集条同一份列表 (allEpisodes 按设置摆好特别篇, 见 arrangeSpecials): 这里按下标取
        // "当前集前后几张"来预取, 列表不一致的话取到的就不是条子上实际相邻的那几张
        val playingEpisodeId = vm.episodeSelectorState.current?.episodeId
        val episodes = vm.episodeListUiStateFlow.filterNotNull().first().allEpisodes
            .arrangeSpecials(specialsPlacement, playingEpisodeId)
        val current = episodes.indexOfFirst { it.episodeId == playingEpisodeId }
            .coerceAtLeast(0)
        // 以当前集为中心的一小段: 选集条初始滚到当前集, 往后是主要浏览方向, 往前留一张
        val urls = ((current - 1).coerceAtLeast(0)..(current + TV_STILL_PREFETCH_AHEAD))
            .mapNotNull { i -> stills[episodes.getOrNull(i)?.episodeId ?: return@mapNotNull null] }
        for (url in urls) {
            // 选集条一露面就停手: 卡片自己会请求同一批图. sketch 的下载层按 URL 锁, 同一张图
            // 不会真的下两遍 (卡片那条会排队等预取的锁), 但预取占着的是同一份带宽和网络槽位,
            // 让给用户正看着的卡片总是对的 (实测 12 张图并发 fetch 时单张 40KB 要 700~900ms,
            // 比串行还慢). 已下完的留在缓存里, 卡片直接命中.
            if (overlay.episodeStripExpanded) break
            // 串行而非并发 enqueue: 预取是背景工作, 一次占一个连接就够, 不跟正在播的视频抢
            sketch.execute(
                ImageRequest(platformContext, episodeStillImageUrl(url)) {
                    // 与显示端 (FocusEpisodeCard / 长按弹窗, 都开 decodeAtOriginalSize) 发**同一个
                    // 请求**: Origin + LESS_PIXELS + CENTER_CROP = 同一个内存缓存键, 这里预解码的
                    // 位图选集条一展开直接命中, 不用再排 4 个解码槽 (每张 70~110ms).
                    // 以前是 size(1,1) 只热网络字节 —— sketch 的内存键含请求尺寸, 预解码永远命不
                    // 中显示端; 钉成 Origin 后这个理由消失了.
                    downloadCachePolicy(CachePolicy.ENABLED)
                    memoryCachePolicy(CachePolicy.ENABLED)
                    size(SketchSize.Origin)
                    precision(Precision.LESS_PIXELS)
                    scale(Scale.CENTER_CROP)
                },
            )
        }
    }

    // 拖拽预览浮窗的画面位 (小圆点上方): 画面停着时由主播放器把预览位置的画面画进来, 不另开解码器取缩略图 (见 PlayerSeekPreviewState);
    // 设置成画在全屏上或开着隧道播放 (seekPreviewOnFullScreen) 时预览画面直接出在全屏上, 浮窗只显示时间. 边播边选时主播放器腾不出来, 浮窗只显示时间.
    // 尊重"显示视频帧预览"设置项 (与手机端同一个开关): 关掉后浮窗只剩时间文本.
    // 遥控模式下手机上没有视频可解预览画面
    val seekPreview = rememberTvSeekPreview(vm, enabled = vm.videoScaffoldConfig.enableFramePreview && vm.player !is TvRemotePlayer)

    val progressSliderState = rememberMediaProgressSliderState(
        vm.player,
        vm.progressChaptersFlow,
        onPreview = { seekPreview?.seekTo(it) },
        onPreviewFinished = {
            // 有主播放器的预览时由它结束预览并从圆点播 (停在圆点上校准过时播放器已经在那里, 不再跳, 见 PlayerSeekPreviewState.commit)
            if (seekPreview != null) seekPreview.commit(it) else vm.player.seekTo(it)
        },
        // 拖拽预览时白色高亮段留在播放位置, 只有圆点跟着遥控器走 (Prime 行为):
        // 遥控器是一格一格挪的, 高亮段不动才看得出相对原位置走了多远, 而返回键取消后
        // 也不需要把高亮段倒回去
        trackFollowsPreview = false,
    )

    // ---- 拖拽预览态 (Prime 行为) ----
    //
    // "态"没有新字段: 它就是 `progressSliderState.isPreviewing` —— 小圆点脱离播放位置,
    // 圆点上方浮缩略图; 画面停不停看设置 (拖动时暂停 / 边播边选, 见 [TvScrubPlayback]).
    // 进入方式两种, 语义完全一致:
    //   - 纯视频态长按, 或连按两次左右键 (第二次落在中央反馈还没消失的窗口里)
    //   - 控制层里焦点已在进度条, 直接按左右键
    // 出口只有两个, 与 Prime 一致:
    //   - 播放/确认键: 提交 (seek 到圆点) + 播放
    //   - 返回键: **不提交**, 画面留在原位置 (取消), 收 UI, 播放状态恢复成进来之前的样子
    // 上下键在这个态里一律吞掉不做事: 拖拽时能做的只有挪圆点和决定去不去, 换焦点区域只会
    // 让圆点位置和界面对不上 (而且高亮段/缩略图都是围绕进度条的, 换了区域就没意义了).

    /** 把小圆点移一步 (不 seek). 首次调用时以当前播放位置为锚. */
    /**
     * 挪一次圆点. [repeats] 是本次按住已经收到的第几发 (1 = 刚按下), 用来加速, 见 [scrubStepMillis].
     */
    fun scrubStep(forward: Boolean, repeats: Int) {
        val total = progressSliderState.totalDurationMillis
        if (total <= 0L) return // 时长未知 (刚起播/直播) 时进度条本身就没有意义
        val from = if (progressSliderState.isPreviewing) {
            (progressSliderState.displayPositionRatio * total).toLong()
        } else {
            progressSliderState.currentPositionMillis
        }
        val magnitude = scrubStepMillis(total, repeats)
        val step = if (forward) magnitude else -magnitude
        progressSliderState.previewPositionRatio((from + step).coerceIn(0L, total).toFloat() / total)
    }

    // 拖拽预览期间的播放状态: 进来按设置暂停、确认播放、取消恢复进来之前的状态
    val scrubPlayback = remember(vm) {
        TvScrubPlayback(
            pauseOnScrub = { vm.videoScaffoldConfig.pauseVideoOnScrub },
            isPlaying = { vm.player.state.value.playWhenReady },
            pause = { vm.player.pause() },
            play = { vm.player.play() },
        )
    }
    LaunchedEffect(vm, scrubPlayback) {
        vm.player.state.map { it.playWhenReady }.distinctUntilChanged().collect { scrubPlayback.onPlayingChanged(it) }
    }

    /**
     * 进入拖拽预览 (已经在预览中就什么都不做): 暂停与否交给 [TvScrubPlayback].
     * 画面停着时由主播放器解出预览位置的画面, 画进浮窗的小画面里, 全屏停在当前这一帧; 设置成画在全屏上时直接画在全屏上 (见 PlayerSeekPreviewState).
     * 边播边选时主播放器腾不出来, 浮窗只显示时间.
     */
    fun beginScrub() {
        if (progressSliderState.isPreviewing) return
        val playing = scrubPlayback.onEnter()
        if (playing && !vm.videoScaffoldConfig.pauseVideoOnScrub) return
        seekPreview?.begin()
    }

    /** 纯视频态长按或连按第二次: 升级成拖拽预览态. */
    fun enterScrub(forward: Boolean, repeats: Int) {
        // 中央箭头让位: 接下来的反馈是进度条 (拖动时暂停的话还有暂停图标), 叠在一起没法看
        seekFlash.cancel()
        // 暂停反馈不用手动触发, TvPauseFlash 监听状态流自己会闪
        beginScrub()
        overlay.showControls() // 焦点落进度条
        scrubStep(forward, repeats)
    }

    /**
     * 退出拖拽预览.
     *
     * [commit] = true 时跳到圆点并播放 (播放/确认键), **控制层留着** —— 落地之后正是要看
     * 一眼跳到哪儿了, 之后按 5 秒自动隐藏照常收. false 时丢弃圆点位置, 画面留在原处, 播放状态
     * 恢复成进来之前的样子, 并收起全部组件 (返回键 = 取消, 那就一并退出去). 不在预览中时
     * (控制层里按返回也走这里) 只收起.
     *
     * 提交路径原本也 hideAll, 但紧接着的确认键 KeyUp 落在已经变成 HIDDEN 的层上, 又被那边的
     * 分支 showControls() 唤了回来 —— 净效果本来就是"留着", 中间那趟往返却看得见: 焦点会先被
     * 甩到 OP/ED 提示按钮上 (纯视频态屏上只剩它) 再弹回进度条. 索性不收.
     *
     * 提交路径**无条件**播放而不是 toggle: "确认"在这个态里只可能是"从圆点这儿开始播" —— 与进入
     * 之前是播放还是暂停无关 (见 [TvScrubPlayback]). 换成 toggle 的话从暂停进来的那次会把播放器又切回暂停.
     */
    fun exitScrub(commit: Boolean) {
        if (commit) {
            // 先结束预览、跳好, 再置播放意图: 主播放器预览时视频输出接在小窗上, 换回全屏时解码器给小窗多解的几帧会丢,
            // 停着换、在落点上解好第一帧再播, 声音和画面才从同一刻开始 (先播的话声音和弹幕先走、画面停一会儿).
            // play() 只是置播放意图 (playWhenReady), 不受跳转后的缓冲状态影响, 放在后面照样生效.
            if (progressSliderState.isPreviewing) {
                progressSliderState.finishPreview() // 内部走 onPreviewFinished -> seekPreview.commit / player.seekTo
            } else {
                seekPreview?.cancel() // 进了预览还没挪过圆点 (触屏按下就松开)
            }
            scrubPlayback.onCommit()
        } else {
            // 主播放器跳到过预览位置的话, 恢复播放之前先跳回原处
            seekPreview?.cancel()
            // 只在真的有预览时撤销: 焦点被别处挪走时预览已经就地取消 (见 focusRegion 那段兜底), 之后
            // 按返回收控制层也走到这里, 那时不能再去恢复播放
            if (progressSliderState.isPreviewing) scrubPlayback.onCancel()
            progressSliderState.cancelPreview()
            overlay.hideAll()
        }
    }

    // 预览没经确认就结束 (焦点被别处挪走时就地取消, 见 focusRegion 那段兜底): 主播放器跳回开始拖之前的位置
    LaunchedEffect(progressSliderState, seekPreview) {
        snapshotFlow { progressSliderState.isPreviewing }.collect { if (!it) seekPreview?.cancel() }
    }

    // 返回键长按: 把盖在画面上的东西一步收干净 (评论弹窗/表情选择器/大图/弹幕输入/面板/
    // 控制层/内嵌详情层/拖拽预览), 直接回纯视频 —— 这些层分层返回要按好几下, 长按给一条近路.
    // 纯视频态且无叠层时不认领: 那里返回本来就是退出播放器, 长按保持与短按一致.
    //
    // 语义上这属于根路由的一档, 但长按的计数/认领/吞残余由 app 根部的统一跟踪器做 (preview
    // 阶段祖先先行, 它比本路由先收到事件; 见 TvBackLongPressHost 的 KDoc), 这里只注册
    // "认领之后做什么". 侧边 sheet / 下拉菜单是独立窗口, 按键到不了本窗口的跟踪器 ——
    // 它们的返回先关自己那一层, 关掉后再长按才轮到这里 (可接受的分层).
    TvBackLongPressHandler {
        // 判据 = "画面上还盖着东西吗", 要**列全**: 少一样就会出现"长按之后还剩一层"的怪状.
        // 弹幕层与 OP/ED 提示按钮不在此列 —— 前者是内容不是叠层, 后者的存亡只由
        // PlayerSkipOpEdState 决定 (任何键都按不没它, 见 TvSkipOpEdTipButton)
        val anythingOpen = imageViewer.viewing.value || overlay.danmakuInputExpanded ||
                overlay.replyingComment != null || overlay.showPlayerStats ||
                anySheetVisible || overlay.layer != TvPlayerLayer.HIDDEN
        if (!anythingOpen) return@TvBackLongPressHandler false
        overlay.markInteraction()
        if (imageViewer.viewing.value) imageViewer.clear()
        // 表情选择器是评论弹窗之上的第二层, 弹窗随 hideAll 整个卸载, 这个标志得单独收 ——
        // 留着的话下次打开评论弹窗会带着选择器一起冒出来
        if (vm.commentEditorState.showStickerPanel) vm.commentEditorState.toggleStickerPanelState(false)
        // 侧边 sheet (数据源/弹幕设置/正则/选集) 是独立窗口: 它自己那层由弹层上的
        // tvOverlayWindowKeys 关掉, 但那只关**当前这一页** (goBack), 而 sheet 可以嵌套
        // (弹幕设置 → 正则过滤). 这里连锅端, 免得收干净之后底下还压着上一级
        if (anySheetVisible) sheetsController.close()
        overlay.showPlayerStats = false
        // 刻意不走 overlay.dismissReply(): 它会把焦点还给面板条目, 而面板马上随控制层一起收掉.
        // replyingComment/弹幕输入由 hideAll() 清, 焦点统一落回根节点 (经 exitScrub 内部)
        exitScrub(commit = false) // 拖拽预览就地取消 + hideAll
        true
    }

    val focus = rememberTvFocusScope()

    // 关选源面板: 回纯视频态 (面板是从那儿按上键开的), 焦点回根节点. [keepPosition] = 按返回隐藏的, 记下焦点停在哪
    // (胶囊行那个源 / 列表那一行), 再按上键打开时落回去; 别的方式关的照常落在正在播放的源上
    fun closeSourcePanel(keepPosition: Boolean = false) {
        if (overlay.layer != TvPlayerLayer.SOURCES) return
        if (keepPosition) sourcePanel.rememberPosition(vm.episodeSelectorState.current?.episodeId) else sourcePanel.forgetPosition()
        overlay.hideAll()
    }

    // 控制层按钮上长按确认键: 去「自定义播放器按钮」, 焦点落在这一颗上 (盖在播放器上的窗口, 见 TvAdjustWindows). 播放器没有动作面板,
    // 这是播放器里唯一的入口. 窗口盖住整个画面: 开着期间一直暂停, 关掉后原来在播 (或期间播放器自己要开播) 就接着播.
    // 只在打开时暂停一次不够: 片源出错自动换下一个、刚选好源准备好, 播放器都会自己置播放意图, 在窗口后面开播
    //
    // 控制层先收起 (它的版式每次出现只读一次, 收起再唤出就是新版式; 长按那颗按钮没等到的抬起也随它一起作废), 关掉后按新版式唤出,
    // 焦点落回那一颗 (被藏了就落进度条). 收起时手还按着: 这次按住剩下的连发会落到纯视频态那一档, 由那里的"只认新按下"挡掉
    // (见路由里 HIDDEN 的确认键)
    val adjustWindows = LocalTvAdjustWindows.current
    val chromeTouchInput = LocalTvTouchInputEnabled.current
    val chromeEditScope = rememberCoroutineScope()
    val editChromeItem: ((TvPlayerChromeItem) -> Unit)? = remember(adjustWindows, vm, overlay, focus, chromeTouchInput) {
        adjustWindows?.let { windows ->
            { item: TvPlayerChromeItem ->
                var resumeOnClose = vm.player.state.value.playWhenReady
                vm.player.pause()
                overlay.hideAll()
                var holdPaused: Job? = null
                val window = TvAdjustWindow.PlayerChrome(item) { committed ->
                    holdPaused?.cancel()
                    chromeEditScope.launch {
                        // 写入在后台: 等播放器读到新版式再唤出控制层, 否则这一次摆出来的还是旧版式
                        if (committed != null) {
                            withTimeoutOrNull(TV_CHROME_EDIT_APPLY_TIMEOUT) {
                                snapshotFlow { vm.videoScaffoldConfig.tvPlayerChrome }.first { it == committed }
                            }
                            // 控制层一般已经退出组合 (唤出时自然重读); 托着 OP/ED 提示按钮留在场上的那种要推一下才重读
                            overlay.reloadChromeLayout()
                        }
                        overlay.showControls(focusProgress = false)
                        if (vm.tvChromeItemShown(vm.videoScaffoldConfig.tvPlayerChrome.active, item, chromeTouchInput)) {
                            focus.request(TvPlayerChromeFocusKey(item))
                        } else {
                            overlay.focusProgress()
                        }
                        if (resumeOnClose) vm.player.play()
                    }
                }
                windows.open(window)
                // 窗口开着就按住暂停; 撤掉了就松手 —— 被 Web 控制台跳页撤掉的那种不回调 onClosed, 所以按"还是不是这个窗口"判断
                holdPaused = chromeEditScope.launch {
                    combine(snapshotFlow { windows.current === window }, vm.player.state.map { it.playWhenReady }) { open, play -> open to play }
                        .takeWhile { (open, _) -> open }
                        .collect { (_, play) ->
                            if (play) {
                                resumeOnClose = true
                                vm.player.pause()
                            }
                        }
                }
            }
        }
    }
    // 同一次物理按下已经换过一层: 按住下键时遥控器连发 KeyDown (约 50ms 一次), 而下键在控制层里
    // 每一档都换一层 (图标行 -> 选集条 -> 详情层), 连发会一路跳到底 —— 观感是选集条刚滑出来就
    // 闪进了详情页. 松手 (KeyUp) 才解锁. 只锁"换层"的那几档, 面板内按住下键滚列表不受影响
    var downKeyLatched by remember { mutableStateOf(false) }
    // 纯视频态按上键开了选源面板: 这次按住剩下的连发与抬起归开面板那一下, 不交给面板 (否则按住上键会从列表一路翻到表头)
    var upKeyOpenedSources by remember { mutableStateOf(false) }
    // 左右键按住期间的连发计数 + 当前按住的是哪一边: 挪圆点的步长据此加速 (见 scrubStepMillis),
    // 松手归零. 维护放在路由最前面而不是各分支里 —— 下面每一层都有 `if (!isKeyDown) return false`,
    // KeyUp 到不了分支; 换方向 (右按住中改按左) 也要重新起步, 所以连方向一起记.
    // 只在事件回调里读写, 不在组合里读, 不会引起重组
    var scrubHoldKey by remember { mutableStateOf<Key?>(null) }
    var scrubHoldRepeats by remember { mutableIntStateOf(0) }
    // 确认键**在任何层级下**是否已经按住: 连发的 KeyDown 不算新手势的开始.
    // 与下面那个 confirmKeyHeld 不同 —— 那个只在纯视频态记账 (长按倍速用)
    var confirmHeldAnywhere by remember { mutableStateOf(false) }
    // 确认键当前是否按住 + 每次按下自增的计时锚 (长按倍速用, 见下方长按协程).
    // 用 tick 而不是布尔的上升沿: 快速连按两次时 collectLatest 才能重启计时
    var confirmKeyHeld by remember { mutableStateOf(false) }
    var confirmKeyHoldTick by remember { mutableIntStateOf(0) }
    // 长按倍速生效中: 抬起时据此判断"这是长按, 不要切换播放"
    var fastForwarding by remember { mutableStateOf(false) }
    // 长按结束后待补发的原速 (null = 无待办), 见下方"倍速还原补发"协程
    var pendingSpeedRestore by remember { mutableStateOf<Float?>(null) }
    // 确认键的这一次**按下**是落在浮层提示控件 (OP/ED 提示按钮 / 「接下来播放」卡片) 上的吗.
    // 按下与抬起必须成对, 否则会吃到残余: 提交拖拽预览就是这样 —— 按下那一下在进度条上 (收起
    // 控制层 + 把焦点交给提示按钮), 抬起时焦点已经在按钮上了, 不记账的话这一下抬起会把按钮也
    // 按掉, 顺带还让控制层再没机会回来.
    //
    // 两个控件共用一个标志: 它们**互斥**在场 (卡片在场时不给 ED 的跳过按钮, 见 skipTip 的定义)
    var confirmDownOnFloatingTip by remember { mutableStateOf(false) }

    // ---- 片尾「接下来播放」(见 TvUpNextState.kt 与 TvPlayerEpisodeStrip 的倒计时态) ----
    //
    // 界面不是一张独立的浮层卡, 而是**把选集条自动展开成倒计时态**: 落点是下一集, 锚位聚焦框
    // 走成倒计时环, 后面只留两张渐隐的卡. 复用选集条而不是另画一张卡, 是因为"下一集长什么样、
    // 怎么挑别的集"本来就是那一条在回答的问题 —— 另起一套卡片等于同一件事有两种外观, 而且
    // 用户从卡片想去挑别的集时还得先学会"这张卡按右键会变成选集条".
    val upNext = rememberTvUpNextState(vm)

    // 别的东西正管着焦点时不自动展开 (与 OP/ED 提示按钮同一份清单, 逐条理由见那边):
    // 那时倒计时照走、到点照样连播, 只是不弹这一档 —— 把人从正在做的事上踢开比不提示更糟.
    // 平板模式不展开: 画面上换成了触屏控件, 选集条不组合 (见 TabletPlayerControls), 倒计时态没有地方画;
    // 展开只会把控件弹出来, 又因为选集条算展开着而不自动隐藏, 片尾控件关不掉. 到点照样连播
    fun upNextMayOpen() = tablet == null && !(
            overlay.replyingComment != null || overlay.danmakuInputExpanded ||
                    overlay.openPopupCount > 0 || anySheetVisible || imageViewer.viewing.value ||
                    overlay.layer == TvPlayerLayer.SOURCES
            )

    // 这一趟触发窗口里展开过没有 (自动展开的、按返回要回来的都算). 窗口走完 (换集 / 拖回片尾
    // 之前 / 按返回收掉) 时复位, 下一趟照常
    // 当前这一档选集条是不是"我们替用户摆出来的" (预告段 / 倒计时态). 用户自己动过之后就不算了,
    // 见下面那条清账的效应
    var upNextOwnsStrip by remember { mutableStateOf(false) }
    var upNextOpenedThisWindow by remember { mutableStateOf(false) }
    LaunchedEffect(upNext.visible) { if (!upNext.visible) upNextOpenedThisWindow = false }
    LaunchedEffect(overlay.upNextCountdown) { if (overlay.upNextCountdown) upNextOpenedThisWindow = true }

    // 两种情形自动展开, 都以"不打断用户手上的事"为界:
    //
    //  - **纯视频态**: 屏上什么都没有, 展开就是唯一的提示手段. **每次回到纯视频态都展开**,
    //    不看这一趟展开过没有 —— 从内嵌详情页返回、或者把播放器组件收起来之后, 屏幕上又只剩画面了,
    //    这时不提示等于白白错过 (2026-09-07 用户报: 加了一刀切的闩之后这两条路都不回来了);
    //  - **焦点已经在选集条上**: 就地进入 —— 卡片行滑到下一集那张卡、提示行浮出. 这不算打断:
    //    用户正在用的就是这一条, 落点也只是挪几格 (送焦走轮播自己那条通道, 用户一按键就收手).
    //    早先这一档什么都不做, "片尾时正好在挑集"的人完全收不到提示 (同日用户报).
    //    **这一路要闩住**: 用户按方向键退出倒计时态之后判据立刻又成立 (窗口没走完、焦点还在
    //    选集条上), 不闩的话按一下右键提示就自己弹回来, 等于方向键失灵. 想手动要回来有路:
    //    在选集条里按返回 (见根路由那条"就地退回上一档").
    //
    // 其余 (控制层/面板/详情层/弹窗) 一律不展开: 那一屏是用户自己开的, 顶掉它比不提示更糟.
    // 那时倒计时照走, 到点该连播还是连播
    // 四个条件在 snapshotFlow 里读, 不作 LaunchedEffect 的 key: key 是组合期读取, focusRegion 在控制层里每上下换一行就变,
    // 会让这个两千行的根函数整个重跑一遍 (2026-09-13 审查). 语义不变: 四元组变一次跑一次 (含首次)
    LaunchedEffect(upNext, overlay) {
        snapshotFlow {
            TvUpNextOpenTrigger(upNext.visible, overlay.layer, overlay.episodeStripExpanded, overlay.focusRegion)
        }.collect {
            if (!upNext.visible || overlay.upNextCountdown) return@collect
            if (!upNextMayOpen()) return@collect
            val fromVideo = overlay.layer == TvPlayerLayer.HIDDEN
            val fromStrip = !upNextOpenedThisWindow &&
                    overlay.layer == TvPlayerLayer.CONTROLS &&
                    overlay.episodeStripExpanded &&
                    overlay.focusRegion == TvPlayerFocusRegion.EPISODES
            if (!fromVideo && !fromStrip) return@collect
            upNextOwnsStrip = true
            // 焦点已经在选集条里那一路不再送焦 (见 enterUpNextCountdown 的 focusStrip)
            overlay.enterUpNextCountdown(focusStrip = fromVideo)
        }
    }
    // **预告段** (见 TvUpNextState.preRoll): 倒计时开始前一秒半先把选集条摆出来, 焦点落在
     // **当前播放集**上, 装饰一概不给 —— 到点由上面那条 fromStrip 判据就地接管, 焦点挪一格到
     // 下一集, 卡片行由 pivot 自然滑过去 (要的就是这个起点: 凭空冒出一张已经在倒数的卡, 人得先
     // 找一遍"这是哪一集").
     //
     // **只在纯视频态做** (用户要求): 其余层级本来就有东西占着屏幕, 提前摆出来纯属抢戏
    LaunchedEffect(upNext.preRoll, overlay.layer) {
        if (!upNext.preRoll || overlay.upNextCountdown) return@LaunchedEffect
        if (overlay.layer != TvPlayerLayer.HIDDEN) return@LaunchedEffect
        if (!upNextMayOpen()) return@LaunchedEffect
        upNextOwnsStrip = true
        overlay.openEpisodeStripForUpNext()
    }
    // 用户自己动过之后这一档就不再算"我们开的" (他收起了选集条, 或换了层): 之后由他处置
    LaunchedEffect(overlay.episodeStripExpanded, overlay.layer) {
        if (!overlay.episodeStripExpanded || overlay.layer != TvPlayerLayer.CONTROLS) {
            upNextOwnsStrip = false
        }
    }
    // 触发窗口走完而用户一直没动过 (自动连播换了集 / 拖回片尾之前 / 按返回收掉): 这一档自己
    // 收掉回纯视频态. 也覆盖"预告段刚摆出来就作废"(拖回片尾之前) —— 不收的话选集条会一直挂在
    // 画面上, 而用户从没打开过它.
    // 用户按过键的话早就不在这两态里了 (upNextCountdown 已假, upNextOwnsStrip 也已清), 不动他
    LaunchedEffect(upNext.visible, upNext.preRoll) {
        if (upNext.visible || upNext.preRoll) return@LaunchedEffect
        if (!overlay.upNextCountdown && !upNextOwnsStrip) return@LaunchedEffect
        upNextOwnsStrip = false
        // 用户自己打断的 (方向键/焦点挪开, 见 upNext.dismiss 的调用点): 选集条归他, 不替他收 ——
        // 收掉的话人正挑到一半屏幕就黑了. 按返回收起的那条路自己会 hideAll, 不经这里
        if (upNext.dismissed) return@LaunchedEffect
        overlay.hideAll()
    }

    // ---- OP/ED 提示按钮 (看上去是胶囊行最右一颗, 见 TvSkipOpEdTipButton) ----
    // 遥控器上这颗"取消"原本够不着: 没有任何东西把焦点送给它, 根路由也不认识它.
    // 现在提示一出现就把焦点送过去, 走完 (按了取消 / 时间到自动跳) 再把焦点还回原处.
    var skipTipFocused by remember { mutableStateOf(false) }
    // 按钮的存亡**只由 PlayerSkipOpEdState 决定** (按了取消 / 时间到自动跳过), 没有任何按键能把它
    // 按没: 提示在场期间遥控器上每个键的意义都该和平时一模一样, 多出来的只是"确认键现在按的是
    // 这颗按钮"这一条. 早先返回键收起本次提示的做法已删 —— 那让返回键在这几秒里换了个意思.
    //
    // 两副面孔 (见 TvSkipOpEdTipButton): 自动跳过倒计时中 = "取消跳过"; 人已经在 OP/ED 里
    // (刚按过取消, 或从别处 seek 进来) = "跳过". 于是整段 OP/ED 期间屏上始终有一颗可按的按钮.
    //
    // **兜底的互斥**: 两者都会自己抢焦点, 同框必打架 (谁都想要焦点, 确认键还得再分一次家);
    // 而选集条的倒计时态一展开就盖住了这颗按钮所在的那一列.
    //
    // 正常情况下它们本来就错不开: 倒计时态按**ED 结束**触发 (见 TvUpNextState), 而这颗按钮的
    // "跳过"那副面孔只在人**处于** ED 段内时给. 这一句只挡边界情形 (章节数据变动/位置跳变),
    // 不是设计上的替代关系 —— 跳过 ED 与进下一集不是一回事, ED 后面常还有次回预告
    val skipTip = vm.playerSkipOpEdState.currentTip
        ?.takeUnless { it.kind == SkipOpEdKind.ED && upNext.visible }
    val skipTipCancelling = skipTip?.canCancel == true
    val skipTipVisible = skipTip != null
    // 渐隐期间提示已经没了, 按钮却还在淡出: 留住最后一次的内容, 免得文字/图标在渐隐途中变脸
    var lastSkipTip by remember { mutableStateOf<SkipOpEdTip?>(null) }
    LaunchedEffect(skipTip) { if (skipTip != null) lastSkipTip = skipTip }

    // 按钮当前是否持有焦点 (据本页所知). 不直接用 skipTipFocused 做善后判据: 节点被移除时
    // onFocusChanged 会先报一次失焦, 到善后那一步读到的永远是 false
    var skipTipHoldsFocus by remember { mutableStateOf(false) }
    LaunchedEffect(skipTipFocused) {
        if (skipTipFocused) {
            skipTipHoldsFocus = true
        } else if (skipTipVisible) {
            // 按钮还在场却失焦 = 焦点被正常地领走了 (用户按方向键走开 / showControls 把它送去
            // 进度条), 之后不必再还. 按钮已经不在场的那一次失焦不算 —— 那正是要善后的情形
            skipTipHoldsFocus = false
        }
    }

    // 该不该主动把焦点送给它:
    //   - "取消跳过"那一档一出现就送 —— 它只活几秒, 够不着等于没有;
    //   - 纯视频态下无论哪副面孔都送 —— 那时屏上除了它没有第二个能聚焦的东西 (控制层整个淡到
    //     透明了, 见 TvPlayerControlsOverlay 的 chromeVisible).
    // 控制层在场时的"跳过"不送: 用户刚说了不跳 (或是自己 seek 进来的), 再把焦点抢过去等于跟他
    // 对着干; 想按的话从胶囊行向右一步就到.
    // 走 hideAll 的那些路 (返回 / 自动隐藏) 由落点解析器对 ROOT 的改派兜住, 见下方解析器
    val skipTipWantsFocus = skipTipVisible &&
            (skipTipCancelling || overlay.layer == TvPlayerLayer.HIDDEN)
    LaunchedEffect(skipTipWantsFocus) {
        if (!skipTipWantsFocus) return@LaunchedEffect
        // 别的东西正管着焦点时不抢: 这些形态 (详情层 / 回复弹窗 / 弹幕输入 / 下拉与独立窗口 /
        // 侧边 sheet / 大图 / 选集条展开) 各有各的焦点归属, 抢了就把它们弄坏.
        // 判断放在 effect 里而不是组合里: 这几个字段变化很频繁, 在组合里读会让整个播放器界面
        // 跟着重组 (见 TvPlayerOverlayState 的性能约定)
        if (overlay.layer == TvPlayerLayer.DETAILS || overlay.replyingComment != null ||
            overlay.danmakuInputExpanded || overlay.openPopupCount > 0 ||
            anySheetVisible || imageViewer.viewing.value || overlay.episodeStripExpanded
        ) {
            return@LaunchedEffect
        }
        focus.request(TvEpisodeFocus.SKIP_TIP)
    }

    // 善后: **按钮真的消失了**而焦点还在它身上 —— 节点一移除焦点就没了, 得还回去.
    // 控制层开着就回进度条, 纯视频态回根节点 (后者不能也送进度条, 否则按个返回反而把控制层唤出来).
    //
    // 判据只能是"按钮没了", 不能是"焦点不再归它": 纯视频态下按下键会 showControls() —— 那既把
    // 焦点正常送去了进度条, 又让上面那个 skipTipWantsFocus 翻假. 若在那里也善后一次, 落点解析器
    // 会连发 40 帧 requestFocus 抢进度条, 用户紧接着按下键走到图标行会被当场拽回来 (实测复现)
    LaunchedEffect(skipTipVisible) {
        if (skipTipVisible || !skipTipHoldsFocus) return@LaunchedEffect
        skipTipHoldsFocus = false
        if (overlay.layer != TvPlayerLayer.CONTROLS) {
            overlay.requestRootFocus()
            return@LaunchedEffect
        }
        // 面板是"被抢焦点之前那颗胶囊"开的, 而本按钮不是面板触发器 —— 不主动收的话它会一直挂着,
        // 自动隐藏看门狗见 activePanel != null 就**永久停摆** (实测: 控制层再也不收起来)
        overlay.activePanel = null
        // 区域先清成 NONE: 它同时是下面那个到位判据, 而本按钮不上报任何区域, 此刻它还停在按钮
        // 抢焦点之前的那一档 (可能正是 PROGRESS). 不清的话一进门就认定"已经到位", 一次
        // requestFocus 都不发, 焦点跟着按钮的节点一起消失 (焦点解析器的"假成功"陷阱)
        overlay.focusRegion = TvPlayerFocusRegion.NONE
        focus.request(TvPlayerFocusTarget.PROGRESS)
    }

    // 本页是否在前台 (返回栈栈顶). 从面板里点开别的页面 (相关推荐 -> 条目详情页) 期间为 false:
    //   - 那时不自动隐藏控制层 (子树被移除的话, 回来时焦点无处可还);
    //   - 重新回到前台时补发一次焦点落点 —— 离开期间聚焦的那个节点被销毁, Compose 会清掉
    //     整棵树的焦点且不交给祖先, 回来后面板还在屏上却没有任何焦点 (方向键全失效).
    // 判据与组合是否存活无关, 正好覆盖"快速返回时整棵子树一直没被销毁"的情形
    // (与追番页的返回落点同一套路, 见 TvCollectionPage).
    //
    // **不能用页面自己的 lifecycle** (2026-08-22 改): Nav3 里被盖住的条目一直是 RESUMED, 那条路
    // 一个事件都不发了, 见 LocalPageIsForeground 的文档.
    val pageForeground = LocalPageIsForeground.current
    // 只管"回来"这一次; 首次进屏的落点由 overlay 的初始 pendingFocus (ROOT) 负责
    OnReturnToForeground("player") {
        // 落点分四路, 日志里带上是哪一路: 界面上"焦点没回来"与"回到了别处"都长得像没反应
        logger.info { "Restoring focus after return: layer=${overlay.layer}, panel=${overlay.activePanel}" }
        // 回来时正好在片尾窗口里: 直接回到「接下来播放」这一档.
        //
        // 进全屏页 (条目详情 / 人物介绍) 那一下播放页会被 NavHost 销毁, 而状态机只存 layer 与
        // activePanel (见 TvPlayerOverlayState.Saver) —— 选集条的展开态与倒计时态都还原不出来,
        // 于是人回来时落在"被还原出来的控制层"上, 而自动展开的判据要求纯视频态, 提示要等他一路
        // 返回到画面才回来 (2026-09-07 用户报). 这里就地补一次.
        //
        // 面板/详情层还原出来时不抢: 那是用户离开前自己开着的, 回来该看见原样
        if (upNext.visible && overlay.activePanel == null &&
            overlay.layer != TvPlayerLayer.DETAILS && upNextMayOpen()
        ) {
            overlay.enterUpNextCountdown()
            return@OnReturnToForeground
        }
        when {
            overlay.layer == TvPlayerLayer.HIDDEN -> overlay.requestRootFocus()
            overlay.layer == TvPlayerLayer.SOURCES -> sourcePanel.requestEntryFocus()
            overlay.layer != TvPlayerLayer.CONTROLS -> {} // 详情层内部自己有落点
            overlay.activePanel != null -> overlay.requestPanelItemFocus()
            else -> overlay.focusProgress()
        }
    }

    // ---- 唯一按键路由: 所有 Back 语义与层级切换都在这里, 状态读取只发生在事件回调内 ----
    val onRootKeyEvent: (KeyEvent) -> Boolean = router@{ event ->
        val key = event.key
        val isKeyDown = event.type == KeyEventType.KeyDown
        val isKeyUp = event.type == KeyEventType.KeyUp
        val isBack = key == Key.Back || key == Key.Escape

        if (key == Key.DirectionDown) {
            if (isKeyUp) {
                downKeyLatched = false
                overlay.downKeyLatchedByLayer = false
            } else if (isKeyDown && (downKeyLatched || overlay.downKeyLatchedByLayer)) {
                return@router true
            }
        }

        val isConfirm = key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter
        // 这一发**之前**确认键是不是已经按住了. 先取值再记账: 取到的才是"上一发的状态"
        val confirmWasHeld = confirmHeldAnywhere
        if (isConfirm) {
            if (isKeyDown) {
                // 全新的一次按下: **当场定归属**, 整次手势 (连发 + 抬起) 都按这个走.
                // 归属只在这里改 —— 按住途中焦点跑到提示按钮上 (它一出现就抢焦点) 不能让这次
                // 手势改姓, 否则长按倍速松手那记 KeyUp 就成了"按下取消跳过".
                // 也不在抬起时清: 清了的话本次手势的 KeyUp 放行给按钮之后, 按钮自己那道闸
                // (见下方 pillsRowTrailing) 读到的已经是"不归我", 反而把真正的点击吞掉
                if (!confirmWasHeld) {
                    confirmDownOnFloatingTip = skipTipVisible && skipTipFocused
                }
                confirmHeldAnywhere = true
            }
            if (isKeyUp) confirmHeldAnywhere = false
        }
        // 抬起那一刻的连发次数: 下面判"这一下是单击还是长按"要用, 而记账在这里就把它清零了.
        // 1 = 只按下过一次, 没有连发
        val repeatsAtRelease = scrubHoldRepeats
        // 左右键按住计数 (挪圆点的加速依据, 见 scrubHoldRepeats 的声明处).
        // 不消费事件, 只记账 —— 左右键在别处 (面板、选集条) 另有语义
        if (key == Key.DirectionLeft || key == Key.DirectionRight) {
            when {
                isKeyUp -> {
                    scrubHoldKey = null
                    scrubHoldRepeats = 0
                }

                isKeyDown -> {
                    if (scrubHoldKey != key) {
                        scrubHoldKey = key
                        scrubHoldRepeats = 0
                    }
                    scrubHoldRepeats++
                }
            }
        }

        // 播放/暂停键: 走在所有"叠层优先"的分档**之前**. 下面每一档 (大图 / 弹幕输入 / 评论弹窗 /
        // 侧边 sheet) 都是"除返回外整个交给叠层自己", 而叠层没有一个认识这个键, 事件就此消失 ——
        // 可它们只是盖在画面上的一层, 视频还在后面放着, 没有理由按不动播放/暂停 (只有跳去全屏
        // 新页面才该强制暂停, 那是另一回事). 各层内部的按键语义一概不受影响: 这三个键在播放器里
        // 别处也没有第二种含义.
        //
        // 只切播放状态, 不像下面分层路由那样顺手 showControls() —— 那会把焦点抢去进度条, 而这些
        // 叠层各有各的焦点归属与关闭后的落点, 抢了就乱 (评论弹窗更是当场被面板的解析器接管).
        //
        // 拖拽预览态排除在外: 那里播放键与确认键同义 (跳到圆点并继续播), 见下面 CONTROLS 分支.
        // 独立窗口的弹窗 (居中弹窗 / 下拉菜单 / 挂在应用根部的一起看等) 收不到本路由, 由
        // Modifier.tvOverlayWindowKeys 接回 (见 LocalTvPlayPauseHandler / RegisterTvPlayPauseHandler)
        if (key in TV_PLAY_PAUSE_KEYS && !progressSliderState.isPreviewing &&
            (imageViewer.viewing.value || overlay.danmakuInputExpanded ||
                    overlay.hasDetailLayer || anySheetVisible || overlay.layer == TvPlayerLayer.SOURCES)
        ) {
            overlay.markInteraction()
            if (isKeyDown) togglePlayPause()
            return@router true
        }
        // 上一集 / 下一集键同理: 胶囊上方的叠层 (画廊 / 人物页 / 评论详情) 与弹幕输入只是盖在画面上, 照常换集.
        // 换集后评论详情关掉、焦点回胶囊 (内容整张换了, 见 TvPlayerPanelHost); 画廊与人物页按条目算, 不变
        if ((key == Key.MediaFastForward || key == Key.MediaRewind) && !progressSliderState.isPreviewing &&
            (overlay.danmakuInputExpanded || overlay.hasDetailLayer)
        ) {
            overlay.markInteraction()
            if (isKeyDown) {
                val selector = vm.episodeSelectorState
                if (key == Key.MediaFastForward) {
                    if (selector.hasNextEpisode) selector.selectNext()
                } else {
                    if (selector.hasPrevEpisode) selector.selectPrev()
                }
            }
            return@router true
        }
        // 图片查看器 (详情页评论区打开的大图) 优先: 返回关闭
        if (imageViewer.viewing.value) {
            if (isBack) {
                if (isKeyUp) imageViewer.clear()
                return@router true
            }
            return@router false
        }
        // 弹幕输入态: 只拦返回收起, 其余全部交给输入框/IME
        if (overlay.danmakuInputExpanded) {
            if (isBack) {
                if (isKeyUp) overlay.danmakuInputExpanded = false
                return@router true
            }
            overlay.markInteraction()
            return@router false
        }
        // 评论详情 (回复 / 发表, 胶囊上方的叠层) 里: 返回关闭并把焦点还给刚点开的那条评论 (见 overlay.dismissReply),
        // 其余按键全部交给它 (引用区翻页 / 输入框 / IME). 焦点回到胶囊上时 (往下出边, 这一层留着) 按胶囊那一档走, 见下面
        if (overlay.replyingComment != null && overlay.focusRegion == TvPlayerFocusRegion.LAYER) {
            overlay.markInteraction()
            if (isBack) {
                if (isKeyUp) {
                    // 表情选择器 / 放大的图盖在弹窗之上: 返回先关它们, 再按一下才关整个评论弹窗.
                    // 它们不是独立窗口, 按键还是走这条唯一路由, 得在这儿分一档
                    if (overlay.commentImageZoom.zooming) {
                        overlay.commentImageZoom.close()
                    } else if (vm.commentEditorState.showStickerPanel) {
                        vm.commentEditorState.toggleStickerPanelState(false)
                    } else {
                        overlay.dismissReply()
                    }
                }
                return@router true
            }
            return@router false
        }
        // 胶囊上方的叠层 (画廊 / 人物页 / 查看全部) 里: 返回先关放大的图, 再退一层; 退到画廊再按返回、或人退完了底下没有画廊,
        // 焦点回胶囊. 其余按键交给叠层
        if (overlay.detailLayers.isOpen && overlay.focusRegion == TvPlayerFocusRegion.LAYER) {
            overlay.markInteraction()
            if (isBack) {
                val layers = overlay.detailLayers
                if (isKeyUp && !layers.closeZoom() && layers.back()) layers.focusPill()
                return@router true
            }
            return@router false
        }
        // 焦点在胶囊上、上方有叠层 (那三颗胶囊的画廊, 或从人物页 / 评论详情往下出边回来时留着的那一层): 按上进叠层
        // (画廊第一次落在最下一行离胶囊最近那格, 之后落回离开时那格; 人物页 / 评论详情落在最下面那一格, 即离开时那一格).
        // 叠着人物页 / 评论详情时: 确定同按上, 返回清掉它们 (画廊留着), 焦点留在胶囊上. 只有画廊时确定与返回照常交给胶囊
        // (确定 = 进画廊第一格; 长按去改版式也在胶囊上). 左右换胶囊、往下去进度条照常 (叠层随之换 / 收起, 见 TvPlayerControlsOverlay)
        if (overlay.layer == TvPlayerLayer.CONTROLS && overlay.focusRegion == TvPlayerFocusRegion.PILLS &&
            overlay.hasDetailLayer
        ) {
            val layers = overlay.detailLayers
            val stacked = layers.pages.isNotEmpty() || overlay.replyingComment != null
            if (isBack && stacked) {
                overlay.markInteraction()
                if (isKeyUp) {
                    layers.clearPages()
                    overlay.dismissReply(restoreFocus = false)
                }
                return@router true
            }
            if (key == Key.DirectionUp || (isConfirm && stacked)) {
                overlay.markInteraction()
                if (isKeyDown) {
                    if (overlay.replyingComment != null) {
                        runCatching { layers.replyFocus.requestFocus(FocusDirection.Up) }
                    } else {
                        layers.enterTop(false)
                    }
                }
                // 确定的抬起也吞掉: 不然落到胶囊自己的点击上
                return@router true
            }
        }
        // 跳过 OP/ED 按钮持焦中. 本块**只做两件事**, 其余一概不碰 —— 提示在场的这几秒里,
        // 遥控器上每个键的意义都必须和没有这颗按钮时一模一样 (返回还是返回, 左右还是快进退),
        // 唯一的变化是"确认键现在按的是这颗按钮". 按钮也不会被任何键按没 (见 skipTipVisible).
        //
        //   1. 确认 = 放行给按钮自己的 onClick (不落到分层路由的"切换播放").
        //   2. 控制层开着时的返回 = 照常收起控制层 (纯视频态的返回不在此列: 那是退出播放器,
        //      照常交给分层路由). 收起之后焦点仍留在按钮上 —— 见落点解析器对 ROOT 的改派.
        //   3. 控制层开着时的方向键 = 放行给空间焦点搜索, 让用户能把焦点挪去胶囊行/进度条.
        //      这一档**不能落到下面的分层路由**: 焦点区域只在获焦时上报而本按钮不上报, 此刻
        //      focusRegion 还停在抢焦点之前的那一档, 按它路由会拿旧区域做事 (比如当成进度条
        //      持焦, 左右键直接进拖拽预览态).
        //      纯视频态不在此列: 那里本来就没有第二个可聚焦节点, 方向键交给 HIDDEN 路由照常
        //      快进退 / 唤控制层 —— 后者会把焦点落到进度条上, 焦点自然就离开按钮了.
        if (skipTipVisible && skipTipFocused) {
            when {
                isConfirm -> {
                    // 归属在路由开头就定死了 (见 confirmDownOnFloatingTip): 只有"焦点已经在按钮上时
                    // 全新按下的那一次"才归按钮, 归了就一路归到抬起; 不归它的整次手势从头到尾
                    // 落到分层路由, 与没有这颗按钮时一模一样.
                    //
                    // 按单个事件判是不行的 —— 一次按住会连发几十个 KeyDown, 中途焦点落到本按钮上
                    // 的话后半段会改姓: 纯视频态长按确认键倍速, 按住期间按钮出现并抢焦点, 抬起
                    // 就把按钮点掉了 (而且纯视频态那边收不到抬起, 倍速也停不下来)
                    if (confirmDownOnFloatingTip) {
                        // 按下/连发/抬起都放行给按钮自己 (clickable 在抬起时才触发 onClick)
                        return@router false
                    }
                    // 不归按钮: 什么都不 return, 落到下面的分层路由
                }

                isBack && overlay.layer == TvPlayerLayer.CONTROLS -> {
                    overlay.markInteraction()
                    // 与分层路由里那条返回键完全同一个动作 (拖拽预览就地取消 + 收起全部组件).
                    // 单列一条只是为了绕开那边的 focusRegion 分支 —— 焦点在按钮上时那个字段是旧值,
                    // 恰好停在 PANEL 的话返回会变成"回胶囊", 控制层反而收不起来.
                    // 收起之后焦点仍归这颗按钮, 由落点解析器对 ROOT 的改派保证 (见下)
                    if (isKeyUp) exitScrub(commit = false)
                    return@router true
                }

                // 方向键交给空间焦点搜索, 让用户能把焦点挪去胶囊行/进度条 —— 但**拖拽预览
                // 进行中不算导航**: 纯视频态长按左右键会先唤出控制层再连发, 那几发到达时焦点
                // 还没从本按钮挪到进度条, 抢过来就把焦点甩到左边的胶囊上了 (实测: 长按变成
                // "进度条闪一下然后焦点跑到左边"). 那几发该继续推圆点, 交给下面的分层路由
                overlay.layer == TvPlayerLayer.CONTROLS && !progressSliderState.isPreviewing &&
                        (key == Key.DirectionUp || key == Key.DirectionDown ||
                                key == Key.DirectionLeft || key == Key.DirectionRight) ->
                    return@router false

                else -> {} // 返回 / 播放暂停 / 上下集 …… 全部照常, 交给下面的分层路由
            }
        }
        // 「接下来播放」倒计时态 (选集条自己展开的那一档).
        //
        // **方向键一按就退出这一态**, 就地变成普通选集条 —— 提示行消失、渐隐的卡回到全亮、锚位框
        // 从倒计时环变回普通描边, 而卡片行与焦点一动不动. 方向键 = "我要自己挑", 那一刻默认那一集
        // 就不该再摆着倒数.
        //
        // **一个键都不吞** (返回除外): 退出只是摘掉装饰, 方向键照常在选集条里移动/收起, 确认键
        // 照常播聚焦的那一集. 返回则给一条逃生路 —— 直接回纯视频态 (而不是退成普通选集条,
        // 那样人还得再按一次返回才能回到画面). 各家都给这个口子 (Kodi 的返回、Jellyfin 的
        // Cancel). **不动自动连播本身**: 那是设置里的全局开关说了算, 见 exitUpNextCountdown.
        //
        // 播放/暂停这类键**不退出**: 它们不表示"我要挑集", 而倒计时是按播放位置算的 ——
        // 一暂停它自己就冻住了, 提示留在原处正好 (恢复播放接着倒数)
        if (overlay.upNextCountdown) {
            if (isBack) {
                overlay.markInteraction()
                if (isKeyUp) {
                    upNext.dismiss()
                    overlay.hideAll()
                }
                return@router true
            }
            if (key == Key.DirectionUp || key == Key.DirectionDown ||
                key == Key.DirectionLeft || key == Key.DirectionRight
            ) {
                overlay.exitUpNextCountdown()
            }
        }
        // 片尾窗口里, 从"退出倒计时后的普通选集条"按返回: **就地退回上一档** (提示行与倒计时环
        // 回来, 焦点回到下一集那张卡), 而不是收起一切.
        //
        // 打断只是"我先自己看看", 不等于"别提示了" —— 人还在这一集里, 返回该把上一档还给他.
        // 层级不变, 所以这一下没有任何动画可播 (收起再自动展开会让选集条滑出去又滑回来,
        // 真机上就是"按返回闪一下"). 再按一次返回才是"收掉这次提示 + 回纯视频" (走上面那条)
        if (isBack && !overlay.upNextCountdown && upNext.visible &&
            overlay.layer == TvPlayerLayer.CONTROLS && overlay.episodeStripExpanded &&
            overlay.focusRegion == TvPlayerFocusRegion.EPISODES
        ) {
            overlay.markInteraction()
            // 焦点此刻就在选集条的某张卡上 (判据里那条 focusRegion), 所以不送焦:
            // 换到下一集那张卡由轮播自己的送焦通道做
            if (isKeyUp) overlay.enterUpNextCountdown(focusStrip = false)
            return@router true
        }
        // 预告段的选集条上按返回: 与倒计时态那一下同义 —— 收掉这一趟提示并回纯视频态.
        // (那一档是我们替用户摆出来的, 他的返回键该能一次退干净, 而不是先退成"普通选集条")
        if (isBack && upNext.preRoll && !upNext.visible &&
            overlay.layer == TvPlayerLayer.CONTROLS && overlay.episodeStripExpanded &&
            overlay.focusRegion == TvPlayerFocusRegion.EPISODES
        ) {
            overlay.markInteraction()
            if (isKeyUp) {
                upNext.dismiss()
                overlay.hideAll()
            }
            return@router true
        }
        // 侧边 sheet (数据源/选集/弹幕设置) 打开: 返回关闭, 其余交给 sheet 内部导航
        if (anySheetVisible) {
            overlay.markInteraction()
            if (isBack) {
                if (isKeyUp) sheetsController.close()
                return@router true
            }
            return@router false
        }

        // 新的一次按下 = 用户在面板里按的, 开面板那次按住到此为止 (抬起丢了也不会吞掉之后的上键)
        if (key == Key.DirectionUp && isKeyDown && event.isAutoRepeat == false) upKeyOpenedSources = false
        when (overlay.layer) {
            TvPlayerLayer.HIDDEN -> {
                // 确认键: 短按切换播放, **长按倍速** (与手机端长按画面同一功能).
                //
                // 因此这一档必须等抬起才知道是哪一种, 不能像别的键那样在 KeyDown 上就动手 ——
                // 在 KeyDown 上暂停的话, 长按会先闪一下暂停再变速. 专用的播放/暂停键不在此列
                // (它语义单一, 保持按下即响应).
                if (key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter) {
                    if (isKeyDown) {
                        // 连发 KeyDown (按住时约 50ms 一次) 只算同一次按下. **只认新的一次按下起手** (repeatCount == 0):
                        // 别的层里起手、按住途中换到本层的那次按住 (如控制层按钮上长按开窗口时先收起了控制层),
                        // 剩下的连发落到这里, 不能被当成一次新的长按倍速
                        if (!confirmKeyHeld && event.isAutoRepeat != true) {
                            confirmKeyHeld = true
                            confirmKeyHoldTick++
                        }
                    } else if (isKeyUp) {
                        // 本层见过它按下才算数: 同上, 别处起手的那次按住在这里抬起, 不是"短按切换播放"
                        val pressedHere = confirmKeyHeld
                        confirmKeyHeld = false
                        // 倍速已生效 = 这是长按, 抬起只负责还原 (由下面的长按协程做), 不切换播放.
                        // 此刻 fastForwarding 一定还是 true: 协程挂在"等松手"上, 要到下一次
                        // 调度才会走到还原, 而这里是同一次事件回调内同步读的
                        if (pressedHere && !fastForwarding) {
                            // 暂停态下恢复播放不唤出控制层 (画面动起来即反馈); 播放态下暂停仍唤出.
                            // 按播放意图判断而非严格 isPlaying: 缓冲中按一下应当是"暂停", 不是"恢复"
                            val resuming = !vm.player.state.value.playWhenReady
                            vm.player.togglePlayWhenReady()
                            if (!resuming) overlay.showControls()
                        }
                    }
                    return@router true
                }
                // 单次快进退在**抬起**时才做: 按下那一刻分不出这一下是"单击跳 5 秒"还是
                // "长按找位置", 先跳的话长按必然白跳一格再进拖拽态 (实测就是这个观感).
                // 连发过 (长按) 或者已经升级成拖拽预览的, 抬起什么都不做
                if (isKeyUp && (key == Key.DirectionLeft || key == Key.DirectionRight)) {
                    if (repeatsAtRelease <= 1 && !progressSliderState.isPreviewing) {
                        val forward = key == Key.DirectionRight
                        vm.player.skip(
                            if (forward) TV_PLAYER_SEEK_STEP_MILLIS else -TV_PLAYER_SEEK_STEP_MILLIS,
                        )
                        seekFlash.flash(forward)
                    }
                    return@router true
                }
                if (!isKeyDown) return@router false
                when (key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        // 暂停态下恢复播放不唤出控制层 (画面动起来即反馈); 播放态下暂停仍唤出
                        val resuming = !vm.player.state.value.playWhenReady
                        vm.player.togglePlayWhenReady()
                        if (!resuming) overlay.showControls()
                        true
                    }

                    // 上键 = 选源面板 (控制层上没有「数据源」按钮; 提示见 TvPlayerSourcesHint), 下键 = 控制层
                    Key.DirectionUp -> {
                        upKeyOpenedSources = true
                        overlay.openSources()
                        true
                    }

                    Key.DirectionDown -> {
                        overlay.showControls()
                        true
                    }

                    // 单按: 快进退不唤出控制层 (调时间轴不该把画面下半压掉一半再等 5 秒自动
                    // 隐藏), 反馈走中央快进退图标, 见 [TvSeekFlash]. **动作在抬起时才做**,
                    // 见上面那段 isKeyUp.
                    //
                    // 连按: 第二次按键落在"中央反馈还没消失"的窗口里 (约 0.6 秒) 就升级成拖拽
                    // 预览态 —— 连按说明用户不是想微调 5 秒, 而是要找位置, 这时给进度条 +
                    // 缩略图才有用. 判据直接用 seekFlash.visible, 与用户看到的东西严格一致,
                    // 不另外开一个跟视觉无关的计时器.
                    //
                    // 长按: 第二发连发 KeyDown 就进拖拽态, **一次单跳都不做** —— 长按的意思
                    // 从来就是"找位置", 先跳一格再进预览是白跳
                    Key.DirectionLeft, Key.DirectionRight -> {
                        val forward = key == Key.DirectionRight
                        if (seekFlash.visible || scrubHoldRepeats > 1) {
                            enterScrub(forward, scrubHoldRepeats)
                        }
                        true
                    }

                    Key.MediaFastForward -> {
                        if (vm.episodeSelectorState.hasNextEpisode) vm.episodeSelectorState.selectNext()
                        true
                    }

                    Key.MediaRewind -> {
                        if (vm.episodeSelectorState.hasPrevEpisode) vm.episodeSelectorState.selectPrev()
                        true
                    }

                    // Back 不消费: 交给系统返回, 退出播放器
                    else -> false
                }
            }

            TvPlayerLayer.CONTROLS -> {
                overlay.markInteraction()
                if (isBack) {
                    if (isKeyUp) {
                        // 面板条目上: 返回退一层, 回到打开它的胶囊 (面板留着, 同胶囊上方的画廊); 其余: 全部隐藏.
                        // 拖拽预览中: 丢弃圆点位置, 画面留在原处, 播放状态恢复成进来之前的样子 (返回 = 取消)
                        if (overlay.focusRegion == TvPlayerFocusRegion.PANEL) {
                            if (overlay.activePanel != null) overlay.detailLayers.focusPill() else overlay.focusProgress()
                        } else {
                            exitScrub(commit = false)
                        }
                    }
                    return@router true
                }
                // 拖拽预览中: 除左右 (挪圆点) / 确认与播放 (去) / 返回 (不去) 之外一律吞掉.
                // 上下键换焦点区域会让界面和圆点位置对不上, 换集则直接把圆点所指的时间轴换掉.
                // KeyUp 也吞: 空间焦点导航只吃 KeyDown, 但放行 KeyUp 没有意义
                if (progressSliderState.isPreviewing) {
                    when (key) {
                        Key.DirectionUp, Key.DirectionDown, Key.MediaFastForward, Key.MediaRewind ->
                            return@router true

                        else -> {}
                    }
                }
                if (!isKeyDown) return@router false
                when (key) {
                    // 图标行再往下: 展开选集条 (Prime 形态, 焦点落当前集卡片);
                    // 确认无分集 (未开播/加载失败) 才直通详情页, 数据未到则等就绪后自动展开.
                    // 选集条内再往下: 详情页 (第三层)
                    Key.DirectionDown -> when {
                        // 起跳点通常是图标行; 但用户可以把那一行的按钮**一颗不剩**地藏掉
                        // (见 TvPlayerChromeLayout), 那时焦点永远到不了 BOTTOM_ROW —— 起跳点
                        // 让给进度条, 否则选集条与内嵌详情页在播放器里再没有入口 (见 bottomRowPresent)
                        overlay.focusRegion == TvPlayerFocusRegion.BOTTOM_ROW ||
                                (overlay.focusRegion == TvPlayerFocusRegion.PROGRESS &&
                                        !overlay.bottomRowPresent) -> {
                            downKeyLatched = true
                            when (overlay.episodeStrip) {
                                TvEpisodeStripState.AVAILABLE -> overlay.expandEpisodeStrip()
                                // 还在加载: 记下意图等就绪 (跳详情页是"确认无分集"才该做的)
                                TvEpisodeStripState.LOADING -> overlay.expandEpisodeStripWhenReady()
                                TvEpisodeStripState.EMPTY -> overlay.openDetails()
                            }
                            true
                        }

                        overlay.focusRegion == TvPlayerFocusRegion.EPISODES -> {
                            downKeyLatched = true
                            overlay.openDetails()
                            true
                        }

                        else -> false // 其余交给空间焦点导航
                    }

                    // 选集条内按上键: 收起选集条, 控制行回来, 焦点还给图标行
                    Key.DirectionUp ->
                        if (overlay.focusRegion == TvPlayerFocusRegion.EPISODES) {
                            overlay.collapseEpisodeStrip()
                            true
                        } else {
                            false
                        }

                    // 进度条行的左右键 = 拖拽预览 (圆点走, 画面不跟着跳), 与纯视频态连按两次进来的
                    // 是同一个态: 焦点已经在进度条上, 就不必再要求"连按"作为意图确认了.
                    // 首次进入由 beginScrub 按设置决定暂不暂停 (见 TvScrubPlayback)
                    // 拖拽预览中不看 focusRegion: 那会儿屏上唯一有意义的就是圆点, 焦点在哪儿
                    // 不重要 —— 而纯视频态长按进来的那一瞬, 焦点还没从别处 (OP/ED 提示按钮)
                    // 挪到进度条上, 卡着判据的话这几发会被当成焦点导航
                    Key.DirectionLeft, Key.DirectionRight ->
                        if (progressSliderState.isPreviewing ||
                            overlay.focusRegion == TvPlayerFocusRegion.PROGRESS
                        ) {
                            beginScrub()
                            scrubStep(forward = key == Key.DirectionRight, repeats = scrubHoldRepeats)
                            true
                        } else {
                            false
                        }

                    // 拖拽预览中: 确认 = 跳到圆点并继续播放 (控制层留着, 见 exitScrub)
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> when {
                        overlay.focusRegion == TvPlayerFocusRegion.PROGRESS -> {
                            if (progressSliderState.isPreviewing) exitScrub(commit = true)
                            else vm.player.togglePlayWhenReady()
                            true
                        }

                        // 控制层刚开、焦点还没落到哪一行 (纯视频态按确定暂停后紧接着又按一下): 放出去的话 Compose 把没人消费的
                        // 确定键当成「进入子项」, 从根节点进到最左上那颗胶囊 (默认相关推荐, 一聚焦就浮出面板). 按焦点正要去的
                        // 地方算: 去进度条就同进度条上的确定, 去别处就吞掉. 焦点由下面的补发送到位 (这一下按键取消了在途送焦)
                        overlay.focusRegion == TvPlayerFocusRegion.NONE || focus.isFocused(TvPlayerFocusTarget.ROOT) -> {
                            if (overlay.pendingFocus.first == TvPlayerFocusTarget.PROGRESS) {
                                if (progressSliderState.isPreviewing) exitScrub(commit = true)
                                else vm.player.togglePlayWhenReady()
                            }
                            true
                        }

                        else -> false
                    }

                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        // 播放键在拖拽预览中与确认键同义 (遥控器上播放/暂停通常是同一个物理键;
                        // 拖拽态里按它的意思只可能是"从这儿开始播", 边播边选时也一样)
                        if (progressSliderState.isPreviewing) exitScrub(commit = true)
                        else vm.player.togglePlayWhenReady()
                        true
                    }

                    Key.MediaFastForward -> {
                        if (vm.episodeSelectorState.hasNextEpisode) vm.episodeSelectorState.selectNext()
                        true
                    }

                    Key.MediaRewind -> {
                        if (vm.episodeSelectorState.hasPrevEpisode) vm.episodeSelectorState.selectPrev()
                        true
                    }

                    else -> false
                }
            }

            // 选源面板: 返回在进去的那一层里先退一层, 否则直接关 (记下焦点停在哪, 再打开落回去); 方向键与确定键全交给面板 (它自己判, 一个都不放给
            // Compose 的焦点搜索). 焦点还没进面板时 (刚打开、从别处回来) 先把焦点送进去, 这一下吞掉
            TvPlayerLayer.SOURCES -> when {
                // 开面板那次按住的上键
                key == Key.DirectionUp && upKeyOpenedSources -> {
                    if (isKeyUp) upKeyOpenedSources = false
                    true
                }

                isBack -> {
                    if (isKeyUp && !sourcePanel.back()) closeSourcePanel(keepPosition = true)
                    true
                }

                !sourcePanel.hasFocus -> {
                    if (isKeyDown) sourcePanel.requestEntryFocus()
                    true
                }

                else -> false
            }

            TvPlayerLayer.DETAILS -> when {
                // 详情页内按返回: 隐藏整个覆盖层回纯视频 (方案约定, 不走详情页内部返回分层)
                isBack -> {
                    if (isKeyUp) overlay.hideAll()
                    true
                }

                key == Key.MediaPlayPause || key == Key.MediaPlay || key == Key.MediaPause -> {
                    if (isKeyDown) vm.player.togglePlayWhenReady()
                    true
                }

                // 加载态 (转圈占位): 页面还没组合, 按键接线与可聚焦节点都不存在 —— 上键在这里
                // 代为兑现"回选集条" (无分集时 returnToEpisodeStrip 自己退回控制层), 下键消费掉.
                // 放行的话空间焦点搜索从全屏根节点出发无候选, 观感是按键蒸发 (见
                // overlay.detailsContentComposed 的文档). 页面组合出来后照旧全部放行给它自己.
                !overlay.detailsContentComposed &&
                        (key == Key.DirectionUp || key == Key.DirectionDown) -> {
                    if (isKeyDown && key == Key.DirectionUp) overlay.returnToEpisodeStrip()
                    true
                }

                else -> false
            }
        }
    }

    // ---- 焦点落点解析 ----
    // overlay 只描述播放器状态机要去哪里; TvFocusScope 负责等待对应节点附着并单次送焦.
    // PANEL 由面板宿主自己的作用域消化.
    // ROOT 的落点会被改派: 纯视频态下 OP/ED 提示按钮若还在场, 屏上唯一能聚焦的就是它,
    // 焦点就该在它身上 (返回收起控制层 / 自动隐藏 / 进页面就赶上 OP …… 所有走 ROOT 的路一视同仁).
    // 每次尝试都重新判一遍: 按钮可能在解析途中出现或消失.
    // 收在解析器这一个口子上, 而不是让"抢按钮"和"抢根节点"两个循环并发 —— 那是互抢焦点的老坑
    fun skipTipOwnsRootFocus() = vm.playerSkipOpEdState.run { showSkipTips || canSkipNow }

    /**
     * 纯视频态下 ROOT 的焦点该改派给谁; null = 就落根节点.
     *
     * OP/ED 提示按钮是"纯视频态下屏上唯一能聚焦的东西", 所以走 ROOT 的每条路 (返回收起控制层 /
     * 自动隐藏 / 进页就赶上 OP) 都该落到它身上. 片尾的「接下来播放」不走这里 —— 它展开的是
     * 选集条, 层级变成 CONTROLS, 落点由状态机自己请求 (EPISODE_STRIP).
     */
    fun floatingTipRootFocus(): TvFocusKey? = when {
        skipTipOwnsRootFocus() -> TvEpisodeFocus.SKIP_TIP
        else -> null
    }
    fun sendPendingFocus() {
        val target = overlay.pendingFocus.first
        val expectedLayer = when (target) {
            TvPlayerFocusTarget.ROOT -> TvPlayerLayer.HIDDEN
            TvPlayerFocusTarget.PROGRESS,
            TvPlayerFocusTarget.EPISODE_STRIP,
            TvPlayerFocusTarget.BOTTOM_ROW -> TvPlayerLayer.CONTROLS
            TvPlayerFocusTarget.PANEL -> return
        }
        if (overlay.layer != expectedLayer) return
        focus.request(
            if (target == TvPlayerFocusTarget.ROOT) floatingTipRootFocus() ?: target else target,
        )
    }
    LaunchedEffect(Unit) {
        snapshotFlow { overlay.pendingFocus }.collect { sendPendingFocus() }
    }
    // **补发**: 用户按键会取消在途送焦 (框架不与用户抢焦点, 见 tvFocusNavSignal). 一般情况下这是
    // 对的, 但"刚开的这一层还没拿到焦点"时取消是有害的 —— 层已经切了、焦点还留在上一层, 之后的
    // 按键被根路由当成"在本层内导航"而无处可去, 整层方向键失灵, 只能靠返回收层复位.
    //
    // 真机复现 (2026-08-22 冷启动进播放器连按两下下键, 必现): 第一下开控制层并请求 PROGRESS,
    // 控制层组合完锚点已附着; 第二下的 navSignal 把 (PROGRESS, 1) 清掉, 之后八次下键只剩 [nav],
    // 一个 [req] 都没有.
    //
    // 判据 layer == CONTROLS && focusRegion == NONE 精确就是这个坏状态: openControls 把区域置
    // NONE, 而区域只在某一行**真的获焦**时才被写回 (失焦不清除, 见 TvPlayerFocusRegion).
    // 幂等且不会自旋: 每次补发都由一次真实按键驱动, 目标已持焦时 TvFocusScope.request 直接空转.
    //
    // 第二档判据 "控制层开着而 ROOT 持焦" 同样是**定义上的坏状态** (ROOT 只该在纯视频态收焦):
    // 焦点在别的子树里随节点销毁而死时 (详情层淡出把偷回去的焦点带走, 2026-08-28 真机日志),
    // 全局兜底把焦点丢回 ROOT, 而 focusRegion 停在陈旧值 (EPISODES/BOTTOM_ROW) —— 第一档判据
    // 盖不住, 上键被陈旧区域分支空转消费或落入空间搜索死路, 表现为"方向键全没反应".
    LaunchedEffect(Unit) {
        snapshotFlow { focus.userNavGeneration }.drop(1).collect {
            if (overlay.layer == TvPlayerLayer.CONTROLS &&
                (overlay.focusRegion == TvPlayerFocusRegion.NONE ||
                        focus.isFocused(TvPlayerFocusTarget.ROOT))
            ) {
                sendPendingFocus()
            }
        }
    }
    // 焦点移到进度条/图标行时收起浮出面板 (聚焦交接的瞬时 NONE 不清除)
    LaunchedEffect(Unit) {
        snapshotFlow { overlay.focusRegion }.collectLatest { region ->
            if (region == TvPlayerFocusRegion.PROGRESS || region == TvPlayerFocusRegion.BOTTOM_ROW) {
                overlay.activePanel = null
            }
            // 兜底: 焦点若离开了进度条, 拖拽预览就地取消 (不 seek). 按键路由已经把拖拽态里的
            // 上下键吞掉了, 正常走不到这里 —— 但焦点也可能被非按键路径挪走 (自动连播换集、
            // 侧边 sheet 被别处打开), 那时圆点脱离播放位置留在屏上, 后续显示全是错的.
            //
            // NONE 不算离开: 它是焦点交接的瞬时值, 也是 showControls() 写下的初值 ——
            // 连按进拖拽态正是"先置 NONE 再设预览", 按 NONE 取消会当场把刚进的态撤销掉
            if (region != TvPlayerFocusRegion.PROGRESS && region != TvPlayerFocusRegion.NONE) {
                progressSliderState.cancelPreview()
            }
        }
    }
    // 长按确认键倍速播放 (与手机端长按画面同一功能, 见 PlayerFastSkipState).
    //
    // 倍数复用设置里的"长按倍速倍率" (默认 2.5x —— 3 倍弹幕会跳, 见上游 #1524), 不另开一个开关.
    //
    // collectLatest: 松手前又按一次会重启计时, 而旧一轮的 finally 负责把倍速还原回去,
    // 不会把"倍速中的倍速"记成原速
    LaunchedEffect(Unit) {
        snapshotFlow { confirmKeyHoldTick }.collectLatest { tick ->
            if (tick == 0) return@collectLatest // 初值, 还没按过
            delay(TV_FAST_FORWARD_HOLD_MILLIS)
            if (!confirmKeyHeld) return@collectLatest // 短按, 已经在抬起时当切换播放处理了
            val playbackSpeed = vm.player.features[PlaybackSpeed] ?: return@collectLatest
            val originalSpeed = playbackSpeed.value
            // 平板上开着控制层长按 (见触屏的 canHold): 先收起来再倍速, 下面"挂到松手"按纯视频态等
            if (tablet != null && overlay.layer == TvPlayerLayer.CONTROLS) overlay.hideAll()
            fastForwarding = true
            try {
                playbackSpeed.set(vm.videoScaffoldConfig.fastForwardSpeed)
                // 挂到松手为止. 也监视层级: 松手事件有可能压根收不到 (期间焦点被别处抢走,
                // 比如自动连播换集), 那样倍速会一直挂着不还原
                snapshotFlow { confirmKeyHeld && overlay.layer == TvPlayerLayer.HIDDEN }.first { !it }
            } finally {
                // 取消 (离屏/重启一轮) 也要还原, 所以放在 finally 而不是挂起之后
                playbackSpeed.set(originalSpeed)
                fastForwarding = false
                // 这一发有可能没落到播放器上 (见下方补发协程), 挂个待办.
                // isPlaying 一并记下来: false 就是那条会丢还原的路, 与下面那条补发日志的时间差
                // 即"丢了多久才被补上" —— 判断有没有真的复现到那条路, 只能靠这一对日志
                logger.info {
                    "Fast forward ended, restoring speed to $originalSpeed " +
                            "(isPlaying=${vm.player.state.value.isPlaying})"
                }
                pendingSpeedRestore = originalSpeed
            }
        }
    }
    // 倍速还原补发: 等播放器真的在播了, 再把原速发一遍.
    //
    // **mediamp 0.3.0 的 `PlaybackSpeed.set` 只在 `isPlaying` 为真时才下发速率**
    // (AbstractMediampPlayer.machinePlaybackSpeed): `flow.value` 与 `desiredRate` 无条件更新,
    // 但 `setRateImpl` 外面套着 `if (_state.value.isPlaying)`. 而两处"恢复播放时补发速率"的分支
    // 又都写着 `desiredRate != 1f` 才补 —— **1f 被当成了"不用管"**.
    //
    // 于是"长按倍速 → 撞上缓冲 → 松手"这条路上还原会整个丢掉: 松手那一刻 isPlaying 是 false
    // (正在缓冲), set(1f) 只改了显示与 desiredRate; 缓冲结束恢复播放时, 补发又因为 desiredRate
    // 正好是 1f 而跳过. 结果是播放器一直停在长按时的 2.5x, 而界面上倍速按钮显示的是原速
    // (它只在 speed == 1.0f 时不带数字) —— 用户手动去滑块上改一次才能解开.
    //
    // 补发放在独立协程而不是上面的 finally 里: finally 不能挂起, 而那一轮随时可能被取消.
    // 等 `!fastForwarding` 是防止补发跑去覆盖用户新起的一轮长按.
    LaunchedEffect(Unit) {
        snapshotFlow { pendingSpeedRestore }.collectLatest { target ->
            if (target == null) return@collectLatest
            val playbackSpeed = vm.player.features[PlaybackSpeed] ?: return@collectLatest
            combine(vm.player.state, snapshotFlow { fastForwarding }) { state, forwarding ->
                state.isPlaying && !forwarding
            }.first { it }
            logger.info { "Re-applying playback speed $target after fast forward" }
            playbackSpeed.set(target)
            pendingSpeedRestore = null
        }
    }
    // 组合销毁时把还没补发出去的那一次交接给会话级 scope.
    //
    // 上面那个补发协程与 pendingSpeedRestore 都只活到本页组合为止, 而播放会话由
    // RetainedPlaybackSessionHolder 持有, 活得比播放页久 (退出播放页只是暂停, 下次从侧边栏
    // 回来接着播). 于是"松手时正在缓冲 → 缓冲还没结束就按返回退出"这条路上待办会随组合一起丢掉,
    // 且再没有人会纠正它: desiredRate 此刻正好已经被写成 1f, 而 mediamp 两处"恢复播放时补发"
    // 的分支都要求 desiredRate != 1f. 结果是回到播放页继续看时画面声音仍是长按时的倍速.
    //
    // 交接后不再看 fastForwarding: 页面都没了, 不可能再有新一轮长按来跟它抢.
    DisposableEffect(vm) {
        onDispose {
            val target = pendingSpeedRestore ?: return@onDispose
            val playbackSpeed = vm.player.features[PlaybackSpeed] ?: return@onDispose
            // Dispatchers.Main 不能省: backgroundScope 跑在 Default 上, 而 PlaybackSpeed.set
            // 里有 checkMainThread (mediamp 是先写 valueFlow 再碰播放器, 抛了就变成假倍速)
            vm.backgroundScope.launch(Dispatchers.Main) {
                vm.player.state.first { it.isPlaying }
                logger.info { "Re-applying playback speed $target after leaving player page" }
                playbackSpeed.set(target)
            }
        }
    }
    // 自动隐藏 (Prime 行为): 播放中且无面板/侧 sheet/下拉/输入态/选集条, 5 秒无按键收起.
    // 用 snapshotFlow 而非 LaunchedEffect key, 避免每次按键使本组合作用域失效
    //
    // 本页不在前台 (从面板点开了别的页面, 如相关推荐的条目详情页) 期间一律不隐藏:
    // 隐藏会把控制层整棵子树移除, 回来时焦点已经无处可还 —— 组件留着, 焦点才回得去
    // (回来后由下面的焦点看门狗送回面板条目/进度条).
    //
    // **选集条展开着也不隐藏** (2026-09-05 加): 与面板/弹层同一条理由 —— 用户正在这个东西里
    // 操作 (逐集看剧照与简介), 5 秒偏短. 展开态只在层是 CONTROLS 时才真的在屏上, 而回到
    // CONTROLS 的两条路要么 showControls() 把它复位成 false、要么 returnToEpisodeStrip() 有意
    // 置真, 所以这里不会读到隐藏期遗留的陈旧真值 (hideAll 刻意不复位它, 见 TvPlayerOverlayState).
    // 副作用是选集条开着就会一直挂在画面上, 与"暂停时不隐藏"同一档取舍: 用户自己按返回/上键收.
    //
    // **播放意图 (playWhenReady) 也是键**: 暂停着就不计时; 从别处恢复播放 (Web 控制台 / 一起看同步) 不经按键、
    // interactionTick 不动, 原来到点查到暂停就作罢、之后再没人重新计时, 控制层一直挂着. 现在恢复播放本身
    // 就重新数 5 秒, 与从哪儿恢复无关. combine 之后不能去重: 每次按键都要把计时重置
    //
    // **拖拽预览中也不隐藏**: 边播边选时播放意图一直为真, 5 秒一到控制层连同圆点一起收掉, 选到一半的
    // 位置就没了 (拖动时暂停的话, 本来就因为暂停不收)
    LaunchedEffect(Unit) {
        combine(
            snapshotFlow {
                listOf(
                    overlay.layer, overlay.interactionTick, overlay.activePanel,
                    overlay.openPopupCount, overlay.danmakuInputExpanded, anySheetVisible,
                    overlay.replyingComment != null, pageForeground.value,
                    overlay.episodeStripExpanded, progressSliderState.isPreviewing,
                )
            },
            vm.player.state.map { it.playWhenReady }.distinctUntilChanged(),
        ) { _, playWhenReady -> playWhenReady }.collectLatest { playWhenReady ->
            if (overlay.layer != TvPlayerLayer.CONTROLS) return@collectLatest
            if (overlay.activePanel != null || overlay.openPopupCount > 0 ||
                overlay.danmakuInputExpanded || anySheetVisible ||
                overlay.replyingComment != null || !pageForeground.value ||
                overlay.episodeStripExpanded || progressSliderState.isPreviewing
            ) {
                return@collectLatest
            }
            // 暂停时不自动隐藏 (Prime 行为). 用 playWhenReady 而非严格 isPlaying: 卡在缓冲上不该把控制层永久钉住
            if (!playWhenReady) return@collectLatest
            delay(TV_PLAYER_AUTO_HIDE_MILLIS)
            if (vm.player.state.value.playWhenReady) {
                overlay.hideAll()
            }
        }
    }

    // 纯视频态贴底的细进度条 (TvIdleProgressBar) 此刻在不在: 画它的地方与触屏手势 (在它上面横拖按手指位置跳) 共用
    fun idleProgressBarShown(): Boolean =
        overlay.layer == TvPlayerLayer.HIDDEN && !skipTipVisible &&
            !anySheetVisible && vm.videoScaffoldConfig.effectiveIdleProgressBarHeightDp > 0

    // 播放/暂停键递给整棵组合: 独立窗口 (弹窗 / 下拉菜单 / 一起看) 的按键到不了上面那个根路由,
    // 它们在自己的内容根上挂 Modifier.tvPlayPauseKey() 读这里
    // 触屏 (平板装了 TV 包) 的手势落点: 与根路由调同一批局部函数, 语义对照见 [TvPlayerTouchLayer].
    // 电视上 touchInput 为 false, 手势层根本不组合 (开关见 TvTouchInput.kt)
    val touchInput = LocalTvTouchInputEnabled.current
    // 电视上连这个落点对象都不建 (每次重组都会分配一把 lambda)
    val touchScrub = if (touchInput) remember { TvTouchScrubState() } else null
    val seekStreak = if (touchInput) remember { TabletSeekStreakState() } else null
    // 跳 deltaMillis (负数后退), 落点由 TabletSeekStreakState 接着上一下算, 不唤出控制层; 拖拽预览中先取消预览
    fun streakSeek(streak: TabletSeekStreakState, deltaMillis: Long) {
        if (progressSliderState.isPreviewing) exitScrub(commit = false)
        vm.player.seekTo(
            streak.step(
                forward = deltaMillis > 0,
                currentMillis = progressSliderState.currentPositionMillis,
                totalMillis = progressSliderState.totalDurationMillis,
                stepMillis = abs(deltaMillis),
            ),
        )
    }
    val touchHandler = if (touchScrub == null || seekStreak == null) null else TvPlayerTouchHandler(
        layer = { overlay.layer },
        // 平板上控制层开着也能长按倍速 (同哔哩哔哩), 倍速协程起来时先把控制层收起; 发弹幕、回复评论时不算
        canHold = {
            overlay.layer == TvPlayerLayer.HIDDEN || (
                tablet != null && overlay.layer == TvPlayerLayer.CONTROLS &&
                    !overlay.danmakuInputExpanded && overlay.replyingComment == null
                )
        },
        onPressStart = {
            // 与确认键 KeyDown 同一记账: 倍速协程按 TV_FAST_FORWARD_HOLD_MILLIS 判长按. 平板锁屏时不倍速
            if (!confirmKeyHeld && tablet?.gesturesLocked != true) {
                confirmKeyHeld = true
                confirmKeyHoldTick++
            }
        },
        onPressEnd = { confirmKeyHeld = false },
        isFastForwarding = { fastForwarding },
        onTap = {
            when (overlay.layer) {
                // 单击只唤出控制层, 不切播放 (平板惯例; 遥控器确认键是"切播放并唤出").
                // 不送焦点: 平板的控件 (TabletPlayerControls) 都是点的, 没有可聚焦的进度条.
                // 手机竖屏在视频下面发弹幕时 (见 TabletPhoneDanmakuRow) 点画面只收起输入框
                TvPlayerLayer.HIDDEN ->
                    if (overlay.danmakuInputExpanded) overlay.danmakuInputExpanded = false else overlay.showControls(focusProgress = false)
                // 空白处单击 = 收起; 拖拽预览中 = 取消 (与返回键同义)
                TvPlayerLayer.CONTROLS -> {
                    if (progressSliderState.isPreviewing) exitScrub(commit = false) else overlay.hideAll()
                }

                TvPlayerLayer.DETAILS -> Unit
                TvPlayerLayer.SOURCES -> closeSourcePanel()
            }
        },
        onDoubleTap = double@{
            if (tablet?.gesturesLocked == true) return@double
            // 与播放/暂停键同义 (见根路由): 暂停态恢复不唤出控制层, 播放态暂停仍唤出
            val resuming = !vm.player.state.value.playWhenReady
            vm.player.togglePlayWhenReady()
            if (!resuming) overlay.showControls(focusProgress = false)
        },
        // 设置里选了「只播放和暂停」时两侧也不跳 (见 TabletDoubleTap)
        canSideSeek = {
            vm.videoScaffoldConfig.tabletDoubleTap == TabletDoubleTap.SIDE_SEEK &&
                progressSliderState.totalDurationMillis > 0L && tablet?.gesturesLocked != true
        },
        // 双击两侧 / 连着点 (同遥控器左右键, 不唤出控制层)
        onSideSeek = { forward -> streakSeek(seekStreak, if (forward) TABLET_DOUBLE_TAP_SEEK_STEP_MILLIS else -TABLET_DOUBLE_TAP_SEEK_STEP_MILLIS) },
        seekStreakActive = { seekStreak.visible },
        endSeekStreak = { seekStreak.end() },
        onLevelDragStart = { left -> tablet?.gesturesLocked != true && levelGestures?.start(left) == true },
        onLevelDrag = { heightFraction -> levelGestures?.drag(heightFraction) },
        onLevelDragEnd = { levelGestures?.end() },
        canScrub = {
            progressSliderState.totalDurationMillis > 0L &&
                    !overlay.danmakuInputExpanded && overlay.replyingComment == null && tablet?.gesturesLocked != true
        },
        onScrubStart = {
            val total = progressSliderState.totalDurationMillis
            touchScrub.anchorMillis = if (progressSliderState.isPreviewing) {
                (progressSliderState.displayPositionRatio * total).toLong()
            } else {
                progressSliderState.currentPositionMillis
            }
            // 与 enterScrub 同一套: 中央箭头让位, 按设置暂停 (见 TvScrubPlayback), 唤出进度条
            seekFlash.cancel()
            beginScrub()
            if (overlay.layer == TvPlayerLayer.HIDDEN) overlay.showControls(focusProgress = false)
        },
        onScrub = { widthFraction ->
            val total = progressSliderState.totalDurationMillis
            if (total > 0L) {
                val target = (touchScrub.anchorMillis + (widthFraction * TV_TOUCH_SCRUB_FULL_WIDTH_MILLIS).toLong())
                    .coerceIn(0L, total)
                progressSliderState.previewPositionRatio(target.toFloat() / total)
            }
        },
        idleBarShown = { idleProgressBarShown() },
        onScrubTo = { ratio -> if (progressSliderState.totalDurationMillis > 0L) progressSliderState.previewPositionRatio(ratio) },
        onScrubEnd = { commit -> exitScrub(commit) },
        canFullScreenGesture = { tablet != null && !tablet.gesturesLocked && overlay.layer != TvPlayerLayer.DETAILS },
        // 张开 / 上滑 = 进全屏, 捏合 / 下滑 = 退出全屏; 已经在那一态时不动. 画面比例不跟手势变 (在 ⋮ 里改)
        onFullScreenGesture = { enter -> if (tablet != null && enter != tablet.fullScreen) tablet.toggleFullScreen() },
    )

    // 平板模式接着键盘时 (见 TabletPlayerKeyboard): 跳转与按住倍速走上面触屏手势那一套
    val keyboardPlayback = if (tablet == null || touchHandler == null || seekStreak == null) null else TabletKeyboardPlayback(
        seek = { delta -> if (progressSliderState.totalDurationMillis > 0L) streakSeek(seekStreak, delta) },
        beginHold = { if (touchHandler.canHold()) touchHandler.onPressStart() },
        endHold = { fastForwarding.also { touchHandler.onPressEnd() } },
        pictureFocused = { focus.isFocused(TvPlayerFocusTarget.ROOT) },
    )

    // 平板模式: 返回先收平板自己那几层 (全屏抽屉 / 全屏 / 右栏面板), 收不了的再按原来的路由走 (见 TabletPlayerBackKeys)
    val tabletBackKeys = if (tablet == null) {
        null
    } else {
        remember(tablet, overlay, progressSliderState) {
            TabletPlayerBackKeys(
                tablet,
                blocked = {
                    overlay.danmakuInputExpanded || progressSliderState.isPreviewing || imageViewer.viewing.value ||
                        overlay.replyingComment != null || anySheetVisible
                },
                onNothingLeft = { if (overlay.layer == TvPlayerLayer.CONTROLS) overlay.hideAll() },
            )
        }
    }
    tabletBackKeys?.GestureHandler()
    val navigator = LocalNavigator.current
    // 平板分栏时视频外跟这一份主题 (下面的强制深色之前的), 见 TabletPlayerFrame
    val pageTheme = LocalThemeSettings.current
    // 平板模式评论面板底下的「写评论…」与一整楼里的回复, 发之前要登录 Bangumi 网站时的登录 (见 TabletCommentCompose.kt); 电视上没有
    val commentComposer = if (tablet != null) rememberPlayerCommentComposer(vm, page, setShowEditCommentSheet, pauseOnPlaying) else null
    if (tablet != null) TouchCommentWebLoginHost(vm.commentEditorState, onSent = { setShowEditCommentSheet(false) })

    CompositionLocalProvider(LocalTvPlayPauseHandler provides togglePlayPause, LocalTabletCommentComposer provides commentComposer) {
        AniTheme(darkModeOverride = DarkMode.DARK) {
            // 播放器本体: 电视上铺满整屏; 平板模式下摆进分栏 / 全屏骨架的视频那一块 (同一个节点, 进出全屏不重建, 见 TabletPlayerFrame)
            val playerRoot: @Composable (Modifier) -> Unit = { rootModifier ->
            Box(
                rootModifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .tvFocusNavSignal(focus)
                    // 触屏: 任何按下都算一次交互 (重置控制层自动隐藏计时), 电视上不存在这一层
                    .tvTouchPressSignal { overlay.markInteraction() }
                    .onPreviewKeyEvent(onRootKeyEvent)
                    .tvFocusAnchor(
                        focus,
                        TvPlayerFocusTarget.ROOT,
                        includeDescendants = false,
                    )
                    .then(if (tablet != null) Modifier.playerKeyFocusHost(vm.playerControllerState) else Modifier)
                    .focusable(), // 根节点可聚焦: 纯视频态持焦收按键
            ) {
                // 弹幕层与视频面的先后看弹幕画在哪 (见 TvDanmakuAroundVideo)
                val subtitleObstructionTop = remember(overlay) { { overlay.subtitleObstructionTopPx() } }
                TvDanmakuAroundVideo(
                    danmaku = {
                        if (vm.player is TvRemotePlayer) return@TvDanmakuAroundVideo // 遥控模式: 弹幕在电视上
                        // 拖动预览画在全屏上时藏起来: 弹幕停在开始拖的那一刻, 盖在预览位置的画面上对不上.
                        // 弹幕层不随控件挪: 控件 (平板的顶栏与渐变底) 画在它上面, 开关控件时弹幕原地不动
                        TraceSection("Izuko:Player/Danmaku") {
                            TvPlayerDanmaku(
                                vm.player, danmakuHostState, vm.uiDanmakuEventFlow,
                                enabled = page.danmakuEnabled,
                                hidden = { seekPreview?.hidesFullScreenExtras == true },
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                    },
                    video = {
                        // 遥控模式: 画面在电视上, 这里铺剧照 (见 TvRemoteVideo)
                        if (tvRemoteVideoBackdrop(vm, page.episodePresentation.episodeId, Modifier.matchParentSize())) return@TvDanmakuAroundVideo
                        // 视频面: 独立稳定槽位, 覆盖层任何变化不触碰. 控制层在场时底部字幕挪到它上面
                        CompositionLocalProvider(LocalSubtitleObstructionTop provides subtitleObstructionTop) {
                            TraceSection("Izuko:Player/VideoPlayer") {
                                VideoPlayer(
                                    vm.player,
                                    Modifier.matchParentSize(),
                                )
                            }
                        }
                    },
                )

                // 平板模式: 出第一帧之前视频框里先放这一集的剧照 (见 TabletEpisodeStill); 电视上不组合
                if (tablet != null) TabletEpisodeStill(vm, page.episodePresentation.episodeId, startHeld, Modifier.matchParentSize())

                // 触屏手势层 (电视上不组合): 在视频面之上、一切覆盖层之下 —— 覆盖层里可点/可滚的节点
                // 在 z 序上压着它, 命中它们的事件到不了这里, 只有落在空白处的手势才算画面手势
                if (touchHandler != null) {
                    TvPlayerTouchLayer(touchHandler, Modifier.matchParentSize())
                }

                // 拖动预览画在全屏上时, 全屏上的画面还是别处的那会儿盖成黑底并提示 (见 SeekPreviewFullScreenLayer)
                if (seekPreview != null) {
                    seekPreview.FullScreenLayer(Modifier.matchParentSize())
                }

                // 缓冲/加载指示 (居中悬浮).
                //
                // 快进退反馈也在画面正中, 而快进必然引发一次重新缓冲 —— 不让路的话每次按左右键
                // 圆弧箭头都和"正在缓冲"叠在一起. 快进反馈优先: 它在场期间把缓冲指示按成隐形,
                // 走完 (约 0.6 秒) 之后若还在缓冲自然露出来.
                //
                // 隐形而不是从组合里摘掉: TvPlayerLoadingLayer 的 collectAsStateWithLifecycle
                // 初值是 VideoLoadingState.Initial, 重新挂载会有一帧非 Succeed 状态, 闪一下
                // "正在自动选择"; 里面"缓冲太久"的 15 秒计时也会跟着重置.
                //
                // 状态读在 graphicsLayer 的 lambda 里: 直接读会让整个播放器界面随反馈的出现/消失重组
                // 主播放器解预览画面时 (见 PlayerSeekPreviewState) 每挪一步都要重新缓冲一下, 取消后跳回原处也要缓冲一下 (全屏停着的就是原处的画面), 都不报
                TraceSection("Izuko:Player/LoadingLayer") {
                    // 遥控模式: 写电视此刻的情况 (见 TvRemoteVideo)
                    if (tvRemoteVideoStatus(vm, page.episodePresentation.episodeId, overlay.layer == TvPlayerLayer.CONTROLS, Modifier.align(Alignment.Center))) return@TraceSection
                    TvPlayerLoadingLayer(
                        vm,
                        // 「按 ▲ 选择数据源」是遥控器的说法; 平板上数据源在画面右上角
                        hintEnabled = overlay.layer == TvPlayerLayer.HIDDEN && tablet == null,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .graphicsLayer { alpha = if (seekFlash.visible || seekPreview?.holdsFrame == true || startHeld) 0f else 1f },
                    )
                }
                // 「打开时先不播放」停着时的播放键 (加载提示这时藏着, 点了才露出来)
                if (startHeld) TabletStartHoldButton(vm, Modifier.align(Alignment.Center))

                // 播放/暂停切换反馈: 画面中央浮现对应图标并渐隐 (监听播放器状态流,
                // 无论切换来自确认键/控制按钮/面板操作都有反馈)
                TvPauseFlash(vm.player, Modifier.align(Alignment.Center))
                TvUnplayableAudioNotice(vm.player)

                // 进播放页就拉本集评论并上报加载状态 (不画任何东西), 评论胶囊据此呼吸 / 显示失败, 见 TvCommentsLoadTracker
                TvCommentsLoadTracker(vm, overlay, page.episodePresentation.episodeId)

                // 纯画面态贴底的极细进度条: 屏上什么都没有时, 它是唯一还在报"播到哪儿了"的东西.
                //
                // **只在纯视频态给** (用户要求): 控制层/详情层自己带着进度条, 两条同时在屏上是重复
                // 信息; OP/ED 提示按钮在场时也不给 —— 那时屏上已经有东西了.
                // 全宽贴到屏幕最底缘 (不留边距、不避让安全区): 它要的就是"在画面之外"
                AniAnimatedVisibility(
                    visible = idleProgressBarShown(),
                    modifier = Modifier.align(Alignment.BottomStart),
                ) {
                    TvIdleProgressBar(
                        progressSliderState,
                        heightDp = vm.videoScaffoldConfig.effectiveIdleProgressBarHeightDp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // 快进退反馈: 纯视频态左右键不唤出控制层, 这是唯一的反馈
                TvSeekFlash(seekFlash, Modifier.align(Alignment.Center))
                // 触屏双击两侧快进退的反馈 (那一侧的半椭圆 + 累计秒数)
                if (seekStreak != null) TabletSeekStreakIndicator(seekStreak, Modifier.matchParentSize())

                // 长按倍速指示: 按住期间常显 (不是闪一下就走的反馈, 用户需要知道"现在还在倍速").
                // 在画面上方居中, 不挡画面中央 (倍速只在纯视频态触发, 上方没有别的东西).
                // 状态读在 graphicsLayer 的 lambda 里: 直接读会让整个播放器界面随它出现/消失重组
                TvFastForwardIndicator(
                    speed = vm.videoScaffoldConfig.fastForwardSpeed,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = TV_FAST_FORWARD_TOP_PADDING)
                        .graphicsLayer { alpha = if (fastForwarding) 1f else 0f },
                )

                // 控制层 (L1 + 浮出面板 L2).
                //
                // 第一次唤出之后就一直留在组合里: "收起"是本层内部把一切淡到透明 (chromeVisible), 淡完进入休眠
                // (按钮不可聚焦、视觉状态复位, 见 TvPlayerControlsOverlay). 每次暂停、拖进度条都要唤出它,
                // 从头组合整层在慢电视上要一两百毫秒.
                // 提示按钮也靠这一点: 它是胶囊行的一员, 位置由那一行的布局直接给出 (不是浮在屏幕上按实测坐标跟随 ——
                // 那样在图标行收起的逐帧动画里总慢一拍), 控制层收起时屏幕上只剩那颗按钮, 且纹丝不动
                // OP/ED 提示按钮 (取舍见 TvSkipOpEdTipButton 的 KDoc): 电视上是胶囊行最右的插槽, 平板上停在进度条上方右边
                val skipTipSlot: @Composable () -> Unit = {
                    val shownTip = skipTip ?: lastSkipTip
                    AniAnimatedVisibility(visible = skipTipVisible) {
                        if (shownTip == null) return@AniAnimatedVisibility
                        TvSkipOpEdTipButton(
                            tip = shownTip,
                            onClick = {
                                if (shownTip.canCancel) {
                                    vm.playerSkipOpEdState.cancelSkipOpEd()
                                } else {
                                    vm.playerSkipOpEdState.skipOpEd()
                                }
                            },
                            modifier = Modifier
                                // 吞掉"按钮出现时手上那次按住"的余波, 直到看见新的一次按下为止 ——
                                // 与详情页"长按开始观看 -> 跳到选集卡片"是同一个局面: 本按钮一出现
                                // 就抢焦点, 用户手还按着 (长按倍速), 那次按住剩下的连发与 KeyUp 就
                                // 全落在它身上, 松手即"取消跳过". 判据与原生控件同一条 (repeatCount
                                // == 0 才算新手势), 不依赖根路由的记账: 根路由并非每条分支都消费
                                // 确认键 (控制层那条 `if (!isKeyDown) return false` 会把所有 KeyUp
                                // 放行给持焦控件), 少一条就漏
                                .consumeHeldConfirmKey()
                                // 提示已经没了、按钮还在淡出: 吞掉按键, 免得用旧内容再取消 / 跳过一次 (2026-09-14 审查)
                                .tvSwallowKeysWhenLeaving { vm.playerSkipOpEdState.currentTip == null }
                                .tvFocusAnchor(focus, TvEpisodeFocus.SKIP_TIP)
                                .onFocusChanged {
                                    skipTipFocused = it.hasFocus
                                    if (it.hasFocus) overlay.markInteraction()
                                },
                        )
                    }
                }
                if (tablet != null) {
                    // 平板模式: 画面上换成触屏控件 (见 TabletPlayerControls), 电视的胶囊行 / 图标行 / 选集条不组合
                    TraceSection("Izuko:Player/TabletControls") {
                        TabletPlayerControls(
                            vm = vm,
                            page = page,
                            overlay = overlay,
                            tablet = tablet,
                            progressSliderState = progressSliderState,
                            framePreview = seekPreview?.framePreview,
                            danmakuEditorState = danmakuEditorState,
                            onExitPage = { navigator.popBackStack() },
                            skipTip = skipTipSlot,
                            levelGestures = levelGestures,
                            pictureInPicture = pictureInPicture,
                            startHeld = startHeld,
                            keyboard = keyboardPlayback,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                } else {
                val controlsRetained = remember { mutableStateOf(false) }
                LaunchedEffect(overlay) {
                    snapshotFlow { overlay.layer }.first { it == TvPlayerLayer.CONTROLS }
                    controlsRetained.value = true
                }
                PrewarmTvPlayerControls(
                    canPrewarmNow = { overlay.layer == TvPlayerLayer.HIDDEN && vm.player.state.value.isPlaying },
                    prewarm = { controlsRetained.value = true },
                )
                AniAnimatedVisibility(
                    visible = overlay.layer == TvPlayerLayer.CONTROLS || skipTipVisible || controlsRetained.value,
                    modifier = Modifier.matchParentSize(),
                ) {
                    TraceSection("Izuko:Player/Controls") {
                        TvPlayerControlsOverlay(
                            chromeVisible = overlay.layer == TvPlayerLayer.CONTROLS,
                            trailingVisible = skipTipVisible,
                            overlay = overlay,
                            vm = vm,
                            page = page,
                            upNext = upNext,
                            danmakuEditorState = danmakuEditorState,
                            progressSliderState = progressSliderState,
                            framePreview = seekPreview?.framePreview,
                            playerFocus = focus,
                            sheetsController = sheetsController,
                            onEditChromeItem = editChromeItem,
                            // 胶囊行最右的插槽 (OP/ED 提示按钮): 底边与胶囊对齐, 面板从上方浮出也不顶它
                            pillsRowTrailing = skipTipSlot,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                }

                // 播放器统计悬浮层 (三个点菜单开关)
                if (overlay.showPlayerStats && !tvRemotePlayerStats(vm, Modifier.padding(12.dp))) {
                    val playerStats by rememberPlayerStatsState(vm.player)
                    // 平板: ⋮ 里「播放信息」再点一次收起, 不提键盘快捷键; 离开画面圆角边
                    PlayerStatsOverlay(
                        playerStats,
                        modifier = if (tablet != null) Modifier.padding(12.dp) else Modifier,
                        showHideHint = tablet == null,
                        extraRows = transcodedStatsRows(vm),
                    )
                }

                // 详情页覆盖层 (L3): 视频画面作背景. 淡入淡出 —— 尤其顶部按上键回选集条时,
                // 瞬时移除会闪一下; 淡出放慢一档 (默认过渡太快, 观感仍像闪切)
                AniAnimatedVisibility(
                    visible = overlay.layer == TvPlayerLayer.DETAILS,
                    modifier = Modifier.matchParentSize(),
                    enter = fadeIn(tween(TV_DETAILS_FADE_IN_MS)),
                    exit = fadeOut(tween(TV_DETAILS_FADE_OUT_MS)),
                ) {
                    // 详情层子树的"前台"信号要掺入 layer: 层已切走后它还要淡出 500ms, 期间子树
                    // 仍在组合、仍可持焦. 详情页里"整页焦点丢失就补落点"的抢救分不出"焦点被销毁"
                    // 与"焦点合法移交给播放器"—— 不掐掉的话, 每次移交 (选集条/图标行获焦) 它都把
                    // 焦点抢回正在消失的子树里: 用户看到选集条展开却没有焦点框; 再按上键被淡出中
                    // 的详情层吃掉、选集条又弹出来; 或焦点随子树销毁而死、方向键全失灵
                    // (2026-08-28 真机日志三个症状同此一因).
                    val detailsForeground = remember {
                        derivedStateOf {
                            pageForeground.value && overlay.layer == TvPlayerLayer.DETAILS
                        }
                    }
                    CompositionLocalProvider(LocalPageIsForeground provides detailsForeground) {
                        TraceSection("Izuko:Player/Details") {
                            TvPlayerDetailsOverlay(
                                vm = vm,
                                page = page,
                                onClose = { overlay.hideAll() },
                                onExitUpToStrip = { overlay.returnToEpisodeStrip() },
                                onContentComposedChanged = { overlay.detailsContentComposed = it },
                                // 层已切走、还在淡出时吞掉按键: 选集条接到焦点前的一两帧里, 确认键会点中淡出中的简介块等 (2026-09-14 审查)
                                modifier = Modifier.matchParentSize()
                                    .tvSwallowKeysWhenLeaving { overlay.layer != TvPlayerLayer.DETAILS },
                            )
                        }
                    }
                }

                // 选源面板: 从上沿垂下来, 下面露出画面与字幕. 退场时吞掉按键 (焦点交还图标行之前那一两帧)
                PrewarmTvSourcePanelStrings()
                PrewarmTvSourcePanelView(canPrewarmNow = { overlay.layer == TvPlayerLayer.HIDDEN })
                TvSearchStutterGuard(vm)
                AniAnimatedVisibility(
                    visible = overlay.layer == TvPlayerLayer.SOURCES,
                    modifier = Modifier.matchParentSize(),
                    // 从上沿垂下来 (面板贴上边, 见 TvSourcePanelView)
                    enter = fadeIn(tween(TV_SOURCES_FADE_MS)) + slideInVertically(tween(TV_SOURCES_FADE_MS)) { -it / TV_SOURCES_SLIDE_DIVISOR },
                    exit = fadeOut(tween(TV_SOURCES_FADE_MS)) + slideOutVertically(tween(TV_SOURCES_FADE_MS)) { -it / TV_SOURCES_SLIDE_DIVISOR },
                ) {
                    TraceSection("Izuko:Player/SourcePanel") {
                        TvPlayerSourcePanel(
                            vm = vm,
                            page = page,
                            controller = sourcePanel,
                            leaving = overlay.layer != TvPlayerLayer.SOURCES,
                            onClose = { closeSourcePanel() },
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }

                // 右侧侧边 sheets (选集/弹幕设置), 复用现有实现
                Box(Modifier.matchParentSize()) {
                    TvPlayerSideSheets(vm, sheetsController)
                }

            }
            }
            if (tablet == null || tabletBackKeys == null) {
                playerRoot(modifier)
            } else {
                TabletPlayerFrame(
                    tablet,
                    pictureInPicture = pictureInPicture?.occupiesWindow == true,
                    pageTheme = rememberTabletSubjectTheme(vm.subjectId, page.subjectPresentation.info.imageLarge, pageTheme),
                    backdropUrl = rememberTabletBackdropUrl(vm.subjectId, page.subjectPresentation.info),
                    player = { playerRoot(Modifier) },
                    below = { geometry -> TabletBelowVideo(vm, page, overlay, tablet, danmakuEditorState, geometry) },
                    side = { geometry -> TabletSideColumn(vm, page, overlay, tablet, geometry) },
                    modifier = modifier.onPreviewKeyEvent(tabletBackKeys::onPreviewKeyEvent),
                )
            }
        }
    }
}

private enum class TvEpisodeFocus : TvFocusKey {
    SKIP_TIP,
}

/** 缓冲/加载指示: 状态收集限制在本组合内, 不牵连整屏. */
@Composable
private fun TvPlayerLoadingLayer(
    vm: EpisodeViewModel,
    hintEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val videoLoadingStateFlow = remember(vm) { vm.videoStatisticsFlow.map { it.videoLoadingState } }
    val videoLoadingState by videoLoadingStateFlow.collectAsStateWithLifecycle(VideoLoadingState.Initial)
    // 选源时查了几个源. 页面状态随弹幕统计等刷得很勤: 先收成几个数再去重, 且只在选源这一步订阅
    val sourceSearch = if (videoLoadingState == VideoLoadingState.Initial) {
        val sourceSearchFlow = remember(vm) { vm.pageState.map { it?.sourceSearchProgress() }.distinctUntilChanged() }
        sourceSearchFlow.collectAsStateWithLifecycle(null).value
    } else {
        null
    }
    val resolveDeadline by vm.resolveDeadline.collectAsStateWithLifecycle()
    val autoSwitchesOnFailure by vm.autoSwitchesOnFailure.collectAsStateWithLifecycle(false)
    val loadedMedia by vm.loadedMedia.collectAsStateWithLifecycle()
    val btServiceConnected by vm.btServiceConnected.collectAsStateWithLifecycle()
    val torrentOpen by vm.torrentOpenProgress.collectAsStateWithLifecycle()
    val playerState by vm.player.state.collectAsStateWithLifecycle()
    val playerError = playerState.mediaStatus is MediaStatus.Error
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        EpisodeVideoLoadingIndicator(
            vm.player,
            videoLoadingState,
            optimizeForFullscreen = true,
            details = EpisodeLoadingDetails(
                sourceSearch = sourceSearch,
                resolveDeadline = resolveDeadline,
                autoSwitchesOnFailure = autoSwitchesOnFailure,
                loadingBt = loadedMedia?.kind == MediaSourceKind.BitTorrent,
                btServiceConnected = btServiceConnected,
                torrentOpen = torrentOpen,
                bareMagnet = loadedMedia?.let { torrentInfoEaseOf(it) } == TorrentInfoEase.BARE_MAGNET,
            ),
        )
        TvThrottledBufferHint(vm.player, buffering = playerState.isBuffering)
        TvPlayerSourcesHint(
            loading = shouldShowVideoLoadingIndicator(videoLoadingState, playerState.isBuffering, playerError),
            urgent = playerError || videoLoadingState is VideoLoadingState.Failed || sourceSearch?.stuck != null,
            enabled = hintEnabled,
        )
    }
}

/**
 * 中央反馈的浮现渐隐容器 (暂停/快进退共用): [content] 画两遍 —— 先黑色偏移一档作投影,
 * 再白色本体; 无底衬, 亮画面上靠投影保证可见.
 *
 * [flashKey] 每次自增都重启动画: 快速连按时从满透明度重新开始, 而不是接着上一次淡下去.
 */
@Composable
private fun TvCenterFlash(
    flashKey: Int,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (color: Color, modifier: Modifier) -> Unit,
) {
    key(flashKey) {
        val alpha = remember { Animatable(1f) }
        LaunchedEffect(Unit) {
            alpha.animateTo(
                0f,
                tween(TV_PAUSE_FLASH_DURATION_MS, delayMillis = TV_PAUSE_FLASH_HOLD_MS),
            )
            onFinished()
        }
        Box(modifier.graphicsLayer { this.alpha = alpha.value }) {
            content(Color.Black.copy(alpha = TV_PAUSE_FLASH_SHADOW_ALPHA), Modifier.offset(x = 1.dp, y = 1.5.dp))
            content(Color.White, Modifier)
        }
    }
}

/**
 * 暂停反馈: 每次 播放->暂停 切换, 中央浮现暂停图标后渐隐. 恢复播放无反馈
 * (画面动起来本身即反馈).
 *
 * 直接监听播放器状态流而非按键: 确认键/图标行按钮/自动暂停等任何触发方式都有反馈.
 * 缓冲等中间态不算切换 (播放中卡缓冲再恢复不闪); 进屏的首个状态不闪.
 */
@Composable
private fun TvPauseFlash(
    player: MediampPlayer,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(false) }
    var flashKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(player) {
        var prev: Boolean? = null
        // 只看播放意图的翻转. v1 时这里必须显式排掉 PAUSED_BUFFERING 等中间态 (否则缓冲一下就闪一次
        // 暂停图标); v2 的 playWhenReady 本身就只在用户/程序真的暂停时才变 false, 天然没有这个噪声.
        player.state.collect { state ->
            val playing = state.playWhenReady
            if (prev == true && !playing) {
                visible = true
                flashKey++
            }
            prev = playing
        }
    }
    if (visible) {
        TvCenterFlash(flashKey, onFinished = { visible = false }, modifier) { color, mod ->
            TvPauseBars(color, mod)
        }
    }
}

/**
 * 遥控器左右键快进退的中央反馈状态.
 *
 * 纯视频态下左右键**不唤出控制层** (快进退不该把画面压掉一半), 于是反馈只剩这一个居中图标,
 * 必须由按键路由显式触发 —— 快进退不改变播放器状态流, 没法像 [TvPauseFlash] 那样自己监听.
 */
@Stable
private class TvSeekFlashState {
    /** 每次按键自增, 用作 [TvCenterFlash] 的重启键. */
    var tick: Int by mutableIntStateOf(0)
        private set

    var forward: Boolean by mutableStateOf(true)
        private set

    var visible: Boolean by mutableStateOf(false)
        private set

    fun flash(forward: Boolean) {
        this.forward = forward
        visible = true
        tick++
    }

    fun onFinished() {
        visible = false
    }

    /** 立即收起 (连按升级成拖拽预览态时: 中央箭头不该和暂停提示叠在一起). */
    fun cancel() {
        visible = false
    }
}

/**
 * 快进退反馈: 中央浮现"圆弧箭头 + 秒数"后渐隐, 与 [TvPauseFlash] 同款 (同投影/同时长).
 *
 * 图形与图标行的"跳过 OP/ED" (AniIcons.Forward85 等) 同族, 只是秒数不同 —— 图标里的 5
 * 对应 [TV_PLAYER_SEEK_STEP_MILLIS], 改步长时记得一起换 (Material 现成的只有 5/10/30 三档).
 */
@Composable
private fun TvSeekFlash(
    state: TvSeekFlashState,
    modifier: Modifier = Modifier,
) {
    if (!state.visible) return
    TvCenterFlash(state.tick, onFinished = { state.onFinished() }, modifier) { color, mod ->
        Icon(
            if (state.forward) Icons.Rounded.Forward5 else Icons.Rounded.Replay5,
            null,
            mod.size(TV_SEEK_FLASH_ICON_SIZE),
            tint = color,
        )
    }
}

/** 片尾「接下来播放」自动展开的触发条件 (snapshotFlow 按它去重, 见调用处). */
private data class TvUpNextOpenTrigger(
    val visible: Boolean,
    val layer: TvPlayerLayer,
    val stripExpanded: Boolean,
    val focusRegion: TvPlayerFocusRegion,
)

/**
 * 纯画面态贴底的极细进度条 (见调用处).
 *
 * 位置与进度**全部读在绘制里**: 播放位置每 100ms 变一次, 在组合里读会让整个播放器界面跟着重组
 * (本文件的重组纪律见 TvPlayerControls). 于是这一条每帧只失效自己的绘制, 不牵连任何人.
 *
 * 颜色与控制层的进度条同一套 (白 / 白 30%), 只是薄得多 (粗细由用户在设置里调, 见
 * `VideoScaffoldConfig.effectiveIdleProgressBarHeightDp`) —— 电视上它不是控件, 只是画面边缘的一道刻度;
 * 触屏上在它那一截横拖按手指位置跳 (由手势层接, 见 TvPlayerTouchLayer), 它自己不接触摸.
 */
@Composable
private fun TvIdleProgressBar(
    progressSliderState: PlayerProgressSliderState,
    heightDp: Int,
    modifier: Modifier = Modifier,
) {
    // 量化到整像素再画: 播放位置每 100ms 一变 (mediamp-exoplayer 的轮询间隔, 字节码核过), 直接读的话纯画面态整段播放
    // 都在以 ~10fps 出帧 (关弹幕时原本是 0 帧); 而 1080p 下一集 24 分钟要 ~0.75s 才走 1 像素. derivedStateOf 只在
    // 像素数真变了才让绘制失效. 比例仍直接取 slider 那份: 位置/时长/拖拽预览三件事它已经算过一遍,
    // 这里再算一遍迟早会与控制层的进度条对不上
    var widthPx by remember { mutableIntStateOf(0) }
    val filledPx by remember(progressSliderState) {
        derivedStateOf { (progressSliderState.displayPositionRatio.coerceIn(0f, 1f) * widthPx).toInt() }
    }
    Box(
        modifier
            .height(heightDp.dp)
            .onSizeChanged { widthPx = it.width }
            .drawBehind {
                drawRect(TV_IDLE_PROGRESS_TRACK_COLOR)
                val filled = filledPx
                if (filled <= 0) return@drawBehind
                drawRect(Color.White, size = Size(filled.toFloat(), size.height))
            },
    )
}

/**
 * 长按倍速指示 (按住确认键期间常显): 深色药丸 + 双箭头 + 倍数.
 *
 * 与暂停/快进退那两个中央反馈不同, 这个**不渐隐** —— 它表示的是一个持续状态, 不是一次动作.
 * 因此也不用 [TvCenterFlash] 那套投影, 改用药丸底: 常显期间画面还在动, 白字加投影会糊.
 */
@Composable
private fun TvFastForwardIndicator(
    speed: Float,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .background(Color.Black.copy(alpha = 0.55f), CircleShape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.FastForward,
            null,
            Modifier.size(TV_FAST_FORWARD_ICON_SIZE),
            tint = Color.White,
        )
        Text(
            "${speed.formatSpeedValue()}x",
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

/** 双竖杠暂停图形: Material Pause 图标太矮胖, 对照 Prime 实测 (4K/640dpi 下 18x112px, 胶囊端头) 自绘. */
@Composable
private fun TvPauseBars(color: Color, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(TV_PAUSE_FLASH_BAR_GAP)) {
        repeat(2) {
            Box(
                Modifier
                    .size(TV_PAUSE_FLASH_BAR_WIDTH, TV_PAUSE_FLASH_BAR_HEIGHT)
                    .background(color, CircleShape),
            )
        }
    }
}

/** 暂停反馈双竖杠尺寸 (Prime 实测换算). */
private val TV_PAUSE_FLASH_BAR_WIDTH = 4.5.dp
private val TV_PAUSE_FLASH_BAR_HEIGHT = 28.dp
private val TV_PAUSE_FLASH_BAR_GAP = 7.5.dp

/**
 * 快进退图标尺寸: 与暂停竖杠的**外接圆**对齐, 两个提示在画面中央占一样大的一团.
 *
 * 竖杠组包围盒 16.5 x 28dp (两杠分列两角), 外接圆直径即对角线 32.5dp; 圆弧箭头是圆形图形,
 * 占满 Material 24dp 网格里 20dp 的活动区, 外接圆直径 = 尺寸 x 20/24. 于是 40dp 给出
 * 33.3dp, 与 32.5dp 差 3% —— 不能按"图形高度"凑 (那样得 34dp, 外接圆就小了两成).
 */
private val TV_SEEK_FLASH_ICON_SIZE = 40.dp

/**
 * 确认键按住多久算长按 (毫秒). 与手机端 [detectLongPressGesture] 的 500ms 对齐 ——
 * 两端"长按"的手感应当一致.
 */
private const val TV_FAST_FORWARD_HOLD_MILLIS = 500L

/** 长按倍速指示里的双箭头尺寸. */
private val TV_FAST_FORWARD_ICON_SIZE = 26.dp

/** 长按倍速指示离屏幕顶边的距离: 与控制层顶部标题行 (TvPlayerTopInfo) 同一条线. */
private val TV_FAST_FORWARD_TOP_PADDING = 28.dp

/**
 * 「自定义播放器按钮」窗口关掉之后, 等播放器读到新版式最多等多久 (写入设置到播放器的状态更新通常一两帧). 等不到也照常唤出控制层,
 * 只是这一次还是旧版式 (下一次唤出就对了).
 */
private val TV_CHROME_EDIT_APPLY_TIMEOUT = 1.seconds

/** 暂停反馈的渐隐时长与起始停留 (毫秒). */
private const val TV_PAUSE_FLASH_DURATION_MS = 500
private const val TV_PAUSE_FLASH_HOLD_MS = 120

/** 暂停反馈投影不透明度. */
private const val TV_PAUSE_FLASH_SHADOW_ALPHA = 0.55f

private val logger = logger("TvEpisodeScreen")

// ============================ 触屏手势 (平板装了 TV 包) ============================

/**
 * 触屏的画面手势层. 语义与根路由一一对应, 全部经 [TvPlayerTouchHandler] 落到同一个状态机, 不另起一套:
 *
 * | 手势 | 纯视频态 | 控制层 |
 * |---|---|---|
 * | 单击 | 唤出控制层 (不切播放, 平板惯例) | 空白处收起; 拖拽预览中取消 |
 * | 双击 (画面横分三列, 同 YouTube) | 左边后退、右边快进 10 秒, 提示还在时再点两侧每下再跳一步 (见 TabletSeekStreakState);
 *   中间播放/暂停 (= 播放键); 时长未知时两侧也是播放/暂停. 设置里选了只播放和暂停 (TabletDoubleTap.PLAY_PAUSE) 时哪里都是播放/暂停 | 同左 |
 * | 长按 | 倍速 (= 长按确认键, 同一协程同一记账); 倍速起来以后手指怎么挪都算按住, 松手才还原 | 平板上同左, 倍速时收起控制层 |
 * | 横向拖动 | 拖拽预览 (= 长按左右键那一态), 按位移算, 松手落地; 起手在贴底的细进度条那一截 ([TV_TOUCH_IDLE_BAR_HEIGHT]) 时
 *   按手指位置跳 (同那条细进度条, 圆点跟着手指走) | 按位移算, 同左 (进度条行自己接拖动, 见 tvProgressTouchSeek) |
 * | 纵向拖动 | 左边亮度, 右边音量 (见 TabletLevelGestures); 平板上分三列 (同上游手机播放器 PlayerGestureHost):
 *   左三分之一亮度, 中间上滑进全屏 / 下滑退出全屏, 右三分之一音量 | 同左 |
 * | 双指张开 / 捏合 (平板) | 分栏时张开进全屏, 全屏时捏合退出全屏; 不改画面比例 | 同左 |
 *
 * 详情层什么都不做: 那一层的空白处是详情页自己的背景. 只在**空白处**起手: 覆盖层里可点/可滚的节点在 z 序上
 * 压着本层, 命中它们的事件到不了这里. 单击要等一个双击窗口才兑现 (与手机端一样), 代价是控制层晚约 0.3 秒出现.
 *
 * 系统手势区里起手的不接: 左右两条 (手势导航的返回) 一概不接, 上下两条 (拉下通知栏 / 回桌面) 不当纵向拖动.
 * 播放页藏着系统栏, 从屏幕边缘滑进来时系统只把栏叫出来, 这一下仍会传到本层, 当成拖动就跳了进度、改了亮度.
 */
@Composable
private fun TvPlayerTouchLayer(handler: TvPlayerTouchHandler, modifier: Modifier = Modifier) {
    val current by rememberUpdatedState(handler)
    val gestureInsets = WindowInsets.systemGestures
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val edgeLeft by rememberUpdatedState(gestureInsets.getLeft(density, layoutDirection))
    val edgeRight by rememberUpdatedState(gestureInsets.getRight(density, layoutDirection))
    val edgeTop by rememberUpdatedState(gestureInsets.getTop(density))
    val edgeBottom by rememberUpdatedState(gestureInsets.getBottom(density))
    Box(
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                val h = current
                val down = awaitFirstDown()
                if (h.layer() == TvPlayerLayer.DETAILS) return@awaitEachGesture
                if (down.position.x < edgeLeft || down.position.x > size.width - edgeRight) return@awaitEachGesture
                val slop = viewConfiguration.touchSlop
                // 按下 = 确认键按下 (倍速记账, 哪几层能长按见 canHold); 抬起/滑动起手/取消都要关掉这笔账, 且只关一次
                var pressOpen = h.canHold()
                if (pressOpen) h.onPressStart()
                fun closePress() {
                    if (pressOpen) {
                        pressOpen = false
                        h.onPressEnd()
                    }
                }

                var scrubbing = false
                // 起手在贴底的细进度条那一截: 横拖按手指位置跳, 不按位移
                val onIdleBar = h.idleBarShown() && down.position.y >= size.height - TV_TOUCH_IDLE_BAR_HEIGHT.toPx()
                fun scrubTo(change: PointerInputChange) {
                    if (onIdleBar) {
                        h.onScrubTo((change.position.x / size.width).coerceIn(0f, 1f))
                    } else {
                        h.onScrub((change.position.x - down.position.x) / size.width)
                    }
                }
                var leveling = false
                var pinching = false
                // 中间那列竖着滑进出全屏: 起了手就一直吃事件到松手, 过了门槛切一次
                var swipingFullScreen = false
                var swipeFired = false
                val swipeThreshold = TV_TOUCH_FULL_SCREEN_SWIPE.toPx()
                var endedWithUp = false
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        // 第二根手指落下: 转成双指手势, 已经起手的拖进度 / 亮度音量作废 (见下面 pinching 那一段)
                        if (event.changes.count { it.pressed } >= 2 && h.canFullScreenGesture()) {
                            pinching = true
                            break
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUpIgnoreConsumed()) {
                            endedWithUp = scrubbing || leveling || swipingFullScreen || !change.isConsumed
                            break
                        }
                        if (!change.pressed) break
                        if (!scrubbing && !leveling && !swipingFullScreen && change.isConsumed) break // 别处接管了
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (scrubbing) {
                            change.consume()
                            scrubTo(change)
                            continue
                        }
                        if (leveling) {
                            change.consume()
                            h.onLevelDrag(-dy / size.height)
                            continue
                        }
                        if (swipingFullScreen) {
                            change.consume()
                            if (!swipeFired && abs(dy) >= swipeThreshold) {
                                swipeFired = true
                                h.onFullScreenGesture(dy < 0) // 上滑 = 进全屏
                            }
                            continue
                        }
                        // 长按倍速已生效: 手指再怎么挪都还是按住 (同大多数播放器), 松手才还原; 不转成拖进度 / 亮度音量
                        if (h.isFastForwarding()) {
                            change.consume()
                            continue
                        }
                        if (abs(dx) <= slop && abs(dy) <= slop) continue
                        // 横向滑出阈值 = 拖拽预览; 纵向 = 亮度 / 音量 (平板中间那列 = 进出全屏);
                        // 不能拖 (时长未知等) / 上下系统手势区起手则放弃本次手势
                        val vertical = abs(dy) > abs(dx)
                        val verticalAllowed = vertical &&
                            down.position.y >= edgeTop && down.position.y <= size.height - edgeBottom
                        val third = size.width / 3f
                        val middleColumn = down.position.x >= third && down.position.x <= size.width - third
                        if (!vertical && h.canScrub()) {
                            closePress() // 滑动不是按住
                            scrubbing = true
                            h.onScrubStart()
                            change.consume()
                            scrubTo(change)
                        } else if (verticalAllowed && middleColumn && h.canFullScreenGesture()) {
                            closePress()
                            swipingFullScreen = true
                            change.consume()
                        } else if (
                            verticalAllowed &&
                            h.onLevelDragStart(down.position.x < size.width / 2f)
                        ) {
                            closePress()
                            leveling = true
                            change.consume()
                            h.onLevelDrag(-dy / size.height)
                        } else {
                            break
                        }
                    }
                } finally {
                    closePress()
                    if (leveling) h.onLevelDragEnd()
                }
                if (pinching) {
                    if (scrubbing) h.onScrubEnd(false)
                    awaitPinch(h)
                    return@awaitEachGesture
                }
                if (scrubbing) {
                    h.onScrubEnd(endedWithUp)
                    return@awaitEachGesture
                }
                if (leveling || swipingFullScreen) return@awaitEachGesture
                if (!endedWithUp) return@awaitEachGesture
                // 长按倍速已生效: 抬起只负责还原 (由倍速协程做), 不当点击 —— 与根路由的确认键抬起同一判据
                if (h.isFastForwarding()) return@awaitEachGesture
                val width = size.width.toFloat()
                // 双击两侧快进退的提示还在: 点两侧立刻再跳一步, 不等双击窗口; 点中间结束这一串, 照常当单击 / 双击
                if (h.seekStreakActive()) {
                    val zone = tabletTapZone(down.position.x, width)
                    if (zone != TabletTapZone.MIDDLE) {
                        h.onSideSeek(zone == TabletTapZone.FORWARD)
                        return@awaitEachGesture
                    }
                    h.endSeekStreak()
                }
                // 单击 / 双击: 等一个双击窗口, 第二下也必须落在空白处
                val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown() }
                if (second == null) {
                    h.onTap()
                    return@awaitEachGesture
                }
                val secondUp = waitForUpOrCancellation() ?: return@awaitEachGesture
                if ((secondUp.position - second.position).getDistance() > slop) return@awaitEachGesture
                // 按第二下落在哪一列: 两侧快进退, 中间播放 / 暂停
                val zone = tabletTapZone(second.position.x, width)
                if (zone != TabletTapZone.MIDDLE && h.canSideSeek()) {
                    h.onSideSeek(zone == TabletTapZone.FORWARD)
                } else {
                    h.onDoubleTap()
                }
            }
        },
    )
}

/**
 * 双指手势: 两指间距相对第二根手指落下那一刻张开到 [TV_TOUCH_PINCH_OUT] 倍或捏到 [TV_TOUCH_PINCH_IN] 倍时切一次 (一次手势只切一次, 不跟手),
 * 之后吃掉这一串事件直到手指全部抬起, 不再当成点击或拖动.
 */
private suspend fun AwaitPointerEventScope.awaitPinch(h: TvPlayerTouchHandler) {
    var startDistance = 0f
    var fired = false
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.filter { it.pressed }
        if (pressed.isEmpty()) return
        event.changes.forEach { it.consume() }
        if (fired || pressed.size < 2) continue
        val distance = (pressed[0].position - pressed[1].position).getDistance()
        if (startDistance <= 0f) {
            startDistance = distance
            continue
        }
        val ratio = distance / startDistance
        if (ratio >= TV_TOUCH_PINCH_OUT || ratio <= TV_TOUCH_PINCH_IN) {
            fired = true
            h.onFullScreenGesture(ratio >= TV_TOUCH_PINCH_OUT) // 张开 = 进全屏
        }
    }
}

/** 双指张开 / 捏合算数的门槛 (相对两指刚落下时的间距). */
private const val TV_TOUCH_PINCH_OUT = 1.2f
private const val TV_TOUCH_PINCH_IN = 0.83f

/** 中间那列竖着滑多远算进 / 出全屏 (同上游手机播放器的 swipeToFullscreen). */
private val TV_TOUCH_FULL_SCREEN_SWIPE = 64.dp

/** [TvPlayerTouchLayer] 的落点: 每一项都对应根路由里的一档, 由 TvEpisodeScreenContent 用同一批局部函数实现. */
private class TvPlayerTouchHandler(
    val layer: () -> TvPlayerLayer,
    /** 此刻按下要不要开倍速记账 (纯视频态; 平板上控制层开着也算). */
    val canHold: () -> Boolean,
    /** 纯视频态按下 / 抬起: 与确认键 KeyDown / KeyUp 同一倍速记账. */
    val onPressStart: () -> Unit,
    val onPressEnd: () -> Unit,
    val isFastForwarding: () -> Boolean,
    val onTap: () -> Unit,
    /** 双击中间 (或时长未知时双击两侧): 播放 / 暂停. */
    val onDoubleTap: () -> Unit,
    /** 双击两侧能不能快进退: 时长已知、没锁屏. */
    val canSideSeek: () -> Boolean,
    /** 双击两侧, 或提示还在时再点两侧: 快进 / 后退一步. */
    val onSideSeek: (forward: Boolean) -> Unit,
    /** 双击两侧的提示还在 = 再点两侧接着跳. */
    val seekStreakActive: () -> Boolean,
    val endSeekStreak: () -> Unit,
    val canScrub: () -> Boolean,
    val onScrubStart: () -> Unit,
    /** 相对起手点的横向位移, 以本层宽度为单位 (右为正). */
    val onScrub: (widthFraction: Float) -> Unit,
    /** 纯视频态贴底的细进度条 (见 TvIdleProgressBar) 此刻在不在: 在时起手落在它那一截 ([TV_TOUCH_IDLE_BAR_HEIGHT]) 的横拖按手指位置跳 ([onScrubTo]). */
    val idleBarShown: () -> Boolean,
    /** 在贴底的细进度条上拖: 手指此刻在本层宽度上的位置 (0..1, 左为 0), 同那条细进度条的比例. */
    val onScrubTo: (widthRatio: Float) -> Unit,
    val onScrubEnd: (commit: Boolean) -> Unit,
    /** 纵向拖动起手: 左边 (亮度) 还是右边 (音量); 返回 false = 调不了, 放弃本次手势. */
    val onLevelDragStart: (left: Boolean) -> Boolean,
    /** 相对起手点的纵向位移, 以本层高度为单位 (上为正). */
    val onLevelDrag: (heightFraction: Float) -> Unit,
    val onLevelDragEnd: () -> Unit,
    /** 此刻接不接进出全屏的手势 (双指张开 / 捏合, 中间那列竖着滑): 平板、没锁屏. */
    val canFullScreenGesture: () -> Boolean,
    /** 进出全屏的手势过了门槛, 一次手势只来一次: [enter] = 张开或上滑. */
    val onFullScreenGesture: (enter: Boolean) -> Unit,
)

/** 横向拖动的锚: 起手那一刻的播放位置, 之后按位移算目标. */
private class TvTouchScrubState {
    var anchorMillis: Long = 0L
}

/** 横向拖满一屏宽对应的时间量 (与手机端滑动 seek 同量级, 见 SwipeSeekerConfig.maxDragSeconds). */
private const val TV_TOUCH_SCRUB_FULL_WIDTH_MILLIS = 90_000L

/** 贴底的细进度条能拖的那一截高 (从画面底边往上量): 那条线只有几 dp, 按一根手指的宽给. */
private val TV_TOUCH_IDLE_BAR_HEIGHT = 32.dp

