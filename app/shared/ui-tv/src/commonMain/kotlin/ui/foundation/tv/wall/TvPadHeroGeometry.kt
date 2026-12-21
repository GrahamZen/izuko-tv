/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.tv.TvBackdropFade
import me.him188.ani.app.ui.foundation.tv.TvBackdropTreatment

/*
 * 平板版 hero (探索页的热门轮播与各海报墙的 hero 态) 的摆法, iPad 的 Compose 海报墙 (TvPadHeroLayer) 与安卓平板模式的原生海报墙
 * (TvNativePadHero) 共用: 一块铺到卡片区 (轮播区底边 / 聚焦行的组标题、行顶) 为止, 右上角一张清晰的横版图 (高度铺满这一块, 左缘与下缘
 * 羽化进底下的模糊底), 文字贴左下往上长.
 */

/** 海报墙 hero 态的文字块下沿离这块底边 (聚焦行的组标题 / 行顶) 多远. */
internal val TV_PAD_HERO_TEXT_BOTTOM = 20.dp

/** 简介行数: 轮播 (下面有按钮) 三行; 海报墙 hero 态没有按钮, 多放两行, 文字块照样往上长到轮播文字的高度附近. */
internal const val TV_PAD_HERO_SUMMARY_LINES = 3
internal const val TV_PAD_HERO_WALL_SUMMARY_LINES = 5

/** 标题与简介的宽度占页面宽度的比例. */
internal const val TV_PAD_HERO_TITLE_WIDTH_FRACTION = 0.46f
internal const val TV_PAD_HERO_SUMMARY_WIDTH_FRACTION = 0.40f

/** 文字为了不压到横图收窄时 (见 TvPadHeroLayer), 至少留原来宽度的这么多 */
internal const val TV_PAD_HERO_TEXT_MIN_SHARE = 0.6f

/** 横版图左缘羽化的起止 (占图宽), 下缘从这个高度起淡到透明. */
internal const val TV_PAD_HERO_LEFT_FADE_START = 0.02f
internal const val TV_PAD_HERO_LEFT_FADE_END = 0.35f
internal const val TV_PAD_HERO_BOTTOM_FADE_START = 0.6f

/**
 * 标题 logo 的高度上限比电视版放宽几倍: 竖版 logo 在电视版里先碰到高度上限、面积只有横版的一半不到, 平板版文字块往上长、空间够,
 * 让它也按面积放大.
 */
internal const val TV_PAD_HERO_LOGO_TALL_SCALE = 2f

/** 模糊底从这块高度的这个位置起往下渐变到墙的底色. */
internal const val TV_PAD_HERO_FLOOR_START = 0.45f

/**
 * 轮播: 圆点、按钮、文字块的下沿离轮播区底边多远 —— 按钮贴左下、文字块在按钮上面往上长 (按钮的位置不随文字长短变);
 * 圆点在底边居中 (同常见触屏应用的页码点, 不跟按钮挤在左边), 与按钮同一条底线.
 */
internal val TV_PAD_CAROUSEL_DOTS_BOTTOM = 18.dp
internal val TV_PAD_CAROUSEL_BUTTONS_BOTTOM = 18.dp
internal val TV_PAD_CAROUSEL_TEXT_BOTTOM = 74.dp

/** 轮播的圆点 (比 TV 版小一号; 排法、画法、淡的程度同翻页圆点 TvPagerDots.kt): 其余项见方, 当前项拉长的胶囊, 间距. */
internal val TV_PAD_CAROUSEL_DOT = 6.dp
internal val TV_PAD_CAROUSEL_DOT_SELECTED = 16.dp
internal val TV_PAD_CAROUSEL_DOT_GAP = 6.dp

/** 轮播的第二颗按钮 (新番时间表) 的底色: 前景色的这么多透明度. */
internal const val TV_PAD_CAROUSEL_SECONDARY_BUTTON_ALPHA = 0.16f

/** 简介: 分段换行压成一段 (平板版文字块只放几行, 留着空行就是白占). */
internal fun tvPadHeroSummary(summary: String): String =
    summary.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

/**
 * 原生背景图层 (TvNativeBackdropView) 照平板版羽化横版图用的遮罩: 左缘从 [TV_PAD_HERO_LEFT_FADE_START] 到 [TV_PAD_HERO_LEFT_FADE_END]
 * 由透明到不透明, 下缘从 [TV_PAD_HERO_BOTTOM_FADE_START] 起淡到透明. 底下铺着模糊背景时 (原生的羽化) 这两条把图擦成透明; [fadeColor] 只在
 * 没铺的时候用得上.
 */
internal fun tvPadBackdropTreatment(fadeColor: Color): TvBackdropTreatment =
    TvBackdropTreatment(
        left = TvBackdropFade(start = TV_PAD_HERO_LEFT_FADE_START, end = TV_PAD_HERO_LEFT_FADE_END, maxAlpha = 1f, color = fadeColor),
        bottom = TvBackdropFade(
            start = TV_PAD_HERO_BOTTOM_FADE_START,
            end = 1f,
            maxAlpha = 1f,
            color = fadeColor,
            toEdge = true,
            smoothness = 1f,
        ),
    )

