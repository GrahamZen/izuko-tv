/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.ui.geometry.Rect

/** 行式海报墙的事件 (页面实现). 行键就是页面焦点簿记用的那套. */
interface TvNativeRowWallListener {
    /** 卡片拿到焦点: [column] = 整行跟过去之后它落在屏上第几列. */
    fun onCardFocused(rowKey: String, index: Int, column: Int)

    /**
     * 卡片上的确定键: hero 态里 = 进详情页; 卡片墙上按确定先进 hero 态, 不回调. 没有 hero 态 ([TvNativeRowWallView.heroEnabled] = false) 时
     * = 卡片墙上的确定 (页面按自己的规则播放或进详情页).
     */
    fun onCardClick(rowKey: String, index: Int)

    fun onCardLongPress(rowKey: String, index: Int, anchor: Rect)

    /** 按触屏的规矩走时手指按下一张卡 (抬起前, 还不知道是点还是拖; 占位不报): 页面可以先备好点开要用的东西 (预取). */
    fun onCardPressed(rowKey: String, index: Int) {}

    /** 卡片被绑定 (分页的访问提示). */
    fun onBindCard(rowKey: String, index: Int)

    /** 按左出页面 (进侧边栏). */
    fun onExitLeft()

    /** 行尾按右 (这一下不在途中): 页面要换到右边那一页时接; 默认吞掉. */
    fun onExitRight() {}

    /** 首行按上、或卡片行全没了: 交给页面 (回标签行等); 没有顶部区域时用. 返回 false = 吞掉. */
    fun onTopRowUp(): Boolean = false

    /** 进 / 出 hero 态 (页面存起来, 返回本页时恢复). */
    fun onHeroActiveChanged(active: Boolean)

    /**
     * hero 态里聚焦卡上的上下键 ([down] = 下): 页面接走 (返回 true, 比如把焦点送到 hero 行下面自己的一块) 就不换行; 默认 false = 照常换行,
     * hero 跟着走. 按住的连发也问这里.
     */
    fun onHeroVerticalKey(down: Boolean): Boolean = false

    /** 焦点进出卡片区. */
    fun onCardAreaFocusChanged(hasFocus: Boolean)

    /** 整屏黑度 (hero 态时间线的 tone, 见 TvNativeHeroTimeline) 与顶部区域的分界线 (px, 从页面顶算; 探索页的轮播) 变了: 交给主壳画整屏底色. */
    fun onToneChanged(tone: Float, splitY: Float)

    /** 滚动容器在不在挪 (hero 文字滚动期间藏起来, 见 TvScrollActivity). */
    fun onScrollingChanged(scrolling: Boolean)

    /** hero 态模糊背景点开途中 (对焦还没到位、还没进详情页, 见 [TvNativeRowWallView.heroBlur]): 这期间返回键取消点开. */
    fun onWallOpeningChanged(opening: Boolean) {}

    /** 点开对焦到位, 这就进详情页 (紧接着是 [onCardClick]): 回到本页时页面调 [TvNativeRowWallView.endWallOpen] 倒放. */
    fun onWallOpened() {}
}
