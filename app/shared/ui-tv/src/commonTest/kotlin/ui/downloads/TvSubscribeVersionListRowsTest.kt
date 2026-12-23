/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 版本列表排成原生列表的那几行 ([tvSubscribeVersionListRows]): 签上面的几行、先后、节标题 (不止一类时)、在线一个源一行几颗胶囊、
 * 折起来的两行、现在订的铺浅底、标签的兜底、一句没有版本, 与落点用的几个键 (第一个能选的、展开的第一行); 选着哪一类 ([tvSubscribeVersionListKind]).
 */
class TvSubscribeVersionListRowsTest {
    private val texts = TvSubscribeVersionListTexts(
        versions = TvSubscribeVersionTexts(
            listing = "listing", listingCached = "cached", listed = "listed", notAired = "not aired", noVersions = "no versions",
            current = "current %1\$s", auto = "auto", autoDesc = "auto desc",
            moreBelow = "more %1\$d", upTo = "ep %1\$s", size = "%1\$s", earlyDays = "", earlyHours = "", lateDays = "", lateHours = "",
            showExcluded = "show excluded %1\$d", hideExcluded = "hide excluded %1\$d", unanswered = "refresh failed", unansweredFirst = "search failed",
        ),
        kindLabels = mapOf(SourceCategory.BT to "BT", SourceCategory.DRIVE to "Drive"),
        belowTag = "below",
        currentMissing = "missing",
        exclusion = { if (it == MediaExclusionReason.ExcludedAlliance) "alliance" else "" },
        episode = "#%1\$s",
    )

    /** 一个版本; [below] = 不满足偏好 (选源器判的) */
    private fun version(key: String, kind: SourceCategory = SourceCategory.BT, excludedBy: MediaExclusionReason? = null, below: Boolean = false) =
        testVersion("Group $key", kind, sourceId = "s", latestSort = "5", matches = !below, excludedBy = excludedBy).copy(key = key)

    private val lead = TvSubscribeVersionLead("auto", "Auto", "auto desc", highlighted = true) {}

    private fun rows(
        choices: TvSubscribeVersionChoices,
        leading: List<TvSubscribeVersionLead> = listOf(lead),
        showBelow: Boolean = false,
        showExcluded: Boolean = false,
        listing: Boolean = false,
        emptyNote: Boolean = false,
        tagOf: (TvSubscribeVersion) -> String = { "" },
        titles: List<String> = emptyList(),
    ) = tvSubscribeVersionListRows(
        choices, leading, showBelow, showExcluded, listing, notAired = false, emptyNote, titles, texts, tagOf,
    )

    private fun TvSubscribeVersionListRows.keys() = items.map { it.key }

    private fun TvSubscribeVersionListRows.choice(key: String) = items.first { it.key == key } as TvNativeListItem.Choice

    @Test
    fun `leading rows go above the tabs and sections head only versions of several kinds`() {
        val bt = version("a")
        val drive = version("d", SourceCategory.DRIVE)
        val mixed = rows(TvSubscribeVersionChoices(current = null, matched = listOf(bt, drive), below = emptyList()))
        assertEquals(listOf("lead-auto"), mixed.pinned.map { it.key })
        assertTrue(mixed.pinned.single().highlighted)
        assertEquals(listOf("h-BT", "v-BT-Group a", "h-DRIVE", "v-DRIVE-Group d"), mixed.keys())
        assertTrue(mixed.items[0] is TvNativeListItem.Section, "节标题不能选")
        assertEquals("lead-auto", mixed.first, "落点落签上面的第一行")
        assertEquals(listOf(bt, drive), mixed.listed)
        assertEquals(bt, mixed.versions["v-BT-Group a"])
        // 签选着一类时只有那一类: 不写节标题
        val single = rows(TvSubscribeVersionChoices(current = null, matched = listOf(bt), below = emptyList()), leading = emptyList())
        assertEquals(listOf("v-BT-Group a"), single.keys())
        assertEquals("v-BT-Group a", single.first)
    }

