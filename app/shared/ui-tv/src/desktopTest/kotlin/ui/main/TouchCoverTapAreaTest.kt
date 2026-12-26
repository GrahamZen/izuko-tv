/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.repository.subject.SubjectNsfw
import me.him188.ani.app.ui.foundation.IMAGE_VIEWER_TEST_TAG
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test

class TouchCoverTapAreaTest {
    private fun AniComposeUiTest.cover(url: String?, subjectId: Int?) {
        setContent {
            ProvideCompositionLocalsForPreview {
                Box(Modifier.size(200.dp)) { TouchCoverTapArea(url, subjectId, Modifier.size(200.dp)) }
            }
        }
        waitForIdle()
    }

    @Test
    fun `tapping the cover opens the viewer`() = runAniComposeUiTest {
        cover("https://example.com/cover.jpg", 1)
        onNodeWithTag(IMAGE_VIEWER_TEST_TAG).assertDoesNotExist()
        onNodeWithTag(TAG_TOUCH_COVER_TAP_AREA).performClick()
        waitForIdle()
        onNodeWithTag(IMAGE_VIEWER_TEST_TAG).assertIsDisplayed()
    }

    @Test
    fun `no image means nothing to tap`() = runAniComposeUiTest {
        cover("", 1)
        onNodeWithTag(TAG_TOUCH_COVER_TAP_AREA).assertDoesNotExist()
    }

    @Test
    fun `an obscured cover does not open the clear image`() = runAniComposeUiTest {
        // 处理方式没挂上设置时是默认的模糊
        SubjectNsfw.record(BLURRED_SUBJECT, true)
        cover("https://example.com/cover.jpg", BLURRED_SUBJECT)
        onNodeWithTag(TAG_TOUCH_COVER_TAP_AREA).assertDoesNotExist()
    }
}

private const val BLURRED_SUBJECT = 990_001
