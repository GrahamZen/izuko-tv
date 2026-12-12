/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration

import me.him188.ani.app.ui.foundation.tv.wall.TvWallCardSystemMenuEntry
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCard
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Rect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateMapOf
import me.him188.ani.app.data.models.trending.TrendingSubjectInfo
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.TV_OBSCURED_BACKDROP_LONG_EDGE_PX
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeExploreMetrics
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroSource
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeHeroText
import me.him188.ani.app.ui.main.LocalTouchPhoneHeaderScrim
import me.him188.ani.app.ui.main.TouchPhoneLaunch
import me.him188.ani.app.ui.main.touchPhoneHomeHeaderInset
import me.him188.ani.app.ui.main.touchPhoneTabBarInset
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * 手机上 (isTouchPhone) 探索页的热门轮播 (平板版见 TvExplorationPadCarousel.kt): 一排横卡, 这一部在中间, 前后两部小一号、压淡,
 * 从两边各露出一截; 卡片背后铺这一部的模糊底, 首页顶栏压在上面 (屏顶压一层渐暗)。标题、信息与圆点排在卡片下面, 整块跟着列表滚走。
 *
 * 所有图都裁进同一个 3 : 2 的框 (卡片的形状): 有 TMDB 横图的用横图 (居中), 没有的用 Bangumi 竖封面取靠上的一截; 框的大小不随每部变,
 * 换一部时下面的内容不跳。卡片底下垫着同形状的占位色: 图没解好时看到的是占位 (不是卡片自己的投影); 每部先查横图 (本地缓存、对应表,
 * 冷启动时内存里还没有), 查完之前只有占位, 不先露竖封面再换成横图; 查完没有横图才用竖封面, 等太久 ([PHONE_CAROUSEL_LANDSCAPE_WAIT]) 也先用竖封面。换图 (横图晚到、模糊底换成下一部) 都是旧图垫在底下、新图解好才淡入 ([PhoneCarouselSwap]), 不闪空白;
 * 一部拿到过横图就一直用它, 滑到两边也不换回竖封面。
 * 换一部 (左右滑、点两边的卡、自动轮播) 是整排卡片滚过去: 旁边那张滑到中间、变大变实, 中间那张滑到一边、变小压淡;
 * 左右滑时整排跟着手指走 ([PhoneCarouselDrag]), 松手吸到位。点中间的卡进这一部的详情页 (手势见 TvExplorationComposeWall)。
 */

/** 卡片两边离屏幕边缘 (两边的卡露出的那一条也在这里面)。 */
private val PHONE_CAROUSEL_CARD_INSET = 33.dp

/** 卡片 (所有图裁成的框) 的宽高比。 */
private const val PHONE_CAROUSEL_CARD_ASPECT = 3f / 2f

/** 卡片顶离首页顶栏下沿。 */
private val PHONE_CAROUSEL_CARD_TOP_GAP = 12.dp

private val PHONE_CAROUSEL_CARD_CORNER = 16.dp

/** 中间那张卡的投影。 */
private val PHONE_CAROUSEL_CARD_SHADOW = 12.dp

/** 卡片底下的占位色 (正文色的这么多, 叠在页面底色上): 图没解好、横图还在查时看到的就是它。 */
private const val PHONE_CAROUSEL_PLACEHOLDER_ALPHA = 0.08f

/** 一部的横图最多等这么久 (本地缓存、对应表), 还没查完就先用竖封面, 横图晚到了再淡过去。 */
private val PHONE_CAROUSEL_LANDSCAPE_WAIT = 1500.milliseconds

/** 两边的卡: 比中间那张小这么多、离它这么远, 淡到这么透。 */
private const val PHONE_CAROUSEL_SIDE_SCALE = 0.88f
private val PHONE_CAROUSEL_SIDE_GAP = 12.dp
private const val PHONE_CAROUSEL_SIDE_ALPHA = 0.5f

/** 卡片下面那一段: 卡到标题、标题行高、标题到信息、信息行高、信息到圆点、圆点高、圆点到下面列表的首组标题。 */
private val PHONE_CAROUSEL_TEXT_TOP_GAP = 14.dp
private val PHONE_CAROUSEL_TITLE_LINE = 26.dp
private val PHONE_CAROUSEL_META_GAP = 4.dp
private val PHONE_CAROUSEL_META_LINE = 20.dp
private val PHONE_CAROUSEL_DOTS_GAP = 12.dp
private val PHONE_CAROUSEL_DOTS_HEIGHT = 6.dp
private val PHONE_CAROUSEL_LIST_GAP = 16.dp
private val PHONE_CAROUSEL_TEXT_BLOCK = PHONE_CAROUSEL_TEXT_TOP_GAP + PHONE_CAROUSEL_TITLE_LINE + PHONE_CAROUSEL_META_GAP +
    PHONE_CAROUSEL_META_LINE + PHONE_CAROUSEL_DOTS_GAP + PHONE_CAROUSEL_DOTS_HEIGHT + PHONE_CAROUSEL_LIST_GAP

