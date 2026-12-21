/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_GAP
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_SIDE_PADDING
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.touchPhoneNativeTopBar
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.preference.TvBackdropBlurLevel
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.Tag
import me.him188.ani.app.ui.foundation.AniImageLoadSuccess
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.tv.TV_FULLSCREEN_BACKDROP_DIM_ALPHA
import me.him188.ani.app.ui.foundation.tv.nativeview.tvBackdropBlurSpec
import me.him188.ani.app.ui.foundation.tv.tvTitle
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_details_login_to_collect
import me.him188.ani.app.ui.lang.subject_details_rating_summary
import me.him188.ani.app.ui.lang.subject_details_tv_feedback
import me.him188.ani.app.ui.lang.subject_episode_collapse
import me.him188.ani.app.ui.lang.subject_episode_cache
import me.him188.ani.app.ui.lang.subject_episode_expand
import me.him188.ani.app.ui.rating.renderScore
import me.him188.ani.app.ui.subject.AiringLabel
import me.him188.ani.app.ui.subject.collection.components.EditCollectionTypeDropDown
import me.him188.ani.app.ui.subject.collection.components.EditableSubjectCollectionTypeDialogsHost
import me.him188.ani.app.ui.subject.collection.components.SubjectCollectionActionsForCollect
import me.him188.ani.app.ui.subject.collection.components.renderCollectionTypeAsCurrent
import me.him188.ani.app.ui.subject.details.components.COVER_WIDTH_TO_HEIGHT_RATIO
import me.him188.ani.app.ui.subject.details.sections.groupThousands
import me.him188.ani.app.ui.subject.details.state.rememberTmdbAiringLabelState
import me.him188.ani.app.ui.subject.details.state.SubjectDetailsState
import me.him188.ani.app.ui.subject.details.state.SubjectDetailsUiState
import me.him188.ani.app.ui.subject.details.state.rememberTmdbSubjectProgressState
import me.him188.ani.app.ui.subject.episode.tv.remote.rememberTvRemotePlayLabel
import me.him188.ani.app.ui.subject.rememberSubjectStatusStrings
import me.him188.ani.app.ui.subject.renderSubjectSeason
import me.him188.ani.app.ui.user.SelfInfoUiState
import me.him188.ani.app.ui.main.touchPhoneTopInsets
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Groups
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenu
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenuItem
import me.him188.ani.app.ui.together.TvTogetherEntry
import me.him188.ani.app.ui.main.TouchPhoneGlassCircle
import me.him188.ani.app.ui.main.rememberTouchPhoneShareText
import me.him188.ani.app.ui.foundation.session.TV_IOS_BACK_CIRCLE
import me.him188.ani.app.ui.foundation.session.TV_IOS_BACK_TOUCH
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.lang.touch_phone_more
import me.him188.ani.app.ui.lang.touch_phone_share
import me.him188.ani.app.ui.lang.watch_together_title
import me.him188.ani.app.ui.lang.comment_open_in_bangumi
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.app.ui.downloads.TvSubscribeMenuItem
import androidx.compose.runtime.collectAsState
import me.him188.ani.app.ui.lang.tv_subscribe_subscribe
import me.him188.ani.app.ui.lang.touch_subscribe_details_subscribed
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Notifications
import me.him188.ani.app.ui.subscription.touch.touchBasicSubscriptionsAvailable
import me.him188.ani.app.ui.subscription.touch.TouchSubscriptions
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.ui.downloads.LocalTvSubscribeFlow

/*
 * 手机上 (isTouchPhone) 详情页的头部与跟着滚动出来的顶栏 (照 iPhone 设计稿方案 1, 平板版见 SubjectDetailsPadPage 的 TvPadDetailsHeader):
 *
 * - 底 ([TvPhoneDetailsBackdrop], 不随列表滚): 竖版封面铺满屏宽 (整张不裁, 高 = 宽 ÷ 封面宽高比) 钉在页顶, 下半截羽化进整屏的渐变底
 *   (同一张封面糊到只剩颜色); 内容滚上来盖住的那截封面羽化糊掉、压暗, 没盖住的照旧清晰。
 *   列表停在顶上往下拉: 内容跟手往下走, 糊掉的那截与下半截的羽化跟着退开; 拉到整张封面露全 (标题排在封面下面) 是停靠位,
 *   过了它松手就停在那里, 往回推收回 ([TvPhoneDetailsChromeState.revealPx], 列表的拉过头见 rememberTvTouchDetentOverscroll)。
 * - 头部: 标题、另一个名字、季度与连载、一行评分居中压在封面下半截; 一颗满宽的「开始观看 / 继续观看第几话」, 下面一排收藏状态与下载;
 *   简介三行带「展开」, 点了原地展开全文 (连同别名、放送日期与话数), 末尾「收起」;
 *   标签至多两行, 放不下时末行最后是「更多标签」, 点了原地展开全部, 末尾「收起」。
 * - 往下滑: 标题滑进顶上那条下面时, 顶上出一条带标题的栏 (返回键仍是页面左上角那颗)。栏的底是页面底下那层在栏所在位置的那一截
 *   (同一张底的磨砂一块, 见 [TvPhoneDetailsBarBackdrop]), 挨着内容的边羽化。屏底是底栏与常驻条 (推进来的页上照样在, 见 TouchPhoneChromeHost)。
 * - 右上角: 投屏, 与「更多」([TvPhoneDetailsMoreButton]: 分享、一起看、在 Bangumi 打开、反馈)。
 */

