/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame

/** 电视通知的横幅让着应用自己的 ([TvNoticeBubbleWhenFree]) */
class TvNoticeBubbleWhenFreeUiTest {
    private val fromTv = bubble("tv")
    private val own = bubble("own")

    @BeforeTest
    @AfterTest
    fun reset() {
        TvNotices.bubbleArmed.value = false
        TvNoticeBubbles.current.value?.let { TvNoticeBubbles.hide(it) }
    }

    @Test
    fun `it waits until banners may show and the banner of the app is gone`() = runAniComposeUiTest {
        TvNoticeBubbles.show(own)
        setContent { TvNoticeBubbleWhenFree(fromTv) }
        waitForIdle()
        assertSame(own, TvNoticeBubbles.current.value)
        TvNoticeBubbles.hide(own)
        waitForIdle()
        assertNull(TvNoticeBubbles.current.value)
        TvNotices.bubbleArmed.value = true
        waitForIdle()
        assertSame(fromTv, TvNoticeBubbles.current.value)
    }

    @Test
    fun `it comes back after the banner of the app replaced it`() = runAniComposeUiTest {
        TvNotices.bubbleArmed.value = true
        setContent { TvNoticeBubbleWhenFree(fromTv) }
        waitForIdle()
        assertSame(fromTv, TvNoticeBubbles.current.value)
        TvNoticeBubbles.show(own)
        waitForIdle()
        assertSame(own, TvNoticeBubbles.current.value)
        TvNoticeBubbles.hide(own)
        waitForIdle()
        assertSame(fromTv, TvNoticeBubbles.current.value)
    }

    @Test
    fun `it leaves with its notice and does not come back`() = runAniComposeUiTest {
        TvNotices.bubbleArmed.value = true
        var listed by mutableStateOf(true)
        setContent { if (listed) TvNoticeBubbleWhenFree(fromTv) }
        waitForIdle()
        listed = false
        waitForIdle()
        assertNull(TvNoticeBubbles.current.value)
    }

    private fun bubble(title: String) =
        TvNoticeBubble(ImageVector.Builder(title, 1.dp, 1.dp, 1f, 1f).build(), title, "", onAction = {}, onLongAction = {}, onDismiss = {})
}
