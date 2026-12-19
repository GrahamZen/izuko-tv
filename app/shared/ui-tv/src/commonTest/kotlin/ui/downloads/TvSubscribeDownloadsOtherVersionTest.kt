/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.UTC9
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/**
 * 下载弹窗里一集标「其他版本」([TvDownloadItem.otherVersion]): 订阅下的那一份实际是哪一路下的 ([me.him188.ani.app.domain.subscription.schedule.EpisodeDownload.lineageKey])
 * 跟整部此刻的版本不一样时标. 整部换了版本以后, 接着下完、留着的那一份还是原来那一路.
 */
class TvSubscribeDownloadsOtherVersionTest {
    /** 2026-10-20 周二 20:15 (东京): 周一播的第 8 集那天过完了, 算播出 */
    private val now = Instant.parse("2026-10-20T11:15:00Z")

    private val groupA = testPicked("Group A", subject = "v1")
    private val groupB = testPicked("Group B", subject = "v2")

    /** 整部此刻用 Group B */
    private val subscription = testSubscription(auto = groupB)

    /** 8 月 31 日 (周一) 起每周一集、共 12 集; 分集 id = 100 + 集号 */
    private val info: SubjectCollectionInfo = createTestSubjectCollection(
        1,
        (1..12).map { n ->
            val date = LocalDate.fromEpochDays(LocalDate(2026, 8, 31).toEpochDays() + (n - 1) * 7)
            EpisodeCollectionInfo(
                EpisodeInfo(episodeId = 100 + n, type = EpisodeType.MainStory, airDate = PackedDate(date.year, date.month.ordinal + 1, date.day), sort = EpisodeSort(n)),
                UnifiedCollectionType.NOT_COLLECTED,
            )
        },
        UnifiedCollectionType.DOING,
    )

    /** 本机第 8 集那一份: 订阅下的 m8 (没下完), 或别处缓存的 x8 */
    private fun copy(mediaId: String = "m8") = TvSubscribeDownload(108, "c8", mediaId, completed = false, totalBytes = 1000, progress = 0.5f, speedBytes = 1)

    /** 第 8 集在下, 订阅下的那一份 m8 是从 [downloadLineage] 那一路下的; 这一集用的那一路照整部此刻的 (Group B) */
    private fun downloading(downloadLineage: String?): EpisodeStatus = testEpisode(
        108, sort = "08", stage = EpisodeStage.DOWNLOADING,
        download = testDownload("m8", progress = 0.5f, totalBytes = 1000, lineageKey = downloadLineage),
    )

    private fun otherVersion(episode: EpisodeStatus, local: TvSubscribeDownload = copy()): Boolean {
        val input = TvSubscribeHeroInput(testSubscribed(subscription, testSubjectOf(mapOf(108 to episode)), info), listOf(local), now.toEpochMilliseconds(), UTC9)
        return tvDownloadItems(input, testHeroTexts).first { it.episodeId == 108 }.otherVersion
    }

    @Test
    fun `a download kept from the version before the switch is marked as another version`() {
        // 整部从 Group A 换到 Group B, 第 8 集还在下 Group A 的那一条
        assertTrue(otherVersion(downloading(groupA.key)))
    }

    @Test
    fun `a download on the version in use is not marked`() {
        assertFalse(otherVersion(downloading(groupB.key)))
    }

    @Test
    fun `a download of unknown origin is not marked`() {
        // 另找来的、亲手挑的、说不准归属的: 不标
        assertFalse(otherVersion(downloading(null)))
        // 行上那份是别处缓存的 (不是订阅下的那份): 不知道是哪个版本, 不标
        assertFalse(otherVersion(downloading(groupA.key), local = copy("x8")))
    }
}
