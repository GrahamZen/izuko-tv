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
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/**
 * 勾选类弹窗 (原生列表框) 一打开焦点落哪: 下载管理 ([tvDownloadsLandingId]); 各项的 id 互不相撞.
 */
class TvSubscribePickLandingTest {
    @Test
    fun `the downloads dialog lands on the episode or the button it came back to`() {
        assertEquals(tvDownloadItemId(12), tvDownloadsLandingId(12, listOf(11, 12, 13)))
        assertNull(tvDownloadsLandingId(12, listOf(11, 13)), "那一集筛掉了: 落第一集")
        assertEquals(TV_DOWNLOADS_DELETE, tvDownloadsLandingId(TvDownloadsLanding.DELETE, emptyList()))
        assertEquals(TV_DOWNLOADS_DOWNLOAD, tvDownloadsLandingId(TvDownloadsLanding.DOWNLOAD, listOf(1)))
        assertEquals(TV_DOWNLOADS_VERSION, tvDownloadsLandingId(TvDownloadsLanding.VERSION, listOf(1)), "从版本列表回来落回版本那一颗")
        assertNull(tvDownloadsLandingId(null, listOf(1)), "一打开落第一集")
    }

    @Test
    fun `ids of items tabs and filters do not collide`() {
        val ids = listOf(
            tvDownloadItemId(1), tvDownloadFilterId(TvDownloadGroup.NONE), TV_DOWNLOADS_DELETE, TV_DOWNLOADS_DOWNLOAD,
            tvBatchPickItemId(1), tvBatchPickTabId(1), tvBatchPickTabId("all"),
        )
        assertEquals(ids.size, ids.toSet().size)
    }
}
