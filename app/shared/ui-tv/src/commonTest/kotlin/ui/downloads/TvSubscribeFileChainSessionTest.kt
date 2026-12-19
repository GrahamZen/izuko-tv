/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.download.DisplacedCopy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 认集这一串的进行状态 (外部审查 12-14 #46 第二轮): 从详情「选择」时详情先关, 这一次照常问 (原来详情一关就把刚起的这一次作废了, 什么都不弹);
 * 选了另一行是新的一次, 上一次没交的询问与还在读的那一步作废.
 */
class TvSubscribeFileChainSessionTest {
    private val chain = TvFileChain(
        media = testMedia("m1"), episodeId = 101, sort = "1", newFile = "A/01v2.mkv", firstInLibrary = false,
        handovers = emptyList(), claimed = setOf("A/01v2.mkv"),
        asking = TvFileChainAsk(101, "1", DisplacedCopy.InTorrent("A/01.mkv"), "A/01.mkv", choices = emptyList()),
        back = null,
    )

    @Test
    fun `a pick reads its ring and shows it`() {
        val session = TvFileChainSession()
        val token = session.begin()
        assertTrue(session.isCurrent(token))
        session.asking = chain
        assertEquals(chain, session.asking)
    }

    /** 详情、文件列表关掉不作废: 没有别的地方会让这一次过期, 读回来照常弹 */
    @Test
    fun `closing the details does not drop the pick it started`() {
        val session = TvFileChainSession()
        val token = session.begin()
        // 详情关了: 什么都不调
        assertTrue(session.isCurrent(token), "从详情「选择」起的这一次照常问")
    }

    @Test
    fun `a new pick drops the unanswered ring and the one still reading`() {
        val session = TvFileChainSession()
        val first = session.begin()
        session.asking = chain
        val second = session.begin()
        assertNull(session.asking, "上一次没交的询问作废")
        assertFalse(session.isCurrent(first), "上一次还在读的那一步读回来不弹、不交")
        assertTrue(session.isCurrent(second))
    }

    @Test
    fun `asking the next ring keeps the same pick`() {
        val session = TvFileChainSession()
        val token = session.begin()
        assertEquals(token, session.current())
        assertTrue(session.isCurrent(session.current()))
    }
}
