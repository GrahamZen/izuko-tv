/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.runtime.Composable

/**
 * 横幅抢焦点前页面上持焦的那一颗 (见 [TvNoticeBubbleHost]): 横幅请求焦点前 [capture] 记下; 横幅收起时 (淡出的那几帧里横幅还在、焦点还在它身上)
 * [restore] 把焦点直接送回那一颗. 页面一直有焦点, 不走页面自己「整页焦点丢了就补」的补救 (那条只认区块, 落不回原来那一颗, 如详情页落「开始观看」).
 * 不看是哪一页: 照窗口里此刻持焦的那一个认 (Compose 的节点、原生视图都行), 挂横幅位的页面不用另接.
 */
internal interface TvNoticeFocusReturn {
    /** 记下此刻持焦的那一颗; 没有持焦的什么都不记 */
    fun capture()

    /** 把焦点还给记下的那一颗; 还成了为 true, 那一颗不在了、不能聚焦了为 false (照页面自己的补救). 还完 (成不成) 都忘掉 */
    fun restore(): Boolean

    /** 不还了 (横幅的操作去了别的页): 忘掉记下的 */
    fun forget()
}

/** 这一处横幅位的 [TvNoticeFocusReturn] (照它所在的窗口) */
@Composable
internal expect fun rememberTvNoticeFocusReturn(): TvNoticeFocusReturn

/**
 * 横幅收起时要不要把焦点还回去: 收起那一刻焦点还在横幅上 ([bannerFocused]; 焦点已经被别的抢走的不动) 且横幅所在的页还在前台
 * ([pageForeground]; 横幅的操作去了别的页, 焦点归那一页管)
 */
internal fun tvNoticeReturnsFocus(bannerFocused: Boolean, pageForeground: Boolean): Boolean = bannerFocused && pageForeground