/**
 * 头部里标题的下缘离头部顶多远 (px): 顶栏按它什么时候滑出去显隐; [revealPx] = 往下拉到整张封面露全要拉多少 (停靠位,
 * 见 [tvPhoneDetailsRevealPx])。头部量好写进来。
 */
@Stable
internal class TvPhoneDetailsChromeState {
    var titleBottomPx by mutableIntStateOf(Int.MAX_VALUE)
    var revealPx by mutableFloatStateOf(0f)
}

/** 封面高 [coverHeightPx] 时往下拉到整张封面露全要拉多少 (px): 标题区的顶挪到封面下沿再往下 [TV_PHONE_DETAILS_REVEAL_GAP]。 */
internal fun tvPhoneDetailsRevealPx(coverHeightPx: Float, density: Density): Float =
    coverHeightPx * (1f - TV_PHONE_DETAILS_TITLE_TOP) + with(density) { TV_PHONE_DETAILS_REVEAL_GAP.toPx() }

/**
 * 手机详情页的头部 (参数同平板版头部; 全部选集与选集区里的那些不在这里)。[chrome] 收它量出的位置。
 * 封面不在这里, 是页面底下钉着的那层 ([TvPhoneDetailsBackdrop]); 头部顶上留出封面上半截的高。
 */
@Composable
internal fun TvPhoneDetailsHeader(
    state: SubjectDetailsState,
    info: SubjectInfo,
    uiState: SubjectDetailsUiState,
    selfInfo: SelfInfoUiState,
    displaySummary: String,
    mainEpisodeCount: Int,
    onPlay: (episodeId: Int) -> Unit,
    onClickLogin: () -> Unit,
    onClickTag: (Tag) -> Unit,
    onClickCache: (() -> Unit)?,
    chrome: TvPhoneDetailsChromeState,
    modifier: Modifier = Modifier,
) {
    // 只认自己打开的那次评分弹窗 (同一个 state 也挂在全量评论里的写评价上)
    val ratingSource = remember { Any() }
    var headerTop by remember { mutableStateOf(0f) }
    fun LayoutCoordinates.bottomInHeader(): Int = (positionInWindow().y + size.height - headerTop).toInt()
    BoxWithConstraints(modifier.fillMaxWidth().onGloballyPositioned { headerTop = it.positionInWindow().y }) {
        val coverHeight = maxWidth / COVER_WIDTH_TO_HEIGHT_RATIO
        val density = LocalDensity.current
        val revealPx = tvPhoneDetailsRevealPx(with(density) { coverHeight.toPx() }, density)
        SideEffect { chrome.revealPx = revealPx }
        Column(
            Modifier.fillMaxWidth().padding(top = coverHeight * TV_PHONE_DETAILS_TITLE_TOP),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).onGloballyPositioned { chrome.titleBottomPx = it.bottomInHeader() },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TvPhoneDetailsTitle(info)
                TvPhoneDetailsMetaLine(state, info, uiState)
                TvPhoneDetailsRatingLine(info, onClick = { state.requestEditRating(ratingSource) })
            }
            // 播放键的文字 (继续观看第几话) 与收藏状态要等条目数据: 之前占着位置不画 (不先显示「未知」或别的收藏状态)
            val actionsAlpha = if (uiState.isPlaceholder) 0f else 1f
            TvPhonePlayButton(
                state,
                uiState,
                onPlay,
                Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth()
                    .graphicsLayer { alpha = actionsAlpha },
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp).graphicsLayer { alpha = actionsAlpha }) {
                TvPhoneCollectAction(state, info, uiState, selfInfo, onClickLogin, Modifier.weight(1f))
                TvPhoneSubscribeAction(info)
                onClickCache?.let { TvPhoneSmallAction(Icons.Rounded.Download, stringResource(Lang.subject_episode_cache), it) }
            }
            TvPhoneDetailsSummary(
                displaySummary,
                extra = listOfNotNull(subjectAliasesText(info), subjectMetaLine(info, mainEpisodeCount.takeIf { it > 0 })),
                Modifier.padding(horizontal = 16.dp),
            )
            TvPhoneDetailsTags(info.tags, onClickTag, Modifier.padding(top = 12.dp))
        }
    }
}

/**
 * [SubjectDetailsPadLoadingPlaceholder] 的手机版: 封面与标题摆在页面里同样的位置 (导航带来的那张, 没有就空着), 等得久了在标题下补一个转圈,
 * 首屏超时重来之后再写一句第几次尝试 ([retrying])。
 */
