/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import me.him188.ani.app.ui.foundation.interaction.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.him188.ani.app.data.repository.RepositoryRateLimitedException
import me.him188.ani.app.domain.player.tracks.AudioTrackSupport
import me.him188.ani.app.domain.player.tracks.selectableAudioTracks
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.ui.danmaku.DanmakuEditorState
import me.him188.ani.app.ui.foundation.animation.AniAnimatedVisibility
import me.him188.ani.app.ui.foundation.icons.AniIcons
import me.him188.ani.app.ui.foundation.icons.Forward80
import me.him188.ani.app.ui.foundation.icons.Forward85
import me.him188.ani.app.ui.foundation.icons.Forward90
import me.him188.ani.app.ui.foundation.icons.SubtitleGear
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.foundation.theme.slightlyWeaken
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.platformBackIcon
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.episode_danmaku
import me.him188.ani.app.ui.lang.episode_send_danmaku
import me.him188.ani.app.ui.lang.episode_send_danmaku_failed
import me.him188.ani.app.ui.lang.episode_send_danmaku_quota_exceeded
import me.him188.ani.app.ui.lang.playback_history_episode_label
import me.him188.ani.app.ui.lang.player_transcoded
import me.him188.ani.app.ui.lang.subject_episode_external_links
import me.him188.ani.app.ui.lang.subject_episode_fast_forward_seconds
import me.him188.ani.app.ui.lang.subject_episode_more_options
import me.him188.ani.app.ui.lang.subject_episode_select_media_source
import me.him188.ani.app.ui.lang.tablet_player_danmaku_placeholder
import me.him188.ani.app.ui.lang.tablet_player_exit_fullscreen
import me.him188.ani.app.ui.lang.tablet_player_fullscreen
import me.him188.ani.app.ui.lang.tablet_player_more_settings
import me.him188.ani.app.ui.lang.tablet_player_stats
import me.him188.ani.app.ui.lang.tablet_player_together_members
import me.him188.ani.app.ui.lang.video_player_aspect_ratio
import me.him188.ani.app.ui.lang.video_player_disable_danmaku
import me.him188.ani.app.ui.lang.video_player_enter_picture_in_picture
import me.him188.ani.app.ui.lang.video_player_enable_danmaku
import me.him188.ani.app.ui.lang.video_player_next_episode
import me.him188.ani.app.ui.lang.video_player_pause
import me.him188.ani.app.ui.lang.video_player_play
import me.him188.ani.app.ui.lang.video_player_screenshot
import me.him188.ani.app.ui.lang.video_player_select_episode
import me.him188.ani.app.ui.lang.video_player_tv_restart
import me.him188.ani.app.ui.lang.watch_together_title
import me.him188.ani.app.ui.lang.touch_shortcut_title
import me.him188.ani.app.ui.mediaselect.common.SourceIcon
import me.him188.ani.app.ui.mediaselect.summary.MediaSelectorSummary
import me.him188.ani.app.ui.mediaselect.summary.MediaSelectorSourceSummary
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subject.episode.details.components.ShareEpisodeDropdown
import me.him188.ani.app.ui.subject.episode.tv.TV_PLAYBACK_SPEED_RANGE
import me.him188.ani.app.ui.subject.episode.tv.TvAudioSwitcher
import me.him188.ani.app.ui.subject.episode.tv.TvPlayerLayer
import me.him188.ani.app.ui.subject.episode.tv.TvPlayerOverlayState
import me.him188.ani.app.ui.subject.episode.tv.TvPlayerProgressRow
import me.him188.ani.app.ui.subject.episode.tv.TvPlayerTitle
import me.him188.ani.app.ui.subject.episode.tv.isTranscodedPlayback
import me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteCastButton
import me.him188.ani.app.ui.subject.episode.tv.remote.openTogether
import me.him188.ani.app.ui.subject.episode.tv.remote.playbackShareData
import me.him188.ani.app.ui.subject.episode.tv.remote.playbackTogetherMembers
import me.him188.ani.app.ui.subject.episode.tv.remote.sendToTv
import me.him188.ani.app.ui.subject.episode.tv.remote.takeTvScreenshot
import me.him188.ani.app.ui.subject.episode.tv.remote.tvRemoteSelectedSource
import me.him188.ani.app.ui.together.TvTogetherEntry
import me.him188.ani.app.videoplayer.ui.PlaybackSpeedControllerState
import me.him188.ani.app.videoplayer.ui.VideoAspectRatioControllerState
import me.him188.ani.app.videoplayer.screenshot.playerScreenshotFileName
import me.him188.ani.app.videoplayer.ui.gesture.GestureIndicator
import me.him188.ani.app.videoplayer.ui.gesture.GestureLock
import me.him188.ani.app.videoplayer.ui.screenshot.PlayerScreenshotOverlay
import me.him188.ani.app.videoplayer.ui.screenshot.rememberPlayerScreenshotController
import me.him188.ani.app.videoplayer.ui.progress.MediaProgressFramePreviewState
import me.him188.ani.app.videoplayer.ui.progress.PlayerControllerDefaults
import me.him188.ani.app.videoplayer.ui.progress.PlayerControllerDefaults.SpeedSwitcher
import me.him188.ani.app.videoplayer.ui.progress.PlayerProgressSliderState
import me.him188.ani.app.videoplayer.ui.progress.SubtitleSwitcher
import me.him188.ani.app.videoplayer.ui.renderAspectRatioMode
import me.him188.ani.danmaku.api.DanmakuContent
import org.jetbrains.compose.resources.stringResource
import org.openani.mediamp.features.PlaybackSpeed
import org.openani.mediamp.features.VideoAspectRatio
import org.openani.mediamp.features.subtitleTracks
import org.openani.mediamp.togglePlayWhenReady

