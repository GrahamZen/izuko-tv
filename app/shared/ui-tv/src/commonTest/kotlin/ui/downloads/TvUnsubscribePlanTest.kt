/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.domain.subscription.SeriesWork
import me.him188.ani.app.domain.subscription.SeriesWorkKind
import me.him188.ani.app.domain.subscription.SeriesWorks
import me.him188.ani.datasources.api.PackedDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 取消订阅的确认 (产品设计「取消订阅」): 「同系列」那个勾选管什么 ([tvUnsubscribeSeriesOf]), 勾了以后按下去取消哪几部、关不关新作通知、删哪些 ([tvUnsubscribePlanOf]),
 * 本机下好的怎么数 ([tvUnsubscribeDownloadedOf]).
 */
class TvUnsubscribePlanTest {
    private fun node(id: Int) = SeriesNode(id, "n$id", "", "", listOf("TV"), false, PackedDate(2020 + id, 1, 1), 12)

    /** 一份下好的缓存的完整身份 (资源 [mediaId]) */
    private fun k(mediaId: String) = MediaCacheKey(mediaId, "1", mediaId)

    private val series = SeriesWorks(
        listOf(
            SeriesWork(node(1), SeriesWorkKind.MAIN),
            SeriesWork(node(2), SeriesWorkKind.MAIN),
            SeriesWork(node(3), SeriesWorkKind.SIDE),
            SeriesWork(node(9), SeriesWorkKind.SAME_SETTING),
        ),
        complete = true,
    )

    private val downloaded = mapOf(
        2 to TvUnsubscribeDownloaded(mapOf(21 to setOf(k("a")), 22 to setOf(k("b"), k("c"))), 200),
        3 to TvUnsubscribeDownloaded(mapOf(31 to setOf(k("d"))), 50),
        1 to TvUnsubscribeDownloaded(),
    )

    @Test
    fun `the series check covers the other subscribed works and the new works of the series`() {
        val watch = NewWorksWatch(1, "s1", 0, known = setOf(1, 2))
        val all = tvUnsubscribeSeriesOf(2, series, subscribed = setOf(1, 2, 3, 9, 40), watches = listOf(watch))
        assertEquals(listOf(1, 3), all.others, "订阅着的同系列作品; 自己、相同世界观的、别的系列的不算")
        assertEquals(1, all.newWorks)
        assertTrue(all.offered)
        // 只有新作通知、只有同系列订着的都出; 两样都没有时不出
        assertTrue(tvUnsubscribeSeriesOf(2, series, subscribed = setOf(2), watches = listOf(watch)).offered)
        assertTrue(tvUnsubscribeSeriesOf(2, series, subscribed = setOf(2, 3), watches = emptyList()).offered)
        val none = tvUnsubscribeSeriesOf(2, series, subscribed = setOf(2), watches = emptyList())
        assertFalse(none.offered)
        // 平板选着「播出提醒」(新作通知跟着订阅开关, 不交给它看): 只问同系列的作品
        assertEquals(TvUnsubscribeSeries(listOf(1, 3), null), tvUnsubscribeSeriesOf(2, series, setOf(1, 2, 3), watches = null))
        // 同系列还没读到: 只认得这一部开着的新作通知
        assertEquals(TvUnsubscribeSeries(emptyList(), 2), tvUnsubscribeSeriesOf(2, null, setOf(1, 2), listOf(NewWorksWatch(2, "s2", 0))))
    }

    @Test
    fun `nothing ticked unsubscribes this work alone and keeps downloads`() {
        val plan = tvUnsubscribePlanOf(2, TvUnsubscribeSeries(listOf(1, 3), 1), downloaded, TvUnsubscribeChoice())
        assertEquals(listOf(2), plan.subjects)
        assertNull(plan.turnOffNewWorks)
        assertEquals(mapOf(2 to mapOf(21 to setOf(k("a")), 22 to setOf(k("b"), k("c")))), plan.deletable, "删除那个勾选写的是这一部下好的")
        assertEquals(2, plan.deletableCount)
        assertEquals(200, plan.deletableBytes)
        assertFalse(plan.delete)
        assertTrue(plan.deleting.isEmpty())
    }

