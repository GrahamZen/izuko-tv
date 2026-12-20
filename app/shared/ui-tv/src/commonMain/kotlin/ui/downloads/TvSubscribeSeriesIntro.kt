/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.ui.foundation.isAutoRepeat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.subject.RatingInfo
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.tv.nativeview.TvPagerDotsColumn
import me.him188.ani.app.ui.foundation.tvLongPressKeyOverClick
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.aniPanelTitleStyle
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_details_no_summary
import me.him188.ani.app.ui.lang.tv_subscribe_series_intro_details
import me.him188.ani.app.ui.lang.tv_subscribe_series_intro_failed
import me.him188.ani.app.ui.lang.tv_subscribe_series_intro_pick
import me.him188.ani.app.ui.lang.tv_subscribe_series_intro_unpick
import org.jetbrains.compose.resources.stringResource

/**
 * 开着的简介 ([TvSubscribeFlow.seriesIntro]): 看的是 [entry], 在 [siblings] 里换 (订阅弹窗「同系列作品」那一排的几部, 照那一排的先后; 标题下的翻页圆点).
 * 从 [parent] 那一层订阅弹窗开的 (「选择」「取消选择」改那一层的选中). [fromDetails] = 按了「查看详情」: 从详情页退回来时焦点落回「查看详情」
 * (不然落「选择」).
 */
@Immutable
internal data class TvSeriesIntroRequest(
    val entry: TvSeriesEntry,
    val siblings: List<TvSeriesEntry>,
    val parent: Long,
    val fromDetails: Boolean = false,
) {
    /** 第几部 (从 0 数); 不在 [siblings] 里为 -1 */
    val index: Int get() = siblings.indexOfFirst { it.subjectId == entry.subjectId }

    /** 往后 [by] 部 (负数往前), 照轮播的换法 ([tvCarouselTarget]: 新按下的首尾循环, 按住的 [held] 到头停住); 不用换为 null */
    fun neighbor(by: Int, held: Boolean = false): TvSeriesEntry? = tvCarouselTarget(index, siblings.size, by, held)?.let(siblings::get)
}

/**
 * 简介弹窗里要取的: 剧情简介 [Loaded.summary] (可能是空的: 这部没写) 与评分 [Loaded.rating], 同一次取到 / 取不到
 * (还在取的不记, 见 [TvSubscribeFlow.introContents])
 */
@Immutable
internal sealed interface TvWorkIntroContent {
    data class Loaded(val summary: String, val rating: RatingInfo) : TvWorkIntroContent
    data object Failed : TvWorkIntroContent
}

/** 简介那一行小字前面写的评分 (同主页 hero: 「8.7/10」); 没人评过为 null */
internal fun tvWorkIntroRating(rating: RatingInfo): String? = rating.takeIf { it.total > 0 && it.scoreFloat > 0f }?.let { "${it.score}/10" }

/**
 * 订阅弹窗「同系列作品」那一排里长按一部看的简介 ([TvSubscribeFlow.seriesIntro]): 胶囊上的短名看不出是哪一部时用. 样子见 [TvWorkIntroDialog];
 * 这里接订阅流程: 剧情简介与评分 ([TvSubscribeFlow.introContents], 流程先取好再开弹窗, [TvSubscribeFlow.openIntro])、翻页圆点 (那一排的几部; 上下键、
 * 点点换成那一排里的那一部, [TvSubscribeFlow.stepSeriesIntro])、「查看详情」([TvSubscribeFlow.openIntroDetails]: 这一串订阅弹窗先收起来, 从详情页退回来照原样回到这里)、
 * 「选择」/「取消选择」(那一排里选中着的写「取消选择」; 同在那一排里按这一部, 只改选中, 按订阅弹窗的主按钮时才办, [TvSubscribeFlow.toggleFromIntro]).
 * 按返回关掉, 订阅弹窗回来, 焦点落回看的那一部.
 */
