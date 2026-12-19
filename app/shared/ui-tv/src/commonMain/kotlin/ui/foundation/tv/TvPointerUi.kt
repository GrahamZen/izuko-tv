/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import me.him188.ani.app.ui.subject.details.layout.TV_PAD_DETAILS_RAIL_WIDTH
import me.him188.ani.app.ui.subject.details.layout.TvDetailsSideRail

/**
 * 平板这套界面在鼠标与窗口上要多画、多认的东西 (电脑版): 横滑行的翻页钮与滚动条、滚轮横着滚、卡片的悬停与右键菜单、
 * 详情页左边那一栏与列表的滚动条、播放页分栏的拖动把手. 平板与 iPad 用 [Touch] (什么都不加); 电脑版的入口提供自己的实现 ([LocalTvPointerUi]).
 *
 * 只开「在同一个组件上多画 / 多认一样东西」的口子, 组件自己的排法 (尺寸、间距、数据) 只有一份, 平板改了电脑版跟着变.
 * 每个口子的默认实现就是平板现在的样子.
 */
@Stable
interface TvPointerUi {
    /** 横滑行 [row] 的标题行右端多放的 (电脑版: 左右翻页). 排在标题行自己的按钮后面. */
    @Composable
    fun RowHeaderActions(row: LazyListState) {
    }

    /** 横滑行 [row] 下面多放的 (电脑版窄窗口: 横向滚动条). */
    @Composable
    fun RowFooter(row: LazyListState) {
    }

    /** 横滑行 [row] 本身多挂的 (电脑版: 竖着的滚轮在行上横着滚). */
    @Composable
    fun rowModifier(row: LazyListState): Modifier = Modifier

    /** 能点的卡片、格子多挂的 (电脑版: 手形光标与悬停). */
    @Composable
    fun cardModifier(): Modifier = Modifier

    /**
     * 选集卡外面套的 (电脑版: 右键菜单出这两项). [watched] = 这一集现在算看过 (菜单写「取消看过」); [onToggleWatched] 为 null 时没有这一项.
     * 平板上看详情是长按 (卡片自己认).
     */
    @Composable
    fun EpisodeCard(
        watched: Boolean,
        onShowDetails: () -> Unit,
        onToggleWatched: (() -> Unit)?,
        content: @Composable () -> Unit,
    ) {
        content()
    }

    /** 详情页左边那一栏占的宽 (内容从它右边排起, 横滑行往左出血到它底下). */
    val detailsRailWidth: Dp get() = TV_PAD_DETAILS_RAIL_WIDTH

    /** 详情页左边那一栏 (宽 [detailsRailWidth], 铺满高; 平板: 侧边栏, 栏顶是返回). */
    @Composable
    fun DetailsRail(onBack: () -> Unit) {
        TvDetailsSideRail(onExitToHero = {}, onBack = onBack)
    }

    /** 详情页的列表 [list] 上面盖的 (铺满列表那一块; 电脑版: 右边的竖向滚动条). */
    @Composable
    fun DetailsListOverlay(list: LazyListState) {
    }

    /**
     * 播放页横屏分栏时视频与右栏之间的把手 (电脑版: 拖动改右栏宽). 默认不画 (右栏宽按 [TABLET_SIDE_FRACTION][me.him188.ani.app.ui.subject.episode.tv.tablet.TABLET_SIDE_FRACTION]).
     * 把手铺满给它的那一条; 拖动时报水平位移 ([onDrag], 像素, 往左为负 = 右栏变宽).
     */
    @Composable
    fun PlayerSplitHandle(onDrag: (deltaPx: Float) -> Unit) {
    }

    /** 平板与 iPad: 什么都不加. */
    object Touch : TvPointerUi
}

/** 见 [TvPointerUi]; 默认平板的样子. 电脑版在入口提供. */
val LocalTvPointerUi = staticCompositionLocalOf<TvPointerUi> { TvPointerUi.Touch }
