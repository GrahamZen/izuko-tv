/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.schedule.SourceListing
import me.him188.ani.app.domain.subscription.schedule.VersionListView
import me.him188.ani.app.domain.subscription.view.VersionChoices
import me.him188.ani.app.domain.subscription.view.VersionList
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 版本列表的类别筛选与「查不成」说明: 偏好里查的几类都出胶囊 (没查到的写 0); 一类一个版本都没列到、又有源查不成时说明是查不成;
 * 调度给的清单怎么换成界面用的, 标题下写什么时候查的.
 */
class TvSubscribeVersionKindsTest {
    private val prefKinds = listOf(SourceCategory.DRIVE, SourceCategory.BT)

    private val driveOnly = listOf(testVersion("a", SourceCategory.DRIVE), testVersion("b", SourceCategory.DRIVE))

    /** 这一次列的各个源: 每类 [totals] 个, 其中 [failed] 个查不成, [searching] 个还在查, 别的查完了 */
    private fun sources(
        failed: Map<SourceCategory, Int> = emptyMap(),
        totals: Map<SourceCategory, Int> = mapOf(SourceCategory.DRIVE to 12, SourceCategory.BT to 4),
        searching: Int = 0,
    ): List<SourceListing> = buildList {
        for ((kind, total) in totals) {
            val bad = failed[kind] ?: 0
            repeat(total) { index ->
                val id = "${kind.name.lowercase()}-$index"
                add(if (index < bad) SourceListing.Failed(id, id, kind, "timeout") else SourceListing.Done(id, id, kind))
            }
        }
        repeat(searching) { add(SourceListing.Searching("more-$it", "more-$it", SourceCategory.WEB)) }
    }

    private fun listed(failed: Map<SourceCategory, Int>, totals: Map<SourceCategory, Int> = mapOf(SourceCategory.DRIVE to 12, SourceCategory.BT to 4)) =
        TvSubscribeVersions(listedAtMillis = 1, sources = sources(failed, totals))

    @Test
    fun `a searched kind without versions still gets a chip with zero`() {
        assertEquals(listOf(SourceCategory.DRIVE to 2, SourceCategory.BT to 0), tvSubscribeKindCounts(driveOnly, prefKinds, prefKinds))
        // 不给查了哪几类时照旧只列有的
        assertEquals(listOf(SourceCategory.DRIVE to 2), tvSubscribeKindCounts(driveOnly, prefKinds))
    }

    @Test
    fun `a kind whose sources all failed is reported with its source count`() {
        val unreachable = tvSubscribeUnreachableKinds(listed(mapOf(SourceCategory.BT to 4, SourceCategory.DRIVE to 2)), driveOnly, prefKinds)
        // 网盘也有两个源连不上, 但列到了网盘版本: 不说
        assertEquals(listOf(Triple(SourceCategory.BT, 4, 4)), unreachable)
    }

    @Test
    fun `a kind where only some sources failed reports how many`() {
        val versions = listed(mapOf(SourceCategory.BT to 2), mapOf(SourceCategory.DRIVE to 12, SourceCategory.BT to 6))
        assertEquals(listOf(Triple(SourceCategory.BT, 6, 2)), tvSubscribeUnreachableKinds(versions, driveOnly, prefKinds))
    }

    @Test
    fun `a cooling source counts as failed`() {
        val versions = TvSubscribeVersions(listedAtMillis = 1, sources = listOf(SourceListing.Cooling("dmhy", "dmhy", SourceCategory.BT, untilMillis = 99)))
        assertEquals(listOf(Triple(SourceCategory.BT, 1, 1)), tvSubscribeUnreachableKinds(versions, driveOnly, prefKinds))
        assertEquals(99, versions.coolingUntilOf(SourceCategory.BT))
    }

