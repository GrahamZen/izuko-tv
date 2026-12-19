/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.source

import android.widget.FrameLayout
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * 详情弹窗底下那一排按钮打开时的落点 ([TvDetailsBody] 的 landingKey): 给了且有那一格时落它 (订阅里一集的详情: 不落红色的「删除下载」、
 * 从子弹窗回来落回开它的那一颗), 没给时照旧落最右那颗.
 */
class TvDetailsBodyLandingTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `a landing key puts the first focus on that button`() {
        open(landingKey = "replace")
        assertEquals(REPLACE, focusedLabel())
    }

    @Test
    fun `without a landing key the first focus is the rightmost button`() {
        open(landingKey = null)
        assertEquals(DELETE, focusedLabel())
    }

    @Test
    fun `a landing key that is not there falls back to the rightmost button`() {
        open(landingKey = "gone")
        assertEquals(DELETE, focusedLabel())
    }

    private fun open(landingKey: String?) {
        host.launch()
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                MaterialTheme {
                    TvDetailsBody(
                        title = "item",
                        position = "1 / 1",
                        subtitle = "",
                        badges = emptyList(),
                        fields = emptyList(),
                        note = "",
                        buttons = listOf(
                            TvDetailsButton(PLAY, key = "play") {},
                            TvDetailsButton(REPLACE, key = "replace") {},
                            TvDetailsButton(DELETE, key = "toggle", danger = true) {},
                        ),
                        onNavigate = { _, _ -> },
                        landingKey = landingKey,
                    )
                }
            }
        }
        host.waitUntil("焦点落到按钮上") { focused() != null }
    }

    private fun focusedLabel(): String {
        Thread.sleep(300)
        host.instrumentation.waitForIdleSync()
        val node = assertNotNull(host.onMain { focused() }, "没有东西聚焦")
        return host.onMain {
            val texts = mutableListOf<String>()
            val pending = ArrayDeque(listOf(node))
            while (pending.isNotEmpty()) {
                val n = pending.removeFirst()
                n.config.getOrNull(SemanticsProperties.Text)?.forEach { texts += it.text }
                pending.addAll(n.children)
            }
            texts.joinToString("")
        }
    }

    private fun focused(): SemanticsNode? {
        val root = compose.getChildAt(0) as? RootForTest ?: return null
        val pending = ArrayDeque(listOf(root.semanticsOwner.unmergedRootSemanticsNode))
        while (pending.isNotEmpty()) {
            val node = pending.removeFirst()
            if (node.config.getOrNull(SemanticsProperties.Focused) == true) return node
            pending.addAll(node.children)
        }
        return null
    }

    private companion object {
        const val PLAY = "播放"
        const val REPLACE = "更换资源…"
        const val DELETE = "删除下载"
    }
}
