/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.data.models.subject.RatingCounts
import me.him188.ani.app.data.models.subject.RatingInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 作品简介那一行小字前面写的评分 */
class TvWorkIntroRatingTest {
    @Test
    fun `a rated work shows its score out of ten`() {
        assertEquals("8.7/10", tvWorkIntroRating(RatingInfo(rank = 120, total = 3456, count = RatingCounts.Zero, score = "8.7")))
    }

    @Test
    fun `a work nobody rated shows no score`() {
        assertNull(tvWorkIntroRating(RatingInfo.Empty))
        assertNull(tvWorkIntroRating(RatingInfo(rank = 0, total = 0, count = RatingCounts.Zero, score = "7.2")))
        assertNull(tvWorkIntroRating(RatingInfo(rank = 0, total = 12, count = RatingCounts.Zero, score = "0")))
    }
}