    @Test
    fun `nothing is reported while the first listing is still running or when every kind found versions`() {
        val first = listed(mapOf(SourceCategory.BT to 4)).copy(listing = true, listedAtMillis = 0)
        assertEquals(emptyList(), tvSubscribeUnreachableKinds(first, driveOnly, prefKinds))
        // 过期了在重列 (存着的那一份还在): 照存着的说
        val refreshing = listed(mapOf(SourceCategory.BT to 4)).copy(listing = true)
        assertEquals(listOf(Triple(SourceCategory.BT, 4, 4)), tvSubscribeUnreachableKinds(refreshing, driveOnly, prefKinds))
        val withBt = driveOnly + testVersion("c", SourceCategory.BT)
        assertEquals(emptyList(), tvSubscribeUnreachableKinds(listed(mapOf(SourceCategory.BT to 3)), withBt, prefKinds))
        // 没有源查不成: 没有就是没有
        assertEquals(emptyList(), tvSubscribeUnreachableKinds(listed(emptyMap()), driveOnly, prefKinds))
    }

    @Test
    fun `the listing from the schedule keeps how many sources of each kind failed and how far it got`() {
        val view = VersionListView(1, null, sources = sources(mapOf(SourceCategory.BT to 4)), listedAtMillis = 5)
        val versions = VersionList(view, VersionChoices()).toTvSubscribeVersions()
        assertEquals(false, versions.listing)
        assertEquals(5, versions.listedAtMillis)
        assertEquals(listOf(Triple(SourceCategory.BT, 4, 4)), tvSubscribeUnreachableKinds(versions, driveOnly, prefKinds))
        // 在列: 真发请求的源查完几个 / 共几个照各源的情况数
        val running = VersionList(view.copy(listing = true, sources = sources(totals = mapOf(SourceCategory.BT to 3), searching = 13)), VersionChoices()).toTvSubscribeVersions()
        assertEquals(3, running.fetched)
        assertEquals(16, running.fetching)
    }

    @Test
    fun `sources answered from a stored listing or cooling from the start are not counted as fetching`() {
        val stored = SourceListing.Done("stored", "stored", SourceCategory.BT, storedAtMillis = 7)
        val cooling = SourceListing.Cooling("cooling", "cooling", SourceCategory.BT, untilMillis = 9)
        // 这一次发了请求被拦下的是查不成: 算查完了
        val blocked = SourceListing.Failed("blocked", "blocked", SourceCategory.WEB, "HTTP 429")
        val searching = SourceListing.Searching("searching", "searching", SourceCategory.WEB)
        val fresh = SourceListing.Done("fresh", "fresh", SourceCategory.DRIVE)
        val versions = TvSubscribeVersions(listing = true, sources = listOf(stored, cooling, blocked, searching, fresh))
        assertEquals(3, versions.fetching)
        assertEquals(2, versions.fetched)
        assertEquals("looking · 2/3", tvSubscribeListingText(versions, texts, 100))
        // 全照存着的结果出 (或在冷却): 不写进度
        assertEquals("looking", tvSubscribeListingText(TvSubscribeVersions(listing = true, sources = listOf(stored, cooling)), texts, 100))
        // 在查的源被内存低停着: 写为什么 (有存着的清单时接在什么时候查的后面)
        val held = searching.copy(heldBy = QueryHold.LowMemory)
        assertEquals("low memory · 1/2", tvSubscribeListingText(TvSubscribeVersions(listing = true, sources = listOf(blocked, held)), texts, 100))
        assertEquals("checked just now · low memory · 1/2", tvSubscribeListingText(TvSubscribeVersions(listing = true, listedAtMillis = 90, sources = listOf(blocked, held)), texts, 100))
    }

    @Test
    fun `a source that needs a cloud drive sign in counts as failed but not as fetching`() {
        val login = SourceListing.NeedsLogin("test-drive", "test-drive", SourceCategory.DRIVE)
        val share = SourceListing.NeedsLogin("share", "share", SourceCategory.DRIVE)
        val versions = TvSubscribeVersions(listedAtMillis = 1, sources = listOf(login, share, SourceListing.Done("dmhy", "dmhy", SourceCategory.BT)))
        assertEquals(2, versions.failedOf(SourceCategory.DRIVE))
        assertEquals(2, versions.needsLoginOf(SourceCategory.DRIVE))
        assertEquals(0, versions.needsLoginOf(SourceCategory.BT))
        // 没发请求: 不算进「查了几个 / 共几个」
        assertEquals(1, versions.fetching)
        assertEquals(listOf(Triple(SourceCategory.DRIVE, 2, 2)), tvSubscribeUnreachableKinds(versions, emptyList(), prefKinds))
    }

