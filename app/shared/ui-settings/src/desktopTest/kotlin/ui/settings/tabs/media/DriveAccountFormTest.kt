/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.KeyboardType
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

class DriveAccountFormTest {
    private val submitted = mutableListOf<List<String>>()
    private var accepted = false
    private var closed = 0

    private fun test(block: AniComposeUiTest.() -> Unit) = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                DriveAccountFormDialog(
                    title = "Add",
                    fields = listOf(
                        DriveAccountField("Name", "Optional", required = false),
                        DriveAccountField("Address", type = KeyboardType.Uri),
                        DriveAccountField("Password", type = KeyboardType.Password),
                    ),
                    confirmText = "OK",
                    onConfirm = {
                        submitted += it
                        accepted
                    },
                    onDismissRequest = { closed++ },
                )
            }
        }
        block()
    }

    private fun AniComposeUiTest.confirm() = onNodeWithTag(DriveAccountFormTestTags.CONFIRM)

    @Test
    fun `optional fields and the password may stay empty`() = test {
        confirm().assertIsNotEnabled()
        onNodeWithTag(DriveAccountFormTestTags.field(1)).performTextInput("http://nas")
        confirm().assertIsEnabled()
    }

    @Test
    fun `the form stays open until what was filled in is accepted`() = test {
        onNodeWithTag(DriveAccountFormTestTags.field(1)).performTextInput("http://nas")
        confirm().performClick()
        waitUntil { submitted.size == 1 }
        waitForIdle()
        runOnIdle {
            assertEquals(listOf("", "http://nas", ""), submitted.single())
            assertEquals(0, closed)
            accepted = true
        }
        confirm().assertIsEnabled().performClick()
        waitUntil { closed == 1 }
    }
}
