/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TorrentInfoEaseTest {
    private val hash = "74f7e24af5c173a7a48f5fa49efe37569a56007a"

    private fun media(id: String, download: ResourceLocation, kind: MediaSourceKind = MediaSourceKind.BitTorrent): Media = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = id.substringBefore('.'),
        originalUrl = "https://example.com/$id",
        download = download,
        originalTitle = "[组] 番 11",
        publishedTime = 0,
        properties = createTestMediaProperties(),
        episodeRange = null,
        location = MediaSourceLocation.Online,
        kind = kind,
    )

    private val bare = media("a.1", ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$hash"))
    private val trackers = media("b.1", ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$hash&dn=x&tr=udp%3A%2F%2Ftracker.example%3A80"))
    private val file = media("c.1", ResourceLocation.HttpTorrentFile("https://example.com/Download/20261211/$hash.torrent"))

    @Test
    fun `a torrent file is easiest then a magnet with trackers then a bare magnet`() {
        assertEquals(TorrentInfoEase.TORRENT_FILE, torrentInfoEaseOf(file))
        assertEquals(TorrentInfoEase.MAGNET_WITH_TRACKERS, torrentInfoEaseOf(trackers))
        assertEquals(TorrentInfoEase.BARE_MAGNET, torrentInfoEaseOf(bare))
        assertNull(torrentInfoEaseOf(media("d.1", ResourceLocation.HttpStreamingFile("https://example.com/1.m3u8"), kind = MediaSourceKind.WEB)))
    }

    @Test
    fun `a bare magnet is swapped for the same torrent with a torrent file`() {
        assertEquals(file, easiestTorrentOf(bare, listOf(bare, trackers, file)))
        assertEquals(trackers, easiestTorrentOf(bare, listOf(bare, trackers)))
        assertEquals(file, easiestTorrentOf(trackers, listOf(trackers, file)))
    }

    @Test
    fun `nothing easier or another torrent keeps the media`() {
        assertEquals(file, easiestTorrentOf(file, listOf(bare, trackers, file)))
        val other = media("e.1", ResourceLocation.HttpTorrentFile("https://example.com/Download/20261211/${"1".repeat(40)}.torrent"))
        assertEquals(bare, easiestTorrentOf(bare, listOf(bare, other)))
        assertEquals(bare, easiestTorrentOf(bare, emptyList()))
    }
}
