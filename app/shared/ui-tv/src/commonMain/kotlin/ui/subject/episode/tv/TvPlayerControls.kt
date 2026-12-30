/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.diagnostics.TraceSection
import me.him188.ani.app.ui.downloads.TvSubscribeMenuItem
import me.him188.ani.app.ui.foundation.ifThen
import me.him188.ani.app.ui.foundation.tv.TvZoomedImageOverlay
import me.him188.ani.app.ui.foundation.tv.tvUseOriginalTitle
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.lang.playback_history_episode_label
import me.him188.ani.app.ui.lang.subject_episode_details
import me.him188.ani.app.ui.lang.video_player_select_episode
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DisplaySettings
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SubtitlesOff
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.him188.ani.app.data.models.preference.TvPlayerChromeItem
import me.him188.ani.app.data.models.preference.TvPlayerChromeLayout
import me.him188.ani.app.data.models.preference.TvPlayerChromeRow
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.ui.danmaku.DanmakuEditorState
import me.him188.ani.app.ui.episode.share.MediaShareData
import me.him188.ani.app.ui.external.placeholder.placeholder
import me.him188.ani.app.ui.foundation.animation.AniAnimatedVisibility
import me.him188.ani.app.ui.foundation.animation.StandardAccelerateEasing
import me.him188.ani.app.ui.foundation.animation.StandardDecelerateEasing
import me.him188.ani.app.ui.foundation.theme.EasingDurations
import me.him188.ani.app.ui.foundation.tv.TV_PILL_ICON_SIZE
import me.him188.ani.app.ui.foundation.tv.TvPillFailedIcon
import me.him188.ani.app.ui.foundation.tv.TvPillShell
import me.him188.ani.app.ui.foundation.tv.tvTouchFocusOnTap
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.focus.restoreFocusAfter
import me.him188.ani.app.ui.foundation.focus.TvFocusKey
import me.him188.ani.app.ui.foundation.focus.TvFocusScope
import me.him188.ani.app.ui.foundation.focus.tvFocusAnchor
import me.him188.ani.app.ui.foundation.focus.tvSwallowKeysWhenLeaving
import me.him188.ani.app.ui.foundation.tvLongPressKeyOverClick
import me.him188.ani.app.ui.foundation.icons.AniIcons
import me.him188.ani.app.ui.foundation.icons.Forward80
import me.him188.ani.app.ui.foundation.icons.Forward85
import me.him188.ani.app.ui.foundation.icons.Forward90
import me.him188.ani.app.ui.foundation.icons.SubtitleGear
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.episode_comments
import me.him188.ani.app.ui.lang.subject_details_characters
import me.him188.ani.app.ui.lang.subject_details_staff
import me.him188.ani.app.ui.lang.subject_episode_cache
import me.him188.ani.app.ui.lang.subject_episode_danmaku_settings_title
import me.him188.ani.app.ui.lang.subject_episode_external_links
import me.him188.ani.app.ui.lang.subject_episode_fast_forward_seconds
import me.him188.ani.app.ui.lang.subject_episode_related_recommendations
import me.him188.ani.app.ui.lang.subject_episode_select_media_source
import me.him188.ani.app.ui.lang.subject_episode_strip_loading
import me.him188.ani.app.ui.lang.video_player_disable_danmaku
import me.him188.ani.app.ui.lang.video_player_enable_danmaku
import me.him188.ani.app.ui.lang.video_player_next_episode
import me.him188.ani.app.ui.lang.video_player_stats_title_hide
import me.him188.ani.app.ui.lang.video_player_stats_title_show
import me.him188.ani.app.ui.lang.video_player_tv_cancel_skip_segment
import me.him188.ani.app.ui.lang.video_player_tv_collection
import me.him188.ani.app.ui.lang.video_player_tv_restart
import me.him188.ani.app.ui.lang.video_player_tv_skip_segment
import me.him188.ani.app.ui.lang.watch_together_title
import me.him188.ani.app.ui.together.TvTogetherEntry
import me.him188.ani.app.ui.mediaselect.common.SourceIcon
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.player.tracks.AudioTrackSupport
import me.him188.ani.app.ui.mediaselect.summary.MediaSelectorSummary
import me.him188.ani.app.ui.subject.collection.components.EditCollectionTypeDropDown
import me.him188.ani.app.ui.subject.collection.components.EditableSubjectCollectionTypeDialogsHost
import me.him188.ani.app.ui.subject.details.layout.TvRewatchMenuItem
import me.him188.ani.app.ui.subject.details.layout.rememberTvSubjectRewatch
import me.him188.ani.app.ui.subject.person.LocalPeoplePreviewHandler
import me.him188.ani.app.ui.subject.person.PeoplePreviewTarget
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.app.ui.subject.episode.details.components.ShareEpisodeDropdown
import me.him188.ani.app.ui.subject.episode.video.SkipOpEdKind
import me.him188.ani.app.ui.subject.episode.video.SkipOpEdTip
import me.him188.ani.app.ui.subject.episode.video.components.EpisodeVideoSideSheetPage
import me.him188.ani.app.videoplayer.ui.PlaybackSpeedControllerState
import me.him188.ani.app.videoplayer.ui.VideoAspectRatioControllerState
import me.him188.ani.app.videoplayer.ui.VideoSideSheetsController
import me.him188.ani.app.videoplayer.ui.progress.MediaProgressFramePreviewState
import me.him188.ani.app.videoplayer.ui.progress.MediaProgressSliderDefaults
import me.him188.ani.app.videoplayer.ui.progress.PlayerControllerDefaults
import me.him188.ani.app.videoplayer.ui.progress.PlayerControllerDefaults.SpeedSwitcher
import me.him188.ani.app.videoplayer.ui.progress.PlayerControllerDefaults.VideoAspectRatioSelector
import me.him188.ani.app.videoplayer.ui.progress.PlayerProgressSliderState
import me.him188.ani.app.videoplayer.ui.progress.SubtitleSwitcher
import me.him188.ani.app.videoplayer.ui.top.SystemTime
import org.jetbrains.compose.resources.stringResource
import org.openani.mediamp.features.PlaybackSpeed
import org.openani.mediamp.features.VideoAspectRatio
import org.openani.mediamp.features.audioTracks
import org.openani.mediamp.features.subtitleTracks
import kotlin.math.roundToInt
import kotlin.time.Duration
import me.him188.ani.app.ui.downloads.LocalTvSubscribeFlow
import me.him188.ani.app.ui.downloads.changeCollectionHere

// ---- 布局调参 ----

/** 内容水平留白 (Prime 风格大留白). */
internal val TV_PLAYER_HORIZONTAL_PAD = 48.dp

/** 焦点进了胶囊的面板 / 上方的叠层时, 那颗胶囊描的边. */
internal val TV_PILL_SELECTED_BORDER = 1.5.dp

/** 焦点在某颗胶囊打开的东西里 (浮出面板, 或胶囊上方的叠层): 那颗胶囊描一圈边. */
internal val TvPlayerFocusRegion.isInsidePillContent: Boolean
    get() = this == TvPlayerFocusRegion.PANEL || this == TvPlayerFocusRegion.LAYER

/** 底部渐变 scrim 高度. */
internal val TV_PLAYER_BOTTOM_SCRIM_HEIGHT = 380.dp

/**
 * 底部渐变 scrim 最深处不透明度.
 *
 * 只要托住白字可读即可, 不必压到近黑: 0.95 时屏幕下半条几乎是纯黑, 画面被切掉一块
 * (进度条一出来尤其明显). 控件都是白字/白图标, 0.72 下最亮的画面也只剩三成亮度, 对比够了.
 */
internal const val TV_PLAYER_BOTTOM_SCRIM_ALPHA = 0.72f

/**
 * 胶囊上方的画廊在场时 (那三颗胶囊上 / 焦点在画廊里) 底部渐变最深处的不透明度, 与渐变从多高才开始 (占整条的比例):
 * 画廊左下角叠着这条渐变会压得很黑, 这时只托住进度条与胶囊那一截 (图标行收着, 下面没有别的字).
 */
private const val TV_PLAYER_BOTTOM_SCRIM_ALPHA_UNDER_GALLERY = 0.42f
private const val TV_PLAYER_BOTTOM_SCRIM_START_UNDER_GALLERY = 0.45f

/** 图标行展开 / 收起的弹簧 (同 AniAnimatedVisibility 在列里的展开 / 收起). */
private val TV_PLAYER_BELOW_PROGRESS_SPRING = spring<Float>(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.001f)

/** 底部渐变在两档之间换的时长. */
private const val TV_PLAYER_BOTTOM_SCRIM_SHIFT_MILLIS = 200

/** 顶部渐变 scrim 高度 (标题可读性). */
internal val TV_PLAYER_TOP_SCRIM_HEIGHT = 180.dp

/**
 * 顶部渐变 scrim 最深处不透明度.
 *
 * 比底部压得更狠: 顶部只有标题、数据源与时钟, 压黑没有代价; 而底部常年压着字幕,
 * **不能**跟着一起加深 —— 用户很多时候是边看字幕的.
 */
internal const val TV_PLAYER_TOP_SCRIM_ALPHA = 0.64f

/** 顶部信息里数据源图标的尺寸. */
private val TV_PLAYER_SOURCE_ICON_SIZE = 18.dp

/** 浮出面板开合时左上角标题块淡出 / 淡回的时长 (同面板进出的 200ms). */
private const val TV_PLAYER_TITLE_FADE_MILLIS = 200

/**
 * 顶部那行"数据源 · 资源标题"里, **非精确匹配**的资源标题用色 (暖琥珀).
 *
 * 不用 error 色: 非精确匹配很常见 (合集/多季/别名), 报红会让人以为坏了; 只要比旁边的灰白抢眼
 * 一点, 足够让"播的根本不是这部番"这种情况被一眼看见.
 */
private val TV_PLAYER_INEXACT_MATCH_COLOR = Color(0xFFFFD180)

/**
 * 进度条行与其上下两行 (胶囊行 / 图标行) 的间距, 上下必须用同一个值 —— 原本是上 18dp 下 6dp,
 * 进度条明显偏下, 观感是三行没对齐.
 *
 * **屏幕上看到的空白比这个值大**: 进度条控件本体高 24dp 而可见轨道只有居中的 6dp, 上下各还有
 * 9dp 是控件内部的留白 (对称, 所以本常量一致 = 看到的空白一致). 也就是说实际观感 ≈ 本值 + 9dp,
 * 这一档已经贴得相当紧了; 进度条行本身那点 `padding(vertical)` 已经去掉, 别再加回来.
 */
internal val TV_PLAYER_PROGRESS_ROW_GAP = 4.dp

/**
 * 控制层 (L1) + 浮出面板 (L2).
 *
 * 布局 (自下而上): 图标行 / 进度条行 / 胶囊按钮行 / (聚焦胶囊时) 浮出面板.
 * 顶部: 左上标题 (Prime 风格) + 右上系统时钟.
 */