@Composable
internal fun TvSeriesWorkIntroDialog(flow: TvSubscribeFlow, intro: TvSeriesIntroRequest) {
    val entry = intro.entry
    val profile by flow.model.subscriptions.collectAsState()
    // 那一排里选中着没有: 按过的照你要的, 没按过的照此刻订阅着的 (同 TvSubscribePicks.selected)
    val picks = flow.requests.firstOrNull { it.id == intro.parent }?.picks ?: TvSubscribePicks()
    val selected = picks.isSelected(entry.subjectId, profile?.keys.orEmpty())
    TvWorkIntroDialog(
        entry,
        pager = intro.index.takeIf { intro.siblings.size > 1 && it >= 0 }?.let { index ->
            TvWorkIntroPager(intro.siblings.size, index, onStep = flow::stepSeriesIntro)
        },
        content = flow.introContents[entry.subjectId],
        focusDetails = intro.fromDetails,
        onDetails = flow::openIntroDetails,
        pick = TvWorkIntroPick(selected, flow::toggleFromIntro),
        onDismiss = flow::closeSeriesIntro,
    )
}

/** 简介底下「选择」/「取消选择」那一颗: 选中着 [selected] (写「取消选择」), 按了 [onToggle] */
@Immutable
internal class TvWorkIntroPick(val selected: Boolean, val onToggle: () -> Unit)

/**
 * 简介右边竖着的翻页圆点 (几部里看的是哪一部, 只指示): [count] 部、看的是第 [index] 部 (从 0 数); 上下键、触屏点点换部交给 [onStep]
 * (往后几部, 负数往前; held = 按住的连发): 照 [tvCarouselTarget] 换, 新按下的首尾循环, 按住的接着换、到头停住.
 */
@Immutable
internal class TvWorkIntroPager(val count: Int, val index: Int, val onStep: (by: Int, held: Boolean) -> Unit)

/**
 * 一部作品的简介 (订阅弹窗「同系列作品」那一排长按、确认弹窗的作品列表里长按开的): 左边封面 [entry] (没有时留出那一块), 右边名字
 * (下面一行原名, 与名字一样时不写)、一行小字 ([tvSeriesEntryFacts]: 类型 · 年份 · 集数 · 播到哪; 取到了评分 ([content]) 时前面是评分,
 * 同主页 hero: 主题色的星、主要文字色的「8.7/10」, 没人评过不写)、剧情简介 ([content]; 还没取到时那一块转圈; 这部没写时「暂无简介」,
 * 取不到时写暂时无法读取; 放不下截断, 全文去详情页看).
 * 底下一行靠右: 「查看详情」([onDetails]; 为 null 时没有这一颗, 如导入收藏里开的) 与给了 [pick] 时的「选择 / 取消选择」, 左右键在这一排里走, 到头不动. 面板右边竖着一排翻页圆点 [pager]
 * (只有一部时为 null; 只指示, 不能选中). 换部: 上下键换成上一部 / 下一部, 首尾循环, 按住接着换、到头停住 ([TvWorkIntroPager]),
 * 同版本详情、一集的详情的换法; 触屏点哪个点换到哪一部.
 * 定高 ([TV_SERIES_INTRO_BODY_HEIGHT]): 换一部、简介取到时弹窗都不变形状.
 * 一打开焦点在「选择」(没有那一颗、或 [focusDetails] (从详情页退回来) 时在「查看详情」): 落定之前只有那一颗能聚焦, 窗口拿到焦点时直接落它,
 * 不先落排在前面的另一颗再跳过去; 按返回 [onDismiss].
 */
