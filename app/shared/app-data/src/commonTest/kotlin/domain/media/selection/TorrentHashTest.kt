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

class TorrentHashTest {
    private val hash = "752d71fa50fbdedb3c044630e9a33cf7b99c6480"

    private fun media(download: ResourceLocation): Media = createTestDefaultMedia(
        mediaId = "dmhy.1",
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com/1",
        download = download,
        originalTitle = "[组] 番 01",
        publishedTime = 0,
        properties = createTestMediaProperties(),
        episodeRange = null,
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )

    @Test
    fun `magnet links give their infohash in lower case hex`() {
        assertEquals(hash, torrentHashOf(media(ResourceLocation.MagnetLink("magnet:?xt=urn:btih:${hash.uppercase()}&dn=x"))))
        // Base32 写法换成十六进制
        assertEquals(hash, torrentHashOf(media(ResourceLocation.MagnetLink("magnet:?xt=urn:btih:OUWXD6SQ7PPNWPAEIYYOTIZ4664ZYZEA"))))
    }

    @Test
    fun `torrent file addresses give the hash in their path`() {
        assertEquals(hash, torrentHashOf(media(ResourceLocation.HttpTorrentFile("https://mikanani.me/Download/20250101/$hash.torrent"))))
    }

    @Test
    fun `anything else is not recognized`() {
        assertNull(torrentHashOf(media(ResourceLocation.HttpTorrentFile("https://example.com/download/123.torrent"))))
        assertNull(torrentHashOf(media(ResourceLocation.MagnetLink("magnet:?xt=urn:btih:1234"))))
        // 不是种子文件的地址里碰巧有 40 位十六进制, 不算
        assertNull(torrentHashOf(media(ResourceLocation.HttpStreamingFile("https://example.com/$hash.mp4"))))
    }
}