    @Test
    fun `every exclusion reason writes its own text and none writes nothing`() {
        val texts = TvSubscribeExclusionTexts(
            titleMismatch = "title", seasonMismatch = "season", beforeAiring = "before", alliance = "alliance", excludedTitle = "keyword", noSubtitle = "raw",
            singleEpisode = "single", unsupported = "unsupported", episodeMismatch = "episode", cacheNotReady = "cache", volumeEpisodesUnknown = "volume",
        )
        // 原盘 (BDMV、ISO) 排除用的是这一种
        assertEquals("unsupported", tvSubscribeExclusionText(MediaExclusionReason.UnsupportedByPlatformPlayer, texts))
        assertEquals("title", tvSubscribeExclusionText(MediaExclusionReason.SubjectNameMismatch, texts))
        assertEquals("season", tvSubscribeExclusionText(MediaExclusionReason.FromSequelSeason, texts))
        assertEquals("season", tvSubscribeExclusionText(MediaExclusionReason.FromSeriesSeason, texts))
        assertEquals("before", tvSubscribeExclusionText(MediaExclusionReason.PublishedBeforeAiring, texts))
        assertEquals("alliance", tvSubscribeExclusionText(MediaExclusionReason.ExcludedAlliance, texts))
        // 偏好里「标题排除」的关键词
        assertEquals("keyword", tvSubscribeExclusionText(MediaExclusionReason.ExcludedTitle, texts))
        assertEquals("raw", tvSubscribeExclusionText(MediaExclusionReason.MediaWithoutSubtitle, texts))
        assertEquals("single", tvSubscribeExclusionText(MediaExclusionReason.SingleEpisodeForCompleteSubject(null), texts))
        assertEquals("episode", tvSubscribeExclusionText(MediaExclusionReason.EpisodeMismatch(null), texts))
        assertEquals("cache", tvSubscribeExclusionText(MediaExclusionReason.CacheNotReady, texts))
        assertEquals("volume", tvSubscribeExclusionText(MediaExclusionReason.UnknownVolumeEpisodes, texts))
        assertEquals("", tvSubscribeExclusionText(null, texts))
    }

    @Test
    fun `leading rows and versions use the one line layout with the details split into two lines`() {
        val sized = testVersion("Group s", SourceCategory.BT, sourceId = "s", latestSort = "8", episodeSizeBytes = 1024L * 1024).copy(key = "s")
        val rows = rows(TvSubscribeVersionChoices(current = null, matched = listOf(sized), below = listOf(version("b", below = true))), showBelow = true)
        assertTrue(rows.pinned.all { it.aside }, "签上面的几行单行排法")
        val row = rows.choice("v-BT-Group s")
        assertTrue(row.aside)
        // 上一行到第几集, 下一行每集多大
        assertEquals(2, row.detail.lines().size, row.detail)
        assertEquals("ep 8", row.detail.lines().first())
        assertTrue(rows.choice("b-BT-Group b").aside, "展开的不满足偏好的也单行排法")
        assertEquals("BT · ep 5", rows.choice("b-BT-Group b").detail, "没有第二段时只一行")
        // 「显示不满足偏好的版本」那一行没有小字: 照原来的排法
        assertFalse(rows(TvSubscribeVersionChoices(current = null, matched = emptyList(), below = listOf(version("b", below = true)))).choice(TV_VERSION_LIST_MORE_KEY).aside)
    }

    @Test
    fun `a leading sentence breaks at its first clause instead of in the middle of a word`() {
        assertEquals("按版本偏好选择版本并用于后续剧集；\n断更或失效时自动重新选择。", tvSubscribeAsideClauses("按版本偏好选择版本并用于后续剧集；断更或失效时自动重新选择。"))
        assertEquals("Picks by your preferences;\nchanges when it stops.", tvSubscribeAsideClauses("Picks by your preferences; changes when it stops."))
        assertEquals("第 3、4 集正在下载，\n第 1、2 集已下载", tvSubscribeAsideClauses("第 3、4 集正在下载，第 1、2 集已下载"))
        // 没有分句、已经分好行的照原样
        assertEquals("第 8 集已下载", tvSubscribeAsideClauses("第 8 集已下载"))
        assertEquals("a\nb；c", tvSubscribeAsideClauses("a\nb；c"))
        assertEquals("auto desc", rows(TvSubscribeVersionChoices(current = null, matched = emptyList(), below = emptyList())).pinned.single().detail)
    }