@Composable
internal fun TvPlayerControlsOverlay(
    overlay: TvPlayerOverlayState,
    vm: EpisodeViewModel,
    page: EpisodePageState,
    /** 片尾「接下来播放」的状态: 选集条的倒计时态读它 (见 TvPlayerEpisodeStrip). */
    upNext: TvUpNextState,
    danmakuEditorState: DanmakuEditorState,
    progressSliderState: PlayerProgressSliderState,
    /** 拖拽预览的帧源 (小圆点上方缩略图); null = 设置里关掉了帧预览, 浮窗只剩时间. */
    framePreview: MediaProgressFramePreviewState?,
    playerFocus: TvFocusScope,
    sheetsController: VideoSideSheetsController<EpisodeVideoSideSheetPage>,
    /**
     * 控制层本体可见吗. false = 本层只是**为了托住 [pillsRowTrailing] 里那两个浮层控件而留在
     * 场上**: 除它们之外一切淡出到透明, 布局仍在 (胶囊行与进度条行), **但图标行会一并收掉** ——
     * 于是它们停在"只剩进度条与胶囊行"那一档的位置, 与焦点落在胶囊行时的收起态完全一致
     * (见 `showBelowProgress`).
     *
     * 为什么不让它们自己浮在屏幕上按实测坐标跟随: 试过, 位置得等下一帧才到, 图标行收起那段
     * 逐帧动画里总慢一拍. 当成行内一员由布局直接给出位置, 就没有"跟随"这回事了.
     */
    chromeVisible: Boolean,
    /**
     * [pillsRowTrailing] 此刻有没有东西 (OP/ED 提示按钮).
     *
     * 控制层不可见时本层留在场上的**唯一**理由就是托住它; 没有它就该整列一起退场 —— 否则
     * "选集条展开着按了点什么把整层收掉"的那一下, 这一列会因为 `!chromeVisible` 翻真而反过来
     * 淡入, 屏幕上是播放器组件凭空冒一下.
     */
    trailingVisible: Boolean,
    /**
     * 胶囊行最右的插槽 (OP/ED 提示按钮 / 片尾「接下来播放」卡片): 与胶囊同排靠右, **底边与胶囊
     * 对齐**, 位置由布局给出.
     *
     * 两个都放这里而不是各自找地方: 面板是从本行**上方**浮出的, 放在本行之上的东西会被面板顶得
     * 跳来跳去; 本行自己不动, 插槽也就不动. 高于胶囊的内容 (卡片) 向上长, 胶囊与进度条的间距不变.
     */
    pillsRowTrailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 按钮上长按确认键: 去「自定义播放器按钮」, 焦点落在这一颗上 (见 TvEpisodeScreen). null = 没有这个入口 (不在 TV 根部底下).
     * 短按照旧是按钮自己的动作.
     */
    onEditChromeItem: ((TvPlayerChromeItem) -> Unit)? = null,
) {
    // 控制层本体的淡入淡出. 整层的显隐原本由外面的 AniAnimatedVisibility 做, 现在本层要为提示
    // 按钮多活一会儿, 淡出就得挪到里面来 —— 只作用于"除那颗按钮之外"的部分, 时长与那边的
    // fadeIn/fadeOut 取同一档 (EasingDurations), 观感不变.
    //
    // **不能用 `by` 解构**: 那是在组合里读, 淡入淡出的每一帧都会重组整个控制层.
    // 留着 State 本体, 在 graphicsLayer 的 lambda 里读 —— 每帧只失效图层 (见本文件的重组纪律)
    val chromeAlpha = animateFloatAsState(
        targetValue = if (chromeVisible) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (chromeVisible) {
                EasingDurations.standardDecelerate
            } else {
                EasingDurations.standardAccelerate
            },
            easing = if (chromeVisible) StandardDecelerateEasing else StandardAccelerateEasing,
        ),
        label = "TvPlayerControlsChrome",
    )
    // 淡入淡出期间的合成策略. 默认的 `CompositingStrategy.Auto` 在 alpha ∈ (0,1) 时会给**每个**
    // 挂了本修饰符的节点各开一次离屏缓冲 (saveLayerAlpha), 而本层有 8 个挂载点, 其中两条 scrim
    // 是全宽 × 380dp / 180dp 的大面积 —— 强制原生 4K UI 的机器上单条 scrim 就是约 3840×760 的
    // ARGB 缓冲 (十几 MB). 控制层每 5 秒自动隐藏一次、每次按键又唤出一次, 这是电视上最高频的
    // 动画路径.
    //
    // [CompositingStrategy.ModulateAlpha] 不开离屏缓冲, 直接把 alpha 乘进每个绘制调用; 代价是
    // **层内内容重叠处会互相透视**. 按这个前提分两档, 别整层一刀切:
    // - [chrome]: 两条渐变 scrim (单个 Box 一层渐变) 与文字/图标/胶囊行 (白字白图标平铺).
    //   重叠只发生在同色元素之间, 淡入淡出的两百毫秒里看不出来
    // - [chromeLayered]: 浮出面板与选集条. 卡片有底色 + 图片 + 阴影相叠, 透视是能看见的,
    //   老老实实开离屏缓冲
    //
    // 另外补一道 alpha == 0 的绘制闸门: 手动档下"整层为托住提示按钮而留在场上"这个窗口是整段
    // OP/ED (80~95 秒), 期间除按钮外一个像素都不该画 —— alpha=0 的图层只是不合成, 内容照样
    // 要走一遍绘制. 闸门读在绘制 lambda 里, 只失效绘制不重组.
    val chromeGate = Modifier.drawWithContent { if (chromeAlpha.value > 0f) drawContent() }
    val chrome = chromeGate.graphicsLayer {
        alpha = chromeAlpha.value
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
    val chromeLayered = chromeGate.graphicsLayer { alpha = chromeAlpha.value }
    // **休眠**: 收起之后淡到全透明. 本层收起时不退出组合 (见 TvEpisodeScreen), 留在场上等下次唤出 —— 每次暂停、拖进度条都要唤出它,
    // 从头组合整层在慢电视上要一两百毫秒. 休眠时按钮不可聚焦 (纯视频态的方向键归根路由, 别让空间搜索或焦点兜底落到看不见的按钮上),
    // 上次留下的视觉状态在这时复位 (见下面那个 effect 与 TvPlayerOverlayState.onControlsHidden).
    // 淡出途中不算: 那时焦点可能还在按钮上, 持焦的节点当场变成不可聚焦会把整棵树的焦点清掉
    val faded by remember { derivedStateOf { chromeAlpha.value == 0f } }
    val dormant = !chromeVisible && faded
    // 读在焦点属性的 lambda 里: 翻转时只更新焦点属性, 不重组各行
    val dormantState = rememberUpdatedState(dormant)
    val trailingVisibleState = rememberUpdatedState(trailingVisible)
    Box(modifier) {
        // 选集条展开态不整屏压暗: 内容全部贴底, 上下两条渐变 scrim 已足够托住可读性,
        // 画面中部保持通透
        // 底部渐变 scrim (托住控制行与面板).
        //
        // **IME 弹出时要长出键盘那一截**: 控制层内容被 imePadding 抬到键盘上方 (见下面那个 Box),
        // 而遮罩最暗的一端在屏幕底缘 —— 不管的话内容落在渐变中段, 字发飘看不清 (2026-08-25 用户反馈).
        // 补长的那段用**实色**而不是把渐变整体拉伸: 渐变段的观感与没有键盘时逐像素一致, 内容照旧
        // 压在暗端上; 而底缘仍被盖住, 不会像"整条遮罩跟着抬"那样在键盘上方切出一条硬边.
        val imeBottomPadding = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
        val bottomScrimHeight = TV_PLAYER_BOTTOM_SCRIM_HEIGHT + imeBottomPadding
        val gradientEnd = if (bottomScrimHeight > 0.dp) {
            (TV_PLAYER_BOTTOM_SCRIM_HEIGHT / bottomScrimHeight).coerceIn(0f, 1f)
        } else {
            1f
        }
        // 胶囊上方的画廊在场时减淡、往下收 (见 TV_PLAYER_BOTTOM_SCRIM_ALPHA_UNDER_GALLERY). 进度在绘制阶段读: 换胶囊只重画这一条
        val galleryScrim = remember { Animatable(0f) }
        LaunchedEffect(overlay) {
            snapshotFlow { overlay.detailLayers.gallery != null }.collect { shown ->
                galleryScrim.animateTo(if (shown) 1f else 0f, tween(TV_PLAYER_BOTTOM_SCRIM_SHIFT_MILLIS))
            }
        }
        Box(
            chrome
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(bottomScrimHeight)
                .drawBehind {
                    val t = galleryScrim.value
                    val alpha = lerp(TV_PLAYER_BOTTOM_SCRIM_ALPHA, TV_PLAYER_BOTTOM_SCRIM_ALPHA_UNDER_GALLERY, t)
                    val start = lerp(0f, TV_PLAYER_BOTTOM_SCRIM_START_UNDER_GALLERY, t) * gradientEnd
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            start to Color.Transparent,
                            gradientEnd to Color.Black.copy(alpha = alpha),
                            1f to Color.Black.copy(alpha = alpha),
                        ),
                    )
                },
        )
        // 顶部渐变 scrim (标题/时钟可读性)
        Box(
            chrome
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(TV_PLAYER_TOP_SCRIM_HEIGHT)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = TV_PLAYER_TOP_SCRIM_ALPHA),
                        1f to Color.Transparent,
                    ),
                ),
        )

        // 面板向上生长的边界实测: 顶部信息 (左上标题块 / 右上时钟) 的上沿与胶囊行的上缘. 面板开着时左上角的标题块淡出
        // (见 TvPlayerTopInfo), 面板一直长到标题块原来的上沿 —— 有没有标题 logo、标题块多高都不用管.
        // 面板最大高度 = 两者间距 (见 TvPlayerPanelHost), 4K 一类大逻辑分辨率下不锁死小窗.
        // 写的是 window 坐标原始 px; 只在面板的测量阶段读, 位置变化不触发本层重组
        val topInfoTopPx = remember { mutableFloatStateOf(Float.NaN) }
        // 记在状态机里: 播放器还拿它把底部字幕挪到控制层上面 (见 TvPlayerOverlayState.subtitleObstructionTopPx)
        val pillsRowTopPx = overlay.pillsRowTopPx

        // 顶部信息: 左上标题 + 右上时钟
        val tmdbEpisodeName = rememberTvPlayerTmdbEpisodeName(vm, page.episodePresentation.episodeId)
        TraceSection("Izuko:Controls/TopInfo") {
            TvPlayerTopInfo(
                page,
                tmdbEpisodeName,
                chrome
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(horizontal = TV_PLAYER_HORIZONTAL_PAD, vertical = 28.dp)
                    // 放在 padding 之后: 量的是标题块本体的上沿 (可见元素边界), 不含留白
                    .onGloballyPositioned { topInfoTopPx.floatValue = it.boundsInWindow().top },
                titleHidden = { overlay.activePanel != null },
            )
        }

        // 底部区域: 控制行 (胶囊/进度条/图标行) 与选集条二选一, 在 Box 里底对齐重叠
        // 淡切 —— 不能上下堆叠在 Column 里: 切换瞬间选集条先占位会把控制行整体上顶,
        // 观感是进度条向上闪动一下再消失.
        // 水平留白只加在控制行上, 选集条以全宽放置 (卡片行要出血画到屏幕右缘,
        // 停靠留边由轮播内部 contentPadding 提供).
        // 焦点在胶囊行/浮出面板时只露到进度条为止 (Prime 行为): 进度条以下的
        // 图标行暂隐, 焦点回到进度条/图标行再出现.
        // **本次控制层出现期间版式定死** —— 只在 chromeLayoutGeneration 变时重读.
        //
        // 配置是 Compose State (`produceState`), 不这么攥着的话, 用户在别处换一套版式会让正在场上的
        // 这一层当场重排, 而**焦点脚下的那个节点可能就此消失** (被新版式藏掉、或换到了另一行):
        // Compose 在节点移除时清掉焦点且不交还祖先 = 控制层还在但方向键全失效; 顺带 focusRegion
        // 停在旧值 (它只在获焦时上报), 自动隐藏看门狗与 hideBelowProgress 都读它, 后患不止一处.
        //
        // 收起淡完后 (休眠) 推一次代数, 所以下次唤出来就是新版式 —— 换版式永远发生在"屏幕上没有可聚焦按钮"的那一段,
        // 代价只是控制层开着时换的那一次要等它收一下. 播放中改版式的那个入口 (按钮上长按 → 「自定义播放器按钮」窗口)
        // 也守这道闸: 开窗口前先收起控制层, 关掉后再唤出 (那时也推一次)
        val chromeLayout = remember(overlay.chromeLayoutGeneration) { vm.videoScaffoldConfig.tvPlayerChrome.active }
        // 两行此刻各自摆着什么 (版式 + 运行时筛选). 要在行组合之前知道:
        // 进度条上/下键的落点、以及"整行空了就别摆出来"都依赖它
        val pillItems = rememberTvPillItems(chromeLayout)
        val bottomRowItems = rememberTvBottomRowItems(vm, chromeLayout)
        val pillOrder = remember(pillItems) { tvPillVisualOrder(pillItems) }
        // 评论胶囊长按开的排序菜单 (改版式那一页在菜单末项). 跟着本层, 控制层收起就关了
        val commentSortMenu = remember { mutableStateOf(false) }
        // 两行每一颗按钮的公共挂件 (焦点锚点 + 长按去改版式, 见 tvPlayerChromeItem). 发弹幕的输入框展开期间不认长按: 那时人在打字
        val chromeItemModifier: (TvPlayerChromeItem) -> Modifier = remember(playerFocus, onEditChromeItem, overlay) {
            { item: TvPlayerChromeItem ->
                val onLongPress = when (item) {
                    TvPlayerChromeItem.PILL_COMMENTS -> { _: TvPlayerChromeItem -> commentSortMenu.value = true }
                    else -> onEditChromeItem
                }
                Modifier
                    .focusProperties { canFocus = !dormantState.value }
                    .tvPlayerChromeItem(item, playerFocus, onLongPress) { !overlay.danmakuInputExpanded }
            }
        }
        // derivedStateOf: focusRegion 每次方向键都在变, 直接读会让整个覆盖层
        // (scrim/标题/胶囊/面板) 随每步导航重组; 收窄成布尔翻转才失效
        val hideBelowProgress by remember {
            derivedStateOf {
                overlay.focusRegion == TvPlayerFocusRegion.PILLS ||
                        overlay.focusRegion == TvPlayerFocusRegion.PANEL ||
                        overlay.focusRegion == TvPlayerFocusRegion.LAYER
            }
        }
        // **控制层淡出时图标行一并收掉** (2026-09-05 改): 那时本层留在场上只为托住 trailing 那两个
        // 浮层控件 (OP/ED 提示按钮 / 「接下来播放」卡片), 而它们该停在"只剩进度条与胶囊行"那一档的
        // 位置上 —— 那是它们离画面底缘最近、最不挡画面的位置, 也与焦点落在胶囊行时的收起态完全一致,
        // 于是这两种情形下位置一模一样, 不会因为控制层收没收起而上下跳.
        //
        // 这一条推翻了原来"图标行绝不能摘掉、否则按钮往下掉"的做法 —— 往下掉正是现在要的,
        // 而且这一段高度变化做成了动画 (见图标行的 belowProgressReveal), 唤出控制层时位置自己滑回去.
        // **进度条行仍然不许摘**: 摘了那两个控件就贴到屏幕底缘了.
        // 最后一项: 用户可以把图标行整行藏掉 (只剩分组竖线也算空) —— 那时这一行连同它的
        // 间距都不该占位, 进度条的下键也没有落点可指
        val bottomRowHasFocusable = bottomRowItems.any { !it.isSeparator }
        // 收起后没有提示按钮要托时图标行也留着 (透明、不可聚焦): 下次唤出不用重新组合这一行
        val showBelowProgress = !hideBelowProgress && (chromeVisible || !trailingVisible) && bottomRowHasFocusable
        // 上报给根路由: 整行被藏光时"再按下键 = 选集条"的起跳点要让给进度条 (见 bottomRowPresent).
        // 报的是版式判据而不是 showBelowProgress —— 后者含临时淡出, 那不算不在场
        SideEffect { overlay.bottomRowPresent = bottomRowHasFocusable }
        // 每个胶囊按钮的焦点请求器: 面板最底项按下键显式回到"打开它的那个胶囊" ——
        // 靠空间搜索会落到面板正下方的任意按钮, 落错后该按钮又把面板切成自己的 (卡片跳变).
        // **被用户藏起来的胶囊照样有请求器, 但节点不在场**, 所以经它请求焦点的地方一律要 runCatching
        val pillFocusRequesters = remember { TvPlayerPanel.entries.associateWith { FocusRequester() } }
        // 用户把某颗胶囊藏了, 而状态机 (rememberSaveable) 恢复出来的正好是它开着的面板 ——
        // 走得到这一步: 播放页被盖住 (动作面板跳设置那类) 而不是退出, 回来时状态机照原样恢复.
        // 面板会浮在那儿而底下没有对应的胶囊, 焦点无处可去.
        //
        // **`activePanel` 只在 effect 里用 snapshotFlow 观察, 绝不读在本组合的 body 上**: 它是每按
        // 一次方向键就变的热状态 (聚焦哪颗胶囊就是哪个面板), body 读等于每走一格就重组整个控制层 ——
        // 两条 scrim、顶部信息、面板宿主、胶囊行、进度条行、图标行全在里面. 这正是
        // TvPlayerOverlayState 那句性能约定说的事; 真机上的症状是聚焦到内容最重的弹幕胶囊时,
        // 浮出的面板会闪一下.
        LaunchedEffect(pillOrder) {
            snapshotFlow { overlay.activePanel }.collect { panel ->
                if (panel == null || panel in pillOrder) return@collect
                overlay.activePanel = null
                // **光清面板不够**: 恢复出面板时构造函数把初始落点一并设成了 PANEL (见 TvPlayerOverlayState),
                // 而那个入口请求器在刚被关掉的面板里, 永远附着不上 —— 解析器空转到放弃, 焦点就此悬空
                // (症状: 控制层在场但方向键全没反应). 改派到进度条; 落点解析是 collectLatest, 新请求
                // 到达即取消那次 PANEL 解析.
                overlay.focusProgress()
            }
        }
        // 胶囊上方的叠层 (画廊、人物页 / 查看全部、评论详情, 见 TvPlayerDetailLayers). 往下出边回到打开它的胶囊,
        // 同一次按住的下键连发不再往下走 (见 downKeyLatchedByLayer)
        val layers = overlay.detailLayers
        SideEffect {
            layers.focusPill = {
                overlay.activePanel?.let { panel -> runCatching { pillFocusRequesters.getValue(panel).requestFocus() } }
            }
        }
        val layerExit: () -> Unit = remember(overlay) {
            {
                overlay.downKeyLatchedByLayer = true
                layers.focusPill()
            }
        }
        // 画廊之间左右跨 (见 TvPlayerDetailLayersState.crossGallery): 照胶囊行的顺序, 换过去即换胶囊
        SideEffect {
            layers.pillOrder = pillOrder
            layers.selectPanel = { overlay.activePanel = it }
            layers.focusPillOf = { runCatching { pillFocusRequesters.getValue(it).requestFocus() } }
        }
        // 叠层跟着胶囊: 那三颗胶囊显示各自的画廊; 换了胶囊人物页清掉, 焦点去了进度条 / 图标行 (面板随之收起) 画廊收起;
        // 控制层收起就全清, 焦点不动 (已经在别处了)
        LaunchedEffect(overlay) {
            snapshotFlow { overlay.activePanel to overlay.layer }.collect { (panel, layer) ->
                val leaving = layer != TvPlayerLayer.CONTROLS
                if (leaving) layers.reset() else layers.showPanel(panel)
                if (overlay.replyingComment != null && (leaving || panel != TvPlayerPanel.COMMENTS)) {
                    overlay.dismissReply(restoreFocus = false)
                }
            }
        }
        // 进入休眠: 复位视觉状态, 关掉跟着本层的菜单与弹窗. 纯视频态下再把焦点收回根节点一次 (收起时 hideAll 已经要过,
        // 这里是兜底: 万一焦点还在某颗按钮上, 它刚变成不可聚焦, 焦点被清掉了). 托着提示按钮时不要: 焦点归那颗按钮
        LaunchedEffect(dormant) {
            if (!dormant) return@LaunchedEffect
            if (overlay.layer == TvPlayerLayer.HIDDEN && !trailingVisibleState.value) overlay.requestRootFocus()
            overlay.onControlsHidden()
            commentSortMenu.value = false
            layers.reset()
        }
        // 进度条按下键的显式落点: 图标行最左按钮 (全宽进度条交给空间搜索会落到中间按钮)
        val bottomRowFirstFocus = remember { FocusRequester() }
        // 进度条行下沿与底部那一列下沿 (窗口坐标): 两者之差 = 进度条下面还占着的那一截 (图标行, 收起动画里逐帧变矮).
        // 胶囊行现在的位置加上这一截就是图标行收起后它停的位置 (动画途中两者之和不变), 叠层按它定内容的高 (见 tvPlayerLayerHeight)
        val progressRowBottomPx = remember { mutableFloatStateOf(Float.NaN) }
        val controlsColumnBottomPx = remember { mutableFloatStateOf(Float.NaN) }
        // 发弹幕弹出 IME 时**只抬这一列, 遮罩与画面都不动**:
        //  - 画面不动靠 TV 变体声明的 adjustNothing (见 tv/AndroidManifest.xml) —— 窗口一旦被系统
        //    顶起, SurfaceView 跟着缩放, 画面下半被拉长; 而暂停时不再产生新帧, 那一帧就一直错着;
        //  - 遮罩不动是因为 imePadding 必须挂在**内容**上而不是控制层根部: 挂根部会把两条贴边的
        //    渐变 scrim 一起抬走, 于是键盘上方切出一条硬边、下面的画面又亮回去 (2026-08-25 实测).
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .imePadding()
                .padding(vertical = 20.dp),
        ) {
            AniAnimatedVisibility(
                // 控制层不可见时只在**真有提示按钮**时留着这一列 (它此刻的唯一职责就是托住它);
                // 选集条的展开态在 hideAll 里并不复位, 所以这里不能只看那个标志
                visible = !overlay.episodeStripExpanded || (!chromeVisible && trailingVisible),
                modifier = Modifier.align(Alignment.BottomStart),
            ) {
                Column(
                    Modifier
                        .padding(horizontal = TV_PLAYER_HORIZONTAL_PAD)
                        .onGloballyPositioned { controlsColumnBottomPx.floatValue = it.boundsInWindow().bottom }
                        // 选集条展开、进了详情层时这一列在淡出, 焦点却可能还停在图标行的按钮上 (送往选集条的焦点要过几帧才到,
                        // 选集条为空直接进详情层那一路不往这里送): 连按「下、确定」的确定会点到看不见的按钮. 这时吞掉按键 (返回放行);
                        // 选集条那一路再送一次焦点 —— 这一下按键取消了在途的送焦 (见 tvFocusNavSignal)
                        .onPreviewKeyEvent {
                            if (it.type == KeyEventType.KeyDown && it.key != Key.Back && it.key != Key.Escape &&
                                overlay.layer == TvPlayerLayer.CONTROLS && overlay.episodeStripExpanded
                            ) {
                                overlay.expandEpisodeStrip()
                            }
                            false
                        }
                        .tvSwallowKeysWhenLeaving {
                            overlay.layer == TvPlayerLayer.DETAILS ||
                                    (overlay.layer == TvPlayerLayer.CONTROLS && overlay.episodeStripExpanded)
                        },
                ) {
                    // L2 浮出面板 (评论 / 弹幕胶囊聚焦时出现, 条目吸底, 从下往上导航). 前三颗胶囊的画廊、画廊里点开的人物页、
                    // 面板里点开的评论详情叠在胶囊上方 (见 TvPlayerDetailLayers), 叠层开着时面板不画、焦点不进.
                    // 点人物 (画廊、人物页里的人) 一律开在叠层里: 拿不到这个 handler 时 rememberPeopleClickHandler
                    // 会退化成"导航去人物详情页", 那是直接离开播放器
                    val peopleHandler: (PeoplePreviewTarget) -> Unit = remember(overlay) {
                        { target -> layers.openPeople(target, owner = overlay.activePanel) }
                    }
                    // 面板能长多高: 胶囊行上沿到标题块上沿; NaN (尚未测得) 由面板兜底成固定高度. 叠层按胶囊行上沿自己算 (长到屏幕顶)
                    val panelAvailableHeightPx = { pillsRowTopPx.floatValue - topInfoTopPx.floatValue }
                    val layerPillsRowTopPx = { pillsRowTopPx.floatValue }
                    val layerSettledPillsRowTopPx = {
                        pillsRowTopPx.floatValue + (controlsColumnBottomPx.floatValue - progressRowBottomPx.floatValue)
                    }
                    CompositionLocalProvider(
                        LocalPeoplePreviewHandler provides peopleHandler,
                        LocalTvPlayerLayerExit provides layerExit,
                    ) {
                        Box(contentAlignment = Alignment.BottomStart) {
                            TraceSection("Izuko:Controls/PanelHost") {
                                TvPlayerPanelHost(
                                    // 卡片底色/图片/阴影相叠, 走整层合成 (见 chrome 处的分档)
                                    modifier = chromeLayered.hiddenUnderDetailLayers(overlay),
                                    overlay = overlay,
                                    vm = vm,
                                    page = page,
                                    pillFocusRequesters = pillFocusRequesters,
                                    pillOrder = pillOrder,
                                    availableHeightPx = panelAvailableHeightPx,
                                )
                            }
                            TvPlayerDetailLayers(overlay, vm, layers, layerPillsRowTopPx, layerSettledPillsRowTopPx, modifier = chromeLayered)
                            // 评论详情 / 回复 (面板里点一条评论): 叠在评论面板的位置上, 同宽
                            overlay.replyingComment?.let { target ->
                                // 上报"还在组合树上": 面板的焦点找回要等它真的走了才发, 理由与取证见
                                // TvPlayerOverlayState.replyDialogComposed
                                DisposableEffect(Unit) {
                                    overlay.replyDialogComposed = true
                                    onDispose { overlay.replyDialogComposed = false }
                                }
                                // 只读的是一整楼的视图 (见 TvCommentThreadView): 同人物页那样贴着屏幕左缘, 从屏幕顶铺到胶囊行
                                val threadView = target.quoted != null && !target.canReply
                                TvCommentReplyDialog(
                                    target = target,
                                    editorState = vm.commentEditorState,
                                    onSent = { overlay.dismissReply() },
                                    // 左右键翻相邻评论: 由评论面板消费 (行列表在它手上), 见 overlay.replyNavRequest
                                    onNavigate = { overlay.navigateReply(it) },
                                    imageZoom = overlay.commentImageZoom,
                                    modifier = chromeLayered
                                        .ifThen(threadView) { tvPlayerLayerLeftBleed() }
                                        .width(if (threadView) TV_PANEL_WIDTH + TV_PLAYER_HORIZONTAL_PAD else TV_PANEL_WIDTH)
                                        .tvPlayerLayerHeight(layerPillsRowTopPx, layerSettledPillsRowTopPx)
                                        .focusRequester(layers.replyFocus)
                                        .onFocusChanged { if (it.hasFocus) overlay.focusRegion = TvPlayerFocusRegion.LAYER },
                                )
                            }
                        }
                    }

                    // 胶囊按钮行 (+ 弹幕发送展开框).
                    //
                    // 拖拽预览中按成隐形: 缩略图浮窗就浮在圆点上方, 正好压在这一行上,
                    // 两层叠着看不清. 只按 alpha 不移出组合 —— 节点还在, 上键的落点请求器
                    // 保持附着, 而按上键会让焦点离开进度条, 预览随即提交, 这一行同帧就回来了.
                    // 状态读在 graphicsLayer 的 lambda 里, 圆点每走一步只失效图层不重组整层
                    TraceSection("Izuko:Controls/PillsRow") {
                        TvPlayerPillsRow(
                            overlay = overlay,
                            danmakuEditorState = danmakuEditorState,
                            vm = vm,
                            episodeId = page.episodePresentation.episodeId,
                            danmakuLoading = page.danmakuStatistics.isLoading(),
                            danmakuLoadFailed = page.danmakuStatistics.isLoadFailed(),
                            // 只剩 OP/ED 提示按钮托着本层时整层是透明的, 胶囊看不见, 不呼吸
                            loadingPulseEnabled = chromeVisible,
                            items = pillItems,
                            chromeItemModifier = chromeItemModifier,
                            commentSortMenu = commentSortMenu,
                            onEditChromeItem = onEditChromeItem,
                            pillFocusRequesters = pillFocusRequesters,
                            onEnterGallery = { layers.enterTop(true) },
                            trailing = pillsRowTrailing,
                            // 胶囊本体跟着控制层淡出, 末尾那颗提示按钮不跟 (它有自己的显示时长)
                            pillsModifier = chrome,
                            modifier = Modifier
                                .padding(bottom = TV_PLAYER_PROGRESS_ROW_GAP)
                                // 放在 padding 之后: 量的是胶囊本体的上缘 (可见元素边界), 不含那段间距.
                                // 这是面板的下锚点 (面板在同一 Column 里紧贴本行之上)
                                .onGloballyPositioned { pillsRowTopPx.floatValue = it.boundsInWindow().top }
                                .graphicsLayer { alpha = if (progressSliderState.isPreviewing) 0f else 1f },
                        )
                    }

                    // 进度条行.
                    // 控制层不可见时**不能从组合里摘掉**, 只淡到透明: 它撑着胶囊行到屏幕底缘的距离,
                    // 摘掉的话那颗提示按钮会当场往下掉一截 (下面的图标行同理)
                    TraceSection("Izuko:Controls/ProgressRow") {
                        TvPlayerProgressRow(
                            live = chromeVisible,
                            focusable = { !dormantState.value },
                            vm = vm,
                            progressSliderState = progressSliderState,
                            framePreview = framePreview,
                            overlay = overlay,
                            // 图标行暂隐期间不能指向它 (节点已移出组合, 未附着的请求器会抛)
                            downFocus = bottomRowFirstFocus.takeIf { showBelowProgress },
                            // 胶囊被用户整行藏掉时没有落点: 传 null (指向未附着的请求器会抛)
                            upFocus = pillOrder.firstOrNull()?.let { pillFocusRequesters.getValue(it) },
                            modifier = chrome
                                .tvFocusAnchor(playerFocus, TvPlayerFocusTarget.PROGRESS)
                                .onGloballyPositioned { progressRowBottomPx.floatValue = it.boundsInWindow().bottom },
                        )
                    }

                    // 图标行 (原顶栏按钮并入; 再往下 = 选集条, 由根路由处理).
                    // 拖拽预览中同样按成隐形 (同上: 那会儿唯一该看的是圆点和缩略图)
                    // 收起时不移出组合, 只把高度收到 0 (同列上的展开 / 收起动画, 见 belowProgressReveal)、焦点进不去: 焦点在胶囊与进度条之间
                    // 来回时每回到进度条都要把这一行从头组合、挂节点、排版一遍, 那一帧六七十毫秒 (Shield 实测), 按下键看着一顿
                    if (bottomRowHasFocusable) {
                        val belowProgressReveal = remember { Animatable(if (showBelowProgress) 1f else 0f) }
                        LaunchedEffect(showBelowProgress) {
                            belowProgressReveal.animateTo(if (showBelowProgress) 1f else 0f, TV_PLAYER_BELOW_PROGRESS_SPRING)
                        }
                        val belowProgressShown by rememberUpdatedState(showBelowProgress)
                        Column(
                            Modifier
                                .clipToBounds()
                                // 在排版阶段读进度: 动画每帧只重排, 不重组
                                .layout { measurable, constraints ->
                                    val placeable = measurable.measure(constraints)
                                    val height = (placeable.height * belowProgressReveal.value).roundToInt()
                                    layout(placeable.width, height) { placeable.place(0, 0) }
                                }
                                .focusProperties { onEnter = { if (!belowProgressShown) cancelFocusChange() } }
                                .focusGroup()
                                .then(
                                    chrome.graphicsLayer {
                                        alpha = if (progressSliderState.isPreviewing) 0f else 1f
                                    },
                                ),
                        ) {
                            Spacer(Modifier.height(TV_PLAYER_PROGRESS_ROW_GAP))
                            TraceSection("Izuko:Controls/BottomRow") {
                                TvPlayerBottomRow(
                                    overlay = overlay,
                                    vm = vm,
                                    page = page,
                                    sheetsController = sheetsController,
                                    items = bottomRowItems,
                                    chromeItemModifier = chromeItemModifier,
                                    firstButtonFocus = bottomRowFirstFocus,
                                    upFocus = playerFocus.requesterOf(TvPlayerFocusTarget.PROGRESS),
                                    modifier = Modifier.tvFocusAnchor(
                                        playerFocus,
                                        TvPlayerFocusTarget.BOTTOM_ROW,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            // 选集条: 仅展开态渲染 (无 peek), 图标行按下键唤出, 与控制行同位淡切
            TraceSection("Izuko:Controls/EpisodeStrip") {
                TvPlayerEpisodeStrip(
                    vm = vm,
                    overlay = overlay,
                    upNext = upNext,
                    rowFocusModifier = Modifier.tvFocusAnchor(
                        playerFocus,
                        TvPlayerFocusTarget.EPISODE_STRIP,
                    ),
                    // 同 TvPlayerPanelHost: 卡片行要整层合成
                    modifier = chromeLayered.align(Alignment.BottomStart).fillMaxWidth()
                        // 展开时底部字幕挪到它上面
                        .onGloballyPositioned { overlay.episodeStripTopPx.floatValue = it.boundsInWindow().top },
                )
            }
            TvEpisodeStripLoadingHint(
                overlay,
                chrome.align(Alignment.BottomStart)
                    .padding(horizontal = TV_PLAYER_HORIZONTAL_PAD, vertical = TV_EPISODE_STRIP_LOADING_HINT_BOTTOM),
            )
            // 评论里长按放大的图: 铺满整屏画在最上面 (评论详情那一栏只有四百多 dp 宽). 按键在评论那一层 (tvImageZoomKeys)
            TvZoomedImageOverlay(overlay.commentImageZoom)
        }
    }
}

/**
 * 图标行按了下键、选集条还在加载 (长番要一两秒): 在选集条的位置先说一声. 意图已经记下, 就绪后照样自动展开
 * (见 [TvPlayerOverlayState.expandStripWhenReady]), 但这一两秒里画面没有任何变化的话, 用户会以为没按到而重复按.
 * 状态在本组件里读, 不连带控制层重组.
 */
@Composable
private fun TvEpisodeStripLoadingHint(overlay: TvPlayerOverlayState, modifier: Modifier = Modifier) {
    if (!overlay.expandStripWhenReady || overlay.episodeStrip != TvEpisodeStripState.LOADING) return
    Text(
        stringResource(Lang.subject_episode_strip_loading),
        modifier,
        color = Color.White.copy(alpha = 0.8f),
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** 选集加载提示离屏幕底边的距离 (大致是选集条卡片行所在的高度). */
private val TV_EPISODE_STRIP_LOADING_HINT_BOTTOM = 40.dp

/**
 * 顶部信息: 左上大标题 + 集号副标题 + 数据源 (Prime 风格), 右上系统时钟. [titleHidden] (浮出面板开着) 时左上角那一块淡出,
 * 把位置让给往上长的面板; 时钟在另一侧, 不让.
 */
@Composable
private fun TvPlayerTopInfo(
    page: EpisodePageState,
    /** 当前集的 TMDB 集名 (非中文界面, 见 [rememberTvPlayerTmdbEpisodeName]); null 时按「显示原名」取 Bangumi 的. */
    tmdbEpisodeName: String?,
    modifier: Modifier = Modifier,
    titleHidden: () -> Boolean = { false },
) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        val episode = page.episodePresentation
        val subject = page.subjectPresentation
        val titleAlpha by animateFloatAsState(if (titleHidden()) 0f else 1f, tween(TV_PLAYER_TITLE_FADE_MILLIS), label = "playerTitle")
        Column(
            Modifier
                .weight(1f)
                .graphicsLayer { alpha = titleAlpha }
                .placeholder(episode.isPlaceholder || subject.isPlaceholder),
        ) {
            // 作品名: 有标题 logo 时是 logo
            TvPlayerTitle(subject)
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(Lang.playback_history_episode_label, episode.ep) + "  " +
                    (tmdbEpisodeName ?: if (tvUseOriginalTitle()) episode.originalTitle else episode.title),
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 当前数据源 (纯展示, 不进焦点树): 只为看清正在用哪个源, 换源入口仍是
            // 图标行的"选择数据源". 未选出结果时 (自动选择中/需手动) 整行不显示
            val summary = page.mediaSelectorSummary
            if (summary is MediaSelectorSummary.Selected) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (summary.source.sourceIconUrl.isNotEmpty()) {
                        SourceIcon(
                            iconUrl = summary.source.sourceIconUrl,
                            sourceName = summary.source.sourceName,
                            Modifier.size(TV_PLAYER_SOURCE_ICON_SIZE),
                        )
                    }
                    Text(
                        sourceNameWithTranscoded(summary.source.sourceName, isTranscodedPlayback(summary.mediaId)),
                        color = Color.White.copy(alpha = 0.6f),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // 数据源后面跟上**这条资源自己的标题** (mediaTitle = media.originalTitle).
                    //
                    // 为什么值得占这行地方: web 源是"搜出什么就信什么"的 —— 站点搜不到本番时会返回
                    // 泛列表, 里面任何一条带「第01集」的都能过集号校验, 于是自动选源可能播的是**完全
                    // 无关的作品** (2026-08-25 实测: 找 BanG Dream 播出了《能帮我弄干净吗？》).
                    // 在那之前界面上没有任何线索, 用户只会觉得"这番怎么不对". 标题一摆出来就露馅.
                    //
                    // 非精确匹配时用暖色: 这类才是需要多看一眼的, 精确匹配照旧不抢眼.
                    Text(
                        "·",
                        color = Color.White.copy(alpha = 0.35f),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        summary.mediaTitle,
                        color = if (summary.isPerfectMatch) {
                            Color.White.copy(alpha = 0.6f)
                        } else {
                            TV_PLAYER_INEXACT_MATCH_COLOR
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // 选中的这条**带着排除原因**时把原因也写出来: 自动选择的快速通道与用户手选都能
                    // 越过排除表, 而"条目名不匹配"意味着这根本不是当前这部番 —— 只把标题摆出来还要求
                    // 用户自己去比对, 直接说破更省事.
                    summary.exclusionReason?.let { reason ->
                        Text(
                            when (reason) {
                                MediaExclusionReason.SubjectNameMismatch -> "条目名不匹配"
                                MediaExclusionReason.FromSeriesSeason -> "其他季度"
                                MediaExclusionReason.PublishedBeforeAiring -> "早于本集开播"
                                else -> "已被过滤"
                            },
                            color = TV_PLAYER_INEXACT_MATCH_COLOR,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            modifier = Modifier
                                .background(
                                    TV_PLAYER_INEXACT_MATCH_COLOR.copy(alpha = 0.16f),
                                    MaterialTheme.shapes.small,
                                )
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.size(24.dp))
        SystemTime()
    }
}

/**
 * 胶囊行此刻实际摆着的条目 (按用户版式排序、去掉隐藏的). 五颗胶囊都无条件在场, 不像图标行那样
 * 还有运行时筛选.
 */
@Composable
private fun rememberTvPillItems(layout: TvPlayerChromeLayout): List<TvPlayerChromeItem> =
    remember(layout) { layout.visibleItemsOf(TvPlayerChromeRow.PILLS) }

/** 胶囊条目 -> 它绑着的面板. */
private fun TvPlayerChromeItem.toPanel(): TvPlayerPanel? = when (this) {
    TvPlayerChromeItem.PILL_RECOMMENDATIONS -> TvPlayerPanel.RECOMMENDATIONS
    TvPlayerChromeItem.PILL_STAFF -> TvPlayerPanel.STAFF
    TvPlayerChromeItem.PILL_CHARACTERS -> TvPlayerPanel.CHARACTERS
    TvPlayerChromeItem.PILL_COMMENTS -> TvPlayerPanel.COMMENTS
    TvPlayerChromeItem.PILL_DANMAKU -> TvPlayerPanel.DANMAKU_LIST
    else -> null
}

/**
 * 胶囊按钮此刻的视觉顺序 (左→右): 面板条目上按左/右键路由到相邻胶囊 (见 [TvPlayerPanelHost]) 的依据.
 *
 * 原先是一个写死的常量, 用户能排版式之后必须现算 —— 顺序错了的表现是"面板里按右键跳到了别的面板",
 * 藏起来的胶囊更是连节点都没有, 请求器根本没附着.
 */
internal fun tvPillVisualOrder(items: List<TvPlayerChromeItem>): List<TvPlayerPanel> =
    items.mapNotNull { it.toPanel() }

/**
 * 胶囊按钮行: 默认是 相关推荐 / 制作人员 / 角色 / 评论 / 弹幕列表 (+ 弹幕发送展开框) + 靠右的 [trailing],
 * 顺序与显隐由用户排 (见 [TvPlayerChromeLayout]), 本组合只按 [items] 摆.
 *
 * [trailing] 不参与排列: 那是 OP/ED 提示按钮与片尾「接下来播放」卡片的坑位, 它们不是常驻控件,
 * 自有一套出现时机与焦点规则.
 */
@Composable
private fun TvPlayerPillsRow(
    overlay: TvPlayerOverlayState,
    danmakuEditorState: DanmakuEditorState,
    vm: EpisodeViewModel,
    /** 正在播的这一集: 评论胶囊拿它对 [TvPlayerOverlayState.commentsLoad]. */
    episodeId: Int,
    /** 这一集的弹幕正在加载: 弹幕胶囊呼吸. */
    danmakuLoading: Boolean,
    /** 这一集的弹幕没加载出来: 弹幕胶囊压暗. */
    danmakuLoadFailed: Boolean,
    /** 加载中的胶囊呼不呼吸: 胶囊真在屏上时才开. */
    loadingPulseEnabled: Boolean,
    /** 本行此刻要摆的胶囊, 已排好序 (见 [rememberTvPillItems]). */
    items: List<TvPlayerChromeItem>,
    /** 每颗胶囊的公共挂件 (焦点锚点 + 长按去改版式, 见 [tvPlayerChromeItem]). */
    chromeItemModifier: (TvPlayerChromeItem) -> Modifier,
    /** 评论胶囊的排序菜单开着 (那颗的长按打开, 见 [TvCommentSortMenu]). */
    commentSortMenu: MutableState<Boolean>,
    /** 去「自定义播放器按钮」, 排序菜单的末项用; null = 没有那一页. */
    onEditChromeItem: ((TvPlayerChromeItem) -> Unit)?,
    pillFocusRequesters: Map<TvPlayerPanel, FocusRequester>,
    /** 评论胶囊按下确定: 发表本集评论 (见 [openNewEpisodeComment]). */
    /** 相关推荐 / 角色 / 制作人员胶囊按下确定: 焦点进胶囊上方那张画廊的第一格 (画廊胶囊聚焦就显示, 见 TvPlayerDetailLayers). */
    onEnterGallery: () -> Unit,
    /** 行末靠右对齐的插槽 (OP/ED 提示按钮): 不受 [pillsModifier] 影响, 有自己的显示时长. */
    trailing: @Composable () -> Unit,
    /** 只作用于胶囊本体那一组 (控制层淡出), 不含 [trailing]. */
    pillsModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    // 正开着的是不是"发表评论"那个弹窗 (评论胶囊点出来的那个, 没有引用区): 关掉后焦点要还给
    // 那颗胶囊. 只在弹窗开合时变一次, 不是每帧都动的热状态
    val composingNewComment = overlay.replyingComment.let { it != null && it.quoted == null }
    // **底边对齐而不是居中**: trailing 里可能是比胶囊高的东西 (片尾「接下来播放」卡片).
    // 居中的话行一变高胶囊就往上挪, 而且卡片会往下探进胶囊与进度条之间那道间距里;
    // 底边对齐则胶囊纹丝不动、卡片一律向上长. 两边一样高时 (只有提示按钮) 与居中完全等价
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        // 胶囊本体单独成组占满剩余宽度, 把 trailing 顶到最右.
        // 焦点区域上报只挂这一组, 不含 trailing: 那颗按钮聚焦时不该把图标行收起
        // (hideBelowProgress 判的就是 PILLS) —— 提示一出现焦点就落过去, 控制层会当场塌一档
        Row(
            pillsModifier
                .weight(1f)
                .onFocusChanged { if (it.hasFocus) overlay.focusRegion = TvPlayerFocusRegion.PILLS },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (item in items) {
                when (item) {
                    TvPlayerChromeItem.PILL_RECOMMENDATIONS -> TvPlayerPill(
                        icon = { Icon(Icons.Rounded.VideoLibrary, null, Modifier.size(TV_PILL_ICON_SIZE)) },
                        label = stringResource(Lang.subject_episode_related_recommendations),
                        panel = TvPlayerPanel.RECOMMENDATIONS,
                        overlay = overlay,
                        focusRequester = pillFocusRequesters.getValue(TvPlayerPanel.RECOMMENDATIONS),
                        onClick = onEnterGallery,
                        modifier = chromeItemModifier(item),
                    )

                    TvPlayerChromeItem.PILL_STAFF -> TvPlayerPill(
                        icon = { Icon(Icons.Rounded.Groups, null, Modifier.size(TV_PILL_ICON_SIZE)) },
                        label = stringResource(Lang.subject_details_staff),
                        panel = TvPlayerPanel.STAFF,
                        overlay = overlay,
                        focusRequester = pillFocusRequesters.getValue(TvPlayerPanel.STAFF),
                        // 胶囊聚焦就在上方显示画廊; 按确定进第一格 (按上是落回离开时那格, 见 TvPlayerDetailLayers)
                        onClick = onEnterGallery,
                        modifier = chromeItemModifier(item),
                    )

                    TvPlayerChromeItem.PILL_CHARACTERS -> TvPlayerPill(
                        icon = { Icon(Icons.Rounded.Face, null, Modifier.size(TV_PILL_ICON_SIZE)) },
                        label = stringResource(Lang.subject_details_characters),
                        panel = TvPlayerPanel.CHARACTERS,
                        overlay = overlay,
                        focusRequester = pillFocusRequesters.getValue(TvPlayerPanel.CHARACTERS),
                        onClick = onEnterGallery,
                        modifier = chromeItemModifier(item),
                    )

                    // 外面套一层只为给长按的排序菜单当锚点 (菜单是弹层, 不占位)
                    TvPlayerChromeItem.PILL_COMMENTS -> Box {
                        TvPlayerPill(
                            icon = { Icon(Icons.AutoMirrored.Rounded.Comment, null, Modifier.size(TV_PILL_ICON_SIZE)) },
                            label = stringResource(Lang.episode_comments),
                            panel = TvPlayerPanel.COMMENTS,
                            overlay = overlay,
                            focusRequester = pillFocusRequesters.getValue(TvPlayerPanel.COMMENTS),
                            // 本颗胶囊的点击退回默认行为 (把焦点送进面板): 直连 bangumi 之后发不了吐槽
                            // —— 发表要过 Cloudflare Turnstile 验证码, 遥控器上做不了, 点开只会让人打完字
                            // 再收到一个错误. 验证码那条路做通了就把 onNewComment 接回来.
                            // 弹窗关掉后焦点还给本胶囊: 弹窗抢焦点时本节点还在场 (控制层与面板都留在下面),
                            // 但 Compose 不会自己还回来. 控制层已经收起时放弃 —— 那时焦点归属归根路由管
                            modifier = chromeItemModifier(item).restoreFocusAfter(
                                composingNewComment,
                                abandon = { overlay.layer != TvPlayerLayer.CONTROLS },
                            ),
                            // 本集评论加载中 / 加载失败 (进播放页就拉, 见 TvCommentsLoadTracker)
                            loadFailed = overlay.commentsLoad == TvCommentsLoad(episodeId, TvPanelLoadState.FAILED),
                            loading = loadingPulseEnabled &&
                                    overlay.commentsLoad == TvCommentsLoad(episodeId, TvPanelLoadState.LOADING),
                        )
                        TvCommentSortMenu(
                            expanded = commentSortMenu.value,
                            current = vm.videoScaffoldConfig.episodeCommentSort,
                            onSelect = vm::setEpisodeCommentSort,
                            onEditChrome = onEditChromeItem?.let { edit -> { edit(item) } },
                            onDismissRequest = { commentSortMenu.value = false },
                            onExpandedChanged = overlay::onPopupExpandedChanged,
                        )
                    }

                    // 「弹幕」一颗顶原来的两颗 (弹幕列表 + 发送弹幕): 聚焦浮出弹幕列表面板 (含源开关与
                    // 延迟), 点击展开输入框发弹幕 —— 与「评论」那颗完全同一个模式 (聚焦看, 点击发),
                    // 原来拆成两颗等于把同一件事的"看"和"发"摆成两个并列入口, 还多占一格横向导航
                    TvPlayerChromeItem.PILL_DANMAKU -> TvDanmakuSendEntry(
                        overlay = overlay,
                        danmakuEditorState = danmakuEditorState,
                        vm = vm,
                        panelFocusRequester = pillFocusRequesters.getValue(TvPlayerPanel.DANMAKU_LIST),
                        loadFailed = danmakuLoadFailed,
                        loading = loadingPulseEnabled && danmakuLoading,
                        modifier = chromeItemModifier(item),
                    )

                    else -> Unit // 图标行的条目走不到这里 (按 row 分流过)
                }
            }
        }
        // **不参与行高**: trailing 里的「接下来播放」卡片比胶囊高一大截, 让它撑高本行的话,
        // 紧贴本行上方的浮出面板会被整个顶上去 (真机可见). 报 0 高、向上溢出绘制之后, 本行的
        // 高度永远只由胶囊决定, 卡片则从行的下边缘往上长 —— 面板与胶囊一动不动.
        // 横向照旧参与测量 (卡片要占住右边那块地方); 父容器不裁剪, 溢出部分正常绘制.
        Box(Modifier.hangAboveBaseline()) { trailing() }
    }
}

/**
 * 报 0 高、内容向上溢出: 放在 [Alignment.Bottom] 对齐的 Row 里, 效果是"底边贴着行的下边缘,
 * 高度不计入行高".
 */
private fun Modifier.hangAboveBaseline() = layout { measurable, constraints ->
    val placeable = measurable.measure(
        constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
    )
    layout(placeable.width, 0) { placeable.place(0, -placeable.height) }
}

/**
 * "一起看"入口 (承担遥控器上没有的悬浮气泡的作用). 弹窗本体挂在应用根部, 这里只负责开与善后.
 *
 * 原先是胶囊行末尾那颗带文字的胶囊, 现已并入进度条下面的图标行, 与其余功能按钮同为圆钮.
 *
 * 用户可以在「自定义播放器按钮」里把它藏掉 (那时本组合整个不在, 焦点善后由父级做).
 */
@Composable
private fun TvWatchTogetherButton(
    overlay: TvPlayerOverlayState,
    modifier: Modifier = Modifier,
) {
    val dialogVisible by TvTogetherEntry.dialogVisible.collectAsState()
    // 弹窗是独立窗口, 根部那个唯一按键路由收不到它的按键 -> 五秒后控制层连同本按钮一起被自动隐藏吃掉.
    // 按下拉弹层同一套引用计数上报住
    DisposableEffect(dialogVisible) {
        if (dialogVisible) overlay.onPopupExpandedChanged(true)
        onDispose { if (dialogVisible) overlay.onPopupExpandedChanged(false) }
    }

    TvBottomRowIcon(
        icon = Icons.Rounded.SyncAlt,
        contentDescription = stringResource(Lang.watch_together_title),
        onClick = { TvTogetherEntry.open() },
        // 关掉后焦点还给本按钮: 弹窗是独立窗口, 关闭时主窗口未必把焦点还到原处, 不还的话控制层还在但方向键全失效.
        // 控制层已经收起时放弃: 那时焦点归属由根路由的解析器负责, 再抢就是打架
        modifier = modifier.restoreFocusAfter(
            dialogVisible,
            abandon = { overlay.layer != TvPlayerLayer.CONTROLS },
        ),
    )
}

/** 单个胶囊按钮: 聚焦白底黑字 (Prime 样式), 同时浮出对应面板. */
@Composable
private fun TvPlayerPill(
    icon: @Composable () -> Unit,
    label: String,
    panel: TvPlayerPanel,
    overlay: TvPlayerOverlayState,
    /** 面板最底项按下键经此回到本按钮 (空间搜索会落错按钮导致面板跳变). */
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    /** 默认是把焦点送进面板 (与上键一致); 另有动作的胶囊自己传 (见评论胶囊). */
    onClick: () -> Unit = { overlay.requestPanelFocus() },
    /** 面板内容没加载出来: 图标换成警示图标、文字压暗 (见 [TvPillFailedIcon]). */
    loadFailed: Boolean = false,
    /** 面板内容正在加载: 胶囊呼吸 (见 [TvPillShell] 的同名参数). */
    loading: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    // 焦点进了本胶囊的面板 / 上方的叠层 (见 TvPlayerDetailLayers): 描一圈边, 标出那是哪颗的. 只在自己翻转时重组 (焦点区域每走一步都在变)
    val selected by remember(overlay, panel) {
        derivedStateOf { overlay.activePanel == panel && overlay.focusRegion.isInsidePillContent }
    }
    TvPillShell(
        highlighted = focused,
        onClick = onClick,
        interactionSource = interactionSource,
        touchTwoStep = true,
        border = if (selected && !focused) BorderStroke(TV_PILL_SELECTED_BORDER, Color.White.copy(alpha = 0.85f)) else null,
        dimmed = loadFailed,
        loading = loading,
        modifier = modifier
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) overlay.activePanel = panel }
            // 胶囊上方的画廊第一次按上进来时落在横向离胶囊最近的那一列
            .onGloballyPositioned { overlay.detailLayers.pillCenterX[panel] = it.boundsInWindow().center.x },
    ) {
        if (loadFailed) TvPillFailedIcon(highlighted = focused) else icon()
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/**
 * OP/ED 提示按钮 (Infuse / Prime Video 的 Skip Intro 同一位置与形态). 两副面孔:
 *
 * - `tip.canCancel` = true: 自动跳过正在倒计时, 按钮是"取消跳过 OP/ED";
 * - false: 人已经在 OP/ED 里 (刚按过取消, 或从别处 seek 进来), 按钮是"跳过 OP/ED", 按下直接
 *   跳到本段结尾. 于是整段 OP/ED 期间屏幕上始终有一颗可按的按钮.
 *
 * 文案里的 OP/ED 是**分开写**的 (`tip.kind`), 不含糊成"OP/ED": 哪一段由它在时间轴上的位置定
 * (见 PlayerSkipOpEdState), 既然判得出来就说清楚.
 *
 * 取代原来左下角那张 M3 浅色卡片 toast: 它按 `bottom = 140dp` 摆在左下, 正好压在胶囊按钮行上,
 * 且浅底深字与整个播放器的黑白控件完全不是一套.
 *
 * 它**就是胶囊行的最后一颗**, 与"相关推荐"那些按钮同排, 位置由布局直接给出 —— 那一行会上下动
 * (焦点落胶囊时图标行收起, 进度条连胶囊行一起下移, 还是逐帧动画), 作为行内一员天然跟得上.
 * 那条线的右半边永远是空的, 挡不到内容.
 *
 * 特殊之处只有两条: **显示时长自成一套** (由 PlayerSkipOpEdState 决定, 与改版前的 toast 一致),
 * 以及**出现时主动要焦点**. 控制层该 5 秒自动隐藏还是自动隐藏 —— 那时整行连同进度条淡到透明,
 * 但**布局照旧留在场上** (见 [TvPlayerControlsOverlay] 的 `chromeVisible`), 于是屏幕上只剩这颗
 * 按钮, 位置纹丝不动.
 *
 * 配色与胶囊完全一致 (未聚焦白 0.14, 聚焦白底黑字): 它就该看着像那一行的一员. 试过用面板条目
 * 那套黑玻璃让它更抓眼, 但控制层淡出后屏上只剩它一颗, 已经足够显眼, 反倒是两套底色摆在同一行
 * 上更扎眼.
 */
@Composable
internal fun TvSkipOpEdTipButton(
    tip: SkipOpEdTip,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    TvPillShell(
        highlighted = focused,
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier,
    ) {
        Icon(
            if (tip.canCancel) Icons.Rounded.Close else Icons.Rounded.FastForward,
            null,
            Modifier.size(TV_PILL_ICON_SIZE),
        )
        Text(
            // 说清楚是 OP 还是 ED (按章节在时间轴上的位置判, 见 PlayerSkipOpEdState).
            // "OP"/"ED" 是原文照抄的行话, 各语言一样, 不进资源
            stringResource(
                if (tip.canCancel) {
                    Lang.video_player_tv_cancel_skip_segment
                } else {
                    Lang.video_player_tv_skip_segment
                },
                when (tip.kind) {
                    SkipOpEdKind.OP -> "OP"
                    SkipOpEdKind.ED -> "ED"
                },
            ),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
    }
}

/**
 * 遥控器形态下可调的倍速范围: 固定用播放器支持的全范围 (0.25x–4x), 见 [PlaybackSpeedControllerState] 处的注释.
 *
 * 直接开到硬上限而不是默认的 0.5x–2.5x: 既然"倍速范围"这条设置在遥控器上已经去掉了, 就别再替用户
 * 收窄. 代价是能选到 3 倍以上 —— 那时弹幕会跳 (上游 #1524, 长按倍速默认 2.5 就是为此), 低端盒子的
 * 解码与音频变速也会吃力, 但这是用户自己选的档位.
 *
 * internal: 手机控制台的倍速条也要用这一个 (见 `RemotePlayerHandle`) —— 它以前读 `vm.playbackSpeedRange`,
 * 那是配置里的 min/max, 而这条设置在遥控器形态下整条被隐藏, 于是永远是出厂的 0.5x–2.5x, 表现为
 * 手机上调不到电视能调的档位, 发过去也会被夹回 2.5x.
 */
internal val TV_PLAYBACK_SPEED_RANGE =
    VideoScaffoldConfig.MIN_SUPPORTED_PLAYBACK_SPEED..VideoScaffoldConfig.MAX_SUPPORTED_PLAYBACK_SPEED

// ---- 控件尺寸 (Prime 密度: 初版的 80%) ----
// 胶囊那几个尺寸在 TvPillShell (ui/foundation/tv/TvPill.kt) 里, 与外壳放在一起
internal val TV_ICON_BUTTON_SIZE = 38.dp
internal val TV_ICON_SIZE = 20.dp

/** 图形几乎占满视口的图标 (如 Replay) 的补偿尺寸: 与留白多的图标视觉等大. */
internal val TV_ICON_SIZE_VISUAL_COMPENSATED = 18.dp

/**
 * 进度条行: 左当前时间 + 中间进度条 + 右总时长; 整行是一个焦点节点 (左右键由根路由处理),
 * 示焦即进度圆点本身 —— 未聚焦时圆点隐藏, 聚焦时出现 (无光环, 不给整行加底色).
 *
 * 拖拽预览态 (根路由的 scrubStep) 下圆点脱离播放位置, 上方浮出预览画面 + 目标时间 (见 [TvProgressTrack]).
 */
@Composable
internal fun TvPlayerProgressRow(
    vm: EpisodeViewModel,
    progressSliderState: PlayerProgressSliderState,
    framePreview: MediaProgressFramePreviewState?,
    overlay: TvPlayerOverlayState,
    /** 下键的显式落点 (图标行最左按钮): 整行全宽, 交给空间搜索会落到行中间的按钮. */
    downFocus: FocusRequester?,
    /**
     * 上键的显式落点 (胶囊行最左那颗): 同 [downFocus], 空间搜索会落到行中间的胶囊上.
     * null = 胶囊被用户整行藏掉了, 上键没有落点.
     */
    upFocus: FocusRequester?,
    /**
     * 本行此刻看得见吗. false = 控制层已淡到透明, 本行只是**为了撑住胶囊行到屏幕底缘的距离**
     * 而留在布局里 (摘掉的话那颗 OP/ED 提示按钮会当场往下掉一截, 见调用处).
     *
     * 这时切断两条热订阅: 播放位置与缓存进度. 手动档下这个窗口是整段 OP/ED (80~95 秒),
     * 期间每次位置刷新都会重组一遍整行 —— 而一个像素都看不见.
     */
    live: Boolean,
    /** 此刻能不能聚焦: 控制层休眠 (收起淡完、仍留在组合里) 时不能. 读在焦点属性里, 翻转不重组本行. */
    focusable: () -> Boolean,
    modifier: Modifier = Modifier,
    /** 触屏上点进度条两端的时间 (见 TabletJumpToTimeDialog); null = 点了没反应. */
    onTimeClick: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    // 触屏设备 (平板装了 TV 包) 才接指针拖动, 见 [tvProgressTouchSeek]; 电视上为 null, 行的修饰符链与布局原样
    val touchInput = LocalTvTouchInputEnabled.current
    val touchGeometry = if (touchInput) remember { TvProgressTrackGeometry() } else null
    val touchSeek = if (touchGeometry == null) {
        Modifier
    } else {
        val player = vm.player
        val isPlaying = remember(player) { { player.state.value.playWhenReady } }
        // 拖动时暂不暂停与遥控器同一个设置 (见 TvScrubPlayback); 松手后恢复按下前的状态由 tvProgressTouchSeek 自己做
        val pause = remember(vm, player) { { if (vm.videoScaffoldConfig.pauseVideoOnScrub) player.pause() } }
        val play = remember(player) { { player.play() } }
        // 控制层正在淡出时按上来的: 先把它叫回来. 不然淡完连同这一行被摘掉, 系统补的抬起让这一下按在落点上提交, 之后的拖动全丢
        val onInteraction = remember(overlay) {
            { if (overlay.layer == TvPlayerLayer.CONTROLS) overlay.markInteraction() else overlay.showControls(focusProgress = false) }
        }
        Modifier
            .onPlaced { touchGeometry.row = it }
            .tvProgressTouchSeek(touchGeometry, progressSliderState, isPlaying, pause, play, onInteraction, onTimeClick)
            .padding(vertical = TV_PROGRESS_TOUCH_PAD_V)
    }
    Row(
        modifier
            .fillMaxWidth()
            .focusProperties {
                canFocus = focusable()
                if (downFocus != null) down = downFocus
                if (upFocus != null) up = upFocus
            }
            .onFocusChanged { if (it.isFocused) overlay.focusRegion = TvPlayerFocusRegion.PROGRESS }
            .focusable(interactionSource = interactionSource)
            .then(touchSeek),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 拖拽预览中这里仍是**播放位置** (Prime 实测): 目标时间由圆点上方的浮窗给出,
        // 两处都显示目标就没人告诉用户"原来播到哪儿了", 返回取消后也失去了参照
        TvPlayerTimeText(live) { renderTvPlayerTime(progressSliderState.currentPositionMillis) }
        Box(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
                .then(if (touchGeometry != null) Modifier.onPlaced { touchGeometry.track = it } else Modifier),
        ) {
            // 只是显示; 快进退走遥控器左右键 (根路由), 触屏拖动由行上的 tvProgressTouchSeek 接
            TvProgressTrack(
                state = progressSliderState,
                // 不可见时不订阅: 缓存进度在下载期间刷得很勤
                cacheProgress = vm.cacheProgressInfoFlow.takeIf { live },
                colors = MediaProgressSliderDefaults.colors(
                    trackProgressColor = Color.White,
                    thumbColor = Color.White,
                    trackBackgroundColor = Color.White.copy(alpha = 0.3f),
                ),
                // 圆点即示焦: 未聚焦隐藏, 聚焦出现. 触屏设备上常显 —— 那是"这里能拖"的提示
                thumbVisible = focused || touchInput,
                live = live,
                framePreview = framePreview,
            )
        }
        // 右边平时是「-剩余」(同 tvOS 系统播放器); 拖拽预览中换成总长: 目标时间在圆点上方的浮窗里, 拖的时候要的是「一共多长」这个参照.
        // 宽度按「-总长」占住: 两种之间换、剩余的位数变少时进度条都不挪 (圆点与浮窗跟着挪会晃)
        TvPlayerTimeText(live, widthOf = { "-" + renderTvPlayerTime(progressSliderState.totalDurationMillis) }) {
            tvPlayerTrailingTime(
                positionMillis = progressSliderState.currentPositionMillis,
                totalMillis = progressSliderState.totalDurationMillis,
                previewing = progressSliderState.isPreviewing,
            )
        }
    }
}

/** 进度条右边的时间: 平时「-剩余」, 拖拽预览中是总长; 总长还不知道 (0) 时照写 00:00, 不带负号. */
internal fun tvPlayerTrailingTime(positionMillis: Long, totalMillis: Long, previewing: Boolean): String =
    if (previewing || totalMillis <= 0) renderTvPlayerTime(totalMillis) else "-" + renderTvPlayerTime(totalMillis - positionMillis)

/**
 * 进度条行两端的时间文字.
 *
 * 单独一个 composable 而不是就地 [Text]: 播放位置每刷新一次只重组这一个文字节点, 不带走整行 ——
 * 同一行里还挂着进度条与拖拽预览浮窗. [millis] 收 lambda 是同一个理由, 别在调用处的 body 里读.
 *
 * [live] 为假时**冻住最后一次的值, 不能归零**: 控制层是淡出的 (alpha 走完 200ms 才到 0), 而
 * `live` 在层级一变就翻假 —— 归零的话这一行还在屏上时时间就"啪"地跳成 00:00, 表现为"按返回
 * 收起控制层的瞬间左边的时间变成 00:00" (2026-09-07 用户报). 冻住之后淡出途中显示的仍是离开
 * 那一刻的时间, 而不订阅热状态这条好处照旧.
 *
 * [widthOf] 非空时按它的宽占位、文字靠右 (见进度条右边那个).
 */
@Composable
private fun TvPlayerTimeText(live: Boolean, widthOf: (() -> String)? = null, text: () -> String) {
    var frozen by remember { mutableStateOf(renderTvPlayerTime(0)) }
    val shown = if (live) text() else frozen
    if (live) {
        // 记账放 SideEffect: 组合期间写快照状态会让本次组合自己失效
        SideEffect { frozen = shown }
    }
    val style = MaterialTheme.typography.labelLarge
    if (widthOf == null) {
        Text(shown, color = Color.White, style = style)
    } else {
        Box(contentAlignment = Alignment.CenterEnd) {
            Text(widthOf(), color = Color.Transparent, style = style)
            Text(shown, color = Color.White, style = style)
        }
    }
}

internal fun renderTvPlayerTime(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    val mm = minutes.toString().padStart(2, '0')
    val ss = seconds.toString().padStart(2, '0')
    return if (hours > 0) "$hours:$mm:$ss" else "$mm:$ss"
}

/**
 * 图标行此刻**实际在场**的条目: 用户排的版式 (顺序 + 显隐, 见 [TvPlayerChromeLayout]) 再过一道
 * 运行时筛选 (没有下一集 / 片源没有字幕轨或音轨 / 一起看被关掉), 最后收拾掉落单的分组竖线.
 *
 * 为什么要在控制层里先算一遍, 而不是让行自己边画边判: 「进度条按下键落到哪一颗」与
 * 「整行空了就别摆出来」这两件事, 都得在行组合之前知道答案.
 */
@Composable
private fun rememberTvBottomRowItems(
    vm: EpisodeViewModel,
    layout: TvPlayerChromeLayout,
): List<TvPlayerChromeItem> {
    val touchInput = LocalTvTouchInputEnabled.current
    val hasNextEpisode = vm.episodeSelectorState.hasNextEpisode
    val hasSubtitleTracks = vm.player.subtitleTracks != null
    val hasAudioTracks = vm.player.audioTracks != null
    val hasSpeed = vm.player.features[PlaybackSpeed] != null
    val hasAspectRatio = vm.player.features[VideoAspectRatio] != null
    return remember(
        layout, touchInput, hasNextEpisode, hasSubtitleTracks, hasAudioTracks, hasSpeed, hasAspectRatio,
    ) {
        tvBottomRowItemsOf(layout, touchInput, hasNextEpisode, hasSubtitleTracks, hasAudioTracks, hasSpeed, hasAspectRatio)
    }
}

/** [rememberTvBottomRowItems] 的算法本体: 版式里显示的那几颗, 过一道运行时筛选, 再收拾落单的分组竖线. */
private fun tvBottomRowItemsOf(
    layout: TvPlayerChromeLayout,
    touchInput: Boolean,
    hasNextEpisode: Boolean,
    hasSubtitleTracks: Boolean,
    hasAudioTracks: Boolean,
    hasSpeed: Boolean,
    hasAspectRatio: Boolean,
): List<TvPlayerChromeItem> = TvPlayerChromeLayout.tidySeparators(
    layout.visibleItemsOf(TvPlayerChromeRow.BOTTOM).filter { item ->
        when (item) {
            TvPlayerChromeItem.NEXT_EPISODE -> hasNextEpisode
            // 触屏 (平板装了 TV 包) 专有的几颗, 电视上连编辑页都不列 (数据源 / 下载在遥控器上走纯视频态的上键)
            TvPlayerChromeItem.TOUCH_EPISODE_STRIP, TvPlayerChromeItem.TOUCH_DETAILS, TvPlayerChromeItem.MEDIA_SOURCE,
            TvPlayerChromeItem.CACHE,
                -> touchInput
            TvPlayerChromeItem.SUBTITLE_TRACK -> hasSubtitleTracks
            TvPlayerChromeItem.AUDIO_TRACK -> hasAudioTracks
            TvPlayerChromeItem.PLAYBACK_SPEED -> hasSpeed
            TvPlayerChromeItem.ASPECT_RATIO -> hasAspectRatio
            else -> true
        }
    },
)

/** 按 [layout] 摆出来的控制层上此刻有没有 [item] (两行各自的筛选, 与控制层实际摆的一致). */
internal fun EpisodeViewModel.tvChromeItemShown(
    layout: TvPlayerChromeLayout,
    item: TvPlayerChromeItem,
    touchInput: Boolean,
): Boolean = when (item.row) {
    TvPlayerChromeRow.PILLS -> item in layout.visibleItemsOf(TvPlayerChromeRow.PILLS)
    TvPlayerChromeRow.BOTTOM -> item in tvBottomRowItemsOf(
        layout,
        touchInput,
        hasNextEpisode = episodeSelectorState.hasNextEpisode,
        hasSubtitleTracks = player.subtitleTracks != null,
        hasAudioTracks = player.audioTracks != null,
        hasSpeed = player.features[PlaybackSpeed] != null,
        hasAspectRatio = player.features[VideoAspectRatio] != null,
    )
}

/**
 * [item] 没被隐藏时, 控制层上是不是**总会**有它这一颗能按 (能长按回到「自定义播放器按钮」): 竖线与留白不能聚焦,
 * 看运行时条件的 (下一集 / 字幕轨 / 音轨 / 倍速 / 画面比例) 不一定在场, 触屏专有与退役的在电视上不画 —— 与 [tvBottomRowItemsOf] 的筛选对应.
 */
internal fun tvChromeItemAlwaysShown(item: TvPlayerChromeItem): Boolean =
    !item.isSeparator && !item.isConditional && !item.isTouchOnly && !item.isRetired

/** 控制层上 [item] 那一颗的焦点锚点 (见 [tvPlayerChromeItem]). */
internal data class TvPlayerChromeFocusKey(val item: TvPlayerChromeItem) : TvFocusKey

/**
 * 控制层上一颗按钮的两样公共挂件: 焦点锚点 ([TvPlayerChromeFocusKey], 从「自定义播放器按钮」回来时焦点落回这一颗),
 * 与长按确认键 ([onLongPress]: 去那一页; 评论胶囊是开排序菜单). 短按不经这里, 照旧是按钮自己的点击 (见 [tvLongPressKeyOverClick]) ——
 * 三颗文字下拉的点击藏在共享组件里, 外面没法替它派发. 去那一页时控制层随即收起, 按钮留着的按下态跟着它一起离开组合.
 *
 * 挂在按钮本身或它的外壳上都行 (锚点送焦会落到里面第一个焦点目标上, 长按判的是焦点所在的子树).
 */
private fun Modifier.tvPlayerChromeItem(
    item: TvPlayerChromeItem,
    focus: TvFocusScope,
    onLongPress: ((TvPlayerChromeItem) -> Unit)?,
    longPressEnabled: () -> Boolean,
): Modifier = tvFocusAnchor(focus, TvPlayerChromeFocusKey(item))
    .then(
        if (onLongPress == null) Modifier
        else Modifier.tvLongPressKeyOverClick(onLongPress = { onLongPress(item) }, enabled = longPressEnabled),
    )

/**
 * 图标行: 默认是 播放组 (从头开始/下一集/跳OP) | 数据源 | 弹幕组 (开关/设置) ... 右侧文字选项组与低频组,
 * 但**顺序与显隐由用户排** (在这一行上长按任意一颗, 见 [TvPlayerChromeLayout]),
 * 本组合只按 [items] 摆.
 *
 * 再往下键 = 详情页 (根路由). 播放/暂停走遥控器确认键, 不再放按钮 (Prime 布局);
 * 选集走详情页覆盖层. 内容统一纯白高对比 (默认主题色在视频上看不清).
 */
@Composable
private fun TvPlayerBottomRow(
    overlay: TvPlayerOverlayState,
    vm: EpisodeViewModel,
    page: EpisodePageState,
    sheetsController: VideoSideSheetsController<EpisodeVideoSideSheetPage>,
    /** 本行此刻要摆的条目, 已排好序并筛过 (见 [rememberTvBottomRowItems]). */
    items: List<TvPlayerChromeItem>,
    /** 每颗按钮的公共挂件 (焦点锚点 + 长按去改版式, 见 [tvPlayerChromeItem]). */
    chromeItemModifier: (TvPlayerChromeItem) -> Modifier,
    /** 行内第一颗**可聚焦**条目的请求器: 进度条按下键的固定落点 (分组竖线不能当落点). */
    firstButtonFocus: FocusRequester,
    /** 行内所有按钮按上键的显式落点 (进度条行): 空间搜索会越过细进度条落到胶囊按钮上. */
    upFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val navigator = LocalNavigator.current
    val scope = rememberCoroutineScope()
    // 进度条按下键的落点 = 第一颗**可聚焦**的条目: 用户可以把分组竖线排到行首 (tidySeparators
    // 只清掉落单的那种), 把请求器挂到不可聚焦的节点上, 下键会当场蒸发
    val firstFocusable = items.firstOrNull { !it.isSeparator }
    CompositionLocalProvider(
        LocalContentColor provides Color.White,
        LocalTextStyle provides MaterialTheme.typography.labelMedium,
    ) {
        Row(
            modifier
                .onFocusChanged { if (it.hasFocus) overlay.focusRegion = TvPlayerFocusRegion.BOTTOM_ROW }
                .focusRestorer()
                .focusGroup()
                // 行内全部按钮的上键落点. 必须挂在 focusGroup 之后 (内侧):
                // 子节点向上收集焦点属性时遇到第一个焦点目标 (组节点) 即停,
                // 挂在组外侧只会作用于组自身, 按钮读不到
                .focusProperties { up = upFocus },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (item in items) {
                // 进度条按下键的落点只挂在第一颗可聚焦的条目上; 分组竖线与弹性留白不用这个 modifier
                val itemModifier = if (item === firstFocusable) {
                    Modifier.focusRequester(firstButtonFocus).then(chromeItemModifier(item))
                } else {
                    chromeItemModifier(item)
                }
                when (item) {
                    // 从头开始 (Prime 同款). Replay 的图形几乎占满 24dp 视口 (环形箭头画到边),
                    // 而 SkipNext 等图形留白多, 同尺寸下视觉显大 —— 缩一档做视觉等大
                    TvPlayerChromeItem.RESTART -> TvBottomRowIcon(
                        icon = Icons.Rounded.Replay,
                        contentDescription = stringResource(Lang.video_player_tv_restart),
                        onClick = { vm.player.seekTo(0) },
                        modifier = itemModifier,
                        iconSize = TV_ICON_SIZE_VISUAL_COMPENSATED,
                    )

                    TvPlayerChromeItem.NEXT_EPISODE -> TvBottomRowIcon(
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(Lang.video_player_next_episode),
                        onClick = { vm.episodeSelectorState.selectNext() },
                        modifier = itemModifier,
                    )

                    // 跳过 OP/ED (快进配置的时长)
                    TvPlayerChromeItem.SKIP_OP_ED -> TvSkipOpEdButton(vm, itemModifier)

                    // 触屏 (平板装了 TV 包): 选集条与内嵌详情层在遥控器上是"图标行再按下键"进去的,
                    // 触屏没有下键, 这两颗只在触屏设备上出现, 语义与根路由里下键那两档相同
                    TvPlayerChromeItem.TOUCH_EPISODE_STRIP -> TvBottomRowIcon(
                        icon = Icons.Rounded.ViewCarousel,
                        contentDescription = stringResource(Lang.video_player_select_episode),
                        onClick = {
                            when (overlay.episodeStrip) {
                                TvEpisodeStripState.AVAILABLE -> overlay.expandEpisodeStrip()
                                TvEpisodeStripState.LOADING -> overlay.expandEpisodeStripWhenReady()
                                TvEpisodeStripState.EMPTY -> overlay.openDetails()
                            }
                        },
                        modifier = itemModifier,
                    )

                    TvPlayerChromeItem.TOUCH_DETAILS -> TvBottomRowIcon(
                        icon = Icons.Rounded.Info,
                        contentDescription = stringResource(Lang.subject_episode_details),
                        onClick = { overlay.openDetails() },
                        modifier = itemModifier,
                    )

                    TvPlayerChromeItem.DIVIDER_1,
                    TvPlayerChromeItem.DIVIDER_2,
                    TvPlayerChromeItem.DIVIDER_3,
                        -> TvBottomRowDivider()

                    // 左右两块之间的弹性留白 (默认版式里常用组靠左, 其余靠右)
                    TvPlayerChromeItem.SPACER -> Spacer(Modifier.weight(1f))

                    // 数据源 (只在触屏上有, 遥控器是纯视频态的上键; 默认紧跟播放组: 卡顿/字幕不对时换源是看片途中最常走的一步)
                    TvPlayerChromeItem.MEDIA_SOURCE -> TvBottomRowIcon(
                        icon = Icons.Rounded.DisplaySettings,
                        contentDescription = stringResource(Lang.subject_episode_select_media_source),
                        onClick = { overlay.openSources() },
                        modifier = itemModifier,
                    )

                    TvPlayerChromeItem.DANMAKU_TOGGLE -> TvBottomRowIcon(
                        icon = if (page.danmakuEnabled) Icons.Rounded.Subtitles else Icons.Rounded.SubtitlesOff,
                        contentDescription = stringResource(
                            if (page.danmakuEnabled) {
                                Lang.video_player_disable_danmaku
                            } else {
                                Lang.video_player_enable_danmaku
                            },
                        ),
                        onClick = { vm.setDanmakuEnabled(!page.danmakuEnabled) },
                        modifier = itemModifier,
                    )

                    TvPlayerChromeItem.DANMAKU_SETTINGS -> TvBottomRowIcon(
                        icon = AniIcons.SubtitleGear,
                        contentDescription = stringResource(Lang.subject_episode_danmaku_settings_title),
                        onClick = { sheetsController.navigateTo(EpisodeVideoSideSheetPage.PLAYER_SETTINGS) },
                        modifier = itemModifier,
                    )

                    TvPlayerChromeItem.WATCH_TOGETHER -> TvWatchTogetherButton(overlay, itemModifier)

                    // ---- 文字选项组 (字幕轨/音轨/倍速/画面比例, 自描述文字按钮, 标签槽位仅为行内对齐) ----
                    TvPlayerChromeItem.SUBTITLE_TRACK -> vm.player.subtitleTracks?.let {
                        TvBottomRowLabeled(label = null, itemModifier) {
                            TvTextButtonInverse {
                                PlayerControllerDefaults.SubtitleSwitcher(
                                    it,
                                    modifier = Modifier.height(TV_ICON_BUTTON_SIZE),
                                    onExpandedChanged = { open -> overlay.onPopupExpandedChanged(open) },
                                )
                            }
                        }
                    }

                    // 只有一条音轨时切换器什么也不画 (同字幕轨没有轨道时)
                    TvPlayerChromeItem.AUDIO_TRACK -> vm.player.audioTracks?.let {
                        TvBottomRowLabeled(label = null, itemModifier) {
                            TvTextButtonInverse {
                                TvAudioSwitcher(
                                    it,
                                    vm.player as? AudioTrackSupport,
                                    modifier = Modifier.height(TV_ICON_BUTTON_SIZE),
                                    onExpandedChanged = { open -> overlay.onPopupExpandedChanged(open) },
                                )
                            }
                        }
                    }

                    // 倍速 (下拉展开时上报, 抑制自动隐藏)
                    //
                    // rangeProvider / onCommitSpeed 必须给 (与手机端 EpisodePage 一致): 少了它们,
                    // 滑块用的是默认 0.5x–2.5x 而不是用户设的范围, 且这里调的倍速既不写回配置也不写进
                    // ViewModel 的 override —— 而 PlaybackSpeedExtension 会在切集/重新起播时按配置里的
                    // playbackSpeed 重新应用, 于是用户在播放器里改的倍速会莫名其妙被弹回去
                    TvPlayerChromeItem.PLAYBACK_SPEED -> {
                        val speedController = remember(vm) {
                            vm.player.features[PlaybackSpeed]?.let {
                                PlaybackSpeedControllerState(
                                    playbackSpeed = it,
                                    // 固定用默认范围, 不读配置里的 min/max: 遥控器形态下"倍速范围"那条设置
                                    // 已经不提供了 (见 AppSettingsTab.PlaybackSpeedItems), 而配置里可能还
                                    // 留着以前被改窄的值, 读它就等于永远调不回来
                                    rangeProvider = { TV_PLAYBACK_SPEED_RANGE },
                                    onCommitSpeed = { speed -> vm.setPlaybackSpeed(speed) },
                                    scope = scope,
                                )
                            }
                        }
                        speedController?.let {
                            TvBottomRowLabeled(label = null, itemModifier) {
                                TvTextButtonInverse {
                                    SpeedSwitcher(
                                        it,
                                        modifier = Modifier.height(TV_ICON_BUTTON_SIZE),
                                        onExpandedChanged = { open -> overlay.onPopupExpandedChanged(open) },
                                    )
                                }
                            }
                        }
                    }

                    TvPlayerChromeItem.ASPECT_RATIO -> {
                        val aspectController = remember(vm) {
                            vm.player.features[VideoAspectRatio]?.let {
                                VideoAspectRatioControllerState(it, scope = scope)
                            }
                        }
                        aspectController?.let {
                            TvBottomRowLabeled(label = null, itemModifier) {
                                TvTextButtonInverse {
                                    VideoAspectRatioSelector(
                                        it,
                                        modifier = Modifier.height(TV_ICON_BUTTON_SIZE),
                                        onExpandedChanged = { open -> overlay.onPopupExpandedChanged(open) },
                                    )
                                }
                            }
                        }
                    }

                    // ---- 低频操作组 (收藏 + 原三个点菜单的三项) ----
                    TvPlayerChromeItem.COLLECTION -> TvPlayerCollectionButton(vm, overlay, itemModifier)

                    // 播放器统计开关
                    TvPlayerChromeItem.PLAYER_STATS -> TvBottomRowIcon(
                        icon = Icons.Outlined.Analytics,
                        contentDescription = stringResource(
                            if (overlay.showPlayerStats) {
                                Lang.video_player_stats_title_hide
                            } else {
                                Lang.video_player_stats_title_show
                            },
                        ),
                        onClick = { overlay.showPlayerStats = !overlay.showPlayerStats },
                        modifier = itemModifier,
                    )

                    // 外部链接 (点击弹分享下拉)
                    TvPlayerChromeItem.SHARE -> TvPlayerShareButton(overlay, page.shareData, itemModifier)

                    TvPlayerChromeItem.CACHE -> TvBottomRowIcon(
                        icon = Icons.Rounded.Download,
                        contentDescription = stringResource(Lang.subject_episode_cache),
                        onClick = { navigator.navigateSubjectCaches(vm.subjectId) },
                        modifier = itemModifier,
                    )

                    // 胶囊行的条目走不到这里 (上面按 row 分流过)
                    TvPlayerChromeItem.PILL_RECOMMENDATIONS,
                    TvPlayerChromeItem.PILL_STAFF,
                    TvPlayerChromeItem.PILL_CHARACTERS,
                    TvPlayerChromeItem.PILL_COMMENTS,
                    TvPlayerChromeItem.PILL_DANMAKU,
                        -> Unit
                }
            }
        }
    }
}

/** 图标行分组隔栏: 竖细线, 高度与图标视觉对齐 (含底部标签槽位占位, 与按钮列同构). */
@Composable
internal fun TvBottomRowDivider(modifier: Modifier = Modifier) {
    TvBottomRowLabeled(label = null, modifier.padding(horizontal = 6.dp)) {
        Box(
            Modifier.height(TV_ICON_BUTTON_SIZE).width(1.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .width(1.dp)
                    .height(TV_BOTTOM_ROW_DIVIDER_HEIGHT)
                    .background(Color.White.copy(alpha = TV_BOTTOM_ROW_DIVIDER_ALPHA)),
            )
        }
    }
}

/** 图标行分组隔栏的可见高度. */
internal val TV_BOTTOM_ROW_DIVIDER_HEIGHT = 16.dp

/** 图标行分组隔栏的不透明度. */
internal const val TV_BOTTOM_ROW_DIVIDER_ALPHA = 0.35f

/**
 * 收藏按钮: 图标反映当前收藏状态 (实心/空心), 点击弹收藏状态下拉 (末尾的「重温」见 [rememberTvSubjectRewatch]);
 * 设为"看过"且有未看剧集时的确认对话框由 [EditableSubjectCollectionTypeDialogsHost] 承担.
 */
@Composable
private fun TvPlayerCollectionButton(
    vm: EpisodeViewModel,
    overlay: TvPlayerOverlayState,
    modifier: Modifier = Modifier,
) {
    val state = vm.editableSubjectCollectionTypeState
    val presentation by state.presentationFlow.collectAsStateWithLifecycle()
    // 展开状态由调用方持有 (上游 #3372 起): 放在 state 里会被列表重组顶掉, 菜单自己关上
    var dropdownExpanded by remember { mutableStateOf(false) }
    // 下拉/"看过"确认对话框打开期间上报弹窗计数, 抑制自动隐藏 —— 两者都是独立窗口,
    // 按键不重置计时, 不上报的话 5 秒后控制层连同对话框被 hideAll 连根卸载.
    // DisposableEffect: 本按钮意外随控制层卸载时计数如数归还 (LaunchedEffect 水位
    // 写法在打开状态下被取消会漏一次 -1, 自动隐藏从此永久失效)
    if (dropdownExpanded || presentation.showSetAllEpisodesDoneDialog) {
        DisposableEffect(Unit) {
            overlay.onPopupExpandedChanged(true)
            onDispose { overlay.onPopupExpandedChanged(false) }
        }
    }
    EditableSubjectCollectionTypeDialogsHost(state)
    Box(modifier) {
        TvBottomRowIcon(
            icon = if (presentation.selfCollectionType == UnifiedCollectionType.NOT_COLLECTED) {
                Icons.Rounded.FavoriteBorder
            } else {
                Icons.Rounded.Favorite
            },
            contentDescription = stringResource(Lang.video_player_tv_collection),
            onClick = { dropdownExpanded = true },
        )
        val rewatch = rememberTvSubjectRewatch(vm.subjectId)
        val scope = rememberCoroutineScope()
        val toaster = LocalToaster.current
        val hereFlow = LocalTvSubscribeFlow.current
        EditCollectionTypeDropDown(
            currentType = presentation.selfCollectionType.takeUnless { rewatch.rewatching },
            expanded = dropdownExpanded,
            onDismissRequest = { dropdownExpanded = false },
            onClick = {
                scope.launch { hereFlow.changeCollectionHere(vm.subjectId, "", toaster) { state.setSelfCollectionType(it.type) }?.let(toaster::showLoadError) }
            },
            // 第一项「订阅 / 取消订阅」, 同长按海报与详情页的收藏菜单 (番名订阅时从本地条目读)
            leadingItems = { TvSubscribeMenuItem(vm.subjectId, null, onDismissRequest = { dropdownExpanded = false }) },
            trailingItems = {
                TvRewatchMenuItem(rewatch, presentation.selfCollectionType, onDismissRequest = { dropdownExpanded = false })
            },
        )
    }
}

/** 图标行按钮下方的聚焦标签槽位高度 (常驻预留, 聚焦才显示文字 —— 布局不随聚焦跳动). */
private val TV_BOTTOM_ROW_LABEL_HEIGHT = 18.dp

/**
 * 图标行条目的聚焦标签: 按钮下方固定高度的槽位, 子树聚焦时浮现功能文字.
 * 文字按无界宽度测量并居中 (可比按钮宽, 向两侧出画), 不改变行内布局;
 * [label] 传 null 只预留槽位不显示文字 (字幕/倍速等自描述的文字按钮, 仅为行内对齐).
 */
@Composable
internal fun TvBottomRowLabeled(
    label: String?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.onFocusChanged { focused = it.hasFocus },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
        // 槽位零宽 (fillMaxWidth 会在 Row 里撑满整行, 把其余按钮挤出屏幕):
        // 列宽 = 按钮宽; 文字按无界宽度测量, 围绕零宽槽位居中, 向两侧出画
        Box(
            Modifier.height(TV_BOTTOM_ROW_LABEL_HEIGHT).width(0.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (focused && label != null) {
                Text(
                    label,
                    Modifier.wrapContentWidth(align = Alignment.CenterHorizontally, unbounded = true),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/**
 * 文字按钮 (字幕/倍速/画面比例) 的聚焦反色容器: 子按钮聚焦时白底黑字
 * (与胶囊/图标按钮同款示焦; TextButton 文字色取 LocalContentColor, 直接换供给即可).
 */
@Composable
internal fun TvTextButtonInverse(content: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .onFocusChanged { focused = it.hasFocus }
            .background(if (focused) Color.White else Color.Transparent, CircleShape),
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (focused) Color.Black else Color.White,
        ) {
            content()
        }
    }
}

/**
 * 图标行圆钮容器: 聚焦时白底黑图标 (与胶囊按钮同款反色示焦), 未聚焦透明白图标.
 */
@Composable
internal fun TvBottomRowIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 外框描边, 画在圆钮自己的形状上、内容之上 (理由见 TvPillShell 的同名参数). */
    border: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        modifier = modifier.size(TV_ICON_BUTTON_SIZE).tvTouchFocusOnTap(),
        shape = CircleShape,
        color = if (focused) Color.White else Color.Transparent,
        contentColor = if (focused) Color.Black else Color.White,
        interactionSource = interactionSource,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            content()
            border?.let { Box(Modifier.matchParentSize().border(it, CircleShape)) }
        }
    }
}

/** 图标行标准按钮 (80% 密度: 38dp 按钮 / 20dp 图标); 聚焦时反色 + 按钮下方浮现功能文字. */
@Composable
private fun TvBottomRowIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 图形占满视口的图标传 [TV_ICON_SIZE_VISUAL_COMPENSATED] 做视觉等大. */
    iconSize: Dp = TV_ICON_SIZE,
) {
    TvBottomRowLabeled(label = contentDescription, modifier) {
        TvBottomRowIconButton(onClick) {
            Icon(icon, contentDescription, Modifier.size(iconSize))
        }
    }
}

@Composable
private fun TvSkipOpEdButton(vm: EpisodeViewModel, modifier: Modifier = Modifier) {
    val duration: Duration = vm.videoScaffoldConfig.opEdSkipDuration
    val seconds = duration.inWholeSeconds
    val label = stringResource(Lang.subject_episode_fast_forward_seconds, seconds)
    TvBottomRowLabeled(label = label, modifier) {
        TvBottomRowIconButton({ vm.onClickSkipOpEd(vm.player.currentPositionMillis.value) }) {
            val icon = when (seconds) {
                85L -> AniIcons.Forward85
                90L -> AniIcons.Forward90
                else -> AniIcons.Forward80
            }
            Icon(icon, label, Modifier.size(TV_ICON_SIZE))
        }
    }
}

/** 外部链接按钮 (原三个点菜单项): 点击在按钮下方弹分享下拉 (数据源原链接等). */
@Composable
private fun TvPlayerShareButton(
    overlay: TvPlayerOverlayState,
    shareData: MediaShareData,
    modifier: Modifier = Modifier,
) {
    var showShareDropdown by rememberSaveable { mutableStateOf(false) }
    // 弹层打开时上报, 抑制自动隐藏 (弹层是独立窗口, 按键不会重置计时)
    if (showShareDropdown) {
        DisposableEffect(Unit) {
            overlay.onPopupExpandedChanged(true)
            onDispose { overlay.onPopupExpandedChanged(false) }
        }
    }
    Box(modifier) {
        TvBottomRowIcon(
            icon = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = stringResource(Lang.subject_episode_external_links),
            onClick = { showShareDropdown = true },
        )
        ShareEpisodeDropdown(
            shareData,
            showShareDropdown,
            onDismissRequest = { showShareDropdown = false },
        )
    }
}

// ============================ 进度条触屏拖动 (平板装了 TV 包) ============================

/**
 * 进度条行的轨道几何: 行与轨道各自的布局坐标, 手势里现算轨道在行坐标系的左缘与宽度.
 * 普通字段不进快照系统 —— 只在指针事件里读, 布局每变一次不该带着行重组.
 */
private class TvProgressTrackGeometry {
    var row: LayoutCoordinates? = null
    var track: LayoutCoordinates? = null

    /** 轨道在行坐标系里的 (左缘, 宽度); 还没布局好时 null. */
    fun span(): Pair<Float, Float>? {
        val r = row?.takeIf { it.isAttached } ?: return null
        val t = track?.takeIf { it.isAttached } ?: return null
        val width = t.size.width.toFloat()
        if (width <= 0f) return null
        return r.localPositionOf(t, Offset.Zero).x to width
    }
}

/**
 * 触屏拖动进度条: 按下即进拖拽预览 (圆点跳到手指处, 上方浮出缩略图), 拖动跟手, 抬起落地; 点一下 = 跳到那里.
 *
 * 进度条本体 ([TvProgressTrackView]) 不接焦点也不接触摸: 整行是一个焦点节点, 方向键归根路由; 这里只接指针,
 * 不在行里再嵌一个焦点节点 (平板配遥控器时就是"可聚焦容器套可聚焦子节点"那个坑).
 *
 * 语义与遥控器的拖拽预览同一个态 ([PlayerProgressSliderState.previewPositionRatio]): 期间暂不暂停看同一个设置
 * ([pause] 由调用方按设置决定是否真的暂停, 见 TvScrubPlayback), 落地后恢复**按下之前**的播放状态 —— 不像遥控器
 * 那样确认即播, 触屏上拖进度条从来不改变播放/暂停. 被别处抢走 (手势取消) = 丢弃预览位置.
 */
private fun Modifier.tvProgressTouchSeek(
    geometry: TvProgressTrackGeometry,
    state: PlayerProgressSliderState,
    isPlaying: () -> Boolean,
    pause: () -> Unit,
    play: () -> Unit,
    onInteraction: () -> Unit,
    onTimeClick: (() -> Unit)?,
): Modifier = pointerInput(geometry, state, isPlaying, pause, play, onInteraction, onTimeClick) {
    val slack = TV_PROGRESS_TOUCH_SLACK_H.toPx()
    awaitEachGesture {
        val down = awaitFirstDown()
        val (left, width) = geometry.span() ?: return@awaitEachGesture
        // 两端的时间文字不算: 点在时间上跳到片头/片尾太意外. 点一下 (按下没拖开) 交给 onTimeClick
        if (down.position.x < left - slack || down.position.x > left + width + slack) {
            if (onTimeClick != null && state.totalDurationMillis > 0L) {
                waitForUpOrCancellation()?.let {
                    it.consume()
                    onInteraction()
                    onTimeClick()
                }
            }
            return@awaitEachGesture
        }
        if (state.totalDurationMillis <= 0L) return@awaitEachGesture // 时长未知 (刚起播/直播)
        fun ratioAt(x: Float) = ((x - left) / width).coerceIn(0f, 1f)

        down.consume()
        val wasPlaying = isPlaying()
        pause()
        onInteraction()
        state.previewPositionRatio(ratioAt(down.position.x))
        var commit = false
        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.changedToUpIgnoreConsumed()) {
                    change.consume()
                    commit = true
                    break
                }
                if (!change.pressed) break
                change.consume()
                state.previewPositionRatio(ratioAt(change.position.x))
            }
        } finally {
            if (commit) state.finishPreview() else state.cancelPreview() // finish 内部走 onPreviewFinished -> seekTo
            if (wasPlaying) play()
            onInteraction() // 从落地那一刻重新起算自动隐藏
        }
    }
}

/** 轨道两端各放宽的触摸余量 (= 轨道与时间文字之间的留白). */
private val TV_PROGRESS_TOUCH_SLACK_H = 12.dp

/** 触屏设备上进度条行上下各加的触摸高度: 光是 24dp 的滑块对手指太窄. 电视上不加, 布局不变. */
private val TV_PROGRESS_TOUCH_PAD_V = 8.dp

/** 叠层 (人物页 / 查看全部 / 评论详情) 开着时面板不画、焦点不进: 叠层是半透明的, 面板的字会透上来; 从胶囊按上也不能落进被盖住的条目. */
private fun Modifier.hiddenUnderDetailLayers(overlay: TvPlayerOverlayState): Modifier = this
    .graphicsLayer { alpha = if (overlay.hasDetailLayer) 0f else 1f }
    .focusProperties { onEnter = { if (overlay.hasDetailLayer) cancelFocusChange() } }
    .focusGroup()
