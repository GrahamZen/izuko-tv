/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import kotlinx.coroutines.flow.first
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.app.domain.media.selector.testFramework.SimpleMediaSelectorTestSuite
import me.him188.ani.app.domain.media.selector.testFramework.runSimpleMediaSelectorTestSuite
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.topic.EpisodeRange
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 与本篇同时播出的番外 (迷你动画剧场): 只写着本篇的 BT 发布标题是本篇的, 不是番外的这一集 ([filter.BtTitleRules]).
 */
@OptIn(UnsafeOriginalMediaAccess::class)
class MediaSelectorBtParallelMainWorkTest {
    private val mainNames = listOf("ダークサモナーとデキている", "黑暗召唤师在地下恋爱中", "Dark Summoner to Dekiteiru", "I'm Dating a Dark Summoner!")

    private fun SimpleMediaSelectorTestSuite.initMiniTheater(parallel: List<String> = mainNames) {
        initSubject("黑暗召唤师在地下恋爱中 迷你动画剧场") {
            aliases("ダークサモナーとデキている  ミニアニメ劇場")
            seriesInfo = SubjectSeriesInfo.Fallback.copy(parallelMainWorkNames = parallel)
        }
        val context = preferenceApi.mediaSelectorContext.value
        // 不按完结番算: 完结番默认藏起单集的 BT
        preferenceApi.mediaSelectorContext.value = context.copy(
            subjectFinished = false,
            subjectInfo = context.subjectInfo?.copy(totalEpisodes = 12),
        )
    }

    private suspend fun SimpleMediaSelectorTestSuite.describe(media: DefaultMedia): String =
        selector.filteredCandidates.first().single { it.original === media }.let {
            when (it) {
                is MaybeExcludedMedia.Included -> "included"
                is MaybeExcludedMedia.Excluded -> "excluded ${it.exclusionReason::class.simpleName}"
            }
        }

    private fun SimpleMediaSelectorTestSuite.bt(title: String): DefaultMedia =
        mediaApi.addMedia(media(originalTitle = title, episodeRange = EpisodeRange.single(EpisodeSort(1))))

    @Test
    fun `releases of the main work are not episodes of the spin-off`() = runSimpleMediaSelectorTestSuite {
        initMiniTheater()
        val uncut = bt("[完全无修版] 与暗黑召唤师秘密恋爱中 - 01 [简／繁] (1080p H.264 AAC2.0+DDP2.0 SRTx2) {ダークサモナーとデキている | I'm Dating a Dark Summoner | 黑暗召唤师在地下恋爱中}")
        val nest = bt("[NEST] 黑暗召唤师在地下恋爱中 / ダークサモナーとデキている / I'm Dating a Dark Summoner! - 01 [HIDIVE WEB-DL 1080p AVC AAC][简繁日内封]")

        assertEquals("excluded SubjectNameMismatch", describe(uncut))
        assertEquals("excluded SubjectNameMismatch", describe(nest))
    }

    @Test
    fun `releases of the spin-off stay`() = runSimpleMediaSelectorTestSuite {
        initMiniTheater()
        val named = bt("[字幕组] 黑暗召唤师在地下恋爱中 迷你动画剧场 - 01 [1080P]")
        val marked = bt("[字幕组] 黑暗召唤师在地下恋爱中 迷你动画 01 [1080P]")

        assertEquals("included", describe(named))
        assertEquals("included", describe(marked))
    }

    @Test
    fun `without a parallel main work nothing changes`() = runSimpleMediaSelectorTestSuite {
        initMiniTheater(parallel = emptyList())
        val nest = bt("[NEST] 黑暗召唤师在地下恋爱中 / ダークサモナーとデキている / I'm Dating a Dark Summoner! - 01 [HIDIVE WEB-DL 1080p AVC AAC][简繁日内封]")

        assertEquals("included", describe(nest))
    }
}
