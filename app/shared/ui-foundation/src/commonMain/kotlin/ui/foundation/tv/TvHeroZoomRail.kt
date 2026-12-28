/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot

/**
 * 页面侧边栏画好的那份画面, 供返回缩回那一层再画一次 (见 [TvHeroShrinkRail]).
 *
 * 缩回的图整屏盖着两页, 侧边栏在它底下: 不另画的话, 按返回侧边栏整条消失, 落地才又出现. 画的是页面那条已经录好的图层, 不另组合一条.
 */
internal class TvHeroZoomRail(val layer: GraphicsLayer, val ofDetails: Boolean) {
    /** 在根坐标里的位置, 布局时写、绘制时读. */
    var position: Offset = Offset.Zero

    /** 已经画过: 之前图层是空的. */
    var recorded: Boolean by mutableStateOf(false)

    private val drawable get() = recorded && !layer.isReleased

    companion object {
        /** 此刻在组合里的各条, 后出现的在后. */
        private val rails = mutableStateListOf<TvHeroZoomRail>()

        /**
         * 缩回途中画哪一条: 列表页的 —— 落地撤层时与它自己逐像素重合; 列表页不在组合里 (播放完回到详情页再返回, 落地后才重建) 时
         * 先画详情页的, 同一个位置, 只差头像. 落地那一帧详情页的已移出、列表页的还没画过: 照样画列表页的 —— 图层按引用画,
         * 它在同一帧里录好就跟着出来, 不缺一帧.
         */
        fun forShrink(): TvHeroZoomRail? =
            rails.lastOrNull { !it.ofDetails && it.drawable }
                ?: rails.lastOrNull { it.ofDetails && it.drawable }
                ?: rails.lastOrNull { !it.layer.isReleased }

        fun add(rail: TvHeroZoomRail) {
            rails += rail
        }

        fun remove(rail: TvHeroZoomRail) {
            rails -= rail
        }
    }
}

/** 挂在列表页与详情页的侧边栏上, [ofDetails] = 是详情页的. 触屏没有缩回, 不挂. */
@Composable
fun Modifier.tvHeroZoomRailSource(ofDetails: Boolean = false): Modifier {
    if (LocalTvTouchInputEnabled.current) return this
    val layer = rememberGraphicsLayer()
    val rail = remember(layer, ofDetails) { TvHeroZoomRail(layer, ofDetails) }
    DisposableEffect(rail) {
        TvHeroZoomRail.add(rail)
        onDispose { TvHeroZoomRail.remove(rail) }
    }
    return onPlaced { rail.position = it.positionInRoot() }.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        rail.recorded = true
        drawLayer(layer)
    }
}

/** 缩回的图上面的侧边栏: 从图上屏画到撤层. */
@Composable
fun TvHeroShrinkRail(shrink: TvHeroZoomHandoff.Shrink?) {
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            if (shrink == null || !shrink.armed || shrink.revealed) return@drawBehind
            val rail = TvHeroZoomRail.forShrink() ?: return@drawBehind
            translate(rail.position.x, rail.position.y) { drawLayer(rail.layer) }
        },
    )
}
