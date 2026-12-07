/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 控制台「反馈」网页上的文案都有译文 (没有的在英文与繁体界面上会显示简体). */
class RemoteFeedbackTextsTest {
    @Test
    fun `feedback texts are translated`() {
        val keys = REMOTE_I18N_TABLE.map { it.zh }.toSet()
        val texts = Regex("""(?<![\w.])T\('([^']+)'""").findAll(FEEDBACK_SCRIPT).map { it.groupValues[1] }.toSet()
        assertTrue(texts.size > 50)
        assertEquals(emptySet(), texts - keys)
    }
}
