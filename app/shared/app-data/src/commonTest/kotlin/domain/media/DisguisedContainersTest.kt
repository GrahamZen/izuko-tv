/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media

import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DisguisedContainersTest {
    private fun file(mediaId: String, name: String, features: MediaAvFeatures = MediaAvFeatures.NONE): Media {
        ProbedMediaAvFeatures.recordDriveFile(mediaId, name, features)
        return createTestDefaultMedia(
            mediaId = mediaId,
            mediaSourceId = "drive",
            originalUrl = "https://drive.invalid/folder/1",
            download = ResourceLocation.HttpStreamingFile("https://drive.invalid/$mediaId"),
            originalTitle = "Some pack SDR HDR DV / $name",
            publishedTime = 0L,
            properties = createTestMediaProperties(),
            episodeRange = EpisodeRange.single(EpisodeSort(1)),
            location = MediaSourceLocation.Online,
            kind = MediaSourceKind.WEB,
        )
    }

    @Test
    fun `other episodes of the same release in the same share are recognised too`() {
        val release = { episode: String -> "Some.Long.Show.S02E$episode.2026.2160p.WEB-DL.H.265.DV.DDP5.1.mp4" }
        for (id in listOf("share-a.1", "share-a.2", "share-b.2")) file("drive.$id", release(id.takeLast(1).padStart(2, '0')))
        file("drive.share-a.3", release("03").replace("2160p", "1080p"))

        assertFalse("drive.share-a.1" in DisguisedContainers)
        assertTrue(DisguisedContainers.mark("drive.share-a.1"))
        assertFalse(DisguisedContainers.mark("drive.share-a.1"))
        assertTrue("drive.share-a.2" in DisguisedContainers)
        assertFalse("drive.share-b.2" in DisguisedContainers)
        assertFalse("drive.share-a.3" in DisguisedContainers)
        // 别集自己被读到时照样算第一次认出来, 会重新解析一次
        assertTrue(DisguisedContainers.mark("drive.share-a.2"))
    }

    @Test
    fun `names without enough letters do not stand for a release`() {
        file("drive.short.1", "01.mp4")
        file("drive.short.2", "02.mp4")
        DisguisedContainers.mark("drive.short.1")
        assertTrue("drive.short.1" in DisguisedContainers)
        assertFalse("drive.short.2" in DisguisedContainers)
    }

    @Test
    fun `only dolby vision without a normal base layer is unplayable`() {
        val onlyDv = file("drive.dv.1", "Another.Long.Show.S01E01.2160p.WEB-DL.DV.H.265.mp4")
        val withBase = file("drive.dv.2", "Another.Long.Show.S01E01.2160p.WEB-DL.DV.HDR10.H.265.mp4")
        val plain = file("drive.dv.3", "Another.Long.Show.S01E01.1080p.WEB-DL.H.264.mp4")
        // 原文件真是 mp4 时苹果的播放器自己会换算颜色, 照常放
        assertFalse(onlyDv.isFileContainerUnplayableOnThisPlatform())

        for (media in listOf(onlyDv, withBase, plain)) DisguisedContainers.mark(media.mediaId)
        assertTrue(onlyDv.isFileContainerUnplayableOnThisPlatform())
        assertFalse(withBase.isFileContainerUnplayableOnThisPlatform())
        assertFalse(plain.isFileContainerUnplayableOnThisPlatform())
    }

    @Test
    fun `the profile read from the drive wins over the name`() {
        val noBase = file("drive.profile.1", "Third.Long.Show.S01E01.mp4", MediaAvFeatures(MediaDynamicRange.DolbyVision, dolbyVisionProfile = 5))
        val withBase = file("drive.profile.2", "Third.Long.Show.S01E01.DV.mp4", MediaAvFeatures(MediaDynamicRange.DolbyVision, dolbyVisionProfile = 8))
        assertTrue(MediaAvFeatures.isDolbyVisionOnly(noBase))
        assertFalse(MediaAvFeatures.isDolbyVisionOnly(withBase))
    }
}
