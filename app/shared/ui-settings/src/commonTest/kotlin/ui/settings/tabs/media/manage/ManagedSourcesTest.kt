/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.ui.state.ToggleableState
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveMediaSource
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscription
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.source.MediaSourceTier
import kotlin.test.Test
import kotlin.test.assertEquals

class ManagedSourcesTest {
    private fun source(
        id: String,
        enabled: Boolean = true,
        tier: Int? = null,
        subscription: String? = null,
        type: ManagedSourceType = ManagedSourceType.ONLINE,
    ) = ManagedSource(
        id = id,
        info = MediaSourceInfo("Source $id", description = "about $id", tier = tier?.let { MediaSourceTier(it.toUInt()) }),
        type = type,
        enabled = enabled,
        subscriptionId = subscription,
        subscriptionName = subscription?.let { "Sub $it" },
    )

    private val sources = listOf(
        source("a", tier = 2, subscription = "x"),
        source("b", enabled = false),
        source("c", tier = 0, subscription = "y", type = ManagedSourceType.BT),
        source("d", enabled = false, tier = 2, subscription = "x"),
        source("e", type = ManagedSourceType.LOCAL),
    )

    private fun List<ManagedSource>.ids() = map { it.id }.joinToString("")
    private fun groups(grouping: ManagedSourceGrouping) = sources.groupSources(grouping).map { it.key to it.sources.ids() }

    @Test
    fun `filter and search keep the order`() {
        assertEquals("abcde", sources.filterSources(ManagedSourceFilter.ALL, "", null).ids())
        assertEquals("ace", sources.filterSources(ManagedSourceFilter.ENABLED, " ", null).ids())
        assertEquals("bd", sources.filterSources(ManagedSourceFilter.DISABLED, "", null).ids())
        assertEquals("b", sources.filterSources(ManagedSourceFilter.ALL, "source B", null).ids())
        assertEquals("e", sources.filterSources(ManagedSourceFilter.ALL, "ABOUT E", null).ids())
        assertEquals("ad", sources.filterSources(ManagedSourceFilter.ALL, "sub x", null).ids())
        assertEquals("d", sources.filterSources(ManagedSourceFilter.DISABLED, "", "x").ids())
    }

    @Test
    fun `groups by origin put own sources first`() {
        assertEquals(emptyList(), groups(ManagedSourceGrouping.NONE))
        assertEquals(
            listOf(
                ManagedSourceGroupKey.Origin(null, null) to "be",
                ManagedSourceGroupKey.Origin("x", "Sub x") to "ad",
                ManagedSourceGroupKey.Origin("y", "Sub y") to "c",
            ),
            groups(ManagedSourceGrouping.ORIGIN),
        )
    }

    @Test
    fun `groups by tier put sources without a tier last`() {
        assertEquals(
            listOf(
                ManagedSourceGroupKey.Tier(0) to "c",
                ManagedSourceGroupKey.Tier(2) to "ad",
                ManagedSourceGroupKey.Tier(null) to "be",
            ),
            groups(ManagedSourceGrouping.TIER),
        )
    }

    @Test
    fun `groups by type and tells how much of a group is on`() {
        val groups = sources.groupSources(ManagedSourceGrouping.TYPE)
        assertEquals(listOf("abd", "c", "e"), groups.map { it.sources.ids() })
        assertEquals(listOf(1, 1, 1), groups.map { it.enabledCount })
        assertEquals(listOf(ToggleableState.Indeterminate, ToggleableState.On, ToggleableState.On), groups.map { it.enabledState })
        assertEquals(ToggleableState.On, groups.first().selectedState(setOf("a", "b", "d", "e")))
        assertEquals(ToggleableState.Off, groups.first().selectedState(setOf("e")))
    }

    @Test
    fun `types follow where a source gets its media from`() {
        fun type(location: MediaSourceLocation, kind: MediaSourceKind, factoryId: FactoryId = FactoryId("any")) = managedSourceType(factoryId, location, kind)
        assertEquals(ManagedSourceType.DRIVE, type(MediaSourceLocation.Online, MediaSourceKind.WEB, CloudDriveMediaSource.FactoryId))
        assertEquals(ManagedSourceType.ONLINE, type(MediaSourceLocation.Online, MediaSourceKind.WEB))
        assertEquals(ManagedSourceType.BT, type(MediaSourceLocation.Online, MediaSourceKind.BitTorrent))
        assertEquals(ManagedSourceType.LAN, type(MediaSourceLocation.Lan, MediaSourceKind.WEB))
        assertEquals(ManagedSourceType.LOCAL, type(MediaSourceLocation.Local, MediaSourceKind.WEB, CloudDriveMediaSource.FactoryId))
    }

    @Test
    fun `a subscription without a name is shown by its link`() {
        fun name(url: String) = MediaSourceSubscription(subscriptionId = "x", url = url).shortName
        assertEquals("owner/repo/index.json", name("https://raw.githubusercontent.com/owner/repo/main/index.json"))
        assertEquals("owner/repo/b.json", name("https://raw.githubusercontent.com/owner/repo/refs/heads/main/a/b.json"))
        assertEquals("example.com/v1/bt1.json", name("https://example.com/v1/bt1.json"))
        assertEquals("example.com/sub", name("http://example.com/sub"))
    }

    @Test
    fun `a new local folder gets a free name`() {
        assertEquals("Folder", unusedName("Folder", listOf("Other")))
        assertEquals("Folder 3", unusedName("Folder", listOf("Folder", "Folder 2")))
    }
}