/** 竖封面裁进横框时对准的高度 (从上往下 22%, 人物多在上半部; 对应的竖直偏移 = 0.22 × 2 − 1)。 */
private val PHONE_CAROUSEL_COVER_ALIGNMENT = BiasAlignment(0f, -0.56f)

/** 屏顶那层渐暗的高与最深处的不透明度 (透明的首页顶栏上浅色的搜索与通知压在上面看得清)。 */
private val PHONE_CAROUSEL_TOP_SCRIM = 150.dp
private const val PHONE_CAROUSEL_TOP_SCRIM_ALPHA = 0.45f

/** 卡片背后的模糊底: 解一张长边这么多像素的小图再糊; 卡片下沿以下再淡出这么高。 */
private const val PHONE_CAROUSEL_BLUR_DECODE_LONG_EDGE_PX = 160
private val PHONE_CAROUSEL_BLUR_RADIUS = 36.dp
private val PHONE_CAROUSEL_BLUR_TAIL = 72.dp

private const val PHONE_CAROUSEL_SECONDARY_ALPHA = 0.8f

/** 没有轮播时首组标题离首页顶栏下沿。 */
private val PHONE_NO_CAROUSEL_GAP = 8.dp

/** 顶栏由透明变实色的那段滚动距离。 */
private val PHONE_HEADER_SOLID_FADE = 48.dp

private const val PHONE_CAROUSEL_CROSSFADE_MILLIS = 400
private const val PHONE_CAROUSEL_TEXT_OUT_MILLIS = 120
private const val PHONE_CAROUSEL_TEXT_IN_MILLIS = 240

/** 一排卡片吸到位 (松手、换一部) 的弹簧: 不回弹。 */
private val PHONE_CAROUSEL_SETTLE_SPEC: AnimationSpec<Float> =
    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

/**
 * 一排里摆哪几张 (离中间那张几部), 按先后取: 中间、右边、左边露出的两张, 再外面各一张 (滑动时从屏外进来)。部数少时同一部只摆先取到的那个位置。
 */
private val PHONE_CAROUSEL_STRIP_SLOTS = listOf(0, 1, -1, 2, -2)

/** [PHONE_CAROUSEL_STRIP_SLOTS] 里最远离中间几部。 */
private const val PHONE_CAROUSEL_STRIP_REACH = 2

private fun phoneCarouselCardHeight(pageWidth: Dp): Dp = (pageWidth - PHONE_CAROUSEL_CARD_INSET * 2) / PHONE_CAROUSEL_CARD_ASPECT

/** 轮播整块的高 (从屏顶算到下面列表的首组标题): 首页顶栏、卡片、卡片下面那一段, 页宽 [pageWidth]。 */
@Composable
internal fun phoneCarouselHeight(pageWidth: Dp): Dp =
    touchPhoneHomeHeaderInset() + PHONE_CAROUSEL_CARD_TOP_GAP + phoneCarouselCardHeight(pageWidth) + PHONE_CAROUSEL_TEXT_BLOCK

/** 轮播的几何 (px, 从轮播这一层的顶 = 屏顶算, 列表停在最上面时): 页宽 [pageWidth], 首页顶栏连同屏顶系统区域高 [headerInset]。 */
internal class PhoneCarouselGeometry(pageWidth: Float, headerInset: Float, density: Density) {
    val cardWidth = pageWidth - with(density) { PHONE_CAROUSEL_CARD_INSET.toPx() } * 2
    val cardHeight = cardWidth / PHONE_CAROUSEL_CARD_ASPECT
    val cardLeft = (pageWidth - cardWidth) / 2
    val cardTop = headerInset + with(density) { PHONE_CAROUSEL_CARD_TOP_GAP.toPx() }
    val corner = with(density) { PHONE_CAROUSEL_CARD_CORNER.toPx() }
    private val sideGap = with(density) { PHONE_CAROUSEL_SIDE_GAP.toPx() }

