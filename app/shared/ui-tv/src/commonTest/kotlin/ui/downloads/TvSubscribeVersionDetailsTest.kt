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

/** 版本详情认的是哪个版本 ([tvSubscribeVersionIndex]) */
class TvSubscribeVersionDetailsTest {
    private fun version(label: String) = testVersion(label, latestSort = "5")

    @Test
    fun `the details follow the version shown even when the list is sorted again`() {
        val shown = version("b").identity()
        // 列表来了一批新的, 重排了: 照版本认, 不照原来的下标
        assertEquals(1, tvSubscribeVersionIndex(listOf(version("a"), version("b"), version("c")), shown))
        assertEquals(2, tvSubscribeVersionIndex(listOf(version("c"), version("a"), version("b")), shown))
        // 重列时暂时没有它
        assertEquals(-1, tvSubscribeVersionIndex(listOf(version("a")), shown))
    }
}
