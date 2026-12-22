/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.selector.SourceCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 原生选项框按 id 报回按了哪一颗, 宿主照 id 改设置: 版本偏好 ([tvSubscribePrefsPick]). 订阅弹窗的见 [TvSubscribeDialogPicksTest].
 */
class TvSubscribeOptionPicksTest {
    private val prefs = TvSubscribePrefs(TvSubscribeMediaPrefs(), maxActiveDownloads = 2, downloadWatched = false)

    @Test
    fun `kind picks add a kind at the end and dropping the last one means any kind`() {
        val drive = prefs.copy(media = TvSubscribeMediaPrefs(kinds = listOf(SourceCategory.DRIVE)))
        assertEquals(listOf(SourceCategory.DRIVE, SourceCategory.BT), tvSubscribePrefsPick(drive, "kind-BT")?.media?.kinds)
        assertEquals(null, tvSubscribePrefsPick(drive, "kind-DRIVE")?.media?.kinds, "都去掉了是不限")
        val two = prefs.copy(media = TvSubscribeMediaPrefs(kinds = listOf(SourceCategory.BT, SourceCategory.DRIVE)))
        assertEquals(listOf(SourceCategory.DRIVE), tvSubscribePrefsPick(two, "kind-BT")?.media?.kinds)
        // 不限时按一类就只要那一类
        assertEquals(listOf(SourceCategory.WEB), tvSubscribePrefsPick(prefs, "kind-WEB")?.media?.kinds)
    }

    @Test
    fun `subtitle picks add a language at the end and dropping the last one means any language`() {
        val chs = prefs.copy(media = TvSubscribeMediaPrefs(subtitles = listOf("CHS")))
        assertEquals(listOf("CHS", "JPN"), tvSubscribePrefsPick(chs, "subtitle-JPN")?.media?.subtitles)
        assertEquals(null, tvSubscribePrefsPick(chs, "subtitle-CHS")?.media?.subtitles, "都去掉了是不限")
        val two = prefs.copy(media = TvSubscribeMediaPrefs(subtitles = listOf("CHS", "CHT")))
        assertEquals(listOf("CHT"), tvSubscribePrefsPick(two, "subtitle-CHS")?.media?.subtitles)
        // 不限时按一种就只要那一种
        assertEquals(listOf("ENG"), tvSubscribePrefsPick(prefs, "subtitle-ENG")?.media?.subtitles)
    }

    @Test
    fun `subtitle languages read from the stored order and keep ids the dialog does not list`() {
        val stored = MediaPreference.Empty.copy(fallbackSubtitleLanguageIds = listOf("CHT", "CHS"))
        assertEquals(listOf("CHT", "CHS"), tvSubscribeMediaPrefsOf(stored, MediaSelectorSettings.Default).subtitles)
        assertNull(tvSubscribeMediaPrefsOf(stored.copy(fallbackSubtitleLanguageIds = emptyList()), MediaSelectorSettings.Default).subtitles, "空的是不限")
        assertNull(tvSubscribeMediaPrefsOf(stored.copy(fallbackSubtitleLanguageIds = null), MediaSelectorSettings.Default).subtitles)
        // 改的时候不认得的照留; 已经选着的再选上不挪位置
        assertEquals(listOf("R", "CHS", "JPN"), listOf("R", "CHS").withSubtitle("JPN", on = true))
        assertEquals(listOf("R", "CHS"), listOf("R", "CHS").withSubtitle("CHS", on = true))
        assertEquals(listOf("R"), listOf("R", "CHS").withSubtitle("CHS", on = false))
        assertNull(listOf("CHS").withSubtitle("CHS", on = false))
        assertEquals(listOf("CHS"), null.withSubtitle("CHS", on = true))
    }

    @Test
    fun `the single choice rows set what they say`() {
        assertEquals(2160, tvSubscribePrefsPick(prefs, "height-2160")?.media?.minHeight)
        assertEquals(0, tvSubscribePrefsPick(prefs, "height-0")?.media?.minHeight)
        // 分辨率在设置里自定义过的, 按一颗照这一行重写
        val custom = prefs.copy(media = TvSubscribeMediaPrefs(customResolutions = true))
        assertEquals(false, tvSubscribePrefsPick(custom, "height-1080")?.media?.customResolutions)
        assertEquals(4, tvSubscribePrefsPick(prefs, "active-4")?.maxActiveDownloads)
        // 看过的集也下载: 一颗勾, 按一下换过来
        assertEquals(true, tvSubscribePrefsPick(prefs, "download-watched")?.downloadWatched)
        assertEquals(false, tvSubscribePrefsPick(prefs.copy(downloadWatched = true), "download-watched")?.downloadWatched)
        assertNull(tvSubscribePrefsPick(prefs, "keywords"), "照存的写的那一行不能选")
    }
}
