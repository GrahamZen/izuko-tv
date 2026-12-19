/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.app.domain.media.continuation.DriveFolderLineage
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.mediasource.clouddrive.DriveFolderLocation
import me.him188.ani.app.domain.mediasource.clouddrive.DriveShareLocation
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 网盘版本的名字 ([driveNameOf]、[driveReleaseNameOf]): 写法同 BT 版本, 「发布名 分辨率 字幕语言」.
 * 资源标题是「分享在站点上的剧名 / 文件夹 / 文件名」.
 */
class DriveVersionNamesTest {
    private fun name(title: String, fallback: String = "", resolution: String = "1080P", languages: List<String> = listOf("CHS"), source: String? = "Example") =
        driveNameOf(title, fallback, resolution, languages, source)

    // region 发布名

    @Test
    fun `a leading bracket names the release before anything else`() {
        val site = "黑暗召唤师在地下恋爱中 (2026) 1080P 更新至5集"
        assertEquals("Kirara Fantasia", driveReleaseNameOf("$site / [Kirara Fantasia] 黑暗召唤师在地下恋爱中 / 05.mkv"))
        assertEquals("LoliHouse", driveReleaseNameOf("$site / 黑暗召唤师 / [LoliHouse] 黑暗召唤师在地下恋爱中 - 05 [WebRip 1080p HEVC-10bit AAC].mkv"))
        // 文件名末尾也有发布组、也写着平台片源: 方括号里的照旧优先
        assertEquals("Kirara Fantasia", driveReleaseNameOf("$site / [Kirara Fantasia] 番 / Show.S01E05.1080p.NF.WEB-DL.x264-ExampleGroup.mkv"))
        assertEquals("LoliHouse 1080P 简中", name("$site / 黑暗召唤师 / [LoliHouse] 黑暗召唤师在地下恋爱中 - 05 [WebRip 1080p].mkv", fallback = "黑暗召唤师"))
    }

    @Test
    fun `brackets holding only numbers months or a storage place are not releases`() {
        assertEquals("", driveReleaseNameOf("[05][1080P] 番.mkv"))
        assertEquals("", driveReleaseNameOf("【10月新番】番 / 05.mkv"))
        assertEquals("", driveReleaseNameOf("[某某网盘]葬送的芙莉莲： / S01 / 01.mp4"))
        assertEquals("", driveReleaseNameOf("【某某網盤】番 / 01.mp4"))
        assertEquals("", driveReleaseNameOf("[某某云盘] 番 / 01.mp4"))
        assertEquals("", driveReleaseNameOf("[某某雲端硬碟] 番 / 01.mp4"))
    }

    @Test
    fun `a bracket followed by a colon is a field label not a release`() {
        val labelled = "【标题】：孤独摇滚！ (2022) 1080P 全集 中字内嵌字幕 / 孤独摇滚！ (2022) 1080P / Bocchi.the.Rock!.S01E01.2022.1080p.BluRay.x265.10bit.FLAC.2.0-ZeroTV.mkv"
        // 栏目名不算, 认文件名末尾的发布组
        assertEquals("ZeroTV", driveReleaseNameOf(labelled))
        // 文件名开头的方括号是发布名, 分享标题里的栏目名不挡它
        val bracketed = "【标题】：孤独摇滚！(2022) 1080P 日语中字 全12集 / 2022孤独摇滚！ ぼっち・ざ・ろっく! / [Nekomoe kissaten][Bocchi the Rock!][01][1080p][CHS].mp4"
        assertEquals("Nekomoe kissaten", driveReleaseNameOf(bracketed))
    }

    @Test
    fun `the group after the last hyphen of a file name is the release`() {
        val title = "#剧集 #动漫名称：异兽魔都 第二季 (2026)【更至07集】4K/SDR/高码. / Season 2 / 异兽魔都.2026.S02E11.2160p.CR.WEBRip.HEVC.10bit.AAC.SRTx2-ExampleSub.mkv"
        assertEquals("ExampleSub", driveReleaseNameOf(title))
        assertEquals("ExampleSub 4K 简中", name(title, resolution = "4K"))
        assertEquals("SampleWeb", driveReleaseNameOf("番 / Show.S01E03.1080p.WEB-DL.AAC2.0.H.264-SampleWeb.mkv"))
    }

    @Test
    fun `codec tags episode ranges and WEB-DL are not groups`() {
        // 「WEB-DL」的「-DL」后面还有「.」, 不是末尾的发布组; 写着平台与片源
        assertEquals("NF WEB-DL", driveReleaseNameOf("番 / Show.S02E11.1080p.NF.WEB-DL.DUAL.DDP5.1.H.264.mkv"))
        // 连字符两边隔着空格的是集号范围, 不是发布组
        assertEquals("", driveReleaseNameOf("番 / Show S01E01 - E09.mkv"))
        assertEquals("", driveReleaseNameOf("番 / Show - 05.mkv"))
        // 编码、位深、集号不是发布组
        assertEquals("", driveReleaseNameOf("番 / Show.05.HEVC-10bit.mkv"))
        assertEquals("", driveReleaseNameOf("番 / Show.S01E01-E09.mkv"))
        assertEquals("", driveReleaseNameOf("番 / 第05集-高清.mp4"))
    }

