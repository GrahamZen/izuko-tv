/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 界面上并列的几项之间照界面语言写: 用文案 `list_separator` (中文「、」, 英文「, 」), 控制台用 `tr("、")`, 不直接写「、」. 测试代码不算.
 */
class ListSeparatorGuardTest {
    @Test
    fun `ui code joins items with the separator of the app language`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }
        val modules = File(root, "app/shared").listFiles { file -> file.isDirectory && file.name.startsWith("ui-") }.orEmpty()
        assertTrue(modules.any { it.name == "ui-foundation" }, "没找到仓库根目录: $root")
        val sourceSet = Regex("""[/\\]src[/\\][A-Za-z]*Main[/\\]""")
        val hardCoded = Regex("""joinToString\((separator = )?"[、；]"|\}, "[、；]"\)""")
        val offenders = modules.asSequence()
            .flatMap { module -> module.walkTopDown().onEnter { it.name != "build" } }
            .filter { it.isFile && it.extension == "kt" && sourceSet.containsMatchIn(it.path) }
            .filter { hardCoded.containsMatchIn(it.readText()) }
            .map { it.relativeTo(root).path }
            .toList()
        assertEquals(emptyList(), offenders)
    }
}
