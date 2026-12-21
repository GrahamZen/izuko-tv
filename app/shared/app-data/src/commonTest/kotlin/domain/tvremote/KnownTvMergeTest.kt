/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlin.test.Test
import kotlin.test.assertEquals

class KnownTvMergeTest {
    private val oldRoot = "http://192.168.1.5:41894/abcd2345ef/"
    private val newRoot = "http://192.168.1.9:41894/abcd2345ef/"
    private val otherRoot = "http://192.168.1.7:41894/zzzz2345ef/"

    @Test
    fun `the old address of the same TV goes away once the new one reports its id`() {
        // 电视换了 IP, 找回之前手动扫了新地址: 新的一条在最前 (还没编号), 旧的一条带着编号
        val list = listOf(KnownTv(newRoot, "Living room"), KnownTv(oldRoot, "Living room", tvId = "tv1"), KnownTv(otherRoot, "Bedroom", tvId = "tv2"))
        assertEquals(
            listOf(KnownTv(newRoot, "Living room", tvId = "tv1"), KnownTv(otherRoot, "Bedroom", tvId = "tv2")),
            knownWithLearnedId(list, newRoot, "tv1"),
        )
    }

    @Test
    fun `learning an id keeps other TVs and leaves the list alone when the entry is gone`() {
        val list = listOf(KnownTv(oldRoot, tvId = "tv1"), KnownTv(otherRoot, tvId = "tv2"))
        assertEquals(list, knownWithLearnedId(list, oldRoot, "tv1"))
        // 问的时候那一条已经删了: 不能把同编号的另一条也删掉
        assertEquals(list, knownWithLearnedId(list, newRoot, "tv1"))
    }
}