    @Test
    fun `online versions go one source a row with a chip for each line`() {
        fun web(source: String, channel: String, sort: String = "8") = version("$source-$channel", SourceCategory.WEB).copy(
            label = "$source · $channel", sourceId = source, sourceName = source, latestSort = sort,
        )
        val current = web("giri", "Line 1")
        val behind = web("giri", "Line 2", sort = "7")
        val other = web("sakura", "Main")
        val former = web("sakura", "Backup")
        val rows = rows(
            TvSubscribeVersionChoices(current = current, matched = listOf(behind, other, former), below = emptyList()),
            leading = emptyList(),
            tagOf = { if (it === current) "current" else if (it === former) "former" else "" },
        )
        assertEquals(listOf("w-giri", "w-sakura"), rows.keys(), "照源第一次出现的先后, 一个源一行")
        val giri = rows.items[0] as TvNativeListItem.Chips
        assertEquals("giri", giri.label)
        assertEquals("ep 8", giri.detail, "写这个源最新的那集")
        assertEquals(listOf("Line 1", "Line 2 · #7"), giri.chips.map { it.label }, "落后的线路接集号; 现在订的不接标签")
        assertEquals(listOf(true, false), giri.chips.map { it.selected })
        assertTrue(giri.chips.all { it.longClickable })
        val sakura = rows.items[1] as TvNativeListItem.Chips
        assertEquals(listOf("Main", "Backup · former"), sakura.chips.map { it.label }, "别的标签接在后面")
        assertEquals(current, rows.versions[giri.chips[0].id], "胶囊的 id 认回版本")
        assertEquals(listOf(current, behind, other, former), rows.listed)
        assertEquals("w-giri", rows.first)
        assertEquals(giri.chips[0].id, rows.current, "落点落现在订的那一颗")
    }

    @Test
    fun `the landing row is the one in use`() {
        val other = version("a")
        val inUse = version("b")
        val choices = TvSubscribeVersionChoices(current = inUse, matched = listOf(other), below = emptyList())
        // 指定的: 签上面「自动」那一行不铺底, 落现在订的那个版本, 不落第一行
        val pinned = rows(choices, leading = listOf(TvSubscribeVersionLead("auto", "Auto", "auto desc", highlighted = false) {}))
        assertEquals("lead-auto", pinned.first)
        assertEquals(inUse, pinned.versions[pinned.current], "指定的: 落现在订的那个版本")
        // 自动的: 签上面铺浅底的「自动」那一行就是现在用的
        assertEquals("lead-auto", rows(choices).current)
        // 还没列着现在订的: 没有, 落第一行
        assertNull(rows(TvSubscribeVersionChoices(current = null, matched = listOf(other), below = emptyList()), leading = emptyList()).current)
    }

    @Test
    fun `the list shows the kind picked on a tab or else the kind of the current version`() {
        val kinds = listOf(SourceCategory.BT, SourceCategory.WEB)
        assertEquals(SourceCategory.WEB, tvSubscribeVersionListKind(kinds, picked = SourceCategory.WEB, current = SourceCategory.BT), "换过签的照换的")
        assertEquals(SourceCategory.WEB, tvSubscribeVersionListKind(kinds, picked = null, current = SourceCategory.WEB), "没换过的落现在用的那一类")
        assertEquals(SourceCategory.BT, tvSubscribeVersionListKind(kinds, picked = SourceCategory.DRIVE, current = SourceCategory.DRIVE), "那一类没有版本时落第一类")
        assertNull(tvSubscribeVersionListKind(emptyList(), picked = null, current = SourceCategory.BT), "一个版本都没有")
    }