    /** 相邻两张卡中心的距离: 旁边那张 (小一号) 的内缘离中间那张 [PHONE_CAROUSEL_SIDE_GAP]。 */
    val pitch = cardWidth * (1f + PHONE_CAROUSEL_SIDE_SCALE) / 2 + sideGap

    /** 列表滚过 [scrolled] 时在 ([x], [y]) 点到的是哪一边的卡: -1 / 1, 中间那张或卡片以外为 0。 */
    fun sideAt(x: Float, y: Float, scrolled: Float): Int {
        val top = cardTop - scrolled
        if (y < top || y > top + cardHeight) return 0
        return when {
            x < cardLeft - sideGap / 2 -> -1
            x > cardLeft + cardWidth + sideGap / 2 -> 1
            else -> 0
        }
    }
}

/** 这一页的 [PhoneCarouselGeometry] (页宽 [pageWidthPx])。 */
@Composable
internal fun rememberPhoneCarouselGeometry(pageWidthPx: Float): PhoneCarouselGeometry {
    val density = LocalDensity.current
    val headerInset = with(density) { touchPhoneHomeHeaderInset().toPx() }
    return remember(pageWidthPx, headerInset, density) { PhoneCarouselGeometry(pageWidthPx, headerInset, density) }
}

/** 一部的竖封面 [url] 与条目 [subjectId]。 */
internal class PhoneCarouselCover(val url: String, val subjectId: Int)

/** 轮播里的各部: [at] 给出离当前那一部 [rel] 部的那一部 (首尾相接), 还没取到为 null。 */
internal class PhoneCarouselStrip(val at: (rel: Int) -> PhoneCarouselCover?)

/** 探索页给轮播层的各部 (见 [PhoneCarouselStrip]); 别处为空 (只画当前这一部)。 */
internal val LocalPhoneCarouselStrip = staticCompositionLocalOf<PhoneCarouselStrip?> { null }

/** 热门 [trending] 前 [size] 部轮播、当前第 [index] 部 (在轮播层里读, 自动轮播推进时只重组轮播层)。 */
@Composable
internal fun rememberPhoneCarouselStrip(
    trending: LazyPagingItems<TrendingSubjectInfo>,
    size: Int,
    index: () -> Int,
): PhoneCarouselStrip = remember(trending, size) {
    PhoneCarouselStrip { rel ->
        if (size <= 0) {
            null
        } else {
            trending.peekOrNull(((index() + rel) % size + size) % size)?.let { PhoneCarouselCover(it.imageLarge, it.bangumiId) }
        }
    }
}

/** 左右滑时手指拖着整排卡片走了多远 (px, 往左为负), 没在拖为 null。手势 (TvExplorationComposeWall) 写, 轮播层读。 */
@Stable
internal class PhoneCarouselDrag {
    var dx by mutableStateOf<Float?>(null)
}

/**
 * 探索页海报墙几何的手机版: 首组标题排在轮播下沿 ([heightPx], 从屏顶算), 列表滚过 [heightPx] 轮播就滚没了; 没有电视版背景图多出去的那截。
 */
internal fun TvNativeExploreMetrics.forTouchPhone(heightPx: Int): TvNativeExploreMetrics = copy(
    spacerPx = heightPx - listTopPx,
    heroHeaderTopPx = heightPx - listTopPx,
    carouselBottomPx = heightPx.toFloat(),
    overhangPx = 0,
)

/** 手机上探索页铺到屏底、从底栏下面透过去 (见 TouchPhoneGlassBar.kt): 列表照样画到屏底, 可见区比窗口短一截底栏, 末行才滚得出底栏。 */
@Composable
internal fun TvNativeExploreMetrics.aboveTouchPhoneTabBar(): TvNativeExploreMetrics {
    val insetPx = with(LocalDensity.current) { touchPhoneTabBarInset().roundToPx() }
    return copy(viewportPx = viewportPx - insetPx)
}

/**
 * 手机上热门取不到 (出过一次错、一部都还没拿到): 不留轮播那一块。之后自动重试的那几秒 (加载中) 照样算取不到, 拿到了才不算 ——
 * 不然重试一次轮播那块就撑开再收起一次。不是手机时一直是 false。
 */
@Composable
internal fun rememberPhoneNoCarousel(trending: LazyPagingItems<*>): Boolean {
    val phone = isTouchPhone()
    var failed by remember(trending) { mutableStateOf(false) }
    LaunchedEffect(trending, phone) {
        if (!phone) return@LaunchedEffect
        snapshotFlow { trending.itemCount to trending.loadState.refresh }.collect { (count, refresh) ->
            failed = if (count > 0) false else failed || refresh is LoadState.Error
            // 冷启动时轮播取不到: 没有要等的图, 开屏可以撤了 (见 TouchPhoneLaunchCover)
            if (failed) TouchPhoneLaunch.contentReady("no carousel")
        }
    }
    return phone && failed
}

