/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.LocalImageCrossfade
import me.him188.ani.app.ui.foundation.effects.featherLeftAndBottom
import me.him188.ani.app.ui.foundation.tv.TV_OBSCURED_BACKDROP_LONG_EDGE_PX
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.main.tvRailInsetPending
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroSource
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroText
import me.him188.ani.app.ui.foundation.tv.nativeview.tvPadHeroBlurSpec
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.rememberTvTitleLogoBox
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

/*
 * 平板版的 hero 画法 (轮播的样子), 触屏上 (平板 / iPad) 用: 探索页的热门轮播与各海报墙的
 * hero 态共用. 整块铺这一部的模糊图 (糊到 hero 态整页模糊背景那一档, 见 tvPadHeroBlurSpec), 越往下越接近卡片墙的底色;
 * 右上角清晰的横版图, 左缘与下缘羽化进模糊底; 文字贴在左下、往上长.
 * 换一部的过渡固定一种: 新图在旧图上淡入, 旧字淡出、新字从右边滑一小段淡入.
 */

/**
 * 一块平板版 hero: [source] 是这一部 (null = 空着). 文字左缘在 [textStart], 下缘离这块的底边 [textBottom], 标题宽按 [pageWidth] 的比例,
 * 简介最多 [summaryMaxLines] 行.
 * [ownBlur] = 自己铺模糊底与往下渐变的墙色; 整页底下已经铺着同一部的模糊背景 (hero 态用模糊背景) 时传 false, 只画羽化的横版图.
 * [backdropAlpha] / [textAlpha] 在绘制阶段读 ([overlay] 跟文字一起淡); 整块的淡入淡出照这两个分到各层上给, 别在外面再套一层透明: 外面那层不透明度不到 1 时整块先画进
 * 这一块大小的离屏层, 放大出框的图、往下拉出框的字与圆点被裁成一条硬边. [backdropShift] = 图 (连同模糊底) 比整块多出来的纵向位移 (px, 绘制阶段读): 轮播往下翻时图比文字多上移一截,
 * 两者错开 (同电视). [overlay] 画在最上面 (轮播的圆点).
 * [pull] = 往下拉出大图拉开了多少 (px, 绘制阶段读; 见 TvPadHeroGeometry 的「往下拉出大图」): 图连同模糊底以右上角为轴放大、左缘羽化收窄,
 * 标题以下几行淡没、标题落到它们原来的底边, 文字与 [overlay] 跟着往下走.
 * [hideLeaving] = 换到这一部的那一刻读一次, 为 true 时离开的那一部当场藏掉: 轮播淡入下一部的途中退回来时, 底下的上一部当场完整露出来.
 * 不靠过渡的时长做: 途中掉头的过渡一律按弹簧收尾, 几百毫秒里两部叠着.
 *
 * 图与文字两处过渡都只拿「哪一部」当状态, 内容按那一部最近的一份画: 同一部的内容在过渡途中又变了 (图晚一两帧换过来、条目信息或 logo 晚到),
 * 拿整份内容当状态的话 AnimatedContent 会把正在离开的那一部整个扔掉, 新图还没淡入就先露出底色. 图还是上一部的 ([TvNativeHeroSource.dimming])
 * 时先不换.
 */
