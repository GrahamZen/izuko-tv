/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.request
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 验收 A179 (用户定「按种子认」): 这一集本机有没有这条资源的一份照种子认, 别的站列出的同一个种子 (资源编号不同) 也算同一条;
 * 不同种子、认不出种子的照资源编号
 */
class SameTorrentCopyTest {
    private val generation = now - day
    private fun hash(n: Int) = n.toString().padStart(40, '0')

    // 本机那一份是一个站列的 d2; 要的是另一个站列的 k2, 跟 d2 同一个种子
    private val wanted = media("k2", sourceId = "mikan", hash = hash(1))

    private inline fun <reified T : Verdict> RuleInput.judged(): List<T> = judge(this, now).filterIsInstance<T>()

    @Test
    fun `A179 E7 a replacement is delivered by a finished copy of the same torrent listed by another site`() {
        val record = episodeRecord(state = EpisodeState.REPLACE, media = TestPick("k2", "mikan", now, byUser = true))
        fun input(copyHash: String?) = input(
            subject = subject(episodes = mapOf(id(2) to record)),
            downloads = listOf(copy("c-d2", mediaId = "d2", owner = DownloadOwner.Other, finished = true, torrentHash = copyHash)),
            media = listOf(wanted),
        )
        val same = input(hash(1))
        assertEquals(listOf(id(2)), same.judged<Verdict.Delivered>().map { it.episodeId })
        assertTrue(requestsOf(same, now).submit.none { it.episodeId == id(2) }, "本机已有这条资源下好的一份, 不另下")
        // 对照: 另一个种子、认不出种子的那一份不算, 照旧再下一份
        for (other in listOf(hash(2), null)) {
            val input = input(other)
            assertTrue(input.judged<Verdict.Delivered>().isEmpty())
            assertEquals("k2", requestsOf(input, now).submit.single().request.media.mediaId)
        }
    }

    @Test
    fun `A179 J6_4 the picked release is judged on its copy of the same torrent listed by another site`() {
        val picked = episodeRecord(state = EpisodeState.WANT, media = TestPick("k2", "mikan", now, byUser = true))
        val stalled = DownloadProblem.Stalled(now - 2 * hour, settingHours = 2)
        fun input(copyHash: String) = input(
            subject = subject(episodes = mapOf(id(2) to picked)),
            downloads = listOf(copy("c-d2", mediaId = "d2", generation = generation, problem = stalled, torrentHash = copyHash)),
            requests = listOf(request(wanted, generation = generation, cacheId = "c-d2")),
            media = listOf(wanted),
        )
        val same = input(hash(1))
        val verdict = same.judged<Verdict.Failed>().single()
        assertEquals("J6.4", verdict.row)
        assertEquals("k2", verdict.mediaId)
        assertEquals(true, verdict.remind)
        assertTrue(requestsOf(same, now).submit.isEmpty(), "那一份就是要的那一条, 不另交")
        // 对照: 另一个种子的那一份不是要的, 不判它 (7.1a)
        assertTrue(input(hash(2)).judged<Verdict.Failed>().isEmpty())
    }

    @Test
    fun `A179 J6_1 a copy of the same torrent found on the version is not left for a replacement of itself`() {
        val found = episodeRecord(found = FoundMedia("k2", meow.key, now))
        fun input(copyHash: String) = input(
            subject = subject(episodes = mapOf(id(2) to found)),
            downloads = listOf(copy("c-d2", mediaId = "d2", generation = generation, problem = DownloadProblem.NoTorrentInfo(now - hour), torrentHash = copyHash)),
            requests = listOf(request(wanted, generation = generation, cacheId = "c-d2")),
            media = listOf(wanted),
        )
        val same = input(hash(1))
        val verdict = same.judged<Verdict.Failed>().single()
        assertEquals("J6.1", verdict.row)
        assertEquals("k2", verdict.mediaId)
        assertEquals(hash(1), verdict.hash)
        assertTrue(requestsOf(same, now).submit.isEmpty(), "不交一条接替它自己的请求")
        // 对照: 另一个种子的那一份卡着, 照版本取的 k2 接替它
        val other = input(hash(2))
        assertTrue(other.judged<Verdict.Failed>().isEmpty())
        assertEquals(setOf("c-d2"), requestsOf(other, now).submit.single().request.handsOver)
    }

    // 记着正在换的那几集 ([RuleInput.replacing]) 在建输入时就照当前请求认; 那一份带着种子 (下载那边列出的都带) 时照样认得出
    @Test
    fun `A179 an episode being replaced is read while its copy carries its torrent`() {
        val memory = SubjectMemory(subscribedAtMillis = airOf(1), replacing = mapOf(id(2) to Replacing(now - hour, "d2", FailWhy.NO_INFO, key = meow.key, chosenAt = meow.pickedAtMillis)))
        val input = input(
            subject = subject(episodes = mapOf(id(2) to episodeRecord(found = FoundMedia("k2", meow.key, now)))),
            memory = memory,
            downloads = listOf(copy("c-d2", mediaId = "d2", generation = generation, problem = DownloadProblem.NoTorrentInfo(now - hour), torrentHash = hash(1))),
            media = listOf(wanted),
        )
        assertEquals(setOf(id(2)), input.replacing.keys)
    }
}
