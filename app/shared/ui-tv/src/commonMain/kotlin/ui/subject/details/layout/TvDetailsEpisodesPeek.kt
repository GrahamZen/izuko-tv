/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.unit.dp

/**
 * 首屏底部露着选集卡的上缘; 首屏 ⇄ 选集页时只有卡片那一行滑动, 选集页的其余内容 (作品标题、简介、封面、集简介) 在自己的位置上淡入淡出.
 * 只做计算, 由 TvDetailsPager 在绘制里读.
 *
 * 选集页的上半屏是大段文字和封面, 整页滑上来等于让它们扫过整个屏幕; 只滑卡片那一行, 滑的距离约三分之一屏, 从露出来的地方接着走.
 * 卡片停在首屏时就已经画着 (压暗: 还不是当前页的内容), 按下键的那一帧没有新东西要画, 升上来的同时变亮; 其余内容等卡片走过大半才开始显出来.
 */
internal class TvDetailsEpisodesPeek(private val heroPage: Int, private val episodesPage: Int) {
    /** 这一次换页就是首屏 ⇄ 选集页. */
    var crossing: Boolean = false
        private set

    /** 这一次换页里选集页按首屏的滚动量摆着: 从首屏直接跳到更后面的页, 或从更后面的页直接回首屏. */
    var atHero: Boolean = false
        private set

    private var raisedFrom = 1f
    private var raisedTo = 1f
    private var aroundFrom = 1f
    private var aroundTo = 1f

    /** 开始一次换页: 从第 [fromPage] 页到第 [toPage] 页. [interruptedAt] = 上一次换页走到哪被打断 (接着此刻的画面走), null = 从静止开始. */
    fun begin(fromPage: Int, toPage: Int, interruptedAt: Float? = null) {
        val raisedNow = if (interruptedAt == null) null else raised(interruptedAt)
        val aroundNow = if (interruptedAt == null) null else aroundAlpha(interruptedAt)
        crossing = fromPage == heroPage && toPage == episodesPage || fromPage == episodesPage && toPage == heroPage
        atHero = !crossing && (fromPage == heroPage || toPage == heroPage)
        val settled = if (atHero) 0f else 1f
        raisedTo = if (crossing) (if (toPage == episodesPage) 1f else 0f) else settled
        raisedFrom = if (crossing) raisedNow ?: (1f - raisedTo) else settled
        aroundTo = raisedTo
        aroundFrom = if (crossing) aroundNow ?: (1f - aroundTo) else settled
    }

    /** 时间进度 [progress] (线性 0..1) 时卡片升到哪了: 0 = 首屏底部露出上缘, 1 = 选集页里的位置. */
    fun raised(progress: Float): Float =
        raisedFrom + (raisedTo - raisedFrom) * TvDetailsScrollEasing.transform(progress)

    /** 卡片升到 [raised] (见 [raised]) 时的不透明度: 露在首屏底部时压暗, 到自己的位置上全亮. */
    fun cardsAlpha(raised: Float): Float = PEEK_ALPHA + (1f - PEEK_ALPHA) * raised.coerceIn(0f, 1f)

    /** 时间进度 [progress] 时选集页其余内容的不透明度: 往下翻时等卡片快到位才显出来, 往上翻时先淡掉. */
    fun aroundAlpha(progress: Float): Float {
        val f = if (aroundTo > aroundFrom) segment(progress, FADE_IN_START, 1f) else segment(progress, 0f, FADE_OUT_END)
        return aroundFrom + (aroundTo - aroundFrom) * f
    }

    private fun segment(progress: Float, start: Float, end: Float): Float =
        FastOutSlowInEasing.transform(((progress - start) / (end - start)).coerceIn(0f, 1f))

    private companion object {
        /** 露在首屏底部的卡片有多亮. */
        const val PEEK_ALPHA = 0.5f

        /** 往下翻时其余内容从何时显出来: 首屏的内容这时已经淡没, 两份文字不叠在一起. */
        const val FADE_IN_START = 0.4f

        /** 往上翻时其余内容何时淡没. */
        const val FADE_OUT_END = 0.35f
    }
}

/** 首屏底部露出多高的选集卡. */
internal val TV_DETAILS_EPISODES_PEEK_HEIGHT = 24.dp

/** 首屏内容为露出来的卡片让出的高度: 播放按钮、评分与卡片上缘之间留一段空. */
internal val TV_DETAILS_EPISODES_PEEK_RESERVE = 16.dp

/** 进详情页后, 露出来的那一截从屏幕底部升上来的时长. */
internal const val TV_DETAILS_EPISODES_PEEK_APPEAR_MILLIS = 250