    @Test
    fun `ticking the series takes the other works and turns the new works off`() {
        val plan = tvUnsubscribePlanOf(2, TvUnsubscribeSeries(listOf(1, 3), 1), downloaded, TvUnsubscribeChoice(series = true))
        assertEquals(listOf(2, 1, 3), plan.subjects)
        assertEquals(1, plan.turnOffNewWorks)
        assertEquals(setOf(2, 3), plan.deletable.keys, "一部都没下好的不算")
        assertEquals(3, plan.deletableCount)
        assertEquals(250, plan.deletableBytes)
    }

    @Test
    fun `ticking delete hands the counted copies of the works being unsubscribed`() {
        val alone = tvUnsubscribePlanOf(2, TvUnsubscribeSeries(listOf(1, 3)), downloaded, TvUnsubscribeChoice(delete = true))
        assertTrue(alone.delete)
        // 交的是确认上数到的那几份 (一集几份都在), 确认之后才下好的不在里面
        assertEquals(mapOf(2 to mapOf(21 to setOf(k("a")), 22 to setOf(k("b"), k("c")))), alone.deleting)
        val both = tvUnsubscribePlanOf(2, TvUnsubscribeSeries(listOf(1, 3)), downloaded, TvUnsubscribeChoice(series = true, delete = true))
        assertEquals(mapOf(2 to mapOf(21 to setOf(k("a")), 22 to setOf(k("b"), k("c"))), 3 to mapOf(31 to setOf(k("d")))), both.deleting)
        // 要取消的几部都没下好的: 没有删除那个勾选, 勾着也不删
        val nothing = tvUnsubscribePlanOf(1, TvUnsubscribeSeries(), downloaded, TvUnsubscribeChoice(delete = true))
        assertEquals(0, nothing.deletableCount)
        assertFalse(nothing.delete)
    }

    @Test
    fun `works unticked in the subscribe dialog are unsubscribed together`() {
        // 订阅弹窗里去掉了第 1、3 部的勾: 取消的就是这两部, 删除那个勾选写它们下好的; 不连同系列别的
        val batch = listOf(1, 3)
        val kept = tvUnsubscribePlanOf(1, TvUnsubscribeSeries(), downloaded, TvUnsubscribeChoice(), batch)
        assertEquals(batch, kept.subjects)
        assertNull(kept.turnOffNewWorks)
        assertEquals(mapOf(3 to mapOf(31 to setOf(k("d")))), kept.deletable)
        assertEquals(50, kept.deletableBytes)
        assertEquals(emptyMap(), kept.deleting)
        // 勾了删除: 删这两部下好的
        val deleting = tvUnsubscribePlanOf(1, TvUnsubscribeSeries(), downloaded, TvUnsubscribeChoice(delete = true), batch)
        assertTrue(deleting.delete)
        assertEquals(mapOf(3 to mapOf(31 to setOf(k("d")))), deleting.deleting)
    }

    @Test
    fun `a series tick without anything to take changes nothing`() {
        assertEquals(TvUnsubscribePlan.only(1), tvUnsubscribePlanOf(1, TvUnsubscribeSeries(), emptyMap(), TvUnsubscribeChoice(series = true)))
    }

    @Test
    fun `downloaded keeps every finished copy and counts their size`() {
        val downloads = listOf(
            TvSubscribeDownload(1, "a", "a", completed = true, totalBytes = 100, progress = 1f, speedBytes = 0, key = k("a")),
            TvSubscribeDownload(1, "b", "b", completed = true, totalBytes = 80, progress = 1f, speedBytes = 0, key = k("b")),
            TvSubscribeDownload(2, "c", "c", completed = false, totalBytes = 300, progress = 0.5f, speedBytes = 10, key = k("c")),
            TvSubscribeDownload(3, "d", "d", completed = true, totalBytes = null, progress = 1f, speedBytes = 0, key = k("d")),
        )
        // 第 3 集那份不知道多大 (在没接上的盘上): 一共多大也不知道, 勾选上不写大小
        assertEquals(TvUnsubscribeDownloaded(mapOf(1 to setOf(k("a"), k("b")), 3 to setOf(k("d"))), null), tvUnsubscribeDownloadedOf(downloads))
        assertEquals(TvUnsubscribeDownloaded(mapOf(1 to setOf(k("a"), k("b"))), 180), tvUnsubscribeDownloadedOf(downloads.filter { it.episodeId != 3 }))
        val plan = tvUnsubscribePlanOf(1, TvUnsubscribeSeries(), mapOf(1 to tvUnsubscribeDownloadedOf(downloads)), TvUnsubscribeChoice())
        assertNull(plan.deletableBytes)
    }

