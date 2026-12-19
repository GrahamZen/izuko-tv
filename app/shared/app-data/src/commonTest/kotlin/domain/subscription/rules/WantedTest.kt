/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import kotlin.test.Test
import kotlin.test.assertEquals

/** 产品设计 J2 一集要不要下: 从上往下第一条成立的 */
class WantedTest {
    private val on = DownloadSwitch(on = true, onAtMillis = airOf(2) - hour)
    private val off = DownloadSwitch()

    @Test
    fun `J2 is only asked when the download is on or the episode is wanted`() {
        assertEquals(Want.OTHER, wantOf(null, episode(3), off, hasFinishedCopy = false))
        assertEquals(Want.OTHER, wantOf(EpisodeState.SKIP, episode(3), off, hasFinishedCopy = false))
        assertEquals(Want.ASKED, wantOf(EpisodeState.WANT, episode(1), off, hasFinishedCopy = false))
    }

    @Test
    fun `J2_1 a skipped episode is not downloaded`() {
        assertEquals(Want.SKIPPED, wantOf(EpisodeState.SKIP, episode(3), on, hasFinishedCopy = false))
    }

    @Test
    fun `J2_2 a delivered episode is not downloaded even when no copy is left`() {
        assertEquals(Want.DELIVERED, wantOf(EpisodeState.DELIVERED, episode(3), on, hasFinishedCopy = false))
    }

    @Test
    fun `J2_3 a finished copy of anyone counts unless the episode is being replaced`() {
        assertEquals(Want.LOCAL, wantOf(null, episode(3), on, hasFinishedCopy = true))
        assertEquals(Want.LOCAL, wantOf(EpisodeState.WANT, episode(1), off, hasFinishedCopy = true))
        assertEquals(Want.ASKED, wantOf(EpisodeState.REPLACE, episode(1), on, hasFinishedCopy = true))
    }

    @Test
    fun `J2_4 a wanted episode is downloaded whether the download is on or not`() {
        assertEquals(Want.ASKED, wantOf(EpisodeState.WANT, episode(1), on, hasFinishedCopy = false))
        assertEquals(Want.ASKED, wantOf(EpisodeState.REPLACE, episode(1), off, hasFinishedCopy = false))
    }

    @Test
    fun `J2_5 episodes airing after the download was opened are downloaded`() {
        assertEquals(Want.AFTER_ON, wantOf(null, episode(2), on, hasFinishedCopy = false))
        assertEquals(Want.AFTER_ON, wantOf(null, episode(3), on, hasFinishedCopy = false))
    }

    @Test
    fun `J2_6 aired episodes not ticked when opening the download are not downloaded`() {
        assertEquals(Want.OTHER, wantOf(null, episode(1), on, hasFinishedCopy = false))
        // 没写播出日期的当早就播出了
        assertEquals(Want.OTHER, wantOf(null, episode(3).copy(airMillis = 0), on, hasFinishedCopy = false))
    }
}