    @Test
    fun `without a group the platform and source name the release`() {
        assertEquals("CR WEBRip", driveReleaseNameOf("番 / Show.S01E05.1080p.CR.WEBRip.x264.mkv"))
        assertEquals("B-Global WEB-DL", driveReleaseNameOf("番 / Show.S01E05.1080p.B-Global.WEB-DL.mkv"))
        assertEquals("BluRay", driveReleaseNameOf("番 / Show.S01E05.1080p.BluRay.x265.mkv"))
        // 文件名没写, 文件夹写了
        assertEquals("AMZN WEB-DL", driveReleaseNameOf("番 / Show.S01.1080p.AMZN.WEB-DL / 05.mkv"))
        // 中文名里的英文词不算平台片源
        assertEquals("", driveReleaseNameOf("番 / SmartWebber 05.mkv"))
    }

    // endregion

    // region 分辨率与字幕语言

    @Test
    fun `languages without Chinese subtitles are not written`() {
        val title = "#动漫名称：异兽魔都 第二季 ドロヘドロ Season 2 (2026) [1080P] [英日双语] [内封多国字幕] / 异兽魔都 第二季 Dorohedoro Season 2 (2026) / Dorohedoro.S02E11.1080p.NF.WEB-DL.DUAL.DDP5.1.H.264.mkv"
        // 只认出日语、英语: 多半是配音或番名里的字, 不写
        assertEquals("NF WEB-DL 1080P", name(title, languages = listOf("JPN", "ENG")))
        // 有中文的照写, 次序同 BT
        assertEquals("NF WEB-DL 1080P 简中日语", name(title, languages = listOf("JPN", "CHS")))
        assertEquals("NF WEB-DL 1080P 简中繁中", name(title, languages = listOf("CHT", "CHS")))
    }

    @Test
    fun `nothing recognized gives the resolution and languages`() {
        assertEquals("1080P 简中", name("异兽魔都 第二季 / 动画 Y兽魔都 第二季 / 11.mp4"))
        // 有文件夹的名字时用它
        assertEquals("S1 1080P 简中", name("番 / S1 / 05.mkv", fallback = "S1"))
        // 文件夹的名字里已经写着分辨率, 不再写一遍
        assertEquals("孤独摇滚！ (2022) 1080P 简中", name("番 / 孤独摇滚！ (2022) 1080P / 01.mkv", fallback = "孤独摇滚！ (2022) 1080P"))
    }

    @Test
    fun `the source name leads only when there is no resolution either`() {
        assertEquals("Example 简中", name("番 / 11.mp4", resolution = ""))
        assertEquals("1080P", name("番 / 11.mp4", languages = emptyList()))
    }

    // endregion

    // region 版本名

    @Test
    fun `a share without a site title or folder is not named after its source`() {
        val media = driveMedia("异兽魔都 第二季 / 动画 Y兽魔都 第二季 / 11.mp4")
        val lineage = DriveShareLineage("share-search", "example", DriveShareLocation("s", "", "", "root", emptyList()))
        assertEquals("1080P 简中", versionNameOf(lineage, media, "Example Search"))
    }

    @Test
    fun `drive versions fall back to the folder or the site title`() {
        val media = driveMedia("站点上的剧名 / 01.mp4")
        val share = DriveShareLineage("share-search", "example", DriveShareLocation("s", "", "站点上的剧名", "f", listOf("Season 1")))
        assertEquals("Season 1 1080P 简中", versionNameOf(share, media, "Example Search"))
        val root = DriveShareLineage("share-search", "example", DriveShareLocation("s", "", "站点上的剧名", "root", emptyList()))
        assertEquals("站点上的剧名 1080P 简中", versionNameOf(root, media, "Example Search"))
        val folder = DriveFolderLineage("my-drive", "example", DriveFolderLocation("f", listOf("动画", "番", "S2")))
        assertEquals("S2 1080P 简中", versionNameOf(folder, driveMedia("S2 / 01.mp4"), "Example Drive"))
    }

    // endregion

    private fun driveMedia(title: String, resolution: String = "1080P", languages: List<String> = listOf("CHS")): Media = createTestDefaultMedia(
        mediaId = "drive.$title",
        mediaSourceId = "share-search",
        originalUrl = "https://example.com/s",
        download = ResourceLocation.HttpStreamingFile("https://example.com/s/f"),
        originalTitle = title,
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = "Example Search", resolution = resolution, subtitleLanguageIds = languages),
        episodeRange = EpisodeRange.single(EpisodeSort(11)),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.WEB,
    )
}
