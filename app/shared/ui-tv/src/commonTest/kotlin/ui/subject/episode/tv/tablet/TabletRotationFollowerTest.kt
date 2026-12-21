/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletRotationFollower.Decision
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletTilt.LANDSCAPE
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletTilt.PORTRAIT
import kotlin.test.Test
import kotlin.test.assertEquals

class TabletRotationFollowerTest {
    /** 播放页: 判定是进 / 退就照做 (同 TabletRotateToFullScreen) */
    private class Player {
        val follower = TabletRotationFollower()
        var fullScreen = false

        fun tilt(tilt: TabletTilt): Decision = follower.onTilt(tilt, fullScreen).also {
            when (it) {
                Decision.ENTER -> fullScreen = true
                Decision.EXIT -> fullScreen = false
                Decision.NONE -> {}
            }
        }
    }

    @Test
    fun `turning the phone sideways enters fullscreen and turning it back leaves`() {
        val p = Player()
        assertEquals(Decision.NONE, p.tilt(PORTRAIT))
        assertEquals(Decision.ENTER, p.tilt(LANDSCAPE))
        assertEquals(Decision.EXIT, p.tilt(PORTRAIT))
        assertEquals(false, p.fullScreen)
    }

    @Test
    fun `the first reading is only a starting point`() {
        val p = Player()
        // 进播放页时手机本来就横着: 不进全屏
        assertEquals(Decision.NONE, p.tilt(LANDSCAPE))
        assertEquals(false, p.fullScreen)
    }

    @Test
    fun `leaving fullscreen while sideways does not bounce back until the phone is turned again`() {
        val p = Player()
        p.tilt(PORTRAIT)
        p.tilt(LANDSCAPE)
        // 横着时自己点了退出全屏; 手机还横着 (换到另一边也是横着) 不再进
        p.fullScreen = false
        assertEquals(Decision.NONE, p.tilt(LANDSCAPE))
        // 竖回来再横过去: 照常进
        assertEquals(Decision.NONE, p.tilt(PORTRAIT))
        assertEquals(Decision.ENTER, p.tilt(LANDSCAPE))
    }

    @Test
    fun `fullscreen from the button while upright stays until the phone is turned`() {
        val p = Player()
        p.tilt(PORTRAIT)
        p.fullScreen = true
        // 横过来: 已经全屏, 不动
        assertEquals(Decision.NONE, p.tilt(LANDSCAPE))
        // 再竖回来: 退出
        assertEquals(Decision.EXIT, p.tilt(PORTRAIT))
    }

    @Test
    fun `android sensor degrees map to upright and sideways with a margin and keep the last one otherwise`() {
        assertEquals(PORTRAIT, tabletTiltOfDegrees(0))
        assertEquals(PORTRAIT, tabletTiltOfDegrees(20))
        assertEquals(PORTRAIT, tabletTiltOfDegrees(340))
        assertEquals(LANDSCAPE, tabletTiltOfDegrees(90))
        assertEquals(LANDSCAPE, tabletTiltOfDegrees(270))
        // 斜着拿、倒拿、平放 (-1): 不算, 保持上一个
        assertEquals(null, tabletTiltOfDegrees(45))
        assertEquals(null, tabletTiltOfDegrees(180))
        assertEquals(null, tabletTiltOfDegrees(-1))
    }
}