/**
 * 平板模式播放页画在视频上的控件 (代替电视的胶囊行 / 图标行 / 选集条, 只在平板模式下组合):
 *
 * 排法同哔哩哔哩横屏: 画面中间不放按钮 (播放 / 暂停在左下, 也可双击画面中间; 双击两侧快进退), 常用的都在底下一排, 不常用的在 ⋮.
 * 手机竖着拿、非全屏时画面矮, 换成上下各一排的排法 (见 [tabletPhoneLayout]); 下面说的是平板与全屏.
 * 非全屏 (分栏 / 竖屏) 时画面上只放管播放本身的按钮; 会在侧边打开的页 (数据源、选集、弹幕面板) 入口在画面外面
 * (视频下面那一排、右栏顶上的数据源卡片, 见 [TabletBelowVideo]). 全屏时外面看不到, 这几样与收藏才放进画面 (同哔哩哔哩全屏).
 *
 * - 左上: 返回 (分栏 = 退出播放页, 全屏 = 退出全屏) + 集标题; 全屏时上面再加作品名 (同电视播放器, 有标题 logo 时是 logo), 下面一颗收藏 ([TabletCollectionButton]).
 * - 右上: (在一起看的房间里时) 「一起看 · N 人」· (全屏时) 数据源 (写着正在用的源) · 字幕 / 音轨 · 画质增强 ([TabletVideoEnhancementButton]) · ⋮ (见 [TabletMoreMenu]).
 * - 底下: 进度条 (触屏拖动, 同电视版那一行; 点两端的时间输入要跳到哪, 见 [TabletJumpToTimeDialog]), 再一排: 左边 从头开始 · 播放 / 暂停 · 下一集 · 快进 N 秒 · 弹幕开关 · (全屏时) 弹幕 (列表与设置) · 发弹幕,
 *   右边 (全屏时)「选集」· 「倍速」· 小窗 · 全屏. 图标不带字, 长按 (或鼠标停住) 出名字; 选集与倍速是字, 倍速改过时写当前倍数.
 * - 全屏时右边中间竖着两颗 (同上游播放器 VideoScaffold 右侧那一列): 截图在上, 截完画面右下浮出缩略图面板 (分享 / 复制 / 点开看大图);
 *   锁屏在下 (见 [TabletPlayerState.gesturesLocked]).
 *
 * 显隐沿用播放器原来的层级 (`TvPlayerLayer.HIDDEN / CONTROLS`) 与 5 秒自动隐藏; 下拉菜单开着时经 `onPopupExpandedChanged` 上报, 不自动隐藏.
 * 全屏的抽屉开着时控件收着 (抽屉盖在画面右边, 点外面关).
 *
 * [skipTip] 是 OP/ED 提示按钮 (取消跳过 / 跳过), 控件收着时也在, 停在进度条上方右边.
 * [levelGestures] 的亮度 / 音量指示也不跟控件显隐, 拖的时候出现在画面上方居中.
 * [keyboard] 是键盘快捷键要用的播放页那一头 (见 [TabletPlayerKeyboard]).
 * [startHeld] (「打开时先不播放」停着, 画面正中是播放键) 时控件收着也留左上那颗返回, 位置同顶栏那颗; 控件出来时让给顶栏.
 */
