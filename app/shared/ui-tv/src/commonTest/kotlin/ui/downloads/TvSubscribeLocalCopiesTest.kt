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
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.datasources.api.Media
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * 更换资源列表里始终有这一集本机的每一份 (用户 12-14 定): 这次查到的列表里没有的照本机记录补一行, 标「当前下载」;
 * 跟列表里同一个种子或同一个编号的那一行合成一行, 不重复.
 */
class TvSubscribeLocalCopiesTest {
    private val local = testMedia("dmhy.410290", sourceId = "dmhy", hash = LOCAL_HASH)
    private val sameTorrent = testMedia("mikan.999", sourceId = "mikan", hash = LOCAL_HASH)
    private val otherTorrent = testMedia("mikan.111", sourceId = "mikan", hash = OTHER_HASH)

    private val subscribed = testVersion("Sub", item = testMedia("dmhy.1", hash = "1111000000000000000000000000000000000000"))
    private val listedBt = testVersion("Other", item = testMedia("dmhy.2", hash = "2222000000000000000000000000000000000000"))
    private val listedWeb = testVersion("Web", kind = SourceCategory.WEB, item = testMedia("web.1", sourceId = "web", hash = "web.1"))

    private fun choices(
        current: TvSubscribeVersion? = subscribed,
        matched: List<TvSubscribeVersion> = listOf(listedBt, listedWeb),
        below: List<TvSubscribeVersion> = emptyList(),
        excluded: List<TvSubscribeVersion> = emptyList(),
    ) = TvSubscribeVersionChoices(current, matched, below, excluded = excluded)

    private fun copy(media: Media) =
        TvSubscribeDownload(1, "c-${media.mediaId}", media.mediaId, completed = true, totalBytes = 1, progress = 1f, speedBytes = null, media = media)

    private fun sectionsOf(choices: TvSubscribeVersionChoices) =
        tvSubscribeVersionSections(choices).map { (kind, list) -> kind to list.map { it.label } }

    @Test
    fun `a local copy missing from the list gets a row after the subscribed row in its kind section`() {
        val result = tvSubscribeWithLocalCopies(choices(), listOf(testVersion("DHR", item = local)))
        assertEquals(
            listOf(SourceCategory.BT to listOf("Sub", "DHR", "Other"), SourceCategory.WEB to listOf("Web")),
            sectionsOf(result),
        )
        val row = result.all.first { it.label == "DHR" }
        assertTrue(row.localCopy)
        val input = TvSubscribeHeroInput(testSubscribed(testSubscription(), testSubjectOf()), listOf(copy(local)), 0, TimeZone.UTC)
        assertTrue(tvSubscribeIsThisCopy(input, 1, row, knownFiles = emptyMap()), "补的那一行标「当前下载」")
    }

    @Test
    fun `without a subscribed row the local copy leads its kind section`() {
        val result = tvSubscribeWithLocalCopies(choices(current = null), listOf(testVersion("DHR", item = local)))
        assertEquals(
            listOf(SourceCategory.BT to listOf("DHR", "Other"), SourceCategory.WEB to listOf("Web")),
            sectionsOf(result),
        )
    }

    @Test
    fun `a local copy of a kind with no listed rows forms the last section`() {
        val drive = testVersion("Folder", kind = SourceCategory.DRIVE, item = testMedia("drive.1", sourceId = "drive", hash = "drive.1"))
        val result = tvSubscribeWithLocalCopies(choices(), listOf(drive))
        assertEquals(
            listOf(SourceCategory.BT to listOf("Sub", "Other"), SourceCategory.WEB to listOf("Web"), SourceCategory.DRIVE to listOf("Folder")),
            sectionsOf(result),
        )
    }

    @Test
    fun `a local copy not matching the preferences is not folded`() {
        val result = tvSubscribeWithLocalCopies(choices(), listOf(testVersion("DHR", matches = false, item = local)))
        assertTrue(result.matched.any { it.label == "DHR" })
        assertTrue(result.below.isEmpty())
    }

