/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import me.him188.ani.app.platform.PhoneCardDropCallback
import me.him188.ani.app.platform.PhoneCardMenu
import me.him188.ani.app.platform.PhoneCardMenuCallback
import me.him188.ani.app.platform.PhoneCardMenuContent
import me.him188.ani.app.platform.PhoneCardMenuSource
import me.him188.ani.app.ui.subject.SubjectStatusStrings
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 订阅动态里一集的剧照 ([CardPreviewTarget.Episode]) 长按的菜单、拖出去的链接与拖到常驻条上 */
class EpisodeStillMenuTest {
    private val key = TvWallCardSystemMenu.newKey()
    private var clicks = 0
    private val played = mutableListOf<Pair<Int, Int>>()
    private val toasts = mutableListOf<String>()

    @AfterTest
    fun cleanUp() {
        TvWallCardSystemMenu.remove(key)
    }

    @Test
    fun `the still drags out as the episode link and only shows the image`() {
        put("https://img/original.jpg")
        val card = assertNotNull(source().cardOf(key))
        assertEquals("https://bgm.tv/ep/10", card.shareUrl)
        assertEquals("Show · Episode 3 https://bgm.tv/ep/10", card.shareText)
        assertEquals("https://img/original.jpg", card.originalImageUrl)
        assertTrue(card.imageOnly)
        assertTrue(card.playable)
        assertEquals("Play Show · Episode 3", card.accessoryDropHint)
    }

    @Test
    fun `the menu has play and the image actions`() {
        put("https://img/original.jpg")
        val menu = menu()
        assertEquals(listOf(PhoneCardMenu.PLAY), menu.actions.map { it.key })
        assertEquals(listOf(PhoneCardMenu.SHARE_IMAGE, PhoneCardMenu.SAVE_IMAGE, PhoneCardMenu.COPY_IMAGE), menu.image.map { it.key })
        assertTrue(menu.states.isEmpty())
    }

    @Test
    fun `without a still the menu shares the link instead`() {
        put(null)
        val menu = menu()
        assertEquals(listOf(PhoneCardMenu.PLAY, PhoneCardMenu.SHARE), menu.actions.map { it.key })
        assertTrue(menu.image.isEmpty())
    }

    @Test
    fun `play in the menu does the same as tapping the still`() {
        put("https://img/original.jpg")
        val source = source()
        source.onCardMenuAction(key, PhoneCardMenu.PLAY)
        assertEquals(1, clicks)
        source.onCardMenuAction(key, PhoneCardMenu.SAVE_IMAGE)
        assertEquals(1, clicks)
    }

    @Test
    fun `dropping it on the accessory plays that episode in the background`() {
        put("https://img/original.jpg")
        var result: Boolean? = null
        source().dropOnAccessory(key, object : PhoneCardDropCallback {
            override fun onResult(started: Boolean) {
                result = started
            }
        })
        assertEquals(true, result)
        assertEquals(listOf(1 to 10), played)
        assertEquals(0, clicks)
    }

    @Test
    fun `the result of an image action is told even when the card is gone`() {
        source().onCardMenuAction("gone", PhoneCardMenu.IMAGE_SAVED)
        source().onCardMenuAction("gone", PhoneCardMenu.IMAGE_DENIED)
        assertEquals(listOf("saved", "denied"), toasts)
    }

    private fun put(original: String?) {
        val preview = CardPreview(CardPreviewTarget.Episode(1, 10, original), "Show · Episode 3", "", original)
        TvWallCardSystemMenu.put(
            key,
            TvWallCardSystemMenu.Entry(preview, { Rect(0f, 0f, 160f, 90f) }, 6f, mutableStateOf(true), null, { true }) { clicks++ },
        )
    }

    private fun menu(): PhoneCardMenuContent {
        var result: PhoneCardMenuContent? = null
        source().menu(key, object : PhoneCardMenuCallback {
            override fun onMenu(content: PhoneCardMenuContent) {
                result = content
            }
        })
        return assertNotNull(result)
    }

    private fun source(): PhoneCardMenuSource = TvWallCardSystemMenu.source(
        density = 1f,
        labels = { LABELS },
        scope = CoroutineScope(Dispatchers.Unconfined),
        subject = { emptyFlow() },
        collectionType = { emptyFlow() },
        canRemove = { false },
        setCollectionType = { _, _ -> },
        play = { _, _ -> false },
        download = {},
        peopleSummary = { null },
        playEpisode = { subjectId, episodeId -> played.add(subjectId to episodeId) },
        toast = { toasts += it },
    )

    private companion object {
        val LABELS = TvWallCardSystemMenu.Labels(
            states = emptyList(),
            remove = "",
            removeConfirm = "",
            removeNote = "",
            ratingSummaryFormat = "",
            ratingCountFormat = "",
            status = SubjectStatusStrings("", "", "", "", "", "", "", "", "", "", "", "", "", ""),
            share = "share",
            openInSafari = "",
            play = "play",
            download = "",
            accessoryDropHint = "Play %1\$s",
            image = TvWallCardSystemMenu.Labels.ImageLabels("share image", "save", "copy", "saved", "denied", "failed"),
        )
    }
}