@Composable
internal fun TabletPlayerControls(
    vm: EpisodeViewModel,
    page: EpisodePageState,
    overlay: TvPlayerOverlayState,
    tablet: TabletPlayerState,
    progressSliderState: PlayerProgressSliderState,
    framePreview: MediaProgressFramePreviewState?,
    danmakuEditorState: DanmakuEditorState,
    onExitPage: () -> Unit,
    skipTip: @Composable () -> Unit,
    levelGestures: TabletLevelGestures?,
    pictureInPicture: TabletPictureInPicture?,
    startHeld: Boolean,
    keyboard: TabletKeyboardPlayback?,
    modifier: Modifier = Modifier,
) {
    // 小窗里只有视频
    if (pictureInPicture?.occupiesWindow == true) return
    TabletSystemBarsEffect(tablet.fullScreen) { overlay.layer == TvPlayerLayer.CONTROLS && tablet.drawer == null && !tablet.gesturesLocked }
    val chromeVisible = overlay.layer == TvPlayerLayer.CONTROLS && tablet.drawer == null
    val onBack = { if (tablet.fullScreen) tablet.exitFullScreen() else onExitPage() }
    val phone = tabletPhoneLayout(tablet)
    val sizes = when {
        tablet.fullScreen -> TabletControlSizes.Large
        phone -> TabletControlSizes.Phone
        else -> TabletControlSizes.Compact
    }
    val screenshot = rememberPlayerScreenshotController(vm.player)
    // 遥控模式截的是电视的画面, 存在这台设备上 (这台自己的播放器截不了图也有)
    val remotePlayer = vm.player as? TvRemotePlayer
    val toaster = LocalToaster.current
    val takeScreenshot: (() -> Unit)? = if (screenshot.isSupported || remotePlayer != null) {
        {
            val fileName = playerScreenshotFileName(
                subjectId = vm.subjectId,
                episodeSort = page.episodePresentation.ep,
                positionMillis = vm.player.currentPositionMillis.value,
            )
            if (remotePlayer != null) screenshot.takeFrom(fileName) { takeTvScreenshot(remotePlayer, toaster) } else screenshot.take(fileName)
        }
    } else {
        null
    }
    var jumping by remember { mutableStateOf(false) }
    val openJump = remember { { jumping = true } }
    if (jumping) {
        TabletJumpToTimeDialog(
            positionMillis = vm.player.currentPositionMillis.value,
            totalMillis = progressSliderState.totalDurationMillis,
            onJump = { vm.player.seekTo(it) },
            onDismiss = { jumping = false },
        )
    }
    if (keyboard != null) TabletPlayerKeyboard(vm, page, overlay, tablet, keyboard, levelGestures, takeScreenshot, openJump)
    Box(modifier.fillMaxSize()) {
        TabletControlsVisibility(chromeVisible, Modifier.matchParentSize()) {
            val keyboardLift = rememberTabletKeyboardLift(typing = overlay.danmakuInputExpanded)
            // 全屏里打字时键盘占掉大半屏 (手机横屏只剩窄窄一条), 只留底下打字那一排, 顶上与右边的先收起来, 不和它叠在一起
            val typingInFullScreen = tablet.fullScreen && overlay.danmakuInputExpanded
            Box(Modifier.fillMaxSize().then(keyboardLift.container)) {
                // 锁着时只留锁的按钮
                if (!tablet.gesturesLocked) {
                    if (!typingInFullScreen) {
                        Box(
                            Modifier.align(Alignment.TopStart).fillMaxWidth().height(sizes.topScrim)
                                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent))),
                        )
                    }
                    Box(
                        Modifier.align(Alignment.BottomStart).then(keyboardLift.lifted).fillMaxWidth().height(sizes.bottomScrim)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))),
                    )
                    val progress: @Composable (Modifier) -> Unit = { progressModifier ->
                        TvPlayerProgressRow(
                            vm = vm,
                            progressSliderState = progressSliderState,
                            framePreview = framePreview,
                            overlay = overlay,
                            downFocus = null,
                            upFocus = null,
                            live = chromeVisible,
                            focusable = { false },
                            modifier = progressModifier,
                            onTimeClick = openJump,
                        )
                    }
                    if (phone) {
                        TabletPhoneTopRow(
                            vm, page, overlay, tablet, pictureInPicture, sizes,
                            onBack = onBack,
                            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
                        )
                        TabletPhoneBottomRow(
                            vm, tablet, sizes, progress,
                            Modifier.align(Alignment.BottomStart).fillMaxWidth(),
                        )
                    } else {
                        if (!typingInFullScreen) {
                            TabletTopBar(
                                vm, page, overlay, tablet, sizes,
                                onBack = onBack,
                                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
                            )
                        }
                        Column(Modifier.align(Alignment.BottomStart).then(keyboardLift.lifted).fillMaxWidth().padding(bottom = sizes.edge / 2)) {
                            progress(Modifier.padding(horizontal = sizes.edge))
                            TabletBottomRow(
                                vm, page, overlay, tablet, danmakuEditorState, pictureInPicture, sizes,
                                Modifier.fillMaxWidth().padding(horizontal = sizes.edge - 8.dp),
                            )
                        }
                    }
                }
                // 全屏时右边中间: 截图在上、锁屏在下 (同上游播放器 VideoScaffold 右侧那一列).
                // 锁着时截图不显示但占着位置, 锁屏按钮不随锁 / 解锁上下跳
                if (tablet.fullScreen && !typingInFullScreen) {
                    Column(
                        Modifier.align(Alignment.CenterEnd).padding(end = sizes.edge),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (takeScreenshot != null) {
                            val locked = tablet.gesturesLocked
                            TabletSideButton(
                                Icons.Rounded.PhotoCamera,
                                stringResource(Lang.video_player_screenshot),
                                onClick = { if (!locked) takeScreenshot() },
                                modifier = Modifier.graphicsLayer { alpha = if (locked) 0f else 1f },
                            )
                        }
                        GestureLock(
                            isLocked = tablet.gesturesLocked,
                            onClick = { tablet.gesturesLocked = !tablet.gesturesLocked },
                        )
                    }
                }
            }
        }
        // 停着等点播放时画面上只有播放键, 也得能退出去
        AniAnimatedVisibility(
            visible = startHeld && overlay.layer != TvPlayerLayer.CONTROLS && tablet.drawer == null && !tablet.gesturesLocked,
            modifier = Modifier.align(Alignment.TopStart).padding(start = sizes.edge - 4.dp, top = sizes.edge / 2),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                TabletBackButton(sizes, onBack)
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(end = sizes.edge, bottom = sizes.skipTipBottom)) {
            skipTip()
        }
        if (levelGestures != null) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = sizes.edge + 8.dp)) {
                GestureIndicator(levelGestures.indicator)
            }
        }
        PlayerScreenshotOverlay(
            screenshot.panelState,
            onShare = screenshot::share,
            onCopy = screenshot::copy,
            onOpen = screenshot::open,
            Modifier.matchParentSize(),
            bottomOffset = if (chromeVisible) sizes.bottomScrim else 0.dp,
        )
    }
}