@Composable
internal fun TvPhoneDetailsPlaceholder(info: SubjectInfo?, spinner: Boolean, retrying: String?) {
    if (info != null) TvPhoneDetailsBackdrop(info, scrolled = { 0f }, onCoverImageSuccess = {})
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val coverHeight = maxWidth / COVER_WIDTH_TO_HEIGHT_RATIO
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = coverHeight * TV_PHONE_DETAILS_TITLE_TOP),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (info != null) TvPhoneDetailsTitle(info)
            if (spinner) {
                CircularProgressIndicator(Modifier.padding(top = 12.dp).size(28.dp), strokeWidth = 3.dp)
                retrying?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * 手机详情页的底, 钉着不随列表滚: 满宽的竖版封面在页顶 (顶上压一点暗给状态栏与返回键垫底), 下半截羽化进整屏的渐变底 ——
 * 同一张封面糊到只剩颜色那一档铺满全屏。内容滚上来盖住的那截封面羽化糊掉并压暗: 盖住的分界是头部标题区的顶
 * (封面高的 [TV_PHONE_DETAILS_TITLE_TOP] 处减去列表滚过的 [scrolled], 绘制阶段读), 往上 [TV_PHONE_DETAILS_COVERED_FEATHER] 渐变过去。
 * 往上滚时分界以上还露着的那截也跟着糊掉 (模糊那张以滚过的比例叠上去), 滚过 [TV_PHONE_DETAILS_BLUR_DISTANCE] 整张都是糊的。
 * 列表停在顶上往下拉时 [scrolled] 为负 (拉开了多少): 分界跟着往下, 分界的羽化按拉开的比例收掉, 下半截的羽化收窄, 拉到停靠位
 * ([tvPhoneDetailsRevealPx]) 时整张封面清晰, 只在下沿留 [TV_PHONE_DETAILS_REVEAL_FLOOR] 羽化进渐变底 (不画硬边)。NSFW 设为模糊时清晰的那张打码。
 */
@Composable
internal fun TvPhoneDetailsBackdrop(
    info: SubjectInfo,
    scrolled: () -> Float,
    onCoverImageSuccess: (AniImageLoadSuccess) -> Unit,
    modifier: Modifier = Modifier,
) {
    val url = info.imageLarge.takeIf { it.isNotBlank() } ?: return
    val nsfw = rememberNsfwPolicy()
    val dim = AniThemeDefaults.pageContentBackgroundColor.copy(alpha = TV_FULLSCREEN_BACKDROP_DIM_ALPHA)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val coverHeight = maxWidth / COVER_WIDTH_TO_HEIGHT_RATIO
        val density = LocalDensity.current
        val coverHeightPx = with(density) { coverHeight.toPx() }
        val coveredTopPx = coverHeightPx * TV_PHONE_DETAILS_TITLE_TOP
        val featherPx = with(density) { TV_PHONE_DETAILS_COVERED_FEATHER.toPx() }
        val revealPx = tvPhoneDetailsRevealPx(coverHeightPx, density)
        // 往下拉开的比例: 0 = 没拉, 1 = 拉到停靠位 (整张封面露全)
        val reveal = { (-scrolled() / revealPx).coerceIn(0f, 1f) }
        // 往上滚的比例: 0 = 停在顶上 (或往下拉开), 1 = 滚过 [TV_PHONE_DETAILS_BLUR_DISTANCE], 分界以上露着的那截也糊完
        // (封面矮得标题先滚到封面顶时按那一下算)
        val blurDistancePx = minOf(coveredTopPx, with(density) { TV_PHONE_DETAILS_BLUR_DISTANCE.toPx() })
        val blurred = { (scrolled() / blurDistancePx).coerceIn(0f, 1f) }
        // 拉到停靠位时下沿还留的那段羽化从封面高的这么多处起
        val revealFloorStart = (1f - with(density) { TV_PHONE_DETAILS_REVEAL_FLOOR.toPx() } / coverHeightPx)
            .coerceIn(TV_PHONE_DETAILS_FLOOR_START, 1f)
        // 封面下面的整屏渐变底 (详情页 ⇄ 播放页来回时接得上, 见 TvTouchBlurredBackdrop)
        TvTouchBlurredBackdrop(url, tvBackdropBlurSpec(TvBackdropBlurLevel.Strong))
        Box(
            Modifier.fillMaxWidth().height(coverHeight)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    // 下半截羽化进渐变底 (往下拉开时收窄到下沿那一段)
                    val floorStart = lerp(TV_PHONE_DETAILS_FLOOR_START, revealFloorStart, reveal())
                    drawRect(
                        Brush.verticalGradient(0f to Color.Black, floorStart to Color.Black, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            AsyncImage(
                url,
                contentDescription = null,
                Modifier.fillMaxSize(),
                alignment = Alignment.TopCenter,
                contentScale = ContentScale.Crop,
                onSuccess = onCoverImageSuccess,
                downsampleLongEdgePx = nsfw.coverDownsample(info.subjectId),
            )
            // 被内容盖住的那截: 同一张解成小图再糊、压暗, 分界线以下画满、往上羽化; 分界以上按往上滚的比例叠上去 (越滚越糊)
            AsyncImage(
                url,
                contentDescription = null,
                Modifier.fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        val top = coveredTopPx - scrolled()
                        val feather = (featherPx * (1f - reveal())).coerceAtLeast(1f)
                        drawContent()
                        drawRect(dim)
                        drawRect(
                            Brush.verticalGradient(0f to Color.Black.copy(alpha = blurred()), 1f to Color.Black, startY = top - feather, endY = top),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                    .blur(TV_PHONE_DETAILS_COVERED_BLUR),
                alignment = Alignment.TopCenter,
                contentScale = ContentScale.Crop,
                downsampleLongEdgePx = TV_PHONE_DETAILS_COVERED_DECODE_LONG_EDGE_PX,
            )
            Box(
                Modifier.fillMaxWidth().height(TV_PHONE_DETAILS_TOP_SCRIM)
                    .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.4f), 1f to Color.Transparent)),
            )
        }
    }
}