    @Test
    fun `a local copy sharing the lineage of a listed row with another torrent gets its own row`() {
        val listed = testVersion("DHR", item = otherTorrent)
        val result = tvSubscribeWithLocalCopies(choices(matched = listOf(listed)), listOf(testVersion("DHR", item = local)))
        val rows = result.all.filter { it.label == "DHR" }
        assertEquals(2, rows.size)
        assertNotEquals(rows[0].identity(), rows[1].identity(), "版本详情照它认是哪一行")
        assertEquals(2, tvSubscribeVersionRowKeys(rows, "v").distinct().size)
    }

    @Test
    fun `two records of the same local copy give one row`() {
        val result = tvSubscribeWithLocalCopies(choices(), listOf(testVersion("DHR", item = local), testVersion("DHR", item = local)))
        assertEquals(1, result.all.count { it.label == "DHR" })
    }

    // 不该变的: 本机那份在列表里时不重复

    @Test
    fun `a local copy listed under the same id is not listed again`() {
        val listed = testVersion("DHR", item = local)
        val before = choices(matched = listOf(listedBt, listed))
        val result = tvSubscribeWithLocalCopies(before, listOf(testVersion("DHR", item = local)))
        assertSame(before, result)
    }

    @Test
    fun `a local copy listed as the same torrent from another site is not listed again`() {
        val before = choices(matched = listOf(testVersion("Mikan DHR", item = sameTorrent)))
        val result = tvSubscribeWithLocalCopies(before, listOf(testVersion("DHR", item = local)))
        assertSame(before, result)
        assertFalse(result.all.any { it.localCopy })
    }

    @Test
    fun `a local copy folded below stays where it is listed`() {
        val folded = choices(below = listOf(testVersion("DHR", matches = false, item = sameTorrent)))
        assertSame(folded, tvSubscribeWithLocalCopies(folded, listOf(testVersion("DHR", item = local))))
    }

    /**
     * 外部审查 12-14 #48: 现在订的是在线, BT 只有一行、被偏好排除, 跟本机那份是同一个种子. 已排除的那一类没有签, 那一行到不了;
     * 本机那份要到得了: 那一行挪进它那一类那一节 (有了它就有 BT 签), 排除原因留着 (行上跟在标签后面), 不另补一行
     */
    @Test
    fun `a local copy listed only as excluded moves into its kind section`() {
        val web = testVersion("Web", kind = SourceCategory.WEB, item = testMedia("web.9", sourceId = "web", hash = "web.9"))
        val bt = testVersion("Mikan DHR", excludedBy = MediaExclusionReason.ExcludedAlliance, item = sameTorrent)
        val result = tvSubscribeWithLocalCopies(choices(current = web, matched = emptyList(), excluded = listOf(bt)), listOf(testVersion("DHR", item = local)))
        assertEquals(listOf(SourceCategory.WEB to listOf("Web"), SourceCategory.BT to listOf("Mikan DHR")), sectionsOf(result))
        assertTrue(result.excluded.isEmpty(), "不在「已排除」里再列一次")
        val moved = result.matched.single()
        assertEquals(MediaExclusionReason.ExcludedAlliance, moved.excludedBy, "排除原因留着")
        assertEquals(sameTorrent.mediaId, moved.item?.mediaId, "就是列到的那一行, 不另补")
    }

    /** 已排除的是别的种子: 照旧补本机那一行, 已排除的那一行照旧 */
    @Test
    fun `an excluded row of another torrent stays excluded and the local copy gets its own row`() {
        val bt = testVersion("Other", excludedBy = MediaExclusionReason.ExcludedAlliance, item = otherTorrent)
        val result = tvSubscribeWithLocalCopies(choices(excluded = listOf(bt)), listOf(testVersion("DHR", item = local)))
        assertEquals(listOf(bt), result.excluded)
        assertTrue(result.matched.any { it.localCopy && it.item?.mediaId == local.mediaId })
    }

    @Test
    fun `the subscribed row being the local copy is not listed again`() {
        val before = choices(current = testVersion("Sub", item = sameTorrent))
        assertSame(before, tvSubscribeWithLocalCopies(before, listOf(testVersion("DHR", item = local))))
    }

    private companion object {
        /** 种子的 infohash: 40 位十六进制才认 (见 torrentHashOf) */
        const val LOCAL_HASH = "68106c1100000000000000000000000000000000"
        const val OTHER_HASH = "ffff000000000000000000000000000000000000"
    }
}