/** 三档尺寸: 手机竖屏 (视频整屏宽, 上下各一排)、平板分栏 (视频约屏宽 65%) 与全屏. */
internal class TabletControlSizes private constructor(
    val edge: Dp,
    val icon: Dp,
    val button: Dp,
    val topScrim: Dp,
    val bottomScrim: Dp,
    val skipTipBottom: Dp,
    /** 全屏那一档 (胶囊、输入框跟着高一些). */
    val large: Boolean,
) {
    companion object {
        val Phone = TabletControlSizes(
            edge = 12.dp, icon = 22.dp, button = 38.dp,
            topScrim = 64.dp, bottomScrim = 64.dp, skipTipBottom = 54.dp, large = false,
        )
        val Compact = TabletControlSizes(
            edge = 16.dp, icon = 20.dp, button = 40.dp,
            topScrim = 96.dp, bottomScrim = 120.dp, skipTipBottom = 96.dp, large = false,
        )
        val Large = TabletControlSizes(
            edge = 28.dp, icon = 24.dp, button = 52.dp,
            topScrim = 170.dp, bottomScrim = 160.dp, skipTipBottom = 120.dp, large = true,
        )
    }
}

@Composable
private fun TabletTopBar(
    vm: EpisodeViewModel,
    page: EpisodePageState,
    overlay: TvPlayerOverlayState,
    tablet: TabletPlayerState,
    sizes: TabletControlSizes,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(modifier) {
            Row(
                Modifier.fillMaxWidth().padding(start = sizes.edge - 4.dp, end = sizes.edge - 8.dp, top = sizes.edge / 2),
                // 全屏时左边的标题块可能是两行高的 logo: 按钮贴顶, 不随 logo 高矮上下挪
                verticalAlignment = if (tablet.fullScreen) Alignment.Top else Alignment.CenterVertically,
            ) {
                TabletBackButton(sizes, onBack)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    val episode = page.episodePresentation
                    val episodeLabel = stringResource(Lang.playback_history_episode_label, episode.ep) + "  " + episode.title
                    // 作品名同电视播放器: 有标题 logo 时是 logo, 大小按这里的标题字号
                    if (tablet.fullScreen) {
                        TvPlayerTitle(page.subjectPresentation, textStyle = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        episodeLabel,
                        style = if (tablet.fullScreen) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
                        color = if (tablet.fullScreen) Color.White.copy(alpha = 0.85f) else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // 右边这一组高矮不一 (数据源胶囊比图标按钮矮): 自己按中线对齐, 至少一颗按钮高, 整组贴顶时中线同左边的返回
                Row(Modifier.heightIn(min = sizes.button), verticalAlignment = Alignment.CenterVertically) {
                    // 遥控模式只留接得到电视上的 (⋮ 里也是, 见 TabletMoreMenu)
                    val remote = vm.player is TvRemotePlayer
                    TabletTogetherStatus(vm, sizes, Modifier.padding(end = 6.dp))
                    // iPhone / iPad 的「隔空播放」(系统的选设备按钮, 见 TabletAirPlayButton); 遥控电视时画面在电视上, 不放
                    if (!remote) TabletAirPlayButton(sizes)
                    // 手机上的「播放到电视」(投屏那颗, 见 TvRemoteCastButton)
                    TvRemoteCastButton(overlay, sizes)
                    // 非全屏时数据源在画面外面 (分栏右栏顶上 / 竖屏视频下面的数据源卡片)
                    if (tablet.fullScreen) {
                        // 遥控模式下写电视选中的源
                        TabletSourceButton(
                            tvRemoteSelectedSource(vm) ?: (page.mediaSelectorSummary as? MediaSelectorSummary.Selected)?.source,
                            isTranscodedPlayback(vm, page.mediaSelectorSummary),
                            sizes,
                            onClick = { tablet.toggle(TabletSidePanel.SOURCES) },
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    TabletTrackSwitchers(vm, overlay)
                    TabletVideoEnhancementButton(vm.videoEnhancement, overlay, sizes)
                    TabletMoreMenu(vm, page, overlay, tablet, sizes)
                }
            }
            // 全屏时标题下面放收藏 (同哔哩哔哩全屏的「追番」) 与订阅: 视频下面那两颗全屏时看不到. 与标题左边对齐
            if (tablet.fullScreen) {
                Row(
                    Modifier.padding(start = sizes.edge - 4.dp + sizes.button + 10.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TabletCollectionButton(vm, overlay, hostsDialogs = false)
                    TabletSubscribeButton(vm)
                }
            }
        }
    }
}

/** 字幕与音轨 (有得选时才画). [itemModifier] 挂在每一颗上. */
@Composable
internal fun TabletTrackSwitchers(vm: EpisodeViewModel, overlay: TvPlayerOverlayState, itemModifier: Modifier = Modifier) {
    vm.player.subtitleTracks?.let {
        PlayerControllerDefaults.SubtitleSwitcher(
            it,
            itemModifier,
            onExpandedChanged = { open -> overlay.onPopupExpandedChanged(open) },
        )
    }
    vm.player.selectableAudioTracks?.let {
        TvAudioSwitcher(
            it,
            vm.player as? AudioTrackSupport,
            itemModifier,
            onExpandedChanged = { open -> overlay.onPopupExpandedChanged(open) },
        )
    }
}

/** 左上的返回: 同右上角 ⋮ 一样只有图标, 不带常驻的底 (带底的话控制栏里只有它像是被选中). */
@Composable
internal fun TabletBackButton(sizes: TabletControlSizes, onBack: () -> Unit) {
    IconButton(onClick = onBack, Modifier.size(sizes.button)) {
        Icon(platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack), contentDescription = null, Modifier.size(sizes.icon))
    }
}

/**
 * 在一起看的房间里时, 画面右上一颗「一起看 · N 人」, 点开一起看弹窗 (成员、跟随、离开房间). 不在房间里时不画
 * (发起一起看在视频下面那一排, 全屏时在 ⋮ 里). [countOnly] 时只写人数 (手机竖屏顶上那一排窄).
 */
@Composable
internal fun TabletTogetherStatus(vm: EpisodeViewModel, sizes: TabletControlSizes, modifier: Modifier = Modifier, countOnly: Boolean = false) {
    val members = playbackTogetherMembers(vm) ?: return
    val label = stringResource(Lang.tablet_player_together_members, members)
    Row(
        modifier
            .height(if (sizes.large) 36.dp else 32.dp)
            .clip(CircleShape)
            .background(tabletAccent.copy(alpha = 0.22f))
            .clickable { openTogether(vm) }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.SyncAlt, contentDescription = if (countOnly) label else null, Modifier.size(16.dp), tint = tabletAccent)
        Text(
            if (countOnly) members.toString() else label,
            style = MaterialTheme.typography.labelLarge,
            color = tabletAccent,
            maxLines = 1,
        )
    }
}

/**
 * 数据源按钮: 正在用的源 [source] 的图标与名字 (没选出来时是通用图标与「数据源」), 点开侧边的数据源页.
 * 放的是网盘转码后的视频时 ([transcoded]) 名字后面写「转码」, 名字太长被截断时它照样在.
 */
@Composable
internal fun TabletSourceButton(
    source: MediaSelectorSourceSummary?,
    transcoded: Boolean,
    sizes: TabletControlSizes,
    onClick: () -> Unit,
) {
    val label = source?.sourceName ?: stringResource(Lang.subject_episode_select_media_source)
    Row(
        Modifier
            .height(if (sizes.large) 36.dp else 32.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.4f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (source != null) {
            SourceIcon(source.sourceIconUrl, source.sourceName, Modifier.size(18.dp))
        } else {
            Icon(Icons.Rounded.Layers, contentDescription = null, Modifier.size(16.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 180.dp),
        )
        if (source != null && transcoded) {
            Text(
                stringResource(Lang.player_transcoded),
                style = MaterialTheme.typography.labelLarge,
                color = LocalContentColor.current.copy(alpha = 0.7f),
                maxLines = 1,
            )
        }
    }
}

/** 倍速: 同电视版那颗 (固定默认范围, 改了写回配置), 见 TvPlayerControls 里 PLAYBACK_SPEED 那一支的说明. */
@Composable
internal fun TabletSpeedSwitcher(vm: EpisodeViewModel, overlay: TvPlayerOverlayState, modifier: Modifier = Modifier) {
    val controller = rememberTabletSpeedController(vm) ?: return
    SpeedSwitcher(controller, modifier, onExpandedChanged = { open -> overlay.onPopupExpandedChanged(open) })
}

/** 这一页的播放倍速 (底下的倍速钮与键盘快捷键共用同一种调法); null = 播放器不能调速. */
@Composable
internal fun rememberTabletSpeedController(vm: EpisodeViewModel): PlaybackSpeedControllerState? {
    val scope = rememberCoroutineScope()
    return remember(vm) {
        vm.player.features[PlaybackSpeed]?.let {
            PlaybackSpeedControllerState(
                playbackSpeed = it,
                rangeProvider = { TV_PLAYBACK_SPEED_RANGE },
                onCommitSpeed = { speed -> vm.setPlaybackSpeed(speed) },
                scope = scope,
            )
        }
    }
}

/**
 * ⋮ (分栏与全屏共用), 排法同 YouTube 的播放设置面板: 一行 = 图标 + 名字, 有当前值的行尾写当前值, 点进去还有一层的带 ›,
 * 下一层在同一块面板里换内容 (第一行 ‹ 回来). 内容: 播放信息 (开关, 点了面板不关) · 画面比例 (写着当前的, 点进去三选一)
 * · 全屏时再加外部链接与一起看 (分栏时它们在视频下面那一排, 不重复) · 接着键盘时的键盘快捷键 ([TabletShortcutsDialog])
 * · 更多播放设置 (整个播放器设置页).
 * 遥控模式只留作用在电视上的: 播放信息 (电视播放器的) 与一起看 (电视的房间).
 * [overflow] 是顶上那一排放不下、收进来的几项 (手机竖屏, 见 [TabletPhoneTopRow]), 列在最前面.
 */
@Composable
internal fun TabletMoreMenu(
    vm: EpisodeViewModel,
    page: EpisodePageState,
    overlay: TvPlayerOverlayState,
    tablet: TabletPlayerState,
    sizes: TabletControlSizes,
    overflow: List<TabletMenuAction> = emptyList(),
) {
    val remote = vm.player is TvRemotePlayer
    val links = playbackShareData(vm, page)
    var expanded by remember { mutableStateOf(false) }
    // 画面比例的那一层 (菜单里点「画面比例」进去, 选完或点 ‹ 回来)
    var aspectPage by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val aspect = remember(vm) { vm.player.features[VideoAspectRatio]?.let { VideoAspectRatioControllerState(it, scope = scope) } }
    // 开着的下拉 / 一起看弹窗都抑制控件自动隐藏
    val togetherVisible by TvTogetherEntry.dialogVisible.collectAsState()
    ReportPopupWhile(overlay, expanded)
    ReportPopupWhile(overlay, sharing)
    ReportPopupWhile(overlay, togetherVisible)
    val close = {
        expanded = false
        aspectPage = false
    }
    Box {
        IconButton(onClick = { expanded = true }, Modifier.size(sizes.button)) {
            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(Lang.subject_episode_more_options), Modifier.size(sizes.icon))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = close,
            modifier = Modifier.widthIn(min = TABLET_MENU_MIN_WIDTH),
            shape = RoundedCornerShape(16.dp),
            containerColor = TabletMenuContainerColor,
        ) {
            if (aspectPage && aspect != null) {
                TabletMenuRow(platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack), stringResource(Lang.video_player_aspect_ratio)) { aspectPage = false }
                TabletMenuDivider()
                for (mode in VideoAspectRatioControllerState.Entries) {
                    TabletMenuRow(
                        Icons.Rounded.Check,
                        renderAspectRatioMode(mode),
                        iconTint = if (aspect.currentMode == mode) tabletAccent else Color.Transparent,
                    ) {
                        aspect.setMode(mode)
                        close()
                    }
                }
                return@DropdownMenu
            }
            for (action in overflow) {
                TabletMenuRow(action.icon, action.label) {
                    close()
                    action.onClick()
                }
            }
            if (overflow.isNotEmpty()) TabletMenuDivider()
            TabletMenuRow(
                Icons.Outlined.Analytics,
                stringResource(Lang.tablet_player_stats),
                trailing = {
                    Switch(
                        checked = overlay.showPlayerStats,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(checkedTrackColor = tabletAccent),
                    )
                },
            ) { overlay.showPlayerStats = !overlay.showPlayerStats }
            if (aspect != null) {
                TabletMenuRow(
                    Icons.Rounded.AspectRatio,
                    stringResource(Lang.video_player_aspect_ratio),
                    value = renderAspectRatioMode(aspect.currentMode),
                    chevron = true,
                ) { aspectPage = true }
            }
            if (tablet.fullScreen) {
                TabletMenuRow(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(Lang.subject_episode_external_links), chevron = true) {
                    close()
                    sharing = true
                }
            }
            if (tablet.fullScreen) {
                TabletMenuRow(Icons.Rounded.SyncAlt, stringResource(Lang.watch_together_title), chevron = true) {
                    close()
                    openTogether(vm)
                }
            }
            if (hardwareKeyboardAttached()) {
                TabletMenuRow(Icons.Rounded.Keyboard, stringResource(Lang.touch_shortcut_title), value = TabletShortcut.HELP.caps) {
                    close()
                    tablet.shortcutsShown = true
                }
            }
            if (!remote) {
                TabletMenuDivider()
                TabletMenuRow(Icons.Rounded.Settings, stringResource(Lang.tablet_player_more_settings), chevron = true) {
                    close()
                    navigator.navigateSettings(SettingsTab.PLAYER)
                }
            }
        }
        // 外部链接 (全屏时从 ⋮ 打开): 同视频下面那颗, 复制地址、外部应用播放、打开来源网页
        ShareEpisodeDropdown(links, sharing, onDismissRequest = { sharing = false })
    }
}

/** ⋮ 面板里点了就做的一项 (见 [TabletMoreMenu] 的 overflow). */
internal class TabletMenuAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/**
 * ⋮ 面板的一行: 图标 + 名字; [value] 是行尾的当前值 (灰字), [chevron] 表示点了进下一层或另开一页, [trailing] 放开关之类.
 */
@Composable
internal fun TabletMenuRow(
    icon: ImageVector,
    text: String,
    value: String? = null,
    chevron: Boolean = false,
    iconTint: Color = LocalContentColor.current,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = iconTint) },
        trailingIcon = if (value == null && !chevron && trailing == null) null else {
            {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (value != null) {
                        Text(
                            value,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    trailing?.invoke()
                    if (chevron) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        onClick = onClick,
        modifier = Modifier.height(TABLET_MENU_ROW_HEIGHT),
        contentPadding = PaddingValues(horizontal = 18.dp),
    )
}

@Composable
private fun TabletMenuDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 18.dp, vertical = 4.dp), color = Color.White.copy(alpha = 0.12f))
}

