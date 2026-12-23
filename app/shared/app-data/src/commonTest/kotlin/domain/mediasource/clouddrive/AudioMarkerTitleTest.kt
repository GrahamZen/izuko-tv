/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.clouddrive

import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.parse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 网盘资源的标题去掉说音轨的标记 ([withoutAudioMarkers]) 再认字幕语言: 「英日双语」「国粤双语」「粤语」「DUAL」不算字幕;
 * 带简、繁、中的双语与「粤语字幕」照旧是字幕. 认不出字幕时照网盘的缺省 (简中).
 */
class AudioMarkerTitleTest {
    private fun shareMedia(siteTitle: String, folder: String, fileName: String): Media = DriveShareMatch(
        FoundShare("audio-share", "", siteTitle),
        DriveFile("a1", fileName = fileName, size = 1_000_000, isVideo = true, shareToken = "t"),
        listOf(folder),
        EpisodeSort(11),
    ).toShareMedia(DrivePlaceholders(TestDrive.protocol), "share-search", "Example Search", null)

    private fun languagesOf(media: Media): String = media.properties.subtitleLanguageIds.sorted().joinToString(",")

    private fun parsedLanguagesOf(text: String): String =
        RawTitleParser.getDefault().parse(text.withoutAudioMarkers(), null).subtitleLanguages.map { it.id }.sorted().joinToString(",")

    @Test
    fun `audio markers in a drive share title are not subtitle languages`() {
        val media = shareMedia(
            "#动漫名称：示例番 第二季 Example Show Season 2 (2026) [1080P] [英日双语] [内封多国字幕] [更至3集]",
            "示例番 第二季 Example Show Season 2 (2026)",
            "Example.Show.S02E11.1080p.NF.WEB-DL.DUAL.DDP5.1.H.264.mkv",
        )
        // 认不出字幕语言, 照网盘的缺省
        assertEquals("CHS", languagesOf(media))
        // 原标题照原文
        assertTrue("[英日双语]" in media.originalTitle)
        assertEquals("CHS", languagesOf(shareMedia("示例番 国粤双语 1080P", "示例番", "11.mp4")))
        assertEquals("CHS", languagesOf(shareMedia("示例番 [粤语] 1080P", "示例番 國語", "11.mp4")))
        assertEquals("CHS", languagesOf(shareMedia("示例番 [双音轨] 1080P", "示例番", "11.mp4")))
    }

    @Test
    fun `subtitle languages in a drive title are still read`() {
        assertEquals("CHS,JPN", languagesOf(shareMedia("示例番 [1080P][简日双语]", "示例番", "11.mp4")))
        assertEquals("CHT,JPN", languagesOf(shareMedia("示例番 [1080P][繁日双语]", "示例番", "11.mp4")))
        // 后面接着「字幕」的是字幕
        assertEquals("CHC", languagesOf(shareMedia("示例番 [1080P][粤语字幕]", "示例番", "11.mp4")))
        // 音轨标记旁边写着的字幕照认
        assertEquals("CHT", languagesOf(shareMedia("示例番 [1080P][英日双语][繁體中文]", "示例番", "11.mp4")))
    }

    @Test
    fun `own drive folders and file names drop audio markers the same way`() {
        assertEquals("", parsedLanguagesOf("动画 示例番 日英双语 Example.Show.S01E05.1080p.WEB-DL.DUAL.mkv"))
        assertEquals("", parsedLanguagesOf("动画 示例番 粵日雙語 05.mkv"))
        // 前面挨着汉字的不算标记: 「代理商粵語」照旧认出粤语
        assertEquals("CHC", parsedLanguagesOf("[代理商粵語] 示例番 05.mkv"))
    }

    @Test
    fun `BT titles keep reading bilingual audio as subtitle languages`() {
        // 有意保留: BT 标题不去掉音轨标记, 照默认的标题解析 (BT 标题里写双语的多半是字幕)
        val parsed = RawTitleParser.getDefault().parse("[示例组] 示例番 - 05 [1080P][英日双语]", null)
        assertEquals("ENG,JPN", parsed.subtitleLanguages.map { it.id }.sorted().joinToString(","))
    }
}
