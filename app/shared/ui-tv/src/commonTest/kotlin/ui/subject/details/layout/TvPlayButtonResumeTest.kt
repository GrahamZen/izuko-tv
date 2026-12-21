/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import me.him188.ani.app.data.models.player.EpisodeHistory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvPlayButtonResumeTest {
    @Test
    fun `positions are written as minutes and seconds with hours when needed`() {
        assertEquals("05:25", renderResumePosition(325_000))
        assertEquals("00:07", renderResumePosition(7_900))
        assertEquals("1:02:03", renderResumePosition(3_723_000))
    }

    @Test
    fun `only an episode left part way counts as resumable`() {
        val half = EpisodeHistory(episodeId = 1, positionMillis = 325_000, durationMillis = 1_447_000)
        val resume = half.toResume()!!
        assertEquals(325_000, resume.positionMillis)
        assertEquals(325_000f / 1_447_000f, resume.progress)
        // 没有时长: 写时间, 不铺底色
        assertNull(half.copy(durationMillis = null).toResume()!!.progress)
        // 没开始、看完了 (离结尾 5 秒内)、删掉的 (墓碑) 都不算
        assertNull(half.copy(positionMillis = 0).toResume())
        assertNull(half.copy(positionMillis = 1_444_000).toResume())
        assertNull(half.copy(deletedAtMillis = 1).toResume())
    }
}
