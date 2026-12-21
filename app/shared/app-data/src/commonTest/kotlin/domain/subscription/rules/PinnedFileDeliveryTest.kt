/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.download.CopyFileState
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRequest
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.request
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 验收 A186 (O10b / E7): 你指定了种子里文件的那一集只照那个文件认到手没有 —— 本机有一份 (这一次请求的、你自己缓存的都算, 归属不动)
 * 取的正是那个文件、它下完了才交付; 取着别的文件的、那个文件没下完的、只看完成标记的都不算
 */
class PinnedFileDeliveryTest {
    private val file = "Show/Show - 02.mkv"
    private val generation = now - day
    private val picked = episodeRecord(state = EpisodeState.WANT, media = TestPick("n2", "dmhy", now, byUser = true))
        .withRequest(EpisodeRequest(id = now, pick = EpisodeMedia("n2", "dmhy", now, fileInTorrent = file)))

    private fun inputOf(download: SupervisedDownload, requested: Boolean = false) = input(
        subject = subject(episodes = mapOf(id(2) to picked)),
        downloads = listOf(download),
        requests = if (requested) listOf(request(media("n2"), generation = generation, cacheId = download.cacheId)) else emptyList(),
        media = listOf(media("n2")),
    )

    private fun RuleInput.delivered(): List<Int> = judge(this, now).filterIsInstance<Verdict.Delivered>().map { it.episodeId }

    @Test
    fun `A186 E7 a cache of your own holding the picked file delivers the episode`() {
        val input = inputOf(copy("mine", mediaId = "n2", owner = DownloadOwner.Other, finished = true, file = CopyFileState(file, downloaded = true)))
        assertEquals(listOf(id(2)), input.delivered())
        assertTrue(requestsOf(input, now).submit.none { it.episodeId == id(2) }, "本机已有那个文件, 不另下")
    }

    @Test
    fun `A186 E7 a cache of your own holding another file or not done with the picked one does not deliver`() {
        val copies = listOf(
            copy("mine", mediaId = "n2", owner = DownloadOwner.Other, finished = true, file = CopyFileState("Show/Show - 03.mkv", downloaded = true)),
            copy("mine", mediaId = "n2", owner = DownloadOwner.Other, finished = true, file = CopyFileState(file, downloaded = false)),
            copy("mine", mediaId = "n2", owner = DownloadOwner.Other, finished = true),
        )
        for (copy in copies) {
            val input = inputOf(copy)
            assertEquals(emptyList(), input.delivered(), "$copy")
            assertEquals(file, requestsOf(input, now).submit.single().request.fileInTorrent, "$copy")
        }
    }

    // 下载列表是几路异步汇总的: 这一回请求的那一份还带着原来那个文件的完成 (finished), 此刻取的已是还没下完的新文件
    @Test
    fun `A186 E7 the request copy finished on its old file does not deliver the picked one`() {
        val stale = copy("own", mediaId = "n2", finished = true, generation = generation, file = CopyFileState(file, downloaded = false))
        assertEquals(emptyList(), inputOf(stale, requested = true).delivered())
        val done = copy("own", mediaId = "n2", finished = true, generation = generation, file = CopyFileState(file, downloaded = true))
        assertEquals(listOf(id(2)), inputOf(done, requested = true).delivered(), "对照: 新文件下完了照交付")
    }
}
