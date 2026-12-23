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
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

/** 从一集的详情打开的弹窗按返回回到那一集的详情 (焦点落回开它的那一颗); 在版本列表里定了以后, 从下载弹窗进来的回到下载弹窗. */
class TvSubscribeReturnFocusTest {
    @Test
    fun `back from replacing the release of an episode returns to its details`() {
        val versions = assertIs<TvSubscribeHeroDialog.EpisodeVersions>(tvSubscribeEpisodeReplace(108))
        assertEquals(108, versions.episodeId)
        // 回到详情时焦点落回「更换资源…」那一颗
        assertEquals(TvSubscribeHeroDialog.EpisodeDetails(108, landing = TV_EPISODE_DETAIL_REPLACE), versions.back)
    }

    @Test
    fun `replacing an episode from the downloads dialog returns to it with its filter and checks`() {
        // 下载管理里筛了「下载中」、勾了两集, 长按第 108 集进详情, 再「更换资源…」
        val state = TvDownloadsState().apply {
            filters = setOf(TvDownloadGroup.ACTIVE)
            selected = setOf(107, 108)
        }
        val downloads = TvSubscribeHeroDialog.Downloads(state)
        val versions = assertIs<TvSubscribeHeroDialog.EpisodeVersions>(tvSubscribeEpisodeReplace(108, back = downloads))
        // 挑好了: 回到同一个下载弹窗, 筛选与勾选照旧
        val after = assertIs<TvSubscribeHeroDialog.Downloads>(tvSubscribeAfterEpisodePick(versions.back))
        assertSame(downloads, after)
        assertSame(state, after.state)
        assertEquals(setOf(TvDownloadGroup.ACTIVE), after.state.filters)
        assertEquals(setOf(107, 108), after.state.selected)
    }

    @Test
    fun `replacing an episode from elsewhere closes the list after picking`() {
        // 订阅详情里长按一集进详情、「更换资源…」: 挑好了关掉
        assertNull(tvSubscribeAfterEpisodePick(assertIs<TvSubscribeHeroDialog.EpisodeVersions>(tvSubscribeEpisodeReplace(108)).back))
        // 通知里直接开的版本列表
        assertNull(tvSubscribeAfterEpisodePick(TvSubscribeHeroDialog.EpisodeVersions(108).back))
    }
}
