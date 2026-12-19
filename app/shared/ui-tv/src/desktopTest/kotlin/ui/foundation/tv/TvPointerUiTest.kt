/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.subject.details.layout.TvPadSectionHeader
import kotlin.test.Test
import kotlin.test.assertTrue

/** 平板组件上给电脑版留的口子 ([TvPointerUi]) 接在该接的地方. */
class TvPointerUiTest {
    /** 标题行右端放一个字的假实现 */
    private object Pager : TvPointerUi {
        @Composable
        override fun RowHeaderActions(row: LazyListState) {
            Text(PAGER)
        }
    }

    @Test
    fun `section header of a row puts the row actions after its own buttons`() = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                CompositionLocalProvider(LocalTvPointerUi provides Pager) {
                    TvPadSectionHeader("Episodes", actionLabel = "All", row = rememberLazyListState())
                }
            }
        }
        val action = onNodeWithText("All").getBoundsInRoot()
        val pager = onNodeWithText(PAGER).getBoundsInRoot()
        assertTrue(pager.left >= action.right, "pager $pager should come after the header action $action")
    }

    @Test
    fun `section header without a row gets no row actions`() = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                CompositionLocalProvider(LocalTvPointerUi provides Pager) {
                    TvPadSectionHeader("Reviews")
                }
            }
        }
        onNodeWithText("Reviews").assertExists()
        onNodeWithText(PAGER).assertDoesNotExist()
    }

    private companion object {
        const val PAGER = "pager"
    }
}
