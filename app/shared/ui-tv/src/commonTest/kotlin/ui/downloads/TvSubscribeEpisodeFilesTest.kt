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
import me.him188.ani.app.domain.media.selection.TitleEpisodes
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListItem
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 单集资源列表 (更换资源…) 一行名字下面那一行 (标题里认出的集数) 与 BT 资源种子里的文件 (长按的「匹配的文件」「更换文件…」、
 * 对得上这一集的几个文件各列一行).
 */
class TvSubscribeEpisodeFilesTest {
    private val titleTexts = TvTitleEpisodeTexts(single = "Ep %1\$s", pack = "Batch · Ep %1\$s–%2\$s", wholeSeason = "Batch · unmarked", unknown = "unmarked")

    private fun file(path: String, matches: Boolean, sort: Int = 2) =
        TorrentVideoFile(path, size = 100, episodes = TitleEpisodes.Single(EpisodeSort(sort), null, false), matches = matches)

    @Test
    fun `the line under the name writes the episodes the title gives`() {
        assertEquals("Ep 02", tvTitleEpisodesText(TitleEpisodes.Single(EpisodeSort(2), null, false), titleTexts))
        assertEquals("Ep 14", tvTitleEpisodesText(TitleEpisodes.Single(EpisodeSort(14), null, true), titleTexts))
        assertEquals("Batch · Ep 01–12", tvTitleEpisodesText(TitleEpisodes.Pack(EpisodeSort(1), EpisodeSort(12), 12, hasSpecials = false), titleTexts))
        assertEquals("Batch · unmarked", tvTitleEpisodesText(TitleEpisodes.WholeSeason(2), titleTexts))
        assertEquals("unmarked", tvTitleEpisodesText(TitleEpisodes.Unknown, titleTexts))
        assertEquals("", tvTitleEpisodesText(TitleEpisodes.Specials(listOf(EpisodeSort("SP01"))), titleTexts), "只有特典的不写")
    }

    @Test
    fun `the matched file is the cached one or else the default one if it matches this episode`() {
        val a = file("S1/a.mkv", matches = true)
        val b = file("S1/b.mkv", matches = true)
        assertEquals(TvMatchedFile.Fetching, tvMatchedFileOf(TorrentFilesState.Fetching))
        assertEquals(TvMatchedFile.Unavailable, tvMatchedFileOf(TorrentFilesState.Unavailable))
        // 这一集缓存过: 照它取的那个
        assertEquals(TvMatchedFile.Found(b), tvMatchedFileOf(TorrentFilesState.Listed(listOf(a, b), defaultPath = "S1/b.mkv", cachedPath = "S1/b.mkv")))
        // 没缓存过: 建缓存会取的那个, 要对得上这一集
        assertEquals(TvMatchedFile.Found(a), tvMatchedFileOf(TorrentFilesState.Listed(listOf(a, b), defaultPath = "S1/a.mkv", cachedPath = null)))
        // 一个都对不上 (平常的挑法退到第一个视频): 没找到本集对应的文件
        val other = file("S1/c.mkv", matches = false)
        assertEquals(TvMatchedFile.NotFound, tvMatchedFileOf(TorrentFilesState.Listed(listOf(other), defaultPath = "S1/c.mkv", cachedPath = null)))
    }

