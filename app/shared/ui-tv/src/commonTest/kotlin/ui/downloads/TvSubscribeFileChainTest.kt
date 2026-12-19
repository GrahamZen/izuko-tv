/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.domain.media.download.DisplacedCopy
import me.him188.ani.app.domain.media.download.HandoverChoice
import me.him188.ani.app.domain.subscription.EpisodeFileChange
import me.him188.ani.datasources.api.EpisodeSort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 认集连环 (TvSubscribeFileChain.kt): 换下来的那一份下好的才问, 认给的那一集也有下好的一份时接着问, 问完整串一次交; 交完的提示照一开始那一集的那份在哪写.
 */
class TvSubscribeFileChainTest {
    private val media = testMedia("m1")

    private fun ep(id: Int, sort: Int) = EpisodeInfo(episodeId = id, type = null, name = "Episode $sort", sort = EpisodeSort(sort))
    private val ep3 = ep(103, 3)
    private val ep5 = ep(105, 5)
    private val ep7 = ep(107, 7)

    private class Reads(
        val displaced: Map<Pair<Int, String?>, DisplacedCopy?>,
        val choices: List<HandoverChoice> = emptyList(),
        val sizes: Map<Int, Long> = emptyMap(),
    ) : TvFileChainReads {
        val asked = mutableListOf<Pair<Int, String?>>()
        val chains = mutableListOf<Set<Int>>()
        val claims = mutableListOf<Set<String>>()
        val starts = mutableListOf<Pair<Int, String>>()
        override suspend fun displacedOf(episodeId: Int, incoming: String?, claimed: Set<String>): DisplacedCopy? {
            asked += episodeId to incoming
            claims += claimed
            return displaced[episodeId to incoming]
        }

        override suspend fun choicesOf(displaced: DisplacedCopy, chain: Set<Int>, claimed: Set<String>, startEpisodeId: Int, newFile: String): List<HandoverChoice> {
            chains += chain
            starts += startEpisodeId to newFile
            return choices
        }

        override suspend fun nameOf(displaced: DisplacedCopy): String? = when (displaced) {
            is DisplacedCopy.InTorrent -> displaced.path
            is DisplacedCopy.InLibrary -> displaced.path
            DisplacedCopy.CloudOnly -> null
        }

        override suspend fun sizeOf(episodeId: Int): Long? = sizes[episodeId]
    }

    @Test
    fun `nothing is asked when no finished copy is replaced`() = runTest {
        val step = tvFileChainStart(Reads(displaced = emptyMap()), media, episodeId = 101, sort = "1", newFile = "A/01v2.mkv")
        val submit = assertIs<TvFileChainStep.Submit>(step)
        assertEquals(emptyList(), submit.handovers)
        assertEquals(false, submit.deleteLast)
    }

    @Test
    fun `a replaced file is asked about with the episodes it can go to`() = runTest {
        val reads = Reads(
            displaced = mapOf((101 to "A/01v2.mkv") to DisplacedCopy.InTorrent("A/03.mkv")),
            choices = listOf(HandoverChoice(ep3, asksNext = false, blocked = false, namedLikeIt = true)),
        )
        val ask = assertIs<TvFileChainStep.Ask>(tvFileChainStart(reads, media, 101, "1", "A/01v2.mkv")).chain
        assertEquals("1", ask.asking.ofSort)
        assertEquals("A/03.mkv", ask.asking.name)
        assertEquals(listOf(setOf(101)), reads.chains)
        assertEquals(false, ask.firstInLibrary)
    }

    @Test
    fun `picking an episode with a finished copy asks about that copy next`() = runTest {
        val reads = Reads(
            displaced = mapOf(
                (101 to "A/01v2.mkv") to DisplacedCopy.InTorrent("A/03.mkv"),
                (103 to "A/03.mkv") to DisplacedCopy.InTorrent("A/05.mkv"),
            ),
        )
        val first = assertIs<TvFileChainStep.Ask>(tvFileChainStart(reads, media, 101, "1", "A/01v2.mkv")).chain
        val next = assertIs<TvFileChainStep.Ask>(tvFileChainPick(reads, first, HandoverChoice(ep3, asksNext = true, blocked = false, namedLikeIt = true))).chain
        assertEquals("03", next.asking.ofSort)
        assertEquals(listOf(ep3), next.handovers)
        assertEquals(setOf(101, 103), reads.chains.last())
        assertEquals(first, next.back)
    }

