/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowOverflow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItemsWithLifecycle
import com.github.panpf.sketch.LocalPlatformContext
import com.kmpalette.color
import com.kmpalette.palette.graphics.Palette
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.preference.TvBackdropBlurLevel
import me.him188.ani.app.data.models.preference.TvTitleLogoDisplay
import me.him188.ani.app.data.models.subject.RatingInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionStats
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.Tag
import me.him188.ani.app.data.models.subject.preferredDisplayName
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.network.TmdbTitleLogo
import me.him188.ani.app.data.network.tmdbBackdropOriginalSizeUrl
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.domain.episode.SetEpisodeCollectionTypeRequest
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.navigation.SubjectDetailPlaceholder
import me.him188.ani.app.tools.ColorUtils
import me.him188.ani.app.ui.comment.UIComment
import me.him188.ani.app.ui.downloads.TvSubscribeDetailCapsule
import me.him188.ani.app.ui.downloads.TvSubscribeMenuItem
import me.him188.ani.app.ui.downloads.rememberTvSubscribeDetailReturn
import me.him188.ani.app.ui.foundation.AniDisplayTier
import me.him188.ani.app.ui.foundation.AniImageLoadSuccess
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.LocalSketch
import me.him188.ani.app.ui.foundation.NSFW_OBSCURED_BACKDROP_LONG_EDGE_PX
import me.him188.ani.app.ui.foundation.TvPageRefreshHandler
import me.him188.ani.app.ui.foundation.focus.TvFocusKey
import me.him188.ani.app.ui.foundation.focus.TvFocusScope
import me.him188.ani.app.ui.foundation.focus.rememberTvFocusScope
import me.him188.ani.app.ui.foundation.focus.restoreFocusAfter
import me.him188.ani.app.ui.foundation.focus.tvContainHorizontalKeys
import me.him188.ani.app.ui.foundation.focus.tvFocusAnchor
import me.him188.ani.app.ui.foundation.focus.tvFocusNavSignal
import me.him188.ani.app.ui.foundation.focus.tvSwallowKeysWhenLeaving
import me.him188.ani.app.ui.foundation.focus.tvWindowInitialFocus
import me.him188.ani.app.ui.foundation.ifThen
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.navigation.BackHandlerWithGesture
import me.him188.ani.app.ui.foundation.navigation.LocalNavEntryContentKey
import me.him188.ani.app.ui.foundation.navigation.PlatformBackGestureHandler
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.navigation.OnReturnToForeground
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.session.TvNavigationSideRail
import me.him188.ani.app.ui.foundation.session.buildTvRailItems
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.theme.GLASS_CONTAINER_ALPHA
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.FillTvTmdbTextsFromCache
import me.him188.ani.app.ui.foundation.tv.SyncTvTmdbSubjectText
import me.him188.ani.app.ui.foundation.tv.TV_BACKDROP_BOTTOM_FADE_START
import me.him188.ani.app.ui.foundation.tv.TV_BACKDROP_LEFT_FADE_END
import me.him188.ani.app.ui.foundation.tv.TV_BACKDROP_LEFT_FADE_START
import me.him188.ani.app.ui.foundation.tv.TV_CAPSULE_SIZE
import me.him188.ani.app.ui.foundation.tv.TV_FOCUSED_CONTAINER_ALPHA
import me.him188.ani.app.ui.foundation.tv.TV_HERO_IN_PLACE_LOAD_BUDGET_MILLIS
import me.him188.ani.app.ui.foundation.tv.TV_HERO_IN_PLACE_WAIT_MILLIS
import me.him188.ani.app.ui.foundation.tv.TV_HERO_SHRINK_MILLIS
import me.him188.ani.app.ui.foundation.tv.TV_HERO_SHRINK_READY_TIMEOUT_MILLIS
import me.him188.ani.app.ui.foundation.tv.TV_HERO_SWAP_AT
import me.him188.ani.app.ui.foundation.tv.TV_HERO_ZOOM_LOAD_BUDGET_MILLIS
import me.him188.ani.app.ui.foundation.tv.TV_HERO_ZOOM_MILLIS
import me.him188.ani.app.ui.foundation.tv.TV_HERO_ZOOM_NAV_HOLD_MILLIS
import me.him188.ani.app.ui.foundation.tv.TV_HERO_ZOOM_TAIL_T
import me.him188.ani.app.ui.foundation.tv.TV_ICON_GLYPH_SIZE
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_HEADER_GAP
import me.him188.ani.app.ui.foundation.tv.TvBackdropFade
import me.him188.ani.app.ui.foundation.tv.TvBackdropTreatment
import me.him188.ani.app.ui.foundation.tv.TvCapsuleButton
import me.him188.ani.app.ui.foundation.tv.TvHeroShrinkRail
import me.him188.ani.app.ui.foundation.tv.TvHeroTitleLogoLook
import me.him188.ani.app.ui.foundation.tv.TvHeroZoomEasing
import me.him188.ani.app.ui.foundation.tv.TvHeroZoomHandoff
import me.him188.ani.app.ui.foundation.tv.TvPolishFlags
import me.him188.ani.app.ui.foundation.tv.TvTitleLogoBitmaps
import me.him188.ani.app.ui.foundation.tv.TvTitleLogoDetailsLooks
import me.him188.ani.app.ui.foundation.tv.TvTitleLogoSize
import me.him188.ani.app.ui.foundation.tv.TvZoomedImageOverlay
import me.him188.ani.app.ui.foundation.tv.lerpTvBackdropTreatment
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_WALL_BACKDROP_CROSSFADE_MILLIS
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCard
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativePosterStrip
import me.him188.ani.app.ui.foundation.tv.rememberTvFocusLandingWindow
import me.him188.ani.app.ui.foundation.tv.rememberTvImageZoomState
import me.him188.ani.app.ui.foundation.tv.rememberTvTitleLogo
import me.him188.ani.app.ui.foundation.tv.rememberTvTitleLogoBox
import me.him188.ani.app.ui.foundation.tv.rememberTvTmdbTitles
import me.him188.ani.app.ui.foundation.tv.shownTvTitleLogo
import me.him188.ani.app.ui.foundation.tv.tvHeroZoomRailSource
import me.him188.ani.app.ui.foundation.tv.tvLogoTransformation
import me.him188.ani.app.ui.foundation.tv.tvBackdropFadeFromBlackStops
import me.him188.ani.app.ui.foundation.tv.tvBackdropFadeToBlackStops
import me.him188.ani.app.ui.foundation.tv.tvBackdropTreatmentPainter
import me.him188.ani.app.ui.foundation.tv.tvDetailsTitleShadow
import me.him188.ani.app.ui.foundation.tv.tvHeroBackdropDecodeAtOriginalSize
import me.him188.ani.app.ui.foundation.tv.tvHeroContentColor
import me.him188.ani.app.ui.foundation.tv.tvHeroShrinkEasing
import me.him188.ani.app.ui.foundation.tv.tvHeroSwapDim
import me.him188.ani.app.ui.foundation.tv.tvImageZoomKeys
import me.him188.ani.app.ui.foundation.tv.tvTitle
import me.him188.ani.app.ui.foundation.tv.tvTouchFocusOnTap
import me.him188.ani.app.ui.foundation.tv.tvUseOriginalTitle
import me.him188.ani.app.ui.foundation.tvLongPressKey
import me.him188.ani.app.ui.foundation.tvOverlayWindowKeys
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.AniFocusActionButton
import me.him188.ani.app.ui.foundation.widgets.AniFocusChip
import me.him188.ani.app.ui.foundation.widgets.AniScrollableTextDialog
import me.him188.ani.app.ui.foundation.widgets.CENTERED_PANEL_CONTENT_PADDING
import me.him188.ani.app.ui.foundation.widgets.AniGlassPopupSurface
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.ProvideScrollFadeFocusMargin
import me.him188.ani.app.ui.foundation.widgets.aniVerticalScrollFade
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.foundation.tv.TvModulateAlphaCompositing
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_details_air_date_format
import me.him188.ani.app.ui.lang.subject_details_aliases
import me.him188.ani.app.ui.lang.subject_details_characters
import me.him188.ani.app.ui.lang.subject_details_episodes
import me.him188.ani.app.ui.lang.subject_details_load_retrying
import me.him188.ani.app.ui.lang.subject_details_login_to_collect
import me.him188.ani.app.ui.lang.subject_details_no_summary
import me.him188.ani.app.ui.lang.subject_details_related_subjects
import me.him188.ani.app.ui.lang.subject_details_show_more
import me.him188.ani.app.ui.lang.subject_details_staff
import me.him188.ani.app.ui.lang.subject_details_stat_collected
import me.him188.ani.app.ui.lang.subject_details_stat_watching
import me.him188.ani.app.ui.lang.subject_details_stat_wish
import me.him188.ani.app.ui.lang.subject_details_total_episodes
import me.him188.ani.app.ui.lang.subject_details_tv_feedback
import me.him188.ani.app.ui.lang.subject_details_tv_open_details_page
import me.him188.ani.app.ui.notice.TvNoticeBubbleHost
import me.him188.ani.app.ui.rating.isEditingFrom
import me.him188.ani.app.ui.subject.AiringLabel
import me.him188.ani.app.ui.subject.SubjectProgressState
import me.him188.ani.app.ui.subject.collection.components.EditCollectionTypeDropDown
import me.him188.ani.app.ui.subject.collection.components.EditableSubjectCollectionTypeDialogsHost
import me.him188.ani.app.ui.subject.collection.components.EditableSubjectCollectionTypeState
import me.him188.ani.app.ui.subject.collection.components.SubjectCollectionActions
import me.him188.ani.app.ui.subject.collection.components.SubjectCollectionActionsForCollect
import me.him188.ani.app.ui.subject.collection.components.SubjectCollectionTypeEditActions
import me.him188.ani.app.ui.subject.collection.components.renderCollectionTypeAsCurrent
import me.him188.ani.app.ui.subject.details.SubjectDetailsLoadAttempt
import me.him188.ani.app.ui.subject.details.components.AnimatedGradientBackground
import me.him188.ani.app.ui.subject.details.components.COVER_WIDTH_TO_HEIGHT_RATIO
import me.him188.ani.app.ui.subject.details.components.RatingHistogram
import me.him188.ani.app.ui.subject.details.components.rememberNavigateToRelatedSubject
import me.him188.ani.app.ui.subject.details.components.renderSubjectRelation
import me.him188.ani.app.ui.subject.details.sections.DETAILS_TEXT_CONTENT_PADDING
import me.him188.ani.app.ui.subject.details.sections.DETAILS_TEXT_END_RESERVE
import me.him188.ani.app.ui.subject.details.sections.FocusEpisodeCarousel
import me.him188.ani.app.ui.subject.details.sections.FocusEpisodeRowSpec
import me.him188.ani.app.ui.subject.details.sections.ReviewsSummarySection
import me.him188.ani.app.ui.subject.details.sections.SectionHeader
import me.him188.ani.app.ui.subject.details.sections.SubjectRatingSummary
import me.him188.ani.app.ui.subject.details.sections.TV_REVIEW_HEADER_GAP
import me.him188.ani.app.ui.subject.details.sections.TvPeopleStripPlaceholder
import me.him188.ani.app.ui.subject.details.sections.groupThousands
import me.him188.ani.app.ui.subject.details.state.SubjectDetailsState
import me.him188.ani.app.ui.subject.details.state.rememberSubjectProgressState
import me.him188.ani.app.ui.subject.details.state.rememberTmdbAiringLabelState
import me.him188.ani.app.ui.subject.details.state.rememberTmdbSubjectProgressState
import me.him188.ani.app.ui.subject.episode.list.arrangeSpecials
import me.him188.ani.app.ui.subject.episode.list.gridSpecialEpisodes
import me.him188.ani.app.ui.subject.rememberSubjectStatusStrings
import me.him188.ani.app.ui.subject.renderSubjectSeason
import me.him188.ani.app.ui.user.SelfInfoUiState
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.app.ui.downloads.LocalTvSubscribeFlow
import me.him188.ani.app.ui.downloads.changeCollectionHere

/**
 * [SubjectDetailsTvPage] 的首屏占位: 详情数据还在路上时, 先用**手上已有的东西**按目标页的
 * 版式画出 Hero —— 背景图取自进程内热缓存 ([TmdbImageService.peekBackdropUrl], 上一个页面
 * 聚焦这张卡时就查过), 标题取自导航占位.
 *
 * 目的是消掉"点一张卡看三段画面"里的第一段. 原先这里是居中转圈的空白页, 于是依次看到:
 * 转圈 -> 整页换成真布局 -> 背景图再淡进来. 现在落地即有大图和标题, 且**位置与真布局完全一致**
 * (共用 [MultiColumnScaffold] + 同一套留白/字号/阴影), 真布局到达时 Hero 区域原地不动,
 * 只有信息带与下方区块补上来.
 *
 * 背景图的三态判定与 [SubjectDetailsTvPage] 逐字对应 (有图 / 确认无图回退竖版封面 / 未解析
 * 则不放图), 否则两边会在切换的一瞬互相跳变.
 *
 * 冷启 (热缓存里没有) 时只有标题, 没有转圈 —— 短等待放个转圈反而更显慢; 真的久等
 * ([SLOW_LOAD_SPINNER_DELAY] 之后) 才把转圈补出来, 免得慢网络下看着像卡死. 首屏超时重来之后 ([loadAttempt])
 * 转圈下面再写一句网络慢、第几次尝试 —— 全部超时要二十多秒才出错误页.
 */
@Composable
fun SubjectDetailsTvLoadingPlaceholder(
    subjectInfo: SubjectInfo?,
    layoutParams: SubjectDetailsLayoutParams,
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    loadAttempt: SubjectDetailsLoadAttempt = SubjectDetailsLoadAttempt.First,
) {
    val tmdbImageService = remember { GlobalKoin.get<TmdbImageService>() }
    // 三态: resolved=false 还没解析过 (等), resolved=true 且 url=null 确认无图 (回退封面)
    //
    // **必须是 derivedStateOf 而不是 remember 收值**: peek 读的是进程内热表, 那是一张
    // SnapshotStateMap —— 解析结果落表时组合会被唤醒, 但 remember 在 subjectId 没变时不会重跑
    // 里面的读, 于是首次读到 null 之后, 稍后到达的 backdrop 永远显示不出来 (进详情页有门控,
    // 但门控超时先放行的慢网络下正好落在这个窗口里, 表现成占位页只有标题).
    // 用 derived 而不是直接裸读: 那张表按 subjectId 存**所有**条目, 邻居预取的任意写入都会
    // 让读过它的作用域失效; derived 只在这一条的值真的变了才往下传播.
    val heroBackdrop = subjectInfo?.let { info ->
        remember(info.subjectId, info.imageLarge) {
            derivedStateOf {
                tmdbImageService.peekBackdropUrl(info.subjectId)
                    ?: info.imageLarge.takeIf {
                        tmdbImageService.peekBackdropResolved(info.subjectId) && it.isNotBlank()
                    }
            }
        }
    }
    val heroBackdropUrl = heroBackdrop?.value

    // 放大会话进行中 (见 TvHeroZoomLayer): 图与底色由下面那一层画, 占位页透明, 只画大标题 (跟着会话进度平移) 与侧边栏
    val zoomSession = TvHeroZoomHandoff.session
    val underZoom = zoomSession != null
    // 放大进来的占位页, 会话可能在条目信息到达之前就结束 (放大层等不到真页, 自己收场): 之后这一页照常画背景、底色与
    // 加载转圈, 但标题和侧边栏不能跟着消失 —— 标题此时只有导航时从列表页带来的那一份, 侧边栏本来就在同一位置
    val enteredWithZoom = remember { underZoom }
    val navTitle = remember { zoomSession?.title }
    // 同 navTitle: 列表页标题是 logo 时那一张, 会话先收场也留着
    val navLogo = remember { zoomSession?.titleLogo }
    val abortFade = rememberTvZoomAbortFade(zoomPathChosen = enteredWithZoom, zoomSession = zoomSession)

    var slowLoad by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(SLOW_LOAD_SPINNER_DELAY)
        slowLoad = true
    }

    val pad = layoutParams.contentHorizontalPadding
    val scrollState = rememberScrollState()
    Box(modifier.fillMaxSize().graphicsLayer { alpha = abortFade.value }) {
        MultiColumnScaffold(
            layoutParams.copy(
                contentHorizontalPadding = 0.dp,
                contentTopPadding = (pad - TV_HERO_TITLE_TOP_TRIM).coerceAtLeast(0.dp),
            ),
            Modifier,
            showTopBar = false,
            windowInsets,
            scrollState = scrollState,
            backgroundOverlay = {
                // 放大会话进行中背景由放大那一层画 (见 TvHeroZoomLayer), 这里组合着但不画: 会话结束那一帧直接显示 ——
                // 新图片实例头一两帧是空的, 到那时才组合会闪一下
                heroBackdropUrl?.let { url ->
                    TvHeroBackdrop(url, scrollState, onSuccess = {}, hidden = underZoom, subjectId = subjectInfo?.subjectId)
                }
            },
            containerColor = if (underZoom) Color.Transparent else AniThemeDefaults.pageContentBackgroundColor,
        ) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(start = pad)) {
                // 与 TvHeroBlock 的标题列逐项对齐 (top 8dp / headlineLarge / 同一套字色与阴影 (见 rememberTvDetailsHeroTextStyle) /
                // 两行截断), 真布局到达时标题不位移
                val heroText = rememberTvDetailsHeroTextStyle()
                // 没有背景图时字压在页面底色上, 用页面的字色
                val onImage = heroBackdropUrl != null
                Column(
                    Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 标题 logo (见 TvHeroTitleLogo): 放大进来时会话里带着列表页那张, 条目信息还没到也先用它
                    val titleLogo = shownTvTitleLogo(navLogo) ?: subjectInfo?.let { rememberTvTitleLogo(it.subjectId, it.name) }
                    var logoFailed by remember(titleLogo) { mutableStateOf(false) }
                    if (titleLogo != null && onImage && !logoFailed) {
                        TvHeroTitleLogo(
                            titleLogo,
                            backdropUrl = heroBackdropUrl,
                            listLook = zoomSession?.takeIf { it.titleBounds != null }?.titleLogoLook,
                            detailsLook = { tvHeroZoomLogoLook(zoomSession) },
                            onFailed = { logoFailed = true },
                            logoModifier = Modifier.tvHeroZoomTitleShift(zoomSession),
                        )
                    } else {
                        TvHeroTransitionTitle(
                            subjectInfo?.tvTitle() ?: navTitle.orEmpty(),
                            color = if (onImage) heroText.title else MaterialTheme.colorScheme.onSurface,
                            shadow = if (onImage) heroText.shadow else null,
                            listColor = heroText.listTitle.takeIf { onImage && zoomSession?.titleBounds != null },
                            detailsLook = { tvHeroZoomTitleLook(zoomSession) },
                            modifier = Modifier.tvHeroZoomTitleShift(zoomSession),
                        )
                    }
                    if (slowLoad && !underZoom) {
                        CircularProgressIndicator(
                            Modifier.padding(top = 16.dp).size(28.dp),
                            color = if (onImage) heroText.title else MaterialTheme.colorScheme.onSurface,
                            strokeWidth = 3.dp,
                        )
                        if (loadAttempt.isRetrying) {
                            Text(
                                stringResource(
                                    Lang.subject_details_load_retrying,
                                    loadAttempt.attempt,
                                    loadAttempt.maxAttempts,
                                ),
                                style = MaterialTheme.typography.titleMedium.copy(shadow = if (onImage) heroText.shadow else null),
                                color = if (onImage) heroText.note else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        // 放大进来的占位页也画侧边栏 (列表页那条已被放大那一层的底色盖住, 真页那条要等它组合; 会话提前结束也留着): 只是样子, 焦点
        // 不许进来 —— 全局兜底会把焦点送到页面上唯一可聚焦的节点, 侧边栏一持焦就展开. 不用 canFocus 开关 (见
        // 2026-09-10 那次: 停用一个已在焦点树里的节点会把整页焦点吞掉), 用焦点组的 onEnter 拒绝进入
        if (enteredWithZoom) {
            Box(
                Modifier.align(Alignment.CenterStart).zIndex(1f)
                    // 跟着整屏底色一起渐入: 按确认到图上屏之间 (scrimAlpha = 0) 本来会直接蹦在列表页上, 而同页的大标题
                    // 早就有"会话起跑前不画"的保护 (见 tvHeroZoomTitleShift), 这一处漏了
                    .graphicsLayer { alpha = zoomSession?.scrimAlpha ?: 1f }
                    .focusGroup()
                    .focusProperties { onEnter = { cancelFocusChange() } },
            ) {
                // 触屏上同真页一样栏顶有返回 (条目位置对齐); 加载中点它直接出栈
                val navigator = LocalNavigator.current
                TvDetailsSideRail(
                    onExitToHero = {},
                    onBack = if (LocalTvTouchInputEnabled.current) ({ navigator.popBackStack() }) else null,
                    scrimColor = tvDetailsRailScrimColor(),
                )
            }
        }
    }
}

/**
 * 导航那一刻按"会放大"选了**不淡入**的转场, 放大却没起跑就放弃了 —— 放大层等图超出加载预算 (长按快速翻卡后立刻按确认常见),
 * 或会话对不上真页 (背景图地址变了): 本页从 0 淡入, 否则整页硬切出来像闪一下 (2026-09-15 用户). 返回的 alpha 在绘制里读.
 * 放弃那一次组合里就换成从 0 起的动画, 整页露出来的第一帧已是 0. 起跑过的会话不算 (放大层的图已在屏上, 接手照旧).
 */
@Composable
private fun rememberTvZoomAbortFade(
    zoomPathChosen: Boolean,
    zoomSession: TvHeroZoomHandoff.Session?,
): Animatable<Float, AnimationVector1D> {
    var sawStart by remember { mutableStateOf(false) }
    LaunchedEffect(zoomSession) {
        val s = zoomSession ?: return@LaunchedEffect
        snapshotFlow { s.started }.first { it }
        sawStart = true
    }
    val aborted = zoomPathChosen && zoomSession == null && !sawStart
    val fade = remember(aborted) { Animatable(if (aborted) 0f else 1f) }
    LaunchedEffect(fade) { fade.animateTo(1f, tween(TV_DETAILS_ABORT_FADE_MILLIS)) }
    return fade
}

/** 首屏占位里补出加载转圈的等待阈值: 短等待放转圈反而更显慢. */
private val SLOW_LOAD_SPINNER_DELAY = 800.milliseconds

/**
 * TV (10-foot UI) 条目详情页: 单列信息流, 参考主流 TV 流媒体应用的结构 —
 * Hero 首屏 (背景封面 + 标题/元数据/简介/主操作) + 各内容区块顺序下排.
 *
 * 与 [SubjectDetailsMultiColumnPage] 内容一致, 仅重排:
 * 原侧栏的作品信息表 / 收藏统计 / 标签下沉到"关联作品"之后的"作品信息"块.
 *
 * 首屏数据未到时的占位见 [SubjectDetailsTvLoadingPlaceholder].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SubjectDetailsTvPage(
    state: SubjectDetailsState,
    selfInfo: SelfInfoUiState,
    layoutParams: SubjectDetailsLayoutParams,
    onPlay: (episodeId: Int) -> Unit,
    onClickTag: (Tag) -> Unit,
    onClickLogin: () -> Unit,
    /** 参数 = 打开后落在第几条评论. */
    onShowComments: (initialFocusIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
    onEpisodeCollectionUpdate: (SetEpisodeCollectionTypeRequest) -> Unit = {},
    showTopBar: Boolean = true,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    backgroundPalette: Palette? = null,
    onCoverImageSuccess: (AniImageLoadSuccess) -> Unit = {},
    onClickCache: (() -> Unit)? = null,
    /**
     * 视频背景模式 (TV 播放器内嵌): 页面底色透明, 不放渐变/TMDB 背景图,
     * 改为对下层视频画遮罩 —— 首屏只压底部, 滚动后整屏变暗 (与独立详情页视觉一致).
     */
    videoBackground: Boolean = false,
    /** 内嵌变体介绍页顶部按上键的回调 (回到播放器选集条); null 不处理. */
    onVideoBackgroundExitUp: (() -> Unit)? = null,
) {
    // 页面间过渡由导航转场承担 (NavigationMotionScheme.calculateCrossfade, 同步 crossfade):
    // 滚动归零/焦点落位等状态恢复发生在入场淡入的头几帧, 无可见闪动. 页内不再叠加渐显
    // (两层透明度相乘会让入场页中途露出底色).

    // info 加载中: 显示 TV 布局自己的加载占位, 不 return 空白 —— 调用方在 TV 上
    // 不等 info 就进入本页 (避免先闪单栏旧布局), 加载通常一瞬.
    val info = state.info
    if (info == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val uiState by state.uiState.collectAsStateWithLifecycle()
    val subjectProgressState = uiState.rememberSubjectProgressState()
    // 卡片流用全量列表, 特别篇按设置摆放 (见 arrangeSpecials), 与播放器选集条同一份. 它们的 TMDB
    // 剧照/简介/时长本来就已按全量分集匹配好 (SubjectDetailsStateFactory 传的是 collection.episodes).
    // 选集网格仍要正片/特别篇分组, 故两份都留着.
    val specialsPlacement = LocalThemeSettings.current.tvEpisodeSpecials
    // 看过的并上本机记的 (没收藏的作品, 见 TvEpisodeWatchedHere.kt): 卡片、全部选集与长按的「看过 / 取消看过」照它
    val watchedHere = rememberTvWatchedHere(state.subjectId)
    val episodeList = remember(uiState.episodeListUiState, watchedHere) { uiState.episodeListUiState.withWatchedHere(watchedHere) }
    val episodes = remember(episodeList, specialsPlacement) {
        episodeList.allEpisodes.arrangeSpecials(specialsPlacement)
    }
    val mainEpisodes = episodeList.mainEpisodes
    val specialEpisodes = remember(episodeList, specialsPlacement) {
        episodeList.gridSpecialEpisodes(specialsPlacement)
    }
    // "当前集"只在正片里找: 特别篇通常一直是未看状态, 算进来会让看完正片的条目
    // 把 SP 当成"下一集要看的", 进页面直接滚到那里
    val currentEpisodeId = remember(mainEpisodes) { mainEpisodes.firstOrNull { !it.isDoneOrDropped }?.episodeId }

    // 角色/制作人员/作品信息: 仅独立页组合完整区块; 内嵌变体不收集 (全量名单由
    // 播放器胶囊面板承担, 这里收集只会白发请求)
    val exposedCharacters =
        if (videoBackground) null else state.exposedCharactersPager.collectAsLazyPagingItemsWithLifecycle()
    val allCharacters =
        if (videoBackground) null else state.charactersPager.collectAsLazyPagingItemsWithLifecycle()
    val totalCharactersCount = uiState.totalCharactersCount
    val exposedStaff =
        if (videoBackground) null else state.exposedStaffPager.collectAsLazyPagingItemsWithLifecycle()
    val allStaff =
        if (videoBackground) null else state.staffPager.collectAsLazyPagingItemsWithLifecycle()
    val totalStaffCount = uiState.totalStaffCount
    val related = state.relatedSubjectsPager.collectAsLazyPagingItemsWithLifecycle()
    val comments = state.subjectCommentState.list.collectAsLazyPagingItemsWithLifecycle()
    val commentCount = state.subjectCommentState.count

    // 水平留白由本页面各区块自理 (Hero 背景图需贴屏幕边缘出血), 不在滚动容器上统一加
    val pad = layoutParams.contentHorizontalPadding
    // TMDB 横版背景图, 三态: 结果未出时 Hero 不放任何图并按"有图"样式排版 (等待,
    // 常见情形图直接淡入零跳变); 确认无图才回退到竖版封面. 若直接用 null 当加载中,
    // 每次进页都会先闪一下回退布局再切到有图, 视觉上像页面跳变.
    //
    // 首帧初值取进程内热缓存 (TmdbImageService.peekBackdropUrl): 上一个页面 (探索/搜索/
    // 时间表) 聚焦这张卡时就已经查过同一条目, 结果同步可读. 拿到就等于**首帧即有图** ——
    // 那张图还在 Coil 内存缓存里, Hero 一进场就是满的; 下面的 flow 仍照常收, 只是从
    // "决定首屏长什么样"退化成"后台校正". 热缓存没有 (冷启/别处进来) 时行为与从前一致.
    val tmdbImageService = remember { GlobalKoin.get<TmdbImageService>() }
    var backdropResolved by remember(state) {
        mutableStateOf(!videoBackground && tmdbImageService.peekBackdropResolved(state.subjectId))
    }
    var tmdbBackdropUrl by remember(state) {
        mutableStateOf(if (videoBackground) null else tmdbImageService.peekBackdropUrl(state.subjectId))
    }
    LaunchedEffect(state) {
        // 视频背景模式不放背景图, 不必发起 TMDB 请求
        if (videoBackground) return@LaunchedEffect
        state.tmdbBackdropUrlFlow.collect {
            tmdbBackdropUrl = it
            backdropResolved = true
        }
    }
    // 无 TMDB 横版图时的回退: 拿竖版封面当全屏背景 (Crop 默认居中 = 取海报中间那条横带).
    // 封面用 Bangumi 的 l 档, 即上传原图 (实测 1400~2700 px 宽), 4K 面板上放大 1.4~2.7 倍,
    // 压着 scrim 与底缘渐隐看不出来; 更高清晰度没有来源 (c/m 档是 150/100 px 缩略图,
    // /r/<宽>/ 缩放只认 100~1200 几档宽度 (见 BangumiCoverThumbnail), 放不大原图, TMDB 那边本项目只取 backdrop 不取 poster).
    //
    // 关键: 回退后**排版与有图时完全一致** —— 标题白字浮在图上, 简介留给"作品信息"子页,
    // 右侧不再单独摆一张竖版封面 (原先那套"无图版式"只在连封面也没有时才出现).
    // 只在 backdropResolved 之后才用它, 否则会先闪一下封面再被 TMDB 图换掉.
    val heroBackdropUrl = tmdbBackdropUrl
        ?: info.imageLarge.takeIf { backdropResolved && it.isNotBlank() }
    // 放大转场 (TvHeroZoomHandoff.Session): 导航那一刻若判定会放大, 放大由 TvHeroZoomLayer 那一层画 —— 它挂在占位页 /
    // 真页的切换之外, 两者切换时不重建. 本页在会话进行中: 底色透明、渐变底不画、自己的背景图组合着但不显示 (提前把
    // 位图加载好), 只画大标题 (跟着会话进度从列表页的位置平移过来) 与侧边栏; 放大到位且自己的背景图已就位时接手 ——
    // 同一张图同一位置, 那一层撤掉, 其余内容一次性出现 (放大的是另一张图时先淡入换图, 见 handoff). 首屏那几个几百毫秒的
    // 组合帧因此都落在放大之后.
    val zoomSession = TvHeroZoomHandoff.session
        ?.takeIf { !videoBackground && it.subjectId == state.subjectId && it.detailsUrl == heroBackdropUrl }
    val underZoom = zoomSession != null
    // 首屏的标题 logo (设置里开了才有, 见 TvHeroTitleLogo); 放大进来时会话里带着列表页那张, 热表还没落表也先用它.
    // 有 logo 时原名不放首屏, 挪到第二页的标题下面
    val titleLogo = if (videoBackground) null else rememberTvTitleLogo(state.subjectId, info.name) ?: shownTvTitleLogo(zoomSession?.titleLogo)
    val enteredWithZoom = remember { underZoom }
    val abortFade = rememberTvZoomAbortFade(
        zoomPathChosen = remember { TvHeroZoomHandoff.session?.subjectId == state.subjectId },
        zoomSession = zoomSession,
    )
    var revealed by remember { mutableStateOf(!enteredWithZoom) }
    // 首屏信息带的出现 (淡入 + 上移): 放大进来时搭好才起步, 见 TvDetailsBodyRise
    val bodyRise = remember { TvDetailsBodyRise(shown = !enteredWithZoom) }
    var ownBackdropLoaded by remember { mutableStateOf(false) }
    // 换图接手 (放大的是列表页的单集剧照, 本页是整部背景): 自己的背景图在放大层上淡进来, 进度只在绘制里读
    var crossFading by remember { mutableStateOf(false) }
    val crossImageAlpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // 会话在但对不上本页 (背景图 URL 变了等): 放弃这次放大, 本页照常画
        val s = TvHeroZoomHandoff.session
        if (s != null && zoomSession == null) {
            zoomLogger.info { "Details entry: zoom abandoned (session doesn't match details page), fade in" }
            TvHeroZoomHandoff.endSession(s)
        }
    }
    // 接手: 放大到位 + 自己的背景图已加载 (以 alpha 0 组合着, 位图就在内存里; 显示与撤层落在同一帧).
    // 会话一结束 (接手 / 放弃 / 看门狗) 就放行其余内容
    LaunchedEffect(zoomSession) {
        val s = zoomSession
        if (s == null) {
            if (enteredWithZoom) revealed = true
            return@LaunchedEffect
        }
        snapshotFlow { s.t >= 1f && ownBackdropLoaded }.first { it }
        // 从这里起由本页结束会话: 放大层的收场兜底 (TV_HERO_ZOOM_HANDOFF_GRACE_MILLIS) 不要插进来
        s.handingOver = true
        if (s.url != s.detailsUrl && !s.swapped) {
            // 放大的是另一张图、途中没压暗换过来 (起跑时详情页那张还没加载好): 先把自己的图淡进来再撤层, 不硬换. 首屏以下区块那几个
            // 重组帧因此落在淡入之后, 不卡这一段
            crossFading = true
            crossImageAlpha.animateTo(1f, tween(TV_HERO_ZOOM_CROSS_IMAGE_FADE_MILLIS))
        }
        // 接手那一帧要重组 (底色、背景图、渐变底一起换), 等首屏信息带升到位再做, 不卡在上移途中
        snapshotFlow { bodyRise.done }.first { it }
        // 缩回已经开始 (放大到位那一刻按了返回): **不结束会话** —— 会话一结束 covering 就为假, 而缩回层还在等图
        // 与帧头 (最多 150ms), 这段窗口里本页会整页露出来 (首屏按钮都在), 随即被缩回层盖掉 = 闪一下
        // (用户 2026-09-16). 会话改由缩回层上屏那一刻结束 (见 TvHeroZoomHandoff.armShrink).
        if (TvHeroZoomHandoff.shrink?.fromSession === s) return@LaunchedEffect
        TvHeroZoomHandoff.endSession(s)
    }
    // 首屏信息带 (副标题 / 圆钮 / 播放按钮 / 标签 / 评分) 先组合好、画过一帧 (不透明度 0), 再淡入上移 (见 TvDetailsBodyRise). 什么时候组合:
    // 图原地不动的进法 (Session.inPlace) 本页一搭好就接着来, 画面停在那张整屏图上; 图在放大的, 等放大到尾段 —— 尾段已在减速,
    // 这一帧停在那里几乎看不出来 (见 TV_HERO_ZOOM_TAIL_T). 与本页首次组合错开一帧, 两份重活不叠在一帧
    var bodyEarly by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val s = zoomSession ?: return@LaunchedEffect
        // revealed: 会话半路没了 (放弃 / 看门狗), 信息带跟着整页一起组合
        if (!s.inPlace) snapshotFlow { s.t >= TV_HERO_ZOOM_TAIL_T || revealed }.first { it }
        withFrameNanos { }
        bodyEarly = true
        // 第一帧组合、排版、首次录制; 第二帧开头它已经画完
        withFrameNanos { }
        withFrameNanos { }
        s.bodyReady = true
        bodyRise.run()
    }
    // 接手后先只组合首屏 (hero 信息带), 首屏以下的区块推迟, 按往下翻的先后**分段**放出 (见 TvDetailsSection.stage): 1 选集页 /
    // 2 角色 / 3 制作人员 / 4 评价 / 5 关联条目. 一次组合整页是进详情页最长的那一帧 (首屏看不见的区块占大半), 正撞在"停稳后第一下
    // 按键"上. 每段是一帧: 人物行、关联行是原生横滑行, 建卡、绑定、排版都落在这一帧里, 所以各占一段. 放完一段让出
    // TV_DETAILS_SECTION_STAGE_GAP_MILLIS 再放下一段 —— 一帧接一帧地放, 主线程就是连着几百毫秒不空, 期间的按键与动画全排在后面.
    // 导航已经要到后面的区块 (sectionsDemand, 方向键跨区块送焦时登记) 时不等, 一帧一段直接放到那里; 没有内容的段不让出.
    // 选集卡的上缘露在首屏底部 (episodesPeek), 所以第 1 段不让出, 信息带一停稳就放; 它升到位之前也不放第 2 段 (peekRising), 免得升到一半顿一下.
    // 其余区块都在首屏之下, 晚出现看不见; 人物页没轮到的那一排先放等高骨架, 布局不跳.
    // 区块组合出来之前按的下键由首屏信息带扣住, 选集页出来再把焦点送过去 (focusEpisodesWhenReady).
    // 不分档, 也不分进入方式 (常规进页同样分段).
    // 最后一个真正持有过焦点的区块 (各区块 onFocused 上报). 两个用途: 返回键三级分层 (见下方
    // BackHandler 处的长注释) + **跨页返回时的落点恢复** (见下方进页 effect).
    // rememberSaveable 存 ordinal: 跳到全屏页时本页被 NavHost 销毁, 枚举本体在 commonMain 里
    // 没有默认 Saver.
    var backLevelOrdinal by rememberSaveable { mutableIntStateOf(TvDetailsSection.HERO.ordinal) }
    // 进页那一刻的快照: 非 HERO = 这是"返回本页"且离开前焦点在海报页以外的区块.
    // null = 新进本页 (或离开前就在海报页), 走原来的"落在海报页"路径.
    // 快照不登记读: remember 的初值块在组合里跑, 读了就订阅到本页 (直到本页下一次重组), 其间换页写层级会让整页重组一遍
    // (数据全从缓存来、首帧之后本页不再重组时就是第一次换页)
    val restoreSection = remember {
        Snapshot.withoutReadObservation { TvDetailsSection.entries[backLevelOrdinal] }
            .takeIf { it != TvDetailsSection.HERO }
    }

    // 跨区块纵向导航路由 (见 [TvDetailsSectionNav]): 区块边缘元素的 上/下 键显式
    // 送焦点到相邻区块, 落点/存在性解析全在路由内, 每次组合从头登记.
    val sectionNav = remember { TvDetailsSectionNav() }
    // 返回本页 (离开前在首屏以外的区块, 见 restoreSection) 时不分段, 首屏以下一次组合完: 分段的头几帧只有首屏, 内容不够高,
    // rememberScrollState 恢复的滚动量被压进首屏 (离开时在末页, 回来实测只剩 16px), 于是先画出第一页, 焦点落定后再翻回去
    // (用户 2026-09-28: 关联条目返回一瞬间显示第一页). 返回时首屏本来就不该露出来, 分段省下的那点首帧开销换来的是一次闪屏加一次换页过渡
    var sectionsReady by remember { mutableStateOf(restoreSection != null) }
    var sectionsStage by remember { mutableIntStateOf(if (restoreSection != null) SECTIONS_STAGE_LAST else 0) }
    // 方向键已经要去的区块所在的段 (见 TvDetailsSectionNav.send): 大于 sectionsStage 时分段不再让出
    var sectionsDemand by remember { mutableIntStateOf(0) }
    var focusEpisodesWhenReady by remember { mutableStateOf(false) }
    // 选集卡那一行的原生实现; null = 用轮播自带的 Compose 行
    val episodeRow = tvEpisodeRowContent
    // 首屏底部露着选集卡的上缘 (见 TvDetailsEpisodesPeek). 触屏上页面跟着手指滚, 各页都在自己的位置上, 不这么画
    val episodesPeek = !videoBackground && episodeRow != null && !LocalTvTouchInputEnabled.current
    // 露出来的那一截正在往上升 (见 TvDetailsPager.showPeek)
    var peekRising by remember { mutableStateOf(false) }
    LaunchedEffect(revealed) {
        if (!revealed) return@LaunchedEffect
        // 首屏信息带还在往上走: 等它停稳再放, 否则每段那一帧都会让它顿一下. 已经按了下键的不等
        snapshotFlow { bodyRise.done || sectionsDemand > sectionsStage }.first { it }
        // 缩回已经开始: 本页正在离场 (快速路径下只是藏着, 组合还在), 这几帧的区块组合全是白干, 而且恰好落在缩回起步的
        // 那几帧上 —— "刚放大完成就立刻返回"正是这条路 (2026-09-16 审查). 预画早就有同一道闸, 这里补齐
        // **每一阶段都重查**: 只在开头查一次的话, 查过之后用户才按返回, 后面两帧的区块组合照样跑进缩回动画里.
        //
        // **等它结束, 不是就此放弃** (2026-09-19): 快速路径下缩回不销毁本页, 只是藏起来, 组合还在 —— 早先三处
        // `return` 一旦被缩回撞上, 这个一次性 effect 就再也不会重跑 (key 只有 revealed, 而 revealed 不会再变),
        // 阶段永久停在 0/1/2, 藏着的那份少了首屏以下的区块; 用户再进同一条目看到的就是半截页面.
        // 改成按阶段推进的循环: 缩回期间挂起在 shrinking 上, 结束 (或中途被取消) 后接着把剩下的阶段补完.
        while (sectionsStage < SECTIONS_STAGE_LAST) {
            snapshotFlow { TvHeroZoomHandoff.shrinking }.first { !it }
            // 上一帧 (接手那一帧 / 上一段放出的那一帧, 组合与排版都在里面) 画完才开始让出: 从改状态那一刻就计时的话, 那一帧本身
            // 就吃掉了大半让出时间, 两段照样首尾相接
            withFrameNanos { }
            val peekNext = episodesPeek && sectionsStage + 1 == TvDetailsSection.EPISODES.stage
            if (!peekNext && sectionsDemand <= sectionsStage && sectionNav.stageHasContent(sectionsStage)) {
                withTimeoutOrNull(TV_DETAILS_SECTION_STAGE_GAP_MILLIS) {
                    snapshotFlow { sectionsDemand > sectionsStage }.first { it }
                }
                snapshotFlow { !peekRising || sectionsDemand > sectionsStage }.first { it }
                withFrameNanos { }
            }
            // 让位后又开始缩回: 回到上面继续等, 这一帧不推进
            if (TvHeroZoomHandoff.shrinking) continue
            sectionsReady = true
            sectionsStage++
        }
    }
    // 看门狗: 无论如何 (图没到 / 接手条件凑不齐) 都在限时内放行, 别让页面停在只有标题的状态
    LaunchedEffect(Unit) {
        if (revealed) return@LaunchedEffect
        delay(TV_HERO_REVEAL_WATCHDOG_MILLIS)
        zoomSession?.let { TvHeroZoomHandoff.endSession(it) }
        revealed = true
    }
    // TMDB 分集缩略图 (episodeId -> URL); 无图的集回退纯文字卡
    val tmdbEpisodeStills by state.tmdbEpisodeStillsFlow.collectAsStateWithLifecycle(emptyMap())
    // 各集播放进度 (episodeId -> 0..1), 选集卡片底部进度条
    val playProgress by state.playProgressFlow.collectAsStateWithLifecycle(emptyMap())
    // TMDB 分集时长 (episodeId -> 分钟), 聚焦集信息行右侧
    val episodeRuntimes by state.tmdbEpisodeRuntimesFlow.collectAsStateWithLifecycle(emptyMap())
    // TMDB 本地化分集简介 (episodeId -> 简介), 排在 Bangumi 简介前展示
    val episodeOverviews by state.tmdbEpisodeOverviewsFlow.collectAsStateWithLifecycle(emptyMap())
    // TMDB 集名 (episodeId -> 集名), 只有非中文界面有, 见 tvEpisodeName
    val episodeNames by state.tmdbEpisodeNamesFlow.collectAsStateWithLifecycle(emptyMap())
    // 非中文界面的 TMDB 标题与简介写进共享表: 本页各处标题 (见 SubjectInfo.tvTitle)、回到海报墙后的卡片都用它
    SyncTvTmdbSubjectText(state)
    val displaySummary = rememberTvDetailsDisplaySummary(state, info)
    val scrollState = rememberScrollState()
    // 分页驱动器: 滚动量是"当前页起点 + 页内露出"的派生值, 整页只有它一个写者 (见 TvDetailsPager).
    // 换页的过渡见 TvDetailsPageSwap.
    val backdropFadePx = with(LocalDensity.current) { HERO_BACKDROP_FADE_DISTANCE.toPx() }
    val risePx = with(LocalDensity.current) { TV_HERO_SWAP_RISE.toPx() }
    val episodesPeekPx = with(LocalDensity.current) { TV_DETAILS_EPISODES_PEEK_HEIGHT.toPx() }
    val episodesTravelPx = with(LocalDensity.current) { TV_DETAILS_EPISODES_CARDS_TRAVEL.toPx() }
    val pager = remember(scrollState, backdropFadePx, risePx, videoBackground, episodesPeek, episodesPeekPx, episodesTravelPx) {
        TvDetailsPager(
            scrollState,
            backdropFadePx,
            risePx,
            transitions = !videoBackground,
            peek = if (episodesPeek) TvDetailsEpisodesPeek(TvDetailsSection.HERO.page, TvDetailsSection.EPISODES.page) else null,
            peekPx = episodesPeekPx,
            peekTravelPx = episodesTravelPx,
            // 恢复到离开时的区块: 那时露出来的那一截已经在了
            peekShown = restoreSection != null,
        )
    }
    LaunchedEffect(pager) { pager.run() }
    // 触屏设备上手指滑动松手吸附到页起点, 停下的那一页照遥控器翻页的口径记进翻页器并送焦 (电视上为 null, 见 TvDetailsTouchSnap)
    val touchSnap = rememberTvDetailsTouchSnap(
        scrollState,
        pages = { pager.touchSnapPages { sectionNav.firstPresentOn(it) != null } },
        onSettled = { page, scroll ->
            if (pager.settleAt(page, scroll)) sectionNav.firstPresentOn(page)?.let { sectionNav.send?.invoke(it, false) }
        },
    )

    // 动作面板「刷新本页」: 无视一小时的缓存新鲜度重取这个条目 (收藏状态/评分/短评/分集).
    // 在 bgm 网页或另一台设备上改完再回到这页时, 本地那份要等过期才对齐 —— 这是唯一的即时出口.
    // 内嵌变体 (播放器里的介绍页) 不注册: 那边的动作面板归播放器管.
    if (!videoBackground) {
        val collectionRepository = remember { GlobalKoin.get<SubjectCollectionRepository>() }
        val subjectId = state.subjectId
        val refreshScope = rememberCoroutineScope()
        TvPageRefreshHandler {
            refreshScope.launch { collectionRepository.refreshSubjectCollection(subjectId) }
        }
    }

    // Hero 标签墙的状态: rememberSaveable 跨"点击标签→搜索→返回"保留 —
    // 返回本页时浏览模式不变, 焦点直接恢复到最后聚焦的那个标签上 (restorePending 标记)
    var tagsBrowseMode by rememberSaveable { mutableStateOf(false) }
    var focusedTagIndex by rememberSaveable { mutableStateOf(-1) }
    var tagsRestorePending by rememberSaveable { mutableStateOf(false) }

    // 统一事件式焦点调度器: 进页 / 返回分层 / 弹层关闭 / 跨页恢复都只登记目标 key;
    // 节点未组合时请求悬挂到锚点 attach, 用户导航则在页面根取消在途请求.
    val anchors = rememberTvFocusScope()
    // 从「订阅详情」圆钮离开的, 回来焦点还给它 (进页、返回本页两处落点都先问它)
    val subscribeDetailReturn = rememberTvSubscribeDetailReturn(state.subjectId, anchors)
    // 只在本页还是前台时才兑现"回选集条" (内嵌变体的前台信号 = 播放器在栈顶且 layer 是详情层,
    // 见 TvEpisodeScreen): 详情层退场还要淡出 500ms, 期间子树若仍持焦, 每个上键都会再唤一次
    // 选集条 (2026-08-28 真机日志: 选集条收起后又自己弹出). 消费掉即可 —— 焦点落点由播放器侧
    // 的补发负责, 这里不用管.
    val exitTopForeground = LocalPageIsForeground.current
    sectionNav.onExitTop = onVideoBackgroundExitUp?.let { exitUp ->
        { if (exitTopForeground.value) exitUp() }
    }
    sectionNav.register(
        TvDetailsSection.HERO,
        if (videoBackground) anchors.episodesSummary else anchors.heroPlay,
    )
    sectionNav.register(TvDetailsSection.EPISODES, anchors.episodesCarousel)
    // 这三个区块原来只有 sectionNav 自己的请求器 (方向键路由用). 跨页返回要把焦点送回它们,
    // 而"送焦点"必须走等待锚点附着并确认真实到位的作用域 (返回时分页数据可能还没到, 区块
    // 那几帧不存在, 单发 requestFocus 会静默失败) —— 于是两边
    // 共用同一枚请求器: 这里注册, 区块容器照旧挂 sectionNav.entry(...)
    sectionNav.register(TvDetailsSection.CHARACTERS, anchors.charactersSection)
    sectionNav.register(TvDetailsSection.STAFF, anchors.staffSection)
    sectionNav.register(TvDetailsSection.BELOW, anchors.belowSection)
    sectionNav.register(TvDetailsSection.REVIEWS, anchors.reviewsSection)
    sectionNav.setPresent(TvDetailsSection.HERO, true)
    sectionNav.setPresent(TvDetailsSection.EPISODES, !videoBackground)
    // 人物页 (角色 / 制作人员) 两排各自的数据状态 (见 TvPeopleRowState). 还在路上的那一排照样算存在: 它这时是一排占位格,
    // 接得住焦点 —— 数据在路上的那零点几秒 (慢网络上几秒) 若把它当成不存在, 选集页按下会越过人物页直接落到评价.
    // 确认没有的那一排不组合 (持着焦点时例外, 见下面的交接), 存在性同它
    val charactersRowState = tvPeopleRowState(exposedCharacters?.itemCount ?: 0, totalCharactersCount)
    val staffRowState = tvPeopleRowState(exposedStaff?.itemCount ?: 0, totalStaffCount)
    sectionNav.setPresent(TvDetailsSection.CHARACTERS, !videoBackground && charactersRowState != TvPeopleRowState.EMPTY)
    sectionNav.setPresent(TvDetailsSection.STAFF, !videoBackground && staffRowState != TvPeopleRowState.EMPTY)
    // 两排此刻是否持焦 (各自的焦点组上报)
    var charactersRowFocused by remember { mutableStateOf(false) }
    var staffRowFocused by remember { mutableStateOf(false) }
    sectionNav.setPresent(
        TvDetailsSection.BELOW,
        // 与该区块的组合条件一致 (无内容不组合). 评价已挪到自己那一页, 不再算进这里
        related.itemCount > 0,
    )
    sectionNav.setPresent(TvDetailsSection.REVIEWS, !videoBackground && comments.itemCount > 0)
    // 区块 -> 进入落点锚点. **唯一一份**: 进页恢复、焦点补救、跨区块方向键三处共用 (原来抄了两份).
    val anchorFor: (TvDetailsSection) -> TvDetailsFocusAnchor = { section ->
        when (section) {
            // 选集页: 有轮播就回轮播 (行内 focusRestorer 落到上次那张卡), 否则回简介块
            TvDetailsSection.EPISODES ->
                if (videoBackground || episodes.isEmpty()) TvDetailsFocusAnchor.EPISODES_SUMMARY
                else TvDetailsFocusAnchor.EPISODES_CAROUSEL

            TvDetailsSection.CHARACTERS -> TvDetailsFocusAnchor.CHARACTERS_SECTION
            TvDetailsSection.STAFF -> TvDetailsFocusAnchor.STAFF_SECTION
            TvDetailsSection.BELOW -> TvDetailsFocusAnchor.BELOW_SECTION
            TvDetailsSection.REVIEWS -> TvDetailsFocusAnchor.REVIEWS_SECTION
            TvDetailsSection.HERO ->
                if (videoBackground) TvDetailsFocusAnchor.EPISODES_SUMMARY else TvDetailsFocusAnchor.HERO_PLAY
        }
    }
    // 恢复落点 (进页 / 焦点补救): 人物页的区块会变 —— 某一排确认没有时不组合, 两排都没有时整页没了, 照记住的区块送会悬挂到
    // 被全局兜底抢先 (侧边栏). 按此刻还在的算 (同页的另一排, 再往下, 再往上)
    val restoreAnchorFor: (TvDetailsSection) -> TvDetailsFocusAnchor = { section ->
        anchorFor(if (section.page == TvDetailsSection.CHARACTERS.page) sectionNav.presentOrNearest(section) else section)
    }
    // 从下面一个区块按上来的落点: 内嵌介绍页落在页底 —— 有评价落评价, 没有落左列的评分. 它的进入落点 (简介的展开按钮) 在页顶,
    // 与下面的关联条目隔着整面标签墙. 关联条目是原生行, Compose 只知道整行的框、不知道聚焦的是哪张卡, 按位置挑不可靠, 所以落点固定
    val anchorFromBelow: (TvDetailsSection) -> TvDetailsFocusAnchor = { section ->
        if (videoBackground && section == TvDetailsSection.HERO) {
            if (comments.itemCount > 0) TvDetailsFocusAnchor.REVIEWS_SECTION else TvDetailsFocusAnchor.EMBEDDED_RATING
        } else {
            anchorFor(section)
        }
    }
    // 跨区块方向键的送焦也走调度器 (见 TvDetailsSectionNav.send); 目标区块还没放出时登记它所在的段, 分段不再让出、直接放到那里
    sectionNav.send = { section, fromBelow ->
        if (section.stage > sectionsDemand) sectionsDemand = section.stage
        anchors.request(if (fromBelow) anchorFromBelow(section) else anchorFor(section))
    }
    sectionNav.stepping = { pager.isStepping }
    sectionNav.page = { pager.displayedPage ?: -1 }
    // 换页闸期间按的那一下**推迟**到闸开再跑 (见 TvDetailsSectionNav.defer), 只保留最后一次:
    // 闸是为了"一页一页地走", 不是吃掉输入 (用户 2026-09-16 "连按两下第二下都被吞")
    val stepScope = rememberCoroutineScope()
    val pendingStep = remember { mutableStateOf<Job?>(null) }
    val deferStep = remember(pager) {
        { block: () -> Unit ->
            pendingStep.value?.cancel()
            pendingStep.value = stepScope.launch {
                delay(pager.stepRemaining)
                block()
            }
        }
    }
    sectionNav.defer = deferStep
    // 返回键的一步 (闸推迟后要原样重跑, 故做成可重入的 lambda; 内容在下面两个 BackHandler 都声明完之后填,
    // 它要用到那边的缩回 / 导航状态). 键到达时组合早已跑完, 不会读到占位值
    val backStep = remember { mutableStateOf({}) }

    // 标签墙跨页恢复目标 (进页那一刻的快照; -1 = 无, 不登记读, 同 restoreSection). 菜单开着离开的情形由菜单自理.
    val tagRestoreIndex = remember {
        Snapshot.withoutReadObservation {
            if (tagsRestorePending && !tagsBrowseMode && focusedTagIndex >= 0) focusedTagIndex else -1
        }
    }

    // 进入页面时初始焦点给 Hero 区的播放按钮.
    // 过去初始焦点由左上角返回按钮提供, 该按钮在 TV 上已移除.
    // 例外: 从标签跳转的搜索页返回时, 恢复到离开前聚焦的标签.
    LaunchedEffect(Unit) {
        // 标签菜单开着离开的: 菜单重新展开后自理初始焦点 (Popup 独立焦点域)
        if (tagsRestorePending && tagsBrowseMode) return@LaunchedEffect
        val target = subscribeDetailReturn.landing() ?: when {
            tagRestoreIndex >= 0 -> TvDetailsFocusAnchor.TAG_WALL

            // 返回本页且离开前在海报页以外的区块: 焦点回那个区块.
            // 区块入口请求器与 sectionNav 共用 (见上方 register), 送焦点走事件驱动的锚点调度器 ——
            // 返回时区块的存在性还取决于分页数据 (那几帧可能还没 present 出来), 单发 requestFocus
            // 会静默失败
            restoreSection != null -> restoreAnchorFor(restoreSection)

            // 播放器内嵌变体: 首屏是介绍页 (选集条已移入播放器控制层, 不在本页),
            // 进入焦点给简介块 ("暂无信息"兜底保证恒可聚焦)
            videoBackground -> TvDetailsFocusAnchor.EPISODES_SUMMARY

            else -> TvDetailsFocusAnchor.HERO_PLAY
        }
        // 新进本页才把滚动归零: 返回本页时 rememberScrollState 恢复的正是离开时的位置, 而焦点
        // 也回同一个区块 —— 两头一致, 全程没有可见位移.
        //
        // (原先无条件归零是为了消掉另一种回跳: 位置恢复到旧区块、焦点却给海报页, 于是先显示
        //  旧位置再滑回顶部. 现在焦点跟着位置一起恢复, 这个理由不成立了.)
        if (restoreSection == null) scrollState.scrollTo(0)
        anchors.request(target)
        if (tagRestoreIndex >= 0) tagsRestorePending = false
    }

    // 当前该落在哪个区块 (按最后一个真正持焦的区块算), 下面两处补救共用.
    // **必须包 rememberUpdatedState**: 两个消费者都在 LaunchedEffect(Unit) / 一次性挂接的
    // 回调里, 直接捕获会把首次组合的闭包冻结住 —— episodes 永远是进页时的空列表, 于是补救
    // 把焦点送往 EPISODES_SUMMARY 这种"只在没分集时存在"的锚点, 悬挂到被全局兜底抢先
    // (2026-08-26 真机日志: 补落点 EPISODES_SUMMARY 时 episodes 明明已经 12 了).
    val currentFocusAnchor by rememberUpdatedState {
        subscribeDetailReturn.landing() ?: when {
            // 从标签跳搜索页回来的那一次: 与进页落点同一个判据, 回到离开前那个标签而不是播放按钮
            // (只在还没离开海报区块时算数; 人往下走过就按区块来)
            tagRestoreIndex >= 0 && backLevelOrdinal == TvDetailsSection.HERO.ordinal ->
                TvDetailsFocusAnchor.TAG_WALL

            else -> restoreAnchorFor(TvDetailsSection.entries[backLevelOrdinal])
        }
    }

    // **组合活过一次导航时补落点**: 详情页可经标签/关联条目无限嵌套, 一路返回回来时 Nav3 常常
    // 保留着本页的组合 —— 上面那个 `LaunchedEffect(Unit)` 于是**一次都不会重跑**, 页面没有登记
    // 任何落点请求, 而焦点在被盖住期间早就没了.
    //
    // 后果不是"没有焦点"而是"焦点跑到侧边栏": 全局兜底往页面打的是一次无方向 requestFocus,
    // Compose 把 Enter 转成 Right 从**最左**做二维搜索, 最左正是本页左缘那条 overlay 导航栏,
    // 它一持焦就展开 —— 用户看到的是"返回后侧边栏自己弹出来", 按一下右键才回得来.
    //
    // 判据: 这条路径下 `TvFocusScope: 送焦请求悬挂` 一条都不会打 —— 请求压根没登记, 不是引擎
    // 没送到. 搜索/时间表/追番三页早就装了这个, 详情页是漏的那个.
    OnReturnToForeground("subject-details") {
        // 标签菜单开着离开的: 菜单重新展开后自理初始焦点 (Popup 独立焦点域), 同进页效应
        if (tagsBrowseMode) return@OnReturnToForeground
        // 不必判"焦点是不是已经在目标上": request() 对已真实持焦的目标是空操作, 不会抢
        anchors.request(currentFocusAnchor())
    }

    // **整页焦点丢了就立刻自己补**, 与搜索页同一套. 上一处只管"回到前台"那一个时刻, 而真机
    // 日志逮到的是后半段: 落点请求把焦点**成功**送到了标签墙 (`锚点获焦 key=TAG_WALL`), 0.58 秒
    // 后焦点却凭空没了 —— 且**没有任何失焦回调**. 焦点正常移走一定有回调, 没有回调就只能是
    // "节点被销毁把焦点带走了": Compose 清焦点时既不交给焦点祖先也不改派 (见
    // FocusTargetNode.onReset). 于是本页一个焦点都没有, 又走上面那条"跑到侧边栏"的老路.
    //
    // 锚点那层救不了这个: TAG_WALL 锚点挂在标签墙容器上, 被销毁的是容器**内部**的那个标签,
    // 容器还在 -> onAnchorDetached 不触发 -> TvFocusScope 仍以为本页持着焦.
    //
    // 只在"整页 hasFocus 由真变假"这一个事件上补一次, 不轮询; 页面不在前台时不补 —— 那是别的
    // 页面的焦点, 抢过来正是这套框架最该避免的事.
    var pageHasFocus by remember { mutableStateOf(false) }
    var pageHadFocus by remember { mutableStateOf(false) }
    val pageIsForeground = LocalPageIsForeground.current
    LaunchedEffect(Unit) {
        snapshotFlow { pageHasFocus }.collect { has ->
            if (has) {
                pageHadFocus = true
                return@collect
            }
            // 还没进过焦点: 那是进页那一次, 落点归进页效应管, 不是"丢了"
            if (!pageHadFocus || !pageIsForeground.value || tagsBrowseMode) return@collect
            anchors.request(currentFocusAnchor())
        }
    }

    // 人物页某一排确认没有 (总数为 0) 时先把焦点交出去, 这一排再撤: 焦点停在它的占位格上 (数据在路上时从选集页按下来的),
    // 或本页还没有焦点、记着的正是这一排 (跨页返回的落点请求在等它附着, 而它不会再组合了). 送往还在的那一排, 两排都没有就是
    // 最近的区块 (评价 / 关联条目, 再没有就回选集页). 持焦的节点直接拆掉时系统会把焦点改派到页面别处 (模拟器实测落进末页的
    // 关联条目), 不经本页的补救.
    // 两排的持焦状态在效应里经 snapshotFlow 读, 不作效应的键: 焦点进出人物页 (翻页) 时只重跑这段判断, 不重组整页.
    // 效应跨多次组合存活, 落点按此刻的 anchorFor 算 (它捕获的选集列表会晚到)
    val peopleRowAwaited: (TvDetailsSection) -> Boolean = { section ->
        !pageHasFocus && pageIsForeground.value && backLevelOrdinal == section.ordinal
    }
    val currentAnchorFor by rememberUpdatedState(anchorFor)
    val charactersRowEmpty = !videoBackground && charactersRowState == TvPeopleRowState.EMPTY
    LaunchedEffect(charactersRowEmpty) {
        snapshotFlow { charactersRowFocused }.collect { focused ->
            if (charactersRowEmpty && (focused || peopleRowAwaited(TvDetailsSection.CHARACTERS))) {
                anchors.request(currentAnchorFor(sectionNav.presentOrNearest(TvDetailsSection.CHARACTERS)))
            }
        }
    }
    val staffRowEmpty = !videoBackground && staffRowState == TvPeopleRowState.EMPTY
    LaunchedEffect(staffRowEmpty) {
        snapshotFlow { staffRowFocused }.collect { focused ->
            if (staffRowEmpty && (focused || peopleRowAwaited(TvDetailsSection.STAFF))) {
                anchors.request(currentAnchorFor(sectionNav.presentOrNearest(TvDetailsSection.STAFF)))
            }
        }
    }

    // 返回键分层, 三级: 选集页之下的区域 (角色/制作人员/关联条目...)
    // 按返回先回到选集卡片; 选集页内按返回回到最顶上的海报页 (焦点回播放按钮);
    // 海报页再按返回才真正退出详情页. 纵向滚动均由聚焦驱动 (焦点进入哪一页, 见 TvDetailsPager).
    // 弹窗/阅读模式等自行消费返回键的场景优先级更高, 不会走到这里.
    //
    // 层级用"最后一个真正持有过焦点的区块"记忆 (各区块 onFocused 上报), 不读瞬时焦点, 也不读
    // 滚动位置, 因为这两个量在过渡期间都会说谎:
    //  - 焦点"不在页面任何地方"是独立状态 (弹窗是独立窗口, 开着期间宿主无焦点元素; 关闭后
    //    归还也要好几帧), 不能和"焦点在别处"合并 —— 合并后关弹窗那一下会被判成"在选集页
    //    下方", 于是把用户往下送回卡片, 白吃一次按键;
    //  - 滚动是动画量, 一次返回按下后仍 > 0 好几百毫秒, 而焦点已经落到上一层, 期间再按返回
    //    就会读到"层级在下方"这种不存在的组合, 表现为连按两次又回到原地.
    // (簿记本体 backLevelOrdinal 声明在页面顶部, 进页 effect 要读它)
    // 层级同样以**显示页**为准, 理由与方向键那处一样 (见 TvDetailsSectionNav.originOf): 返回键自己那句
    // `pager.goTo(HERO.page)` 只改页不改层级, 而层级要等焦点落到 hero、它的 onFocusChanged 才更新 ——
    // 中间这一段画面已在第一页而层级还说"在选集页", 于是再按一下返回又走一遍"回第一页"(原地不动),
    // 得按第三下才退得出去. 用 derivedStateOf 收窄: 换页每次都写 current, 只有层级真的变了才失效; 而层级每翻一页都会变,
    // 所以组合里只在两处 BackHandler 各自的小作用域里读 (见 TvScopedBackHandler), 不在页面函数体里读 —— 否则每翻一页整页重组一遍
    val backLevel by remember(pager) {
        derivedStateOf {
            val remembered = TvDetailsSection.entries[backLevelOrdinal]
            val shown = pager.displayedPage
            if (shown == null || remembered.page == shown) remembered
            else TvDetailsSection.entries.first { it.page == shown }
        }
    }
    // 选集整页的简介是否渲染了展开按钮 (即简介被截断了): 决定卡片上键要不要指向它
    var summaryExpandPresent by remember { mutableStateOf(false) }
    TvScopedBackHandler({ backLevel != TvDetailsSection.HERO }) {
        // 上一层还没走完就吞掉这一下: 与方向键同一道闸 (见 TvDetailsPager.isStepping). 返回键走的是自己的分层
        // 逻辑, 不经过 TvDetailsSectionNav, 所以那边的闸管不到它 —— 连按返回照样一路盖掉过渡, 中间层看不见
        // (用户 2026-09-16: "返回键似乎没有限流"). 这里只管**节奏**, 分层规则一行没动.
        if (pager.isStepping) deferStep { backStep.value() } else backStep.value()
    }
    // 放大进来、列表页还没被移出组合时按返回: 缩回列表页 hero 框再回去 (TvHeroZoomHandoff.Shrink, 由 TvHeroShrinkLayer 等图
    // 上屏后出栈); 缩不了 (列表页已离场 / 换过图) 就照常出栈淡出. 只在首屏层级, 与上一条互斥
    val navigator = LocalNavigator.current
    // 放大进来的这个导航条目 (记在条目上, 见 TvHeroZoomHandoff.isZoomEntry): 进播放器 / 别的页再回来, 本页组合是新的
    // (enteredWithZoom 为假), 按返回照样缩回. enteredWithZoom 本身不改 —— 它管的是进页那一次的揭幕节奏
    val entryKey = LocalNavEntryContentKey.current
    val stackedEntry = TvHeroZoomHandoff.isZoomEntry(entryKey)
    val backScope = rememberCoroutineScope()
    val backForeground = LocalPageIsForeground.current
    var fadingOut by remember { mutableStateOf(false) }
    // 首屏再按返回 = 退出本页 (缩回 / 淡出 / 硬出栈). 抽成 lambda: [backStep] 在闸推迟后重跑时也要能走到这一支
    val exitPage: () -> Unit = exitPage@{
        // 翻页过渡里按返回 (从第二页回首屏、焦点已落 hero, 但背景还在变亮途中): 把此刻的实际亮度交过去,
        // 缩回从它续着走, 不然缩回层会先跳到全亮再缩 (见 Shrink.startFade)
        if (TvHeroZoomHandoff.beginShrink(state.subjectId, entryKey, pager.backdropFadeNow()) { navigator.popBackStack() }) {
            zoomLogger.info { "Details back: shrink begin" }
        } else if (stackedEntry) {
            // 叠放布局里出栈没有导航转场 (列表页那个布局不换), 直接出栈是硬切: 本页先淡出 (列表页此时照常画在下面) 再出栈.
            // 走到这里 = 放大没起跑就放弃了
            if (fadingOut) return@exitPage
            fadingOut = true
            zoomLogger.info { "Details back: fade out (cannot shrink, stacked)" }
            // 淡出期间本页吞掉非返回键 (见根节点 tvSwallowKeysWhenLeaving): 否则途中按确认进了播放器, 淡完那一下会把播放器退掉.
            // 出栈前再确认本页仍在栈顶, 只出一次 (2026-09-15 审查)
            backScope.launch {
                abortFade.animateTo(0f, tween(TV_DETAILS_ABORT_FADE_MILLIS))
                if (backForeground.value) navigator.popBackStack()
                else zoomLogger.info { "Details back: fade out finished but page no longer on top, not popping" }
            }
        } else {
            zoomLogger.info { "Details back: fade (cannot shrink)" }
            navigator.popBackStack()
        }
    }
    TvScopedBackHandler({ (enteredWithZoom || stackedEntry) && backLevel == TvDetailsSection.HERO }) { exitPage() }
    // iOS 右滑同左上角返回, 不分层: 放大进来的缩回列表页 hero (导航自己出栈是硬切, 见 PlatformBackGesture)
    PlatformBackGestureHandler(enabled = enteredWithZoom || stackedEntry) { exitPage() }

    // 返回键一步的实际内容 (声明见上面 backStep). **每次都重读 backLevel** —— 被闸推迟后跑时层级可能已经变了:
    // 在第二页连按两下返回, 第一下把页翻回首屏 (层级随之变 HERO), 推迟的第二下就该退出本页而不是原地再翻一次
    backStep.value = {
        when (backLevel) {
            TvDetailsSection.HERO -> exitPage()
            TvDetailsSection.EPISODES -> {
                pager.goTo(TvDetailsSection.HERO.page)
                anchors.request(TvDetailsFocusAnchor.HERO_PLAY)
            }
            // 聚焦轮播行 (focusRestorer 恢复到上次聚焦的卡片), 选集页随焦点吸附滚入.
            // 没有轮播可聚焦时 (内嵌变体的选集条在播放器控制层; 未开播条目连分集都没有)
            // 退而聚焦简介块 ("暂无信息"兜底保证它恒可聚焦), 返回键不至于无效
            else -> anchors.request(
                if (videoBackground || episodes.isEmpty()) TvDetailsFocusAnchor.EPISODES_SUMMARY
                else TvDetailsFocusAnchor.EPISODES_CAROUSEL,
            )
        }
    }

    // 全部选集弹窗 (辅助入口, 轮播仍是主体): 上千集时逐格横向导航不现实
    var showEpisodeGrid by rememberSaveable { mutableStateOf(false) }
    // 长按角色/制作人员卡片放大看图: 状态在页面级 (大图是全屏层, 画在区块里会被滚动列裁掉).
    // 不用 rememberSaveable —— 开着期间一切按键都被吞掉, 走不到跳页那一步
    val imageZoom = rememberTvImageZoomState()
    // 轮播要跳到并聚焦的集 (播放按钮长按)
    var revealEpisodeId by remember { mutableStateOf<Int?>(null) }

    // 区块没组合时按的那一下下键 (见 sectionsReady): 选集页组合出来后把焦点送过去. 走锚点调度 (等目标附着再送), 不是直接 requestFocus
    val latestEpisodesEmpty by rememberUpdatedState(episodes.isEmpty())
    LaunchedEffect(Unit) {
        snapshotFlow { focusEpisodesWhenReady && sectionsStage >= TvDetailsSection.EPISODES.stage }.first { it }
        focusEpisodesWhenReady = false
        anchors.request(
            if (videoBackground || latestEpisodesEmpty) TvDetailsFocusAnchor.EPISODES_SUMMARY
            else TvDetailsFocusAnchor.EPISODES_CAROUSEL,
        )
    }
    // 预画: 区块都组合完后, 把还没翻到的页 (选集 → 人物 → 评价 + 关联, 一页一次) 趁画面静止时在可见范围里以 1% 不透明度画两帧 (见 tvDetailsPrewarm).
    // 屏外的区块 HWUI 整块跳过, 从没画过; 第一次翻到某一页时, 录制绘制命令、文字与图片第一次上传 GPU 都挤在换页过渡的头几帧里
    // (Sony 实测: 选集页主线程每帧 14~18ms + 渲染线程提交 8~17ms; 人物页渲染线程一帧 37ms). 预画把这笔挪到画面静止、没人按键的时候
    var prewarmPage by remember { mutableIntStateOf(-1) }
    val episodesTopInRoot = remember { mutableFloatStateOf(Float.NaN) }
    val peopleTopInRoot = remember { mutableFloatStateOf(Float.NaN) }
    val belowTopInRoot = remember { mutableFloatStateOf(Float.NaN) }
    LaunchedEffect(Unit) {
        if (videoBackground) return@LaunchedEffect
        snapshotFlow { revealed && sectionsStage >= SECTIONS_STAGE_LAST }.first { it }
        // 停在恢复出来的位置 (返回本页, 还没接管滚动): 用户不在首屏, 这些页多半画过了
        if (pager.displayedPage == null && scrollState.value != 0) return@LaunchedEffect
        for (page in TV_DETAILS_PREWARM_PAGES) {
            delay(TV_DETAILS_PREWARM_DELAY_MILLIS)
            // 换页过渡与滚动途中不画 (那几帧本来就满), 等它停下
            snapshotFlow { !pager.isActive && !scrollState.isScrollInProgress }.first { it }
            // 已经翻到这一页或更后面: 它画过了
            if ((pager.displayedPage ?: 0) >= page) continue
            // 返回缩回正在跑: 本页这时只是藏着 (快速路径不销毁), 预画仍会在主线程录一遍整页绘制命令 ——
            // 恰好落在缩回那几帧里 (延时到点与按返回撞上就会发生, 2026-09-15 审查)
            if (TvHeroZoomHandoff.shrinking) return@LaunchedEffect
            prewarmPage = page
            withFrameNanos { }
            withFrameNanos { }
            prewarmPage = -1
        }
    }

    BoxWithConstraints(
        modifier.graphicsLayer { alpha = abortFade.value }.tvSwallowKeysWhenLeaving { fadingOut }.tvImageZoomKeys(imageZoom)
            .tvFocusNavSignal(anchors)
            // 见上方"整页焦点丢了就立刻自己补"
            .onFocusChanged { pageHasFocus = it.hasFocus },
    ) {
        // TV 上不渲染顶栏 (原本只为返回/主页/外链按钮而设, 已全部移除), 滚动内容直达屏幕上边缘.
        // 顶部留白 ≈ 内容左侧留白 (区块统一的水平留白, 海报页与下方区块左边界对齐),
        // 名义值要再减去标题上方的附加空白 (标题列自带 top 8dp + headlineLarge 行高
        // 顶部内衬约 12dp): 左边距贴的是字形左缘, 顶部也要贴字形上缘才对等.
        val contentTopPad = (pad - TV_HERO_TITLE_TOP_TRIM).coerceAtLeast(0.dp)
        // Hero 区块占满首屏: 标题在顶, 信息带锚定在画面最底部.
        // 信息带底缘正好贴屏幕下边界, 下一区块完全在折叠线以下.
        val heroHeight = maxHeight - contentTopPad - 16.dp
        // 页起点不再解析推算: PageSection 内部实测本页在滚动内容中的位置
        // (屏幕位置 + 已滚距离), 脚手架顶部留白/insets 等全部自动包含, 无固定偏差.
        // 选集区自成完整一屏 (标题+简介+封面+轮播): 吸附后整页占满屏幕,
        // 上下各留 EPISODES_PAGE_VERTICAL_MARGIN 的空隙.
        val episodesPageHeight = maxHeight - EPISODES_PAGE_VERTICAL_MARGIN * 2
        // 一屏高度, 留给页面末尾的收尾留白 (深层嵌套的内容 lambda 里取不到 BoxWithConstraints 的接收者)
        val viewportHeight = maxHeight
        // 首屏以下的区块**不定高、不等距** (用户 2026-09-15 推翻了上一版的"整数页"): 每个区块只定义自己的**起点**
        // (第三页 = 作品信息, 第四页 = 评价), 往下翻就吸附到那个起点, 上一页露不露得出来无所谓 —— 区块切换动画按
        // 实际滚动差值走 (见 TvDetailsPager), 距离不等也不用分情况. 定高那版把内容挤裁 (关联卡标题被切) 且留白怪异
        // 画面纵向运动全部由"分区吸附"显式驱动: 焦点在 Hero 区 (顶栏/信息带)
        // 内移动画面固定在顶部; 焦点进入某个区块则滚动到该区块顶部. 为此禁用纵向滚动容器的
        // 默认 BringIntoView (否则它与吸附动画互相打架, 造成跳动); 区块列内部重新提供默认
        // spec, 保证选集行等横向 LazyRow 的横向滚动不受影响.
        val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
        val noBringIntoView = remember {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
            }
        }
        // 左缘 overlay 导航栏 (zIndex 置顶): 仅在横屏海报首屏 (未下滑) 显示.
        // 收起态是贴左缘的一列纯图标; 焦点从 Hero 左列按钮按左进入后展开为图标+文字,
        // 并从左侧压一层渐变遮罩盖住海报页. 用途: 详情页可经关联条目无限嵌套,
        // 这里提供一键回主页的逃生通道 (返回键只逐层退). 图标/文字尺寸对齐主页导航栏.
        // 播放器内嵌变体不渲染: 播放器界面不该提供离开播放器的侧边入口 (返回键即退出),
        // 去掉后左右边距对称 (rail 图标不再占据左边距).
        // derivedStateOf: 本作用域 (BoxWithConstraints) 包住整页内容, 裸读 scrollState.value
        // 会让吸附滚动动画期间整页每帧重组; 收敛为只在 0/非0 边界失效一次. 这一次也不能落在本作用域上 (翻离 / 翻回首屏
        // 那一下整页内容跟着重组), 所以只在侧边栏这一小块自己的作用域里读 (TvScopedIf)
        val atPageTop by remember { derivedStateOf { scrollState.value == 0 } }
        // 侧边栏不等放大转场 (revealed): 上一页的侧边栏在同一位置, 藏了会"先消失再出现" (用户 2026-09-10)
        TvScopedIf({ atPageTop && !videoBackground }) {
            // 遮罩颜色用主题色 (surface 向 surfaceTint 偏移, 再稍向黑压深以在海报上保证可读),
            // 随主题/动态取色变化; 压深比例按日夜主题分档 (见常量注释, 可调).
            // 羽化渐变方式由共用侧边栏统一按探索页那套平滑多色标处理.
            val railScrimDarken = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
                TV_DETAILS_RAIL_SCRIM_DARKEN_DARK
            } else {
                TV_DETAILS_RAIL_SCRIM_DARKEN_LIGHT
            }
            val railScrimColor = lerp(
                lerp(
                    MaterialTheme.colorScheme.surface,
                    MaterialTheme.colorScheme.surfaceTint,
                    TV_DETAILS_RAIL_SCRIM_TINT,
                ),
                Color.Black,
                railScrimDarken,
            )
            TvDetailsSideRail(
                onExitToHero = { anchors.request(TvDetailsFocusAnchor.HERO_PLAY) },
                // 触屏 (平板 / iPad) 没有返回键: 栏顶多一个返回 (走本页的退出, 同首屏按返回键)
                onBack = if (LocalTvTouchInputEnabled.current) exitPage else null,
                // **本栏才是本页"按遍历顺序最先拿到焦点"的那个节点**: 全局兜底打的是无方向
                // requestFocus, Compose 把 Enter 转成 Right 从**最左**做二维搜索, 最左正是本栏 ——
                // Hero 播放按钮上那处上报根本轮不到. 于是在途的落点请求 (如从标签跳搜索页返回要
                // 回到标签墙) 拿不到重试事件.
                // (这只是补齐这个 API 的语义; "返回后侧边栏自己弹开"那个 bug 的真因见上方两处补救.)
                onFallbackFocused = anchors::notifyFocusFallbackSettled,
                modifier = Modifier.align(Alignment.CenterStart).zIndex(1f).graphicsLayer { pager.applyRail(this) },
                scrimColor = railScrimColor,
            )
            // 通知横幅 (见 TvNoticeBubbleHost): 同侧边栏一起在, 首屏才弹
            TvNoticeBubbleHost()
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides noBringIntoView) {
        MultiColumnScaffold(
        layoutParams.copy(
            contentHorizontalPadding = 0.dp,
            contentTopPadding = contentTopPad,
        ),
        Modifier,
        // 顶栏按钮 (返回/主页/外链) 在 TV 上已全部移除, 顶栏本身也不再渲染,
        // 否则 Scaffold 会把滚动区压到顶栏之下, 往下翻时内容在 64dp 处被裁出一条边界
        showTopBar = false,
        windowInsets,
        scrollState = scrollState,
        flingBehavior = touchSnap,
        backgroundOverlay = {
            if (videoBackground) {
                // 视频作背景: 对下层视频画遮罩 (首屏只压底部 + 左缘, 滚动后整屏变暗)
                TvVideoBackgroundScrim(scrollState)
            } else {
                val surfaceColor = MaterialTheme.colorScheme.surface
                val colors = remember(backgroundPalette) {
                    backgroundPalette?.swatches
                        ?.map { ColorUtils.blendColor(it.color, surfaceColor, 0.85f) }
                        ?.toImmutableList()
                }
                // backdrop 图到位且停在页顶 (图不透明盖满) 时暂停光斑动画: 被盖住还在跑的
                // 全屏 blur 是探针实测里详情页"永不静止"的主因 (2026-07-31, 常驻 13-30fps).
                // 翻离首屏后由模糊底盖满, 同样停; 只有翻页途中 (两层交叉) 与模糊底还没解好时光斑露着、动画照走
                var backdropLoaded by remember(heroBackdropUrl) { mutableStateOf(false) }
                // 模糊底 (见 TvDetailsBlurredBackdrop) 露出来的程度: 解好时还停在首屏就当场到 1 (首屏本来看不见它),
                // 已经翻到后面就淡进来, 清晰图同时从原来停的那一档淡没, 不跳
                // 设置里能选不模糊 (见 ThemeSettings.tvDetailsBackdropBlur): 清晰图照旧淡到一档留着, 跟着设置从头算
                val detailsBlur = LocalThemeSettings.current.tvDetailsBackdropBlur != TvBackdropBlurLevel.None
                val blurShown = remember(heroBackdropUrl, detailsBlur) { Animatable(0f) }
                var blurLoaded by remember(heroBackdropUrl, detailsBlur) { mutableStateOf(false) }
                LaunchedEffect(blurShown, blurLoaded) {
                    if (!blurLoaded) return@LaunchedEffect
                    if (pager.backdropFadeNow() <= 0f) blurShown.snapTo(1f)
                    else blurShown.animateTo(1f, tween(TV_WALL_BACKDROP_CROSSFADE_MILLIS))
                }
                if (colors != null && !underZoom) {
                    AnimatedGradientBackground(
                        colors,
                        speed = 0.05,
                        modifier = Modifier.fillMaxSize(),
                        paused = {
                            backdropLoaded && scrollState.value <= 0 || blurShown.value >= 1f && pager.backdropFadeNow() >= 1f
                        },
                    )
                }
                // 全屏背景: TMDB 横版图, 没有则竖版封面居中裁切 (见 heroBackdropUrl).
                // 连封面也没有时才什么都不铺, 由 TvHeroBlock 走"无图版式"
                heroBackdropUrl?.let { url ->
                    // 翻离首屏后的底: 同一张图的模糊版, 首屏不露 (透明度跟着清晰图淡出的进度走)
                    if (detailsBlur) {
                        TvDetailsBlurredBackdrop(
                            url,
                            alpha = { blurShown.value * pager.backdropFadeNow() },
                            load = !underZoom,
                            onLoaded = { blurLoaded = true },
                        )
                    }
                    TvHeroBackdrop(
                        imageUrl = url,
                        subjectId = state.subjectId,
                        // 放大会话进行中: 组合着 (提前把位图加载好) 但不画, 放大那一层在下面顶着; 接手那一帧才显示
                        // (换图接手时在放大层上淡进来)
                        hidden = underZoom && !crossFading,
                        fadeInAlpha = { if (underZoom) crossImageAlpha.value else 1f },
                        // 换图淡入期间, 底缘渐隐画成页面底色的同色渐变, 不擦图: 擦掉的地方会透出下面放大层里的旧图, 淡入到头时
                        // 底缘比接手后亮一截, 接手那一帧又暗回去 (2026-09-14 用户: 继续观看进来"底下的黑色遮罩闪一下"). 同色
                        // 渐变下每一帧都是标准的新旧交叉淡入, 到头正好等于接手后的样子; 接手后恢复擦除 (底下换成了动态渐变)
                        solidUnderlay = if (underZoom && crossFading) AniThemeDefaults.pageContentBackgroundColor else null,
                        scrollState = scrollState,
                        // 换页的滚动是跳的: 背景淡出进度改由 TvDetailsPager 按时长走, 不随滚动量一下子到底
                        scrollFade = { pager.backdropProgress() },
                        fadedAlphaScale = { 1f - blurShown.value },
                        // 页面主题色从**这张背景图**取: 它就是屏幕上最大的一块颜色, 主色与它同源
                        // 才不脱节 (改用竖版封面试过, 有些条目两张图色调差很远, 观感割裂).
                        // 没有 backdrop 的条目由下面那条 hero 分支用竖版封面兜底, 见 heroBackdropUrl
                        onSuccess = {
                            backdropLoaded = true
                            ownBackdropLoaded = true
                            onCoverImageSuccess(it)
                        },
                    )
                }
            }
        },
        containerColor = if (videoBackground || underZoom) Color.Transparent else AniThemeDefaults.pageContentBackgroundColor,
        // 放大期间底色透明 (图与底由放大层画), 文字颜色仍按页面底色配: 否则没显式指定颜色的文字 (评分大数字 / 收藏统计)
        // 在会话结束前是祖先的默认黑色, 继续观看换图接手时整整黑 250ms (2026-09-14 用户看到"从黑变白"). 视频背景照旧
        contentColor = contentColorFor(if (videoBackground) Color.Transparent else AniThemeDefaults.pageContentBackgroundColor),
    ) {
        Column(
            // 起始留白只加在 Hero 块内 (startPadding), 不能加在整列上:
            // 列级 padding 会把选集轮播 LazyRow 的左边界一起右移, 向左滑过锚点的
            // 卡片在此处被硬裁出一条边 (卡片行必须保持全宽出血); 侧边栏也只在海报首屏显示
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(layoutParams.sectionSpacing),
        ) {
            // 播放器内嵌变体不渲染独立页 Hero (介绍页在选集条之后, 见下方 videoBackground 分支)
            if (!videoBackground) TvHeroBlock(
                state = state,
                info = info,
                selfInfo = selfInfo,
                onPlay = onPlay,
                onClickLogin = onClickLogin,
                horizontalPadding = pad,
                // 放大转场 (见 zoomFrom): 标题从列表页的位置平移过来, 其余到位后一次性出现
                titleModifier = Modifier.tvHeroZoomTitleShift(zoomSession),
                titleSession = zoomSession,
                titleLogo = titleLogo,
                titleLogoBackdropUrl = heroBackdropUrl,
                bodyComposed = revealed || bodyEarly,
                bodyRise = bodyRise,
                // lambda: 只在播放按钮失焦后读, 换页不重组 hero 块
                leavingHero = { (pager.displayedPage ?: TvDetailsSection.HERO.page) != TvDetailsSection.HERO.page },
                // 播放按钮 = HERO_PLAY 锚点 (挂请求器 + 到位确认)
                primaryButtonModifier = Modifier
                    // **hero 下缘接线**. 独立页的 hero 不是 [PageSection] (它是整屏的 Box), 纵向离场一直没人接管,
                    // 从这里按下走的是二维空间搜索: 目标那一刻可能在屏幕外 / 子项被回收, 于是越过整整一页落到第三页
                    // (用户 2026-09-16; 更早的"冷进入往下翻直接到第三页"同因). 埋点确认过 —— 那几下按键 moveDown
                    // 一条日志都没有, 根本没进路由.
                    //
                    // 接在**播放按钮自己**身上而不是 hero 外层: 外层挂 focusProperties.onExit 要配 focusGroup, 而 focusGroup
                    // 会把搜索先圈在 hero 内部, 于是"开始观看"按下变成跳去标签 (2026-09-16 试过, 当场回归). 播放按钮是
                    // hero 最下缘那个可聚焦元素, 只接它这一下, hero 内部 (图标簇 -> 播放按钮) 的纵向移动照常走空间搜索.
                    .tvSectionEdge(sectionNav, TvDetailsSection.HERO, down = true)
                    .tvFocusAnchor(anchors, TvDetailsFocusAnchor.HERO_PLAY)
                    .onFocusChanged {
                        if (it.isFocused) anchors.notifyFocusFallbackSettled()
                    },
                // 中列: 收藏统计 + 标签墙 + 连载信息. 标签墙浏览模式需要 BringIntoView
                // 滚动露出隐藏标签, 恢复默认 spec (页面级已禁用)
                middleColumn = {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides defaultBringIntoViewSpec) {
                        TvHeroInfoColumn(
                            state = state,
                            info = info,
                            // 点击标签跳转搜索: 标记返回时要把焦点恢复到该标签
                            onClickTag = {
                                tagsRestorePending = true
                                onClickTag(it)
                            },
                            browseMode = tagsBrowseMode,
                            onBrowseModeChange = { tagsBrowseMode = it },
                            focusedTagIndex = focusedTagIndex,
                            onFocusedTagIndexChange = { focusedTagIndex = it },
                            restorePending = tagsRestorePending,
                            onRestoreConsumed = { tagsRestorePending = false },
                            anchors = anchors,
                            wallRestoreIndex = tagRestoreIndex,
                            modifier = Modifier.weight(1f).padding(start = 24.dp),
                        )
                    }
                },
                // 播放按钮底部进度条: 取"继续观看"目标集的进度
                playProgress = subjectProgressState.episodeIdToPlay?.let { playProgress[it] },
                // 播放按钮长按: 跳到当前集的选集卡片 (轮播的 reveal 机制 ——
                // 轮播滚到该集并聚焦, 页面随焦点吸附到选集页, 按住的残余确认键由卡片吞掉)
                onLongPressPlay = {
                    (subjectProgressState.episodeIdToPlay ?: currentEpisodeId)
                        ?.let { revealEpisodeId = it }
                },
                // 加载中按"有图"排版: 大多数条目有 backdrop, 图到了直接淡入; 确认无 TMDB 图时
                // 竖版封面会顶上来当背景 (heroBackdropUrl), 排版不变 —— 于是只有"连封面都没有"
                // 的条目才落到无图版式 (标题用主题色 + 右侧竖版封面 + 简介挪到 Hero 上).
                // 视频背景模式恒为"有图"排版 (视频画面就是背景, 竖版封面会挡住它)
                hasBackdrop = videoBackground || heroBackdropUrl != null || !backdropResolved,
                onCoverImageSuccess = onCoverImageSuccess,
                displaySummary = displaySummary,
                // 收藏钮右侧的"选集"圆钮, 按了开全部选集弹窗 (同平板)
                subscribeDetailCapsule = { TvSubscribeDetailCapsule(info.subjectId, subscribeDetailReturn) },
                feedbackModifier = subscribeDetailReturn.successorAnchor(),
                episodeGridCapsule = {
                    val touch = LocalTvTouchInputEnabled.current
                    Box {
                        TvCapsuleButton(
                            onClick = { showEpisodeGrid = true },
                            icon = { Icon(Icons.Rounded.GridView, contentDescription = null) },
                            label = { Text(stringResource(Lang.subject_details_episodes), softWrap = false) },
                            modifier = Modifier
                                .tvFocusAnchor(anchors, TvDetailsFocusAnchor.EPISODE_GRID_ENTRY),
                        )
                        if (showEpisodeGrid) {
                            TvAllEpisodesDialog(
                                mainEpisodes = mainEpisodes,
                                specialEpisodes = specialEpisodes,
                                currentEpisodeId = currentEpisodeId,
                                stills = tmdbEpisodeStills,
                                playProgress = playProgress,
                                runtimes = episodeRuntimes,
                                overviews = episodeOverviews,
                                names = episodeNames,
                                onPlay = { onPlay(it.episodeId) },
                                onSetCollectionType = { item, type ->
                                    onEpisodeCollectionUpdate(SetEpisodeCollectionTypeRequest(state.subjectId, item.episodeId, type))
                                },
                                onClickCache = onClickCache,
                                // 关闭 (返回键、播放、去下载页之前): 焦点还给入口圆钮; 触屏上没有焦点, 不送
                                onDismiss = {
                                    showEpisodeGrid = false
                                    if (!touch) anchors.request(TvDetailsFocusAnchor.EPISODE_GRID_ENTRY)
                                },
                            )
                        }
                    }
                },
                // 占满首屏, 信息带贴底
                modifier = Modifier.height(heroHeight)
                    .padding(bottom = if (episodesPeek) TV_DETAILS_EPISODES_PEEK_RESERVE else 0.dp)
                    // 换页时 hero (第 0 页) 原地淡出 / 淡入 (滚动是跳的, 见 TvDetailsPager)
                    .graphicsLayer { pager.apply(TvDetailsSection.HERO.page, this) }
                    // 首屏以下区块还没组合 (见 sectionsReady) 时按下键: 扣住这一下, 选集页组合出来再送焦点过去 ——
                    // sectionNav 往下送焦点是直接 requestFocus, 目标还不存在时这一下会被静默吞掉
                    .onPreviewKeyEvent {
                        if (sectionsReady || it.key != Key.DirectionDown) return@onPreviewKeyEvent false
                        if (it.type == KeyEventType.KeyDown) {
                            focusEpisodesWhenReady = true
                            // 选集页还没放出: 不再让出, 直接放 (见 sectionsDemand)
                            if (sectionsDemand < TvDetailsSection.EPISODES.stage) sectionsDemand = TvDetailsSection.EPISODES.stage
                        }
                        true
                    }
                    // 焦点回到 Hero 信息带时滚回页面顶部, 否则标题永远滚不回来
                    // (滚动仅由焦点元素的 BringIntoView 驱动, 而标题不可聚焦)
                    .onFocusChanged {
                        if (it.hasFocus) {
                            backLevelOrdinal = TvDetailsSection.HERO.ordinal
                            pager.goTo(TvDetailsSection.HERO.page)
                        }
                    },
            )
            // 放大转场: 到位前不组合 hero 之下的区块, 到位后也晚首屏一帧 (见 sectionsReady)
            if (revealed && sectionsReady) CompositionLocalProvider(LocalBringIntoViewSpec provides defaultBringIntoViewSpec) {
            // 水平留白不加在区块列上, 由各区块自理: 选集轮播的卡片行要一直画到屏幕右边缘
            // (出血, 停靠留边由轮播内部 contentPadding 提供), 其余区块照常留边
            Column(
                verticalArrangement = Arrangement.spacedBy(layoutParams.sectionSpacing),
            ) {
            if (videoBackground) {
                // ---- 播放器内嵌变体: 页序为 介绍页 -> 其余区块 ----
                // 选集条已移入播放器控制层 (图标行下方, Prime 形态), 不在本页.
                // 介绍页: 整屏吸附区块, 无操作按钮 (播放/选集/收藏/缓存/外链全部由
                // 播放器控制栏承担), 只有 标题 / 简介+封面 / 单排信息带
                PageSection(
                    pager,
                    page = TvDetailsSection.HERO.page,
                    scrollState,
                    layoutParams.sectionSpacing,
                    nav = sectionNav,
                    // 内嵌变体的介绍页就是本页最顶层 (对应独立页的海报页)
                    onFocused = { backLevelOrdinal = TvDetailsSection.HERO.ordinal },
                ) {
                    TvEmbeddedHeroPage(
                        state = state,
                        info = info,
                        displaySummary = displaySummary,
                        comments = comments,
                        commentCount = commentCount,
                        onShowComments = onShowComments,
                        mainEpisodeCount = mainEpisodes.size.takeIf { it > 0 },
                        onOpenDetailsPage = {
                            // 播放页正下方就是这部的详情页 (从它进的播放器): 返回过去, 栈里不叠第二份; 否则 (从列表页直接播放进来的) 推一个
                            val stack = navigator.backStack
                            val below = stack.getOrNull(stack.lastIndex - 1)
                            if (below is NavRoutes.SubjectDetail && below.subjectId == info.subjectId) {
                                navigator.popBackStack()
                            } else {
                                navigator.navigateSubjectDetails(
                                    info.subjectId,
                                    SubjectDetailPlaceholder(info.subjectId, info.name, info.nameCn, info.imageLarge),
                                )
                            }
                        },
                        // 上/下边缘接线 (上回播放器选集条, 下到关联条目区) 全走路由
                        sectionNav = sectionNav,
                        // 点击标签跳转搜索: 标记返回时要把焦点恢复到该标签
                        onClickTag = {
                            tagsRestorePending = true
                            onClickTag(it)
                        },
                        browseMode = tagsBrowseMode,
                        onBrowseModeChange = { tagsBrowseMode = it },
                        focusedTagIndex = focusedTagIndex,
                        onFocusedTagIndexChange = { focusedTagIndex = it },
                        restorePending = tagsRestorePending,
                        onRestoreConsumed = { tagsRestorePending = false },
                        anchors = anchors,
                        wallRestoreIndex = tagRestoreIndex,
                        horizontalPadding = pad,
                        modifier = Modifier.height(heroHeight),
                    )
                }
            } else PageSection(
                pager,
                page = TvDetailsSection.EPISODES.page,
                scrollState,
                EPISODES_PAGE_VERTICAL_MARGIN,
                nav = sectionNav,
                onFocused = { backLevelOrdinal = TvDetailsSection.EPISODES.ordinal },
                // 首屏底部露着选集卡时卡片一直画着, 只预画其余内容 (见下面的 aroundCards)
                modifier = if (episodesPeek) Modifier
                else Modifier.tvDetailsPrewarm({ prewarmPage == TvDetailsSection.EPISODES.page }, episodesTopInRoot),
            ) {
            // 首屏 ⇄ 选集页时: 卡片以外的内容原地淡入淡出, 卡片那一行从首屏底部滑上来 (见 TvDetailsEpisodesPeek)
            val aroundCards = Modifier.graphicsLayer {
                pager.applyAroundCards(this, prewarming = prewarmPage == TvDetailsSection.EPISODES.page)
            }
            val cardsRow: (@Composable (FocusEpisodeRowSpec) -> Unit)? = remember(pager, episodeRow) {
                if (episodeRow == null) null
                else { spec -> Box(Modifier.graphicsLayer { pager.applyCards(this) }) { episodeRow(spec) } }
            }
            if (episodesPeek && episodes.isNotEmpty()) LaunchedEffect(pager) {
                peekRising = true
                try {
                    pager.showPeek()
                } finally {
                    peekRising = false
                }
            }
            // 选集整页: 上半 = 完整标题 + 简介 (截断, 占满剩余高度) + 右侧竖版封面,
            // 下半 = 选集轮播; 合起来正好一屏 (上下留 EPISODES_PAGE_VERTICAL_MARGIN).
            // 封面尺寸从整页高度推出 (而非上半区高度): 高 = 整页 x TV_EPISODES_COVER_HEIGHT_FRACTION,
            // 锚定右上, 超出上半区的部分向下延伸 (不占布局高度, 不推挤轮播); 上半区的
            // 标题/简介与下方轮播的小标题/集简介都以"封面宽 + 32dp 间距"收右边界 ——
            // 四者右缘对齐到同一条线, 全部不与封面重叠
            val episodesCoverHeight = episodesPageHeight * TV_EPISODES_COVER_HEIGHT_FRACTION
            val episodesTextEndReserve = if (info.imageLarge.isNotBlank()) {
                episodesCoverHeight * COVER_WIDTH_TO_HEIGHT_RATIO + 32.dp
            } else {
                0.dp
            }
            Column(
                // 整页高度收窄 EPISODES_PAGE_CONTENT_LIFT: 上半是 weight(1f) 的简介, 收窄只吃掉
                // 简介文字下方的留白 (文字顶对齐不动), 把轮播及其后区块整体上移. 封面仍按原
                // episodesPageHeight 计算 (TopEnd 无界锚定不占布局高度), 不受影响.
                Modifier.height(episodesPageHeight - EPISODES_PAGE_CONTENT_LIFT),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
            Box(
                Modifier.weight(1f).then(aroundCards).fillMaxWidth().padding(horizontal = pad)
                    // 从上方 (Hero) 向下进入本区域时不要停在简介的展开按钮上, 直接送到选集卡片:
                    // 按钮贴右缘、又在卡片行上方, 空间搜索向下必然先命中它. 从下方 (卡片按上键,
                    // 走显式 upFocus) 进入时方向不是 Down, 不受影响.
                    .focusProperties {
                        onEnter = {
                            if (requestedFocusDirection == FocusDirection.Down) {
                                runCatching { anchors.episodesCarousel.requestFocus() }
                            }
                        }
                    }
                    .focusGroup(),
            ) {
                Column(
                    Modifier.fillMaxHeight().padding(end = episodesTextEndReserve),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 撤掉的「作品信息」块并到简介全文弹窗里: 别名进正文末尾, 放送日期与话数进底行.
                    // 先算出来, 下面的 alwaysShowExpand 要据此决定按钮渲不渲染
                    val summaryExtra = subjectAliasesText(info)
                    val summaryMeta = subjectMetaLine(info, mainEpisodes.size.takeIf { it > 0 })
                    Text(
                        info.tvTitle(),
                        style = MaterialTheme.typography.headlineLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // 首屏的标题换成了 logo 时, 另一个名字 (原来在首屏标题下面) 放这里
                    val secondaryName = info.tvSecondaryName()
                    if (titleLogo != null && secondaryName != null) {
                        Text(
                            secondaryName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // 固定占满标题下的剩余高度 (两种模式尺寸一致);
                    // 聚焦后按确认键进入阅读模式 (上下键滚动 + 右侧滚动条).
                    // 简介为空 (未开播条目常见, 可能连分集都没有) 时兜底显示"暂无信息",
                    // 保持本块始终可聚焦 —— 否则选集页可能没有任何焦点目标, 向下导航整页跳过
                    TvTruncatedSummary(
                        displaySummary.ifBlank { stringResource(Lang.subject_details_no_summary) },
                        dialogTitle = info.tvTitle(),
                        // 撤掉的"作品信息"块并到这里: 别名进正文末尾, 放送日期与话数进底行元信息
                        dialogExtra = summaryExtra,
                        dialogMeta = summaryMeta,
                        // 本块下面紧接着选集卡, 展开按钮排到正文末行右边 (见该参数的说明)
                        expandOnLastLine = true,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        // 展开按钮默认只在简介被截断时出现, 这里还有两种情况必须强制渲染:
                        // 1. 无分集 (未开播条目) 时它是整页唯一的焦点目标;
                        // 2. **弹窗里还有简介之外的内容** (别名 / 放送日期, 见 dialogExtra / dialogMeta) ——
                        //    「作品信息」块撤掉后这些只在弹窗里, 简介短的条目没有按钮的话就彻底够不到了
                        //    (用户 2026-09-15: "现在有的动画没有显示更多按钮")
                        alwaysShowExpand = episodes.isEmpty() || summaryExtra != null || summaryMeta != null,
                        // 上报按钮有没有渲染: 卡片的上键只在它存在时才指过去 (见 upFocus)
                        onExpandButtonPresenceChange = { summaryExpandPresent = it },
                        // EPISODES_SUMMARY 锚点挂在按钮上 (到位确认由外层 Column 的 onFocusChanged 做)
                        expandModifier = Modifier.tvFocusAnchor(
                            anchors,
                            TvDetailsFocusAnchor.EPISODES_SUMMARY,
                        ),
                        // 按钮再往上: 显式回上一区块 (Hero), 同样不指望空间搜索
                        onNavigateUp = if (sectionNav.canMoveUp(TvDetailsSection.EPISODES)) {
                            { sectionNav.moveUp(TvDetailsSection.EPISODES) }
                        } else null,
                    )
                }
                if (info.imageLarge.isNotBlank()) {
                    TvDetailsCoverImage(
                        info.imageLarge,
                        info.subjectId,
                        Modifier
                            .align(Alignment.TopEnd)
                            .wrapContentHeight(align = Alignment.Top, unbounded = true)
                            .height(episodesCoverHeight)
                            .aspectRatio(COVER_WIDTH_TO_HEIGHT_RATIO)
                            .clip(RoundedCornerShape(16.dp)),
                        // 选集页在首屏之下: 图一到就预传 GPU, 免得冷启动后第一次往下翻时当场上传 (同选集卡剧照)
                        onSuccess = { it.bitmap?.prepareToDraw() },
                    )
                }
            }
            FocusEpisodeCarousel(
                episodes = episodes,
                horizontalPadding = pad,
                // 小标题行/集简介行与上半区文字共用右边界 (给封面让位)
                endPadding = pad + episodesTextEndReserve,
                // 无图的集用玻璃底: 本页底下压着 backdrop, 实心底色会把图整块盖掉
                // (同页的标签/信息带按钮本来就是这个底)
                glass = true,
                // 聚焦集简介用阅读模式组件: 平时按高度截断, 按确认键进入滚动阅读;
                // 视口只有两行高, 一次滚一行
                // 集简介: 3 行截断, 不可聚焦 (全文在长按卡片的本集详情弹窗里) ——
                // 正文让位后从上方到卡片只需一次下键
                descContent = { desc, _ ->
                    TvTruncatedSummary(
                        desc,
                        dialogTitle = null,
                        Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        // contentPadding 用默认值 (共用常量): 两块正文左右缘对齐,
                        // 且与右侧时长/日期行对行齐平
                        maxLines = TV_EPISODE_DESC_MAX_LINES,
                        minLines = TV_EPISODE_DESC_MAX_LINES,
                    )
                },
                currentEpisodeId = currentEpisodeId,
                onEpisodeClick = { onPlay(it.episodeId) },
                episodeStills = tmdbEpisodeStills,
                playProgress = playProgress,
                episodeRuntimes = episodeRuntimes,
                episodeOverviews = episodeOverviews,
                episodeNames = episodeNames,
                // 长按卡片: 标记看过/取消看过
                onSetEpisodeCollectionType = { item, type ->
                    onEpisodeCollectionUpdate(
                        SetEpisodeCollectionTypeRequest(state.subjectId, item.episodeId, type),
                    )
                },
                // 网格菜单关闭后跳到菜单里聚焦的那一集
                revealEpisodeId = revealEpisodeId,
                onRevealConsumed = { revealEpisodeId = null },
                // 返回键分层: 选集之下的区域按返回把焦点送回轮播卡片
                rowFocusModifier = Modifier.tvFocusAnchor(
                    anchors,
                    TvDetailsFocusAnchor.EPISODES_CAROUSEL,
                ),
                // **跨页的下键不在这里接线**: 这里只能给一枚裸 FocusRequester, 目标那一刻没附着 (下一页还没组合 /
                // 子项被回收) 就静默失败 —— 于是按键被吃掉或退回空间搜索, 表现为"第二页往下有概率直接进第四页"
                // (用户 2026-09-16). 跨页统一由 PageSection 的 focusProperties.onExit 接住, 走调度器等附着.
                // 下面这段注释保留原委, 参数已改为 null.
                // 骨架期不拦 (曾用 FocusRequester.Cancel 锁住"下方未定型"的窗口, 但慢条目
                // relations 要 1.5~3 秒, 用户按下键几秒没反应更难受; 高度已由骨架钉死、
                // 交接与真区块同帧, 提前翻下去也不会晃) —— 落到关联条目区, 人物区就绪后
                // 原地填充, 上键随时回去.
                downFocus = null,
                // 卡片按上键落到简介的展开按钮: 不能交给空间焦点搜索 —— 简介正文已不可聚焦,
                // 上方唯一的目标是贴右缘的小按钮, 从左侧卡片往上找不到几何上方的候选.
                // 按钮没渲染 (简介没被截断) 时传 null: 指向未附着的请求器会变成"按了没反应",
                // 交回空间搜索至少还能跳出本区块
                upFocus = anchors.episodesSummary.takeIf { summaryExpandPresent },
                // 不再有"选集"标题行: 该位置改放聚焦集的小标题 (见 FocusEpisodeCarousel),
                // "看过/全X话"连载进度与 Hero 重复已去掉
                // 卡片行换原生 View (轮播的其余部分照旧是 Compose)
                rowContent = cardsRow,
                infoModifier = aroundCards,
            )
            }
            }
            // ---- 角色 / 制作人员 (仅独立页; 内嵌变体是精简版, 这两类内容由播放器胶囊面板承担). "查看全部"与人物点击均为
            // TV 居中弹窗形态. 两排共用一页: 焦点从页外进来时角色行吸顶, 两排之间移动不换页.
            // 每一排是一条原生圆头像横滑行 (见 TvDetailsCharactersRow): 数据在路上 (relations 取数要 1.5~3 秒, 远晚于首屏) 时是一排
            // 同样几何的占位格, 到了原地填充 —— 布局不跳, 焦点停在占位格上的也不丢. 确认没有的那一排不组合 (持着焦点时先交出去再撤,
            // 见上面的交接), 两排都没有时整页不组合; sectionNav 的存在性与之同步, 跨区块下键自动跳过.
            //
            // 选集页之后多留一段空白: 选集页是刻意铺满一屏的整页, 底下再露出半个"角色"标题就显得挤
            // (用户 2026-09-15). 实测标题原本落在 524..540 (露出 16dp), 推 32dp 后到 556 完全出屏.
            //
            // 与末页那段 (TV_LAST_PAGE_LEAD_GAP) 方向相反: 那边**要**露出标题作为"下面还有"的提示,
            // 这边一点都不要露. 同样加在页与页之间, 在第三页上看不见 (页起点是从角色区块量的).
            // 与选集页同一段放出: 人物页还是占位的那几帧, 占位的标题也得推到屏幕外.
            if (!videoBackground) {
                Spacer(Modifier.height(TV_EPISODES_PAGE_TRAIL_GAP))
            }
            // 持焦状态经 derivedStateOf 读: 一排有内容时它恒为 true, 焦点进出人物页 (翻页) 不让这一大段内容重组
            val charactersRowShown by remember(charactersRowState) {
                derivedStateOf { charactersRowState != TvPeopleRowState.EMPTY || charactersRowFocused }
            }
            val staffRowShown by remember(staffRowState) {
                derivedStateOf { staffRowState != TvPeopleRowState.EMPTY || staffRowFocused }
            }
            // 分段放出时 (见 sectionsStage) 人物页没轮到的那几帧先放同样几何的占位 (不可聚焦: 这期间按下来的那一下由 TvFocusScope
            // 挂着, 行一附着就送); 制作人员那一排比角色晚一段, 同样先放它自己的占位
            if (!videoBackground && sectionsStage < TvDetailsSection.CHARACTERS.stage && (charactersRowShown || staffRowShown)) {
                // 与人物页同页号 (2): 换页时跟着同一组位移 / 淡入淡出 (见 TvDetailsPager)
                Box(Modifier.graphicsLayer { pager.apply(TvDetailsSection.CHARACTERS.page, this) }) {
                    RelationsSkeletonSection(pad, characters = charactersRowShown, staff = staffRowShown)
                }
            }
            if (exposedCharacters != null && allCharacters != null && exposedStaff != null && allStaff != null &&
                sectionsStage >= TvDetailsSection.CHARACTERS.stage && (charactersRowShown || staffRowShown)
            ) {
                // 返回层级只由两排各自上报 (不挂这一页的 onFocused): 焦点在两条原生行之间挪时, Compose 的互操作层先把焦点交给宿主
                // 视图再进另一条, 这一页的焦点组会短暂失焦再进来 —— 挂在页上的上报会在这一下把记下的那一排改回角色
                PageSection(
                    pager,
                    page = TvDetailsSection.CHARACTERS.page,
                    scrollState,
                    layoutParams.sectionSpacing,
                    nav = sectionNav,
                    modifier = Modifier.tvDetailsPrewarm({ prewarmPage == TvDetailsSection.CHARACTERS.page }, peopleTopInRoot),
                ) {
                    // 两排之间比常规区块间距窄 8dp: 这一页要在 540dp 里装下两排 130dp 的圆头像,
                    // 还要把下一页的"评价"标题留在视口里 (见 TV_LAST_PAGE_LEAD_GAP 的标定).
                    // 两排之间的上下键是页内移动 (Compose 按位置找到另一排), 出页由 PageSection 交给路由
                    Column(verticalArrangement = Arrangement.spacedBy(TV_PEOPLE_ROW_GAP)) {
                        if (charactersRowShown) {
                            TvDetailsCharactersRow(
                                exposedCharacters, allCharacters, totalCharactersCount, imageZoom,
                                horizontalPadding = pad,
                                // 返回本页焦点回这一排 (进页恢复): 上次那格一排出来就是聚焦态
                                restoreFocus = restoreSection == TvDetailsSection.CHARACTERS,
                                subjectName = info.displayName,
                                modifier = Modifier
                                    // 区块进入落点 (选集页下键经路由送到这里, 跨页返回也是), 焦点落进这一排即算到位
                                    .tvFocusAnchor(anchors, TvDetailsFocusAnchor.CHARACTERS_SECTION)
                                    // 区块记账: 两排共用一页 (那层 onFocused 只报得出 CHARACTERS), 各自再报一次才能恢复到
                                    // "离开前那一排"
                                    .onFocusChanged {
                                        charactersRowFocused = it.hasFocus
                                        if (it.hasFocus) {
                                            backLevelOrdinal = TvDetailsSection.CHARACTERS.ordinal
                                            // 同页的制作人员那一排还是占位时, 从这里按下是页内移动 (不经路由登记), 找不到目标就越过去了: 焦点一进来就放它
                                            if (sectionsDemand < TvDetailsSection.STAFF.stage) sectionsDemand = TvDetailsSection.STAFF.stage
                                        }
                                    }
                                    .focusGroup(),
                            )
                        }
                        if (staffRowShown && sectionsStage < TvDetailsSection.STAFF.stage) {
                            RelationsSkeletonSection(pad, characters = false, staff = true)
                        } else if (staffRowShown) {
                            TvDetailsStaffRow(
                                exposedStaff, allStaff, totalStaffCount, imageZoom,
                                horizontalPadding = pad,
                                restoreFocus = restoreSection == TvDetailsSection.STAFF,
                                subjectName = info.displayName,
                                modifier = Modifier
                                    .tvFocusAnchor(anchors, TvDetailsFocusAnchor.STAFF_SECTION)
                                    .onFocusChanged {
                                        staffRowFocused = it.hasFocus
                                        if (it.hasFocus) backLevelOrdinal = TvDetailsSection.STAFF.ordinal
                                    }
                                    .focusGroup(),
                            )
                        }
                    }
                }
            }
            // 末页之前多留一段空白: 上一页 (角色 + 制作人员) 到底之后, 视口里还剩几十 dp, 本页的开头会
            // 顺着露出来 —— 只露"评价"两个字是想要的提示, 露出半截评论卡就难看 (实测卡片探出 36dp,
            // 用户 2026-09-15). 这段空白**加在页与页之间而不是块内**: 页起点是从"评价"标题算的
            // (见 TvDetailsPager), 所以它在本页上完全看不见, 只决定上一页底部露多少.
            //
            // 注意这只对"上一页内容够高"成立: 某个条目若没有制作人员那一排, 上一页变矮, 露出来的自然更多 ——
            // 连续布局的固有性质, 不为此给页面定高 (定高那版把内容挤裁过, 见 2026-09-15 的改版记录).
            if (!videoBackground && sectionsStage >= TvDetailsSection.REVIEWS.stage) {
                Spacer(Modifier.height(TV_LAST_PAGE_LEAD_GAP))
            }
            // 末页: 关联条目 + 评价 (2026-09-15 重排). 「作品信息」块已撤销 (内容与 hero 信息带重复,
            // 别名与精确日期并进了选集页简介的全文弹窗). 内嵌变体的评价在介绍页里, 这里只剩关联条目,
            // 无关联时整块不组合 (上方区块即页面终点, 下键无落点属预期).
            if ((!videoBackground || related.itemCount > 0) && sectionsStage >= TvDetailsSection.REVIEWS.stage) {
                PageSection(
                    pager,
                    page = TvDetailsSection.BELOW.page,
                    scrollState,
                    layoutParams.sectionSpacing,
                    nav = sectionNav,
                    onFocused = {
                        backLevelOrdinal = TvDetailsSection.BELOW.ordinal
                        // 评价之后同页的关联条目比它晚一段: 焦点进了本页就放 (理由同人物页的制作人员那一排)
                        if (sectionsDemand < TvDetailsSection.BELOW.stage) sectionsDemand = TvDetailsSection.BELOW.stage
                    },
                    modifier = Modifier.tvDetailsPrewarm({ prewarmPage == TvDetailsSection.BELOW.page }, belowTopInRoot),
                ) {
                    Column(
                        // 进入落点**不挂在这儿**: 本页现在装着评价 + 关联条目两块, 挂根上的话 requestFocus
                        // 经 enter 落到第一个可聚焦子项 = 评价卡, 于是评价按下键路由到 BELOW 又落回自己
                        // (用户 2026-09-15: "评价往下导航下不去到关联条目"). 锚点挂在关联条目那一列上.
                        Modifier.focusGroup(),
                        // 不用区块间距 (24dp) 而用评价块内部的标题→卡片间距: 评价卡上下两侧的留白就一样大了,
                        // 否则卡片夹在 16 与 24 之间看着偏上 (用户 2026-09-15); 顺带把关联条目提上来 8dp
                        verticalArrangement = Arrangement.spacedBy(TV_REVIEW_HEADER_GAP),
                    ) {
                        // 「作品信息」块 (放送开始 / 话数 / 别名) 2026-09-15 撤掉: 放送时间与话数 hero 的信息带上
                        // 已经写着 ("已完结 · 全 28 话 · 2023年9月"), 这个块**基本是重复的**, 只多出精确到日的日期
                        // 和别名 —— 为这点内容占掉半页不值当. 两样都并进选集页简介的全文弹窗 (见 dialogExtra / dialogMeta).
                        // 评价排在关联条目**之前**: 它是本页的起点, 于是"评价在屏幕上的位置"与有没有关联条目无关
                        // (用户 2026-09-15). 上一页底部也因此恒定露出"评价"两个字, 而不是有时露评价有时露关联条目.
                        //
                        // 两块必须在同一个 PageSection 里 —— 两个 PageSection 用同一个页序号会各自上报这一页的
                        // 起点, 互相覆盖. 没有关联条目时这里就是本页的全部内容, 页起点由实测得出 (见 TvDetailsPager),
                        // 不用分情况写死.
                        if (!videoBackground && comments.itemCount > 0) {
                            TvReviewsPage(
                                comments = comments,
                                totalCount = commentCount,
                                onShowAll = onShowComments,
                                horizontalPadding = pad,
                                anchors = anchors,
                                sectionNav = sectionNav,
                            )
                        }
                        // 比评价晚一段放出 (末页的起点是评价标题, 后接的这一行只往下加高)
                        if (related.itemCount > 0 && sectionsStage >= TvDetailsSection.BELOW.stage) {
                            // 海报墙同款的横滑行 (见 TvNativePosterStrip): 一屏六张, 按需挪, 聚焦只放大加投影、不画框
                            Column(
                                Modifier
                                    // BELOW 的进入落点 (上一块按下键、跨页返回都送到这儿): 必须挂在
                                    // 关联条目这一列, 不能挂末页根上 (见上面那条注释)
                                    .tvFocusAnchor(anchors, TvDetailsFocusAnchor.BELOW_SECTION)
                                    .focusGroup()
                                    // 独立页: 关联卡片上键回评价, 下键就地消费 (本页是页面终点, 防斜跳).
                                    // 内嵌变体维持原空间搜索行为
                                    .ifThen(!videoBackground) {
                                        tvSectionEdge(sectionNav, TvDetailsSection.BELOW, up = true, down = true)
                                    },
                                // 标题到海报的间距同海报墙: 卡聚焦时往上放大
                                verticalArrangement = Arrangement.spacedBy(TV_POSTER_WALL_HEADER_GAP),
                            ) {
                                // 留白只加在标题上; 卡片行全宽出血, 停靠留边由行内
                                // contentPadding 提供 (外层 padding 会在停靠线上硬裁离场卡)
                                SectionHeader(
                                    stringResource(Lang.subject_details_related_subjects),
                                    modifier = Modifier.padding(horizontal = pad),
                                )
                                val navigateToRelated = rememberNavigateToRelatedSubject()
                                // 本页还装着评价块, 分页器按内容高判定焦点下到本行时页面要不要滚 (见 TvDetailsPager);
                                // 海报墙的卡 (1080p 卡宽约 127dp, 海报 + 两行字约 219dp) 比原先 150dp 宽的关联卡矮一截
                                val relatedSnapshot = related.itemSnapshotList
                                val relationLabels = relatedSnapshot.map { info ->
                                    info?.relation?.let { renderSubjectRelation(it) }.orEmpty()
                                }
                                val useOriginalTitle = tvUseOriginalTitle()
                                // 非中文界面: 查到过 TMDB 标题的番用它 (见 SubjectInfo.tvTitle); 看过的番从持久缓存补
                                val tmdbTitles = rememberTvTmdbTitles()
                                FillTvTmdbTextsFromCache(remember(relatedSnapshot) { relatedSnapshot.mapNotNull { it?.subjectId } })
                                val relatedCards = remember(relatedSnapshot, relationLabels, useOriginalTitle, tmdbTitles) {
                                    relatedSnapshot.mapIndexed { i, info ->
                                        info?.let {
                                            TvNativeCard(
                                                imageUrl = it.image,
                                                title = tmdbTitles[it.subjectId] ?: it.preferredDisplayName(useOriginalTitle),
                                                subtitle = relationLabels[i],
                                                subjectId = it.subjectId,
                                            )
                                        }
                                    }
                                }
                                TvNativePosterStrip(
                                    relatedCards,
                                    onClick = { index -> related.peek(index)?.let(navigateToRelated) },
                                    startPadding = pad,
                                    endPadding = pad,
                                )
                            }
                        }
                    }
                }
            }
            // 收尾留白: 最后一个区块 (评价) 比一屏矮时, 滚动量会被内容总高卡住 —— 它的**起点**永远到不了屏幕上方
            // (2026-09-15 截图: 评价标题停在屏幕 26% 处, 上面还挂着关联卡的尾巴). 补一屏的空白让每一页都滚得到自己的起点.
            // 本页的滚动只由焦点吸附驱动 (用户不能自由滚), 这段空白不会被滚进视野
            Spacer(Modifier.height(viewportHeight))
            }
            }
        }
        }
        }
        // 长按角色/制作人员卡片弹出的居中大图. zIndex 置顶: 左缘导航栏用了 1f,
        // 而这一层必须盖住页面上的一切 (它是"只看图"的状态)
        TvZoomedImageOverlay(imageZoom, Modifier.zIndex(2f))
    }
}

/**
 * 详情页左缘 overlay 导航栏, 仅横屏海报首屏显示: 与主页侧边栏完全同一实现 ([TvNavigationSideRail]).
 * 条目也与主页一致 (头像 → 用户信息页 / 搜索 / 探索 / 收藏 / 缓存 / 设置); 头像 selfInfo 就地取.
 * 详情页可经关联条目无限嵌套, 返回键只逐层退, 故本栏在条目上按返回键/右键把焦点还给 Hero 播放按钮
 * (由 [onExitToHero] 处理), 作为一键回主页的逃生通道.
 */
@Composable
internal fun TvDetailsSideRail(
    onExitToHero: () -> Unit,
    /** 非 null 时栏的左上角多一个「返回」(触屏上用). */
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    scrimColor: Color? = null,
    /** 本栏 (含条目) 拿到焦点时上报, 见调用处 —— 它是本页系统兜底的实际落点. */
    onFallbackFocused: () -> Unit = {},
) {
    val navigator = LocalNavigator.current
    // 详情页不显示头像/用户名 (selfInfo = null), 但保留头像槽位使其余按钮位置不变
    TvNavigationSideRail(
        selfInfo = null,
        onAvatarClick = {},
        onExitFocus = onExitToHero,
        scrimColor = scrimColor,
        // 与主页同一份条目, 只差点击行为: 切 tab 前先弹掉整个嵌套栈回主页
        items = buildTvRailItems(
            onSearch = { navigator.navigateSubjectSearch() },
            onNavigateToPage = { navigator.popBackOrNavigateToMain(it) },
            onSettings = { navigator.navigateSettings() },
        ),
        // 触屏的返回钉在栏的左上角 (见 TvNavigationSideRail)
        onBack = onBack,
        // hasFocus 而不是 isFocused: 兜底落到的是栏里的某个**条目**, 栏容器本身不持焦
        modifier = modifier.tvHeroZoomRailSource(ofDetails = true).onFocusChanged { if (it.hasFocus) onFallbackFocused() },
    )
}

/**
 * 图标按钮的字形 (glyph) 尺寸: 侧边栏与 Hero 圆钮共用. 配 32dp 容器,
 * 即 M3 extra-small icon button 规格 (20dp icon / 32dp container).
 */

/**
 * 详情页 backdrop 那套遮罩的声明: 左侧可读性 scrim + 下缘渐隐. 列表页那份见 `tvPageBackdropTreatment`,
 * 放大转场画的是两者的插值 (见 [TvBackdropTreatment]).
 *
 * 左侧的 scrim 只有深色主题有; 浅色主题图左不压 —— 压一层黑的话, 从浅灰底的列表页放大进来左边会由浅变深. 白色标题靠字自己的黑影托住
 * (见 [rememberTvDetailsHeroTextStyle]).
 *
 * 下缘的起点压后 + 底缘留一成不擦: 原来从 0.62 起擦、0.98 擦光, 屏幕下四成完全没有图, 选集卡片那一带整片发黑
 * (常被当成"多压了一层黑遮罩", 其实是图被擦没了).
 */
private fun tvHeroBackdropTreatment(
    solidUnderlay: Color?,
    /** 下缘渐隐的强度 (0..1): 只属于首屏, 翻离首屏时随背景淡出一起收掉 (见 [TvHeroBackdrop]). */
    bottomStrength: Float = 1f,
    /** 浅色主题 (左侧不压暗). */
    light: Boolean = false,
    /** 下缘渐隐整条抬高多少 (占整层高度): 跟着首屏信息带让出的高度走, 见 [TV_DETAILS_EPISODES_PEEK_RESERVE]. */
    bottomLift: Float = 0f,
) = TvBackdropTreatment(
    // 左侧暗色 scrim: 保证浮在图上的白色标题可读
    left = if (light) null else TvBackdropFade(start = 0f, end = 0.55f, maxAlpha = 0.6f, color = Color.Black),
    // 有纯色垫底时画同色渐变 (擦掉 a 露出纯色 C 与在图上叠一层 alpha a 的 C 逐像素相同), 不必开离屏缓冲
    bottom = TvBackdropFade(
        start = 0.72f - bottomLift, end = 1f - bottomLift, maxAlpha = 0.88f * bottomStrength.coerceIn(0f, 1f),
        color = solidUnderlay ?: Color.Black, toEdge = true,
    ),
    bottomDstOut = solidUnderlay == null,
)

/**
 * 详情页首屏压在背景图上的字 (大标题 / 副标题 / 加载占位的转圈与提示): 白字 + 柔和黑影, 深浅色主题一样 (深色图左另压一层黑, 浅色不压,
 * 见 [tvHeroBackdropTreatment]). 浅色主题下列表页 hero 的标题是黑字 ([listTitle]): 放大进来时标题一边平移一边由黑字淡成白字, 缩回时
 * 反过来 (见 [TvHeroTransitionTitle]). 缩回那一层画的标题用同一个阴影, 起步那一帧对得上.
 */
private class TvDetailsHeroTextStyle(
    val title: Color,
    val subtitle: Color,
    /** 加载占位里"网络慢, 第几次尝试"那一行. */
    val note: Color,
    val shadow: Shadow,
    /** 列表页 hero 标题的颜色 (不带阴影), 与本页的标题差得多时才有 (浅色主题的黑字); null = 转场途中不换 (深色). */
    val listTitle: Color?,
)

@Composable
private fun rememberTvDetailsHeroTextStyle(): TvDetailsHeroTextStyle {
    val light = MaterialTheme.colorScheme.surface.luminance() >= 0.5f
    val density = LocalDensity.current
    val listTitle = tvHeroContentColor()
    return remember(light, density, listTitle) {
        with(density) {
            TvDetailsHeroTextStyle(
                title = Color.White,
                subtitle = Color.White.copy(alpha = 0.78f),
                note = Color.White.copy(alpha = 0.85f),
                shadow = tvDetailsTitleShadow(density),
                listTitle = if (light) listTitle else null,
            )
        }
    }
}

/**
 * 首屏大标题位置上的标题 logo (见 ThemeSettings.tvTitleLogoDisplay): 大小与列表页 hero 同一套规则 (见 [rememberTvTitleLogoBox], 两边的标题行高一样,
 * 放大进来只平移), 槽高 = logo 框的高度上限, logo 底对齐左对齐. [logoModifier] 挂在 logo 本身上 (放大转场的平移, 登记的是 logo 的框).
 * 样子按首屏背景图 [backdropUrl] 上 logo 正下方那块判 (排好版就请求, 见 [TvTitleLogoDetailsLooks.request]), 判完才显示 (放大进来时先显示列表页那份);
 * 列表页样子的交叉淡化见 [TvTitleLogoImage]. 图加载失败调 [onFailed], 由调用方换回文字标题.
 */
@Composable
private fun TvHeroTitleLogo(
    logo: TmdbTitleLogo,
    backdropUrl: String?,
    listLook: TvHeroTitleLogoLook?,
    detailsLook: () -> Float,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier,
    logoModifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val sketch = LocalSketch.current
    val context = LocalPlatformContext.current
    val judged = tvDetailsTitleLogoJudged()
    // 图左压着的那层渐变 (深色主题), 判的时候照样压上
    val leftScrim = tvHeroBackdropTreatment(solidUnderlay = null, light = MaterialTheme.colorScheme.surface.luminance() >= 0.5f).left
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val box = rememberTvTitleLogoBox(titleWidthPx = constraints.maxWidth) ?: return@BoxWithConstraints
        val size = box.sizeOf(logo.aspectRatio)
        Box(
            Modifier
                .height(with(density) { box.maxHeightPx.toDp() })
                .then(
                    if (judged && backdropUrl != null) {
                        // 槽的位置 (不含 logo 自己的转场平移): logo 贴左下角. 背景图铺满整个根
                        Modifier.onGloballyPositioned { coordinates ->
                            val slot = coordinates.boundsInRoot()
                            val root = coordinates.findRootCoordinates().size
                            TvTitleLogoDetailsLooks.request(
                                sketch, context, logo, size, backdropUrl,
                                logoRect = Rect(slot.left, slot.bottom - size.heightPx, slot.left + size.widthPx, slot.bottom),
                                backdropRect = Rect(0f, 0f, root.width.toFloat(), root.height.toFloat()),
                                leftScrim = leftScrim,
                            )
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            TvTitleLogoImage(
                logo,
                size,
                look = tvDetailsTitleLogoLook(logo, backdropUrl),
                listLook = listLook,
                detailsLook = detailsLook,
                onFailed = onFailed,
                modifier = Modifier.align(Alignment.BottomStart).then(logoModifier),
            )
        }
    }
}

/**
 * 一张标题 logo, 显示 [size] (px), 本页的样子是 [look] (见 [tvDetailsTitleLogoLook]; null = 还没判完, 有 [listLook] 时先按它画, 否则先不画).
 * 放大 / 缩回途中列表页那头的 logo 可能是另一个样子 ([listLook] 非 null: 浅色主题的黑字底, 或两边各按各的背景判的颜色): 再叠一份列表页样子的,
 * 按 [detailsLook] (绘制里读) 交叉淡化, 同 [TvHeroTransitionTitle]. 首屏与缩回层共用.
 */
@Composable
private fun TvTitleLogoImage(
    logo: TmdbTitleLogo,
    size: TvTitleLogoSize,
    look: TvHeroTitleLogoLook?,
    listLook: TvHeroTitleLogoLook?,
    detailsLook: () -> Float,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val url = logo.url(size.widthPx)
    Box(modifier.size(with(density) { size.widthPx.toDp() }, with(density) { size.heightPx.toDp() })) {
        if (listLook != null) {
            TvTitleLogoLayer(
                logo,
                url,
                listLook,
                Modifier.matchParentSize().graphicsLayer { alpha = 1f - detailsLook() },
            )
        }
        val shown = look ?: listLook ?: return@Box
        TvTitleLogoLayer(
            logo,
            url,
            shown,
            Modifier.matchParentSize().graphicsLayer { if (listLook != null) alpha = detailsLook() },
            onFailed = onFailed,
        )
    }
}

/**
 * 标题 logo 的一层, 画成 [look] 的样子. 这张图别处 (列表页原生文字块、占位页、放大 / 缩回层) 已经解好过就同步画出来 (见 [TvTitleLogoBitmaps]),
 * 交接时第一帧就有图; 没有才走图片请求, 解好记下给后面接手的用.
 */
@Composable
private fun TvTitleLogoLayer(
    logo: TmdbTitleLogo,
    url: String,
    look: TvHeroTitleLogoLook,
    modifier: Modifier,
    onFailed: () -> Unit = {},
) {
    val ready = remember(logo, look) { TvTitleLogoBitmaps.get(logo, look.flipLightText, look.force) }
    if (ready != null) {
        Image(ready, contentDescription = null, modifier, alignment = Alignment.BottomStart, contentScale = ContentScale.Fit)
        return
    }
    AsyncImage(
        url,
        contentDescription = null,
        modifier,
        onSuccess = { success ->
            success.bitmap?.let { TvTitleLogoBitmaps.put(logo, look.flipLightText, it, look.force) }
        },
        onError = { onFailed() },
        contentScale = ContentScale.Fit,
        alignment = Alignment.BottomStart,
        crossfade = false,
        transformations = listOfNotNull(look.tvLogoTransformation()),
    )
}

/**
 * 详情页上 [logo] 的样子 (null = 还没判完): 按设置 (ThemeSettings.tvTitleLogoDisplay) ——
 *  - 看不清时自动调色: 按首屏背景图 [backdropUrl] (连同图左压着的渐变) 判出来的 (见 [TvTitleLogoDetailsLooks]; 背景图迟迟不来先照白字底翻色);
 *  - 看不清时显示文字: 原样, 判完才显示 (判出看不清时这部的 logo 各处都换成文字, 见 TvTitleLogoUnreadable);
 *  - 不调色: 原样, 不判.
 */
@Composable
private fun tvDetailsTitleLogoLook(logo: TmdbTitleLogo, backdropUrl: String?): TvHeroTitleLogoLook? {
    val display = LocalThemeSettings.current.tvTitleLogoDisplay
    if (!tvDetailsTitleLogoJudged()) return TV_DETAILS_TITLE_LOGO_ORIGINAL
    val decided = backdropUrl?.let { TvTitleLogoDetailsLooks.of(logo, it) } ?: return null
    return if (display == TvTitleLogoDisplay.Auto) decided else TV_DETAILS_TITLE_LOGO_ORIGINAL
}

/** 详情页首屏的 logo 要不要按背景图判 (见 [tvDetailsTitleLogoLook]): 自动调色与看不清时显示文字两档. */
@Composable
private fun tvDetailsTitleLogoJudged(): Boolean {
    val display = LocalThemeSettings.current.tvTitleLogoDisplay
    return display == TvTitleLogoDisplay.Auto || display == TvTitleLogoDisplay.TextWhenUnreadable
}

private val TV_DETAILS_TITLE_LOGO_ORIGINAL = TvHeroTitleLogoLook(flipLightText = null)

/**
 * 放大 / 缩回途中的大标题. [listColor] 非 null 时 (浅色主题: 列表页 hero 是黑字) 叠两份 —— 列表页的样子 ([listColor], 不带阴影) 与本页的
 * 样子 ([color] + [shadow]), 按 [detailsLook] (0 = 列表页那份, 1 = 本页那份, 绘制里读) 交叉淡化: 放大时先在原地由黑变白再平移, 缩回反过来
 * (见 [TvHeroZoomHandoff.Session.titleDetailsLook]); 列表页标题已经是本页的样子 (整屏背景点开时在列表页就变了白) 时 [detailsLook] 恒为 1, 只平移. 两份同一套排字
 * (详情页的字号), 位置与缩放都在外面的 [modifier] 上. [listColor] 为 null 时就是一个 Text.
 */
@Composable
private fun TvHeroTransitionTitle(
    text: String,
    color: Color,
    shadow: Shadow?,
    listColor: Color?,
    detailsLook: () -> Float,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    val style = MaterialTheme.typography.headlineLarge
    if (listColor == null) {
        Text(text, modifier, style = style.copy(shadow = shadow), color = color, maxLines = maxLines, overflow = overflow)
        return
    }
    Box(modifier) {
        // 逐绘制指令乘透明度, 不开离屏层: 字与自己的阴影叠着的那一点点透出来看不出
        Text(
            text,
            Modifier.graphicsLayer {
                alpha = 1f - detailsLook()
                compositingStrategy = TvModulateAlphaCompositing
            },
            style = style,
            color = listColor,
            maxLines = maxLines,
            overflow = overflow,
        )
        Text(
            text,
            Modifier.graphicsLayer {
                alpha = detailsLook()
                compositingStrategy = TvModulateAlphaCompositing
            },
            style = style.copy(shadow = shadow),
            color = color,
            maxLines = maxLines,
            overflow = overflow,
        )
    }
}

/** 放大途中标题像本页的程度 (见 [TvHeroTransitionTitle], [TvHeroZoomHandoff.Session.titleDetailsLook]); 没有会话 = 1. 绘制里读. */
private fun tvHeroZoomTitleLook(session: TvHeroZoomHandoff.Session?): Float = session?.titleDetailsLook ?: 1f

/** 放大期间标题 logo 像本页那份的程度 (见 [TvHeroZoomHandoff.Session.logoDetailsLook]); 不在放大 = 1. */
private fun tvHeroZoomLogoLook(session: TvHeroZoomHandoff.Session?): Float = session?.logoDetailsLook ?: 1f

/**
 * 某条边此刻的软边带宽 (本层坐标). [gap] = 这条边全程要走的距离 (根坐标), [scale] = 本层这一轴此刻的缩放.
 *
 * 带宽不超过 [gap] × [remaining]: 贴着屏幕边的边 (探索 / 追番 / 搜索页 hero 的右缘与上缘) 本该没有软边, 而源框是量出来的 (左上角取整
 * 像素、右下角按缩放后的宽高算), 常差零点几个像素. 不按距离封顶的话, 这零点几个像素会长出一条 [base] 宽的软边, 擦出下面垫着的底色,
 * 浅色主题下是右缘一道白色羽化, 撤层那一下又突然没了.
 */
private fun tvHeroSoftEdgeBand(gap: Float, base: Float, remaining: Float, scale: Float): Float {
    if (gap <= 0f || base <= 0f || scale <= 0f) return 0f
    return minOf(base, gap * remaining) / scale
}

/**
 * 这一帧还画不画得出软边 —— **按真实几何算**, 与绘制处同源.
 *
 * 原来写成 `(1-t)^曲线 × 比例 > 0.001`, 等价于 `t < 0.734`, 既没用源框尺寸也没用边距和缩放: 按探索页
 * 0.66 屏高 / 1920×1080 算, 在那个切换点左边还有 3.26 个屏幕像素、下边 1.84 个, 于是放大时突然撤掉、
 * 缩小时突然出现, 4K 下更宽 (2026-09-16 审查).
 *
 * 两处 (离屏判据 / 绘制判据) 必须共用它: 分开写就会出现"离屏关了却还在 DstOut 擦穿底层"那种错误.
 */
private fun tvHeroSoftEdgeVisible(zoomFrom: Rect, box: Rect, size: Size, t: Float): Boolean {
    if (t >= 1f || size.width <= 0f || size.height <= 0f) return false
    val sx = lerp(zoomFrom.width / size.width, 1f, t)
    val sy = lerp(zoomFrom.height / size.height, 1f, t)
    val short = minOf(zoomFrom.width, zoomFrom.height)
    val remaining = (1f - t).coerceAtLeast(0f).pow(TV_HERO_SOFT_EDGE_CURVE)
    val base = short * TV_HERO_SOFT_EDGE_FRACTION
    val baseBottom = short * TV_HERO_SOFT_EDGE_BOTTOM_FRACTION
    return tvHeroSoftEdgeBand(zoomFrom.left - box.left, base, remaining, sx) > 0.5f ||
            tvHeroSoftEdgeBand(box.right - zoomFrom.right, base, remaining, sx) > 0.5f ||
            tvHeroSoftEdgeBand(zoomFrom.top - box.top, base, remaining, sy) > 0.5f ||
            tvHeroSoftEdgeBand(box.bottom - zoomFrom.bottom, baseBottom, remaining, sy) > 0.5f
}

/**
 * 软边最宽时占源框短边的比例 (左 / 右 / 上), 见 [TvPolishFlags.zoomSoftEdge].
 * 半径随"离满屏还有多远"长: 满屏为 0, 贴回 hero 框时取这个值. 2026-09-16 用户逐帧调定.
 */
private const val TV_HERO_SOFT_EDGE_FRACTION = 0.20f

/** 下缘软边的比例, 与其余三边分开: 下缘本来就压着一条宽渐隐带 (占层高的后 28%, 见 tvHeroBackdropTreatment). */
private const val TV_HERO_SOFT_EDGE_BOTTOM_FRACTION = 0.20f

/**
 * 软边半径随进度生长的曲线指数: 半径 = 最大值 × (离满屏的距离)^指数.
 *
 * 1 = 线性, **> 1 = 前段慢、末段快**. 线性时落位前那一小段看得出突变 —— 羽化要在很短的时间里从"还很窄"接上
 * 列表页本身很宽的那条渐隐带; 指数拉大等于把生长推到末尾集中完成. 4.0 是 2026-09-16 用户逐帧比对定的.
 */
private const val TV_HERO_SOFT_EDGE_CURVE = 4.0f

/** 详情页侧边栏遮罩: surface 向 surfaceTint (封面取色动态主色) 的偏移比例, 调大主题色更浓. */
private const val TV_DETAILS_RAIL_SCRIM_TINT = 0.35f

/**
 * 详情页侧边栏遮罩向黑压深的比例 —— 浅色 (白天) 主题档.
 * 调小更浅 (0 = 不压深, 纯主题色面板); 白天面板浅、文字图标是深色 (onSurface), 越浅反而对比越高.
 */
private const val TV_DETAILS_RAIL_SCRIM_DARKEN_LIGHT = 0.06f

/** 详情页侧边栏遮罩向黑压深的比例 —— 深色 (黑夜) 主题档. 深色底配浅色文字, 压深无碍可读. */
private const val TV_DETAILS_RAIL_SCRIM_DARKEN_DARK = 0.35f

/**
 * Hero 标题顶部留白的视觉补偿: 标题列自带 top 8dp + headlineLarge 行高顶部内衬约 12dp,
 * 从名义顶部留白中减去, 使字形上缘到屏幕上边界的距离 ≈ 字形左缘到左边界的距离.
 */
private val TV_HERO_TITLE_TOP_TRIM = 20.dp

/** 展开按钮的圆角. */
private val TV_SUMMARY_EXPAND_CORNER = 8.dp

/**
 * 展开按钮常态底色的不透明度 ("玻璃"): 半透明到能透出底下的背景图, 又足以把文字从图上托起来.
 * 全透明的话按钮只剩文字, 在花哨的 backdrop 上认不出是个可按的东西.
 */
private const val TV_SUMMARY_EXPAND_GLASS_ALPHA = 0.4f

/** 选集信息行里剧集简介的行数上限 (全文在长按卡片的本集详情弹窗里). */
private const val TV_EPISODE_DESC_MAX_LINES = 3

/**
 * 别名段落, 进简介全文弹窗的正文末尾. 没有别名就返回 null (弹窗里不多出一个空标题).
 *
 * 原本有个独立的「作品信息」区块 (放送开始 / 话数 / 别名), 2026-09-15 撤掉了: 放送时间与话数
 * hero 的信息带上已经写着 ("已完结 · 全 28 话 · 2023年9月"), 那个块**基本是重复的**, 只多出
 * 精确到日的日期和别名 —— 为这点内容占掉半页不值当.
 */
@Composable
internal fun subjectAliasesText(info: SubjectInfo): String? =
    info.aliases.takeIf { it.isNotEmpty() }
        ?.let { stringResource(Lang.subject_details_aliases) + "\n" + it.joinToString(" / ") }

/** 简介全文弹窗底行的一行元信息: 精确到日的放送日期 + 正片话数 (见 [subjectAliasesText]). */
@Composable
internal fun subjectMetaLine(info: SubjectInfo, mainEpisodeCount: Int?): String? {
    val parts = buildList {
        if (info.airDate.isValid) {
            add(
                stringResource(
                    Lang.subject_details_air_date_format,
                    info.airDate.year.toString(),
                    info.airDate.month.toString(),
                    info.airDate.day.toString(),
                ),
            )
        }
        if (mainEpisodeCount != null) {
            add(stringResource(Lang.subject_details_total_episodes) + " " + mainEpisodeCount)
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/**
 * 截断简介: 正文**不可聚焦**, 溢出时右下角出现展开按钮, 按下开纯文字弹窗读全文.
 *
 * 为什么正文不参与焦点: TV 上每个焦点停留点都要一次按键, 而正文一旦可聚焦就有歧义 ——
 * 「按下键是滚动文字还是移到下一行?」主流流媒体 (Netflix / Prime Video / Disney+) 一律不让正文
 * 可聚焦, 全文放在显式入口后面的弹层里. 弹窗是模态, 里面没有别的焦点目标, 上下键滚动天然无歧义.
 *
 * 尾部按 [DETAILS_TEXT_END_RESERVE] **恒定**预留 (不随是否截断变化): 否则「是否截断」由排版
 * 决定、而预留又会改变排版, 互为因果会抖动. 该常量与集简介共用, 两块正文宽度因此完全一致.
 */
@Composable
private fun TvTruncatedSummary(
    summary: String,
    /** 全文弹窗的标题; null = 不提供展开入口 (全文在别处, 如长按卡片的本集详情弹窗). */
    dialogTitle: String?,
    modifier: Modifier = Modifier,
    /** 文字样式; null 用 bodyMedium. */
    style: TextStyle? = null,
    /** 块内边距; 与集简介右侧时长/日期的上下内收共用同一常量 (两者要行对行齐平). */
    contentPadding: Dp = DETAILS_TEXT_CONTENT_PADDING,
    /** 最大行数; null = 按父级给的高度截断 (占满剩余空间). */
    maxLines: Int? = null,
    /**
     * 最小行数: 恒定预留这么多行的高度, 内容再短也不缩 —— 切集时简介长短不同, 不预留会让
     * 下方卡片行跳动. 与 [maxLines] 取同值即「固定 N 行」.
     *
     * 用 minLines 而不是给容器写死 dp: 排版真正的约束是容器高度, 标称行高又摊不平首行的字体
     * 内衬, 算出来的 dp 只要差几像素末行就被裁掉 (表现为设了 maxLines=3 却只显示 2 行).
     */
    minLines: Int? = null,
    /**
     * 即使没被截断也渲染展开按钮. 调用方需要本块提供页面**唯一**焦点目标时传 true
     * (无分集的条目 / 播放器内嵌介绍页), 否则整页可能没有任何可聚焦元素, 向下导航会整页跳过.
     */
    alwaysShowExpand: Boolean = false,
    /** 展开按钮的外部修饰符 (页面级焦点锚点挂载点). */
    expandModifier: Modifier = Modifier,
    /** 展开按钮上键的显式出口 (内嵌介绍页: 回播放器选集条). */
    onNavigateUp: (() -> Unit)? = null,
    /**
     * 上报当前是否渲染了展开按钮. 调用方据此决定别处的按键落点要不要指向它 ——
     * 按钮不存在时那个请求器未附着, 指过去会变成"按了没反应".
     */
    onExpandButtonPresenceChange: ((Boolean) -> Unit)? = null,
    /**
     * 只在全文弹窗里出现、不进块内截断文字的补充段落 (条目详情页用它放别名).
     *
     * 原本有个独立的"作品信息"区块 (放送开始 / 话数 / 别名), 2026-09-15 撤掉了: 放送时间与话数
     * hero 的信息带上已经写着 ("已完结 · 全 28 话 · 2023年9月"), 那个块**基本是重复的**, 只多出
     * 精确到日的日期和别名 —— 为这点内容占掉半页不值当. 日期进 [dialogMeta], 别名进这里.
     */
    dialogExtra: String? = null,
    /** 全文弹窗底行右端的一行元信息 (见 AniScrollableTextDialog 的 meta). */
    dialogMeta: String? = null,
    /** 全文弹窗底部操作按钮的文字 (见 AniScrollableTextDialog 的 action); 与 [onDialogAction] 都给了才放按钮. */
    dialogActionLabel: String? = null,
    /** 全文弹窗底部操作按钮按下 (弹窗先关掉). */
    onDialogAction: (() -> Unit)? = null,
    /**
     * 展开按钮坐在**正文末行右边** (参照 Prime Video 的"更多"), 正文相应不留底内边距 ——
     * 那一截原本就是给贴在块底的按钮让位的.
     *
     * 只有独立详情页的选集页这么排: 它下面紧接着选集卡, 按钮贴块底时正文与卡片之间白空一行.
     * 内嵌介绍页下面接的是标签墙, 间距另有标定 (见 TV_EMBEDDED_SUMMARY_HEIGHT), 保持原样.
     */
    expandOnLastLine: Boolean = false,
) {
    val textStyle = style ?: MaterialTheme.typography.bodyMedium
    // summary 变化 (切集 / 兜底简介到达) 时重新判定截断
    var truncated by remember(summary) { mutableStateOf(false) }
    var showDialog by remember { mutableStateOf(false) }
    // **正持焦时按钮不销毁** (2026-08-26 真机日志抓到的链条): 进页 episodes 还没到的窗口里
    // 用户按下键, 焦点落到本按钮 (当时 alwaysShowExpand=true, 它是选集页唯一焦点目标);
    // 几十 ms 后 episodes 到位, alwaysShowExpand 翻 false, 简介不长 -> 按钮销毁把焦点带走,
    // 全局兜底把焦点塞给最左的侧边栏 -> "进详情页侧边栏自己弹开". 持焦期间粘住, 失焦后再收.
    var expandFocused by remember { mutableStateOf(false) }
    // 展开按钮的落位: 正文末行的中线与按钮自身高度 (都是排版后才知道的量, 见按钮那里的说明)
    var lastLineCenterPx by remember { mutableFloatStateOf(0f) }
    var expandHeightPx by remember { mutableIntStateOf(0) }
    val contentPaddingPx = with(LocalDensity.current) { contentPadding.toPx() }
    val showExpand = dialogTitle != null && (truncated || alwaysShowExpand || expandFocused)
    LaunchedEffect(showExpand) { onExpandButtonPresenceChange?.invoke(showExpand) }
    Box(modifier) {
        // 内层这一圈 Box 只包住正文的高度. 按钮要贴的是**正文末行**而不是本块的下边界 ——
        // 本块常被 weight 拉满剩余空间, 而正文按整行收敛, 下面必然余出一截; 直接对齐外层
        // BottomEnd 会掉到那一截的底部, 离末行老远.
        Box(Modifier.fillMaxWidth()) {
            Text(
                summary,
                Modifier.fillMaxWidth()
                    .padding(
                        start = contentPadding,
                        top = contentPadding,
                        end = contentPadding,
                        // 见 [expandOnLastLine]: 那一截原本是给贴在块底的按钮让位的, 按钮挪到末行
                        // 右边之后还给正文, 正好多排一行
                        bottom = if (expandOnLastLine) 0.dp else contentPadding,
                    )
                    // 只有可能出按钮时才在这里留位: 没有展开入口的正文块 (集简介, 全文在长按
                    // 弹窗里) 由调用方自己按同一个常量留 —— 那截预留归时长/日期用
                    .ifThen(dialogTitle != null) { padding(end = DETAILS_TEXT_END_RESERVE) },
                style = textStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = maxLines ?: Int.MAX_VALUE,
                minLines = minLines ?: 1,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    truncated = result.hasVisualOverflow
                    // 末行的墨迹带 (相对本 Box: 正文自己还内缩了 contentPadding), 给按钮定位用
                    val last = (result.lineCount - 1).coerceAtLeast(0)
                    lastLineCenterPx = contentPaddingPx +
                            (result.getLineTop(last) + result.getLineBottom(last)) / 2f
                },
            )
            if (showExpand) {
                TvSummaryExpandButton(
                    onClick = { showDialog = true },
                    onNavigateUp = onNavigateUp,
                    modifier = (
                            if (expandOnLastLine) {
                                // **垂直居中对齐到正文末行**. 按钮 (~28dp) 比一行正文 (~20dp) 高, 而正文块
                                // 的下边界还含着末行的行距下半段 —— 底边对齐会把整个按钮压到末行下面去,
                                // 看着就像正文后面多空了一行. 按内容坐标算而不是靠对齐: 末行位置只有排版
                                // 完才知道.
                                Modifier.align(Alignment.TopEnd)
                                    .padding(end = contentPadding)
                                    .offset {
                                        IntOffset(0, (lastLineCenterPx - expandHeightPx / 2f).roundToInt())
                                    }
                                    .onSizeChanged { expandHeightPx = it.height }
                            } else {
                                // 与正文同一内边距: 按钮下边界与正文末行下边界齐平
                                Modifier.align(Alignment.BottomEnd).padding(contentPadding)
                            }
                            )
                        .onFocusChanged { expandFocused = it.hasFocus } // 见 showExpand: 持焦时粘住
                        .restoreFocusAfter(showDialog)
                        .then(expandModifier),
                )
            }
        }
    }
    if (showDialog && dialogTitle != null) {
        AniScrollableTextDialog(
            title = dialogTitle,
            text = if (dialogExtra.isNullOrBlank()) summary else summary + "\n\n" + dialogExtra,
            onDismissRequest = {
                showDialog = false
            },
            meta = dialogMeta,
            action = if (dialogActionLabel != null && onDialogAction != null) {
                { actionModifier ->
                    AniFocusActionButton(
                        onClick = {
                            showDialog = false
                            onDialogAction()
                        },
                        modifier = actionModifier,
                    ) {
                        Text(dialogActionLabel, style = MaterialTheme.typography.labelLarge)
                    }
                }
            } else {
                null
            },
        )
    }
}

/**
 * 简介右下角的展开按钮: 圆角矩形 + 文字, 常态半透明玻璃底, 聚焦时填充主题色.
 *
 * 用文字而不是省略号图标: 图标要靠猜, 文字直接说明按下去会发生什么. Apple TV 的做法是在截断
 * 的正文末尾直接接一个 "... More" (tvOS 社区据此做了 TvOSMoreButton 组件), 即入口就在文字被
 * 切断的那个位置 —— 这里沿用同一逻辑, 把它放进正文块的右下角.
 */
@Composable
private fun TvSummaryExpandButton(
    onClick: () -> Unit,
    onNavigateUp: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(TV_SUMMARY_EXPAND_CORNER),
            color = if (focused) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = TV_SUMMARY_EXPAND_GLASS_ALPHA)
            },
            interactionSource = interactionSource,
            modifier = onNavigateUp?.let { up ->
                modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                        up()
                        true
                    } else {
                        false
                    }
                }
            } ?: modifier,
        ) {
            Text(
                stringResource(Lang.subject_details_show_more),
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                // 玻璃底上用 onSurface (而非正文的 onSurfaceVariant): 底色已被压深, 弱化色会糊掉
                color = if (focused) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

/**
 * Hero 信息带中列: 左 = 统计数字 + 连载信息 (总高对齐左列按钮块); 右 = 标签墙 (三行截断).
 *
 * 标签平时即可聚焦/点击; 放不下时"显示更多"跟在最后一个可见标签右边 (FlowRow overflow).
 * 按下"显示更多"弹出标签菜单 (Popup, 同选集网格菜单形态): 尽可能显示全部标签,
 * 放不下时纵向导航自动滚动; Popup 独立于页面, 页面绝不会跟着滚. 返回键关闭菜单,
 * 焦点回到"显示更多".
 *
 * 点击标签跳转搜索后返回本页: [browseMode] (菜单开合)/[focusedTagIndex]/[restorePending]
 * 由调用方 rememberSaveable 保留, 重组时菜单原样恢复, 焦点直接回到最后聚焦的标签上.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvHeroInfoColumn(
    state: SubjectDetailsState,
    info: SubjectInfo,
    onClickTag: (Tag) -> Unit,
    browseMode: Boolean,
    onBrowseModeChange: (Boolean) -> Unit,
    /** 最后聚焦的标签下标 (-1 无), 跨页面往返恢复焦点用. */
    focusedTagIndex: Int,
    onFocusedTagIndexChange: (Int) -> Unit,
    /** 为 true 时 (点击标签跳转后返回, 菜单开合状态) 菜单打开后恢复焦点到 [focusedTagIndex]. */
    restorePending: Boolean,
    onRestoreConsumed: () -> Unit,
    /** 页面统一焦点锚点调度器: 标签墙恢复 (TAG_WALL) 与菜单关闭归还 (TAG_SHOW_MORE) 走它. */
    anchors: TvFocusScope,
    /** 截断态标签墙的跨页恢复目标下标 (进页快照, -1 = 无): 该标签挂 TAG_WALL 锚点请求器. */
    wallRestoreIndex: Int,
    modifier: Modifier = Modifier,
) {
    val uiState by state.uiState.collectAsStateWithLifecycle()
    val tags = info.tags

    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        // 左: 连载信息在上, 垂直中心对齐左列 44dp 圆钮行的中心; 统计数字在下,
        // 垂直中心对齐 38dp 播放按钮的中心 (44 + SpaceBetween 自动 10 + 38 与左列几何同构;
        // 三列底对齐, 总高一致, 顶也是对齐的)
        Column(
            Modifier.height(TV_HERO_MIDDLE_HEIGHT),
            verticalArrangement = Arrangement.SpaceBetween,
            // 列宽 = 两块中较宽者, 窄的一块水平居中 —— 连载信息与统计数字的水平中心对齐
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.height(TV_CAPSULE_SIZE).offset(y = TV_AIRING_ALIGN_TRIM),
                contentAlignment = Alignment.CenterStart,
            ) {
                // 两行内容比锚定盒 (圆钮行高, 32dp) 高: 无界测量 + 居中对齐,
                // 超出部分对称溢出而不是被盒子底边裁掉 (圆钮从 44dp 缩小后两行放不下了)
                Column(
                    Modifier.wrapContentHeight(align = Alignment.CenterVertically, unbounded = true),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        renderSubjectSeason(info.airDate),
                        // 连载信息整体比统计数字小一号 (titleSmall / labelMedium)
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    CompositionLocalProvider(
                        LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        AiringLabel(
                            state.rememberTmdbAiringLabelState(uiState),
                            style = MaterialTheme.typography.labelMedium,
                            progressColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Box(
                Modifier.height(38.dp).offset(y = TV_STATS_ALIGN_TRIM),
                contentAlignment = Alignment.CenterStart,
            ) {
                // 同上: 内容高于锚定盒时无界测量, 对称溢出不裁剪
                Box(Modifier.wrapContentHeight(align = Alignment.CenterVertically, unbounded = true)) {
                    TvCompactStatsRow(info.collectionStats)
                }
            }
        }
        // 右: 标签墙, 占剩余宽度. 容器与左列按钮块同高, 内容顶对齐 —— 顶行顶缘 = 块顶 =
        // 连载信息顶缘 (连载信息盒在中列顶部), 超出块高的部分向下溢出.
        TvHeroTagsWall(
            tags = tags,
            onClickTag = onClickTag,
            browseMode = browseMode,
            onBrowseModeChange = onBrowseModeChange,
            focusedTagIndex = focusedTagIndex,
            onFocusedTagIndexChange = onFocusedTagIndexChange,
            restorePending = restorePending,
            onRestoreConsumed = onRestoreConsumed,
            anchors = anchors,
            wallRestoreIndex = wallRestoreIndex,
            modifier = Modifier.weight(1f).height(TV_HERO_MIDDLE_HEIGHT),
            flowModifier = Modifier.fillMaxWidth()
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .offset(y = TV_TAGS_ALIGN_TRIM),
        )
    }
}

/**
 * 标签墙: 三行截断的 FlowRow (行尾"显示更多"按钮, TAG_SHOW_MORE 锚点) + 弹出的完整
 * 标签菜单. 独立详情页信息带 ([TvHeroInfoColumn]) 与播放器内嵌介绍页信息带
 * ([TvEmbeddedHeroPage]) 共用; 几何差异 (定高/对齐微调) 由 [modifier]/[flowModifier] 注入.
 *
 * wrapContentHeight(unbounded) 由调用方按需传入: FlowRow 需用无限高度测量 —— 若受容器
 * 约束, FlowRow 的 overflow 逻辑会把放不下的一整行标签丢掉 (曾导致少一行).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvHeroTagsWall(
    tags: List<Tag>,
    onClickTag: (Tag) -> Unit,
    browseMode: Boolean,
    onBrowseModeChange: (Boolean) -> Unit,
    focusedTagIndex: Int,
    onFocusedTagIndexChange: (Int) -> Unit,
    restorePending: Boolean,
    onRestoreConsumed: () -> Unit,
    anchors: TvFocusScope,
    wallRestoreIndex: Int,
    modifier: Modifier = Modifier,
    flowModifier: Modifier = Modifier.fillMaxWidth(),
    /** 截断行数 (超出进"显示更多"菜单). */
    maxLines: Int = 3,
) {
    Box(modifier, contentAlignment = Alignment.TopStart) {
        FlowRow(
            flowModifier,
            horizontalArrangement = Arrangement.spacedBy(TV_TAGS_WALL_GAP),
            verticalArrangement = Arrangement.spacedBy(TV_TAGS_WALL_GAP),
            maxLines = maxLines,
            overflow = FlowRowOverflow.expandIndicator {
                TvShowMoreTagsButton(
                    onClick = { onBrowseModeChange(true) },
                    // 菜单关闭后焦点归还本按钮 (TAG_SHOW_MORE 锚点)
                    modifier = Modifier
                        .tvFocusAnchor(anchors, TvDetailsFocusAnchor.TAG_SHOW_MORE),
                )
            },
        ) {
            tags.forEachIndexed { i, tag ->
                TvTagChip(
                    tag.name,
                    Modifier
                        // 跨页返回的恢复目标标签挂 TAG_WALL 锚点 (附着后由调度器送达并确认)
                        .ifThen(i == wallRestoreIndex) {
                            tvFocusAnchor(anchors, TvDetailsFocusAnchor.TAG_WALL)
                        }
                        .onFocusChanged {
                            if (it.isFocused) onFocusedTagIndexChange(i)
                        }
                        .clickable { onClickTag(tag) },
                )
            }
        }
        TvTagsMenu(
            // 只在本页是栈顶时展开: 点菜单里的标签跳搜索页后 browseMode 仍为真 (返回要照原样恢复), 而菜单是独立的可聚焦
            // 窗口, 不关的话一直盖在搜索页上吃按键, 按确认又点一个标签 (2026-09-14 审查). 返回后本页回到栈顶, 菜单照原样展开
            expanded = browseMode && LocalPageIsForeground.current.value,
            tags = tags,
            onClickTag = onClickTag,
            initialFocusIndex = if (restorePending && focusedTagIndex >= 0) focusedTagIndex else 0,
            onTagFocused = onFocusedTagIndexChange,
            onRestoreConsumed = onRestoreConsumed,
            onDismissRequest = {
                onBrowseModeChange(false)
                anchors.request(TvDetailsFocusAnchor.TAG_SHOW_MORE)
            },
        )
    }
}

/** 标签墙里标签之间的横纵间距. */
private val TV_TAGS_WALL_GAP = 4.dp

/**
 * "显示更多"弹出的标签菜单: 从锚点上方弹出 (同选集网格菜单的形态与定位), 尽可能显示全部标签;
 * 放不下时纵向移动焦点自动滚动 (菜单内恢复默认 BringIntoView), 可导航到所有标签.
 * Popup 独立于页面滚动容器, 页面不会跟着动. 返回键/点击外部关闭.
 *
 * 外观同玻璃弹窗 ([AniGlassPopupSurface]; 滚不完的那一边渐隐), 标签是弹窗里的胶囊 ([AniFocusChip]) —— 与搜索页筛选弹窗
 * 里的标签长得一样; 页面上标签墙那种玻璃小标签是给背景图上用的.
 *
 * 需组合在锚点 (标签墙) 所在的 Box 内.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun TvTagsMenu(
    expanded: Boolean,
    tags: List<Tag>,
    onClickTag: (Tag) -> Unit,
    onDismissRequest: () -> Unit,
    /** 打开时聚焦的标签下标 (跨页返回时为上次聚焦的标签, 平时为 0). */
    initialFocusIndex: Int = 0,
    onTagFocused: (Int) -> Unit = {},
    onRestoreConsumed: () -> Unit = {},
) {
    if (!expanded || tags.isEmpty()) return
    val density = LocalDensity.current
    val positionProvider = remember(density) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val gap = with(density) { 8.dp.roundToPx() }
                val x = anchorBounds.left
                    .coerceAtMost(windowSize.width - popupContentSize.width)
                    .coerceAtLeast(0)
                val y = (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(0)
                return IntOffset(x, y)
            }
        }
    }
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        // 页面级禁用了 BringIntoView; 菜单内恢复默认行为, 焦点纵向移动时自动滚动
        val defaultBringIntoView = remember { object : BringIntoViewSpec {} }
        CompositionLocalProvider(LocalBringIntoViewSpec provides defaultBringIntoView) {
            val initialIndex = initialFocusIndex.coerceIn(tags.indices)
            val initialModifier = Modifier.tvWindowInitialFocus()
            AniGlassPopupSurface(
                // Popup 是独立窗口, 按键到不了播放页的根路由 (播放器内嵌详情页也开得出这个菜单)
                Modifier.tvOverlayWindowKeys(onDismissRequest).width(560.dp).heightIn(max = 400.dp),
            ) {
                val scrollState = rememberScrollState()
                ProvideScrollFadeFocusMargin {
                FlowRow(
                    Modifier
                        .padding(CENTERED_PANEL_CONTENT_PADDING)
                        .aniVerticalScrollFade(scrollState)
                        .verticalScroll(scrollState),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tags.forEachIndexed { i, tag ->
                        AniFocusChip(
                            text = tag.name,
                            selected = false,
                            onClick = { onClickTag(tag) },
                            modifier = Modifier
                                .then(if (i == initialIndex) initialModifier else Modifier)
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        onTagFocused(i)
                                        if (i == initialIndex) onRestoreConsumed()
                                    }
                                },
                        )
                    }
                }
                }
            }
        }
    }
}


/** 收藏统计: 竖排单元 —— 数字在上 (细字重), 收藏/在看/想看小字在下. */
@Composable
private fun TvCompactStatsRow(
    stats: SubjectCollectionStats,
    modifier: Modifier = Modifier,
    /** 单元排布; 内嵌介绍页传 SpaceBetween (配 fillMaxWidth, 首末单元与海报左右边界对齐). */
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(16.dp),
    /** 文字整体缩放, 数字与下方小字同步 (1 = 原始大小: 数字 titleMedium / 小字 labelSmall). */
    textScale: Float = 0.8f,
) {
    fun TextStyle.scaled(): TextStyle = if (textScale == 1f) this else copy(
        fontSize = fontSize * textScale,
        lineHeight = if (lineHeight.isSpecified) lineHeight * textScale else lineHeight,
    )

    val resolvedNumberStyle = MaterialTheme.typography.titleMedium.scaled()
    val labelStyle = MaterialTheme.typography.labelSmall.scaled()
    Row(modifier, horizontalArrangement = horizontalArrangement) {
        listOf(
            stats.collect to stringResource(Lang.subject_details_stat_collected),
            stats.doing to stringResource(Lang.subject_details_stat_watching),
            stats.wish to stringResource(Lang.subject_details_stat_wish),
        ).forEach { (count, label) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    remember(count) { groupThousands(count) },
                    style = resolvedNumberStyle,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                )
                Text(
                    label,
                    style = labelStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * TV 标签 chip: 无描边, 低透明度主题色玻璃底 (对齐 M3 state-layer 观感), 紧凑内边距.
 * [modifier] 由调用方注入 focusRequester/onFocusChanged/clickable; clip 在最外层,
 * 点击/聚焦指示随圆角裁切.
 */
@Composable
internal fun TvTagChip(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        Modifier
            .clip(TV_TAG_SHAPE)
            .then(modifier)
            .background(tvGlassColor(0.12f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/** [TvTagChip] 的圆角. */
private val TV_TAG_SHAPE = RoundedCornerShape(6.dp)

/**
 * 标签墙的"显示更多"小按钮 (跟在最后一个可见标签右边): 聚焦时玻璃底提示.
 *
 * 结构与 [TvTagChip] 完全同构 (Box + 同字号 + 同内边距) -> 高度严格相同, 与标签
 * 最后一行对齐. 不能用可点击 Surface: M3 会给它套最小交互尺寸 (48dp), 占位变高、
 * 可见部分垂直居中, 看起来比标签矮半截且下沉.
 */
@Composable
private fun TvShowMoreTagsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val containerColor by animateColorAsState(
        if (focused) tvGlassColor() else Color.Transparent,
    )
    Box(
        Modifier
            .clip(TV_TAG_SHAPE)
            .then(modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            stringResource(Lang.subject_details_show_more),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
    }
}

/**
 * 页面级纵向 BringIntoView 已禁用 (见 [SubjectDetailsTvPage]): focusable 获得焦点时总会发起 bringIntoView
 * 请求, 请求自带焦点元素在本页内的精确边界, 是唯一可靠的"焦点位置"来源 —— 本组件接住它, 但**不滚任何东西**,
 * 只把位置换算成页内露出量交给 [TvDetailsPager] (边缘留 [SECTION_ITEM_REVEAL_MARGIN] 余量).
 *
 * 页在滚动内容中的位置是实测的 (屏幕位置 + 已滚距离, 该和在滚动中恒定), 而非按布局参数解析推算 ——
 * 脚手架的顶部留白/insets 等全部自动包含, 不会有固定偏差.
 */
@OptIn(ExperimentalFoundationApi::class)
/**
 * 角色/制作人员区块的等高骨架 (数据在路上时占位, 见调用处的三态注释).
 *
 * 高度对齐真区块: 标题行按 TextButton 最小高 40dp (真标题行右侧有"查看全部"按钮撑高),
 * 卡行 = FocusHighlightCard 内边距 10dp x2 + PersonCard 头像 48dp = 68dp;
 * 角色一行, 制作人员两行 (STAFF_GRID_ROWS). 差个位数 dp 由滚动锚定兜底, 不追求逐 dp 精确.
 */
/**
 * 评价页 (独立页第四页): 三张评论卡 + 行末"查看全部", 都可聚焦, 确认键进全量弹窗里对应的那一条.
 *
 * 左右键在行内走, 上/下键换页 (见下面的 tvSectionEdge). 排版与"一张卡对一条结果"的理由见
 * [ReviewsSummarySection] 的 KDoc.
 */
@Composable
private fun TvReviewsPage(
    comments: LazyPagingItems<UIComment>,
    totalCount: Int?,
    onShowAll: (initialFocusIndex: Int) -> Unit,
    horizontalPadding: Dp,
    anchors: TvFocusScope,
    sectionNav: TvDetailsSectionNav,
) {
    ReviewsSummarySection(
        comments = comments,
        totalCount = totalCount,
        onShowAll = onShowAll,
        modifier = Modifier
            .padding(horizontal = horizontalPadding)
            .tvFocusAnchor(anchors, TvDetailsFocusAnchor.REVIEWS_SECTION)
            // 上键回上一页 (中间隔着不可聚焦的标题/汇总/摘要, 空间搜索不可靠); 下键就地消费 (本页是页面终点, 防斜跳)
            .tvSectionEdge(sectionNav, TvDetailsSection.REVIEWS, up = true, down = true)
            .focusGroup(),
    )
}

/**
 * 人物页在分帧放出时还没轮到的那一两帧: 与原生圆头像行同一套几何 (见 TvPeopleStripPlaceholder), 不可聚焦.
 * [characters] / [staff] = 放不放那一排 (确认没有的那一排不放, 同人物页本身).
 */
@Composable
private fun RelationsSkeletonSection(horizontalPadding: Dp, characters: Boolean, staff: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(TV_PEOPLE_ROW_GAP)) {
        val padding = PaddingValues(horizontal = horizontalPadding)
        if (characters) TvPeopleStripPlaceholder(stringResource(Lang.subject_details_characters), contentPadding = padding)
        if (staff) TvPeopleStripPlaceholder(stringResource(Lang.subject_details_staff), contentPadding = padding)
    }
}

/**
 * 详情页的一页. 它只做三件事, 都不碰滚动量:
 *
 * 1. 把自己的**起点**报给 [TvDetailsPager.reportStart] (实测屏幕位置 + 当前滚动量 = 内容坐标系 y, 再减去要留的顶部空隙).
 *    页与页之间因此不定高、不等距 —— 每页只定义自己从哪儿开始 (用户 2026-09-15 拍板).
 * 2. 焦点从页外进来时 [TvDetailsPager.goTo].
 * 3. 本页比一屏高时, 把焦点元素的下缘位置报给 [TvDetailsPager.reveal].
 *
 * 滚动量由 [TvDetailsPager.run] 一个协程按 `起点 + 露出` 独占写入, 所以这里不需要吸附动画、不需要锚定补偿、
 * 也不需要"过渡进行中暂停滚动"的闸 —— 没有第二个写者要防.
 */
@Composable
private fun PageSection(
    pager: TvDetailsPager,
    /** 本页序号 (hero 0, 选集 1, 往下递增), 见 [TV_DETAILS_PAGE_COUNT]. */
    page: Int,
    scrollState: ScrollState,
    /**
     * 本页起点距屏幕顶的留白. 普通页传区块间距 (layoutParams.sectionSpacing):
     * 到位后页上方只剩纯空隙, 上一页的底边正好压在屏幕顶上, 不露出.
     * 选集整页传 [EPISODES_PAGE_VERTICAL_MARGIN] (整页上下各留同样空隙).
     */
    snapTopMargin: Dp,
    /** 跨区块纵向路由 (见下面 focusProperties.onExit); null = 不接管纵向离场. */
    nav: TvDetailsSectionNav? = null,
    /**
     * 焦点从区块外进入本区块时回调一次 (区块内部移动不重复触发).
     *
     * 页面用它记住"焦点最后落在哪一层", 供返回键分层判定. 之所以要记忆而不是现读焦点:
     * 焦点"不在页面任何地方"是一个独立状态 (弹窗是独立窗口), 现读会把它误判成"在别的层".
     */
    onFocused: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val snapMarginPx = with(density) { snapTopMargin.toPx() }
    val revealMarginPx = with(density) { SECTION_ITEM_REVEAL_MARGIN.toPx() }
    var sectionFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    // 这一下按键的纵向离组已经由 onExit 交给路由了 (见下面的 onKeyEvent: 它据此判断还要不要自己再送一次)
    val exitRouted = remember { BooleanArray(1) }

    val responder = remember(pager, page, snapMarginPx, revealMarginPx) {
        object : BringIntoViewResponder {
            override fun calculateRectForParent(localRect: Rect): Rect = localRect

            // 不滚任何东西, 只把"焦点元素下缘相对本页起点的位置"报上去. 页起点在屏幕顶留了
            // snapMarginPx, 所以下缘在屏幕上的 y = snapMarginPx + rect.bottom; 再留一点余量.
            override suspend fun bringChildIntoView(localRect: () -> Rect?) {
                val rect = localRect() ?: return
                pager.reveal(page, snapMarginPx + rect.bottom + revealMarginPx)
            }
        }
    }
    Box(
        // 起点测量排在**调用方的 modifier 之前** (即最外层): 调用方可能在自己那段挂 graphicsLayer
        // (选集页的预画就是, 它把整块 translationY 挪进可见范围), 而图层变换会进 positionInRoot ——
        // 测量排在图层内侧的话读到的是被挪过的位置, 起点是假的 (同 tailfix29: 当年换页图层挂在测量
        // 外面, 角色区每帧被推着横扫过屏幕).
        Modifier
            .onGloballyPositioned {
                // 本页起点 = 屏幕位置 + 当前滚动量 - 顶部留白, 即**内容坐标系**里的 y (用户滚动不改它,
                // 只随上方内容尺寸变化而变). 前提: 滚动视口顶 == root y0 (TV 全屏无顶栏/insets, 成立);
                // 若将来给页面加顶部 padding, 此处需改为减去实测的视口顶 y.
                // 上方内容长高 (角色/制作人员在 relations 数据 1.5~3 秒后到位才渲染, 一插入就是几百 dp)
                // 时这个值自己变, 驱动器随即把滚动量对齐过去 —— 本页在视口里纹丝不动, 插入发生在屏幕外.
                // 旧版为此专门写了"滚动锚定"去补差值, 现在不需要: 滚动量本来就是从它派生的.
                pager.reportStart(
                    page,
                    it.positionInRoot().y + scrollState.value - snapMarginPx,
                    snapMarginPx + it.size.height,
                )
            }
            .then(modifier)
            .onFocusChanged { state ->
                if (state.hasFocus && !sectionFocused) {
                    pager.goTo(page)
                    onFocused?.invoke()
                }
                sectionFocused = state.hasFocus
            }
            .bringIntoViewResponder(responder)
            // 上下键由本页**自己走完并消费**, 不留给系统的默认处理: 页内有候选时照常 moveFocus (离组时经下面的 onExit 改走路由);
            // 一个候选都找不到时 moveFocus 失败, 默认处理下这一下就没人接了 —— 按键漏出 Compose, 由 Android 自己的焦点查找按屏幕位置
            // 找, 直接跳进原生视图 (末页的关联条目行). 换页过渡里正是这样: 离开方的几页图层还画在跳之前的位置上, 往下搜什么也找不到.
            // 真机 (2026-09-28): 在第四页按返回、滑回选集页的途中按下键, 焦点越过人物页直接落进关联条目. 找不到候选时照样交给路由
            .onKeyEvent { event ->
                val down = when (event.key) {
                    Key.DirectionDown -> true
                    Key.DirectionUp -> false
                    else -> return@onKeyEvent false
                }
                if (nav == null) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    exitRouted[0] = false
                    val moved = focusManager.moveFocus(if (down) FocusDirection.Down else FocusDirection.Up)
                    if (!moved && !exitRouted[0]) {
                        if (down) nav.moveDown(TvDetailsSection.entries.last { it.page == page })
                        else nav.moveUp(TvDetailsSection.entries.first { it.page == page })
                    }
                }
                true
            }
            // 页内焦点围栏 + **纵向离场一律走路由**.
            //
            // 左右: 取消离组 —— 边缘元素按左右时空间搜索找不到同页目标, 会斜跳到上/下一页, 页面跟着走.
            //
            // 上下: **不再交给空间搜索**. 原来只有一部分区块挂了显式接线 (tvSectionEdge / downFocus / upFocus),
            // 没挂的地方 (首屏下键、角色与制作人员的上键) 靠二维搜索找邻居 —— 而目标那一刻可能在屏幕外、
            // 子项被回收, 于是"有概率"越过整整一页落到别处: 冷进入往下翻直接到第三页、第三页往上翻回到第一页
            // (用户 2026-09-16). 在这里统一接住: 任何方向的纵向离组都取消掉, 改由 [TvDetailsSectionNav] 显式送焦
            // (它再走 TvFocusScope, 目标未附着就挂起等附着). 区块**内部**的上下移动不触发 onExit, 不受影响.
            //
            // 同一页上有两个区块时 (角色 / 制作人员): 往上按本页第一个区块算, 往下按最后一个算 —— 它们之间的
            // 移动是页内移动, 走不到这里.
            .focusProperties {
                onExit = {
                    when (requestedFocusDirection) {
                        FocusDirection.Left, FocusDirection.Right -> cancelFocusChange()

                        FocusDirection.Up -> if (nav != null) {
                            cancelFocusChange()
                            exitRouted[0] = true
                            nav.moveUp(TvDetailsSection.entries.first { it.page == page })
                        }

                        FocusDirection.Down -> if (nav != null) {
                            cancelFocusChange()
                            exitRouted[0] = true
                            nav.moveDown(TvDetailsSection.entries.last { it.page == page })
                        }

                        else -> {}
                    }
                }
            }
            .focusGroup(),
    ) {
        // 换页过渡的图层 (见 TvDetailsPager): 挂在起点测量 (上面的 onGloballyPositioned) 之**内** ——
        // 挂外面的话图层位移会进 positionInRoot, 起点每帧都在变, 页面会自己横扫过屏幕 (tailfix29 踩过)
        Box(Modifier.graphicsLayer { pager.apply(page, this) }) { content() }
    }
}

/** 页面内的固定焦点锚点, 由页面级 [TvFocusScope] 统一调度. */
private enum class TvDetailsFocusAnchor : TvFocusKey {
    /** Hero 播放按钮 (进页初始焦点 / 返回键回顶 / 侧边栏退出). */
    HERO_PLAY,

    /** 选集轮播行 (focusRestorer 恢复到上次聚焦的卡片). */
    EPISODES_CAROUSEL,

    /** 选集页简介块 (无分集时返回键分层的兜底目标). */
    EPISODES_SUMMARY,

    /** 全部选集弹窗的入口圆钮 (弹窗关闭后焦点归还). */
    EPISODE_GRID_ENTRY,

    /** 角色区块 (跨页返回恢复; 请求器与 [TvDetailsSectionNav] 的区块进入落点共用). */
    CHARACTERS_SECTION,

    /** 制作人员区块 (同上). */
    STAFF_SECTION,

    /** 关联条目/评价区块 (同上). */
    BELOW_SECTION,

    /** 评价整页 (独立页第四页) 的进入落点; 内嵌介绍页底部的评价也挂这一个 (两者不会同时组合), 从关联条目按上落在这里. */
    REVIEWS_SECTION,

    /** 内嵌介绍页左列的评分: 没有评价时从关联条目按上落在这里. */
    EMBEDDED_RATING,

    /** 标签墙上的恢复目标标签 (点标签进搜索页返回时). */
    TAG_WALL,

    /** 标签墙行尾"显示更多"按钮 (标签菜单关闭后焦点归还). */
    TAG_SHOW_MORE,
}

private val TvFocusScope.heroPlay get() = requesterOf(TvDetailsFocusAnchor.HERO_PLAY)
private val TvFocusScope.episodesCarousel get() = requesterOf(TvDetailsFocusAnchor.EPISODES_CAROUSEL)
private val TvFocusScope.episodesSummary get() = requesterOf(TvDetailsFocusAnchor.EPISODES_SUMMARY)
private val TvFocusScope.charactersSection get() = requesterOf(TvDetailsFocusAnchor.CHARACTERS_SECTION)
private val TvFocusScope.staffSection get() = requesterOf(TvDetailsFocusAnchor.STAFF_SECTION)
private val TvFocusScope.belowSection get() = requesterOf(TvDetailsFocusAnchor.BELOW_SECTION)
private val TvFocusScope.reviewsSection get() = requesterOf(TvDetailsFocusAnchor.REVIEWS_SECTION)

/**
 * 页面纵向区块, 按导航顺序排列 (跨区块 上/下 键的路由依据, 见 [TvDetailsSectionNav]).
 *
 * [page] 是它所属的页 (见 [TvDetailsPager]). 区块比页多一个: 角色与制作人员在**同一页**上,
 * 它们之间的上下键只是页内移动, 不换页 —— 页号在这里定义一次, 别在调用处写数字.
 */
private enum class TvDetailsSection(val page: Int) {
    /** 首屏: 独立页 = Hero (标题/简介/信息带); 内嵌变体 = 介绍页 (海报/简介/标签墙/评价). */
    HERO(0),

    /** 选集整页 (仅独立页; 内嵌变体的选集条在播放器控制层, 不在本页). */
    EPISODES(1),

    /** 角色区块 (仅独立页; 内嵌变体由播放器胶囊面板承担). 无数据不组合. */
    CHARACTERS(2),

    /** 制作人员 (仅独立页; 与角色同页, 进入该页时角色行在页首). 无数据不组合. */
    STAFF(2),

    /**
     * 评价整页 (仅独立页, 见 TvReviewsPage): 评论卡铺满一屏, 上一页底部只露出它的标题
     * (用户 2026-09-15). 内嵌变体的评价仍在介绍页里, 不单独成页.
     */
    REVIEWS(3),

    /**
     * 关联条目 + 独立页的作品信息表 (信息表不可聚焦, 排在页首 —— 焦点下到
     * 关联条目时本页到位, 信息表正好露出). 无可聚焦内容时上一页即页面终点.
     */
    BELOW(3),

}

/**
 * 跨区块纵向导航路由: TV 上跨区块的空间焦点搜索不可靠 (中间隔大段不可聚焦内容时
 * 落错或落空), 区块边缘元素的 上/下 键必须显式送焦点. 过去各处手接 FocusRequester
 * (条件挂载 + 逐参数穿透), 这里统一成一张有序区块表 ——
 *
 * - 每个区块经 [register]/[entry] 提供进入落点 (焦点组容器, requestFocus 经 enter
 *   落到第一个可聚焦子项), 经 [setPresent] 报告当前是否存在 (无内容的区块被跳过);
 * - 边缘元素只声明"我在区块 X 的 上/下 边缘" ([tvSectionEdge] 修饰符, 或由 [PageSection] 统一接住纵向离场),
 *   落点解析 (下一个存在的区块) 全在本类;
 * - 最顶区块再按上走 [onExitTop] 出口 (内嵌变体回播放器选集条);
 *   最底区块按下消费按键 (页面终点, 防空间搜索斜跳到别的区块).
 *
 * 与页面级 [TvFocusScope] 分工: scope 管程序化送焦; 这里管方向键驱动的相邻区块移动.
 * 纵向滚动仍由 [TvDetailsPager] 按当前页派生, 与两者正交.
 *
 * [present] 与 [onExitTop] 是普通字段, 每次组合从头赋值: 只在按键与送焦时读取 (那时组合早已跑完),
 * 写入所在的重组作用域本就读 paging itemCount, 数量变化必然整体重组, 不需要快照状态.
 */
@Stable
private class TvDetailsSectionNav {
    /** 最顶区块再按上的出口; null = 页顶即终点 (不消费, 交回空间搜索). */
    var onExitTop: (() -> Unit)? = null

    private val entries = mutableMapOf<TvDetailsSection, FocusRequester>()
    private val present = mutableSetOf<TvDetailsSection>()

    /** [section] 的进入落点请求器 (挂到区块根焦点组; 惰性创建). */
    fun entry(section: TvDetailsSection): FocusRequester =
        entries.getOrPut(section) { FocusRequester() }

    /** 复用已有请求器 (如页面 scope 的锚点) 作为 [section] 的进入落点. */
    fun register(section: TvDetailsSection, requester: FocusRequester) {
        entries[section] = requester
    }

    /** 组合期更新: [section] 当前是否存在 (未组合/无内容的区块在路由中被跳过). */
    fun setPresent(section: TvDetailsSection, value: Boolean) {
        if (value) present.add(section) else present.remove(section)
    }

    /**
     * [section] 不在时的替身: 同页的另一个区块, 再往下, 再往上; 都没有就原样返回. 用于焦点恢复与人物页某一排撤掉时的交接
     * (见页面的 restoreAnchorFor): 人物页可能只剩一排, 甚至整页没了.
     */
    fun presentOrNearest(section: TvDetailsSection): TvDetailsSection =
        section.takeIf { it in present }
            ?: TvDetailsSection.entries.firstOrNull { it.page == section.page && it in present }
            ?: nextPresent(section)
            ?: prevPresent(section)
            ?: section

    private fun prevPresent(from: TvDetailsSection): TvDetailsSection? =
        TvDetailsSection.entries.lastOrNull { it.ordinal < from.ordinal && it in present }

    /** 第 [page] 页最上面一个在场的区块; null = 这一页没有 (触屏滑动停到某页时送焦用, 见 TvDetailsTouchSnap). */
    fun firstPresentOn(page: Int): TvDetailsSection? =
        TvDetailsSection.entries.firstOrNull { it.page == page && it in present }

    /**
     * 第 [stage] 段 (见 [TvDetailsSection.stage]) 有没有要组合的区块: 没有的段放出后不让出. 第 1 段恒有 (选集页, 内嵌变体是介绍页).
     * 读的是最近一次组合登记的存在性, 与段的组合条件同源.
     */
    fun stageHasContent(stage: Int): Boolean =
        stage == TvDetailsSection.EPISODES.stage || TvDetailsSection.entries.any { it.stage == stage && it in present }

    fun canMoveUp(from: TvDetailsSection): Boolean =
        prevPresent(from) != null || onExitTop != null

    /**
     * 送焦到某个区块. 由页面注入 (走 [TvFocusScope]: 未附着则请求悬挂、锚点一附着即送、并确认真的到位).
     *
     * **不能用裸 `FocusRequester.requestFocus()`**: 目标那一刻没附着时它直接抛异常, 原来外面包着 `runCatching`
     * 吞掉 —— 于是按键被消费、焦点却没动, 最后被页面/全局兜底塞到别处 (实测就是首屏的播放按钮, 表现为
     * "从第三页往上翻有概率回到第一页"). 真机日志里那行 `FocusRequester is not initialized` 就是它
     * (2026-09-16, 冷进入时选集区块刚组合 23ms 后).
     *
     * 第二个参数 = 从下面一个区块按上来的 (落点可以与从上面进来的不同, 见页面的 anchorFromBelow).
     */
    var send: ((TvDetailsSection, fromBelow: Boolean) -> Unit)? = null

    /** 上一次换页还没走够 (见 TvDetailsPager.isStepping): 长按时据此一页一页地走, 不让后面的换页盖掉前面的. */
    var stepping: (() -> Boolean)? = null

    /**
     * 闸期间按的那一下**推迟执行**而不是丢掉 (页面注入; 只保留最后一次).
     *
     * 闸的目的是"一页一页地走", 不是"吃掉输入" —— 原来直接 return 把按键丢了, 于是连按两下第二下没反应
     * (用户 2026-09-16). 推迟之后: 长按连发 (约 50ms 一次) 期间反复覆盖同一个待办, 闸一开走一页, 节奏与原来一样;
     * 而刻意的连按两下两下都算数. 待办里**重新走一遍** moveDown/moveUp, 按闸开那一刻的显示页重算路线, 不用旧目标.
     */
    var defer: ((() -> Unit) -> Unit)? = null

    /** 屏幕上正显示第几页 (见 TvDetailsPager.current). */
    var page: (() -> Int)? = null

    /**
     * 方向键真正的起点区块 —— **焦点所在的页与屏幕上显示的页可能不是同一页**.
     *
     * 返回键是特例: 它直接改页 ([TvDetailsPager.goTo] 同步写 current), 焦点却走异步送焦 (锚点附着才送).
     * 这中间画面已经在新页上、焦点还留在旧页, 按方向键就会按**旧页**算路线: 在第二页按返回再按下,
     * 得到的是 `moveDown(EPISODES)` = 第三页 (用户 2026-09-16). [stepping] 那道闸只盖住换页时长的
     * 一部分, 按得比它晚就必现 —— 不是竞态, 是两个量本来就会不一致.
     *
     * 纵向移动的语义是"从**看得见的**那一页往下 / 往上", 所以不一致时一律以页为准: 往下取该页最后一个
     * 区块, 往上取第一个 (与 [PageSection] 交给本类的口径相同).
     */
    private fun originOf(from: TvDetailsSection, down: Boolean): TvDetailsSection {
        val p = page?.invoke() ?: return from
        if (p < 0 || from.page == p) return from // p < 0 = 翻页器还没接管 (见 TvDetailsPager.displayedPage)
        return (if (down) TvDetailsSection.entries.lastOrNull { it.page == p }
        else TvDetailsSection.entries.firstOrNull { it.page == p }) ?: from
    }

    /** [from] 之下第一个存在的区块; null = 已是最底. */
    private fun nextPresent(from: TvDetailsSection): TvDetailsSection? =
        TvDetailsSection.entries.firstOrNull { it.ordinal > from.ordinal && it in present }

    /**
     * 从 [from] 的下缘向下: 焦点送往下一个存在的区块. 恒返回 true ——
     * 没有下一区块时也消费按键 (页面底缘, 防斜跳; "无关联条目时下键无落点"属预期).
     */
    fun moveDown(from: TvDetailsSection): Boolean {
        val origin = originOf(from, down = true)
        val target = nextPresent(origin) ?: return true
        // 闸只管**换页**: 同一页内的区块移动 (评价 -> 关联条目) 被闸住的话, 换页后紧接着按的那一下会被吞掉,
        // 观感是"最后这一下焦点运动有延迟" (用户 2026-09-16); 而已经停稳再按就正常 —— 那时窗口早过了
        if (target.page != origin.page && stepping?.invoke() == true) {
            defer?.invoke { moveDown(from) }
            return true
        }
        send?.invoke(target, false) ?: runCatching { entry(target).requestFocus() }
        return true
    }

    /** 从 [from] 的上缘向上: 焦点送往上一个存在的区块, 页顶走 [onExitTop]; 返回是否消费. */
    fun moveUp(from: TvDetailsSection): Boolean {
        val origin = originOf(from, down = false)
        prevPresent(origin)?.let { target ->
            if (target.page != origin.page && stepping?.invoke() == true) {
                defer?.invoke { moveUp(from) } // 同 [moveDown]: 闸只管换页, 且推迟而不是丢掉
                return true
            }
            send?.invoke(target, true) ?: runCatching { entry(target).requestFocus() }
            return true
        }
        onExitTop?.let {
            it()
            return true
        }
        return false
    }
}

/**
 * 声明本元素处于 [section] 的纵向边缘: 声明方向的按键不交给空间焦点搜索,
 * 由 [nav] 显式路由到相邻区块. KeyUp 与 KeyDown 同进退 (释放事件漏给下层会多走一步).
 */
private fun Modifier.tvSectionEdge(
    nav: TvDetailsSectionNav,
    section: TvDetailsSection,
    up: Boolean = false,
    down: Boolean = false,
): Modifier = onPreviewKeyEvent { event ->
    when {
        up && event.key == Key.DirectionUp ->
            if (event.type == KeyEventType.KeyDown) nav.moveUp(section) else nav.canMoveUp(section)

        down && event.key == Key.DirectionDown ->
            // 下缘恒消费 (见 [TvDetailsSectionNav.moveDown]), 释放事件同样吞掉
            if (event.type == KeyEventType.KeyDown) nav.moveDown(section) else true

        else -> false
    }
}

/**
 * Hero 全屏背景图 (页面背景层, 不随内容滚动): 贴顶/贴右出血, 左缘与底缘渐变入页面背景色,
 * 随滚动淡出以免与滚上来的内容争夺可读性; 底缘渐变只在首屏, 翻离首屏时一起收掉.
 */
@Composable
private fun TvHeroBackdrop(
    imageUrl: String,
    scrollState: ScrollState,
    onSuccess: (AniImageLoadSuccess) -> Unit,
    /** 放大转场的起始框 (根坐标), 见 [TvHeroZoomLayer]; null = 本页常规的全屏背景. */
    zoomFrom: Rect? = null,
    /** 放大进度 0..1, 绘制里读 (不进组合); 常规背景恒 1. */
    zoomT: () -> Float = { 1f },
    /**
     * 放大期间的羽化要不要画, 绘制里读: 图上屏之前不画 —— 羽化不依赖图, 照常画的话透明等待期里它会按 hero 框的
     * 位置作为一条深色带压在列表页的卡片上 (2026-09-10 录屏: 推荐行第三张往右顶上一条黑带).
     */
    featherOn: () -> Boolean = { false },
    /** 组合着但不画: 放大会话进行中真页用它提前把位图加载好, 接手那一帧再显示. */
    hidden: Boolean = false,
    /** 额外乘上的不透明度, 绘制里读: 放大换图接手时的淡入 (见真页的 handoff). */
    fadeInAlpha: () -> Float = { 1f },
    /** 盖在图上的一层黑的不透明度, 绘制里读: 放大 / 缩回换图时的压暗 (见 tvHeroSwapDim). 只画在图这一层 (随缩放), 不开离屏. */
    extraDim: () -> Float = { 0f },
    /**
     * 列表页压在这张图上的那套遮罩 (见 [TvBackdropTreatment]): 转场画的是它与本页那份的**插值**.
     *
     * 原来是两套各画各的再交叉淡入 —— 中途"两套各有一部分同时存在", 不等于形状从 A 连续变到 B, 两端各留一个台阶
     * (2026-09-16 逐帧实测: 起跑那一帧右半区亮度掉 16%, 观感是"背景提前变成详情页的样子", 连补三轮没补住).
     */
    sourceTreatment: TvBackdropTreatment? = null,
    /**
     * 本层底下垫的是这个纯色时 (放大那一层), 底缘渐隐直接画成它的渐变, 不用 DstOut 擦除、**不开离屏缓冲**: 擦掉 a 露出
     * 纯色 C 与在图上叠一层 alpha a 的 C, 逐像素相同. 离屏的代价在放大期间特别大 —— 遮罩渐入与羽化每帧都在变, 整块
     * 全屏离屏缓冲每帧重画一遍 (2026-09-10 实测 4K 每帧 GPU 20~30ms, 交叉淡入同期 11~12ms). 顺带图少一次重采样
     * (离屏是先放大画进全屏缓冲再缩回去), 与列表页 hero 直接画在框里的那张更一致. null = 常规 (底下是动态渐变, 必须擦).
     */
    solidUnderlay: Color? = null,
    /**
     * 本层是**缩回**而不是放大.
     *
     * 软边半径两个方向的走势**相同**: 都是"图铺满全屏时为 0, 贴回 hero 框时最宽" —— 放大是从宽收到 0, 缩回是从 0 长到宽.
     * 用 `1 - t` 表达对两者都成立 (t = 1 恒为满屏). 2026-09-16 一度把缩回改成按 t 算, 于是落位那一刻羽化突然收没、
     * 黑边一下子不见了, 正好在缩小结束那一帧跳一下 (用户逐帧: 相邻两帧逐像素相同后猛跳一步). 本参数现在只用于注释
     * 与将来可能的分向调参, 不再改变走势.
     */
    shrinking: Boolean = false,
    /** 停留够久后换原图档加清 (见 [HeroBackdropSharpeningOverlay]). 缩回备用层传 false: 它常驻组合、平时不画, 加清只会白占一张原图位图. */
    sharpen: Boolean = true,
    /** 向下滚动的淡出进度 (0..1) 由调用方给, 绘制里读; 返回 null 时照常按滚动量算. 见真页的 TvDetailsPager (换页的滚动是跳的). */
    scrollFade: () -> Float? = { null },
    /**
     * 翻离首屏后淡到的不透明度再乘上它, 绘制里读: 底下铺好了模糊背景时真页给 0 (翻离首屏就整张淡没, 露出模糊底), 见 [TvDetailsBlurredBackdrop].
     * 为 0 时下缘渐隐也不再随翻页收掉 (整张都淡没了, 不会在后面几页压一道黑): 本层的内容在翻页途中不变, 离屏缓冲不用每帧重画, 只改整层透明度.
     */
    fadedAlphaScale: () -> Float = { 1f },
    /** 这张图是哪部的: NSFW 设为模糊时打码 (见 NsfwPolicy), 不加清; null = 不认. */
    subjectId: Int? = null,
) {
    val light = MaterialTheme.colorScheme.surface.luminance() >= 0.5f
    val touch = LocalTvTouchInputEnabled.current
    // 翻离首屏后背景图淡到的不透明度, 深浅主题各一档
    val minAlpha = if (light) HERO_BACKDROP_MIN_ALPHA_LIGHT else HERO_BACKDROP_MIN_ALPHA
    val nsfw = rememberNsfwPolicy()
    val obscure = subjectId != null && nsfw.blurs(subjectId)
    // 首屏的标题 logo 按这张图判颜色 (见 TvHeroTitleLogo): 图解好时顺带取样
    val logoJudged = tvDetailsTitleLogoJudged()
    // 自己的框 (根坐标), 与起始框相减得到位移; 布局回调里写、绘制里读, 不进组合
    var ownBounds by remember { mutableStateOf<Rect?>(null) }
    // 放大期间的羽化边 (见 drawWithContent): 列表页 hero 的左缘 / 底缘是渐入页面底色的, 本页只有左侧 scrim 与底缘
    // 部分擦除, 缩放中途图的左边、下边是硬的 (用户逐帧看到). 用列表页同一套渐变 (卡片态起止) 画在同一层里, 到位后
    // 就是本页自己的边. 颜色取本层底下垫的那个纯色 (放大层的底): 边缘要与周边**完全同色**, 浅色主题下外壳色与页面
    // 底色并不相同. 停点只算一次, 每帧只改渐变的起止坐标 (渲染线程的渐变缓存按停点命中)
    val featherColor = solidUnderlay ?: AniThemeDefaults.shellBackgroundColor
    val leftFeatherStops = remember(featherColor) {
        tvBackdropFadeFromBlackStops(
            start = TV_BACKDROP_LEFT_FADE_START / TV_BACKDROP_LEFT_FADE_END, end = 1f, color = featherColor,
        )
    }
    val bottomFeatherStops = remember(featherColor) { tvBackdropFadeToBlackStops(start = 0f, end = 1f, color = featherColor) }
    // 软边实验 (见 TvPolishFlags.zoomSoftEdge): DstOut 只看 alpha, 色无关. 外缘全擦 -> 内侧不擦
    val eraseStops = remember { tvBackdropFadeFromBlackStops(start = 0f, end = 1f, maxAlpha = 1f, color = Color.Black) }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .then(if (zoomFrom != null) Modifier.onGloballyPositioned { ownBounds = it.boundsInRoot() } else Modifier)
                .graphicsLayer {
                    if (hidden) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    // 向下滚动逐渐淡出, 但保留半透明而非完全消失
                    val progress = scrollFade() ?: (scrollState.value / HERO_BACKDROP_FADE_DISTANCE.toPx()).coerceIn(0f, 1f)
                    alpha = (1f - progress * (1f - minAlpha * fadedAlphaScale())) * fadeInAlpha()
                    // 底部渐隐用 DstOut 擦除本层 alpha, 需要离屏合成; 垫纯色时改画同色渐变, 不必离屏 (见 solidUnderlay)
                    // 软边要擦本层已画好的 alpha, 必须离屏; 其余情形照旧 (见 solidUnderlay).
                    //
                    // **只在真会画软边的那几帧开**: 带宽走 (1 - t)^4, 接近满屏时很快掉到半个像素以下就不画了,
                    // 而原来的判据只是 `软边开 && t < 1`, 于是整整 250ms 都白开着离屏 (2026-09-16 审查).
                    // 不画软边的帧里本层是不透明的, 离屏与否逐像素相同, 关掉不改观感
                    compositingStrategy = when {
                        // ownBounds 还没量到时保守地开着: 宁可多开一两帧, 不要在动画中间来回换缓冲
                        TvPolishFlags.zoomSoftEdge && zoomFrom != null && zoomT() < 1f &&
                                ownBounds?.let { tvHeroSoftEdgeVisible(zoomFrom, it, size, zoomT()) } != false ->
                            CompositingStrategy.Offscreen

                        solidUnderlay != null -> CompositingStrategy.Auto
                        else -> CompositingStrategy.Offscreen
                    }
                    // 放大缩放的是**整层** (图 + 底缘擦除 + 左侧 scrim + 羽化), 不是只缩图: 遮罩跟着图一起缩, 缩放中途
                    // 边缘才是软的 (只缩图的话遮罩留在全屏坐标, 图的四条硬边全露出来). 这层本来就是离屏的, 不多花一层
                    val t = zoomT()
                    val own = ownBounds
                    if (zoomFrom != null && t < 1f && own != null && size.width > 0f && size.height > 0f) {
                        // 两个框都是 16:9 的 Crop, 起始态 = 把全屏那层按框缩放平移过去, 与列表页那张像素级重合
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = lerp(zoomFrom.width / size.width, 1f, t)
                        scaleY = lerp(zoomFrom.height / size.height, 1f, t)
                        translationX = lerp(zoomFrom.left - own.left, 0f, t)
                        translationY = lerp(zoomFrom.top - own.top, 0f, t)
                    }
                }
                .drawWithContent {
                    drawContent()
                    val swapDim = extraDim()
                    if (swapDim > 0f) drawRect(Color.Black, alpha = swapDim)
                    // 底部渐隐: 擦除图片自身的透明度, 露出下层的动态渐变背景, 而不是画一层纯背景色盖住它 (否则浅色主题下
                    // 是一片突兀的纯白). 起点压后 + 底缘留一成不擦: 原来从 0.62 起擦、0.98 擦光, 屏幕下四成完全没有图,
                    // 选集卡片那一带整片发黑 (常被当成"多压了一层黑遮罩", 其实是图被擦没了).
                    // 放大转场中本页自己的两层遮罩**随进度渐入** (t = 0 时不画): t = 0 那一刻这一层必须与列表页 hero
                    // 像素级一样 —— 一上来就压 0.6 黑的左 scrim 会让图"先黑一下" (用户 2026-09-10 截图).
                    // 每条渐变都**裁到它不透明的那一段**再画 (clipRect, 渐变坐标不变): drawRect 铺满整层时, 透明的部分 GPU
                    // 照样逐像素混合一遍. 放大期间这几条渐变每帧都要重画, 4K 下每条全屏混合约 2~3ms (2026-09-10 实测
                    // 4K 放大每帧 GPU 30ms, 去掉离屏缓冲后几乎没降 —— 大头是六次全屏填充, 不是离屏)
                    // **一份声明 + 插值**, 不再是"两套各画各的再交叉淡入" (见 [TvBackdropTreatment]):
                    // 画的是 lerp(列表页那份, 本页这份, t) —— t = 0 逐像素等于列表页, t = 1 逐像素等于本页,
                    // 中间是渐变带的位置与浓淡在连续变形, 结构上不会有台阶.
                    //
                    // 每条渐变仍只画它不透明的那一段 (见 tvBackdropTreatmentPainter): 铺满整层时透明部分 GPU 照样
                    // 逐像素混合一遍, 4K 下每条全屏混合约 2~3ms (2026-09-10 实测: 放大每帧 GPU 30ms, 大头是全屏填充次数)
                    val t = zoomT()
                    // 下缘渐隐只属于首屏 (托住首屏下半的信息带与选集): 翻离首屏时与背景淡出同一个进度收掉, 第二页起背景图整屏均匀地
                    // 淡在 HERO_BACKDROP_MIN_ALPHA, 底下不再单独压一道黑. 缩回层按按返回那一刻的进度起步 (见 scrollFade)
                    // 底下铺着模糊底时不读翻页进度 (读了就每帧重录这一层, 离屏缓冲跟着每帧重画), 见 fadedAlphaScale
                    val scrolled = if (fadedAlphaScale() <= 0f) {
                        0f
                    } else {
                        scrollFade() ?: (scrollState.value / HERO_BACKDROP_FADE_DISTANCE.toPx()).coerceIn(0f, 1f)
                    }
                    val ownTreatment = tvHeroBackdropTreatment(
                        solidUnderlay,
                        bottomStrength = 1f - scrolled,
                        light = light,
                        bottomLift = if (touch || size.height <= 0f) 0f else TV_DETAILS_EPISODES_PEEK_RESERVE.toPx() / size.height,
                    )
                    val treatment = if (zoomFrom != null && t < 1f) {
                        lerpTvBackdropTreatment(sourceTreatment ?: TvBackdropTreatment(), ownTreatment, t)
                    } else {
                        ownTreatment
                    }
                    with(tvBackdropTreatmentPainter(size, treatment)) { draw(1f) }
                    // 放大期间的羽化: 图的左边 / 下边**每一帧都满遮盖成周边的底色**, 收掉羽化靠收窄宽度, 不降强度. 旧做法
                    // 强度按 1 − t³ 衰减, 放大到一半边上还透出一成多原图, 周边是纯黑, 就是一条亮边 (用户 2026-09-10 截图;
                    // 放大还画在详情页里的时候, 周边是带图色调的渐变底, 所以看不出). 羽化带在屏幕上保持列表页 hero 的宽度,
                    // 直到图的边离屏幕边比这宽度还近, 才按剩下的距离收窄, 边碰到屏幕边那一刻正好收没: 全程连续, 到位也不跳.
                    // 渐变矩形越过图的边再多画 TV_HERO_ZOOM_FEATHER_OUTSET_PX 个屏幕像素: 图最边上那一排是半覆盖的,
                    // 羽化自己的边若也停在同一处, 两层半透明叠起来仍会透出原图 (实测底边那一排亮度 62, 周边 0)
                    val box = ownBounds
                    val softEdge = TvPolishFlags.zoomSoftEdge
                    if (softEdge && zoomFrom != null && box != null && featherOn() &&
                        tvHeroSoftEdgeVisible(zoomFrom, box, size, t)
                    ) {
                        // 真透明软边: 四条边各擦一条窄带, 带宽随"图越出源框的距离"生长、落地收没, 四角两带相乘自然连续
                        val sx = lerp(zoomFrom.width / size.width, 1f, t)
                        val sy = lerp(zoomFrom.height / size.height, 1f, t)
                        val short = minOf(zoomFrom.width, zoomFrom.height)
                        val base = short * TV_HERO_SOFT_EDGE_FRACTION
                        // 下缘单独一档: 它本来就压着一条宽渐隐带, 需要的化开宽度与两侧不是一回事
                        val baseBottom = short * TV_HERO_SOFT_EDGE_BOTTOM_FRACTION
                        // 半径随"离满屏还有多远"长: 满屏时 0, 贴回 hero 框时最宽 —— 放大缩回同一条式子, 见 [shrinking].
                        // 过一条指数曲线 (前段慢、末段快): 线性时落位前那一小段仍看得出突变, 因为羽化要在很短的时间里
                        // 接上列表页本身很宽的那条渐隐带 (见 TvPolishFlags.zoomSoftEdgeCurve)
                        val remaining = (1f - t).coerceAtLeast(0f).pow(TV_HERO_SOFT_EDGE_CURVE)
                        fun bandFor(gap: Float, b: Float = base, scale: Float = sx) =
                            tvHeroSoftEdgeBand(gap, b, remaining, scale)
                        val w = size.width
                        val h = size.height
                        bandFor(zoomFrom.left - box.left).let { if (it > 0.5f) {
                            val e = it
                            drawRect(
                                Brush.horizontalGradient(*eraseStops, startX = 0f, endX = e),
                                size = Size(e, h), blendMode = BlendMode.DstOut,
                            )
                        } }
                        bandFor(box.right - zoomFrom.right).let { if (it > 0.5f) {
                            val e = it
                            drawRect(
                                Brush.horizontalGradient(*eraseStops, startX = w, endX = w - e),
                                topLeft = Offset(w - e, 0f), size = Size(e, h), blendMode = BlendMode.DstOut,
                            )
                        } }
                        bandFor(zoomFrom.top - box.top, scale = sy).let { if (it > 0.5f) {
                            val e = it
                            drawRect(
                                Brush.verticalGradient(*eraseStops, startY = 0f, endY = e),
                                size = Size(w, e), blendMode = BlendMode.DstOut,
                            )
                        } }
                        bandFor(box.bottom - zoomFrom.bottom, baseBottom, sy).let { if (it > 0.5f) {
                            val e = it
                            drawRect(
                                Brush.verticalGradient(*eraseStops, startY = h, endY = h - e),
                                topLeft = Offset(0f, h - e), size = Size(w, e), blendMode = BlendMode.DstOut,
                            )
                        } }
                    }
                    if (!softEdge && zoomFrom != null && t < 1f && featherOn() && box != null) {
                        val sx = lerp(zoomFrom.width / size.width, 1f, t)
                        val sy = lerp(zoomFrom.height / size.height, 1f, t)
                        val outX = TV_HERO_ZOOM_FEATHER_OUTSET_PX / sx
                        val outY = TV_HERO_ZOOM_FEATHER_OUTSET_PX / sy
                        // 左边. 距离、宽度都按屏幕像素算, 画的时候除以缩放换回本层坐标
                        val gapLeft = zoomFrom.left - box.left
                        val bandLeft = zoomFrom.width * TV_BACKDROP_LEFT_FADE_END
                        if (gapLeft > 0f && bandLeft > 0f) {
                            val k = (gapLeft * (1f - t) / minOf(bandLeft, gapLeft)).coerceAtMost(1f)
                            val end = bandLeft * k / sx
                            if (end > 0.5f) drawRect(
                                brush = Brush.horizontalGradient(*leftFeatherStops, startX = 0f, endX = end),
                                topLeft = Offset(-outX, -outY),
                                size = Size(end + outX, size.height + 2 * outY),
                            )
                        }
                        // 下边
                        val gapBottom = box.bottom - zoomFrom.bottom
                        val bandBottom = zoomFrom.height * (1f - TV_BACKDROP_BOTTOM_FADE_START)
                        if (gapBottom > 0f && bandBottom > 0f) {
                            val k = (gapBottom * (1f - t) / minOf(bandBottom, gapBottom)).coerceAtMost(1f)
                            val band = bandBottom * k / sy
                            if (band > 0.5f) drawRect(
                                brush = Brush.verticalGradient(*bottomFeatherStops, startY = size.height - band, endY = size.height),
                                topLeft = Offset(-outX, size.height - band),
                                size = Size(size.width + 2 * outX, band + outY),
                            )
                        }
                    }
                },
        ) {
            AsyncImage(
                imageUrl,
                contentDescription = null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                // 与列表页 hero 同一个缓存键 (见 tvHeroBackdropDecodeAtOriginalSize): 内存命中, 不重解码
                decodeAtOriginalSize = !obscure && tvHeroBackdropDecodeAtOriginalSize(imageUrl),
                downsampleLongEdgePx = if (obscure) NSFW_OBSCURED_BACKDROP_LONG_EDGE_PX else null,
                // 图一到就预传 GPU: 换图放大时详情页那张、淡入进页时的背景, 头一次上屏那一帧不当场上传纹理 (同一张图已经画过的不重复传)
                onSuccess = {
                    it.bitmap?.prepareToDraw()
                    if (logoJudged) it.bitmap?.let { bitmap -> TvTitleLogoDetailsLooks.putBackdrop(imageUrl, bitmap) }
                    onSuccess(it)
                },
            )
            if (sharpen && !obscure) HeroBackdropSharpeningOverlay(imageUrl)
        }
    }
}

/**
 * **试过并撤回: "让图的放大跑在窗口前面"** (2026-09-16).
 *
 * 动机: hero -> 全屏只有 1.515 倍 (列表页 hero 是 `fillMaxHeight(0.66)` + 16:9 = 634x356dp, 详情页 960x540),
 * 这个比例落在"最难看的区间" —— 源已占屏幕 62% 宽, 等比放大读起来像整个画面往前顿一下, 不像"这个东西打开了"
 * (用户: "直接按比例放大, 似乎不常见"; Apple 对自家 zoom 转场也劝阻"源几乎占满窗口"时用它).
 * 做法是照 Material 容器变形把"遮罩"与"内容缩放"分成两条曲线, 让图先到位、多出来的部分裁掉.
 *
 * **为什么撤回**: 两端共享**同一张图**且都要铺满各自的框, 于是三种情况互斥 ——
 * 内容缩放 = 窗口 ⇒ 等比放大 (一点不裁); 内容 > 窗口 ⇒ 必然裁掉一圈 (用户: "变大的画面超出画面");
 * 内容 < 窗口 ⇒ 填不满露底。"放大感更小"和"一点不裁"在这个前提下**不可兼得**, 不是调参能解决的.
 *
 * 想两全只有改变前提: 让两端显示的**不是同一张图** —— 即 Apple TV 的做法 (从聚焦卡片长出一个圆角容器,
 * 详情页内容在容器里淡入, 浏览页留在下面压暗不动; 2026-09-16 在 Shield 上逐帧录到). 那是另一套转场,
 * 顺带把比例从 1.5 倍变成 6~9 倍 —— zoom 在那个区间才读得出"打开". 见 memory project-tv-details-nav-stability.
 */

/**
 * 放大转场那一层 (见 [TvHeroZoomHandoff]): 从导航后第一帧起按列表页 hero 的框画同一张图, 图一上屏就转不透明
 * (列表页随之硬切) 并开始放大, 直到真页的背景接手. 挂在占位页 / 真页的切换之外 (SubjectDetailsPageVariant.Underlay),
 * 两者切换时它不重建.
 */
@Composable
fun TvHeroZoomLayer() {
    // 进详情页走的是哪条转场, 每进一次页一行: 用户说"怎么没放大 / 怎么还在放大"时, 对照视觉效果档一眼看出原因
    val visualEffects = LocalThemeSettings.current.visualEffects
    LaunchedEffect(Unit) {
        zoomLogger.info {
            val s = TvHeroZoomHandoff.session
            val kind = when {
                s == null -> "crossfade"
                s.url != s.detailsUrl -> "zoom (cross-image)"
                else -> "zoom"
            }
            "Details entry: $kind, visual effects $visualEffects"
        }
    }
    val session = TvHeroZoomHandoff.session ?: return
    var loaded by remember(session) { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    // 换图的放大 (继续观看: 列表页是单集剧照, 详情页是整部背景): 详情页那张也在这一层组合着 (不画); 起跑时它已加载好, 就在放大途中
    // 压暗、最暗时换过去 (tvHeroSwapDim), 落地即是详情页的图、直接接手. 半路才加载好就不换 (半路才开始压暗会一下子暗下去), 照旧落地后淡入
    val crossImage = session.url != session.detailsUrl
    var detailsLoaded by remember(session) { mutableStateOf(false) }
    var swapPlanned by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session) {
        if (!session.started) {
            withFrameNanos { }
            val budget = if (session.inPlace) TV_HERO_IN_PLACE_LOAD_BUDGET_MILLIS else TV_HERO_ZOOM_LOAD_BUDGET_MILLIS
            val ready = withTimeoutOrNull(budget) { snapshotFlow { loaded }.first { it } }
            if (ready == null) {
                // 页面自己补淡入 (见 rememberTvZoomAbortFade), 否则硬切出来像闪一下
                zoomLogger.info { "Details entry: zoom abandoned (image not ready in ${budget}ms), fade in" }
                TvHeroZoomHandoff.endSession(session)
                return@LaunchedEffect
            }
            // onSuccess 之后下一帧图才真正上屏: 在那一帧起跑 —— 底色转不透明、列表页硬切、放大开始都落在这一帧
            session.start(withFrameNanos { it })
        }
        if (session.inPlace) {
            // 图原地不动: 画面停在这张图上搭首屏, 搭好了遮罩、标题与首屏信息带一起走 (见 Session.inPlace)
            withTimeoutOrNull(TV_HERO_IN_PLACE_WAIT_MILLIS) { snapshotFlow { session.bodyReady }.first { it } }
            session.startMotion(withFrameNanos { it })
        }
        swapPlanned = crossImage && detailsLoaded
        while (session.t < 1f) {
            val now = withFrameNanos { it }
            // 放大途中按了返回、缩回已开始 (TvHeroZoomHandoff.shrink): 停在当前进度等出栈 —— 缩回从这里起, 不先涨满再缩;
            // 本页也走不到接手 (进页转场中途出栈时 Nav3 会倒着把它走完, 本页还要在组合里留一阵, 见 shrinkHiddenKey)
            // 只认从**本次**放大缩回的那一个: 缩回后马上又进来的新一次放大不能被它停住 (2026-09-15 索尼: 新的放大停在起点,
            // 列表页已藏、放大层只画了起点那一小块, 整屏黑到看门狗收场 ~1.2s)
            if (TvHeroZoomHandoff.shrink?.fromSession === session) awaitCancellation()
            session.t = session.progress(now)
            if (swapPlanned && !session.swapped && session.t >= TV_HERO_SWAP_AT) session.swapped = true
        }
        // 到位后真页照常在一两帧内接手 (见真页的 handoff). 真页迟迟不来 (条目信息慢 / 加载失败 / 背景图地址后来变了)
        // 就由这一层自己收场: 会话一直在的话 covering 一直为真, 占位页的背景、底色和加载转圈也一直被压着, 页面像是
        // 冻在一张图和一个标题上
        delay(TV_HERO_ZOOM_HANDOFF_GRACE_MILLIS)
        // 真页正在淡入换图 (见真页 handoff): 由它淡完自己结束, 这里掐掉会让淡入中途跳图
        if (!session.handingOver) TvHeroZoomHandoff.endSession(session)
    }
    // 详情页离开 (返回 / 被别的页盖住) 时会话一并结束, 列表页恢复
    DisposableEffect(session) { onDispose { TvHeroZoomHandoff.endSession(session) } }
    // 放大途中按返回: 快段里真页还扣着没组合 (holdPlaceholder), 它那条缩回处理还不在, 由这一层接 —— 同样缩回列表页 hero 框.
    // 起跑前 (图还在加载) 列表页还照常画着, 不拦, 照常出栈淡出
    val navigator = LocalNavigator.current
    BackHandlerWithGesture(enabled = session.started) {
        if (TvHeroZoomHandoff.beginShrink(session.subjectId, session.entryKey) { navigator.popBackStack() }) {
            zoomLogger.info { "Details back: shrink begin (during zoom)" }
        } else {
            zoomLogger.info { "Details back: fade (during zoom, cannot shrink)" }
            navigator.popBackStack()
        }
    }
    // 整屏底色**渐入**而不是起跑那一帧铺满: 图是从 hero 框长起来的, 底色瞬间铺满的话按确认那一下就是"详情页的遮罩
    // 整个出现"(用户 2026-09-16), 只有中间一小块在动. 渐入这一段列表页还画在下面 (见 TvHeroZoomHandoff.scrimOpaque),
    // 于是读起来是列表页被这一层压住、图同时长大 —— 容器变形的常规做法. 比例见 TvPolishFlags.zoomScrimT (0 = 原行为)
    val scrimColor = AniThemeDefaults.pageContentBackgroundColor
    Box(
        Modifier.fillMaxSize()
            .drawBehind {
                val a = session.scrimAlpha
                if (a > 0f) drawRect(scrimColor, alpha = a)
            },
    ) {
        val swapDim = { if (swapPlanned) tvHeroSwapDim(session.t) else 0f }
        TvHeroBackdrop(
            imageUrl = session.url,
            subjectId = session.subjectId,
            scrollState = scrollState,
            onSuccess = { loaded = true },
            zoomFrom = session.bounds,
            zoomT = { session.t },
            featherOn = { session.started },
            solidUnderlay = AniThemeDefaults.pageContentBackgroundColor,
            sourceTreatment = session.treatment,
            // 起跑之前只加载不画: 图加载好到起跑之间那一两帧若照常画, 就是一块没有羽化、没有底缘擦除的硬边原图压在
            // 列表页 hero 上 (2026-09-10 录屏: hero 区突然变成硬边亮矩形约 50ms). 起跑那一帧图、羽化、深色底、列表页
            // 硬切一起出现, 与列表页 hero 像素级一样
            hidden = !session.started || session.swapped,
            extraDim = swapDim,
        )
        if (crossImage) {
            TvHeroBackdrop(
                imageUrl = session.detailsUrl,
                subjectId = session.subjectId,
                scrollState = scrollState,
                onSuccess = { detailsLoaded = true },
                zoomFrom = session.bounds,
                zoomT = { session.t },
                featherOn = { session.started },
                solidUnderlay = AniThemeDefaults.pageContentBackgroundColor,
                sourceTreatment = session.treatment,
                hidden = !(session.started && session.swapped),
                extraDim = swapDim,
            )
        }
    }
}

/**
 * 返回缩回那一层 (见 TvHeroZoomHandoff.Shrink), 挂在导航之上 (SubjectDetailsPageVariant.Overlay).
 *
 * 平时 (没在缩回) 就把最近一次放大的那张图组合着、不画 (standby): 按返回时图已加载好, 下一帧开头就上屏 —— 不等请求状态 / 回调 /
 * 新节点首绘, 也不要求列表页还在组合里. 上屏那一帧两页一起不画、详情页移出组合 (它的活随之停下, 移出的开销落在运动之前的静止帧),
 * 然后只剩这一层在动, 按放大同一条曲线缩回列表页 hero 框. **缩到位之后才出栈** (新顺序): 列表页的恢复 / 重建 / 焦点落位都在不动的
 * 画面下做, 等它 hero 那张图就绪 (或超时) 再撤层硬切回去 —— 以前"出栈后等一帧就开缩", 那些活全撞进运动 (2026-09-15 索尼一帧 176ms,
 * 重组 131ms). 代价是弱设备在落点多停几十到一百多毫秒. [TvPolishFlags.shrinkPopFirst] 保留旧顺序给 A/B.
 */
@Composable
fun TvHeroShrinkLayer() {
    val shrink = TvHeroZoomHandoff.shrink
    // 缩到的那张 (列表页 hero 那张) 与起始那张 (缩回开始时屏幕上那张; 换图的情形 = 详情页的整部背景). standby 时两张都组合着 (不画)
    val url = shrink?.url ?: TvHeroZoomHandoff.standbyUrl ?: return
    val startUrl = shrink?.startUrl ?: TvHeroZoomHandoff.standbyDetailsUrl ?: url
    val crossImage = startUrl != url
    // 按 URL 记: standby 与随后的缩回是同一张图、同一个节点, 缩回一开始就是已加载
    var loaded by remember(url) { mutableStateOf(false) }
    var startLoaded by remember(startUrl) { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    if (shrink != null) {
        LaunchedEffect(shrink) {
            val ready = withTimeoutOrNull(TV_HERO_ZOOM_LOAD_BUDGET_MILLIS) {
                snapshotFlow { loaded && (!crossImage || startLoaded) }.first { it }
            }
            if (ready == null) {
                zoomLogger.info { "Details back: shrink abandoned (image not ready), fade" }
                TvHeroZoomHandoff.endShrink(shrink)
                shrink.pop()
                return@LaunchedEffect
            }
            // 在一帧的开头 (动画阶段, 组合之前) 上屏: 两页不画是绘制阶段读的, 本层显示是组合里读的 —— 不对齐帧头的话, 那一帧两页已藏、
            // 本层还没出来, 整屏黑一两帧 (2026-09-14 录像)
            val armNanos = withFrameNanos { it }
            // 出栈时机: 列表页还在组合里, 就在上屏这一帧出栈 —— 导航转场改指向列表页, 它不会在缩回途中按时被移出 (移出一整页索尼上
            // 近百毫秒, 正落在运动中间: 2026-09-15 tailfix20 x0.6, 运动里 50~58ms 空档); 运动中它不画、不算前台, 落地后才恢复.
            // 列表页已离场就缩到位、静止后再出栈, 让它在层下重建. TvPolishFlags.shrinkPopFirst = 旧顺序 (上屏就出栈、落地即撤层), A/B 用
            val popFirst = TvPolishFlags.shrinkPopFirst
            val listAlive = TvHeroZoomHandoff.listAlive(shrink)
            // 快速路径 (TvPolishFlags.shrinkKeep): 放大早已接手 (详情页已稳定, 藏着不干活)、来源列表页常驻时, 详情页**只藏不销毁**, 缩回不等它 ——
            // 起步前那一帧不再有整页移出组合 (索尼起步前 ~110ms 静止的大头), 销毁挪到落地之后. 放大途中返回 (详情页还在分帧组合) 照旧先移出
            val keepMode = TvPolishFlags.shrinkKeep
            val hideOnly = keepMode != 0 && !popFirst && TvHeroZoomHandoff.session == null &&
                    TvHeroZoomHandoff.isZoomEntry(shrink.fromSession?.entryKey)
            val keep = hideOnly && listAlive
            val popAtArm = !keep && (popFirst || listAlive)
            // 不在上屏这一帧出栈、也不走快速路径 = 列表页不在组合里, 落地后在层下重建: 底色一直盖到它就绪 (见 Shrink.holdScrim).
            // 这时详情页也只藏着、落地才移出: 它的侧边栏先替列表页的画着 (见 TvHeroShrinkRail)
            TvHeroZoomHandoff.armShrink(shrink, keepDetails = hideOnly, rebuildList = !keep && !popAtArm)
            zoomLogger.info {
                "Details back: shrink moving from t=${shrink.fromT} (popFirst=$popFirst, popAtArm=$popAtArm, keep=${if (keep) keepMode else 0}), " +
                        "to=${shrink.bounds.left},${shrink.bounds.top},${shrink.bounds.right},${shrink.bounds.bottom}"
            }
            if (popAtArm) shrink.pop()
            // 上屏这一帧 (详情页移出组合, 索尼上重组 30~50ms; 旧顺序还有出栈) 不计入缩回时长: 先等它过去, 再取起点 ——
            // 在它开头取起点的话, 它的耗时算进第一步, 一出来就跳一截 (2026-09-15 tailfix19 追踪).
            // 快速路径这一帧没有重活: 计时直接从上屏那一帧算起. 再等一帧取起点的话, 那一帧进度仍是 0、画面不变, 没东西可画 ——
            // 上屏与第一次动之间空一帧 (两台都是 33ms 一跳, 2026-09-15 用户: "缩小的开始似乎有掉帧"; tailfix26 追踪)
            val start = if (hideOnly) {
                armNanos
            } else {
                withFrameNanos { }
                withFrameNanos { it }
            }
            val millis = (TV_HERO_SHRINK_MILLIS * shrink.fromT).coerceAtLeast(16f)
            val easing = tvHeroShrinkEasing()
            var lastNanos = start
            while (true) {
                lastNanos = withFrameNanos { it }
                val p = ((lastNanos - start) / 1_000_000f / millis).coerceIn(0f, 1f)
                shrink.linear = p // 底色渐出按**时间**走, 不跟已缓动的 t (见 Shrink.scrimAlpha)
                shrink.t = shrink.fromT * (1f - easing.transform(p))
                // 换图的缩回: 缩到一半 (压暗最深) 换回列表页那张
                if (crossImage && !shrink.swapped && 1f - shrink.t / shrink.fromT >= TV_HERO_SWAP_AT) shrink.swapped = true
                if (p >= 1f) break
            }
            if (popFirst) {
                zoomLogger.info { "Details back: shrink done (popFirst)" }
                TvHeroZoomHandoff.endShrink(shrink)
                return@LaunchedEffect
            }
            if (keep && keepMode == 2) {
                // 先露列表页 (缩回层不再画; 详情页仍藏着、仍在栈顶, 按键由缩回期间的吞键挡住), 下一帧再出栈 —— 详情页销毁那一帧落在列表页
                // 已上屏、还没回前台 (没有聚焦动画) 的静止画面上, 卡片不用等它
                shrink.moving = false
                shrink.revealed = true
                val shown = withFrameNanos { it }
                shrink.pop()
                withFrameNanos { }
                val torn = withFrameNanos { it }
                zoomLogger.info { "Details back: shrink done (keep, teardown ${(torn - shown) / 1_000_000}ms)" }
                TvHeroZoomHandoff.endShrink(shrink)
                return@LaunchedEffect
            }
            // 同一步里出栈并结束运动: 下一帧组合时栈顶已是列表页, 详情页不会因"不在运动了"又被当成前台重新组合
            if (!popAtArm) shrink.pop()
            shrink.moving = false
            val isReady = withTimeoutOrNull(TV_HERO_SHRINK_READY_TIMEOUT_MILLIS) {
                while (!TvHeroZoomHandoff.listReady(shrink)) withFrameNanos { }
                true
            } != null
            // 超时 = 列表页没按时就绪, 撤层时它的 hero 图 / 标题可能还没画出来. 把对不上的那一项记下来 (见 sourceDebug)
            if (!isReady) {
                zoomLogger.warn {
                    "Details back: listReady timeout, want=${shrink.subjectId}:${shrink.url.takeLast(32)} got ${TvHeroZoomHandoff.sourceDebug()}"
                }
            }
            // 列表页在层下先画一帧, 撤层那一帧只是翻透明度
            var doneNanos = withFrameNanos { it }
            // 列表页在层下重建的路径上底色这时还不透明地盖着 (见 Shrink.holdScrim): 列表页已画在下面, 按缩回尾段同样的时长化开再撤层
            val revealMillis = TV_HERO_SHRINK_MILLIS * TvPolishFlags.shrinkScrimT
            if (shrink.holdScrim && revealMillis > 0f) {
                val revealStart = doneNanos
                while (shrink.landedReveal < 1f) {
                    doneNanos = withFrameNanos { it }
                    shrink.landedReveal = ((doneNanos - revealStart) / 1_000_000f / revealMillis).coerceIn(0f, 1f)
                }
            }
            zoomLogger.info { "Details back: shrink done (${if (isReady) "ready" else "timeout"}) +${(doneNanos - armNanos) / 1_000_000}ms" }
            TvHeroZoomHandoff.endShrink(shrink)
        }
        DisposableEffect(shrink) { onDispose { TvHeroZoomHandoff.endShrink(shrink) } }
        // 缩回期间再按返回: 吞掉. 运动中没有哪一页算在前台 (见 PageForegroundNavEntryDecorator), 放行就落到 NavDisplay / 系统 ——
        // 栈里只剩主页时等于直接退出应用
        BackHandler { }
    }
    // 整屏底色**渐出**而不是撤层那一下才消失: 原来从上屏到撤层一直不透明地盖着, 最后突然不见
    // (用户 2026-09-16). 化开这一段列表页接着画在下面 (见 TvHeroZoomHandoff.shrinkRevealing), 与放大那头对称
    val shrinkScrimColor = AniThemeDefaults.pageContentBackgroundColor
    Box(
        Modifier.fillMaxSize()
            .drawBehind {
                val a = shrink?.scrimAlpha ?: 0f
                if (a > 0f) drawRect(shrinkScrimColor, alpha = a)
            },
    ) {
        // 上屏且还没把画面交还列表页 (快速路径落地后 revealed: 本层不再画)
        val armed = shrink?.let { it.armed && !it.revealed } == true
        val swapped = shrink?.swapped == true
        val swapDim = { if (crossImage && shrink != null) tvHeroSwapDim(1f - shrink.t / shrink.fromT) else 0f }
        // 背景亮度接着屏幕上那一刻走, 随进度化到 0 (= 列表页 hero 的全亮). 起点为 0 (绝大多数情形) 时返回 null,
        // 走 TvHeroBackdrop 的默认口径, 与改之前逐像素一致
        val startFade = { shrink?.takeIf { it.startFade > 0f }?.let { it.startFade * (it.t / it.fromT) } }
        TvHeroBackdrop(
            imageUrl = url,
            subjectId = shrink?.subjectId,
            scrollState = scrollState,
            onSuccess = { loaded = true },
            // standby 时也给框: 本层的全屏框 (ownBounds) 平时就量好, 缩回第一帧就能按进度摆位
            zoomFrom = shrink?.bounds ?: TvHeroZoomHandoff.standbyBounds,
            zoomT = { shrink?.t ?: 1f },
            featherOn = { armed },
            solidUnderlay = AniThemeDefaults.pageContentBackgroundColor,
            sourceTreatment = shrink?.treatment,
            shrinking = true,
            hidden = !armed || (crossImage && !swapped),
            scrollFade = startFade,
            extraDim = swapDim,
            sharpen = false,
        )
        if (crossImage) {
            TvHeroBackdrop(
                imageUrl = startUrl,
                subjectId = shrink?.subjectId,
                scrollState = scrollState,
                onSuccess = { startLoaded = true },
                zoomFrom = shrink?.bounds ?: TvHeroZoomHandoff.standbyBounds,
                zoomT = { shrink?.t ?: 1f },
                featherOn = { armed },
                solidUnderlay = AniThemeDefaults.pageContentBackgroundColor,
                sourceTreatment = shrink?.treatment,
                shrinking = true,
                hidden = !armed || swapped,
                scrollFade = startFade,
                extraDim = swapDim,
                sharpen = false,
            )
        }
        // 转场标题: 缩回期间由**这一层**画标题, 列表页那份同时隐掉 (见 TvHeroZoomHandoff.titleOwnedByOverlay).
        //
        // 必须是这两个 backdrop 的**后一个 sibling**, 不能塞进 TvHeroBackdrop 里 —— 那里是离屏层, 进去
        // 就会跟着吃边缘 DstOut 擦除、整层缩放与全屏重绘。放在这里每帧只多一次小 Text 的平移。
        //
        // 之所以要在根级另画一份: 本层在导航之外 (SubjectDetailsPageVariant.Overlay, 整个 NavDisplay 之后
        // 绘制), 列表页的标题无论加多大 zIndex 都排不到缩回图前面, 于是缩回时标题是从图**后面**露出来的
        // (用户 2026-09-18)。两份都在场、同一份状态决定谁画, 所以没有重影。
        TvHeroZoomHandoff.shrinkTitleSpec()?.let { spec ->
            val density = LocalDensity.current
            // 起点那一帧要跟详情页标题长得一样: 阴影同详情页标题 (见 rememberTvDetailsHeroTextStyle), 不带阴影的话
            // 缩回第一帧阴影凭空消失, 亮背景上看着像闪了一下 (2026-09-18 审查)。落地交回列表页标题时
            // 图已经缩回卡片大小、标题也压在列表页 backdrop 上, 那边本来就不带阴影
            val heroText = rememberTvDetailsHeroTextStyle()
            // 上一帧的位置: 位置算不出来时**绝不退回 (0,0)** —— 那会让标题当场跳到屏幕左上角,
            // 比短暂消失还显眼。spec 与 position 现在同出会话快照, 正常不会走到这里
            var lastPos by remember { mutableStateOf<Offset?>(null) }
            // 浅色主题: 先平移回去, 最后一段原地由详情页的白字 + 黑影淡回列表页落位时的样子 (整屏背景点开过的列表页标题还是白字,
            // 见 TvHeroZoomHandoff.shrinkTitleDetailsLook); 深色照旧一份
            val light = heroText.listTitle != null
            val logo = spec.logo
            if (logo != null) {
                // 列表页标题是标题 logo: 画同一张, 大小照列表页那份, 位置同文字那条插值 (见 TvHeroTitleLogo)
                TvTitleLogoImage(
                    logo,
                    TvTitleLogoSize(spec.widthPx.roundToInt(), spec.heightPx.roundToInt()),
                    look = tvDetailsTitleLogoLook(logo, url),
                    listLook = spec.logoLook,
                    detailsLook = { TvHeroZoomHandoff.shrinkLogoDetailsLook() },
                    onFailed = {},
                    modifier = Modifier.offset {
                        val p = TvHeroZoomHandoff.shrinkTitlePosition()?.also { lastPos = it }
                            ?: lastPos
                            ?: return@offset IntOffset.Zero
                        IntOffset(p.x.roundToInt(), p.y.roundToInt())
                    },
                )
                return@let
            }
            TvHeroTransitionTitle(
                spec.text,
                color = if (light) heroText.title else tvHeroContentColor(),
                shadow = heroText.shadow,
                listColor = heroText.listTitle,
                detailsLook = { TvHeroZoomHandoff.shrinkTitleDetailsLook() },
                modifier = Modifier
                    // 位置在 lambda 里读: 每帧只重新布局, 不触发重组
                    .offset {
                        val p = TvHeroZoomHandoff.shrinkTitlePosition()?.also { lastPos = it }
                            ?: lastPos
                            ?: return@offset IntOffset.Zero
                        IntOffset(p.x.roundToInt(), p.y.roundToInt())
                    }
                    // **定宽照抄源标题**: 折行位置由宽度决定, 差一点两行标题的断行就不同, 落位那帧会跳
                    .width(with(density) { spec.widthPx.toDp() }),
                maxLines = spec.maxLines,
                overflow = if (spec.clipOverflow) TextOverflow.Clip else TextOverflow.Ellipsis,
            )
        }
        TvHeroShrinkRail(shrink)
    }
}

/**
 * 放大转场的快段里先不换真页 (见 SubjectDetailsPageVariant.holdPlaceholder): 本条目的会话进行中且进度未到
 * [TV_HERO_ZOOM_TAIL_T] 时为 true; 图原地不动的进法 (Session.inPlace) 没有快段, 不扣. **不看是否已起跑**: 起跑前真页若先到, 起跑那一刻又扣回占位页 = 真页被销毁再重建
 * (实测一次进页组合了两遍真页). 也不会把真页扣死: 本函数与放大层在同一个条件 (沉浸式) 下才组合, 放大层要么在加载
 * 预算内起跑, 要么结束会话. 派生状态: 调用方只在它翻转时重组一次.
 */
@Composable
fun tvHeroZoomHoldsPlaceholder(subjectId: Int): Boolean {
    val hold by remember(subjectId) {
        derivedStateOf {
            TvHeroZoomHandoff.session?.let { it.subjectId == subjectId && !it.inPlace && it.t < TV_HERO_ZOOM_TAIL_T } == true
        }
    }
    return hold
}

/**
 * 大标题跟着放大会话的进度, 从列表页标题的位置平移到本页的位置 (两边都是 headlineLarge, 只差位置). 会话开始 (图上屏、
 * 列表页硬切) 之前不画 —— 那时列表页自己的标题还在同一处; 自己的框量出来之前也不画, 免得头一帧出现在终点.
 * 起点按首行基线对齐列表页标题 (那边是原生 TextView, 字在框里的高度与这边不同, 见 TvHeroZoomHandoff.publishTitle), 起步那一帧字不跳.
 */
@Composable
private fun Modifier.tvHeroZoomTitleShift(session: TvHeroZoomHandoff.Session?): Modifier {
    var own by remember { mutableStateOf<Rect?>(null) }
    // 自己首行基线离框顶多远 (px), 测量时读 Text 报的 FirstBaseline
    var ownBaseline by remember { mutableFloatStateOf(Float.NaN) }
    val from = session?.titleBounds
    if (session == null || from == null) return this
    return this
        .onGloballyPositioned {
            val b = it.boundsInRoot()
            own = b
            session.titleTarget = b
        }
        .graphicsLayer {
            // 自己的框还没量到 (占位页刚换成真页的那一帧) 先用上一页量的: 两页标题同一位置
            val o = own ?: session.titleTarget
            if (!session.started || o == null) {
                alpha = 0f
                return@graphicsLayer
            }
            // 平移进度: 标题要先原地变样子时前一段不动 (见 TvHeroZoomHandoff.Session.titleMoveProgress)
            val t = session.titleMoveProgress
            if (t < 1f) {
                val base = if (ownBaseline.isNaN()) session.titleTargetBaseline else ownBaseline
                val shift = TvHeroZoomHandoff.titleBaselineShift(session.titleBaseline, base)
                translationX = lerp(from.left - o.left, 0f, t)
                translationY = lerp(from.top + shift - o.top, 0f, t)
            }
        }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val baseline = placeable[FirstBaseline]
            if (baseline != AlignmentLine.Unspecified) {
                ownBaseline = baseline.toFloat()
                session.titleTargetBaseline = baseline.toFloat()
            }
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
}

/** 详情页侧边栏展开遮罩的颜色: surface 向 surfaceTint 偏移, 再按日夜主题稍向黑压深 (与真页那处同一算法). */
@Composable
private fun tvDetailsRailScrimColor(): Color {
    val darken = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        TV_DETAILS_RAIL_SCRIM_DARKEN_DARK
    } else {
        TV_DETAILS_RAIL_SCRIM_DARKEN_LIGHT
    }
    return lerp(
        lerp(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surfaceTint, TV_DETAILS_RAIL_SCRIM_TINT),
        Color.Black,
        darken,
    )
}

/**
 * 原生 4K UI 上把 hero 背景**加清**的叠加层: 在已经画好的 w1280 那张之上再叠一张原图档,
 * 加载好了淡入顶掉它. 1080p 上、以及非 TMDB backdrop (竖版封面兜底) 上什么都不做.
 *
 * **为什么 4K 上非升不可**: TMDB backdrop 的档位只有 w300/w780/w1280/original, w1280 之上直接
 * 就是原图. 1080p 上 w1280 铺满屏是 1.5 倍放大 (可接受), 原生 4K UI 下框是 3840×2175 ——
 * **3.0 倍**, 清晰度日志里 `SOURCE_LIMITED drawScale=x3.02` 就是它.
 *
 * **为什么是叠一层而不是直接把 URL 换成原图档**: 进详情页那一帧的图, 是上一个页面 (探索/追番/
 * 搜索) 聚焦这张卡时就已经下好、还躺在内存缓存里的 w1280 —— 首帧即有图, 关联动画一进场背景就是
 * 满的 (见上面 `tmdbBackdropUrl` 的说明). 换 URL 等于把这条性质丢掉: 新键在内存缓存里没有,
 * hero 会先黑一下再淡入. 叠一层则全程有图, 顶上来的又是同一张的更清版本, 淡入几乎看不出来.
 *
 * **为什么只有详情页升**: 见 [tmdbBackdropOriginalSizeUrl] 里 2026-08-21 的实测账 —— 列表/网格
 * 页一起升是净亏. 详情页是"一次一张、停留久、没有邻居预取的乘数", 那笔代价只付一次.
 *
 * [TV_HERO_SHARPEN_DWELL] 的停留门槛: 进来就播 / 立刻返回的过路访问不必付这笔下载和解码,
 * 而它们恰好也是最挤的那几百毫秒 (关联动画 + 选集剧照一起在加载).
 */
@Composable
private fun HeroBackdropSharpeningOverlay(imageUrl: String) {
    // 只认 w1280 档的 TMDB backdrop: 升不了档 (封面兜底 / 已是原图) 时 takeIf 给出 null
    val originalUrl = remember(imageUrl) {
        tmdbBackdropOriginalSizeUrl(imageUrl).takeIf { it != imageUrl }
    }
    // 裸读非快照状态: 档位在首帧就定死了 (见 AniDisplayTier), 不需要跟着它重组
    // 视觉效果完整档才加清 (原图位图约 33MB, 见 TvVisualEffectsLevel.originalImages)
    if (originalUrl == null || !AniDisplayTier.isHighRes || !LocalThemeSettings.current.visualEffects.originalImages) return
    var sharpen by remember(originalUrl) { mutableStateOf(false) }
    LaunchedEffect(originalUrl) {
        delay(TV_HERO_SHARPEN_DWELL)
        // 停留门槛到点那一下正撞上返回: 原图约 33MB, 下载 + 解码全落在缩回那几帧里, 而缩回层画的本来就不是这一层
        // (它 sharpen = false) —— 纯白干. 本页要么随缩回销毁, 要么藏到出栈, 都不必再升档
        if (TvHeroZoomHandoff.shrinking) return@LaunchedEffect
        sharpen = true
    }
    if (!sharpen) return
    // 没有 placeholder: 在途期间这一层什么都不画, 下面那张 w1280 照常露出
    AsyncImage(
        originalUrl,
        contentDescription = null,
        Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop,
    )
}



/** 首屏以下的区块分几段放出 (见 `sectionsStage` 与 [TvDetailsSection.stage]). */
private const val SECTIONS_STAGE_LAST = 5

/**
 * 放完一段之后隔多久放下一段 (从放出的那一帧画完算; 接手那一帧之后同样先隔一次再放选集页, 选集卡露在首屏时除外): 让按键与动画插进来, 下一段不紧挨着排.
 * 导航已经要到后面的区块时不等 (见 `sectionsDemand`). 五段放完约在落地后一秒, 一般比用户翻到那里早.
 */
private const val TV_DETAILS_SECTION_STAGE_GAP_MILLIS = 120L

/** 本区块在第几段放出 (见 `sectionsStage`): 按往下翻的先后, 一段一个区块 (原生横滑行的建卡、绑定、排版都落在放出的那一帧里). */
private val TvDetailsSection.stage: Int
    get() = when (this) {
        TvDetailsSection.HERO -> 0
        TvDetailsSection.EPISODES -> 1
        TvDetailsSection.CHARACTERS -> 2
        TvDetailsSection.STAFF -> 3
        TvDetailsSection.REVIEWS -> 4
        TvDetailsSection.BELOW -> 5
    }

/** 放大转场没能回调 (图迟迟不到 / 背景没组合) 时放行其余 UI 的兜底. */
private const val TV_HERO_REVEAL_WATCHDOG_MILLIS = 1_000L

private val zoomLogger = logger("TvHeroZoom")

/**
 * 放大到位后等真页接手的时限 (见 TvHeroZoomLayer): 正常一两帧内就接手 (它自己的背景图是内存命中); 过了这个时限还没
 * 接手, 放大层自己结束会话, 占位页 / 错误页照常显示.
 */
private const val TV_HERO_ZOOM_HANDOFF_GRACE_MILLIS = 500L

/**
 * 放大换图接手的淡入时长 (放大的是列表页的单集剧照, 详情页是整部背景, 见 TvHeroZoomHandoff.Session.detailsUrl).
 * 淡入期间会话还没结束: 首屏信息带 (见 TvDetailsBodyRise) 已经在屏上, 页面底色仍是透明的. 所以文字颜色
 * 要显式按页面底色配 (见 MultiColumnScaffold 的 contentColor), 真页背景的底缘渐隐这段也要画同色渐变 (见 solidUnderlay),
 * 否则这 250ms 里文字是黑的、底缘透出旧图, 接手那一帧一起跳 (2026-09-14). 首屏以下的区块比同图放大晚这么久.
 */
private const val TV_HERO_ZOOM_CROSS_IMAGE_FADE_MILLIS = 250

/** 首屏以下区块组合完后, 每预画一页之前再等这么久 (见真页 prewarmPage): 让首批数据到达的那几次重组先过去, 挑画面真正静止的时候. */
private const val TV_DETAILS_PREWARM_DELAY_MILLIS = 400L

/** 依次预画的页 (见真页 prewarmPage): 选集 → 人物 → 评价 + 关联, 按往下翻的先后. */
private val TV_DETAILS_PREWARM_PAGES = listOf(
    TvDetailsSection.EPISODES.page,
    TvDetailsSection.CHARACTERS.page,
    TvDetailsSection.BELOW.page,
)

/**
 * [BackHandler], 启用条件 [enabled] 在自己的作用域里读: 它读的快照状态变了只重组这一小块, 不连带调用方
 * (详情页的返回层级每翻一页都变, 见真页 backLevel).
 */
@Composable
private fun TvScopedBackHandler(enabled: () -> Boolean, onBack: () -> Unit) {
    BackHandler(enabled = enabled(), onBack = onBack)
}

/** [visible] 为 true 时组合 [content]; [visible] 在这一小块自己的作用域里读, 它读的快照状态变了不连带调用方重组. */
@Composable
private fun TvScopedIf(visible: () -> Boolean, content: @Composable () -> Unit) {
    if (visible()) content()
}

/**
 * 预画 (见真页 prewarmPage): [active] 的那两帧把这一块挪进可见范围 ([topInRoot] 是它此刻在根里的纵坐标)、1% 不透明度画出来.
 * 只动图层属性, 不触发布局, 焦点与测量不受影响; ModulateAlpha 不开离屏, 与正常显示时是同一套绘制指令 (预热的正是它们).
 */
private fun Modifier.tvDetailsPrewarm(active: () -> Boolean, topInRoot: MutableFloatState): Modifier =
    onGloballyPositioned { topInRoot.floatValue = it.positionInRoot().y }
        .graphicsLayer {
            val top = topInRoot.floatValue
            if (active() && !top.isNaN()) {
                translationY = -top
                alpha = 0.01f
                compositingStrategy = TvModulateAlphaCompositing
            }
        }

/** 放大没起跑就放弃时页面补的淡入 (见 rememberTvZoomAbortFade): 与常规进页的交叉淡入同量级. */
private const val TV_DETAILS_ABORT_FADE_MILLIS = 250

/**
 * 详情页纵向滚动 (页内露出 / 内嵌变体的换页): 照 Prime Video 详情页往下翻的实测 (2026-09-15 Shield 录屏逐帧相位相关,
 * scroll_fit.py): 跨区块整屏 ~300ms, 50%@67~102 / 90%@184~219ms, 头 30~50ms 先加速、减速尾巴长; 小幅 (~130px@1080p) ~150ms.
 * 原来是 animateScrollTo 的默认弹簧, 实测我们整屏 50%@51~66 / 90%@101~119ms, 快一倍, 大距离看着像瞬移 (用户 2026-09-15).
 * 时长按距离 (折算到 1080p) 在 [TV_DETAILS_SCROLL_MIN_MILLIS, TV_DETAILS_SCROLL_MAX_MILLIS] 间线性取.
 */
private suspend fun ScrollState.tvDetailsScrollTo(target: Int) {
    if (target == value) return
    val distance1080 = kotlin.math.abs(target - value) * 1080f / viewportSize.coerceAtLeast(1)
    val f = ((distance1080 - 150f) / 300f).coerceIn(0f, 1f)
    val millis = (TV_DETAILS_SCROLL_MIN_MILLIS + (TV_DETAILS_SCROLL_MAX_MILLIS - TV_DETAILS_SCROLL_MIN_MILLIS) * f).roundToInt()
    animateScrollTo(target, tween(millis, easing = TvDetailsScrollEasing))
}

private const val TV_DETAILS_SCROLL_MIN_MILLIS = 160
private const val TV_DETAILS_SCROLL_MAX_MILLIS = 300

/**
 * 详情页的翻页: 焦点进哪一页, 滚动量就停在那一页的起点.
 *
 * 换页时滚动位置**直接跳** (scrollTo), 画面由各页的图层属性画出过渡: 下面那一页不透明地滑上来 / 滑下去, 上面那一页原地淡出 / 淡入
 * (怎么摆见 [TvDetailsPageSwap]). 背景的淡出进度由 [backdropProgress] 单独按时长走, 不跟滚动量 (否则跳的那一下就全变暗).
 * 进度与滚动量都在绘制阶段读, 不重组.
 *
 * **滚动量是派生值, 不是被写的状态**: 被写的只有 [current] (焦点进入某页时写) 和 [within] (页内露出, 换页归零), 各自单一写者;
 * 滚动量恒等于 `起点[current] + within`, 由 [run] 一个协程独占写入. 于是没有滚动锚定、没有不变量守卫、没有进入吸附的位置计算 ——
 * 上方内容长高时起点自己变, 滚动量跟着变. (这一条是重写的全部理由, 来龙去脉见 memory `project-tv-details-page`.)
 */
@Stable
private class TvDetailsPager(
    private val scrollState: ScrollState,
    /** 背景按滚动量淡出的距离 (px), 同 TvHeroBackdrop 的 HERO_BACKDROP_FADE_DISTANCE: 过渡里按跳前 / 跳后两个滚动量插值. */
    private val backdropFadePx: Float,
    /** 见 [TV_HERO_SWAP_RISE]. */
    private val risePx: Float,
    /** 换页是否走淡入淡出过渡. 播放器内嵌变体传 false = 照常整页滚 (那边 hero 是播放画面, 淡出没有意义). */
    private val transitions: Boolean = true,
    /** 首屏底部露着选集卡的上缘; null = 不露 (播放器内嵌变体、触屏). */
    private val peek: TvDetailsEpisodesPeek? = null,
    /** 见 [TV_DETAILS_EPISODES_PEEK_HEIGHT]. */
    private val peekPx: Float = 0f,
    /** 见 [TV_DETAILS_EPISODES_CARDS_TRAVEL]. */
    private val peekTravelPx: Float = 0f,
    /** 露出来的那一截一开始就在; false = 等 [showPeek] 升上来. */
    peekShown: Boolean = true,
) {
    /**
     * 各页起点在**内容坐标系**里的 y (已扣掉该页要留的顶部空隙); NaN = 该页还没测过 / 不在场.
     *
     * 第 0 页 (hero) 的起点恒为 0, 不用实测: 它就是页面顶. 独立页变体的 hero 不是 [PageSection]
     * (它是整屏的 Box), 没人报起点, 所以这里先种上.
     */
    private val starts = List(TV_DETAILS_PAGE_COUNT) { mutableFloatStateOf(if (it == 0) 0f else Float.NaN) }

    /** 当前在第几页. **唯一写者是"焦点进入某页"** ([goTo]). */
    var current by mutableIntStateOf(0)
        private set

    /**
     * 屏幕上**看得见**的是第几页; 还没接管滚动 ([engaged]) 时为 null.
     *
     * 那之前 [current] 恒为 0 而页面可能停在恢复出来的位置 (从播放器返回本页, rememberScrollState 把滚动量还原到
     * 离开时那一页) —— 这时拿 0 当"显示页"会把方向键和返回键全判到第一页去. 判据与 [engaged] 完全一致:
     * 第一次 [goTo] 之后, current 才真的等于屏幕上那一页.
     */
    val displayedPage: Int? get() = if (engaged) current else null

    /** 页内露出偏移: 本页比一屏高时, 焦点往下移要露出来的那点距离. 只由 [reveal] 写, 换页归零. */
    private var within by mutableFloatStateOf(0f)

    /**
     * 第一次 [goTo] 之前不碰滚动量.
     *
     * 进页 / 返回本页的初始位置由页面自己定 (`rememberScrollState` 恢复离开时的位置, 或进页 effect 归零),
     * 而 [current] 不跨导航保存、一律从 0 起 —— 没有这道闸, 返回本页时驱动器会立刻把页面拽回顶部,
     * 把恢复出来的位置覆盖掉. 焦点恢复到哪一页, 那一页的 [goTo] 自然会把闸打开.
     */
    private var engaged by mutableStateOf(false)

    /**
     * 各页"从视口顶算起需要多高" (页起点留白 + 本页实测高度); NaN = 没测过 (如独立页的 hero, 它不是 PageSection).
     * 只用来判"这一页装不装得下", 见 [reveal].
     */
    private val extents = List(TV_DETAILS_PAGE_COUNT) { mutableFloatStateOf(Float.NaN) }

    /** 第 [page] 页实测到自己的起点 (内容坐标系) 与所需高度. 上方内容长高时起点自己会变, 滚动量随之跟上, 不需要"锚定补偿". */
    fun reportStart(page: Int, contentY: Float, extentPx: Float) {
        starts[page].floatValue = contentY
        extents[page].floatValue = extentPx
    }

    /**
     * 进入某页后**还没收到第一次露出**. 焦点落进新页后 `bringIntoView` 必定报一次, 报的是入场落点本身,
     * 不是页内导航 —— 见 [reveal]: 这一次要丢掉, 否则入场就不停在页起点上了.
     */
    private var entryReveal = false

    /**
     * 触屏滑动松手时可停的各页 (见 TvDetailsTouchSnap.kt), 按起点升序: [present] 为 false 的页 (区块没了, 起点是旧值) 不算;
     * 每页能停到的最远滚动量 = 起点 + 本页比视口多出的高度.
     */
    fun touchSnapPages(present: (page: Int) -> Boolean): List<TvDetailsSnapPage> {
        val max = scrollState.maxValue.toFloat()
        val viewport = scrollState.viewportSize
        return (0 until TV_DETAILS_PAGE_COUNT).mapNotNull { page ->
            val start = starts[page].floatValue
            if (start.isNaN() || !present(page)) return@mapNotNull null
            val extent = extents[page].floatValue
            val overflow = if (extent.isNaN()) 0f else (extent - viewport).coerceAtLeast(0f)
            val clamped = start.coerceIn(0f, max)
            TvDetailsSnapPage(page, clamped, (start + overflow).coerceIn(clamped, max))
        }.sortedBy { it.start }
    }

    /**
     * 触屏滑动停在了第 [page] 页的 [scroll] 处: 当前页与页内露出照停下的位置记, 于是派生出的滚动量就是此刻的滚动量, 驱动器不再挪.
     * 返回 true = 换了页 (调用方随后把焦点送进这一页, 焦点进页的 [goTo] 那时已是同一页, 不再改动).
     */
    fun settleAt(page: Int, scroll: Int): Boolean {
        val wasEngaged = engaged
        engaged = true
        val changed = page != current
        if (changed) {
            current = page
            entryReveal = true
        }
        val start = starts[page].floatValue
        within = if (start.isNaN()) 0f else (scroll - start).coerceAtLeast(0f)
        return changed || !wasEngaged
    }

    /** 焦点进入第 [page] 页. */
    fun goTo(page: Int) {
        engaged = true
        if (page == current) return
        current = page
        within = 0f
        entryReveal = true
    }

    /**
     * 本页内焦点落在 [itemBottom] (相对本页起点) 处, 据此算露出偏移.
     *
     * 是**纯函数**: 同一个焦点位置永远得同一个偏移, 不存在"往下滚过再往上滚回来"的路径依赖 ——
     * 旧版按"越出上缘就上滚 / 越出下缘就下滚"分支写, 于是同一个焦点在不同来路上停在不同位置.
     */
    fun reveal(page: Int, itemBottom: Float) {
        if (page != current) return
        // **入场恒定停在页起点**: 焦点落进新页后的第一次 bringIntoView 不产生露出.
        // 旧版在这里做"焦点元素在折叠线以下就继续往下滚露出它", 代价正是把本页的起点滚出屏幕 ——
        // 第三页停下来时"作品信息"在屏幕外, 第二页停在多滚一段之后 (用户 2026-09-15).
        // 起点就是落点, 没有例外; 装不下是那一页的排版问题, 不该用滚动去补.
        if (entryReveal) {
            entryReveal = false
            return
        }
        // **装得下的页面永不滚**: 页内露出只为"本页比一屏高"而存在. 末页 (评价 + 关联条目) 实测 496dp,
        // 加页顶留白 520, 视口 540 —— 余量只有 20dp; 而聚焦卡的包围盒会因示焦形变变大, 且 bringIntoView 报的是
        // **变换后**的框 (同 tailfix29), 一越过视口就触发露出, 把页顶的"评价"顶出屏幕
        // (用户 2026-09-16: 长按翻到关联条目时"评价最上面一点会跑到画面外"). 同一个余量也曾让关联条目行左右移动时画面乱动.
        // 判据用**实测高度**而不是逐项算: 排版一改就自动跟上, 不用再维护那串加法.
        val extent = extents[page].floatValue
        if (!extent.isNaN() && extent <= scrollState.viewportSize) {
            within = 0f
            return
        }
        within = (itemBottom - scrollState.viewportSize).coerceAtLeast(0f)
    }

    /** 滚动量的**唯一真值**: 当前页起点 + 页内露出. 起点没测到时返回 -1 (什么都别做). */
    private fun targetScroll(): Int {
        if (!engaged) return -1
        val s = starts[current].floatValue
        if (s.isNaN()) return -1
        return (s + within).roundToInt().coerceIn(0, scrollState.maxValue)
    }

    /**
     * 驱动器: 整页**只有这里写 scrollState**. 挂在页面作用域上跑 (见调用处的 LaunchedEffect).
     *
     * 分成两条收集是必须的, 不能合成一条: 换页的图层过渡要跑满整段时长, 而这期间起点重测、页内露出都会发射 ——
     * 合成一条 `collectLatest` 的话过渡会被这些无关发射取消, [active] 卡在 true, 图层冻在进度 0 上,
     * 表现是"滚动量跳了、画面却纹丝不动"(离开方正好补回跳前位置, 进入方透明度还是 0).
     *
     * 于是: 换页那条自己管一个 [Job]; 位置校正那条不碰过渡, 只负责把滚动量
     * 对到目标上 —— 起点自己移动了 (骨架换成真区块 / 关联条目晚到, 上方内容长高) 就瞬时对齐, 画面上本页
     * 纹丝不动, 这一条取代了旧版的滚动锚定; 页内露出则平滑滚过去.
     */
    suspend fun run() = coroutineScope {
        launch {
            val scope = this
            var lastPage = current
            var swapJob: Job? = null
            snapshotFlow { current }.collect { page ->
                if (page == lastPage) return@collect
                val fromPage = lastPage
                lastPage = page
                // 该页可能刚组合、起点还没测到: 等它, 别退化成没有过渡的瞬跳
                val target = snapshotFlow { targetScroll() }.first { it >= 0 }
                if (target == scrollState.value) return@collect
                // 上一次还没走完就接着从此刻的画面起步 (见 TvDetailsPageSwap.begin)
                swapJob?.cancelAndJoin()
                swapJob = scope.launch { swapTo(fromPage, page, scrollState.value, target) }
            }
        }
        launch {
            var lastPage = current
            var lastWithin = within
            snapshotFlow { Triple(current, within, targetScroll()) }
                .collectLatest { (page, w, target) ->
                    val pageChanged = page != lastPage
                    val withinChanged = w != lastWithin
                    lastPage = page
                    lastWithin = w
                    // 换页交给上面那条 (它要先读到跳之前的滚动量, 这里抢跑会让过渡的起终点重合)
                    if (pageChanged || target < 0 || target == scrollState.value) return@collectLatest
                    when {
                        // 过渡进行中: 连落点一起改, 画面上什么都不动
                        active -> alignDuringTransition(target)
                        // 页内导航的露出: 平滑滚
                        withinChanged -> scrollState.tvDetailsScrollTo(target)
                        // 起点自己移动了 (上方内容长高): 瞬时对齐, 本页在视口里纹丝不动
                        else -> scrollState.scrollTo(target)
                    }
                }
        }
    }
    /**
     * 过渡进行中改滚动量: 把换页的目标一起改掉, 画面上什么都不会动.
     *
     * 进入的那一页按目标滚动量摆 (见 [TvDetailsPageSwap.scrollOf]), 两者同步变就等于纹丝不动; 离开的那一页按起步时的滚动量摆,
     * 与此无关. 用处: 焦点落进新页后 `bringIntoView` 报回来的页内露出量总比换页
     * 晚一拍 —— 不这么做的话它会变成换页之后的第二次滚动, 观感是"翻过去以后又自己多滚了一段"(用户 2026-09-15).
     * 于是露出量只决定最终停在哪, 过程中看不见.
     */
    private suspend fun alignDuringTransition(target: Int) {
        swap.retarget(target)
        scrollState.scrollTo(target)
    }

    /** 换页的时间进度 0..1 (线性; 位移与透明度各按自己的曲线换算). */
    private val progress = Animatable(0f)
    private val backdrop = Animatable(0f)
    private var active by mutableStateOf(false)
    private var backdropActive by mutableStateOf(false)
    private val swap = TvDetailsPageSwap(TV_DETAILS_PAGE_COUNT)

    /** 过渡进行中 (快照状态). */
    val isActive: Boolean get() = active

    /** 本轮换页从何时起步, 见 [isStepping]. */
    private var stepMark: TimeSource.Monotonic.ValueTimeMark? = null

    /** 距本轮闸开还有多久 (已开 = 0). 闸期间按的那一下据此**推迟**, 而不是丢掉, 见页面的 deferStep. */
    val stepRemaining: Duration
        get() = stepMark?.let { (TV_DETAILS_SWAP_STEP_MILLIS.milliseconds - it.elapsedNow()).coerceAtLeast(Duration.ZERO) }
            ?: Duration.ZERO

    /**
     * 本轮换页还没走够 ([TV_DETAILS_SWAP_STEP_MILLIS]), 不该接受下一次 —— 长按时"一页一页地走".
     *
     * **按时间而不是按 [active] 判**: active 在取消路径上不清 (见 [swapTo] 的注释), 拿它当闸一旦漏清就永久卡死导航.
     * 时间只会前进, 自愈.
     */
    val isStepping: Boolean get() = stepMark?.let { it.elapsedNow() < TV_DETAILS_SWAP_STEP_MILLIS.milliseconds } == true

    /**
     * 换页: 滚动量**直接跳**到 [target], 画面由图层补出过渡. 只由 [run] 调用 (单一写者).
     *
     * 被打断时不用 token 记账 —— [run] 用 collectLatest, 上一次的整个调用连同它的动画一起被取消.
     * 正因如此 [active] / [backdropActive] **只在正常走完时才清**: 取消路径上不清, 新一轮紧接着又置 true,
     * 中间不会漏出"一帧没有图层"的原位画面.
     */
    private suspend fun swapTo(fromPage: Int, page: Int, from: Int, target: Int) = coroutineScope {
        if (!transitions) {
            scrollState.tvDetailsScrollTo(target)
            return@coroutineScope
        }
        // 背景从此刻屏幕上的样子起 (上一次过渡还没走完就接着它的当前值)
        val backdropFrom = if (backdropActive) backdrop.value else backdropFor(from)
        val interruptedAt = if (active) progress.value else null
        peek?.begin(fromPage, page, interruptedAt)
        swap.begin(
            fromPage = fromPage,
            toPage = page,
            scroll = from,
            target = target,
            viewport = scrollState.viewportSize,
            rise = risePx,
            interruptedAt = interruptedAt,
            stillPage = if (peek?.crossing == true) TvDetailsSection.EPISODES.page else null,
        )
        // 先同步把进度归零, 再跳: 跳与"按进度画"在同一帧生效
        progress.snapTo(0f)
        backdrop.snapTo(backdropFrom)
        active = true
        backdropActive = true
        stepMark = TimeSource.Monotonic.markNow()
        scrollState.scrollTo(target)
        launch {
            val to = backdropFor(target)
            if (to < backdropFrom) {
                // 翻回首屏: 变亮与换页同时走完. 比换页晚的话, 页面停了还压着一层暗的
                backdrop.animateTo(to, tween(TV_DETAILS_SWAP_MILLIS, easing = LinearOutSlowInEasing))
            } else {
                // 离开首屏: 等卡片走过大半再变暗. 已经开始变暗的 (连着往下翻) 接着走, 不重新等
                if (backdropFrom <= 0f) delay(TV_DETAILS_BACKDROP_DIM_DELAY_MILLIS)
                backdrop.animateTo(to, tween(TV_DETAILS_BACKDROP_DIM_MILLIS, easing = LinearOutSlowInEasing))
            }
            backdropActive = false
        }
        progress.animateTo(1f, tween(TV_DETAILS_SWAP_MILLIS, easing = LinearEasing))
        active = false
    }

    /** 第 [index] 页的图层 (graphicsLayer 里调). 过渡没在跑时不动. */
    fun apply(index: Int, layer: GraphicsLayerScope) = with(layer) {
        if (!active || index < 0) return@with
        val u = progress.value
        translationY = scrollState.value - swap.scrollOf(index, u)
        if (!swap.slides(index)) {
            // 整轮都在屏外的页不淡: alpha < 1 的页会被提升成离屏层, 连屏外的部分整页画进层里. 保持不透明时它照常被滚动容器裁掉, 不画
            val shown = if (TvPolishFlags.pagerSkipOffscreen) shownFraction(index, size.height) else 1f
            if (shown <= 0f) return@with
            // 只露出一截的页: 逐条绘制乘透明度, 不为这一截建整页的离屏层
            if (shown < TV_HERO_SWAP_LAYER_MIN_SHOWN) compositingStrategy = TvModulateAlphaCompositing
        }
        alpha = swap.alphaOf(index, u)
    }

    /** 首屏侧边栏的图层: 它从翻回首屏的第一帧起就在, 跟着首屏的内容一起淡入, 否则会压在还没淡掉的那一页上. */
    fun applyRail(layer: GraphicsLayerScope) = with(layer) {
        if (!active) return@with
        compositingStrategy = TvModulateAlphaCompositing
        alpha = swap.alphaOf(TvDetailsSection.HERO.page, progress.value)
    }

    /** 露出来的那一截升到位了多少 (0 = 还在屏幕底边以下). */
    private val peekAppear = Animatable(if (peekShown) 1f else 0f)

    /** 选集页组合出来以后, 让卡片的上缘从屏幕底部升上来. */
    suspend fun showPeek() {
        // 刚组合出来的那两帧要排版、建卡、录绘制命令, 过了再起步
        repeat(2) { withFrameNanos { } }
        peekAppear.animateTo(1f, tween(TV_DETAILS_EPISODES_PEEK_APPEAR_MILLIS, easing = LinearOutSlowInEasing))
    }

    /** 选集卡那一行的图层: 停在首屏时挪到屏幕底部露出上缘并压暗, 首屏 ⇄ 选集页时在那里与自己的位置之间滑动. */
    fun applyCards(layer: GraphicsLayerScope) = with(layer) {
        val peek = peek ?: return@with
        val start = starts[TvDetailsSection.EPISODES.page].floatValue
        if (start.isNaN()) return@with
        // 露着上缘时卡片在选集页里的位置以下这么远
        val below = peekTravelPx + peekPx * (1f - peekAppear.value)
        val raised = when {
            active -> peek.raised(progress.value)
            scrollState.value == 0 -> 0f
            else -> 1f
        }
        if (raised >= 1f) return@with
        translationY = below * (1f - raised)
        // 选集页按首屏的滚动量摆着: 它的起点在屏幕顶下方 start 处, 补回去
        if (if (active) peek.atHero else scrollState.value == 0) translationY -= start
        // 逐条绘制乘透明度: 离屏图层只有这一行那么高, 聚焦框与放大的卡片会被裁掉
        compositingStrategy = TvModulateAlphaCompositing
        alpha = peek.cardsAlpha(raised)
    }

    /**
     * 选集页里卡片以外的内容的图层: 停在首屏时不显示, 首屏 ⇄ 选集页时原地淡入淡出.
     * [prewarming] = 趁画面静止在它自己的位置上以 1% 不透明度画两帧 (见真页 prewarmPage).
     */
    fun applyAroundCards(layer: GraphicsLayerScope, prewarming: Boolean) = with(layer) {
        val peek = peek ?: return@with
        val shown = when {
            active -> peek.aroundAlpha(progress.value)
            scrollState.value == 0 -> 0f
            else -> 1f
        }
        if (shown >= 1f) return@with
        // 逐条绘制乘透明度: 整块画进离屏图层的话, 第一次画的那一帧要停几十毫秒
        compositingStrategy = TvModulateAlphaCompositing
        val start = starts[TvDetailsSection.EPISODES.page].floatValue
        if (prewarming && !active && !start.isNaN()) {
            translationY = -start
            alpha = 0.01f
        } else {
            alpha = shown
        }
    }

    /**
     * 原地淡的第 [index] 页 (图层高 [height]) 露在屏上的比例, 见 [tvDetailsSwapShownFraction].
     * 页底取「起点 + 所需高度」, 首屏不是 PageSection、没有所需高度, 按起点 + 图层高. 起点没测到时按整页在屏上算.
     */
    private fun shownFraction(index: Int, height: Float): Float {
        val start = starts.getOrNull(index)?.floatValue ?: return 1f
        if (start.isNaN() || height <= 0f) return 1f
        val extent = extents[index].floatValue
        val bottom = (if (extent.isNaN()) start + height else start + extent) - swap.restScrollOf(index)
        return tvDetailsSwapShownFraction(bottom - height, height, scrollState.viewportSize.toFloat(), risePx)
    }

    /** 背景图的淡出进度 (覆盖按滚动量算的那份); 过渡没在跑时 null. */
    fun backdropProgress(): Float? = if (backdropActive) backdrop.value else null

    /**
     * 此刻**屏幕上**背景的淡出程度 —— 与 [backdropProgress] 的区别是没有过渡时回落到按滚动量算 (即 TvHeroBackdrop 的
     * 默认口径), 于是任何时刻都给得出一个真值. 缩回层拿它当起点, 见 `TvHeroZoomHandoff.Shrink.startFade`.
     */
    fun backdropFadeNow(): Float = if (backdropActive) backdrop.value else backdropFor(scrollState.value)

    private fun backdropFor(scroll: Int): Float = (scroll / backdropFadePx).coerceIn(0f, 1f)
}

/** 页数: hero 0 / 选集 1 / 角色制作 2 / 作品信息 + 关联 3 / 评价 4. */
private val TV_DETAILS_PAGE_COUNT = TvDetailsSection.entries.maxOf { it.page } + 1

/** 原地淡出 / 淡入的那一页带的位移: 只给一点方向感 (Prime Video 几乎不动). */
private val TV_HERO_SWAP_RISE = 24.dp

/** 原地淡的页露出不到这个比例时不建离屏层, 改逐条绘制乘透明度, 见 TvDetailsPager.apply. */
private const val TV_HERO_SWAP_LAYER_MIN_SHOWN = 0.5f

/**
 * 换页时原地淡的一页露在屏上的比例: 页顶在视口里的纵坐标 [top]、页高 [height], 途中至多上移 [rise].
 * 整个过程都碰不到视口 [0, [viewport]) = 0; 否则是静止位置露出的比例 —— 只在上移途中露出一点的页取 0.01 (要淡, 但不值得建离屏层).
 */
internal fun tvDetailsSwapShownFraction(top: Float, height: Float, viewport: Float, rise: Float): Float {
    if (height <= 0f || viewport <= 0f) return 0f
    val bottom = top + height
    if (bottom <= 0f || top - rise >= viewport) return 0f
    val shown = (minOf(bottom, viewport) - maxOf(top, 0f)).coerceAtLeast(0f) / height
    return shown.coerceIn(0.01f, 1f)
}

/** 放大期间羽化矩形越过图的边多画的屏幕像素: 盖住图边缘那一排半覆盖的像素 (见 TvHeroBackdrop). */
private const val TV_HERO_ZOOM_FEATHER_OUTSET_PX = 2f

/** 详情页停留超过这么久, 才把 hero 背景换成原图档加清 (见 [HeroBackdropSharpeningOverlay]). */
private val TV_HERO_SHARPEN_DWELL = 800.milliseconds

/**
 * 视频背景模式的遮罩层 (TV 播放器内嵌): 与 [TvHeroBackdrop] 的视觉规则对应, 但方向相反 ——
 * 那边是"擦除背景图露出页面底色", 这边没有图, 直接对下层视频画黑色渐变:
 * 首屏只压底部 (托住选集/文字区) + 左缘 (标题可读), 滚动后整屏渐进变暗.
 * 滚动值在 draw 阶段读取, 只触发重绘不触发重组.
 */
@Composable
private fun TvVideoBackgroundScrim(scrollState: ScrollState) {
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                // 基础整屏压暗: 首屏 (介绍页) 就是满屏文字, 视频原亮度下看不清
                drawRect(Color.Black.copy(alpha = TV_VIDEO_SCRIM_BASE_ALPHA))
                // 滚动后进一步变暗 (滚过 FADE_DISTANCE 后达到 基础 + 附加)
                val progress = (scrollState.value / HERO_BACKDROP_FADE_DISTANCE.toPx()).coerceIn(0f, 1f)
                if (progress > 0f) {
                    drawRect(Color.Black.copy(alpha = progress * TV_VIDEO_SCRIM_SCROLL_EXTRA_ALPHA))
                }
                // 底部渐变 (对应原版 backdrop 底部渐隐位置)
                drawRect(
                    brush = Brush.verticalGradient(
                        0.55f to Color.Transparent,
                        0.98f to Color.Black.copy(alpha = TV_VIDEO_SCRIM_BOTTOM_ALPHA),
                    ),
                )
                // 左缘 scrim: 浮在视频上的标题可读性 (同原版)
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = TV_VIDEO_SCRIM_LEFT_ALPHA),
                        0.55f to Color.Transparent,
                    ),
                )
            },
    )
}

/**
 * 视频背景遮罩: 首屏基础整屏压暗 (调大更暗, 文字更清晰但视频更不可见).
 *
 * 调这四个值前先算叠加: 四层都是画在一起的黑, 观感亮度是 `1-(1-a)(1-b)` 连乘, 不是各自的值.
 * 当前一档下: 首屏 0.38, 滚到底 0.48, 底缘 0.66 (滚动后 0.71), 左缘 0.66 —— 都还能透出画面.
 * 之前一档 (0.55/0.25/0.95/0.7) 的底缘叠到 0.98, 等于纯黑, 就是"底部几乎全黑"的来源.
 */
private const val TV_VIDEO_SCRIM_BASE_ALPHA = 0.38f

/** 视频背景遮罩: 滚动后在基础之上叠加的压暗量 (滚过 FADE_DISTANCE 后满额). */
private const val TV_VIDEO_SCRIM_SCROLL_EXTRA_ALPHA = 0.16f

/**
 * 视频背景遮罩: 底部渐变的最深处不透明度.
 *
 * 这层只为对齐独立页 backdrop 的底部渐隐 (那边下面是页面底色, 这边下面是视频),
 * 不承担可读性 —— 底部那点文字已经压在基础层上了, 所以可以给得比别处松.
 */
private const val TV_VIDEO_SCRIM_BOTTOM_ALPHA = 0.45f

/** 视频背景遮罩: 左缘渐变 (标题可读性) 的最深处不透明度. */
private const val TV_VIDEO_SCRIM_LEFT_ALPHA = 0.45f

/** 滚动多远后背景图淡到 [HERO_BACKDROP_MIN_ALPHA]. */
private val HERO_BACKDROP_FADE_DISTANCE = 300.dp

/**
 * 向下滚动后背景图保留的透明度 (不完全消失).
 *
 * 与底缘擦除叠乘: 滚下去之后底部那一带看到的图 ≈ 本值 × 未被擦掉的比例, 0.3 那档在深色主题里
 * 基本等于没有 (选集卡片以下整片近黑). 调大更亮但内容区背后更花.
 */
private const val HERO_BACKDROP_MIN_ALPHA = 0.42f

/**
 * 浅色主题下的 [HERO_BACKDROP_MIN_ALPHA]. 图淡在浅灰底上时, 图里的暗部成了中灰, 正好是深色字最难读的那一档亮度, 所以比深色淡.
 */
private const val HERO_BACKDROP_MIN_ALPHA_LIGHT = 0.3f

/** 页内导航时焦点下缘距屏幕下缘的最小可见余量: 露出后留出该余量. */
private val SECTION_ITEM_REVEAL_MARGIN = 24.dp

/**
 * 选集页之后额外留的空白: 让第二页底部不露出"角色"标题.
 *
 * 同 [TV_LAST_PAGE_LEAD_GAP], 它**不是**实际推动的量: Spacer 进 Column 后两侧各摊一份区块间距,
 * 所以实际推动 = 本值 + 24, 最小推动量就是 24dp (本值取 0 时).
 * 实测"角色"标题原本在 524..540 (露出 16dp), 取 8 => 推 32 => 落到 556, 留 16dp 余地.
 */
private val TV_EPISODES_PAGE_TRAIL_GAP = 8.dp

/**
 * 末页之前额外留的空白: 让上一页底部只露出"评价"标题, 既不露半截评论卡, 也不让标题贴死在屏幕底缘.
 *
 * 注意它**不是**标题实际下移的量: Spacer 是 Column 的子项, 两侧各自还摊到一份区块间距 (24dp),
 * 所以实际下移 = 本值 + 24.
 *
 * 标定 (2026-09-15 实测, 圆头像 112dp 那一版: 标题原位 452dp, 标题高 24, 标题到卡片 TV_REVIEW_HEADER_GAP = 16):
 * 取 24 => 实际下移 48 => 标题落在 500..524.
 *
 * **圆头像换回 Apple 的 130dp 之后重新标定**: 两排各高 18dp, 原位被推到 488; 两排之间收窄 8dp
 * (TV_PEOPLE_ROW_GAP) 抵回来一点 => 原位 480. 于是本值取 0 (只剩 Spacer 摊到的那份 24dp):
 * 标题落在 504..528, 下方留 12dp; 评论卡上沿在 504 + 24 + 16 = 544, 仍在 540dp 视口之外, 一条边不露.
 * 再往这一页加东西就会把标题挤出屏幕 (用户 2026-09-15: "第三页的评价的字不见了").
 */
private val TV_LAST_PAGE_LEAD_GAP = 0.dp

/**
 * 角色排与制作人员排之间的间距 (只在独立页的第三页用, 比常规区块间距 24dp 窄).
 *
 * 这一页是整个详情页最挤的一页: 两排 lockup 各 130 + 40 = 170dp, 加两个标题行与间距已经 432dp,
 * 还要给下一页的"评价"标题留出露头的位置. 见 [TV_LAST_PAGE_LEAD_GAP] 的标定.
 */
private val TV_PEOPLE_ROW_GAP = 16.dp

/** 选集整页 (标题+简介+封面+轮播) 到位后距屏幕上/下边缘的空隙. */
private val EPISODES_PAGE_VERTICAL_MARGIN = 24.dp


/**
 * 选集整页"上半简介 + 轮播"这层相对整页高度的收窄量: 收窄吃掉简介文字下方留白 (文字顶对齐
 * 不动), 把轮播及其后区块整体上移. 调大上移更多, 0 则恢复占满整页. 不影响封面 (按原整页高算).
 *
 * 16 -> 28dp (用户 2026-09-17: 简介文字离选集卡太远). 同一轮里展开按钮挪到了正文末行右边
 * (见 TvTruncatedSummary 的 expandOnLastLine), 正文底内边距那 8dp 也还给了文字 —— 两处合起来
 * 文字与卡片之间收掉约一行. **这是这一页唯一该动的旋钮**: 内嵌介绍页的简介与标签之间是另一套
 * 标定 (TV_EMBEDDED_SUMMARY_HEIGHT), 别跟着一起改.
 */
private val EPISODES_PAGE_CONTENT_LIFT = 28.dp

/** 选集页里卡片行的高度 (轮播默认的卡片高). */
private val TV_DETAILS_EPISODE_CARD_HEIGHT = 144.dp

/**
 * 选集卡从首屏底部露出上缘的位置到选集页里的位置要走多远. 卡片行贴在选集页内容的最下缘:
 * 离屏幕底 = 页下边距 + [EPISODES_PAGE_CONTENT_LIFT] + 卡片高; 露着上缘时离屏幕底 = [TV_DETAILS_EPISODES_PEEK_HEIGHT].
 */
private val TV_DETAILS_EPISODES_CARDS_TRAVEL =
    EPISODES_PAGE_VERTICAL_MARGIN + EPISODES_PAGE_CONTENT_LIFT + TV_DETAILS_EPISODE_CARD_HEIGHT - TV_DETAILS_EPISODES_PEEK_HEIGHT

/**
 * 选集整页右侧竖版封面高度占整页高度的比例. 封面锚定右上, 超出"标题+简介"区的部分
 * 向下延伸到聚焦集小标题/简介右侧 (这些文字均以封面宽收右边界, 不会被盖住).
 */
private const val TV_EPISODES_COVER_HEIGHT_FRACTION = 0.6f

/** Hero 主操作按钮的圆角: 比 M3 默认胶囊更尖. */
private val TV_BUTTON_SHAPE = RoundedCornerShape(8.dp)

/**
 * 圆钮 (收藏 / 选集 / 在 Bangumi 打开) 的容器直径: M3 extra-small icon button 规格
 * (32dp 容器 / 20dp 字形, 见 [TV_ICON_GLYPH_SIZE]), 与左缘侧边栏图标按钮同尺寸.
 * 聚焦填充即容器本身.
 */

/** Hero 中列左侧 (统计+连载) 的高度: 与左列 "圆钮行 (44dp) + 间距 (10dp) + 播放按钮 (38dp)" 一致. */
private val TV_HERO_MIDDLE_HEIGHT = TV_CAPSULE_SIZE + 10.dp + 38.dp

// ===== 信息带中列对齐手动微调 (在几何对齐基础上的修正量; 正值向下移, 负值向上移) =====

/** 连载信息 (两行整体) 相对左列三圆钮中心的垂直微调. */
private val TV_AIRING_ALIGN_TRIM = -10.dp

/** 统计数字 (两行整体) 相对播放按钮中心的垂直微调. */
private val TV_STATS_ALIGN_TRIM = -10.dp

/** 标签墙 (整体) 相对左列按钮块 (圆钮行+播放按钮) 整体中心的垂直微调. */
private val TV_TAGS_ALIGN_TRIM = -8.dp

/**
 * 信息带按钮玻璃底的墨色浓度.
 *
 * 信息带所在的背景图底部区域已渐隐、露出 surface 色的页面背景 (见 [TvHeroBackdrop]),
 * 因此按钮底色以 onSurface 为墨色加此透明度: 暗色主题为白色半透明,
 * 浅色主题自动变为深色半透明; 配合不透明 onSurface 内容色, 任意主题下均清晰.
 */
private const val TV_GLASS_ALPHA = GLASS_CONTAINER_ALPHA

/** 阅读模式等大面积底色再减淡一档, 避免大块墨色压住文字. */
private const val TV_GLASS_READING_ALPHA = 0.03f

/**
 * 简介块右侧为阅读模式滚动条预留的宽度. 截断态与阅读态都预留 —— 两种模式文字宽度
 * 完全一致, 换行/每行字数不变 (阅读态视口的整行量化也依赖两态排版一致).
 */
private val TV_READING_SCROLLBAR_RESERVE = 12.dp

/** 阅读模式每次按键滚动的动画时长 (ms): 越小滚得越快. */
private const val TV_READING_SCROLL_ANIM_MS = 120

/** TV 详情页玻璃底色, 见 [glassContainerColor] (选集卡片也用它, 所以放在了 ui-foundation). */
@Composable
private fun tvGlassColor(alpha: Float = TV_GLASS_ALPHA): Color = glassContainerColor(alpha)

/** 按钮聚焦时主色填充的不透明度: 留一点透明让背景透出来, 不至于一块实心色块. */

/**
 * 收藏圆钮: 平时只显示当前收藏状态的图标, 聚焦时横向展开状态文字.
 * 点击弹出五态收藏菜单 (DropdownMenu), 第一项同长按海报的菜单是「订阅 / 取消订阅」; 设为"看过"时弹出"同时标记所有剧集"对话框.
 */
@Composable
private fun TvCollectionCapsule(
    presentation: EditableSubjectCollectionTypeState.Presentation,
    actions: SubjectCollectionTypeEditActions,
    subjectId: Int,
    title: String,
    modifier: Modifier = Modifier,
) {
    EditableSubjectCollectionTypeDialogsHost(presentation, actions)
    // 展开状态由调用方持有 (上游 #3372 起)
    var dropdownExpanded by remember { mutableStateOf(false) }
    val type = presentation.selfCollectionType
    val action = remember(type) { SubjectCollectionActionsForCollect.find { it.type == type } }
    // 重温中显示「重温中」, 菜单里不勾在看 (见 TvSubjectRewatch)
    val rewatch = rememberTvSubjectRewatch(subjectId)
    Box(modifier) {
        TvCapsuleButton(
            // 更新进行中忽略点击但保持可聚焦: enabled=false 会让按钮失去焦点能力, 焦点会飞走
            onClick = { if (!presentation.isSetSelfCollectionTypeWorking) dropdownExpanded = true },
            icon = { if (rewatch.rewatching) TvRewatchIcon() else action?.icon?.invoke() },
            label = {
                if (rewatch.rewatching) {
                    TvRewatchingLabel()
                } else if (type == UnifiedCollectionType.NOT_COLLECTED) {
                    action?.title?.invoke()
                } else {
                    Text(renderCollectionTypeAsCurrent(type), softWrap = false)
                }
            },
        )
        val scope = rememberCoroutineScope()
        val toaster = LocalToaster.current
        val hereFlow = LocalTvSubscribeFlow.current
        EditCollectionTypeDropDown(
            currentType = if (rewatch.rewatching) null else type,
            expanded = dropdownExpanded,
            onDismissRequest = { dropdownExpanded = false },
            onClick = {
                scope.launch {
                    hereFlow.changeCollectionHere(subjectId, title, toaster) { actions.setSelfCollectionType(it.type) }?.let(toaster::showLoadError)
                }
            },
            // 订阅详情 (单独一页) 只从这里进 (长按海报、播放器的收藏钮不出)
            leadingItems = { TvSubscribeMenuItem(subjectId, title, onDismissRequest = { dropdownExpanded = false }) },
            trailingItems = { TvRewatchMenuItem(rewatch, type, onDismissRequest = { dropdownExpanded = false }) },
        )
    }
}

/**
 * Hero 主操作 (播放) 按钮: 玻璃底圆角矩形, ▶ 图标 + 文字居中,
 * 聚焦时填充主题主色 (动态主题下即封面取色). 当前要播的集有播放进度时,
 * 按钮正下方画一条与按钮同宽的细进度条 (在按钮外部, 不随聚焦反色).
 *
 * [onLongPress] 非 null 时支持长按确认键 (按住到阈值即触发, 不等松开): 详情页用来
 * 跳到当前集的选集卡片. 此时短按的点击改在 KeyUp 触发 (确认键全部在 preview 层消费).
 */
@Composable
private fun TvPlayButton(
    state: SubjectProgressState,
    onPlay: () -> Unit,
    playProgress: Float?,
    modifier: Modifier = Modifier,
    /** 作用于按钮本体 (如 focusRequester); [modifier] 作用于"按钮 + 进度条"整体. */
    buttonModifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    /** 按钮所在的首屏此刻已不是显示页 (焦点翻进了下一页). */
    leavingHero: () -> Boolean = { false },
    /** 按下时分集还没出来, 正在等 (见 [TvPlayEpisodesGate]): 图标换成转圈. */
    waiting: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val onSurface = MaterialTheme.colorScheme.onSurface
    // 返回本页 (如从播放器回来) 的落点多半就是它: 组合出来的头几帧里拿到焦点时当场填色, 不先画成玻璃底再渐变过去.
    // 翻离首屏时也当场到位: 整页正在淡出, 渐变看不出来, 却要在换页那几帧里逐帧重组重画这颗按钮.
    // 派生状态: 失焦以后显示页每翻一页都变, 只有"离没离开首屏"翻转时才重组本按钮
    val landing by rememberTvFocusLandingWindow()
    val leaving by remember(leavingHero) { derivedStateOf { !focused && leavingHero() } }
    val containerColor by animateColorAsState(
        if (focused) MaterialTheme.colorScheme.primary.copy(alpha = TV_FOCUSED_CONTAINER_ALPHA)
        else tvGlassColor(),
        if (landing || leaving) snap() else spring(),
    )
    val contentColor by animateColorAsState(
        if (focused) MaterialTheme.colorScheme.onPrimary else onSurface,
        if (landing || leaving) snap() else spring(),
    )
    // 长按 (同选集网格/排序格, 共用实现见 tvLongPressKey): 按住到阈值立即触发跳转 (不等松开),
    // 残余按键由目标卡片吞掉 (不是从它起手的手势, 它的 tvLongPressKey 不计数不派发).
    Column(modifier) {
        Surface(
            onClick = onPlay,
            modifier = buttonModifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .then(
                    if (onLongPress == null) {
                        Modifier
                    } else {
                        Modifier.tvLongPressKey(onLongPress = onLongPress, onShortPress = onPlay)
                    },
                )
                .tvTouchFocusOnTap(),
            shape = TV_BUTTON_SHAPE,
            color = containerColor,
            contentColor = contentColor,
        ) {
            TvPlayButtonLabel(state, waiting)
        }
        val progress = playProgress?.coerceIn(0f, 1f)
        if (progress != null && progress > 0f && progress < 1f) {
            Box(
                Modifier
                    // 进度条嵌在按钮底边内侧 (负偏移整条叠上按钮, 条的下缘与按钮下缘重合);
                    // 不占布局高度 (layout 高度上报 0):
                    // 信息带三列底对齐, 左列底必须恒为播放按钮底 —— 若进度条占高度,
                    // 有观看进度的条目左列会多出高度, 中列所有中心对齐整体歪掉
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, 0) {
                            placeable.place(0, -placeable.height)
                        }
                    }
                    .fillMaxWidth()
                    // 两端缩进按钮圆角半径: 条长 = 按钮底边未被圆角削掉的直线段
                    .padding(horizontal = 8.dp)
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(onSurface.copy(alpha = 0.25f)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress)
                        .background(onSurface),
                )
            }
        }
    }
}

/**
 * [TvPlayButton] 的 ▶ 图标 + 文字. 单独成组件: 文字要查十几条字符串资源 ([rememberSubjectStatusStrings]),
 * 按钮聚焦 / 失焦变色的那几次重组不连带重查.
 */
@Composable
private fun TvPlayButtonLabel(state: SubjectProgressState, waiting: Boolean) {
    val strings = rememberSubjectStatusStrings()
    Row(
        // 文字 titleMedium (行高 24sp) 配 38dp 高: 文字与上下边界各留 7dp,
        Modifier.height(38.dp).fillMaxWidth().padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
    ) {
        if (waiting) {
            // 与图标同占 24dp, 按钮宽度不变
            CircularProgressIndicator(Modifier.size(24.dp).padding(4.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
        } else {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
        }
        Text(
            state.buttonText(strings),
            style = MaterialTheme.typography.titleSmall,
            softWrap = false,
        )
    }
}

/**
 * Hero 首屏内容 (滚动列内): 标题浮于背景图上 (字色与图左的遮罩按主题分, 见 [rememberTvDetailsHeroTextStyle]);
 * 其余 (元数据 / 评分 / 简介 / 主操作) 下沉到图的底部渐变区自成一段. 背景图见 [TvHeroBackdrop].
 */
@Composable
private fun TvHeroBlock(
    state: SubjectDetailsState,
    info: SubjectInfo,
    selfInfo: SelfInfoUiState,
    onPlay: (episodeId: Int) -> Unit,
    onClickLogin: () -> Unit,
    horizontalPadding: Dp,
    /** 作用于 Hero 区主操作按钮 (播放) 本体: 页面挂 HERO_PLAY 锚点请求器与到位确认. */
    primaryButtonModifier: Modifier,
    /** 信息带中列内容 (收藏统计/标签墙/连载信息), 由调用方注入 (需要页面级状态). */
    middleColumn: @Composable RowScope.() -> Unit = {},
    /** 是否有全屏横版背景图. 无图时标题用主题色, 且在右侧展示竖版封面. */
    hasBackdrop: Boolean,
    onCoverImageSuccess: (AniImageLoadSuccess) -> Unit,
    modifier: Modifier = Modifier,
    /** 当前要播的集的播放进度 (0..1), 无记录为 null; 播放按钮底部进度条用. */
    playProgress: Float? = null,
    /** 播放按钮长按 (按住确认键到阈值) 的动作; 详情页传"跳到当前集的选集卡片". */
    onLongPressPlay: (() -> Unit)? = null,
    /** 收藏钮右侧的"选集"圆钮 (含锚定其下的网格菜单), 由调用方注入. */
    episodeGridCapsule: @Composable () -> Unit = {},
    /** 选集之后的「订阅详情」圆钮 (订阅着时出), 由调用方注入 (回程落点挂在页面的调度器上). */
    subscribeDetailCapsule: @Composable () -> Unit = {},
    /** 作用于「反馈」圆钮: 「订阅详情」圆钮不在了时它接替那个位置, 回程落点挂在页面的调度器上. */
    feedbackModifier: Modifier = Modifier,
    /** 展示用简介 (Bangumi 全外文时已替换为 TMDB 中文); 默认用原文. */
    displaySummary: String = info.summary,
    /** 作用于大标题本体: 放大转场时从列表页的位置平移过来 (见 tvHeroZoomTitleShift). */
    titleModifier: Modifier = Modifier,
    /** 放大转场的会话 (与 [titleModifier] 同一个): 浅色主题下标题途中由列表页的黑字淡成白字 (见 [TvHeroTransitionTitle]). */
    titleSession: TvHeroZoomHandoff.Session? = null,
    /** 标题 logo (见 [TvHeroTitleLogo]): 有背景图时代替文字标题, 这时首屏不放原名 (挪到第二页). [titleModifier] 挂到 logo 上. */
    titleLogo: TmdbTitleLogo? = null,
    /** 首屏背景图的地址 (logo 按它判颜色, 见 [TvHeroTitleLogo]); 还没定为 null. */
    titleLogoBackdropUrl: String? = null,
    /**
     * 标题之外的东西 (副标题 / 信息带整条: 圆钮、播放按钮、标签墙、评分) 要不要组合: 放大转场到位前 false —— 标题
     * 要第一帧就在 (从列表页的位置平移过来), 其余全部延后, 首帧只有一个 Text. 块高由外层钉死 (heroHeight), 标题
     * 顶对齐, 信息带在不在都不挪它. 播放按钮晚组合没关系: 落点请求悬挂着, 锚点一出现就落 (TvFocusScope).
     */
    bodyComposed: Boolean = true,
    /** [bodyComposed] 管的那些怎么出现, 见 [TvDetailsBodyRise]. */
    bodyRise: TvDetailsBodyRise,
    /** 首屏此刻已不是显示页 (焦点翻进了下一页): 播放按钮的失焦变色当场到位, 见 [TvPlayButton]. */
    leavingHero: () -> Boolean = { false },
) {
    val uiState by state.uiState.collectAsStateWithLifecycle()
    // 连载信息按 TMDB 改成已开播时, 按钮文字跟着改 (见 rememberTmdbAiringLabelState); 要播哪一集不变
    val subjectProgressState = state.rememberTmdbSubjectProgressState(uiState)
    Column(modifier.fillMaxWidth().padding(start = horizontalPadding)) {
        // 上半区: 左 = 标题 (有背景图时浮于图上); 右 = 无横版图时的竖版封面,
        // 高度正好撑满 "顶栏按钮之下、信息带之上", 随内容滚出屏幕
        Row(Modifier.weight(1f).fillMaxWidth().padding(end = horizontalPadding)) {
            Column(
                Modifier.weight(1f).padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // 白色标题浮于背景图上, 图亮部会看不清: 加柔和黑色阴影兜底 (深色图左另压一层黑, 见 tvHeroBackdropTreatment)
                val heroText = rememberTvDetailsHeroTextStyle()
                val titleShadow = if (hasBackdrop) heroText.shadow else null
                var logoFailed by remember(titleLogo) { mutableStateOf(false) }
                val shownLogo = titleLogo?.takeIf { hasBackdrop && !logoFailed }
                val showsLogo = shownLogo != null
                if (shownLogo != null) {
                    TvHeroTitleLogo(
                        shownLogo,
                        backdropUrl = titleLogoBackdropUrl,
                        listLook = titleSession?.takeIf { it.titleBounds != null }?.titleLogoLook,
                        detailsLook = { tvHeroZoomLogoLook(titleSession) },
                        onFailed = { logoFailed = true },
                        logoModifier = titleModifier,
                    )
                } else {
                    TvHeroTransitionTitle(
                        info.tvTitle(),
                        color = if (hasBackdrop) heroText.title else MaterialTheme.colorScheme.onSurface,
                        shadow = titleShadow,
                        listColor = heroText.listTitle.takeIf { hasBackdrop && titleSession?.titleBounds != null },
                        detailsLook = { tvHeroZoomTitleLook(titleSession) },
                        modifier = titleModifier,
                    )
                }
                val secondaryName = info.tvSecondaryName()
                if (bodyComposed && !showsLogo && secondaryName != null) {
                    Text(
                        secondaryName,
                        Modifier.tvDetailsBodyRise(bodyRise, shift = false),
                        style = MaterialTheme.typography.bodyMedium.copy(shadow = titleShadow),
                        color = if (hasBackdrop) heroText.subtitle else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (bodyComposed && !hasBackdrop && displaySummary.isNotBlank()) {
                    // 无横版图时标题下方较空: 简介填进来, 放不下省略;
                    // 完整简介看"作品信息"子页面 (此时信息带入口只显示标签, 不重复文字)
                    Text(
                        displaySummary,
                        Modifier.weight(1f, fill = false).padding(top = 8.dp, bottom = 16.dp)
                            .tvDetailsBodyRise(bodyRise, shift = false),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!hasBackdrop) {
                TvDetailsCoverImage(
                    info.imageLarge,
                    info.subjectId,
                    Modifier
                        .fillMaxHeight()
                        .padding(bottom = 16.dp)
                        .aspectRatio(COVER_WIDTH_TO_HEIGHT_RATIO)
                        .clip(RoundedCornerShape(16.dp)),
                    onSuccess = onCoverImageSuccess,
                )
            }
        }

        // 信息带: 左 = 圆钮行 / 播放按钮 上下两行; 中 = 统计+标签墙+连载信息;
        // 右 = 完整评分区. 三列底部对齐 (标签墙底缘与评分底缘齐平, 信息带整体贴底的延续).
        // 列间距显式控制 (不用 spacedBy): 左↔中 24; 中↔右 12 —— 标签墙右缘外扩一档,
        // FlowRow 换行的锯齿空白不至于叠上整份间距显得中右之间空一条
        if (bodyComposed) Row(
            Modifier.fillMaxWidth().padding(end = horizontalPadding).tvDetailsBodyRise(bodyRise),
            verticalAlignment = Alignment.Bottom,
        ) {
            // 左列整体提层: 圆钮聚焦时上方浮现的文字标签要盖在上方内容之上.
            // IntrinsicSize.Max: 播放按钮 fillMaxWidth 后与上方"圆钮行 + 连载信息"等宽.
            Column(
                Modifier.zIndex(1f).width(IntrinsicSize.Max),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 上: 圆钮行 — 收藏 + 选集 + 订阅详情 (订阅着时) + 反馈.
                // 间距 8dp: M3 图标按钮排布的标准相邻间距 (容器即聚焦填充, 不会互相贴上)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selfInfo.isSessionValid == false) {
                        // 未登录: 圆钮显示"收藏"图标, 聚焦浮现登录提示, 点击进登录页
                        TvCapsuleButton(
                            onClick = onClickLogin,
                            icon = { SubjectCollectionActions.Collect.icon() },
                            label = {
                                Text(stringResource(Lang.subject_details_login_to_collect), softWrap = false)
                            },
                        )
                    } else {
                        TvCollectionCapsule(uiState.collectionTypeEdit, state, state.subjectId, uiState.displayName)
                    }
                    // 选集快速跳转 (圆钮 + 下拉网格), 样式与相邻圆钮一致
                    episodeGridCapsule()
                    subscribeDetailCapsule()
                    // 反馈: 标题 logo 不对 / 对应的作品不对 (见 TvSubjectFeedbackDialog)
                    var feedbackOpen by remember { mutableStateOf(false) }
                    TvCapsuleButton(
                        onClick = { feedbackOpen = true },
                        icon = { Icon(Icons.Outlined.Feedback, contentDescription = null) },
                        label = { Text(stringResource(Lang.subject_details_tv_feedback), softWrap = false) },
                        // 弹窗是独立窗口, 关掉后焦点还回这颗钮
                        modifier = Modifier.restoreFocusAfter(feedbackOpen).then(feedbackModifier),
                    )
                    if (feedbackOpen) {
                        TvSubjectFeedbackDialog(info.subjectId, info.displayName, info.name) { feedbackOpen = false }
                    }
                }
                // 下: 播放按钮 (下方带播放进度条), 宽度与列同宽
                // (IntrinsicSize.Max: 取"圆钮行 / 按钮文字固有宽"中较大者).
                // offset 微微上移 (纯视觉, 不占布局, 周围组件与三列底对齐的几何全部不动)
                // 分集还没出来时按下去等分集, Bangumi 一集都没录时弹说明而不是没反应 (见 TvPlayEpisodesGate)
                val playGate = rememberTvPlayEpisodesGate(
                    state,
                    loaded = !uiState.isPlaceholder,
                    hasEpisodes = uiState.episodeListUiState.allEpisodes.isNotEmpty(),
                    episodeIdToPlay = subjectProgressState.episodeIdToPlay,
                    onPlay = onPlay,
                )
                val playDialog = playGate.dialog
                TvPlayButton(
                    subjectProgressState,
                    onPlay = playGate::press,
                    playProgress = playProgress,
                    modifier = Modifier.fillMaxWidth().offset(y = (-4).dp),
                    // 弹窗是独立窗口, 关掉后焦点还回播放键
                    buttonModifier = primaryButtonModifier.restoreFocusAfter(playDialog != null)
                        .onFocusChanged { if (!it.isFocused) playGate.cancel() },
                    onLongPress = onLongPressPlay,
                    leavingHero = leavingHero,
                    waiting = playGate.waiting,
                )
                if (playDialog != null) {
                    TvSubjectNoEpisodesDialog(
                        fetchFailed = playDialog == TvPlayEpisodesOutcome.FETCH_FAILED,
                        onDismiss = playGate::dismissDialog,
                    )
                }
            }
            middleColumn()
            // 右: 评分区 — 分布直方图在上, 评分摘要在下. IntrinsicSize.Max 取两者固有宽度的
            // 较大值: 直方图不会小于自身最小宽度 (压窄会让 "10" 标签折行), 摘要更宽时直方图拉伸同宽
            // 居中: 列宽 = 两者中较宽者 (IntrinsicSize.Max), 窄的一个水平居中 ——
            // 直方图与评分摘要的水平中心对齐
            Column(
                Modifier.padding(start = 12.dp).width(IntrinsicSize.Max),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RatingHistogram(
                    info.ratingInfo,
                    Modifier.fillMaxWidth(),
                    barHeight = 36.dp,
                )
                // 直方图紧贴下方评分: 无额外间距 (直方图自身与刻度行间已有 6dp)
                // 只认"自己打开的那次"评分弹窗: 同一个 state 也挂在「查看全部」评论里的写评价上,
                // 不分辨来源的话从那边打开、关闭后焦点会被这里抢过来
                val ratingSource = remember { Any() }
                SubjectRatingSummary(
                    info.ratingInfo,
                    // 评分弹窗关掉之后焦点还回本按钮 (弹窗是独立窗口, 关掉后不保证还回来)
                    Modifier.restoreFocusAfter(uiState.rating.isEditingFrom(ratingSource)),
                    onClick = { state.requestEditRating(ratingSource) },
                )
            }
        }
    }
}

/**
 * 播放器内嵌变体的介绍页 (整屏吸附区块, 首屏), 左右两列:
 * - 左列 (定宽): 海报 / 收藏统计 / 评分 (直方图 + 摘要), 自上而下排满;
 * - 右列 (自适应): 标题(+原名) / 连载信息 / 简介 (阅读模式) / 标签墙 (占满简介与
 *   评论之间的空间, 整列宽) / 评论预览 (贴页底, 与下边界留正常空隙).
 *
 * 无任何操作按钮 (播放/选集/收藏/缓存/外链全部由播放器控制栏承担), 本页只展示内容.
 * 简介块带"暂无信息"兜底恒可聚焦, 是本页的保底焦点目标 (也是 EPISODES_SUMMARY
 * 锚点在内嵌变体的挂载点: 进入焦点落在这里).
 */
@Composable
private fun TvEmbeddedHeroPage(
    state: SubjectDetailsState,
    info: SubjectInfo,
    displaySummary: String,
    comments: LazyPagingItems<UIComment>,
    commentCount: Int?,
    onShowComments: (initialFocusIndex: Int) -> Unit,
    /** 正片话数, 进简介全文弹窗的底行元信息; 没有分集时为 null. */
    mainEpisodeCount: Int?,
    /** 简介全文弹窗里的「打开详情页」: 播放器里回到这部自己的详情页 (相关推荐只能进别的条目). */
    onOpenDetailsPage: () -> Unit,
    /** 跨区块导航路由: 本页上缘 (回播放器选集条) 与下缘 (关联条目区) 的按键接线全走它. */
    sectionNav: TvDetailsSectionNav,
    onClickTag: (Tag) -> Unit,
    browseMode: Boolean,
    onBrowseModeChange: (Boolean) -> Unit,
    focusedTagIndex: Int,
    onFocusedTagIndexChange: (Int) -> Unit,
    restorePending: Boolean,
    onRestoreConsumed: () -> Unit,
    anchors: TvFocusScope,
    wallRestoreIndex: Int,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val uiState by state.uiState.collectAsStateWithLifecycle()
    // 标签墙摆位: 顶边 = 简介正文排满时末行底边 + TV_EMBEDDED_TAGS_GAP. 各量都是常量或按字体直接排出来的,
    // 第一帧就定, 不等别的区块布局 (「评价」是分页数据, 晚到; 按它的位置摆的话它一出现标签墙就跳)
    val summaryTextBottomPx = embeddedSummaryMaxLinesBottomPx()
    val tagsWallOffsetPx = with(LocalDensity.current) {
        (summaryTextBottomPx + TV_EMBEDDED_TAGS_GAP.toPx() -
                (TV_EMBEDDED_SUMMARY_HEIGHT + TV_EMBEDDED_COLUMN_SPACING).toPx()).roundToInt()
    }
    Row(
        modifier.fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .padding(top = 8.dp)
            // 页内焦点向上越界 (简介/评分等顶部元素再按上, 页内没有更高的目标) 时
            // 回到播放器选集条; 页内的向上移动 (标签→简介等) 不触发.
            // 兜底钩子 (设备上不总触发): 主路径是下方左列/简介块的按键拦截
            .focusProperties {
                onExit = {
                    if (requestedFocusDirection == FocusDirection.Up &&
                        sectionNav.moveUp(TvDetailsSection.HERO)
                    ) {
                        cancelFocusChange()
                    }
                }
            }
            // 左右键在本页走完并消费: 播放器里没有侧边栏, 左右到头 (左列评分再按左、右缘再按右) 就停住. 不吞的话按键交给
            // Android 的 FocusFinder, 它按屏幕位置挑中下一页原生关联条目行里的卡, 焦点跳出本页
            .tvContainHorizontalKeys()
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        // 左列: 海报 / 收藏统计 / 评分.
        // 列内唯一焦点元素是评分摘要 (上方海报/统计不可聚焦): 按上直接回播放器选集条
        // (按键拦截比 focusProperties.onExit 钩子可靠, 与简介块同一套路)
        Column(
            Modifier.width(TV_EMBEDDED_LEFT_COLUMN_WIDTH)
                .tvSectionEdge(sectionNav, TvDetailsSection.HERO, up = true),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (info.imageLarge.isNotBlank()) {
                TvDetailsCoverImage(
                    info.imageLarge,
                    info.subjectId,
                    Modifier.fillMaxWidth()
                        .aspectRatio(COVER_WIDTH_TO_HEIGHT_RATIO)
                        .clip(RoundedCornerShape(16.dp)),
                )
            }
            // 三个统计单元均匀摊开, 首末单元与海报左右边界对齐;
            // 文字大小由 TV_EMBEDDED_STATS_TEXT_SCALE 统一缩放 (数字与小字同步)
            TvCompactStatsRow(
                info.collectionStats,
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                textScale = TV_EMBEDDED_STATS_TEXT_SCALE,
            )
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RatingHistogram(
                    info.ratingInfo,
                    Modifier.fillMaxWidth(),
                    barHeight = 36.dp,
                )
                // 直方图紧贴下方评分: 无额外间距 (直方图自身与刻度行间已有 6dp)
                val ratingSource = remember { Any() }
                SubjectRatingSummary(
                    info.ratingInfo,
                    Modifier.restoreFocusAfter(uiState.rating.isEditingFrom(ratingSource))
                        // 没有评价时从关联条目按上的落点 (见页面的 anchorFromBelow)
                        .tvFocusAnchor(anchors, TvDetailsFocusAnchor.EMBEDDED_RATING),
                    onClick = { state.requestEditRating(ratingSource) },
                )
            }
        }
        // 右列: 标题 / 连载信息 / 简介 / 标签墙
        Column(
            Modifier.weight(1f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(TV_EMBEDDED_COLUMN_SPACING),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    info.tvTitle(),
                    style = MaterialTheme.typography.headlineLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val secondaryName = info.tvSecondaryName()
                if (secondaryName != null) {
                    Text(
                        secondaryName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // 连载信息行 (标题与简介之间)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    renderSubjectSeason(info.airDate),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                AiringLabel(
                    state.rememberTmdbAiringLabelState(uiState),
                    style = MaterialTheme.typography.titleSmall,
                    progressColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TvTruncatedSummary(
                displaySummary.ifBlank { stringResource(Lang.subject_details_no_summary) },
                dialogTitle = info.tvTitle(),
                // 与独立页的简介弹窗同样带上撤掉的「作品信息」(别名进正文末尾, 放送日期与话数进底行):
                // 这些内容现在**只在这个弹窗里**, 内嵌变体不给的话就彻底够不到了 (用户 2026-09-17)
                dialogExtra = subjectAliasesText(info),
                dialogMeta = subjectMetaLine(info, mainEpisodeCount),
                dialogActionLabel = stringResource(Lang.subject_details_tv_open_details_page),
                onDialogAction = onOpenDetailsPage,
                modifier = Modifier.height(TV_EMBEDDED_SUMMARY_HEIGHT).fillMaxWidth(),
                // 展开按钮是本页顶部唯一焦点目标 (HERO 段落的落点 + 进页初始焦点):
                // 简介短到不截断也必须渲染, 否则内嵌介绍页进去没有焦点
                alwaysShowExpand = true,
                // EPISODES_SUMMARY 锚点 (内嵌变体挂载点) + 到位确认
                expandModifier = Modifier.tvFocusAnchor(
                    anchors,
                    TvDetailsFocusAnchor.EPISODES_SUMMARY,
                ),
                // 按钮是页面顶部焦点元素: 按上回播放器选集条; 无出口时不传 (交回空间搜索)
                onNavigateUp = if (sectionNav.canMoveUp(TvDetailsSection.HERO)) {
                    { sectionNav.moveUp(TvDetailsSection.HERO) }
                } else null,
            )
            // 标签墙: 占满简介与评论区之间的全部剩余空间 (整列宽)
            TvHeroTagsWall(
                tags = info.tags,
                onClickTag = onClickTag,
                browseMode = browseMode,
                onBrowseModeChange = onBrowseModeChange,
                focusedTagIndex = focusedTagIndex,
                onFocusedTagIndexChange = onFocusedTagIndexChange,
                restorePending = restorePending,
                onRestoreConsumed = onRestoreConsumed,
                anchors = anchors,
                wallRestoreIndex = wallRestoreIndex,
                maxLines = TV_EMBEDDED_TAGS_MAX_LINES,
                // 只挪画的位置, 不改占位: 「评价」不跟着动
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .offset { IntOffset(0, tagsWallOffsetPx) },
                flowModifier = Modifier.fillMaxWidth()
                    .wrapContentHeight(align = Alignment.Top, unbounded = true),
            )
            // 评价: 贴介绍页底部 (标签墙 weight 把它压到最下), 与下边界留正常空隙.
            //
            // **与独立页第四页同一个组件** ([ReviewsSummarySection]). 先前这里用的是手机端那份
            // `ReviewsPreviewSection`, 于是三处都不一样 (用户 2026-09-17): 卡片样式 (聚焦了没有框)、
            // "查看全部"的形态 (标题行右边一个文字按钮 vs 行末一张同形卡)、确认键的去处 (每张卡都落在
            // 第一条 vs 落在它自己那一条). 右列比整屏窄, 组件按可用宽度自己少排一张卡.
            //
            // 下缘接线挂整块即可: 标题行不再有可聚焦的"查看全部"按钮, 没有"把它的下键吃掉"的问题.
            if (comments.itemCount > 0) {
                ReviewsSummarySection(
                    comments = comments,
                    totalCount = commentCount,
                    onShowAll = onShowComments,
                    modifier = Modifier.fillMaxWidth()
                        .padding(bottom = TV_EMBEDDED_BOTTOM_MARGIN)
                        // 从关联条目按上的落点 (见页面的 anchorFromBelow; 同独立页评价整页, 经焦点组落到第一张卡)
                        .tvFocusAnchor(anchors, TvDetailsFocusAnchor.REVIEWS_SECTION)
                        .tvSectionEdge(sectionNav, TvDetailsSection.HERO, down = true)
                        .focusGroup(),
                    // **不定高**: 独立页那边卡是 124dp 定高 (整页就那一个区块), 这里评价是页底最后一块,
                    // 上面压着标签墙 —— 定高会把标签挡掉 (用户 2026-09-17). 按内容收, 正文回到 1 行,
                    // 与改版前同一个高度; 变的只是卡片样式 (两行头部 / 聚焦框) 与点击去处.
                    cardHeight = null,
                    cardTextLines = TV_EMBEDDED_REVIEW_TEXT_LINES,
                )
            }
        }
    }
}

/** 内嵌介绍页左列 (海报/收藏统计/评分) 宽度; 海报高按 2:3 从此宽推出. */
private val TV_EMBEDDED_LEFT_COLUMN_WIDTH = 200.dp

/** 内嵌介绍页简介块高度 (其下全部剩余空间给标签墙). */
private val TV_EMBEDDED_SUMMARY_HEIGHT = 150.dp

/** 内嵌介绍页评论卡的正文行数: 卡不定高, 靠它把卡收到改版前的高度. */
private const val TV_EMBEDDED_REVIEW_TEXT_LINES = 1

/**
 * 内嵌介绍页标签墙最大行数: 简介与评价之间只放得下三行, 多了会压到评价上. 超出的进行尾
 * 「显示更多」弹出的标签菜单 (与独立页同一个组件).
 */
private const val TV_EMBEDDED_TAGS_MAX_LINES = 3

/**
 * 内嵌介绍页: 简介正文排满时末行文字的底边到标签墙顶的距离. 量的是文字本身, 不是简介块的边框 (块底还带着
 * 内边距和排不满的半行). 取值让三行标签墙底到「评价」也是同样的距离 (2026-09-23 真机上量的).
 */
private val TV_EMBEDDED_TAGS_GAP = 8.dp

/** 内嵌介绍页右列各块之间的间距. */
private val TV_EMBEDDED_COLUMN_SPACING = 12.dp

/**
 * 内嵌介绍页简介正文排满时末行的底边, 相对简介块顶 (px): 同字体、同内边距、同高度上限排一段足够长的
 * 多行文字, 取完整放得下的最后一行. 简介本身短的时候也按排满算, 标签墙位置不随条目变.
 */
@Composable
private fun embeddedSummaryMaxLinesBottomPx(): Float {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodyMedium
    val density = LocalDensity.current
    return remember(style, density) {
        val paddingPx = with(density) { DETAILS_TEXT_CONTENT_PADDING.toPx() }
        val availablePx = with(density) { TV_EMBEDDED_SUMMARY_HEIGHT.toPx() } - paddingPx * 2
        val layout = measurer.measure("字\n".repeat(40), style)
        var lastBottom = 0f
        for (i in 0 until layout.lineCount) {
            val bottom = layout.getLineBottom(i)
            if (bottom > availablePx) break
            lastBottom = bottom
        }
        paddingPx + lastBottom
    }
}

/** 内嵌介绍页评论预览与页底边界的空隙 (页块本身已距屏幕下缘 16dp, 视觉总空隙 ≈ 两者之和). */
private val TV_EMBEDDED_BOTTOM_MARGIN = 24.dp

/** 内嵌介绍页收藏统计文字缩放 (数字与小字同步; 1 = 与独立页 Hero 信息带相同大小). */
private const val TV_EMBEDDED_STATS_TEXT_SCALE = 1f

/**
 * 番名下面那行的另一个名字: 番名是原名时是中文名, 否则 (中文名或 TMDB 标题, 见 [tvTitle]) 是原名; 两个一样或另一个没有时为 null.
 */
@Composable
internal fun SubjectInfo.tvSecondaryName(): String? {
    val title = tvTitle()
    val other = if (title == name) nameCn else name
    return other.takeIf { it.isNotBlank() && it != title }
}