    /** 同一条资源对得上这一集的不止一个文件: 已经知道文件列表的每个文件一行, 行键各不相同, 认版本时照展开前的认 */
    @Test
    fun `a release matching several files of this episode lists one row per file`() {
        val media = testMedia("m1")
        val version = testVersion("Group A", SourceCategory.BT, item = media)
        val plain = testVersion("Group B", SourceCategory.BT, item = testMedia("m2"))
        val a = file("A/02.mkv", matches = true)
        val b = file("B/14.mkv", matches = true, sort = 14)
        val c = file("C/03.mkv", matches = false)
        val known = mapOf("m1" to TorrentFilesState.Listed(listOf(a, b, c), defaultPath = "A/02.mkv", cachedPath = null))
        val rows = tvSubscribeVersionsWithFiles(listOf(version, plain), known)
        assertEquals(listOf(a, b, null), rows.map { it.file })
        val keys = tvSubscribeVersionRowKeys(rows, "v")
        assertEquals(keys.size, keys.toSet().size, "行键不撞")
        assertTrue(tvSubscribeIsVersion(rows[1], version))
        assertFalse(tvSubscribeIsVersion(rows[2], version))
        // 只对得上一个、不知道文件列表的: 照原样一行
        assertEquals(listOf(version), tvSubscribeVersionsWithFiles(listOf(version), mapOf("m1" to TorrentFilesState.Listed(listOf(a, c), "A/02.mkv", null))))
        assertEquals(listOf(version), tvSubscribeVersionsWithFiles(listOf(version), emptyMap()))
    }

    @Test
    fun `the rows under the name of each file come through the version list`() {
        val version = testVersion("Group A", SourceCategory.BT, item = testMedia("m1"))
        val known = mapOf(
            "m1" to TorrentFilesState.Listed(listOf(file("A/02.mkv", true), file("B/14.mkv", true, sort = 14)), defaultPath = "A/02.mkv", cachedPath = null),
        )
        val texts = TvSubscribeVersionListTexts(
            versions = TvSubscribeVersionTexts(
                listing = "", listingCached = "", listed = "", notAired = "", noVersions = "", current = "%1\$s", auto = "", autoDesc = "",
                moreBelow = "%1\$d", upTo = "%1\$s", size = "%1\$s", earlyDays = "", earlyHours = "", lateDays = "", lateHours = "",
                showExcluded = "%1\$d", hideExcluded = "%1\$d", unanswered = "", unansweredFirst = "",
            ),
            kindLabels = emptyMap(), belowTag = "", currentMissing = "", exclusion = { "" }, episode = "%1\$s",
        )
        val rows = tvSubscribeVersionListRows(
            TvSubscribeVersionChoices(current = null, matched = listOf(version), below = emptyList()), emptyList(),
            showBelow = false, showExcluded = false, listing = false, notAired = false, emptyNote = false, titles = emptyList(), texts = texts, tagOf = { "" },
            underOf = { v -> v.file?.let { tvTitleEpisodesText(it.episodes, titleTexts) }.orEmpty() },
            knownFiles = known,
        )
        assertEquals(listOf("Ep 02", "Ep 14"), rows.items.filterIsInstance<TvNativeListItem.Choice>().map { it.under })
        assertEquals(2, rows.listed.size, "详情里上下键也照每个文件一行换")
    }

    /**
     * 挑了种子里的文件: 本机这一集没有这条资源的一份时照它交 (再下一份); 取的就是它的也交 (改用本机那份); 取的是别的文件 (或不知道取的哪个) 时换文件
     * (换下来的那一份下好了就问它是哪一集, 见 TvSubscribeFileChainTest)
     */
    @Test
    fun `picking another file of a release already downloaded changes the file of the episode`() {
        assertEquals(TvEpisodeVersionPick.Request("A/02.mkv", onDevice = false), tvEpisodeVersionPickOf(false, "A/02.mkv", hasCopy = false, cached = null))
        assertEquals(TvEpisodeVersionPick.Request("A/02.mkv", onDevice = true), tvEpisodeVersionPickOf(false, "A/02.mkv", hasCopy = true, cached = "A/02.mkv"))
        assertEquals(TvEpisodeVersionPick.ChangeFile("B/02v2.mkv"), tvEpisodeVersionPickOf(false, "B/02v2.mkv", hasCopy = true, cached = "A/02.mkv"))
        assertEquals(
            TvEpisodeVersionPick.ChangeFile("B/02v2.mkv"), tvEpisodeVersionPickOf(false, "B/02v2.mkv", hasCopy = true, cached = null),
            "不知道本机那份取的哪个: 交给领域层换",
        )
    }

