/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createDirectories
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.readText
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class KeepingFileTest {
    private val root = SystemPaths.createTempDirectory("keeping-file-test")
    private val appDir = root.resolve("app")
    private val kept = appDir.resolve("address.txt")

    @AfterTest
    fun cleanUp() = root.deleteRecursively()

    @Test
    fun `the file comes back when its folder is erased too`() {
        appDir.createDirectories()
        kept.writeText("8790 token")
        val other = appDir.resolve("other.txt").apply { writeText("x") }
        keepingFile(kept) { appDir.deleteRecursively() }
        assertEquals("8790 token", kept.readText())
        assertFalse(other.exists())
    }

    @Test
    fun `nothing is created when there was no file`() {
        appDir.createDirectories()
        keepingFile(kept) { appDir.deleteRecursively() }
        assertFalse(appDir.exists())
    }
}
