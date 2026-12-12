/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.media.selector.MaybeExcludedMedia
import me.him188.ani.app.domain.media.selector.TestMatchMetadata
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveMediaSource
import me.him188.ani.app.domain.mediasource.web.SelectorMediaSource
import me.him188.ani.app.ui.mediafetch.MediaSourceResultPresentation
import me.him188.ani.app.ui.subject.episode.tv.source.TvSourceType
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.platform.annotations.TestOnly
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 数据源「类型」一排: 归类、每格的条数与状态、选了一类之后源胶囊的顺序.
 * @see tabletSourceSections
 * @see tabletSourceTypeTabs
 * @see tabletSourceStateOrder
 */
@OptIn(TestOnly::class)
class TabletSourceTypesTest {
    private fun media(id: String, source: String, kind: MediaSourceKind): DefaultMedia = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = source,
        originalUrl = "https://example.com/$id",
        download = ResourceLocation.HttpStreamingFile("https://example.com/$id.mp4"),
        originalTitle = id,
        publishedTime = 0,
        properties = createTestMediaProperties(),
        episodeRange = null,
        location = MediaSourceLocation.Online,
        kind = kind,
    )

    private fun included(media: Media) = MaybeExcludedMedia.Included(media, TestMatchMetadata)

    private fun source(
        id: String,
        kind: MediaSourceKind = MediaSourceKind.WEB,
        state: MediaSourceFetchState = MediaSourceFetchState.Succeed(1),
        count: Int = 0,
    ) = MediaSourceResultPresentation(
        instanceId = "instance-$id",
        mediaSourceId = id,
        state = state,
        info = MediaSourceInfo(displayName = id),
        kind = kind,
        totalCount = count,
        isPreferred = false,
    )

    private fun type(factoryId: String, local: Boolean = false) = TvSourceType(factoryId, factoryId, order = 0, local = local)

    // 测试里不碰网盘注册表: 资源按约定的源 id 前缀认网盘
    private val mediaSection: (Media) -> TabletSourceSection = { media ->
        when {
            media.kind == MediaSourceKind.LocalCache -> TabletSourceSection.LOCAL
            media.kind == MediaSourceKind.BitTorrent -> TabletSourceSection.BT
            media.mediaSourceId.startsWith("drive") -> TabletSourceSection.DRIVE
            else -> TabletSourceSection.WEB
        }
    }

    private val loginRequired = MediaSourceFetchState.Failed(CloudDriveAuthException("need login", driveId = "drive-a"), 1)

    @Test
    fun `sources without results are classified by kind and factory`() {
        val sources = listOf(
            source("site-a"),
            source("bt-a", MediaSourceKind.BitTorrent),
            source("drive-share", state = loginRequired),
            source("drive-mine"),
            source("folder"),
        )
        val types = mapOf(
            "instance-site-a" to type(SelectorMediaSource.FactoryId.value),
            "instance-drive-mine" to type(CloudDriveMediaSource.FactoryId.value),
            "instance-folder" to type("local-folder", local = true),
        )
        val sections = tabletSourceSections(sources, candidates = emptyList(), types, mediaSection)
        assertEquals(TabletSourceSection.WEB, sections["site-a"])
        assertEquals(TabletSourceSection.BT, sections["bt-a"])
        assertEquals(TabletSourceSection.DRIVE, sections["drive-share"], "要登录网盘的算网盘")
        assertEquals(TabletSourceSection.DRIVE, sections["drive-mine"])
        assertEquals(TabletSourceSection.LOCAL, sections["folder"])
    }

    @Test
    fun `sources with results follow their candidates and cache candidates count as local`() {
        val sources = listOf(source("drive-lan", count = 1))
        val candidates = listOf(
            included(media("lan1", "drive-lan", MediaSourceKind.WEB)),
            included(media("c1", "cache", MediaSourceKind.LocalCache)),
        )
        val lanAsLocal: (Media) -> TabletSourceSection = { if (it.mediaSourceId == "drive-lan") TabletSourceSection.LOCAL else mediaSection(it) }
        val sections = tabletSourceSections(sources, candidates, mapOf("instance-drive-lan" to type(CloudDriveMediaSource.FactoryId.value)), lanAsLocal)
        assertEquals(TabletSourceSection.LOCAL, sections["drive-lan"], "有候选的跟候选走 (同列表分段)")
        assertEquals(TabletSourceSection.LOCAL, sections["cache"])
    }

    @Test
    fun `no type row when there is only one type`() {
        val sources = listOf(source("site-a", count = 1), source("site-b"))
        val items = listOf(included(media("a1", "site-a", MediaSourceKind.WEB)))
        val sections = tabletSourceSections(sources, items, emptyMap(), mediaSection)
        assertEquals(emptyList(), tabletSourceTypeTabs(sources, sections, items, playingSourceId = null))
    }

    @Test
    fun `tabs count candidates per type and mark sign-in issues searching and playing`() {
        val sources = listOf(
            source("site-a", count = 2),
            source("site-b", state = MediaSourceFetchState.Failed(IllegalStateException(), 1)),
            source("site-c", state = MediaSourceFetchState.Working),
            source("bt-a", MediaSourceKind.BitTorrent, count = 1),
            source("drive-share", state = loginRequired),
        )
        val items = listOf(
            included(media("a1", "site-a", MediaSourceKind.WEB)),
            included(media("a2", "site-a", MediaSourceKind.WEB)),
            included(media("b1", "bt-a", MediaSourceKind.BitTorrent)),
            included(media("c1", "cache", MediaSourceKind.LocalCache)),
        )
        val sections = tabletSourceSections(sources, items, emptyMap(), mediaSection)
        val tabs = tabletSourceTypeTabs(sources, sections, items, playingSourceId = "site-a")

        assertEquals(
            listOf(null, TabletSourceSection.LOCAL, TabletSourceSection.DRIVE, TabletSourceSection.WEB, TabletSourceSection.BT),
            tabs.map { it.section },
            "「全部」在前, 其余按 本地 / 网盘 / 在线 / BT",
        )
        val all = tabs[0]
        assertEquals(4, all.count)
        assertFalse(all.loginRequired || all.issues > 0 || all.working || all.playing, "「全部」只写条数")

        val byType = tabs.associateBy { it.section }
        assertEquals(1, byType.getValue(TabletSourceSection.LOCAL).count)
        val drive = byType.getValue(TabletSourceSection.DRIVE)
        assertTrue(drive.loginRequired)
        assertEquals(0, drive.issues, "要登录的不算在异常里")
        val web = byType.getValue(TabletSourceSection.WEB)
        assertEquals(2, web.count)
        assertEquals(1, web.issues)
        assertTrue(web.working)
        assertTrue(web.playing)
        assertFalse(byType.getValue(TabletSourceSection.BT).playing)
    }

    @Test
    fun `type cells get their text width plus an equal share and fall back to equal widths`() {
        assertEquals(listOf(50, 50, 90), tabletSourceTypeWidths(natural = listOf(40, 40, 80), available = 190))
        assertEquals(listOf(30, 30, 30), tabletSourceTypeWidths(natural = listOf(40, 40, 80), available = 90), "放不下时等宽")
        assertEquals(emptyList(), tabletSourceTypeWidths(natural = emptyList(), available = 100))
    }

    @Test
    fun `chips of one type list sources with results first`() {
        val ordered = tabletSourceStateOrder(
            listOf(
                source("empty"),
                source("failed", state = MediaSourceFetchState.Failed(IllegalStateException(), 1)),
                source("paused", state = MediaSourceFetchState.Paused(1)),
                source("working", state = MediaSourceFetchState.Working),
                source("result-1", count = 3),
                source("result-2", count = 1),
            ),
        )
        assertEquals(listOf("result-1", "result-2", "working", "paused", "failed", "empty"), ordered.map { it.mediaSourceId })
    }

    @Test
    fun `the selected type follows the one source being viewed when it moves to another type`() {
        // 在「在线」里只看 Jellyfin, 局域网的结果回来后它归到「本地」: 类型跟过去, 列表不空
        val sections = mapOf("jellyfin" to TabletSourceSection.LOCAL, "web" to TabletSourceSection.WEB)
        assertEquals("LOCAL", tabletFollowedTypeFilter("jellyfin", sections, typeFilter = "WEB", tabsVisible = true))
        // 没换类、没只看一个源、停在「全部」: 照原样
        assertEquals("WEB", tabletFollowedTypeFilter("web", sections, typeFilter = "WEB", tabsVisible = true))
        assertEquals("WEB", tabletFollowedTypeFilter(null, sections, typeFilter = "WEB", tabsVisible = true))
        assertEquals(null, tabletFollowedTypeFilter("jellyfin", sections, typeFilter = null, tabsVisible = false))
        // 搜索期间出现新的类型，原来选中的源仍有可点的按钮。
        assertEquals("WEB", tabletFollowedTypeFilter("web", sections, typeFilter = null, tabsVisible = true))
        assertEquals("LOCAL", tabletFollowedTypeFilter("jellyfin", sections, typeFilter = null, tabsVisible = true))
        assertEquals(null, tabletFollowedTypeFilter(null, sections, typeFilter = null, tabsVisible = true))
        // 那个源这会儿还没归类: 照原样
        assertEquals("WEB", tabletFollowedTypeFilter("gone", sections, typeFilter = "WEB", tabsVisible = true))
    }
}