/** 标题 (两行以内) 与另一个名字, 居中。 */
@Composable
private fun TvPhoneDetailsTitle(info: SubjectInfo) {
    Text(
        info.tvTitle(),
        style = MaterialTheme.typography.headlineSmall.copy(fontSize = 26.sp, lineHeight = 34.sp),
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    info.tvSecondaryName()?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 季度与连载 (连载信息等条目数据到了再出)。 */
@Composable
private fun TvPhoneDetailsMetaLine(state: SubjectDetailsState, info: SubjectInfo, uiState: SubjectDetailsUiState) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val style = MaterialTheme.typography.bodyMedium
            Text(renderSubjectSeason(info.airDate), style = style, maxLines = 1)
            if (!uiState.isPlaceholder) {
                Text(" · ", style = style)
                AiringLabel(
                    state.rememberTmdbAiringLabelState(uiState),
                    style = style,
                    progressColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 一行评分「★ 8.5 · #43 · 37,109 人评分 ›」, 点了开评分弹窗。没人评过不画。 */
@Composable
private fun TvPhoneDetailsRatingLine(info: SubjectInfo, onClick: () -> Unit) {
    val rating = info.ratingInfo
    if (rating.total <= 0) return
    val primary = MaterialTheme.colorScheme.primary
    val summary = stringResource(Lang.subject_details_rating_summary, rating.rank.toString(), remember(rating.total) { groupThousands(rating.total) })
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = primary, fontWeight = FontWeight.Bold)) {
                append("★ ")
                append(remember(rating.score) { renderScore(rating.score) })
            }
            append(" · ")
            append(summary)
            append(" ›")
        },
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

/** 主按钮: 播放 (正文色实底, 分集还没出来时转圈等着, 一集都没有时弹说明), 文字是「开始观看 / 继续观看第几话」, 那一集看到一半时补上看到哪。 */
@Composable
internal fun TvPhonePlayButton(
    state: SubjectDetailsState,
    uiState: SubjectDetailsUiState,
    onPlay: (episodeId: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColor = MaterialTheme.colorScheme.onSurface
    // 连载信息按 TMDB 改成已开播时按钮文字跟着改 (见 rememberTmdbAiringLabelState); 要播哪一集不变
    val progressState = state.rememberTmdbSubjectProgressState(uiState)
    val playGate = rememberTvPlayEpisodesGate(
        state,
        loaded = !uiState.isPlaceholder,
        hasEpisodes = uiState.episodeListUiState.allEpisodes.isNotEmpty(),
        episodeIdToPlay = progressState.episodeIdToPlay,
        onPlay = onPlay,
    )
    val strings = rememberSubjectStatusStrings()
    // 这一集看到一半: 字补上看到哪、底色铺一截 (见 TvPlayButtonResume)
    val resume = rememberTvPlayResume(progressState.episodeIdToPlay)
    // 开着「播放到电视」: 写明在电视上播哪一集, 不写本机看到哪 (见 rememberTvRemotePlayLabel)
    val onTv = rememberTvRemotePlayLabel(progressState.episodeIdToPlay, uiState.episodeListUiState.allEpisodes)
    Button(
        onClick = playGate::press,
        modifier = modifier.height(TV_PHONE_DETAILS_BUTTON_HEIGHT).tvPlayResumeBackground(resume.takeIf { onTv == null }, contentColor),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.surface),
    ) {
        if (playGate.waiting) {
            CircularProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
        } else {
            Icon(if (onTv != null) Icons.Rounded.CastConnected else Icons.Rounded.PlayArrow, contentDescription = null, Modifier.size(22.dp))
        }
        Text(
            onTv ?: tvPlayButtonText(progressState, uiState, strings, resume),
            Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
    playGate.dialog?.let { outcome ->
        TvSubjectNoEpisodesDialog(fetchFailed = outcome == TvPlayEpisodesOutcome.FETCH_FAILED, onDismiss = playGate::dismissDialog)
    }
}

/**
 * 收藏: 当前收藏状态 (图标 + 文字), 点开五态下拉; 设为「看过」时弹「同时标记所有剧集」(同平板版的收藏按钮)。没登录是「登录后可收藏」。
 * 小按钮那一排里的一格 (图标在上、字在下)。
 */
@Composable
internal fun TvPhoneCollectAction(
    state: SubjectDetailsState,
    info: SubjectInfo,
    uiState: SubjectDetailsUiState,
    selfInfo: SelfInfoUiState,
    onClickLogin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    if (selfInfo.isSessionValid == false) {
        TvPhoneActionBox(Icons.Rounded.FavoriteBorder, stringResource(Lang.subject_details_login_to_collect), null, onClickLogin, modifier)
        return
    }
    val presentation = uiState.collectionTypeEdit
    EditableSubjectCollectionTypeDialogsHost(presentation, state)
    var expanded by remember { mutableStateOf(false) }
    val type = presentation.selfCollectionType
    val action = remember(type) { SubjectCollectionActionsForCollect.find { it.type == type } }
    // 同平板版: 看过的番菜单末尾有「重温」; 重温中显示「重温中」, 菜单里不勾在看 (见 TvSubjectRewatch)
    val rewatch = rememberTvSubjectRewatch(info.subjectId)
    val collected = rewatch.rewatching || type != UnifiedCollectionType.NOT_COLLECTED
    Box(modifier, contentAlignment = Alignment.Center) {
        TvPhoneActionBox(
            icon = null,
            label = null,
            tint = if (collected) accent else null,
            onClick = { if (!presentation.isPlaceholder && !presentation.isSetSelfCollectionTypeWorking) expanded = true },
            // 与别的格子一样占满自己那一格 (图标与字居中)
            modifier = Modifier.fillMaxWidth(),
            iconContent = {
                when {
                    rewatch.rewatching -> TvRewatchIcon()
                    type == UnifiedCollectionType.NOT_COLLECTED -> Icon(Icons.Rounded.FavoriteBorder, contentDescription = null)
                    else -> action?.icon?.invoke()
                }
            },
            labelContent = {
                when {
                    rewatch.rewatching -> TvRewatchingLabel()
                    type == UnifiedCollectionType.NOT_COLLECTED -> action?.title?.invoke()
                    else -> Text(renderCollectionTypeAsCurrent(type))
                }
            },
        )
        val scope = rememberCoroutineScope()
        val toaster = LocalToaster.current
        // 菜单用上游的样子: 贴着按钮弹出的 M3 菜单, 当前值是主题色字
        CompositionLocalProvider(LocalAniUiBehavior provides LocalAniUiBehavior.current.copy(focusDrivenNavigation = false)) {
            EditCollectionTypeDropDown(
                currentType = if (rewatch.rewatching) null else type,
                expanded = expanded,
                onDismissRequest = { expanded = false },
                onClick = { scope.launch { state.setSelfCollectionType(it.type)?.let(toaster::showLoadError) } },
                // 最前面「订阅」: 只在有订阅弹窗的地方 (手机上的基础订阅单独一格, 见 TvPhoneSubscribeAction)
                leadingItems = {
                    if (LocalTvSubscribeFlow.current != null) TvSubscribeMenuItem(info.subjectId, info.displayName, onDismissRequest = { expanded = false })
                },
                trailingItems = { TvRewatchMenuItem(rewatch, type, onDismissRequest = { expanded = false }) },
            )
        }
    }
}


/**
 * 「订阅」一格 (手机上的基础订阅, 没有订阅弹窗的地方): 点了直接订上或取消 (连同系列的新作通知, 见 TouchSubscriptions.setSubscribed);
 * 订着时主题色、铃铛带响、写「已订阅」。订没订还没读出来时、有订阅弹窗的地方 (电视、安卓平板, 订阅在收藏菜单里) 不出。
 */
@Composable
private fun RowScope.TvPhoneSubscribeAction(info: SubjectInfo) {
    if (!touchBasicSubscriptionsAvailable || LocalTvSubscribeFlow.current != null) return
    val reads = remember { GlobalKoin.getOrNull<SubscriptionReads>() } ?: return
    val subscribed by remember(reads, info.subjectId) { reads.subscribedFlow(info.subjectId) }
        .collectAsState(initial = reads.subscribedNow(info.subjectId))
    val current = subscribed ?: return
    val toaster = LocalToaster.current
    TvPhoneActionBox(
        if (current) Icons.Rounded.NotificationsActive else Icons.Rounded.Notifications,
        stringResource(if (current) Lang.touch_subscribe_details_subscribed else Lang.tv_subscribe_subscribe),
        tint = if (current) MaterialTheme.colorScheme.primary else null,
        onClick = { TouchSubscriptions.setSubscribed(info.subjectId, subscribe = !current, toaster, name = info.displayName) },
        modifier = Modifier.weight(1f),
    )
}
/** 小按钮那一排里的一格: 图标在上、字在下, 等分一排。 */
@Composable
private fun RowScope.TvPhoneSmallAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    TvPhoneActionBox(icon, label, tint = null, onClick = onClick, modifier = Modifier.weight(1f))
}

/**
 * 一颗小按钮: 图标在上、字在下。[tint] = 强调色 (收藏了), null = 正文色。
 * 图标与字可以用 [iconContent] / [labelContent] 自己画 (收藏状态那颗)。
 */
@Composable
private fun TvPhoneActionBox(
    icon: ImageVector?,
    label: String?,
    tint: Color?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconContent: @Composable () -> Unit = { icon?.let { Icon(it, contentDescription = null) } },
    labelContent: @Composable () -> Unit = { label?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
) {
    val color = tint ?: MaterialTheme.colorScheme.onSurface
    CompositionLocalProvider(LocalContentColor provides color) {
        Column(
            modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            iconContent()
            ProvideTextStyle(MaterialTheme.typography.labelMedium) { labelContent() }
        }
    }
}

/**
 * 简介: 收着时三行, 末尾主题色的「展开」(放不下时在它前面截断加省略号); 点了原地展开成全文, 后面跟 [extra] (别名、放送日期与话数),
 * 末尾「收起」, 再点收回三行。
 */
@Composable
private fun TvPhoneDetailsSummary(summary: String, extra: List<String>, modifier: Modifier = Modifier) {
    if (summary.isBlank()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val preview = remember(summary) { summary.replace(Regex("\n\\s*\n"), "\n").trim() }
    // 段落之间常连着好几个空行, 照原样会空出一大块: 连着的空行并成一个
    val full = remember(summary, extra) {
        (listOf(summary.trim()) + extra).filter { it.isNotBlank() }.joinToString("\n\n").replace(TV_PHONE_DETAILS_EXTRA_BLANK_LINES, "\n\n")
    }
    val style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp)
    val expand = stringResource(Lang.subject_episode_expand)
    val collapse = stringResource(Lang.subject_episode_collapse)
    val linkColor = MaterialTheme.colorScheme.primary
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth().animateContentSize()) {
        val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
        val text = if (expanded) {
            remember(full, collapse, linkColor) {
                buildAnnotatedString {
                    append(full)
                    append(' ')
                    withStyle(SpanStyle(color = linkColor)) { append(collapse) }
                }
            }
        } else {
            remember(preview, widthPx, style, expand, linkColor) {
                tvPadCollapsedSummary(measurer, preview, style, widthPx, TV_PHONE_DETAILS_SUMMARY_LINES, expand, linkColor)
            }
        }
        Text(
            text,
            Modifier.clickable { expanded = !expanded },
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else TV_PHONE_DETAILS_SUMMARY_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 标签: 收着时至多两行, 放不下时末行最后是「更多标签」(同平板版, 见 [TvPadTags]); 点了原地展开全部, 一行排不下换行, 末尾「收起」。
 * 点标签进搜索。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TvPhoneDetailsTags(tags: List<Tag>, onClickTag: (Tag) -> Unit, modifier: Modifier = Modifier) {
    if (tags.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp).animateContentSize()) {
        if (!expanded) {
            TvPadTags(tags, onClickTag, onClickMore = { expanded = true })
            return@Box
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tags.forEach { tag -> TvTagChip(tag.name, Modifier.clickable { onClickTag(tag) }) }
            Text(
                stringResource(Lang.subject_episode_collapse),
                Modifier.align(Alignment.CenterVertically)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = false }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    }
}

/**
 * 跟着滚动出来的顶栏, 压在详情页内容上面: 标题滑进顶上那条下面以后出一条带 [info] 标题的栏 (返回键仍是页面左上角那颗, 压在它上面)。
 * [listState] 是详情页的列表 (头部是第一项)。栏的底见 [TvPhoneDetailsBarBackdrop]。
 */
@Composable
internal fun TvPhoneDetailsChrome(
    listState: LazyListState,
    chrome: TvPhoneDetailsChromeState,
    info: SubjectInfo,
) {
    val density = LocalDensity.current
    val topBarPx = with(density) { (TV_PHONE_DETAILS_TOP_BAR_HEIGHT).roundToPx() }
    val scrolledPx = { if (listState.firstVisibleItemIndex > 0) Int.MAX_VALUE else listState.firstVisibleItemScrollOffset }
    val barScrolled = { scrolledPx().toFloat() }
    val showTop by remember(chrome) { derivedStateOf { scrolledPx() > chrome.titleBottomPx - topBarPx } }
    // 系统画顶栏时 (iPhone iOS 26 起) 标题也交给它 (见 TvPhoneDetailsTopTitle), 这里只画栏的底
    val nativeTitle = touchPhoneNativeTopBar()
    if (nativeTitle) {
        val subjectId = info.subjectId
        val title = info.tvTitle()
        LaunchedEffect(showTop, subjectId, title) {
            if (showTop) {
                TvPhoneDetailsTopTitle.current = subjectId to title
            } else if (TvPhoneDetailsTopTitle.current?.first == subjectId) {
                TvPhoneDetailsTopTitle.current = null
            }
        }
        DisposableEffect(subjectId) {
            onDispose { if (TvPhoneDetailsTopTitle.current?.first == subjectId) TvPhoneDetailsTopTitle.current = null }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pageWidth = constraints.maxWidth
        val pageHeight = constraints.maxHeight
        AnimatedVisibility(showTop, Modifier.align(Alignment.TopCenter), enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
            Box(Modifier.fillMaxWidth()) {
                TvPhoneDetailsBarBackdrop(info, barScrolled, pageWidth, pageHeight, Modifier.matchParentSize())
                Box(Modifier.fillMaxWidth().windowInsetsPadding(touchPhoneTopInsets).height(TV_PHONE_DETAILS_TOP_BAR_HEIGHT)) {
                    if (!nativeTitle) {
                        // 同 iOS 导航栏的标题: 与两边按钮一条中线 (按钮在这条栏里竖着居中), 17 半粗, 两边让开一样宽 (按宽的右边算) 保持居中
                        Box(
                            Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = TV_PHONE_DETAILS_TOP_TITLE_INSET),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                info.tvTitle(),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 顶栏的底: 页面底下那层 ([TvPhoneDetailsBackdrop], 整页 [pageWidth] × [pageHeight] px, 列表滚过 [scrolled]) 在栏所在位置的那一截,
 * 再轻压一层暗 —— 栏像是同一张底的磨砂一块, 颜色跟着封面走, 内容从栏底下滚过被挡住; 下边羽化 [TV_PHONE_DETAILS_BAR_FEATHER],
 * 不画硬边。没有封面时是页面底色。
 */
@Composable
private fun TvPhoneDetailsBarBackdrop(
    info: SubjectInfo,
    scrolled: () -> Float,
    pageWidth: Int,
    pageHeight: Int,
    modifier: Modifier = Modifier,
) {
    val pageColor = AniThemeDefaults.pageContentBackgroundColor
    val dim = pageColor.copy(alpha = TV_PHONE_DETAILS_BAR_DIM_ALPHA)
    val featherPx = with(LocalDensity.current) { TV_PHONE_DETAILS_BAR_FEATHER.toPx() }
    Box(
        modifier
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(dim)
                val edge = Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - featherPx, endY = size.height)
                drawRect(edge, blendMode = BlendMode.DstIn)
            }
            .background(pageColor)
            // 按整页量、贴页顶摆, 只露出栏这一截
            .layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints.fixed(pageWidth, pageHeight))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(0, 0)
                }
            },
    ) {
        TvPhoneDetailsBackdrop(info, scrolled, onCoverImageSuccess = {})
    }
}

/** 标题区从封面高的这么多处起 (压在封面下半截的渐暗里)。 */
private const val TV_PHONE_DETAILS_TITLE_TOP = 0.66f

/** 往下拉到整张封面露全时, 标题区的顶离封面下沿。 */
private val TV_PHONE_DETAILS_REVEAL_GAP = 12.dp

/** 往下拉到整张封面露全时, 封面下沿还留这么高羽化进渐变底。 */
private val TV_PHONE_DETAILS_REVEAL_FLOOR = 56.dp

/** 封面下半截从这里起羽化进整屏的渐变底。 */
private const val TV_PHONE_DETAILS_FLOOR_START = 0.48f

/** 被内容盖住的那截封面: 解成长边这么多像素的小图再糊这么多, 分界线往上羽化这么高。 */
private const val TV_PHONE_DETAILS_COVERED_DECODE_LONG_EDGE_PX = 96
private val TV_PHONE_DETAILS_COVERED_BLUR = 20.dp
private val TV_PHONE_DETAILS_COVERED_FEATHER = 56.dp

/** 往上滚过这么多, 封面整张糊完 (见 TvPhoneDetailsBackdrop) */
private val TV_PHONE_DETAILS_BLUR_DISTANCE = 160.dp

/** 简介展开后连着的空行 (两个以上) 并成一个。 */
private val TV_PHONE_DETAILS_EXTRA_BLANK_LINES = Regex("\n\\s*\n(\\s*\n)+")

private val TV_PHONE_DETAILS_TOP_SCRIM = 120.dp

/** 主按钮的高。 */
private val TV_PHONE_DETAILS_BUTTON_HEIGHT = 48.dp

/** 顶栏与屏底那条的底: 在页面底那一截上再压这么深的页面底色; 挨着内容的边羽化这么高。 */
private const val TV_PHONE_DETAILS_BAR_DIM_ALPHA = 0.25f
private val TV_PHONE_DETAILS_BAR_FEATHER = 16.dp

/** 顶上那条 (状态栏之下) 的高: 返回键 (离顶 24dp、32dp 见方) 竖着居中。 */
private val TV_PHONE_DETAILS_TOP_BAR_HEIGHT = 80.dp

private const val TV_PHONE_DETAILS_SUMMARY_LINES = 3

/** 顶栏标题两边让开的宽 (两边一样, 标题居中): 按宽的右边算 —— 屏边、投屏与更多那一组 (两颗加组内留白)、再空一档。 */
private val TV_PHONE_DETAILS_TOP_TITLE_INSET = TOUCH_PHONE_HEADER_SIDE_PADDING + TOUCH_PHONE_HEADER_ITEM * 2 + 4.dp + TOUCH_PHONE_HEADER_GAP

/**
 * 详情页往下滚过头部的番名时顶栏中间写的番名, 系统画顶栏时交给它 (见 TouchPhoneNativeTopBarHost): 条目 id 与番名; 没有为 null。
 * 由那一页的顶栏 ([TvPhoneDetailsChrome]) 写, 离开时撤掉自己的那一份。
 */
internal object TvPhoneDetailsTopTitle {
    var current: Pair<Int, String>? by mutableStateOf(null)
}

/**
 * 详情页右上角的「更多」交给系统画时 (iPhone iOS 26 起, 见 TouchPhoneNativeTopBarHost): 点了直接出系统的菜单 (rememberTouchPhoneDetailsMoreMenu),
 * 选了哪一项写进 [action], 页面 ([TvPhoneDetailsMoreButton]) 照它做。
 */
internal object TvPhoneDetailsMoreRequest {
    const val SHARE = "share"
    const val TOGETHER = "together"
    const val OPEN_EXTERNAL = "external"
    const val FEEDBACK = "feedback"

    /** 系统菜单里选了的那一项 (上面几个之一); 在前台的那个详情页做完清掉 */
    var action: String? by mutableStateOf(null)
}

/**
 * 详情页右上角的「更多」(同 iOS 顶栏的「⋯」, 次要的动作收在这里): 分享 (名字与 Bangumi 链接)、一起看、在 Bangumi 打开 ([onClickOpenExternal])、
 * 反馈 (标题 logo 不对 / 对应的作品不对, 见 TvSubjectFeedbackDialog)。菜单从这颗下面贴着弹出。
 * [drawButton] 为 false 时 (这一颗与菜单都由系统画) 只留同样大小的空位, 系统菜单里选了的经 [TvPhoneDetailsMoreRequest] 交过来照样做。
 */
@Composable
internal fun TvPhoneDetailsMoreButton(
    info: SubjectInfo,
    onClickOpenExternal: () -> Unit,
    drawButton: Boolean,
    modifier: Modifier = Modifier,
) {
    var feedbackOpen by remember { mutableStateOf(false) }
    if (feedbackOpen) {
        TvSubjectFeedbackDialog(info.subjectId, info.displayName, info.name) { feedbackOpen = false }
    }
    val share = rememberTouchPhoneShareText()
    val shareText = "${info.displayName} https://bgm.tv/subject/${info.subjectId}"
    val run: (String) -> Unit = { action ->
        when (action) {
            TvPhoneDetailsMoreRequest.SHARE -> share(shareText)
            TvPhoneDetailsMoreRequest.TOGETHER -> TvTogetherEntry.open()
            TvPhoneDetailsMoreRequest.OPEN_EXTERNAL -> onClickOpenExternal()
            TvPhoneDetailsMoreRequest.FEEDBACK -> feedbackOpen = true
        }
    }
    // 系统画的菜单里选了一项: 在前台的这一页去做 (栈里底下的详情页不动)
    val foreground = LocalPageIsForeground.current
    val pending = TvPhoneDetailsMoreRequest.action
    LaunchedEffect(pending, foreground.value) {
        if (pending != null && foreground.value) {
            TvPhoneDetailsMoreRequest.action = null
            run(pending)
        }
    }
    var open by remember { mutableStateOf(false) }
    val close = { open = false }
    Box(modifier) {
        if (drawButton) {
            TouchPhoneGlassCircle(
                onClick = { open = true },
                size = TV_IOS_BACK_CIRCLE,
                touchSize = TV_IOS_BACK_TOUCH,
                onClickLabel = stringResource(Lang.touch_phone_more),
            ) {
                Icon(Icons.Rounded.MoreHoriz, contentDescription = null)
            }
        } else {
            Spacer(Modifier.size(TV_IOS_BACK_TOUCH))
        }
        AniDropdownMenu(expanded = open, onDismissRequest = close) {
            AniDropdownMenuItem(
                text = { Text(stringResource(Lang.touch_phone_share)) },
                onClick = {
                    close()
                    run(TvPhoneDetailsMoreRequest.SHARE)
                },
                trailingIcon = { Icon(Icons.Rounded.IosShare, contentDescription = null) },
            )
            AniDropdownMenuItem(
                text = { Text(stringResource(Lang.watch_together_title)) },
                onClick = {
                    close()
                    run(TvPhoneDetailsMoreRequest.TOGETHER)
                },
                trailingIcon = { Icon(Icons.Rounded.Groups, contentDescription = null) },
            )
            AniDropdownMenuItem(
                text = { Text(stringResource(Lang.comment_open_in_bangumi)) },
                onClick = {
                    close()
                    run(TvPhoneDetailsMoreRequest.OPEN_EXTERNAL)
                },
                trailingIcon = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null) },
            )
            AniDropdownMenuItem(
                text = { Text(stringResource(Lang.subject_details_tv_feedback)) },
                onClick = {
                    close()
                    run(TvPhoneDetailsMoreRequest.FEEDBACK)
                },
                trailingIcon = { Icon(Icons.Outlined.Feedback, contentDescription = null) },
            )
        }
    }
}