    @Test
    fun `the current version is highlighted and tagged and dimmed when it no longer matches`() {
        val current = version("c", below = true)
        val rows = rows(
            TvSubscribeVersionChoices(current = current, matched = listOf(version("a")), below = emptyList()),
            tagOf = { if (it === current) "current" else "" },
        )
        val row = rows.choice("v-BT-Group c")
        assertTrue(row.highlighted)
        assertTrue(row.dim, "现在订的不满足偏好时压淡")
        assertEquals("current", row.tag)
        assertTrue(row.longClickable)
        assertEquals("v-BT-Group c", rows.keys()[0], "现在订的排在那一节最前")
    }

    @Test
    fun `a missing current version says so only after the listing finished`() {
        val current = version("c")
        val choices = TvSubscribeVersionChoices(current = current, matched = emptyList(), below = emptyList(), currentMissing = true)
        assertEquals("", rows(choices, listing = true).choice("v-BT-Group c").detail)
        assertEquals("missing", rows(choices).choice("v-BT-Group c").detail)
    }

    @Test
    fun `versions below the preferences fold into one row and expand dimmed with a fallback tag`() {
        val below = listOf(version("b1", below = true), version("b2", below = true))
        val choices = TvSubscribeVersionChoices(current = null, matched = emptyList(), below = below)
        val folded = rows(choices, leading = emptyList())
        assertEquals(listOf(TV_VERSION_LIST_MORE_KEY), folded.keys())
        assertEquals("more 2", folded.choice(TV_VERSION_LIST_MORE_KEY).label)
        assertEquals(TV_VERSION_LIST_MORE_KEY, folded.first, "还没有满足偏好的版本时落「不满足偏好」那一行")
        assertNull(folded.firstBelow)

        val expanded = rows(choices, leading = emptyList(), showBelow = true)
        assertEquals(listOf("b-BT-Group b1", "b-BT-Group b2"), expanded.keys())
        assertEquals("b-BT-Group b1", expanded.firstBelow)
        assertTrue(expanded.items.all { (it as TvNativeListItem.Choice).dim })
        assertEquals(listOf("below", "below"), expanded.items.map { (it as TvNativeListItem.Choice).tag })
        assertEquals("BT · ep 5", expanded.choice("b-BT-Group b1").detail, "折起来的写类别")
    }

    @Test
    fun `excluded versions toggle under their own row with the reason as the tag`() {
        val excluded = version("x", excludedBy = MediaExclusionReason.ExcludedAlliance)
        val choices = TvSubscribeVersionChoices(current = null, matched = listOf(version("a")), below = emptyList(), excluded = listOf(excluded))
        val hidden = rows(choices)
        assertEquals(TV_VERSION_LIST_EXCLUDED_KEY, hidden.keys().last())
        assertEquals("show excluded 1", hidden.choice(TV_VERSION_LIST_EXCLUDED_KEY).label)
        assertNull(hidden.firstExcluded)

        val shown = rows(choices, showExcluded = true)
        assertEquals(listOf(TV_VERSION_LIST_EXCLUDED_KEY, "x-BT-Group x"), shown.keys().takeLast(2))
        assertEquals("hide excluded 1", shown.choice(TV_VERSION_LIST_EXCLUDED_KEY).label)
        assertEquals("x-BT-Group x", shown.firstExcluded)
        assertEquals("alliance", shown.choice("x-BT-Group x").tag)
        assertEquals(excluded, shown.versions["x-BT-Group x"])
    }

    @Test
    fun `an empty list says there are no versions and has nothing to land on`() {
        val rows = rows(TvSubscribeVersionChoices(current = null, matched = emptyList(), below = emptyList()), leading = emptyList(), emptyNote = true)
        assertEquals(1, rows.items.size)
        assertTrue(rows.items.single() is TvNativeListItem.Empty)
        assertNull(rows.first)
        assertEquals("no versions", (rows.items.single() as TvNativeListItem.Empty).text)
        // 最近一次一个源都没答上来: 不当成查完了没有版本
        val unanswered = tvSubscribeVersionListRows(
            TvSubscribeVersionChoices(current = null, matched = emptyList(), below = emptyList()), emptyList(), showBelow = false, showExcluded = false,
            listing = false, notAired = false, emptyNote = true, titles = emptyList(), texts = texts, tagOf = { "" }, unanswered = true,
        )
        assertEquals("search failed", (unanswered.items.single() as TvNativeListItem.Empty).text)
    }

