/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.datetime.TimeZone
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 资源列表上哪几条标「失效」([tvSubscribeVersionDead], R6.5): 下不成的那几条, 与别的站上同一个种子的 */
class TvSubscribeVersionDeadTest {
    private val hash = "0123456789abcdef0123456789abcdef01234567"

    @Test
    fun `a release that failed and the same torrent on another site are both dead`() {
        val episode = testEpisode(1, deadMediaIds = setOf("dmhy-1"), deadHashes = setOf(hash))
        assertTrue(tvSubscribeVersionDead(episode, testMedia("dmhy-1", hash = hash)))
        // 别的站上同一个种子 (磁力链接里大写的也认)
        assertTrue(tvSubscribeVersionDead(episode, testMedia("mikan-1", sourceId = "mikan", hash = hash.uppercase())))
        assertFalse(tvSubscribeVersionDead(episode, testMedia("mikan-2", sourceId = "mikan", hash = "f".repeat(40))))
        // 只记了资源的: 只认那一条
        val idsOnly = testEpisode(1, deadMediaIds = setOf("dmhy-1"))
        assertTrue(tvSubscribeVersionDead(idsOnly, testMedia("dmhy-1", hash = hash)))
        assertFalse(tvSubscribeVersionDead(idsOnly, testMedia("mikan-1", sourceId = "mikan", hash = hash)))
        // 没有这一集的状态、不是列出来的资源: 不标
        assertFalse(tvSubscribeVersionDead(null, testMedia("dmhy-1", hash = hash)))
        assertFalse(tvSubscribeVersionDead(episode, null))
    }

    @Test
    fun `the dead mark stays after the episode is cancelled or delivered`() {
        // 第 8 集 A 失效, 换上的那份又被取消 (跳过) 或已经下好 (交付): 这一集不在要下的里面, 列表照样标 A 失效
        for (stage in listOf(EpisodeStage.SKIPPED, EpisodeStage.DOWNLOADED)) {
            val state = testSubjectOf(mapOf(108 to testEpisode(0, sort = "08", stage = stage, wanted = false, deadMediaIds = setOf("a8"), deadHashes = setOf(hash))))
            val input = TvSubscribeHeroInput(testSubscribed(testSubscription(), state), emptyList(), 0, TimeZone.UTC)
            assertTrue(tvSubscribeVersionDead(input.stateOf(108), testMedia("a8", hash = hash)), "$stage")
            assertTrue(tvSubscribeVersionDead(input.stateOf(108), testMedia("b8", sourceId = "mikan", hash = hash)), "$stage")
        }
    }
}
