/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 手机从电视给的通知键里读是哪一版 */
class TvUpdateNoticeVersionTest {
    @Test
    fun `the version is read from the key of an update notice`() {
        assertEquals("1.1.0-alpha04", TvUpdateNotice.versionOf("${TvUpdateNotice.id}:1.1.0-alpha04:1798000000000"))
        assertNull(TvUpdateNotice.versionOf("${TvSubscribeNewEpisodeNotice.id}:1:2"))
    }

    @Test
    fun `the notice of a version stays the same one after the tv app restarts`() {
        val before = "${TvUpdateNotice.id}:1.1.0-alpha04:1798000000000"
        assertTrue(TvUpdateNotice.sameNotice(before, "${TvUpdateNotice.id}:1.1.0-alpha04:1798000900000"))
        assertFalse(TvUpdateNotice.sameNotice(before, "${TvUpdateNotice.id}:1.1.0-alpha05:1798000000000"))

        val episode = "${TvSubscribeNewEpisodeNotice.id}:1:2"
        assertTrue(TvUpdateNotice.sameNotice(episode, episode))
        assertFalse(TvUpdateNotice.sameNotice(episode, "${TvSubscribeNewEpisodeNotice.id}:1:3"))
    }
}