    private val texts = TvSubscribeVersionTexts(
        listing = "looking", listingCached = "checked %1${'$'}s · updating", listed = "checked %1${'$'}s", notAired = "", noVersions = "",
        current = "", auto = "", autoDesc = "", moreBelow = "", upTo = "", size = "", earlyDays = "", earlyHours = "", lateDays = "", lateHours = "",
        progress = TvCountText("%1${'$'}d/%2${'$'}d"), agoNow = "just now", agoMinutes = "%1${'$'}d min ago", agoHours = "%1${'$'}d h ago", agoDays = "%1${'$'}d d ago",
        paused = TvSubscribePickingTexts(playing = "playing", offline = "offline", lowMemory = "low memory"),
        unanswered = "refresh failed", unansweredFirst = "search failed", partial = "some failed",
    )

    @Test
    fun `the title line of a list that was not looked up does not say when it was checked`() {
        // 整部的列表没查 (还没开播; 连载中而正片都没写播出日期, 审查第 24 条): 数据层不给列完的时刻, 不写「刚刚查的」
        val now = 100 * 3_600_000L
        assertEquals("", tvSubscribeListingText(TvSubscribeVersions(unlisted = MissReason.UNDATED), texts, now))
        assertEquals("", tvSubscribeListingText(TvSubscribeVersions(notAired = true), texts, now))
    }

    @Test
    fun `the title line says when the stored listing was checked`() {
        val hour = 3_600_000L
        val now = 100 * hour
        assertEquals("checked 3 h ago", tvSubscribeListingText(TvSubscribeVersions(listedAtMillis = now - 3 * hour - 1), texts, now))
        assertEquals("checked just now", tvSubscribeListingText(TvSubscribeVersions(listedAtMillis = now - 30_000), texts, now))
        assertEquals("checked 12 min ago", tvSubscribeListingText(TvSubscribeVersions(listedAtMillis = now - 12 * 60_000), texts, now))
        assertEquals("checked 2 d ago", tvSubscribeListingText(TvSubscribeVersions(listedAtMillis = now - 50 * hour), texts, now))
        // 过期了在重列: 存着的照写, 接正在更新与进度
        val running = sources(totals = mapOf(SourceCategory.BT to 3), searching = 13)
        assertEquals(
            "checked 3 h ago · updating · 3/16",
            tvSubscribeListingText(TvSubscribeVersions(listing = true, listedAtMillis = now - 3 * hour, sources = running), texts, now),
        )
        // 头一回列
        assertEquals("looking · 3/16", tvSubscribeListingText(TvSubscribeVersions(listing = true, sources = running), texts, now))
        assertEquals("", tvSubscribeListingText(TvSubscribeVersions(), texts, now))
        // 最近一次外站没答上来: 写上一次什么时候查的, 接刷新失败; 没列成过而本机答了几行的只写查找失败; 一行都没有的标题下不写 (列表里写)
        assertEquals("checked 3 h ago · refresh failed", tvSubscribeListingText(TvSubscribeVersions(listedAtMillis = now - 3 * hour, unanswered = true), texts, now))
        val localOnly = TvSubscribeVersionChoices(current = null, matched = listOf(testVersion("Local 1080P")), below = emptyList())
        assertEquals("search failed", tvSubscribeListingText(TvSubscribeVersions(unanswered = true, choices = localOnly), texts, now))
        assertEquals("", tvSubscribeListingText(TvSubscribeVersions(unanswered = true), texts, now))
        // 部分外站没答上来: 只写部分刷新失败, 不带时间 (几个站的结果新旧不一)
        assertEquals("some failed", tvSubscribeListingText(TvSubscribeVersions(listedAtMillis = now - 3 * hour, partial = true), texts, now))
    }
}
