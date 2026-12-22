/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import kotlin.test.Test

class TouchPhoneNoticeTransitionTest {
    @Test
    fun deletedItemLivesOnlyUntilItsDetailLeaves() {
        val host = TvNativeTestHost()
        host.launch()
        try {
            val item = TvNoticeColumnItem(key = "a", title = "A", icon = Icons.Rounded.Star, iconLabel = "", atMillis = 1L)
            var rows by mutableStateOf(listOf(item))
            var attached by mutableStateOf(true)
            var committed = ""
            host.onMain {
                val view = ComposeView(host.activity)
                host.root.addView(view)
                view.setContent {
                    val present = attached
                    val data = rows
                    val shown = if (present) rememberTransitionNotice("a", data) else null
                    SideEffect { committed = "$present-${data.size}-${shown?.title}" }
                }
            }
            host.waitUntil("显示 A") { committed == "true-1-A" }
            host.onMain { rows = emptyList() }
            host.waitUntil("删除后保留退场画面") { committed == "true-0-A" }
            host.onMain { attached = false }
            host.waitUntil("详情已退场") { committed == "false-0-null" }
            host.onMain { attached = true }
            host.waitUntil("同一键重新进入时没有旧快照") { committed == "true-0-null" }
        } finally {
            host.close()
        }
    }
}
