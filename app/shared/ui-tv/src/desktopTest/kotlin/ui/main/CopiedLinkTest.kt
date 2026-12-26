/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.platform.CopiedLinkSource
import me.him188.ani.app.platform.CopiedTextCallback
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.toKtPath
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 剪贴板里别的应用复制的链接 ([newCopiedLink]) 与什么时候看 ([copiedLinkChecks]). */
class CopiedLinkTest {
    private class FakeSource(var stamp: String?, var text: String?) : CopiedLinkSource {
        var reads = 0
        override fun stamp() = stamp
        override fun readIfLink(callback: CopiedTextCallback) {
            reads++
            callback.onText(text)
        }
    }

    private val directory = Files.createTempDirectory("copied-link").toFile()
    private fun seen() = CopiedLinkSeen(directory.resolve("seen.txt").toKtPath().inSystem)

    @AfterTest
    fun cleanup() {
        directory.deleteRecursively()
    }

    @Test
    fun `one copy is offered once even after reopening the app`() = runTest {
        val source = FakeSource("1", "https://bgm.tv/subject/12")
        assertEquals(TouchPhoneDeepLink.Subject(12), source.newCopiedLink(seen()))
        assertNull(source.newCopiedLink(seen()))
        assertEquals(1, source.reads)

        source.stamp = "2"
        assertEquals(TouchPhoneDeepLink.Subject(12), source.newCopiedLink(seen()))
    }

    @Test
    fun `an empty clipboard or the own copy is not read`() = runTest {
        val source = FakeSource(null, "https://bgm.tv/subject/12")
        assertNull(source.newCopiedLink(seen()))
        assertEquals(0, source.reads)
    }

    @Test
    fun `text without a known link and a refused paste offer nothing`() = runTest {
        assertNull(FakeSource("1", "https://example.com/subject/12").newCopiedLink(seen()))
        val refused = FakeSource("2", null)
        assertNull(refused.newCopiedLink(seen()))
        assertNull(refused.newCopiedLink(seen()))
        assertEquals(1, refused.reads)
    }

    @Test
    fun `the clipboard is checked on returning and when the setting is turned on`() = runTest {
        val focused = MutableStateFlow(true)
        val enabled = MutableStateFlow(false)
        var checks = 0
        backgroundScope.launch { copiedLinkChecks(focused, enabled).collect { checks++ } }
        runCurrent()
        assertEquals(0, checks)
        enabled.value = true
        runCurrent()
        assertEquals(1, checks)
        focused.value = false
        runCurrent()
        focused.value = true
        runCurrent()
        assertEquals(2, checks)
    }
}
