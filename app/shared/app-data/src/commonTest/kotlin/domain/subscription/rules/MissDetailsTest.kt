/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.media.selection.VersionMismatch
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.subscription.MissExclusion
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.version
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 查完没有满足偏好的版本时记下的是哪一种 ([missOf]): 不满足偏好的 (几个、差在哪)、被排除的 (几个、为什么)、什么都没有 */
class MissDetailsTest {
    private var counter = 0

    /** [group] 那一路 BT 的版本 (还没发最新一集的照上一集) */
    private fun of(group: String, standing: VersionStanding, behind: Boolean = false, vararg mismatches: VersionMismatch): Version {
        val picked = PickedVersion(TorrentLineage("dmhy", null, group, "1080P", listOf("CHS")), "$group 1080P 简中")
        return version(picked, media("m${counter++}", alliance = group, episode = if (behind) 9 else 10))
            .copy(standing = standing, behind = behind, mismatches = mismatches.toSet())
    }

    @Test
    fun `versions that do not fit are counted with what they miss whether or not they have the newest episode`() {
        val versions = listOf(
            of("LoliHouse", VersionStanding.NOT_PREFERRED, false, VersionMismatch.RESOLUTION),
            of("Nix-Raws", VersionStanding.NOT_PREFERRED, true, VersionMismatch.RESOLUTION, VersionMismatch.KIND),
        )
        val miss = missOf(now, waiting = false, versions = versions)
        assertEquals(2, miss.others)
        assertEquals(setOf(VersionMismatch.RESOLUTION, VersionMismatch.KIND), miss.mismatches)
        assertEquals(listOf("1080P"), miss.found)
        assertEquals(0, miss.excluded)
        assertFalse(miss.waiting)
    }

    @Test
    fun `a show with only an excluded release says why it was excluded`() {
        val raw = of("黒ネズミたち", VersionStanding.EXCLUDED, behind = true).copy(excludedBy = MediaExclusionReason.MediaWithoutSubtitle)
        val miss = missOf(now, waiting = true, versions = listOf(raw))
        assertEquals(1, miss.excluded)
        assertEquals(setOf(MissExclusion.NO_SUBTITLE), miss.excludedBy)
        assertEquals(0, miss.others)
        assertTrue(miss.waiting)
    }

    @Test
    fun `nothing listed is nothing found`() {
        val miss = missOf(now, waiting = false, versions = emptyList())
        assertEquals(0, miss.others)
        assertEquals(0, miss.excluded)
        assertEquals("nothing", missSummaryOf(miss))
    }

    @Test
    fun `exclusions are grouped into what a viewer understands`() {
        assertEquals(MissExclusion.NO_SUBTITLE, missExclusionOf(MediaExclusionReason.MediaWithoutSubtitle))
        assertEquals(MissExclusion.GROUP, missExclusionOf(MediaExclusionReason.ExcludedAlliance))
        assertEquals(MissExclusion.TITLE, missExclusionOf(MediaExclusionReason.ExcludedTitle))
        assertEquals(MissExclusion.OTHER_WORK, missExclusionOf(MediaExclusionReason.FromSequelSeason))
        assertEquals(MissExclusion.OTHER, missExclusionOf(MediaExclusionReason.UnknownVolumeEpisodes))
    }
}