    @Test
    fun `an airing show without episode dates says why its list is empty`() {
        // 审查第 24 条: 连载中而正片都没写播出日期, 整部的列表不查: 空着时写为什么 (同订阅那一句), 不写「开播后自动查找版本」
        val undated = tvSubscribeVersionListRows(
            TvSubscribeVersionChoices(current = null, matched = emptyList(), below = emptyList()), emptyList(), showBelow = false, showExcluded = false,
            listing = false, notAired = false, emptyNote = true, titles = emptyList(), texts = texts, tagOf = { "" }, unlistedNote = "no air dates",
        )
        assertEquals("no air dates", (undated.items.single() as TvNativeListItem.Empty).text)
    }

    @Test
    fun `row keys stay the same when a version moves to another site`() {
        val before = rows(TvSubscribeVersionChoices(current = null, matched = listOf(version("dmhy:a").copy(label = "A")), below = emptyList()))
        val after = rows(TvSubscribeVersionChoices(current = null, matched = listOf(version("mikan:a").copy(label = "A")), below = emptyList()))
        assertEquals(before.keys(), after.keys())
    }

    /**
     * 本机那份跟「已排除」里的一行是同一条时, 那一行挪进它那一类那一节 (见 tvSubscribeWithLocalCopies): 标签后面跟着排除原因;
     * 现在订的那一行被排除了照旧只写它的标签
     */
    @Test
    fun `an excluded row moved up shows its reason after the tag`() {
        val moved = version("k", excludedBy = MediaExclusionReason.ExcludedAlliance)
        val shown = rows(TvSubscribeVersionChoices(current = null, matched = listOf(moved), below = emptyList()), tagOf = { "this copy" })
        assertEquals("this copy · alliance", shown.choice("v-BT-Group k").tag)
        val current = version("c", excludedBy = MediaExclusionReason.ExcludedAlliance)
        val subscribed = rows(TvSubscribeVersionChoices(current = current, matched = emptyList(), below = emptyList()), tagOf = { "subscribed" })
        assertEquals("subscribed", subscribed.choice("v-BT-Group c").tag)
    }

    // ---- 本机那一路 (整部的版本列表顶上第二行)

    @Test
    fun `the local route is a second top row that pins it while the list keeps it in place unmarked`() {
        val local = version("l")
        var picked: TvSubscribeVersion? = null
        val guard = TvSubscribePinGuard({ null }) { error("unexpected rejection") }
        val localLead = tvSubscribeLocalLead(local, "Downloaded", "local desc", emptyList(), guard) { picked = it }!!
        assertEquals(TV_SUBSCRIBE_VERSION_LOCAL_LEAD, localLead.key)
        assertEquals("Downloaded · Group l", localLead.label)
        assertFalse(localLead.highlighted, "正在用的不会是它, 不铺浅底")
        localLead.onClick()
        assertEquals(local, picked, "选了就是指定它")
        // 读模型没给 (本机没有下好的、正在用的就是它) 时不出这一行
        assertNull(tvSubscribeLocalLead(null, "Downloaded", "local desc", emptyList(), guard) {})

        val choices = TvSubscribeVersionChoices(current = null, matched = listOf(version("a"), local), below = emptyList(), local = local)
        val rows = rows(choices, leading = listOf(lead, localLead))
        // 顶上两行: 自动在前, 本机那一路第二
        assertEquals(listOf("Auto", "Downloaded · Group l"), rows.pinned.map { it.label })
        // 列表里同一路照常在原来的位置, 不另标
        assertEquals("", rows.choice("v-BT-Group l").tag)
        assertEquals(listOf("v-BT-Group a", "v-BT-Group l"), rows.items.filterIsInstance<TvNativeListItem.Choice>().map { it.key })
    }

