/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

/**
 * 焦点在横滑行里左右走时整行怎么跟 (见 [TvNativeStripView]). 三种停下时都有一张卡的左缘贴在行首停靠线上, 上下各行的列对得齐;
 * 画面由 leanback 按对应的滚动方式滚, 这里的 [leftIndex] 算同一个停位, 供记行首与换行找同一列用.
 */
enum class TvNativeStripFollow {
    /** 按需挪: 焦点在屏上完整露出的几张之间走时整行不动, 走到露一截的那张才挪 ([tvStripLeftIndex]). 触屏的平板用: 手指翻到哪就停在哪. */
    Reveal,

    /** 居中: 焦点停在正中那一列、整行从它底下滑过, 到了行的两头才靠边 ([tvStripCenteredLeftIndex]). 电视用. */
    Center,

    /** 钉死锚点: 焦点恒停在行首停靠线上, 最后一张也滑得到 (探索页「固定焦点」风格). */
    Anchor,
    ;

    /** 焦点走到第 [target] 张 (整行 [count] 张, 屏上完整放得下 [columns] 张) 后行首该是第几张; [current] = 现在的行首. */
    fun leftIndex(current: Int, target: Int, count: Int, columns: Int): Int = when (this) {
        Reveal -> tvStripLeftIndex(current, target, count, columns)
        Center -> tvStripCenteredLeftIndex(target, count, columns)
        Anchor -> target.coerceIn(0, (count - 1).coerceAtLeast(0))
    }

    companion object {
        /** 没有指定钉死锚点的行: 触屏设备按需挪, 电视居中. */
        fun default(): TvNativeStripFollow = if (TvNativeTouchScroll.enabled) Reveal else Center
    }
}

/** 居中时焦点停在屏上第几列 (0 起). 双数列没有正中那列, 取靠左的一列: 行从侧边栏右边排起, 它离屏幕正中更近, 前面也多露一张. */
internal fun tvStripCenterColumn(columns: Int): Int = (columns.coerceAtLeast(1) - 1) / 2

/** 居中: 焦点走到第 [target] 张 (整行 [count] 张, 屏上完整放得下 [columns] 张) 后, 行首该是第几张. 与从哪走过来无关. */
internal fun tvStripCenteredLeftIndex(target: Int, count: Int, columns: Int): Int =
    (target - tvStripCenterColumn(columns)).coerceIn(0, (count - columns).coerceAtLeast(0))

/**
 * 按需挪: 焦点走到第 [target] 张 (整行 [count] 张, 屏上完整放得下 [columns] 张) 后, 行首该是第几张. 在屏上完整露出的
 * 几张之间走时不动; 走到右边露一截的那张, 整行往左挪到它刚好完整露出 (贴右), 往左同理贴左. 聚焦卡落在屏上第
 * `target - 行首` 列.
 *
 * @param current 现在的行首.
 */
internal fun tvStripLeftIndex(current: Int, target: Int, count: Int, columns: Int): Int {
    val maxLeft = (count - columns).coerceAtLeast(0)
    var left = current.coerceIn(0, maxLeft)
    if (target < left) left = target
    if (target > left + columns - 1) left = target - columns + 1
    return left.coerceIn(0, maxLeft)
}