/** 没有轮播时的手机海报墙几何: 首组标题直接排在首页顶栏下面。 */
@Composable
internal fun phoneMetricsWithoutCarousel(metrics: TvNativeExploreMetrics): TvNativeExploreMetrics {
    val topPx = with(LocalDensity.current) { (touchPhoneHomeHeaderInset() + PHONE_NO_CAROUSEL_GAP).roundToPx() }
    return metrics.forTouchPhone(topPx)
}

/**
 * 卡片里画的一张图, 属于条目 [subjectId]: 横图 ([landscape]) 居中裁, 竖封面取靠上的一截; [obscure] = 按设置打码 (解成小图糊掉)。
 */
private data class PhoneCarouselImage(val url: String, val subjectId: Int?, val landscape: Boolean, val obscure: Boolean)

/** 这一部画哪张: 有整部的横版背景图 (TMDB) 用它, 没有 (或要打码) 用竖封面。 */
private fun TvNativeHeroSource.phoneCarouselImage(): PhoneCarouselImage? {
    wall?.takeIf { it.sharp }?.let { return PhoneCarouselImage(it.url, it.subjectId, landscape = true, obscure = false) }
    cover?.let { return PhoneCarouselImage(it.url, it.subjectId, landscape = false, obscure = it.obscure) }
    return backdrop?.let { PhoneCarouselImage(it.url, it.subjectId, landscape = true, obscure = it.obscure) }
}

/** [a] 对 [n] 取模, 结果在 0 until [n]。 */
private fun floorMod(a: Int, n: Int): Int = ((a % n) + n) % n

/**
 * 换了一部 ([from] → [to], 共 [count] 部) 是往哪边走了几部: 取近的那边; 只有两部时看手指正往哪边拖 ([offset] 往右为正 = 退回上一部)。
 */
private fun phoneCarouselStep(from: Int, to: Int, count: Int, offset: Float): Int {
    if (count <= 1) return 0
    val diff = ((to - from) % count + count) % count
    return when {
        count == 2 -> if (offset > 0f) -1 else 1
        diff <= count / 2 -> diff
        else -> diff - count
    }
}

/**
 * 一块手机轮播: [source] 是当前这一部 (null = 空着), 共 [count] 部、当前第 [selected] 部; 各部的封面见 [LocalPhoneCarouselStrip]。
 * [drag] 是左右滑的手指位置。这一层从屏顶铺起, 跟着列表平移由调用方做。[pull] = 列表停在顶上往下拉开了多少 (px, 下拉刷新):
 * 卡片、标题与圆点跟着往下, 背后的模糊底与屏顶渐暗留在原地 (不露出它们的上沿)。[alpha]、[pull] 在绘制前读。
 */
