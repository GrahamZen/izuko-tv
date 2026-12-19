/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 版本列表各行的键 ([tvSubscribeVersionRowKeys]): 照用户看到的版本认, 换来源、换代表的资源都还是同一行.
 */
class TvSubscribeVersionRowKeysTest {
    private fun version(key: String, label: String, mediaId: String) =
        testVersion(label, latestSort = "9", item = testMedia(mediaId)).copy(key = key)

    @Test
    fun `a version moving to another site keeps its row`() {
        // 先查完的站列出来的, 后来换成另一个站的同一个字幕组同一个版本
        val before = tvSubscribeVersionRowKeys(listOf(version("dmhy:a", "A 1080P", "dmhy-09")), "v")
        val after = tvSubscribeVersionRowKeys(listOf(version("mikan:a", "A 1080P", "mikan-10"), version("mikan:b", "B 1080P", "mikan-b")), "v")
        assertEquals(before.single(), after.first())
    }

    @Test
    fun `a version keeps its row when the release it stands for changes`() {
        val before = tvSubscribeVersionRowKeys(listOf(version("a", "A 1080P", "a-09")), "v")
        val after = tvSubscribeVersionRowKeys(listOf(version("a", "A 1080P", "a-10")), "v")
        assertEquals(before, after)
    }

    @Test
    fun `rows with the same name fall back to the version and then to the release`() {
        val keys = tvSubscribeVersionRowKeys(
            listOf(version("a", "A 1080P", "a-09"), version("a", "A 1080P", "a-09v2"), version("c", "A 1080P", "c-09"), version("b", "B 1080P", "b-09")),
            "v",
        )
        assertEquals(listOf("v-a-a-09", "v-a-a-09v2", "v-c", "v-BT-B 1080P"), keys)
    }

    @Test
    fun `the prefix keeps the folded rows apart from the listed ones`() {
        assertEquals(listOf("b-BT-A 1080P"), tvSubscribeVersionRowKeys(listOf(version("a", "A 1080P", "a-09")), "b"))
    }
}
