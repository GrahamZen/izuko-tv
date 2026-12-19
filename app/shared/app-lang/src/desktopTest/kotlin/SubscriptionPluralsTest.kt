/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.lang

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 订阅里带数量的文案分单复数: 英文有单数、复数两种; 中文只有一种写法, 四份都有 (读出来的英文见 ui-foundation 的 PluralStringsOffMainTest).
 */
class SubscriptionPluralsTest {
    @Test
    fun `every subscription plural has an english singular and one chinese wording in each of the four files`() {
        val res = File("src/androidMain/res")
        val english = pluralsOf(File(res, "values/strings_izuko.xml"))
        assertEquals(true, english.isNotEmpty())
        for ((name, quantities) in english) assertEquals(setOf("one", "other"), quantities, name)
        for (folder in listOf("values-zh-rCN", "values-zh-rHK", "values-zh-rTW")) {
            val chinese = pluralsOf(File(res, "$folder/strings_izuko.xml"))
            assertEquals(english.keys, chinese.keys, folder)
            for ((name, quantities) in chinese) assertEquals(setOf("other"), quantities, "$folder $name")
        }
    }

    /** 一份文案里的 <plurals>: 名字 → 有哪几种数量 */
    private fun pluralsOf(file: File): Map<String, Set<String>> {
        val text = file.readText()
        return PLURALS.findAll(text).associate { match ->
            match.groupValues[1] to QUANTITY.findAll(match.groupValues[2]).map { it.groupValues[1] }.toSet()
        }
    }

    private companion object {
        val PLURALS = Regex("""<plurals name="([^"]+)">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL)
        val QUANTITY = Regex("""<item quantity="([a-z]+)">""")
    }
}