@Composable
internal fun TvPhoneCarouselLayer(
    source: TvNativeHeroSource?,
    count: Int,
    selected: Int,
    drag: PhoneCarouselDrag,
    modifier: Modifier = Modifier,
    pull: () -> Float = { 0f },
    alpha: () -> Float = { 1f },
    onOpen: (() -> Unit)? = null,
) {
    val animated = LocalThemeSettings.current.visualEffects.transitions
    val wallColor = MaterialTheme.colorScheme.background
    val strip = LocalPhoneCarouselStrip.current
    val nsfw = rememberNsfwPolicy()
    val tmdb = remember { GlobalKoin.get<TmdbImageService>() }
    val sourceImage = source?.phoneCarouselImage()
    BoxWithConstraints(modifier.graphicsLayer { this.alpha = alpha() }) {
        val geometry = rememberPhoneCarouselGeometry(constraints.maxWidth.toFloat())
        val density = LocalDensity.current
        // 整排卡片离停稳的位置偏了多少 (px, 绘制前读): 拖动时跟着手指, 换了一部时先挪回原来的位置再滑回 0
        var offset by remember { mutableFloatStateOf(0f) }
        val scope = rememberCoroutineScope()
        val settleJob = remember { arrayOfNulls<Job>(1) }
        // 晚一帧才开始滑: 松手翻页时「拖动结束」比换了一部早到一帧, 先等换页落下来 (整排挪回原位) 再一起滑, 不先往回拽一下
        fun settle() {
            settleJob[0]?.cancel()
            settleJob[0] = scope.launch {
                withFrameNanos { }
                if (animated) animate(offset, 0f, animationSpec = PHONE_CAROUSEL_SETTLE_SPEC) { value, _ -> offset = value } else offset = 0f
            }
        }
        val lastSelected = remember { intArrayOf(selected) }
        // 卡片的槽位: [0] = 当前这一部的虚拟序号 (每翻一部按方向 ±1, 不取模, 连着的几部取模后各占一个槽), [1] = 记到哪个 selected 了。
        // 组合里按 selected 推进 (只是记账, 不触发重组)
        val stripSlots = remember { intArrayOf(0, selected) }
        LaunchedEffect(drag, geometry) {
            snapshotFlow { drag.dx }.collect { dx ->
                if (dx != null) {
                    settleJob[0]?.cancel()
                    offset = dx.coerceIn(-geometry.pitch, geometry.pitch)
                } else {
                    settle()
                }
            }
        }
        // 换了一部: 各卡按新的当前那一部重排, 同一帧把整排挪回原来的位置 (画出来不跳), 再滑到位
        SideEffect {
            if (lastSelected[0] != selected) {
                val step = phoneCarouselStep(lastSelected[0], selected, count, offset)
                lastSelected[0] = selected
                offset += step * geometry.pitch
                if (drag.dx == null) settle()
            }
        }
        // 各部的横图查完没有: 地址 = 查到的横图, null = 查过没有 (或等太久不等了); 不在表里 = 还在查。冷启动时 TMDB 横图的内存表是空的,
        // 先查本地缓存与对应表 (按条目 id, 不按名字搜); 另起的协程不随要查的那几部变化而取消
        val lookups = remember { mutableStateMapOf<Int, String?>() }
        val requested = remember { HashSet<Int>() }
        val lookupScope = rememberCoroutineScope()
        fun requestLandscape(id: Int) {
            if (!requested.add(id)) return
            lookupScope.launch {
                val url = try {
                    tmdb.peekCachedBackdropUrl(id) ?: run {
                        tmdb.prefetchBackdropFromMap(id)
                        tmdb.peekBackdropUrl(id)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                lookups[id] = url
            }
            lookupScope.launch {
                delay(PHONE_CAROUSEL_LANDSCAPE_WAIT)
                if (id !in lookups) lookups[id] = null
            }
        }
        // 每张卡画哪张图: 要打码的一律竖封面打码; 否则这一部拿到过的横图 (hero 那边给的、TMDB 横图内存表里有的、上面查到的, 先到的为准,
        // 之后一直用它: 滑来滑去不换图); 还在查时 null (卡片只画占位), 查完没有才是竖封面
        val landscapes = remember { HashMap<Int, PhoneCarouselImage>() }
        fun imageOf(cover: PhoneCarouselCover): PhoneCarouselImage? {
            val id = cover.subjectId
            if (nsfw.blurs(id)) return PhoneCarouselImage(cover.url, id, landscape = false, obscure = true)
            landscapes[id]?.let { return it }
            val landscape = sourceImage?.takeIf { it.subjectId == id && it.landscape }
                ?: tmdb.peekBackdropUrl(id)?.let { PhoneCarouselImage(it, id, landscape = true, obscure = false) }
                ?: lookups[id]?.let { PhoneCarouselImage(it, id, landscape = true, obscure = false) }
            if (landscape != null) {
                landscapes[id] = landscape
                return landscape
            }
            if (id !in lookups) return null
            return PhoneCarouselImage(cover.url, id, landscape = false, obscure = false)
        }
        val stripIds = if (strip == null || count <= 0) emptyList() else PHONE_CAROUSEL_STRIP_SLOTS.mapNotNull { strip.at(it)?.subjectId }
        LaunchedEffect(stripIds) { stripIds.forEach { requestLandscape(it) } }
        // 模糊底跟着中间那张: 它还在查横图时先不铺 (不先糊一张竖封面)
        val center = if (strip != null) strip.at(0)?.let { imageOf(it) } else sourceImage
        // 卡片背后的模糊底: 当前这一部, 换一部时下一部的解好才淡过去; 往下淡进卡片墙底色
        if (center != null) {
            val blurHeight = with(density) { (geometry.cardTop + geometry.cardHeight).toDp() } + PHONE_CAROUSEL_BLUR_TAIL
            Box(Modifier.fillMaxWidth().height(blurHeight)) {
                PhoneCarouselSwap(center, animated, Modifier.fillMaxSize()) { image, onLoaded, layer ->
                    PhoneCarouselBlur(image, onLoaded, layer)
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to wallColor.copy(alpha = 0.2f),
                            0.55f to wallColor.copy(alpha = 0.55f),
                            1f to wallColor,
                        ),
                    ),
                )
            }
        }
        Box(
            Modifier.fillMaxWidth().height(PHONE_CAROUSEL_TOP_SCRIM).background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = PHONE_CAROUSEL_TOP_SCRIM_ALPHA),
                    0.55f to Color.Black.copy(alpha = PHONE_CAROUSEL_TOP_SCRIM_ALPHA * 0.55f),
                    1f to Color.Transparent,
                ),
            ),
        )
        // 一排卡片: 每张占一个固定的槽 (按「虚拟序号」取模, 见 [stripSlots]), 槽按固定顺序组合 —— 换一部时只有移出去的那个槽换成新进来的那一部
        // (在屏外), 其余几张的组合原样留着、不挪位、不重新解图。按部或按远近排的话换一部时各张要挪位或从头删掉一张,
        // 那样整排的组合会重建, 重建的那一帧卡片是空的。叠放按远近 (zIndex, 都在模糊底与屏顶渐暗之上), 中间那张压在最上面
        val indexOf = { rel: Int -> ((selected + rel) % count + count) % count }
        if (stripSlots[1] != selected) {
            stripSlots[0] += phoneCarouselStep(stripSlots[1], selected, count, 0f)
            stripSlots[1] = selected
        }
        // 中间那张在窗口里的位置 (长按出系统菜单时现取, 见下)
        val centerCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
        val shown = mutableSetOf<Int>()
        val rels = PHONE_CAROUSEL_STRIP_SLOTS.filter { rel ->
            count > 0 && shown.add(indexOf(rel)) && (rel == 0 || strip != null)
        }
        for (slot in PHONE_CAROUSEL_STRIP_SLOTS.indices) {
            val rel = rels.firstOrNull { floorMod(stripSlots[0] + it, PHONE_CAROUSEL_STRIP_SLOTS.size) == slot } ?: continue
            val cover = strip?.at(rel)
            // 这一部还没取到 (列表没加载到它) 就不摆; 取到了但横图还在查时摆一张只有占位的卡
            if (cover == null && (rel != 0 || sourceImage == null)) continue
            val image = if (cover != null) imageOf(cover) else sourceImage
            key(slot) {
                PhoneCarouselCard(
                    image, rel, geometry, { offset }, pull, animated, Modifier.zIndex((PHONE_CAROUSEL_STRIP_REACH + 1 - abs(rel)).toFloat()),
                    onPlaced = if (rel == 0) ({ centerCoordinates[0] = it }) else null,
                )
            }
        }
        // 中间那张同海报卡一样长按出系统的菜单 (iPhone, 见 TvWallCardSystemMenu); 点预览同点它 ([onOpen])。轮播淡没时不认.
        // 预览上的大图就是卡上画着的那张横图 (不给竖封面); 竖封面裁的、要打码的不给, 预览只用卡片那一块的快照
        val centerCover = strip?.at(0)
        val centerId = centerCover?.subjectId ?: source?.text?.subjectId
        if (onOpen != null && centerId != null && count > 0) {
            val text = source?.text?.takeIf { it.subjectId == centerId }
            TvWallCardSystemMenuEntry(
                card = TvNativeCard(
                    imageUrl = center?.takeIf { it.landscape && !it.obscure && it.subjectId == centerId }?.url,
                    title = text?.title.orEmpty(),
                    subtitle = text?.meta?.joinToString("") { it.text }?.takeIf { it.isNotBlank() },
                    subjectId = centerId,
                ),
                cover = {
                    val coordinates = centerCoordinates[0]?.takeIf { it.isAttached }
                    if (coordinates == null || alpha() < 0.5f) Rect.Zero else coordinates.boundsInWindow()
                },
                cornerPx = geometry.corner,
                onClick = onOpen,
            )
        }
        // 卡片下面: 标题、信息、圆点
        Column(
            Modifier.fillMaxWidth()
                .offset { IntOffset(0, (geometry.cardTop + geometry.cardHeight + pull()).roundToInt()) }
                .padding(start = 24.dp, end = 24.dp, top = PHONE_CAROUSEL_TEXT_TOP_GAP),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(
                source?.text,
                Modifier.fillMaxWidth().height(PHONE_CAROUSEL_TITLE_LINE + PHONE_CAROUSEL_META_GAP + PHONE_CAROUSEL_META_LINE),
                transitionSpec = {
                    val content = if (animated) {
                        fadeIn(tween(PHONE_CAROUSEL_TEXT_IN_MILLIS, delayMillis = PHONE_CAROUSEL_TEXT_OUT_MILLIS)) togetherWith
                            fadeOut(tween(PHONE_CAROUSEL_TEXT_OUT_MILLIS, easing = LinearEasing))
                    } else {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    }
                    content using SizeTransform(clip = false) { _, _ -> snap() }
                },
                contentKey = { it?.subjectId },
                contentAlignment = Alignment.TopCenter,
                label = "phoneCarouselText",
            ) { text ->
                if (text != null) PhoneCarouselText(text) else Box(Modifier.fillMaxWidth())
            }
            if (count > 1) {
                TvPadCarouselDots(count, selected, Modifier.padding(top = PHONE_CAROUSEL_DOTS_GAP).height(PHONE_CAROUSEL_DOTS_HEIGHT))
            }
        }
    }
}