    /** 第一环按返回: 上一环为 null (回到文件列表, 文件列表与详情挑文件时没关), 这一串作废, 什么都没交 */
    @Test
    fun `going back from the first ring drops the chain without handing anything over`() = runTest {
        val reads = Reads(displaced = mapOf((101 to "A/01v2.mkv") to DisplacedCopy.InTorrent("A/03.mkv")))
        val first = assertIs<TvFileChainStep.Ask>(tvFileChainStart(reads, media, 101, "1", "A/01v2.mkv")).chain
        assertNull(first.back)
        assertEquals(emptyList(), first.handovers)
        assertEquals(listOf<Pair<Int, String?>>(101 to "A/01v2.mkv"), reads.asked)
    }

    @Test
    fun `picking an episode without a finished copy hands the whole chain over`() = runTest {
        val reads = Reads(displaced = mapOf((101 to "A/01v2.mkv") to DisplacedCopy.InTorrent("A/03.mkv")))
        val first = assertIs<TvFileChainStep.Ask>(tvFileChainStart(reads, media, 101, "1", "A/01v2.mkv")).chain
        val submit = assertIs<TvFileChainStep.Submit>(tvFileChainPick(reads, first, HandoverChoice(ep5, asksNext = false, blocked = false, namedLikeIt = false)))
        assertEquals(listOf(ep5), submit.handovers)
        assertEquals(false, submit.deleteLast)
        assertEquals("A/01v2.mkv", submit.newFile)
    }

    @Test
    fun `none of these deletes the last replaced file`() = runTest {
        val reads = Reads(displaced = mapOf((101 to "A/01v2.mkv") to DisplacedCopy.InTorrent("A/03.mkv")))
        val first = assertIs<TvFileChainStep.Ask>(tvFileChainStart(reads, media, 101, "1", "A/01v2.mkv")).chain
        val submit = assertIs<TvFileChainStep.Submit>(tvFileChainPick(reads, first, picked = null))
        assertEquals(emptyList(), submit.handovers)
        assertEquals(true, submit.deleteLast)
    }

    /** 片库那份搬进片库时没记路径: 认不出是哪个文件, 写本机那一份多大; 往下一环改取的文件不知道 */
    @Test
    fun `after a library copy the next ring asks without a file name`() = runTest {
        val reads = Reads(
            displaced = mapOf(
                (101 to "A/01v2.mkv") to DisplacedCopy.InLibrary(null),
                (107 to null) to DisplacedCopy.InTorrent("A/07.mkv"),
            ),
            sizes = mapOf(101 to 400L),
        )
        val first = assertIs<TvFileChainStep.Ask>(tvFileChainStart(reads, media, 101, "1", "A/01v2.mkv")).chain
        assertTrue(first.firstInLibrary)
        assertNull(first.asking.name)
        assertEquals(400L, first.asking.size)
        tvFileChainPick(reads, first, HandoverChoice(ep7, asksNext = true, blocked = false, namedLikeIt = false))
        assertEquals(107 to null, reads.asked.last())
    }

    /** 片库那份记了搬进片库时的路径: 照它写文件名, 不写大小 */
    @Test
    fun `a library copy with its recorded path is asked about by name`() = runTest {
        val reads = Reads(
            displaced = mapOf((101 to "A/01v2.mkv") to DisplacedCopy.InLibrary("A/03.mkv")),
            sizes = mapOf(101 to 400L),
        )
        val first = assertIs<TvFileChainStep.Ask>(tvFileChainStart(reads, media, 101, "1", "A/01v2.mkv")).chain
        assertEquals("A/03.mkv", first.asking.name)
        assertNull(first.asking.size)
    }