/** ⋮ 面板的底: 盖在视频上, 比页面上的玻璃色实一些, 免得字被画面吃掉. */
internal val TabletMenuContainerColor = Color(0xFF1C1C22).copy(alpha = 0.94f)
private val TABLET_MENU_MIN_WIDTH = 300.dp
private val TABLET_MENU_ROW_HEIGHT = 52.dp

/** [open] 为真期间算作一个打开的弹层 (控件不自动隐藏). */
@Composable
internal fun ReportPopupWhile(overlay: TvPlayerOverlayState, open: Boolean) {
    DisposableEffect(open) {
        if (open) overlay.onPopupExpandedChanged(true)
        onDispose { if (open) overlay.onPopupExpandedChanged(false) }
    }
}

/** 全屏时画面右边中间的截图按钮, 样子同它下面那颗锁屏 ([GestureLock]). */
@Composable
private fun TabletSideButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.background.copy(0.05f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.slightlyWeaken()),
    ) {
        IconButton(onClick) {
            Icon(icon, contentDescription = label, tint = Color.White)
        }
    }
}

@Composable
private fun TabletBottomRow(
    vm: EpisodeViewModel,
    page: EpisodePageState,
    overlay: TvPlayerOverlayState,
    tablet: TabletPlayerState,
    danmakuEditorState: DanmakuEditorState,
    pictureInPicture: TabletPictureInPicture?,
    sizes: TabletControlSizes,
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            // 左边: 从头开始 · 播放 / 暂停 · 下一集 · 快进 N 秒 · 弹幕开关 · 弹幕面板 · 发弹幕
            TabletRestartButton(vm, sizes)
            TabletPlayPauseButton(vm, sizes)
            TabletBarButton(
                Icons.Rounded.SkipNext, stringResource(Lang.video_player_next_episode), sizes,
                enabled = vm.episodeSelectorState.hasNextEpisode,
            ) { vm.episodeSelectorState.selectNext() }
            TabletSkipOpEdButton(vm, sizes)
            TabletDanmakuToggleButton(vm, page, sizes)
            // 弹幕面板 (弹幕列表 / 弹幕设置两页; 遥控模式是电视的弹幕来源) 与选集都在侧边打开: 非全屏时入口在画面外面 (视频下面那一排), 这里只在全屏时放.
            if (tablet.fullScreen) {
                TabletBarButton(AniIcons.SubtitleGear, stringResource(Lang.episode_danmaku), sizes) {
                    tablet.toggle(TabletSidePanel.DANMAKU)
                }
            }
            TabletDanmakuInput(
                vm, overlay, danmakuEditorState, TabletDanmakuInputColors.OnVideo, height = if (sizes.large) 40.dp else 34.dp,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
            )
            // 右边: (全屏时)「选集」与「倍速」写字 (同哔哩哔哩), 再是小窗与全屏 (都是换观看方式, 挨着)
            if (tablet.fullScreen) {
                TabletTextButton(stringResource(Lang.video_player_select_episode), sizes) {
                    tablet.toggle(TabletSidePanel.EPISODES)
                }
            }
            TabletSpeedSwitcher(vm, overlay)
            if (pictureInPicture?.isSupported == true) TabletPictureInPictureButton(pictureInPicture, sizes)
            TabletFullScreenButton(tablet, sizes)
        }
    }
}

