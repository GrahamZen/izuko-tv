/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 触屏上手指按在热门轮播上时停住它: 按着不自动翻页, 停在手指落下那一刻屏上看到的那一部.
 *
 * 长按这一下, 菜单与预览、拖出去的图与链接、拖到侧边栏播的那一部各在不同时刻来问轮播是哪一部 (见 TvWallCardSystemMenu); 按着时它不变, 几样才是同一部.
 *
 * 自动翻页当场换了是哪一部, 画面随后才换过去 (平板淡入, 手机整排滑过去): 画面换到一半之前按下, 看到的还是上一部, 退回它 ([onReturn]);
 * 过了一半就停在新的一部. 用户自己翻的 (左右滑、点两边的卡、按键) 不退.
 */
@Stable
internal class TvCarouselTouchHold(private val timeSource: TimeSource = TimeSource.Monotonic) {
    /** 手指按在轮播上 */
    var pressed: Boolean by mutableStateOf(false)
        private set

    /** 此刻这一部是按下时退回来的: 平板上画面当场换回去, 不再淡一遍 (见 TvPadHeroLayer 的 hideLeaving) */
    var returned: Boolean by mutableStateOf(false)
        private set

    /** 退回第几部 (页面换) */
    var onReturn: (index: Int) -> Unit = {}

    private class AutoAdvance(val from: Int, val at: TimeMark)

    private var lastAutoAdvance: AutoAdvance? = null

    /** 自动翻页离开了第 [from] 部 */
    fun onAutoAdvanced(from: Int) {
        lastAutoAdvance = AutoAdvance(from, timeSource.markNow())
        returned = false
    }

    /** 用户自己翻了一部 */
    fun onSwitched() {
        lastAutoAdvance = null
        returned = false
    }

    /** 手指落在轮播上; 自动翻页的画面过 [halfway] 才换到一半 */
    fun press(halfway: Duration) {
        pressed = true
        val advance = lastAutoAdvance ?: return
        lastAutoAdvance = null
        if (advance.at.elapsedNow() < halfway) {
            returned = true
            onReturn(advance.from)
        }
    }

    /** 手指都抬起了, 或这一下被系统的菜单、拖放接走 */
    fun release() {
        pressed = false
    }
}

/**
 * 把手指按在轮播上报给 [hold]: [area] 判断落点算不算在轮播上, [halfway] 见 [TvCarouselTouchHold.press]. 只旁听 (最外层先看到、不消费),
 * 点按、左右滑与列表的滚动照常. [enabled] 为 false (电视) 时原样返回.
 */
@Composable
internal fun Modifier.tvCarouselTouchHold(
    enabled: Boolean,
    hold: TvCarouselTouchHold,
    halfway: Duration,
    area: (Offset) -> Boolean,
): Modifier {
    if (!enabled) return this
    val currentHalfway by rememberUpdatedState(halfway)
    val currentArea by rememberUpdatedState(area)
    return this.pointerInput(hold) {
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val down = event.changes.firstOrNull { it.changedToDownIgnoreConsumed() }
                    if (down != null && !hold.pressed && currentArea(down.position)) hold.press(currentHalfway)
                    if (event.changes.none { it.pressed }) hold.release()
                }
            }
        } finally {
            hold.release()
        }
    }
}
