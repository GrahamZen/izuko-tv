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
import kotlin.test.assertNull

/**
 * 在剧集列表上那一行开的一串弹窗办成后整个关掉, 焦点回到办的那一集那一行 (12-14 上机: 一次落到「订阅版本」按钮、一次落回那一行, 统筹定一律回那一行).
 */
class TvSubscribeDialogReturnRowTest {
    @Test
    fun `closing the release list opened from an episode row returns to that episode`() {
        val details = TvSubscribeHeroDialog.EpisodeDetails(22)
        assertEquals(22, tvSubscribeDialogReturnEpisode(TvSubscribeHeroDialog.EpisodeVersions(22, back = details)))
        assertEquals(22, tvSubscribeDialogReturnEpisode(details))
    }

    @Test
    fun `switching episodes in the details returns to the episode that was handled`() {
        val details = TvSubscribeHeroDialog.EpisodeDetails(23)
        assertEquals(23, tvSubscribeDialogReturnEpisode(TvSubscribeHeroDialog.EpisodeVersions(23, back = details)))
    }

    @Test
    fun `closing an episode intro returns to that episode`() {
        assertEquals(5, tvSubscribeDialogReturnEpisode(TvSubscribeHeroDialog.EpisodeIntro(5)))
    }

    // 不该变的: 从按钮开的照平常回到那颗按钮

    @Test
    fun `dialogs opened from the buttons do not move the focus to a row`() {
        assertNull(tvSubscribeDialogReturnEpisode(TvSubscribeHeroDialog.Versions()))
        assertNull(tvSubscribeDialogReturnEpisode(TvSubscribeHeroDialog.Downloads()))
        val fromDownloads = TvSubscribeHeroDialog.EpisodeDetails(7, back = TvSubscribeHeroDialog.Downloads())
        assertNull(tvSubscribeDialogReturnEpisode(TvSubscribeHeroDialog.EpisodeVersions(7, back = fromDownloads)))
        assertNull(tvSubscribeDialogReturnEpisode(TvSubscribeHeroDialog.Prefs(back = TvSubscribeHeroDialog.Versions())))
        assertNull(tvSubscribeDialogReturnEpisode(null))
    }

    @Test
    fun `a release list opened from a notice does not move the focus to a row`() {
        assertNull(tvSubscribeDialogReturnEpisode(TvSubscribeHeroDialog.EpisodeVersions(9)))
        assertNull(tvSubscribeDialogReturnEpisode(TvSubscribeHeroDialog.EpisodeVersionChange(9)))
    }
}
