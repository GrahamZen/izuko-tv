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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/** 通知中心取文案的语言换了才重算 ([TvNoticeLanguage]): 头一次记下的不算, 同一种不重复算, 取不到的不动. */
@OptIn(ExperimentalCoroutinesApi::class)
class TvNoticeLanguageTest {
    @Test
    fun `switching the app language back and forth recomputes each time`() = runTest {
        var now: String? = "en"
        val language = TvNoticeLanguage { now }
        var changes = 0
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { language.changes.collect { changes++ } }
        // 通知中心接上时记下的
        language.check()
        assertEquals(0, changes, "the first language is not a change")
        // 界面重建了, 语言没换
        language.check()
        assertEquals(0, changes, "the same language again is not a change")
        // 设置里切回系统语言 (中文), 界面重建
        now = "zh-CN"
        language.check()
        assertEquals(1, changes)
        // 取不到时不动
        now = null
        language.check()
        assertEquals(1, changes)
        now = "en"
        language.check()
        assertEquals(2, changes)
        job.cancel()
    }

    @Test
    fun `a check before anyone listens still counts as the first language`() = runTest {
        var now = "en"
        val language = TvNoticeLanguage { now }
        language.check()
        var changes = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { language.changes.collect { changes++ } }
        assertEquals(0, changes)
        now = "zh-CN"
        language.check()
        assertEquals(1, changes)
    }
}
