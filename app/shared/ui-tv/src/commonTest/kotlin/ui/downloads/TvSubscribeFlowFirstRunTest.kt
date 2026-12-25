/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 首次引导走完后接不接订阅的引导 ([TvSubscribeFlow.introAfterFirstRun]) */
class TvSubscribeFlowFirstRunTest {
    @Test
    fun `a phone settles the first run without opening the guide`() = runTest {
        val flow = TvSubscribeFlow(backgroundScope)
        var settled = 0
        flow.introAfterFirstRun(hasGuide = false) { settled++ }
        assertEquals(1, settled)
        assertNull(flow.onboarding, "手机画不出引导, 留着的话全屏播放横过来时会冒出来")
        // 进应用时排在引导后面的 (通知横幅等) 接着走, 不会一直等
        flow.awaitOnboardingClosed()
    }
}
