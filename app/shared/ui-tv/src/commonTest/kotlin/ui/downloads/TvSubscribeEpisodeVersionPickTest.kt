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

/**
 * 一集的资源列表里选一行 (外部审查 12-14 #45): 第 2 集本机有下好的 D, 正在换另一条 B (下到一半), 这时选回 D (或别的站列出的同一个种子 K)
 * 要照 O10 交 (下载那边照 E7 交付 D、结束 B), 不能因为它标着「当前下载」只关弹窗. 「当前下载」只管显示.
 */
class TvSubscribeEpisodeVersionPickTest {
    private val d = testMedia("dmhy.1", sourceId = "dmhy", hash = HASH_D)
    private val k = testMedia("mikan.2", sourceId = "mikan", hash = HASH_D)
    private val b = testMedia("dmhy.3", sourceId = "dmhy", hash = HASH_B)

    private fun copy(media: Media, completed: Boolean) =
        TvSubscribeDownload(2, "c-${media.mediaId}", media.mediaId, completed = completed, totalBytes = 1, progress = if (completed) 1f else 0.46f, speedBytes = null, media = media)

    /** 本机: D 下好了, B 下到 46% */
    private val input = TvSubscribeHeroInput(testSubscribed(testSubscription(), testSubjectOf()), listOf(copy(d, true), copy(b, false)), 0, TimeZone.UTC)

    private fun pickOf(media: Media, file: String? = null, cached: String? = null) =
        tvEpisodeVersionPickOf(change = false, file, hasCopy = tvSubscribeCopyOf(input, 2, media) != null, cached)

    @Test
    fun `picking back the copy on this device while another release downloads is requested`() {
        assertEquals(TvEpisodeVersionPick.Request(null, onDevice = true), pickOf(d))
    }

    @Test
    fun `picking the same torrent listed by another site is requested as the copy on this device`() {
        assertEquals(TvEpisodeVersionPick.Request(null, onDevice = true), pickOf(k))
    }

    @Test
    fun `picking the file the copy on this device already uses is requested`() {
        assertEquals(TvEpisodeVersionPick.Request("A/02.mkv", onDevice = true), pickOf(d, file = "A/02.mkv", cached = "A/02.mkv"))
    }

    /** 前一次没办成 (下载那边建不成、核对没过) 时再选同一行, 照样再交一次 (重开请求) */
    @Test
    fun `picking the same row again is requested again`() {
        val first = pickOf(d)
        val again = pickOf(d)
        assertEquals(TvEpisodeVersionPick.Request(null, onDevice = true), first)
        assertEquals(first, again)
    }

    // 不该变的

    @Test
    fun `a release not on this device is requested as a download`() {
        val other = testMedia("nyaa.4", sourceId = "nyaa", hash = HASH_OTHER)
        assertEquals(TvEpisodeVersionPick.Request(null, onDevice = false), pickOf(other))
    }

    @Test
    fun `another file of the copy on this device changes the file`() {
        assertEquals(TvEpisodeVersionPick.ChangeFile("A/03.mkv"), pickOf(d, file = "A/03.mkv", cached = "A/02.mkv"))
    }

    @Test
    fun `the change version list changes the whole version`() {
        assertEquals(TvEpisodeVersionPick.ChangeVersion, tvEpisodeVersionPickOf(change = true, file = null, hasCopy = true, cached = null))
    }

    private companion object {
        /** 种子的 infohash: 40 位十六进制才认 (见 torrentHashOf) */
        const val HASH_D = "d000000000000000000000000000000000000001"
        const val HASH_B = "b000000000000000000000000000000000000002"
        const val HASH_OTHER = "e000000000000000000000000000000000000003"
    }
}