    @Test
    fun `the toast says which episodes got the replaced files and what was deleted`() {
        val submit = TvFileChainStep.Submit(media, 101, "1", "A/01v2.mkv", listOf(ep5, ep3), deleteLast = true, firstInLibrary = false)
        assertEquals(
            TvFileChainToast.Done(sort = "1", redownload = false, handedTo = listOf(EpisodeSort(3), EpisodeSort(5)), dropped = true),
            tvFileChainToastOf(EpisodeFileChange.CHANGED, submit),
        )
        val library = submit.copy(handovers = listOf(ep5), deleteLast = false, firstInLibrary = true)
        assertEquals(TvFileChainToast.Done("1", redownload = true, handedTo = listOf(EpisodeSort(5)), dropped = false), tvFileChainToastOf(EpisodeFileChange.CHANGED, library))
        assertEquals(TvFileChainToast.Done("1", redownload = false, handedTo = listOf(EpisodeSort(5)), dropped = false), tvFileChainToastOf(EpisodeFileChange.DELIVERED, library))
        assertEquals(TvFileChainToast.Problem(EpisodeFileChange.PLAYING), tvFileChainToastOf(EpisodeFileChange.PLAYING, submit))
    }

    @Test
    fun `episodes already in the chain are listed dimmed and cannot be picked`() {
        val ask = TvFileChainAsk(
            ofEpisode = 101, ofSort = "1", displaced = DisplacedCopy.InTorrent("A/03.mkv"), name = "A/03.mkv",
            choices = listOf(
                HandoverChoice(ep3, asksNext = true, blocked = false, namedLikeIt = true),
                HandoverChoice(ep5, asksNext = false, blocked = true, namedLikeIt = false),
            ),
        )
        val texts = chainTexts
        val items = tvFileChainItems(ask, inChain = listOf(ep(101, 1)), texts).drop(1)
        assertEquals(listOf("Ep 03 · Episode 3", "Ep 05 · Episode 5", "Ep 01 · Episode 1"), items.map { it.label })
        assertEquals(listOf("named · downloaded", "cloud", "in chain"), items.map { it.tag })
        assertEquals(listOf(false, true, true), items.map { it.dim })
        assertEquals(103, tvFileChainPicked(ask, items[0].key)?.episode?.episodeId)
        assertNull(tvFileChainPicked(ask, items[1].key))
        assertNull(tvFileChainPicked(ask, items[2].key))
    }

    private val chainTexts = TvFileChainTexts(
        label = { "Ep ${it.sort} · ${it.name}" }, named = "named", downloaded = "downloaded", cloud = "cloud", inChain = "in chain",
        sameFile = "same file", none = "none of these",
    )

    /** 用户定「不属于应该放第一个」: 行再多,「不属于任何一集」也是列表第一行, 选得到, 选了走删除那条路; 一打开焦点仍落第一集那一行 */
    @Test
    fun `none of these is the first row however many episodes there are and picking it deletes the file`() {
        val many = (2..30).map { HandoverChoice(ep(100 + it, it), asksNext = false, blocked = false, namedLikeIt = it == 6) }
        val ask = TvFileChainAsk(
            ofEpisode = 104, ofSort = "04", displaced = DisplacedCopy.InTorrent("A/06.mkv"), name = "A/06.mkv",
            choices = many.sortedByDescending { it.namedLikeIt },
        )
        val items = tvFileChainItems(ask, inChain = listOf(ep(101, 1), ep(102, 2), ep(103, 3), ep(104, 4)), chainTexts)
        assertEquals("none of these", items.first().label)
        assertEquals(TV_FILE_CHAIN_NONE, items.first().key)
        assertFalse(items.first().dim, "选得到")
        assertEquals(TvFileChainPick.None, tvFileChainPickOf(ask, items.first().key))
        // 一打开落文件名像的那一集, 不落「不属于任何一集」
        assertEquals("Ep 06 · Episode 6", items.first { it.key == tvFileChainLanding(items) }.label)
        assertEquals(106, (tvFileChainPickOf(ask, tvFileChainLanding(items)!!) as TvFileChainPick.Episode).choice.episode.episodeId)
        // 链里已有的仍然不理
        assertNull(tvFileChainPickOf(ask, items.last().key))
    }