@Composable
internal fun TvPadHeroLayer(
    source: TvNativeHeroSource?,
    textStart: Dp,
    textBottom: Dp,
    pageWidth: Dp,
    modifier: Modifier = Modifier,
    summaryMaxLines: Int = TV_PAD_HERO_SUMMARY_LINES,
    ownBlur: Boolean = true,
    backdropAlpha: () -> Float = { 1f },
    textAlpha: () -> Float = { 1f },
    backdropShift: () -> Float = { 0f },
    pull: () -> Float = { 0f },
    hideLeaving: () -> Boolean = { false },
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val animated = LocalThemeSettings.current.visualEffects.transitions
    val slidePx = with(LocalDensity.current) { TV_PAD_HERO_TEXT_SLIDE.roundToPx() }
    // 手机 ([isTouchPhone]) 屏窄: 文字块左右各留 [textStart] 铺满整宽, 简介与标题同宽; 平板按页宽的比例
    val phone = isTouchPhone()
    // 图高 = 这一块的高 (横版图铺满高度), 图宽照 16:9 (宽不过这一块)
    var heightPx by remember { mutableIntStateOf(0) }
    var widthPx by remember { mutableIntStateOf(0) }
    // iPad 侧边栏展开 / 收起途中 ([textStart] 与 [pageWidth] 跟着让位宽逐帧在变): 文字宽照过渡完的起点与页宽算, 换行与截断当场就是最终的样子,
    // 过渡中只有位置跟着挪 (同 iOS 的做法: 排版一次排到终态, 动画只动位置; 逐帧重排的话字一路在换行)。收起时字块比此刻能放的宽,
    // 过渡那一下右缘会压到图上一点
    val pending = tvRailInsetPending()
    val finalTextStart = textStart + pending
    val finalPageWidth = pageWidth - pending
    val designTextWidth = if (phone) finalPageWidth - finalTextStart * 2 else finalPageWidth * TV_PAD_HERO_TITLE_WIDTH_FRACTION
    // 平板: 文字的右缘不伸进右上角横图不透明的那部分 (图的左缘羽化到 [TV_PAD_HERO_LEFT_FADE_END] 处才不透明, 压在羽化那段上读得清):
    // iPad 侧边栏展开时文字起点右移, 宽度跟着收, 字不压到图上。收得太窄 (不到原来的 [TV_PAD_HERO_TEXT_MIN_SHARE]) 时不再收
    val textWidth = if (phone || heightPx == 0 || widthPx == 0) {
        designTextWidth
    } else {
        val artWidthPx = minOf(heightPx * 16f / 9f, widthPx.toFloat())
        val opaqueFromPx = widthPx - artWidthPx * (1f - TV_PAD_HERO_LEFT_FADE_END)
        val available = with(LocalDensity.current) { opaqueFromPx.toDp() } - finalTextStart
        available.coerceIn(designTextWidth * TV_PAD_HERO_TEXT_MIN_SHARE, designTextWidth)
    }
    val summaryFraction = if (phone) 1f else TV_PAD_HERO_SUMMARY_WIDTH_FRACTION / TV_PAD_HERO_TITLE_WIDTH_FRACTION
    var detailHeightPx by remember { mutableIntStateOf(0) }
    val picture = rememberLastWhere(source) { it?.dimming != true }
    val pictureId = picture?.rawSubjectId
    val hideLeavingPicture = remember(pictureId) { hideLeaving() }
    val textId = source?.text?.subjectId
    // 文字藏起来 (null: 滚动 / 连发中) 时照常淡出
    val hideLeavingText = remember(textId) { textId != null && hideLeaving() }
    val reveal = { tvPadPullReveal(pull(), heightPx.toFloat()) }
    val leftFade = { tvPadPullLeftFade(reveal(), TV_PAD_HERO_LEFT_FADE_START, TV_PAD_HERO_LEFT_FADE_END) }
    Box(
        modifier.onSizeChanged {
            heightPx = it.height
            widthPx = it.width
        },
    ) {
        AnimatedContent(
            pictureId,
            Modifier.fillMaxSize().graphicsLayer {
                alpha = backdropAlpha()
                translationY = backdropShift()
                val zoom = tvPadPullZoom(pull(), size.height)
                transformOrigin = TransformOrigin(1f, 0f)
                scaleX = zoom
                scaleY = zoom
            },
            transitionSpec = {
                // 新的一部在旧的上面淡入 (旧的一直不透明, 中间不会变暗)
                // 不裁到这一块: 放大时这一块的边落在小数坐标上, 裁剪那一列只盖一部分, 透出底色闪一下; 往外多铺的几截 (见 TvPadHeroBackdrop) 要露出来
                (fadeIn(tween(TV_PAD_HERO_CROSSFADE_MILLIS, easing = LinearEasing)) togetherWith ExitTransition.KeepUntilTransitionsFinished)
                    .using(SizeTransform(clip = false))
            },
            label = "padHeroBackdrop",
        ) { id ->
            val shown = rememberLastWhere(picture) { it?.rawSubjectId == id }
            if (shown != null) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (hideLeavingPicture && id != pictureId) 0f else 1f }) {
                    TvPadHeroBackdrop(shown, ownBlur, leftFade)
                }
            }
        }
        AnimatedContent(
            textId,
            Modifier.align(Alignment.BottomStart)
                .padding(start = textStart, bottom = textBottom)
                .width(textWidth)
                .graphicsLayer {
                    alpha = textAlpha()
                    translationY = pull().coerceAtLeast(0f) + detailHeightPx * tvPadPullTitleDrop(reveal())
                },
            transitionSpec = {
                // 同电视版 hero 文字块 (TvWallHeroText): 旧字淡出, 新字晚一拍从右边滑一小段 ([TV_PAD_HERO_TEXT_SLIDE]) 淡入.
                // 文字块往上长、高度随内容变: 大小当场换, 不做动画 (做的话条目信息晚到时字会跟着块挪)
                val content = if (animated) {
                    (fadeIn(tween(TV_PAD_HERO_TEXT_IN_MILLIS, delayMillis = TV_PAD_HERO_TEXT_OUT_MILLIS)) +
                            slideInHorizontally(tween(TV_PAD_HERO_TEXT_IN_MILLIS, delayMillis = TV_PAD_HERO_TEXT_OUT_MILLIS)) { slidePx })
                        .togetherWith(fadeOut(tween(TV_PAD_HERO_TEXT_OUT_MILLIS, easing = LinearEasing)))
                } else {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                }
                content using SizeTransform(clip = false) { _, _ -> snap() }
            },
            contentAlignment = Alignment.BottomStart,
            label = "padHeroText",
        ) { id ->
            val text = rememberLastWhere(source?.text) { it?.subjectId == id }
            // 藏着 (滚动 / 连发中) 时也占满宽度: 块宽变成 0 的话, 外面定宽的约束会把它摆在正中, 正在淡出的旧字整块往右挪半个块宽
            if (text != null) {
                Box(Modifier.graphicsLayer { alpha = if (hideLeavingText && id != textId) 0f else 1f }) {
                    TvPadHeroText(
                        text,
                        textWidth,
                        summaryFraction,
                        summaryMaxLines,
                        detailAlpha = { tvPadPullDetailAlpha(reveal()) },
                        onDetailHeight = { detailHeightPx = it },
                    )
                }
            } else {
                Box(Modifier.fillMaxWidth())
            }
        }
        Box(
            Modifier.matchParentSize().graphicsLayer {
                alpha = textAlpha()
                translationY = pull().coerceAtLeast(0f)
            },
        ) { overlay() }
    }
}

