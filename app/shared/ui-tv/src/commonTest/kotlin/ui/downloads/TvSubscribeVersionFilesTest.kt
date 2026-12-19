/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.cache.engine.TorrentFilesState
import me.him188.ani.app.domain.media.cache.engine.TorrentVideoFile
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.selection.TitleEpisodes
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 版本详情里的种子文件 (外部审查 12-14 #52): 只有 BT 资源有文件入口 (在线的详情不写「暂时无法获取种子信息」); 版本列表刷新后同一个版本换了代表的资源时,
 * 上一条资源的文件列表不拿来写、不跟着新资源交下去.
 */
class TvSubscribeVersionFilesTest {
    private val web = createTestDefaultMedia(
        mediaId = "web.1", mediaSourceId = "web", originalUrl = "",
        download = ResourceLocation.HttpStreamingFile("https://example.com/1.m3u8"), originalTitle = "Work 02", publishedTime = 0,
        properties = createTestMediaProperties(), episodeRange = null, location = MediaSourceLocation.Online, kind = MediaSourceKind.WEB,
    )

    private fun listed(path: String) = TorrentFilesState.Listed(
        files = listOf(TorrentVideoFile(path, size = 100, episodes = TitleEpisodes.Single(EpisodeSort(2), null, false), matches = true)),
        defaultPath = path, cachedPath = null,
    )

    @Test
    fun `only bt releases offer their files`() {
        val bt = testMedia("dmhy.1")
        assertEquals(bt, tvTorrentFilesTarget(testVersion("BT", item = bt)))
        assertNull(tvTorrentFilesTarget(testVersion("Web", kind = SourceCategory.WEB, item = web)), "在线的没有文件入口")
        assertNull(tvTorrentFilesTarget(testVersion("Recorded")), "照记录补的那一行没有资源")
    }

    @Test
    fun `the listing of the previous release is not used for the new one`() {
        val old = listed("old/02.mkv")
        assertNull(tvFilesOfShown(listedFor = "dmhy.old", listed = old, shown = "dmhy.new"), "版本刷新后换了代表的资源: 旧种子的文件列表不用")
    }

    // 不该变的

    @Test
    fun `the listing of the shown release is used`() {
        val current = listed("new/02.mkv")
        assertEquals(current, tvFilesOfShown(listedFor = "dmhy.new", listed = current, shown = "dmhy.new"))
        assertNull(tvFilesOfShown(listedFor = null, listed = null, shown = "dmhy.new"), "还没取到")
    }
}
