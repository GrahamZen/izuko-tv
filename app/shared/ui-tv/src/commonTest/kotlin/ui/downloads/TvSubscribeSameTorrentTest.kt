/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.datetime.TimeZone
import me.him188.ani.datasources.api.Media
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 「本机已经有这条资源的一份」照种子认 (用户 12-14 定): 同一个种子从哪个站列出来都算同一条; 没有种子信息的 (在线、网盘) 照资源编号.
 */
class TvSubscribeSameTorrentTest {
    private val local = testMedia("dmhy.410290", sourceId = "dmhy", hash = SAME_HASH)
    private val sameTorrent = testMedia("mikan.999", sourceId = "mikan", hash = SAME_HASH)
    private val otherTorrent = testMedia("mikan.111", sourceId = "mikan", hash = OTHER_HASH)

    private fun copy(media: Media, episodeId: Int = 1) =
        TvSubscribeDownload(episodeId, "c-${media.mediaId}", media.mediaId, completed = true, totalBytes = 1, progress = 1f, speedBytes = null, media = media)

    private fun input(vararg copies: TvSubscribeDownload) =
        TvSubscribeHeroInput(testSubscribed(testSubscription(), testSubjectOf()), copies.toList(), 0, TimeZone.UTC)

    @Test
    fun `a copy of the same torrent listed by another site counts as this release`() {
        val input = input(copy(local))
        assertEquals("c-dmhy.410290", tvSubscribeCopyOf(input, 1, sameTorrent)?.cacheId)
        assertEquals("c-dmhy.410290", tvSubscribeCopyOf(input, 1, local)?.cacheId)
        assertNull(tvSubscribeCopyOf(input, 1, otherTorrent))
        assertNull(tvSubscribeCopyOf(input, 2, sameTorrent), "别的集")
    }

    @Test
    fun `the row of the same torrent from another site is tagged as this copy`() {
        val input = input(copy(local))
        assertTrue(tvSubscribeIsThisCopy(input, 1, testVersion("FFF", item = sameTorrent), knownFiles = emptyMap()))
        assertFalse(tvSubscribeIsThisCopy(input, 1, testVersion("FFF", item = otherTorrent), knownFiles = emptyMap()))
    }

    /** 挑同一个种子里的别的文件: 本机有这条资源的一份 (照种子认) → 换文件 (改指 / 认集), 不再下一份 */
    @Test
    fun `picking another file of the same torrent from another site changes the file instead of downloading again`() {
        val input = input(copy(local))
        val hasCopy = tvSubscribeCopyOf(input, 1, sameTorrent) != null
        assertEquals(TvEpisodeVersionPick.ChangeFile("A/02.mkv"), tvEpisodeVersionPickOf(false, "A/02.mkv", hasCopy, cached = "A/01.mkv"))
        assertEquals(TvEpisodeVersionPick.Request("A/01.mkv", onDevice = true), tvEpisodeVersionPickOf(false, "A/01.mkv", hasCopy, cached = "A/01.mkv"))
    }

    private companion object {
        /** 种子的 infohash: 40 位十六进制才认 (见 torrentHashOf) */
        const val SAME_HASH = "68106c1100000000000000000000000000000000"
        const val OTHER_HASH = "ffff000000000000000000000000000000000000"
    }
}