/** 最近一份满足 [accept] 的 [value]; 还没有过时是 null. */
@Composable
private fun <T> rememberLastWhere(value: T, accept: (T) -> Boolean): T? {
    val last = remember { Ref<T>() }
    if (accept(value)) last.value = value
    return last.value
}

/** 一部的画面: ([ownBlur] 时) 模糊底与往下渐变的墙色 + 顶边压暗, 右上角羽化的横版图 (左缘羽化的起止 [leftFade] 绘制阶段读). */
@Composable
private fun TvPadHeroBackdrop(source: TvNativeHeroSource, ownBlur: Boolean, leftFade: () -> Pair<Float, Float>) {
    val backdrop = source.backdrop
    val wallColor = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize()) {
        if (ownBlur) {
            // 底下铺同一部的模糊版 (整部的横版图, 没有就用背景图), 越往下越接近墙的底色
            val blurUrl = source.wall?.url ?: backdrop?.url
            if (blurUrl != null) TvPadHeroBlur(blurUrl)
            // 渐变往下多盖出 [TV_PAD_HERO_FLOOR_OVERHANG] (过了下缘就是墙色): 模糊图与渐变的下缘落在同一条小数坐标上时, 缩放途中边缘那一行
            // 两层都只盖了一部分, 模糊图会从渐变底下透出来亮一下. 多出来那截是墙色画在墙色上, 看不出来
            Box(
                Modifier.padHeroLeftBleed().fillMaxSize().drawBehind {
                    val brush = Brush.verticalGradient(
                        0f to wallColor.copy(alpha = TV_PAD_HERO_BLUR_DIM_ALPHA),
                        TV_PAD_HERO_FLOOR_START to wallColor.copy(alpha = TV_PAD_HERO_BLUR_DIM_ALPHA),
                        1f to wallColor,
                        startY = 0f,
                        endY = size.height,
                    )
                    drawRect(brush, size = Size(size.width, size.height + TV_PAD_HERO_FLOOR_OVERHANG.toPx()))
                },
            )
        }
        // 右上角清晰的横版图 (继续观看的条目是下一集剧照, 模糊底照旧是整部那张), 左缘与下缘羽化进模糊底
        if (backdrop != null) {
            AsyncImage(
                backdrop.url,
                contentDescription = null,
                Modifier.align(Alignment.TopEnd)
                    .fillMaxHeight()
                    .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
                    .featherLeftAndBottom(leftFade, TV_PAD_HERO_BOTTOM_FADE_START),
                contentScale = ContentScale.Crop,
                downsampleLongEdgePx = if (backdrop.obscure) TV_OBSCURED_BACKDROP_LONG_EDGE_PX else null,
            )
        }
        if (ownBlur) {
            // 顶边压一点暗, 给状态栏垫底
            Box(
                Modifier.fillMaxWidth().fillMaxHeight(TV_PAD_HERO_TOP_SCRIM_FRACTION).background(
                    Brush.verticalGradient(0f to Color.Black.copy(alpha = TV_PAD_HERO_TOP_SCRIM_ALPHA), 1f to Color.Transparent),
                ),
            )
        }
    }
}

