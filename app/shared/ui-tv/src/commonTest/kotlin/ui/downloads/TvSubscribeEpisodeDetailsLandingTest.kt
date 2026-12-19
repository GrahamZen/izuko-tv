/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.ui.subject.episode.tv.source.TvDetailsButton
import me.him188.ani.app.ui.subject.episode.tv.source.tvDetailsFallbackButtonKey
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 订阅详情里长按一集开的单集详情, 焦点落哪一颗 (用户 12-14 定): 打开时不落红色的「删除下载」, 落第一颗不是删除的;
 * 从它开的子弹窗 (更换资源、删除确认) 回来落回开它的那一颗.
 */
class TvSubscribeEpisodeDetailsLandingTest {
    private val play = TvDetailsButton("播放", key = TV_EPISODE_DETAIL_PLAY) {}
    private val replace = TvDetailsButton("更换资源…", key = TV_EPISODE_DETAIL_REPLACE) {}
    private val delete = TvDetailsButton("删除下载", key = TV_EPISODE_DETAIL_TOGGLE, danger = true) {}
    private val download = TvDetailsButton("下载", key = TV_EPISODE_DETAIL_TOGGLE) {}

    @Test
    fun `opening lands on the first button that is not a delete`() {
        assertEquals(TV_EPISODE_DETAIL_PLAY, tvEpisodeDetailsLanding(listOf(play, replace, delete), requested = null))
    }

    @Test
    fun `without play opening lands on the resource button`() {
        assertEquals(TV_EPISODE_DETAIL_REPLACE, tvEpisodeDetailsLanding(listOf(replace, delete), requested = null))
    }

    @Test
    fun `a download button is a normal first choice`() {
        assertEquals(TV_EPISODE_DETAIL_REPLACE, tvEpisodeDetailsLanding(listOf(replace, download), requested = null))
    }

    @Test
    fun `only a delete button is still landed on`() {
        assertEquals(TV_EPISODE_DETAIL_TOGGLE, tvEpisodeDetailsLanding(listOf(delete), requested = null))
    }

    @Test
    fun `returning from the resource list lands on the resource button`() {
        assertEquals(TV_EPISODE_DETAIL_REPLACE, tvEpisodeDetailsLanding(listOf(play, replace, delete), requested = TV_EPISODE_DETAIL_REPLACE))
    }

    @Test
    fun `returning from the delete confirm lands on the delete button`() {
        assertEquals(TV_EPISODE_DETAIL_TOGGLE, tvEpisodeDetailsLanding(listOf(play, replace, delete), requested = TV_EPISODE_DETAIL_TOGGLE))
    }

    @Test
    fun `a button gone after returning falls back to the first that is not a delete`() {
        assertEquals(TV_EPISODE_DETAIL_REPLACE, tvEpisodeDetailsLanding(listOf(replace, delete), requested = TV_EPISODE_DETAIL_PLAY))
    }

    @Test
    fun `A204 losing the download button does not focus delete`() {
        assertEquals(TV_EPISODE_DETAIL_REPLACE, tvDetailsFallbackButtonKey(listOf(play, replace, delete)))
        assertEquals(TV_EPISODE_DETAIL_TOGGLE, tvDetailsFallbackButtonKey(listOf(play, replace, download)))
    }

    @Test
    fun `A204 download cancel and delete share the last slot and a new copy beside delete has its own`() {
        val delete = TvEpisodeDownloadAction.DELETE
        val extras = listOf(TvEpisodeDownloadAction.DOWNLOAD, TvEpisodeDownloadAction.CANCEL)
        // 平常只有一颗: 同一格, 上下键换一集焦点留在这一格, 能接着按
        for (action in extras + delete) {
            assertEquals(TV_EPISODE_DETAIL_TOGGLE, tvEpisodeDownloadActionKey(action, listOf(TvEpisodeDownloadAction.REPLACE, action)))
        }
        // 旧份能删、又能另下一份或取消它: 最右那一格照旧是删除, 另下的那一颗自己一格 (下载换成取消下载时焦点留在上面)
        for (action in extras) {
            val actions = listOf(TvEpisodeDownloadAction.REPLACE, action, delete)
            assertEquals(
                listOf(TV_EPISODE_DETAIL_REPLACE, TV_EPISODE_DETAIL_NEW_COPY, TV_EPISODE_DETAIL_TOGGLE),
                actions.map { tvEpisodeDownloadActionKey(it, actions) },
            )
        }
    }

    @Test
    fun `no buttons gives no landing`() {
        assertEquals(null, tvEpisodeDetailsLanding(emptyList(), requested = null))
    }

    @Test
    fun `the resource list returns to the details on the resource button`() {
        val back = TvSubscribeHeroDialog.Downloads()
        val versions = tvSubscribeEpisodeReplace(7, back) as TvSubscribeHeroDialog.EpisodeVersions
        assertEquals(TvSubscribeHeroDialog.EpisodeDetails(7, back, landing = TV_EPISODE_DETAIL_REPLACE), versions.back)
    }

    @Test
    fun `the delete confirm returns to the details on the delete button`() {
        val back = TvSubscribeHeroDialog.Downloads()
        assertEquals(TvSubscribeHeroDialog.EpisodeDetails(7, back, landing = TV_EPISODE_DETAIL_TOGGLE), tvSubscribeDeleteReturn(7, back))
    }
}