@Composable
internal fun TabletRestartButton(vm: EpisodeViewModel, sizes: TabletControlSizes) {
    TabletBarButton(Icons.Rounded.Replay, stringResource(Lang.video_player_tv_restart), sizes) { vm.player.seekTo(0) }
}

@Composable
internal fun TabletPlayPauseButton(vm: EpisodeViewModel, sizes: TabletControlSizes) {
    val player = vm.player
    val playWhenReady by remember(player) { player.state.map { it.playWhenReady } }
        .collectAsState(player.state.value.playWhenReady)
    TabletBarButton(
        if (playWhenReady) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
        stringResource(if (playWhenReady) Lang.video_player_pause else Lang.video_player_play),
        sizes,
        iconScale = TABLET_PLAY_ICON_SCALE,
    ) { player.togglePlayWhenReady() }
}

/** 快进 N 秒 (跳过片头片尾那一段, N 是设置里的时长). */
@Composable
internal fun TabletSkipOpEdButton(vm: EpisodeViewModel, sizes: TabletControlSizes) {
    val seconds = vm.videoScaffoldConfig.opEdSkipDuration.inWholeSeconds
    TabletBarButton(tabletSkipIcon(seconds), stringResource(Lang.subject_episode_fast_forward_seconds, seconds), sizes) {
        vm.onClickSkipOpEd(vm.player.currentPositionMillis.value)
    }
}

