/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

/**
 * 订阅加的轮播 (同系列简介、版本详情、一集的详情、逐部查看、「暂时没有版本」的几部) 换一部换到第几个: [count] 个里看的是第 [index] 个
 * (从 0 数), 往后 [delta] 个 (负数往前; 点翻页圆点的可以一次跨几个).
 * - 新按下的那一下首尾循环: 最后一个再往后回到第一个, 第一个再往前到最后一个;
 * - 按住的连发 ([held]) 接着换, 到头停住: 松开再按才绕到另一头, 按住时不转圈.
 * 不用换 (只有一个、[index] 不在里面、按住时已经到头) 为 null.
 */
internal fun tvCarouselTarget(index: Int, count: Int, delta: Int, held: Boolean): Int? {
    if (count <= 1 || index !in 0 until count || delta == 0) return null
    val next = index + delta
    return when {
        next in 0 until count -> next
        held -> null
        else -> next.mod(count)
    }
}
