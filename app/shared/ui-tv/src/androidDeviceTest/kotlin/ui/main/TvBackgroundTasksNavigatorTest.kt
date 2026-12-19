/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.Toaster
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 动作面板是导航外面的弹窗, 组合里没有导航器 (读 LocalNavigator 会抛): 面板顶上那一格的各个任务来源不读它, 换页的动作由面板传进来.
 * 不提供 LocalNavigator 组合 [rememberTvBackgroundTasks]: 组合得出来 (一个任务都没在跑时是空的), 不抛.
 */
class TvBackgroundTasksNavigatorTest {
    private val host = TvNativeTestHost()
    private var startedKoin = false

    @BeforeTest
    fun setUp() {
        // 任务来源经 GlobalKoin 找服务, 没起 Koin 时会抛: 起一个空的 (找不到服务 = 那种任务没有)
        if (GlobalContext.getOrNull() == null) {
            startKoin { }
            startedKoin = true
        }
        host.launch()
    }

    @AfterTest
    fun tearDown() {
        host.close()
        if (startedKoin) stopKoin()
    }

    @Test
    fun `the action panel tasks compose without a navigator`() {
        var tasks: List<TvBackgroundTask>? = null
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalToaster provides NoToasts) {
                    tasks = rememberTvBackgroundTasks(closePlayer = null, openSubscriptions = {})
                }
            }
        }
        host.waitUntil("组合出来") { tasks != null }
        assertEquals(emptyList(), tasks.orEmpty().map { it.key })
    }

    private object NoToasts : Toaster {
        override fun toast(text: String) = Unit
    }
}
