/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import me.him188.ani.app.domain.media.cache.MediaCacheKey
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * 手机控制台「全部删除」一部番 (审查第 38 条): 确认框打开时列着的那几份交给电视 ([remoteSubjectDeletionTargets]), 电视只删其中此刻还在的,
 * 确认框开着时新下好、新开始下的不删.
 */
class RemoteCacheSubjectDeletionTest {
    private val ep11 = MediaCacheKey("mikan.11", "100", "1011")
    private val ep12 = MediaCacheKey("mikan.12", "100", "1012")
    private val other = MediaCacheKey("mikan.7", "200", "2007")

    private fun targets(listed: List<MediaCacheKey>, live: List<MediaCacheKey>) =
        remoteSubjectDeletionTargets(100, listed.mapTo(HashSet()) { RemoteCacheIds.of(it) }, live) { it }

    @Test
    fun `whole subject deletion leaves the episodes that arrived while the dialog was open`() {
        // 确认框打开时只有第 11 集, 开着时自动下载又多了第 12 集
        assertEquals(listOf(ep11), targets(listed = listOf(ep11), live = listOf(ep11, ep12)))
    }

    @Test
    fun `listed copies that are gone are skipped and other shows are never touched`() {
        assertEquals(listOf(ep12), targets(listed = listOf(ep11, ep12, other), live = listOf(ep12, other)))
        assertEquals(emptyList(), targets(listed = emptyList(), live = listOf(ep11, ep12)))
    }

    /** 网页那一层 (渲染出来的页面脚本): 番名那一行的「全部删除」记着列着的那几份, 确认后连同它们一起交 */
    @Test
    fun `the delete all button hands over the copies it listed`() {
        val page = renderRemoteControlPage(initialTab = "cache", searchFormHtml = "", requestSectionHtml = "")
        assertContains(page, "' data-cids=\"' + esc(g.items.map(function (x) { return x.cid; }).join(',')) + '\"'")
        assertContains(page, "post('api/caches/delete-subject', { subject: all.getAttribute('data-cdelall'), ids: all.getAttribute('data-cids') })")
    }
}