    @Test
    fun `an ask with no episode to give lands on none of these`() {
        val ask = TvFileChainAsk(ofEpisode = 104, ofSort = "04", displaced = DisplacedCopy.InTorrent("A/06.mkv"), name = "A/06.mkv", choices = emptyList())
        val items = tvFileChainItems(ask, inChain = emptyList(), chainTexts)
        assertEquals(TV_FILE_CHAIN_NONE, tvFileChainLanding(items))
    }

    /** 两集互相选反: 第 01 集改成 [01], 问到第 03 集那份 (片库里的, 搬进片库时记下的路径就是 [01]) 时可以认回给第 01 集, 整串到此交出去 */
    @Test
    fun `a copy recognized as the picked file can go back to the first episode`() = runTest {
        val ep1 = ep(101, 1)
        val reads = Reads(
            displaced = mapOf(
                (101 to "A/01v2.mkv") to DisplacedCopy.InLibrary(null),
                (103 to null) to DisplacedCopy.InLibrary("A/01v2.mkv"),
            ),
            choices = listOf(HandoverChoice(ep1, asksNext = false, blocked = false, namedLikeIt = false, backToStart = true)),
        )
        val first = assertIs<TvFileChainStep.Ask>(tvFileChainStart(reads, media, 101, "1", "A/01v2.mkv")).chain
        val second = assertIs<TvFileChainStep.Ask>(tvFileChainPick(reads, first, HandoverChoice(ep3, asksNext = true, blocked = false, namedLikeIt = false))).chain
        assertEquals(listOf(101 to "A/01v2.mkv", 101 to "A/01v2.mkv"), reads.starts)
        val submit = assertIs<TvFileChainStep.Submit>(tvFileChainPick(reads, second, second.asking.choices.single()))
        assertEquals(listOf(ep3), submit.handovers)
        assertTrue(submit.lastToStart)
        assertEquals(false, submit.deleteLast)
        assertEquals(TvFileChainToast.Done("1", redownload = false, handedTo = listOf(EpisodeSort(3)), dropped = false), tvFileChainToastOf(EpisodeFileChange.DELIVERED, submit))
    }

    /** 一开始那一集挑的文件与往下认出去的种子目录里的文件算有主了, 往下问的时候带上 */
    @Test
    fun `files already given out in the chain are passed on as claimed`() = runTest {
        val reads = Reads(
            displaced = mapOf(
                (101 to "A/01v2.mkv") to DisplacedCopy.InTorrent("A/03.mkv"),
                (103 to "A/03.mkv") to DisplacedCopy.InTorrent("A/05.mkv"),
            ),
        )
        val first = assertIs<TvFileChainStep.Ask>(tvFileChainStart(reads, media, 101, "1", "A/01v2.mkv")).chain
        tvFileChainPick(reads, first, HandoverChoice(ep3, asksNext = true, blocked = false, namedLikeIt = false))
        assertEquals(setOf("A/01v2.mkv", "A/03.mkv"), reads.claims.last())
    }

    /** 认回给一开始那一集的那一项排最前, 标「就是所选文件」; 它在链里的那一行不再重复列 */
    @Test
    fun `the back to start choice comes first as the selected file`() {
        val ep1 = ep(101, 1)
        val ask = TvFileChainAsk(
            ofEpisode = 103, ofSort = "03", displaced = DisplacedCopy.InLibrary("A/01v2.mkv"), name = "A/01v2.mkv",
            choices = listOf(
                HandoverChoice(ep5, asksNext = false, blocked = false, namedLikeIt = false),
                HandoverChoice(ep1, asksNext = false, blocked = false, namedLikeIt = false, backToStart = true),
            ),
        )
        val items = tvFileChainItems(ask, inChain = listOf(ep1, ep3), chainTexts)
        assertEquals(listOf("none of these", "Ep 01 · Episode 1", "Ep 05 · Episode 5", "Ep 03 · Episode 3"), items.map { it.label })
        assertEquals(listOf("", "same file", "", "in chain"), items.map { it.tag })
        assertEquals(items[1].key, tvFileChainLanding(items), "一打开落「就是所选文件」那一项")
    }
}