/**
 * 一排里的一张卡 (离当前那一部 [rel] 部): 横摆在 [rel] 个卡距加整排的偏移 ([offset], 绘制前读) 处, 往下拉开时下移 [pull]; 离中间越远越小、越淡,
 * 到一个卡距外就是两边那张的样子。底下一直垫着占位色 (图没解好、[image] 为 null 即横图还在查时看到的是它, 不是投影); 图换了 (横图晚到) 解好才在卡里淡入。
 */
@Composable
private fun PhoneCarouselCard(
    image: PhoneCarouselImage?,
    rel: Int,
    geometry: PhoneCarouselGeometry,
    offset: () -> Float,
    pull: () -> Float,
    animated: Boolean,
    modifier: Modifier = Modifier,
    /** 卡片画在哪 (挪到位、缩放之后的位置; 中间那张长按出系统菜单时按它找, 见 TvWallCardSystemMenuEntry); null = 不记。 */
    onPlaced: ((LayoutCoordinates) -> Unit)? = null,
) {
    val density = LocalDensity.current
    Box(
        modifier
            .size(with(density) { geometry.cardWidth.toDp() }, with(density) { geometry.cardHeight.toDp() })
            .offset { IntOffset((geometry.cardLeft + rel * geometry.pitch + offset()).roundToInt(), (geometry.cardTop + pull()).roundToInt()) }
            .graphicsLayer {
                val t = (abs(rel * geometry.pitch + offset()) / geometry.pitch).coerceIn(0f, 1f)
                val scale = lerp(1f, PHONE_CAROUSEL_SIDE_SCALE, t)
                scaleX = scale
                scaleY = scale
                this.alpha = lerp(1f, PHONE_CAROUSEL_SIDE_ALPHA, t)
                shadowElevation = lerp(PHONE_CAROUSEL_CARD_SHADOW.toPx(), 0f, t)
                shape = RoundedCornerShape(geometry.corner)
                clip = true
            }
            // 记位置要在挪到位 (offset) 之后: 写在前面量到的是挪动之前、轮播那一层左上角的框
            .then(if (onPlaced != null) Modifier.onGloballyPositioned(onPlaced) else Modifier)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = PHONE_CAROUSEL_PLACEHOLDER_ALPHA)),
    ) {
        if (image != null) {
            PhoneCarouselSwap(image, animated, Modifier.fillMaxSize()) { shown, onLoaded, layer ->
                PhoneCarouselPicture(
                    shown,
                    {
                        onLoaded()
                        // 冷启动时中间那张画出来了, 开屏可以撤了 (见 TouchPhoneLaunchCover)
                        if (rel == 0) TouchPhoneLaunch.contentReady("carousel picture")
                    },
                    layer,
                )
            }
        }
    }
}