/**
 * 模糊底: [url] 糊到 [tvPadHeroBlurSpec] 那一档 (同 hero 态整页的模糊背景, 同一个缓存键), 不压暗 (压暗与往下渐变的墙色另盖一层);
 * 解好淡入 (同 AsyncImage 加载完的淡入, 视觉效果流畅档不淡).
 */
@Composable
private fun TvPadHeroBlur(url: String) {
    val spec = tvPadHeroBlurSpec()
    var size by remember { mutableStateOf(IntSize.Zero) }
    // 量尺寸挂在外面这一层: 还没有图时也要量出来, 才知道按多大解
    Box(Modifier.padHeroLeftBleed().fillMaxSize().onSizeChanged { size = it }) {
        if (size.width > 0 && size.height > 0) {
            val image = rememberTvWallBlurred(url, size, spec)
            val shown by animateFloatAsState(
                if (image != null) 1f else 0f,
                if (LocalImageCrossfade.current) tween(TV_PAD_HERO_BLUR_FADE_MILLIS) else snap(),
                label = "padHeroBlur",
            )
            if (image != null) TvWallBlurredImage(image, Modifier.graphicsLayer { alpha = shown })
        }
    }
}

/**
 * 文字: 标题 (或标题 logo)、评分与信息行、下一集 / 开始观看那一行、简介 (分段换行压成一段, 最多 [summaryMaxLines] 行).
 * 标题以下几行的透明度 [detailAlpha] 绘制阶段读, 它们占的高度 (连同与标题的间距) 报给 [onDetailHeight] (往下拉出大图时标题落下去的距离).
 */
@Composable
private fun TvPadHeroText(
    text: TvNativeHeroText,
    titleWidth: Dp,
    summaryFraction: Float,
    summaryMaxLines: Int,
    detailAlpha: () -> Float = { 1f },
    onDetailHeight: (Int) -> Unit = {},
) {
    val contentColor = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth()) {
        TvPadHeroTitle(text, titleWidth, contentColor)
        Column(Modifier.fillMaxWidth().onSizeChanged { onDetailHeight(it.height) }.graphicsLayer { alpha = detailAlpha() }) {
            TvPadHeroDetails(text, contentColor, summaryFraction, summaryMaxLines)
        }
    }
}

