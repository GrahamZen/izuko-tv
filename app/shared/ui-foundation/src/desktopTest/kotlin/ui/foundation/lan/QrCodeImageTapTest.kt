/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.lan

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 触屏上点码 ([QrCodeImage]): 网址用这台设备打开, 给了 onTap 做它而不打开网址; 遥控器上码只给手机扫, 不可点.
 */
class QrCodeImageTapTest {
    private val opened = mutableListOf<String>()
    private val uriHandler = object : UriHandler {
        override fun openUri(uri: String) {
            opened += uri
        }
    }

    @Test
    fun `a web code opens its address on touch`() = runAniComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalTvTouchInputEnabled provides true, LocalUriHandler provides uriHandler) {
                QrCodeImage(URL, Modifier.size(120.dp).testTag(TAG))
            }
        }
        onAllNodes(hasClickAction()).assertCountEquals(1)
        onNodeWithTag(TAG, useUnmergedTree = true).performClick()
        runOnIdle { assertEquals(listOf(URL), opened) }
    }

    @Test
    fun `onTap replaces opening the address`() = runAniComposeUiTest {
        var tapped = 0
        setContent {
            CompositionLocalProvider(LocalTvTouchInputEnabled provides true, LocalUriHandler provides uriHandler) {
                QrCodeImage(URL, Modifier.size(120.dp).testTag(TAG), openOnTap = false, onTap = { tapped++ })
            }
        }
        onNodeWithTag(TAG, useUnmergedTree = true).performClick()
        runOnIdle {
            assertEquals(1, tapped)
            assertEquals(emptyList(), opened)
        }
    }

    @Test
    fun `codes are not clickable with a remote`() = runAniComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalTvTouchInputEnabled provides false, LocalUriHandler provides uriHandler) {
                QrCodeImage(URL, Modifier.size(120.dp).testTag(TAG), onTap = {})
            }
        }
        onNodeWithTag(TAG, useUnmergedTree = true).assertExists()
        onAllNodes(hasClickAction()).assertCountEquals(0)
    }

    private companion object {
        const val URL = "http://192.168.1.2:41893/token/#settings/feedback"
        const val TAG = "qr"
    }
}