@Composable
internal fun TvWorkIntroDialog(
    entry: TvSeriesEntry,
    pager: TvWorkIntroPager?,
    content: TvWorkIntroContent?,
    focusDetails: Boolean,
    onDetails: (() -> Unit)?,
    pick: TvWorkIntroPick?,
    onDismiss: () -> Unit,
) {
    val bodyStyle = MaterialTheme.typography.bodyMedium
    val lineHeight = with(LocalDensity.current) { bodyStyle.lineHeight.takeIf { it.isSp }?.toDp() ?: TV_SERIES_INTRO_LINE_HEIGHT }
    val facts = tvSeriesEntryFacts()
    val subscribeFocus = remember { FocusRequester() }
    val detailsFocus = remember { FocusRequester() }
    // 底下那一排里焦点在哪一颗 (左右在排里走照它)
    var focusedButton by remember { mutableStateOf<TvWorkIntroButton?>(null) }
    // 一打开该落的那一颗; 落定 ([landed]) 之前另一颗不能聚焦: 窗口拿到焦点时直接落它, 不先落排在前面的「查看详情」再跳过去
    val landOn = if (onDetails != null && (focusDetails || pick == null)) TvWorkIntroButton.DETAILS else TvWorkIntroButton.PICK
    var landed by remember { mutableStateOf(false) }
    fun Modifier.landingOnly(button: TvWorkIntroButton) = focusProperties { canFocus = landed || button == landOn }
    val body = @Composable {
        Row(
            Modifier.padding(TV_SUBSCRIBE_DIALOG_PADDING).height(TV_SERIES_INTRO_BODY_HEIGHT).onPreviewKeyEvent { event ->
                when (event.key) {
                    // 上下换部: 新按下的首尾循环, 按住的连发接着换、到头停住
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (pager == null) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyDown) {
                            pager.onStep(if (event.key == Key.DirectionDown) 1 else -1, event.isAutoRepeat == true)
                        }
                        true
                    }

                    // 底下那一排里左右照常走, 到头不动
                    Key.DirectionLeft, Key.DirectionRight -> {
                        val button = focusedButton ?: return@onPreviewKeyEvent false
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                        val forward = event.key == Key.DirectionRight
                        val inRow = if (pick == null || onDetails == null) null else if (forward && button == TvWorkIntroButton.DETAILS) subscribeFocus else if (!forward && button == TvWorkIntroButton.PICK) detailsFocus else null
                        inRow?.let { runCatching { it.requestFocus() } }
                        true
                    }

                    else -> false
                }
            },
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Box(
                Modifier.width(TV_SERIES_INTRO_COVER_WIDTH).aspectRatio(TV_SERIES_INTRO_COVER_RATIO).clip(RoundedCornerShape(8.dp))
                    .background(LocalContentColor.current.copy(alpha = TV_SERIES_INTRO_COVER_EMPTY_ALPHA)),
            ) {
                if (entry.image.isNotBlank()) {
                    AsyncImage(model = entry.image, contentDescription = entry.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(entry.title, style = aniPanelTitleStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (entry.originalName.isNotBlank() && entry.originalName != entry.title) TvSubscribeMutedText(entry.originalName)
                val rating = (content as? TvWorkIntroContent.Loaded)?.let { tvWorkIntroRating(it.rating) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (rating != null) {
                        Icon(Icons.Rounded.Star, contentDescription = null, Modifier.size(TV_SERIES_INTRO_STAR_SIZE), tint = MaterialTheme.colorScheme.primary)
                        Text(rating, Modifier.padding(start = 4.dp, end = 12.dp), style = bodyStyle, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    TvSubscribeMutedText(facts(entry), Modifier.weight(1f, fill = false))
                }
                // 剧情简介占剩下的高: 放得下几行写几行, 再长截断
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    when (content) {
                        null -> CircularProgressIndicator(Modifier.padding(vertical = 8.dp).size(24.dp), strokeWidth = 2.dp)
                        is TvWorkIntroContent.Loaded -> Text(
                            content.summary.trim().ifEmpty { stringResource(Lang.subject_details_no_summary) },
                            style = bodyStyle, maxLines = (maxHeight / lineHeight).toInt().coerceAtLeast(1), overflow = TextOverflow.Ellipsis,
                        )

                        TvWorkIntroContent.Failed -> TvSubscribeMutedText(stringResource(Lang.tv_subscribe_series_intro_failed))
                    }
                }
                // 简介是长按开的: 那一下还没松开时的连发与抬起落到聚焦的那一颗上会被当成点了一下; 几颗都只认在这里新按下的
                val held = Modifier.tvLongPressKeyOverClick(onLongPress = {})
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (onDetails != null) {
                            TvSubscribeButton(
                                stringResource(Lang.tv_subscribe_series_intro_details),
                                Modifier.focusRequester(detailsFocus).landingOnly(TvWorkIntroButton.DETAILS).onFocusChanged { if (it.hasFocus) focusedButton = TvWorkIntroButton.DETAILS else if (focusedButton == TvWorkIntroButton.DETAILS) focusedButton = null }
                                    .then(held),
                                onClick = onDetails,
                            )
                        }
                        if (pick != null) {
                            // 选上、去掉时这一颗换字: 照长的那个留宽, 「查看详情」不跟着挪
                            val pickLabel = stringResource(Lang.tv_subscribe_series_intro_pick)
                            val unpickLabel = stringResource(Lang.tv_subscribe_series_intro_unpick)
                            TvSubscribeButton(
                                if (pick.selected) unpickLabel else pickLabel,
                                Modifier.focusRequester(subscribeFocus).landingOnly(TvWorkIntroButton.PICK).onFocusChanged { if (it.hasFocus) focusedButton = TvWorkIntroButton.PICK else if (focusedButton == TvWorkIntroButton.PICK) focusedButton = null }
                                    .then(held),
                                widthLabels = listOf(pickLabel, unpickLabel),
                                onClick = pick.onToggle,
                            )
                        }
                    }
                }
            }
            // 翻页圆点: 面板右边竖着一排, 照这一块竖着居中
            if (pager != null) {
                TvPagerDotsColumn(pager.count, pager.index, onPage = { index -> pager.onStep(index - pager.index, false) }, Modifier.align(Alignment.CenterVertically))
            }
        }
        // 一打开的焦点等弹窗的窗口拿到焦点再给 (早给的会被窗口拿到焦点时落的那一下盖掉); 落定了另一颗才能聚焦
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(windowFocused) {
            if (windowFocused && !landed) {
                landed = runCatching { (if (landOn == TvWorkIntroButton.DETAILS) detailsFocus else subscribeFocus).requestFocus() }.isSuccess
            }
        }
    }
    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        heightFraction = null,
        maxWidth = TV_SUBSCRIBE_DIALOG_NARROW,
        content = body,
    )
}

/** 简介底下那一排的两颗 */
private enum class TvWorkIntroButton { DETAILS, PICK }

/** 简介弹窗左边封面的宽 */
private val TV_SERIES_INTRO_COVER_WIDTH = 150.dp

/** 封面宽高比 (海报 2:3) */
private const val TV_SERIES_INTRO_COVER_RATIO = 2f / 3f

/** 没有封面时那一块的底色 (内容色压到这么淡) */
private const val TV_SERIES_INTRO_COVER_EMPTY_ALPHA = 0.08f

/** 简介弹窗里那一块的高 (右边一列定高, 剧情简介占剩下的): 换一部、简介取到时弹窗不变形状 */
private val TV_SERIES_INTRO_BODY_HEIGHT = 300.dp

/** 评分前面那颗星 */
private val TV_SERIES_INTRO_STAR_SIZE = 16.dp

/** 正文字体没给行高时按这么高算 */
private val TV_SERIES_INTRO_LINE_HEIGHT = 20.dp

/** 长按开简介前最多等剧情简介多久 (等到了弹出来就是最终的样子) */
internal const val TV_SERIES_INTRO_WAIT = 500L