/** 标题以下几行 (见 [TvPadHeroText]). */
@Composable
private fun TvPadHeroDetails(text: TvNativeHeroText, contentColor: Color, summaryFraction: Float, summaryMaxLines: Int) {
    val typography = MaterialTheme.typography
    if (text.infoReady && (text.rating != null || text.meta.isNotEmpty())) {
        Text(
            buildAnnotatedString {
                text.rating?.let {
                    append("★ ")
                    append(it)
                    append("    ")
                }
                withStyle(SpanStyle(color = contentColor.copy(alpha = TV_PAD_HERO_SECONDARY_ALPHA))) {
                    text.meta.forEach { append(it.text) }
                }
            },
            Modifier.padding(top = TV_PAD_HERO_LINE_GAP),
            color = contentColor,
            style = typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    text.status?.let { status ->
        val line = buildString {
            append(status.lead)
            status.name?.let { append(" · ").append(it) }
            status.tail?.let { append(it) }
        }
        Text(
            line,
            Modifier.padding(top = TV_PAD_HERO_LINE_GAP),
            color = Color(status.color),
            style = typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val summary = remember(text.summary) { tvPadHeroSummary(text.summary) }
    if (summary.isNotEmpty()) {
        Text(
            summary,
            Modifier.padding(top = TV_PAD_HERO_LINE_GAP).fillMaxWidth(summaryFraction),
            color = contentColor.copy(alpha = TV_PAD_HERO_SECONDARY_ALPHA),
            style = typography.bodyMedium,
            maxLines = summaryMaxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 标题: 有标题 logo 就画 logo, 否则加粗的文字标题. logo 照电视版的大小规则 (面积大致相同, 越宽越矮), 高度上限放宽到
 * [TV_PAD_HERO_LOGO_TALL_SCALE] 倍: 竖版 logo 在电视版里先碰到高度上限、面积只有横版的一半不到, 这里文字块往上长、空间够, 让它也按面积放大.
 */
@Composable
private fun TvPadHeroTitle(text: TvNativeHeroText, width: Dp, color: Color) {
    val density = LocalDensity.current
    val logo = text.logo
    val tvBox = rememberTvTitleLogoBox(with(density) { width.roundToPx() })
    if (logo != null && tvBox != null) {
        val box = remember(tvBox) { tvBox.copy(maxHeightPx = (tvBox.maxHeightPx * TV_PAD_HERO_LOGO_TALL_SCALE).roundToInt()) }
        val size = box.sizeOf(logo.aspectRatio)
        with(density) {
            AsyncImage(
                logo.url(size.widthPx),
                contentDescription = text.title,
                Modifier.size(size.widthPx.toDp(), size.heightPx.toDp()),
                contentScale = ContentScale.Fit,
            )
        }
    } else {
        Text(
            text.title,
            color = color,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}


/** 模糊底解好后淡入多久 (同 AsyncImage 加载完的淡入). */
private const val TV_PAD_HERO_BLUR_FADE_MILLIS = 200

/** 模糊底上整层压的一层墙色, 让文字在任何画面上都读得清. */
private const val TV_PAD_HERO_BLUR_DIM_ALPHA = 0.35f

/**
 * 模糊底与往下渐变的墙色往左多铺 [TV_PAD_HERO_LEFT_BLEED] (宽多出这么多、往左挪这么多): 往下拉出大图时整块以右上角为轴放大, 刚开始放大时
 * 左缘落在屏幕左边不到一个像素的小数坐标上, 屏幕最左那一列只盖了一部分, 透出底色闪一下 (Skia 按覆盖比例混合); 多铺一截后那一列落在里面.
 */
private fun Modifier.padHeroLeftBleed(): Modifier = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val bleed = TV_PAD_HERO_LEFT_BLEED.roundToPx()
    val width = constraints.maxWidth + bleed
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
}

/** 模糊底往左多铺的一截 (见 [padHeroLeftBleed]). */
private val TV_PAD_HERO_LEFT_BLEED = 4.dp

/** 往墙色渐变的那层比模糊底多盖出的一截 (见 TvPadHeroBackdrop): 盖住模糊底下缘那一行半透的像素. */
private val TV_PAD_HERO_FLOOR_OVERHANG = 2.dp

private const val TV_PAD_HERO_TOP_SCRIM_FRACTION = 0.18f
private const val TV_PAD_HERO_TOP_SCRIM_ALPHA = 0.35f

private const val TV_PAD_HERO_SECONDARY_ALPHA = 0.75f
private val TV_PAD_HERO_LINE_GAP = 8.dp

/** 换一部的过渡: 背景图在旧图上淡入; 文字同电视版 hero 文字块 (旧字淡出, 新字晚一拍滑一小段淡入). */
private const val TV_PAD_HERO_CROSSFADE_MILLIS = 600

/** 换了一部之后画面过这么久才换到一半: 在这之前看到的主要还是上一部. */
internal val TV_PAD_HERO_CROSSFADE_HALFWAY = (TV_PAD_HERO_CROSSFADE_MILLIS / 2).milliseconds
private const val TV_PAD_HERO_TEXT_OUT_MILLIS = 120
private const val TV_PAD_HERO_TEXT_IN_MILLIS = 240
private val TV_PAD_HERO_TEXT_SLIDE = 14.dp
