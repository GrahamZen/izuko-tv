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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.TestSubjectCollections
import me.him188.ani.app.platform.PhoneCardDetails
import me.him188.ani.app.platform.PhoneCardDetailsCallback
import me.him188.ani.app.ui.subject.SubjectStatusStrings
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.utils.platform.annotations.TestOnly
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 海报长按的预览: 条目信息有什么先填什么, 分集到了再填一次, 到此为止 */
@OptIn(TestOnly::class)
class CardPreviewDetailsTest {
    private val key = TvWallCardSystemMenu.newKey()
    private val seen = mutableListOf<PhoneCardDetails>()

    @AfterTest
    fun removeCard() = TvWallCardSystemMenu.remove(key)

    @Test
    fun `the summary is shown before the episodes arrive`() = runTest {
        val episodes = CompletableDeferred<Unit>()
        ask(
            flow {
                emit(subject("early").copy(episodes = emptyList()))
                episodes.await()
                emit(subject("complete"))
                emit(subject("changed later"))
            },
        )
        assertEquals(listOf("early"), seen.map { it.summary })
        episodes.complete(Unit)
        runCurrent()
        assertEquals(listOf("early", "complete"), seen.map { it.summary })
    }

    @Test
    fun `a subject that cannot be loaded leaves the preview as it is`() = runTest {
        ask(flow { error("not found") })
        assertEquals(emptyList(), seen)
    }

    private fun subject(summary: String): SubjectCollectionInfo = TestSubjectCollections[0].let {
        it.copy(subjectInfo = it.subjectInfo.copy(summary = summary, airDate = PackedDate.Invalid))
    }

    private fun TestScope.ask(subject: Flow<SubjectCollectionInfo>) {
        val preview = CardPreview(CardPreviewTarget.Subject(1), "Title", "", null)
        TvWallCardSystemMenu.put(key, TvWallCardSystemMenu.Entry(preview, { Rect(0f, 0f, 1f, 1f) }, 0f, mutableStateOf(true), null, { true }) {})
        TvWallCardSystemMenu.source(
            density = 1f,
            labels = { LABELS },
            scope = backgroundScope,
            subject = { subject },
            collectionType = { emptyFlow() },
            canRemove = { false },
            setCollectionType = { _, _ -> },
            play = { _, _ -> false },
            download = {},
            peopleSummary = { null },
        ).details(
            key,
            object : PhoneCardDetailsCallback {
                override fun onDetails(details: PhoneCardDetails) {
                    seen += details
                }
            },
        )
        runCurrent()
    }

    private companion object {
        val LABELS = TvWallCardSystemMenu.Labels(
            states = emptyList(),
            remove = "",
            removeConfirm = "",
            removeNote = "",
            ratingSummaryFormat = "",
            ratingCountFormat = "",
            status = SubjectStatusStrings("", "", "", "", "", "", "", "", "", "", "", "", "", ""),
            share = "",
            openInSafari = "",
            play = "",
            download = "",
            accessoryDropHint = "",
        )
    }
}