    @Test
    fun `A99 a blocked local shortcut warns without applying a draft and preference exclusions remain pinnable`() {
        val blocked = version("wrong", excludedBy = MediaExclusionReason.FromSeriesSeason).copy(pinnable = false)
        val allowed = version("other", excludedBy = MediaExclusionReason.ExcludedAlliance)
        var warnings = 0
        val picked = mutableListOf<TvSubscribeVersion>()
        val guard = TvSubscribePinGuard({ if (it == "wrongSeason") false else null }) { warnings++ }
        fun click(item: TvSubscribeVersion) = tvSubscribeLocalLead(item, "Downloaded", "desc", emptyList(), guard) {
            picked += it
        }!!.onClick()

        click(blocked)
        // 通知里的「更改版本」列出本集可用的一行，整部清单判为其他季时同样不应提交。
        guard.pick(version("wrongSeason")) { picked += it }
        assertEquals(2, warnings)
        assertTrue(picked.isEmpty())
        click(allowed)
        assertEquals(listOf(allowed), picked)
        assertEquals(2, warnings)
    }

    @Test
    fun `the local route row stays when filtering by kind and is not counted in all`() {
        val local = version("l")
        val choices = TvSubscribeVersionChoices(current = null, matched = listOf(version("a")), below = emptyList(), local = local)
        assertEquals(listOf(version("a")), choices.all)
        assertEquals(local, choices.ofKind(SourceCategory.DRIVE).local)
    }

    // ---- 站上的作品名跟这部不一样 (同一个站上的续篇、别的季)

    @Test
    fun `the part of the site title beyond this work goes in front`() {
        assertEquals("续篇", tvSubscribeSiteNameExtra("魔法科高校的劣等生 续篇", listOf("魔法科高校的劣等生")))
        assertEquals("第三季", tvSubscribeSiteNameExtra("魔法科高校的劣等生：第三季", listOf("魔法科高校的劣等生")))
        // 几个名字里对得上的取剩下最短的
        assertEquals("第2季", tvSubscribeSiteNameExtra("Frieren 第2季", listOf("葬送的芙莉莲", "Frieren")))
    }

    @Test
    fun `the same site title or one differing only in punctuation and spaces writes nothing`() {
        assertNull(tvSubscribeSiteNameExtra("魔法科高校的劣等生", listOf("魔法科高校的劣等生")))
        assertNull(tvSubscribeSiteNameExtra("魔法科高校的 劣等生！", listOf("魔法科高校的劣等生")))
        assertNull(tvSubscribeSiteNameExtra("Mahouka", listOf("mahouka")))
        assertNull(tvSubscribeSiteNameExtra("魔法科高校的劣等生 续篇", emptyList()), "没有名字可比的不写")
    }

    @Test
    fun `a site title sharing no start with this work is written whole`() {
        assertEquals("魔法科高校的优等生", tvSubscribeSiteNameExtra("魔法科高校的优等生", listOf("魔法科高校的劣等生")))
    }

    @Test
    fun `an online chip of another season shows the extra part first`() {
        fun web(subject: String, channel: String, sort: String) = version("$subject-$channel", SourceCategory.WEB).copy(
            label = "giri · $channel", sourceId = "giri", sourceName = "giri", latestSort = sort,
            lineage = testLineage("giri", subject),
        )
        val same = web("魔法科高校的劣等生", "简中", "26")
        val sequel = web("魔法科高校的劣等生 续篇", "简中", "13")
        val rows = rows(
            TvSubscribeVersionChoices(current = null, matched = listOf(same, sequel), below = emptyList()),
            leading = emptyList(),
            titles = listOf("魔法科高校的劣等生"),
        )
        val chips = (rows.items.single() as TvNativeListItem.Chips).chips
        assertEquals(listOf("简中", "续篇 · 简中 · #13"), chips.map { it.label })
    }

    @Test
    fun `a folded online version of another season shows the extra part before its name`() {
        val sequel = version("seq", SourceCategory.WEB, below = true).copy(
            label = "giri · 简中", lineage = testLineage("giri", "魔法科高校的劣等生 续篇"),
        )
        val rows = rows(
            TvSubscribeVersionChoices(current = null, matched = emptyList(), below = listOf(sequel)),
            showBelow = true,
            titles = listOf("魔法科高校的劣等生"),
        )
        assertEquals("续篇 · giri · 简中", rows.items.filterIsInstance<TvNativeListItem.Choice>().first { it.key.startsWith("b-") }.label)
    }
}
