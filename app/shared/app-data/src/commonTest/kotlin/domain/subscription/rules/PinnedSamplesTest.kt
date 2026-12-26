/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.LateWaits
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.sakura
import me.him188.ani.app.domain.media.selector.SourceCategory
import kotlin.test.Test
import kotlin.test.assertEquals

/** A29 / R8 指定的正是此刻自动用的那一路时带上它记着的采样, 平时更新的时刻不因指定退回播出那一刻 (审查第八轮 #9) */
class PinnedSamplesTest {
    private val slow = List(4) { 72 * hour }
    private val auto = SubscribedVersion(auto = meow.copy(lagMillis = 72 * hour, recentLags = slow), createdAtMillis = meow.pickedAtMillis)

    private fun waitOf(version: SubscribedVersion): Long =
        LookTimes.lateWaitOf(LateWaits(), SourceCategory.BT, version.inUse!!.usualLag)

    @Test
    fun `A29 pinning the version in use keeps its recent lags and the same late wait`() {
        val pinned = versionAfter(auto, VersionChoice.Pinned(meow.lineage, meow.label, 72 * hour), now)
        assertEquals(slow, pinned.pinned?.recentLags)
        assertEquals(waitOf(auto), waitOf(pinned))
    }

    @Test
    fun `A29 pinning another route starts from the lag the version list gave`() {
        val pinned = versionAfter(auto, VersionChoice.Pinned(sakura.lineage, sakura.label, 10 * hour), now)
        assertEquals(emptyList(), pinned.pinned?.recentLags)
        assertEquals(10 * hour, pinned.pinned?.lagMillis)
        assertEquals(34 * hour, waitOf(pinned), "平时晚 10 小时, 再等 1 天")
    }
}