    /** 取消成了以后当场删勾了删除的那几份: 一集的几份都删成了才算删了, 有一份没删成算没删成 (提示里说); 没取消成的那几部不删 */
    @Test
    fun `deleting after unsubscribing counts episodes deleted and not deleted`() {
        val deleting = mapOf(1 to mapOf(11 to setOf(k("a"), k("b")), 12 to setOf(k("c"))), 2 to mapOf(21 to setOf(k("d"))))
        assertEquals(TvUnsubscribeDeleted(deleted = 2, notDeleted = 0), tvUnsubscribeDeletedOf(deleting, removed = listOf(1), notDeleted = emptySet()))
        assertEquals(TvUnsubscribeDeleted(deleted = 1, notDeleted = 1), tvUnsubscribeDeletedOf(deleting, removed = listOf(1), notDeleted = setOf(k("b"))))
        assertEquals(TvUnsubscribeDeleted(deleted = 3, notDeleted = 0), tvUnsubscribeDeletedOf(deleting, removed = listOf(1, 2), notDeleted = emptySet()))
    }

    /** 「同时删除已下载的 N 集（X）」: 一集有几份算一集, 大小几份加起来 (同订阅详情「剧集」右边那句、下载管理的口径) */
    @Test
    fun `the delete check counts episodes and adds up the size of every copy`() {
        val first = TvSubscribeDownload(1, "a", "a", completed = true, totalBytes = 100, progress = 1f, speedBytes = 0, key = k("a"))
        val second = TvSubscribeDownload(1, "b", "b", completed = true, totalBytes = 80, progress = 1f, speedBytes = 0, key = k("b"))
        val plan = tvUnsubscribePlanOf(1, TvUnsubscribeSeries(), mapOf(1 to tvUnsubscribeDownloadedOf(listOf(first, second))), TvUnsubscribeChoice(delete = true))
        assertEquals(1, plan.deletableCount)
        assertEquals(180, plan.deletableBytes)
        assertEquals(mapOf(1 to mapOf(1 to setOf(k("a"), k("b")))), plan.deleting)
    }

    @Test
    fun `downloaded copies sharing a cache id are told apart by their full identity`() {
        // 两集各一份, 展示编号撞了: 删除交的是各自的完整身份, 两份都在、认不混
        val downloads = listOf(
            TvSubscribeDownload(1, "dup", "m1", completed = true, totalBytes = 100, progress = 1f, speedBytes = 0, key = k("m1")),
            TvSubscribeDownload(2, "dup", "m2", completed = true, totalBytes = 100, progress = 1f, speedBytes = 0, key = k("m2")),
        )
        assertEquals(TvUnsubscribeDownloaded(mapOf(1 to setOf(k("m1")), 2 to setOf(k("m2"))), 200), tvUnsubscribeDownloadedOf(downloads))
    }

    /** 确认框一打开照几部此刻读出来的下载画 (订着的番一直收着); 有一部还没读出来才等 */
    @Test
    fun `the confirm draws from downloads already read and waits only for a work not read yet`() {
        val copy = TvSubscribeDownload(1, "a", "a", completed = true, totalBytes = 100, progress = 1f, speedBytes = 0, key = k("a"))
        assertEquals(
            mapOf(1 to TvUnsubscribeDownloaded(mapOf(1 to setOf(k("a"))), 100), 2 to tvUnsubscribeDownloadedOf(emptyList())),
            tvUnsubscribeDownloadedIn(listOf(1, 2), listOf(listOf(copy), emptyList())),
        )
        assertNull(tvUnsubscribeDownloadedIn(listOf(1, 2), listOf(listOf(copy), null)))
    }
}