/*
 * 往下拉出大图 (平板版探索页的热门轮播, 安卓平板的原生海报墙与 iPad 的 Compose 海报墙共用): 列表停在顶上时往下拉, 轮播的图连同底下的模糊底以图的右上角为轴放大、
 * 底边跟着拉下来; 标题 (logo) 以下几行淡没, 标题落到它们原来的底边 (贴着按钮); 图左缘的羽化收窄, 清晰的图往左铺开; 按钮与圆点留着, 跟着卡片下来.
 * 拉到图高的 [TV_PAD_PULL_REVEAL_FRACTION] 时这些都走完. 最多拉到图放大到左缘碰到文字的左缘 ([tvPadPullDetentPx], 再大就伸进侧边栏那边), 那里是一档停靠位
 * (大图状态: 左下角 logo、上面一张大图): 停靠位以内跟手、拉到它就到底, 松手过了一半 (按落点预估) 就停在那里, 往上翻先收回轮播再滚卡片
 * (见 TvTouchScrollPhysics.detentSettle).
 */

/** 拉开到轮播图高的这个比例时淡没、落下、收窄都走完. */
internal const val TV_PAD_PULL_REVEAL_FRACTION = 0.25f

/** 拉开到这个进度时标题以下几行淡完. */
private const val TV_PAD_PULL_DETAIL_FADE_END = 0.55f

/** 进度过了这里标题才开始往下落 (下面几行先淡得差不多, 落的时候不压着它们). */
private const val TV_PAD_PULL_LOGO_DROP_START = 0.25f

/** 拉到停靠位时图的左缘羽化收到图宽的这个比例 (平时到 [TV_PAD_HERO_LEFT_FADE_END]). */
private const val TV_PAD_PULL_LEFT_FADE_END = 0.1f

/**
 * 停靠位 (大图状态, 也是最多能拉到的地方) 拉开多少 (px): 拉到图 (高 [imageHeightPx]、宽 [imageWidthPx]、右缘在 [imageRightPx]) 以右上角为轴放大到
 * 左缘碰到文字的左缘 [textStartPx] 为止 (两个横坐标同一套坐标), 再大图就伸进侧边栏那边; 至少拉到 [tvPadPullReveal] 走完.
 */
internal fun tvPadPullDetentPx(imageHeightPx: Float, imageWidthPx: Float, imageRightPx: Float, textStartPx: Float): Float {
    val reveal = imageHeightPx * TV_PAD_PULL_REVEAL_FRACTION
    if (imageWidthPx <= 0f) return reveal
    val maxZoom = (imageRightPx - textStartPx) / imageWidthPx
    return maxOf(reveal, imageHeightPx * (maxZoom - 1f))
}

/** 拉开 [pullPx] 时的进度 (0 = 轮播, 1 = 标题以下几行淡完、标题落到左下角、图左缘收窄). */
internal fun tvPadPullReveal(pullPx: Float, imageHeightPx: Float): Float {
    val full = imageHeightPx * TV_PAD_PULL_REVEAL_FRACTION
    return if (pullPx <= 0f || full <= 0f) 0f else (pullPx / full).coerceAtMost(1f)
}

/** 拉开 [pullPx] 时图放大多少 (以右上角为轴, 底边正好跟着拉下来). */
internal fun tvPadPullZoom(pullPx: Float, imageHeightPx: Float): Float =
    if (pullPx <= 0f || imageHeightPx <= 0f) 1f else 1f + pullPx / imageHeightPx

/** 进度 [reveal] 时标题以下几行的透明度. */
internal fun tvPadPullDetailAlpha(reveal: Float): Float = 1f - tvPadSmoothstep(0f, TV_PAD_PULL_DETAIL_FADE_END, reveal)

/** 进度 [reveal] 时标题往下落了标题以下几行高度的多少 (0..1). */
internal fun tvPadPullTitleDrop(reveal: Float): Float = tvPadSmoothstep(TV_PAD_PULL_LOGO_DROP_START, 1f, reveal)

/**
 * 进度 [reveal] 时左缘羽化 (透明端 [start]、不透明端 [end], 占图宽的比例) 收成多少 (透明端 to 不透明端): 清晰的图往左铺开,
 * 不透明端收到 [TV_PAD_PULL_LEFT_FADE_END], 透明端收到左缘.
 */
internal fun tvPadPullLeftFade(reveal: Float, start: Float, end: Float): Pair<Float, Float> {
    val clear = tvPadSmoothstep(0f, 1f, reveal)
    return start * (1f - clear) to end + (minOf(end, TV_PAD_PULL_LEFT_FADE_END) - end) * clear
}

/** 进度 [reveal] 时的遮罩: 左缘羽化照 [tvPadPullLeftFade] 收窄. */
internal fun TvBackdropTreatment.tvPadPullClearLeft(reveal: Float): TvBackdropTreatment {
    if (reveal <= 0f) return this
    val fade = left ?: return this
    val (start, end) = tvPadPullLeftFade(reveal, fade.start, fade.end)
    return copy(left = fade.copy(start = start, end = end))
}

/** [edge0]..[edge1] 之间两头都缓的 0→1. */
private fun tvPadSmoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
