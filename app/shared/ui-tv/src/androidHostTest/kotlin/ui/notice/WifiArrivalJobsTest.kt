/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import me.him188.ani.app.ui.notice.WifiArrivalJobs.Watch
import me.him188.ani.app.ui.notice.WifiArrivalJobs.nextWatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WifiArrivalJobsTest {
    @Test
    fun `leaving and coming back are waited for in turn`() {
        assertEquals(Watch.ARRIVE, nextWatch(Watch.LEAVE, elapsedMillis = 60_000))
        assertEquals(Watch.LEAVE, nextWatch(Watch.ARRIVE, elapsedMillis = 60_000))
    }

    @Test
    fun `a job that runs as soon as it is scheduled does not schedule the other one`() {
        assertNull(nextWatch(Watch.ARRIVE, elapsedMillis = 200))
        assertNull(nextWatch(Watch.LEAVE, elapsedMillis = 0))
        // 系统时间往回调过
        assertEquals(Watch.ARRIVE, nextWatch(Watch.LEAVE, elapsedMillis = -5_000))
    }

    @Test
    fun `jobs are told apart by their id`() {
        assertEquals(Watch.ARRIVE, WifiArrivalJobs.watchOf(Watch.ARRIVE.jobId))
        assertEquals(Watch.LEAVE, WifiArrivalJobs.watchOf(Watch.LEAVE.jobId))
        assertNull(WifiArrivalJobs.watchOf(7101))
    }
}