/**
 * 换图不闪: [image] 换了时旧的那张照旧画在底下, 新的一张 ([layer] 画, 解好时调 onLoaded) 叠在上面, 解好了才淡入 ([animated] 关了直接换),
 * 淡完撤掉旧的。新图解不出来就一直停在旧图上。各张按图本身记组合 (新图淡完变成底下那张时不重建, 不再解一次)。
 */
@Composable
private fun PhoneCarouselSwap(
    image: PhoneCarouselImage,
    animated: Boolean,
    modifier: Modifier,
    layer: @Composable (image: PhoneCarouselImage, onLoaded: () -> Unit, modifier: Modifier) -> Unit,
) {
    var shown by remember { mutableStateOf(image) }
    Box(modifier) {
        val layers = if (image == shown) listOf(shown) else listOf(shown, image)
        for (current in layers) {
            key(current) {
                val incoming = current != shown
                val alpha = remember { Animatable(if (incoming) 0f else 1f) }
                var loaded by remember { mutableStateOf(false) }
                if (incoming) {
                    LaunchedEffect(loaded) {
                        if (!loaded) return@LaunchedEffect
                        if (animated) alpha.animateTo(1f, tween(PHONE_CAROUSEL_CROSSFADE_MILLIS, easing = LinearEasing)) else alpha.snapTo(1f)
                        shown = current
                    }
                }
                layer(current, { loaded = true }, Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value })
            }
        }
    }
}

