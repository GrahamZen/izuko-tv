/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.schedule.VersionPreview
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import kotlin.test.Test
import kotlin.test.assertEquals

/** 换版本时交给订阅的、版本列表「自动」那一行写的 (整部更换 [tvSubscribePinnedChoiceOf]、照偏好会挑哪个 [tvSubscribeAutoPickLabel]). */
class TvSubscribeVersionScopeTest {
    @Test
    fun `changing the whole show pins the picked version with its timing`() {
        val version = testVersion("Group B", delayHours = 2.0)
        assertEquals(VersionChoice.Pinned(version.lineage, "Group B", lagMillis = 7_200_000), tvSubscribePinnedChoiceOf(version))
        // 从「已排除」里选的同样指定它 (指定的不套偏好, 见 RuleInput.pinned)
        val excluded = testVersion("Group C", excludedBy = MediaExclusionReason.ExcludedAlliance)
        assertEquals(VersionChoice.Pinned(excluded.lineage, "Group C", lagMillis = tvSubscribeVersionLagMillis(excluded.delayHours)), tvSubscribePinnedChoiceOf(excluded))
    }

    @Test
    fun `the automatic row says what the preferences would pick now`() {
        fun label(preview: VersionPreviewState) = tvSubscribeAutoPickLabel("auto", preview, "none") { it.label }
        assertEquals("auto · Group A", label(VersionPreviewState.Ready(VersionPreview(testPicked("Group A"), null))))
        assertEquals("auto · none", label(VersionPreviewState.Ready(VersionPreview(null, null))), "存着的里没有满足偏好的")
        // 还在算、这一集没有能挑的: 只写自动
        assertEquals("auto", label(VersionPreviewState.Pending))
        assertEquals("auto", label(VersionPreviewState.NoEpisode))
    }
}