    private val fileTexts = TvEpisodeFileTexts(cached = "cached", matched = "matched", fallback = "default", alsoMatched = "also matches")

    @Test
    fun `A83 the fallback file is marked without reporting a match`() {
        val first = file("01.mkv", matches = false, sort = 1)
        val other = file("03.mkv", matches = false, sort = 3)
        val listed = TorrentFilesState.Listed(listOf(first, other), defaultPath = other.path, cachedPath = null)
        assertEquals(TvMatchedFile.NotFound, tvMatchedFileOf(listed))
        val items = tvEpisodeFileItems(listed, matched = null, fileTexts)
        assertEquals(listOf("", "default"), items.map { it.tag })
        assertEquals(listOf(false, true), items.map { it.highlighted })
    }

    @Test
    fun `A172 every matching file is marked with one default and the cached file takes priority`() {
        val a = file("A/02.mkv", matches = true)
        val b = file("B/02.mkv", matches = true)
        val c = file("C/03.mkv", matches = false, sort = 3)
        val listed = TorrentFilesState.Listed(listOf(a, b, c), defaultPath = b.path, cachedPath = null)
        val items = tvEpisodeFileItems(listed, matched = b.path, fileTexts)
        assertEquals(listOf("also matches", "matched", ""), items.map { it.tag })
        assertEquals(listOf(false, true, false), items.map { it.highlighted })

        val cached = tvEpisodeFileItems(listed.copy(cachedPath = b.path), matched = b.path, fileTexts)
        assertEquals(listOf("also matches", "cached", ""), cached.map { it.tag })
    }

    @Test
    fun `the file list marks the cached file and the matched one`() {
        val a = file("A/02.mkv", matches = true)
        val b = file("B/02v2.mkv", matches = true)
        val listed = TorrentFilesState.Listed(listOf(a, b), defaultPath = "A/02.mkv", cachedPath = "B/02v2.mkv")
        val items = tvEpisodeFileItems(listed, matched = "A/02.mkv", fileTexts)
        assertEquals(listOf("02.mkv", "02v2.mkv"), items.map { it.label }, "只写文件名, 文件夹不写")
        assertEquals(listOf("matched", "cached"), items.map { it.tag })
        assertEquals(listOf(true, false), items.map { it.highlighted })
    }

    /** 合集里的文件都在同一个长文件夹下: 只写最后一段才分得开; 最后一段同名 (不同文件夹) 的几个带上上一层文件夹 */
    @Test
    fun `file names show the last part of the path and the folder only when two names clash`() {
        val pack = "[SFSub] Show [01~06][1080p]"
        val names = tvTorrentFileNames(
            listOf("$pack/[SFSub] Show [03][CHT].mp4", "$pack/[SFSub] Show [03][CHS].mp4", "SP/Extra.mkv", "OVA/Extra.mkv", "Single.mkv"),
        )
        assertEquals("[SFSub] Show [03][CHT].mp4", names["$pack/[SFSub] Show [03][CHT].mp4"])
        assertEquals("[SFSub] Show [03][CHS].mp4", names["$pack/[SFSub] Show [03][CHS].mp4"])
        assertEquals("SP/Extra.mkv", names["SP/Extra.mkv"])
        assertEquals("OVA/Extra.mkv", names["OVA/Extra.mkv"])
        assertEquals("Single.mkv", names["Single.mkv"])
    }

    /** 「匹配的文件」那一栏同文件列表: 只写文件名 (一行放不下时截掉的就是文件名), 后面是大小 */
    @Test
    fun `the matched file field shows the file name with its size`() {
        val pack = "[SFSub] Show [01~06][1080p]"
        val matched = file("$pack/[SFSub] Show [05][CHS].mp4", true, sort = 5)
        val text = tvTorrentFileText(matched, listOf(matched.path, "$pack/[SFSub] Show [04][CHS].mp4"))
        assertEquals("[SFSub] Show [05][CHS].mp4 · ${matched.size.bytes}", text)
    }
}