/** 一张图裁进框里: 横图居中, 竖封面取靠上的一截。解好时调 [onLoaded]。 */
@Composable
private fun PhoneCarouselPicture(image: PhoneCarouselImage, onLoaded: () -> Unit, modifier: Modifier) {
    AsyncImage(
        image.url,
        contentDescription = null,
        modifier,
        onSuccess = { onLoaded() },
        alignment = if (image.landscape) Alignment.Center else PHONE_CAROUSEL_COVER_ALIGNMENT,
        contentScale = ContentScale.Crop,
        downsampleLongEdgePx = if (image.obscure) TV_OBSCURED_BACKDROP_LONG_EDGE_PX else null,
    )
}

/** 卡片背后的模糊底: 同一张图解成小图再糊。解好时调 [onLoaded]。 */
@Composable
private fun PhoneCarouselBlur(image: PhoneCarouselImage, onLoaded: () -> Unit, modifier: Modifier) {
    AsyncImage(
        image.url,
        contentDescription = null,
        modifier.blur(PHONE_CAROUSEL_BLUR_RADIUS),
        onSuccess = { onLoaded() },
        alignment = if (image.landscape) Alignment.Center else PHONE_CAROUSEL_COVER_ALIGNMENT,
        contentScale = ContentScale.Crop,
        downsampleLongEdgePx = PHONE_CAROUSEL_BLUR_DECODE_LONG_EDGE_PX,
    )
}

/** 标题 (一行) 与信息行 (★评分 · 播出状态 · 集数 · 开播年月), 居中。 */
@Composable
private fun PhoneCarouselText(text: TvNativeHeroText) {
    val contentColor = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text.title,
            color = contentColor,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 26.sp),
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (text.infoReady && (text.rating != null || text.meta.isNotEmpty())) {
            Text(
                buildAnnotatedString {
                    text.rating?.let {
                        append("★ ")
                        append(it)
                    }
                    // 信息行各段在电视版里用空格隔开 (开播年月前空四格), 这里一律用「 · 」
                    text.meta.map { it.text.trim() }.filter { it.isNotEmpty() && it != "·" }.forEach {
                        if (length > 0) append(" · ")
                        append(it)
                    }
                },
                Modifier.padding(top = PHONE_CAROUSEL_META_GAP),
                color = contentColor.copy(alpha = PHONE_CAROUSEL_SECONDARY_ALPHA),
                style = MaterialTheme.typography.labelLarge.copy(lineHeight = 20.sp),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 首页顶栏的底色跟着轮播走 (见 TouchPhoneHeaderScrim): 轮播压在顶栏下面时透明, 轮播下沿 (列表的首组标题) 滚到离顶栏下沿
 * [PHONE_HEADER_SOLID_FADE] 以内时渐渐变成实色。[scrolledPx] 是列表滚过的量, [carouselHeightPx] 轮播整块的高。不在手机首页里不做什么。
 */
@Composable
internal fun TouchPhoneCarouselHeaderSync(scrolledPx: () -> Int, carouselHeightPx: Int) {
    val scrim = LocalTouchPhoneHeaderScrim.current ?: return
    val density = LocalDensity.current
    val headerPx = with(density) { touchPhoneHomeHeaderInset().toPx() }
    val fadePx = with(density) { PHONE_HEADER_SOLID_FADE.toPx() }
    LaunchedEffect(scrim, carouselHeightPx, headerPx, fadePx) {
        snapshotFlow { scrolledPx() }.collect { scrolled ->
            val start = carouselHeightPx - headerPx - fadePx
            scrim.solid = ((scrolled - start) / fadePx).coerceIn(0f, 1f)
            scrim.scrolledPx = scrolled.coerceAtLeast(0)
        }
    }
}