/** 「快进 N 秒」的图标: 写着秒数的有 85 与 90 两种, 别的时长用 80 那个. */
internal fun tabletSkipIcon(seconds: Long): ImageVector = when (seconds) {
    85L -> AniIcons.Forward85
    90L -> AniIcons.Forward90
    else -> AniIcons.Forward80
}

@Composable
internal fun TabletDanmakuToggleButton(vm: EpisodeViewModel, page: EpisodePageState, sizes: TabletControlSizes) {
    TabletBarButton(
        if (page.danmakuEnabled) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff,
        stringResource(if (page.danmakuEnabled) Lang.video_player_disable_danmaku else Lang.video_player_enable_danmaku),
        sizes,
    ) { vm.setDanmakuEnabled(!page.danmakuEnabled) }
}

@Composable
internal fun TabletPictureInPictureButton(pictureInPicture: TabletPictureInPicture, sizes: TabletControlSizes) {
    TabletBarButton(Icons.Rounded.PictureInPictureAlt, stringResource(Lang.video_player_enter_picture_in_picture), sizes) {
        pictureInPicture.enter()
    }
}

@Composable
internal fun TabletFullScreenButton(tablet: TabletPlayerState, sizes: TabletControlSizes) {
    TabletBarButton(
        if (tablet.fullScreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
        stringResource(if (tablet.fullScreen) Lang.tablet_player_exit_fullscreen else Lang.tablet_player_fullscreen),
        sizes,
    ) { tablet.toggleFullScreen() }
}

/**
 * 播放器的图标按钮 (同上游播放器: 不带底色, 不带字, 颜色跟着 [LocalContentColor], 画面上是白的): 长按或鼠标停住出名字.
 * [iconScale] 给播放 / 暂停放大一点.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TabletBarButton(
    icon: ImageVector,
    label: String,
    sizes: TabletControlSizes,
    enabled: Boolean = true,
    iconScale: Float = 1f,
    onClick: () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Box(
            Modifier
                .size(sizes.button)
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                Modifier.size(sizes.icon * iconScale),
                tint = LocalContentColor.current.let { if (enabled) it else it.copy(alpha = 0.35f) },
            )
        }
    }
}

/** 底下那一排写字的按钮 (「选集」, 同哔哩哔哩), 字号同倍速那颗. */
@Composable
private fun TabletTextButton(text: String, sizes: TabletControlSizes, onClick: () -> Unit) {
    TextButton(
        onClick,
        modifier = Modifier.height(sizes.button),
        colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
    ) {
        Text(text, maxLines = 1)
    }
}

/** 播放 / 暂停比底下那一排别的图标大一点 (同哔哩哔哩左下那颗). */
private const val TABLET_PLAY_ICON_SCALE = 1.25f

/** [TabletDanmakuInput] 的配色: 胶囊的底 ([expandedContainer] 是展开成输入框时的)、字与光标、提示字. */
@Immutable
internal class TabletDanmakuInputColors(
    val container: Color,
    val expandedContainer: Color,
    val content: Color,
    val hint: Color,
) {
    companion object {
        /** 盖在画面上: 半透明的白. */
        val OnVideo = TabletDanmakuInputColors(
            container = Color.White.copy(alpha = 0.16f),
            expandedContainer = Color.White.copy(alpha = 0.22f),
            content = Color.White,
            hint = Color.White.copy(alpha = 0.6f),
        )

        /** 在视频下面的页面上: 同那里的评论卡片. */
        @Composable
        fun onPage(): TabletDanmakuInputColors = TabletDanmakuInputColors(
            container = glassContainerColor(),
            expandedContainer = glassContainerColor(),
            content = MaterialTheme.colorScheme.onSurface,
            hint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 发弹幕: 平时是一条写着提示的胶囊, 点了展开成输入框并弹键盘 (状态用播放器原来的 `danmakuInputExpanded`:
 * 根路由在它开着时把返回键用来收输入框, 其余按键交给输入法). 发送与失败处理同电视版 (TvDanmakuSendEntry).
 * 同一时刻只有一处在组合里: 画面底下那一排 (平板与全屏), 或手机竖屏时视频下沿那一行 (见 [tabletPhoneLayout]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TabletDanmakuInput(
    vm: EpisodeViewModel,
    overlay: TvPlayerOverlayState,
    danmakuEditorState: DanmakuEditorState,
    colors: TabletDanmakuInputColors,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val expanded = overlay.danmakuInputExpanded
    if (!expanded) {
        Box(
            modifier
                .height(height)
                .clip(CircleShape)
                .background(colors.container)
                .clickable { overlay.danmakuInputExpanded = true }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                stringResource(Lang.tablet_player_danmaku_placeholder),
                style = MaterialTheme.typography.bodySmall,
                color = colors.hint,
                maxLines = 1,
            )
        }
        return
    }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val keyboard = LocalSoftwareKeyboardController.current
    val sendFailedText = stringResource(Lang.episode_send_danmaku_failed)
    val quotaExceededText = stringResource(Lang.episode_send_danmaku_quota_exceeded)
    val isSending by danmakuEditorState.isSending.collectAsStateWithLifecycle()
    val focusRequester = remember { FocusRequester() }
    // 打开时按设置暂停, 收起时恢复 (同电视版)
    DisposableEffect(Unit) {
        val pausedForInput = vm.videoScaffoldConfig.pauseVideoOnEditDanmaku && vm.player.state.value.playWhenReady
        if (pausedForInput) vm.player.pause()
        onDispose {
            keyboard?.hide()
            if (pausedForInput) vm.player.play()
        }
    }
    var styleOpen by remember { mutableStateOf(false) }
    TabletDanmakuKeyboardEffect(styleOpen, rememberUpdatedState(isImeVisible()), focusRequester) { overlay.danmakuInputExpanded = false }
    // 遥控模式不给选样式: 发给电视的只有文字, 由电视按默认的样式发
    val stylable = vm.player !is TvRemotePlayer
    val send: () -> Unit = send@{
        val text = danmakuEditorState.text.trim()
        if (text.isEmpty() || isSending) return@send
        scope.launch {
            // 遥控模式: 发给电视
            (vm.player as? TvRemotePlayer)?.let { tv ->
                if (danmakuEditorState.sendToTv(tv, text, toaster, sendFailedText)) overlay.danmakuInputExpanded = false
                return@launch
            }
            val failure = danmakuEditorState.post(
                DanmakuContent(
                    vm.player.currentPositionMillis.value,
                    text = text,
                    color = danmakuEditorState.style.color,
                    location = danmakuEditorState.style.location,
                ),
            )
            when (failure) {
                null -> overlay.danmakuInputExpanded = false
                is RepositoryRateLimitedException -> toaster.toast(quotaExceededText)
                else -> toaster.toast(sendFailedText)
            }
        }
    }
    Row(
        modifier
            .height(height)
            .clip(CircleShape)
            .background(colors.expandedContainer)
            .padding(start = if (stylable) 4.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (stylable) {
            TabletDanmakuStylePicker(
                danmakuEditorState.style,
                onStyleChange = { danmakuEditorState.updateStyle(it) },
                open = styleOpen,
                onOpenChange = { styleOpen = it },
                contentColor = colors.content,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
        BasicTextField(
            value = danmakuEditorState.text,
            onValueChange = { danmakuEditorState.text = it },
            modifier = Modifier.weight(1f).focusRequester(focusRequester),
            textStyle = TextStyle(color = colors.content, fontSize = MaterialTheme.typography.bodyMedium.fontSize),
            cursorBrush = SolidColor(colors.content),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
        )
        IconButton(onClick = send, enabled = !isSending) {
            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = stringResource(Lang.episode_send_danmaku), tint = colors.content)
        }
    }
}

/** 平板播放页的强调色: 主题的 primary (视频上是深色配色的那一份, 视频外跟用户主题, 见 TabletPlayerFrame). */
internal val tabletAccent: Color
    @Composable @ReadOnlyComposable
    get() = MaterialTheme.colorScheme.primary
