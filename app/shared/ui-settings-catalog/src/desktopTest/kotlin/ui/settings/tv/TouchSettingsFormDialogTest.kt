/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 触屏设置页的表单弹窗 ([TouchSettingsFormDialog]): 读出现在的值填进输入框, 格式不对时把原因写在弹窗里、不关;
 * 存成了才关. 密码框不回显, 留空原样交给表单 (表单据此保持原来的密码).
 */
class TouchSettingsFormDialogTest {
    @Test
    fun `an invalid form keeps the dialog open and a valid one saves and closes it`() = runAniComposeUiTest {
        var saved: Map<String, String>? = null
        var dismissed = false
        val form = TvSettingsForm(
            key = "test",
            page = TvFormPage.Network,
            fields = listOf(
                TvFormField.Text("url", tvText("Address"), url = true),
                TvFormField.Password("password", tvText("Password")),
            ),
            load = { TvFormData(mapOf("url" to "old-address"), secretsSet = setOf("password")) },
            save = { values ->
                if (values["url"] == "bad") {
                    tvFormError(tvText("Not a valid address"))
                } else {
                    saved = values
                    tvFormOk(null)
                }
            },
        )
        val item = TvSettingItem.Form(
            id = "x",
            keys = emptyList(),
            title = tvText("Proxy"),
            description = { null },
            value = { null },
            form = form,
            visible = { true },
        )
        setContent {
            ProvideCompositionLocalsForPreview {
                TouchSettingsFormDialog(item, description = "What to fill in", onDismissRequest = { dismissed = true })
            }
        }

        onNodeWithText("What to fill in").assertExists()
        onNodeWithText("old-address").assertExists()

        onNodeWithTag(touchSettingsFormFieldTag("url")).performTextReplacement("bad")
        onNodeWithTag(TOUCH_SETTINGS_FORM_SAVE_TAG).performClick()
        onNodeWithText("Not a valid address").assertExists()
        runOnIdle { assertFalse(dismissed) }

        onNodeWithTag(touchSettingsFormFieldTag("url")).performTextReplacement("good-address")
        onNodeWithTag(TOUCH_SETTINGS_FORM_SAVE_TAG).performClick()
        runOnIdle {
            assertTrue(dismissed)
            assertEquals("good-address", saved?.get("url"))
            assertEquals(null, saved?.get("password"))
        }
    }
}
