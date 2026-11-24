/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.search

import me.him188.ani.app.data.network.SeriesGraphTable
import me.him188.ani.app.domain.mediasource.search.TitleIdentity.Naming
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 同时播出的本篇 ([ParallelMainWorks]): 名字表按真实的行写, 标题按蜜柑与分享站的真实写法. 宿主单测不做繁简转换, 都用简体.
 */
class ParallelMainWorksTest {
    private val table = SeriesGraphTable.parse(
        listOf(
            "# bangumi-anime v1 max_id=734197 dump=dump-2026-11-24.210413Z.zip | 列: …",
            "630160\tダークサモナーとデキている\t黑暗召唤师在地下恋爱中\t2026-10-04\t12\tTV\t\t\t\t\t\tDark Summoner to Dekiteiru|I'm Dating a Dark Summoner!",
            "708612\tダークサモナーとデキている  ミニアニメ劇場\t黑暗召唤师在地下恋爱中 迷你动画剧场\t2026-10-04\t12\tWEB\t\t\t\t\t\t",
            // 本篇早已播完才出的新编集版: 时间不重叠
            "140001\tRe:ゼロから始める異世界生活\tRe：从零开始的异世界生活\t2016-04-04\t25\tTV\t\t\t\t\t\t",
            "9006\tRe:ゼロから始める異世界生活 新編集版\tRe：从零开始的异世界生活 新编集版\t2020-01-01\t13\tTV\t\t\t\t\t\t",
            // 前传续集链上的续作: 是季, 按季认
            "400602\t葬送のフリーレン\t葬送的芙莉莲\t2023-09-29\t28\tTV\t\t\t515759\t\t\t",
            "515759\t葬送のフリーレン 第2期\t葬送的芙莉莲 第二季\t2026-01-16\t10\tTV\t\t400602\t\t\t\t",
            // 接着本篇往下编号的 OVA (第 13 集): 集号不重叠
            "9100\tテスト作品\t测试作品名\t2026-01-05\t12\tTV\t\t\t\t\t\t",
            "9101\tテスト作品 OVA\t测试作品名 OVA\t2026-03-20\t1\tOVA\t\t\t\t13\t\t",
        ).joinToString("\n").encodeToByteArray(),
    )!!
    private val index = AnimeNameIndex.of(table)

    @Test
    fun `a spin-off airing with its main work names the main work`() {
        val names = ParallelMainWorks.namesOf(708612, table, index)
        assertEquals(
            listOf("ダークサモナーとデキている", "黑暗召唤师在地下恋爱中", "Dark Summoner to Dekiteiru", "I'm Dating a Dark Summoner!"),
            names,
        )
        // 本篇自己没有这种本篇
        assertEquals(emptyList(), ParallelMainWorks.namesOf(630160, table, index))
    }

    @Test
    fun `works that do not air together or continue the numbering are not parallel`() {
        assertEquals(emptyList(), ParallelMainWorks.namesOf(9006, table, index))
        assertEquals(emptyList(), ParallelMainWorks.namesOf(515759, table, index))
        assertEquals(emptyList(), ParallelMainWorks.namesOf(9101, table, index))
    }

    private val mainNames = listOf("ダークサモナーとデキている", "黑暗召唤师在地下恋爱中", "Dark Summoner to Dekiteiru", "I'm Dating a Dark Summoner!")
    private val miniNames = listOf("黑暗召唤师在地下恋爱中 迷你动画剧场", "ダークサモナーとデキている  ミニアニメ劇場")

    @Test
    fun `titles naming only the main work are the main work`() {
        assertTrue(
            ParallelMainWorks.claims(
                "[完全无修版] 与暗黑召唤师秘密恋爱中 - 08 [简／繁] (1080p H.264 AAC2.0+DDP2.0 PGSx2) {ダークサモナーとデキている | I'm Dating a Dark Summoner | 黑暗召唤师在地下恋爱中}",
                mainNames, miniNames,
            ),
        )
        assertTrue(
            ParallelMainWorks.claims(
                "[NEST] 黑暗召唤师在地下恋爱中 / ダークサモナーとデキている / I'm Dating a Dark Summoner! - 08 [HIDIVE WEB-DL 1080p AVC AAC][简繁日内封]",
                mainNames, miniNames,
            ),
        )
        assertTrue(ParallelMainWorks.claims("黑暗召唤师在地下恋爱中 (2026) 1080P 更新至5集", mainNames, miniNames))
    }

    @Test
    fun `titles naming the spin-off or marked as one are not the main work`() {
        assertFalse(ParallelMainWorks.claims("[字幕组] 黑暗召唤师在地下恋爱中 迷你动画剧场 - 01 [1080P]", mainNames, miniNames))
        // 多出来的那段
        assertFalse(ParallelMainWorks.claims("[字幕组] 黑暗召唤师在地下恋爱中 - 迷你动画剧场 01", mainNames, miniNames))
        // 换了写法的番外字样
        assertFalse(ParallelMainWorks.claims("[字幕组] 黑暗召唤师在地下恋爱中 迷你动画 01", mainNames, miniNames))
        assertFalse(ParallelMainWorks.claims("[Group] Dark Summoner to Dekiteiru Mini Anime - 01", mainNames, miniNames))
        // 别的作品类别
        assertFalse(ParallelMainWorks.claims("[字幕组] 黑暗召唤师在地下恋爱中 OVA [1080P]", mainNames, miniNames))
        // 没写本篇
        assertFalse(ParallelMainWorks.claims("[字幕组] 别的番 - 01", mainNames, miniNames))
        assertFalse(ParallelMainWorks.claims("[字幕组] 黑暗召唤师在地下恋爱中 - 01", emptyList(), miniNames))
    }

    @Test
    fun `cloud drive titles of the main work are other works`() {
        val request = MediaFetchRequest(
            subjectId = "708612",
            episodeId = "1",
            subjectNames = miniNames,
            episodeSort = EpisodeSort(1),
            episodeName = "",
        )
        val mini = TitleIdentity.of(request, table, index)
        assertEquals(Naming.OTHER, mini.namingOf("黑暗召唤师在地下恋爱中 (2026) 1080P 更新至5集"))
        assertEquals(Naming.OTHER, mini.namingOf("[NEST] I'm Dating a Dark Summoner - 08 [HIDIVE WEB-DL 1080p AVC AAC].mkv"))
        assertTrue(mini.rejectsTitle("黑暗召唤师在地下恋爱中 (2026) 1080P 更新至5集"))
        assertEquals(Naming.OWN, mini.namingOf("黑暗召唤师在地下恋爱中 迷你动画剧场 全12集"))
        assertEquals(Naming.NONE, mini.namingOf("黑暗召唤师在地下恋爱中 迷你动画 01.mp4"))
    }
}
