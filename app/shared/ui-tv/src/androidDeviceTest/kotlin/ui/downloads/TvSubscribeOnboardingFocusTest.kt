/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.runBlocking
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.NewEpisodeNoticeTiming
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.SubscriptionBindings
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_subscribe_style_aired
import me.him188.ani.app.ui.lang.tv_subscribe_guide_defaults_auto
import me.him188.ani.app.ui.lang.tv_subscribe_guide_next
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_download
import me.him188.ani.app.ui.lang.tv_subscribe_guide_route_online
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.getString
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 订阅引导 ([TvSubscribeGuidePage]) 放在单独的弹窗窗口里: 一打开焦点落在选中的那张路线卡上 (窗口拿到焦点之前要的焦点不落空, 也不先落别处);
 * 「需要自动下载」卡按下进卡里的默认下载方式; 「下一步」换步后焦点还在主按钮上, 返回键退回第 1 步时落回选中的那张卡.
 */
class TvSubscribeOnboardingFocusTest {
    private val host = TvNativeTestHost()
    private val airedLabel = runBlocking { getString(Lang.settings_subscribe_style_aired) }
    private val onlineLabel = runBlocking { getString(Lang.tv_subscribe_guide_route_online) }
    private val downloadLabel = runBlocking { getString(Lang.tv_subscribe_guide_route_download) }
    private val autoLabel = runBlocking { getString(Lang.tv_subscribe_guide_defaults_auto) }
    private val nextLabel = runBlocking { getString(Lang.tv_subscribe_guide_next) }

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `opening the guide lands on the selected route card once the dialog window has focus`() {
        val frames = mutableListOf<String?>()
        var landed = false
        host.onMain {
            Choreographer.getInstance().postFrameCallback(object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    frames += focusedOnMain()
                    if (!landed) Choreographer.getInstance().postFrameCallback(this)
                }
            })
        }
        showGuide(SubscribeDefaults())
        host.waitUntil("一打开焦点在「$onlineLabel」卡上 (现在在 ${host.onMain { focusedOnMain() }})", timeoutMillis = 5000) {
            !host.activity.hasWindowFocus() && focusedOnMain()?.contains(onlineLabel) == true
        }
        // 再多记几帧: 落定以后不该再挪
        SystemClock.sleep(300)
        val seen = host.onMain {
            landed = true
            frames.toList()
        }
        val onCard: (String?) -> Boolean = { it?.contains(onlineLabel) == true }
        assertTrue(seen.filterNotNull().takeWhile { !onCard(it) }.isEmpty(), "落到卡上之前不先落别处: $seen")
        assertTrue(seen.dropWhile { !onCard(it) }.all(onCard), "落定以后不挪: $seen")
    }

    @Test
    fun `the basic subscription opens the guide on the airing alerts card`() {
        showGuide(SubscribeDefaults(), advanced = false)
        host.waitUntil("一打开焦点在「$airedLabel」卡上 (现在在 ${host.onMain { focusedOnMain() }})", timeoutMillis = 5000) {
            focusedOnMain()?.contains(airedLabel) == true
        }
    }

    @Test
    fun `moving down from the download card reaches its default download modes`() {
        showGuide(SubscribeDefaults(airing = DownloadMode.AUTO))
        host.waitUntil("一打开焦点在「$downloadLabel」卡上 (现在在 ${host.onMain { focusedOnMain() }})", timeoutMillis = 5000) {
            focusedOnMain()?.contains(downloadLabel) == true
        }
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        host.waitUntil("按下落在未完结作品那一行选中的「$autoLabel」(现在在 ${host.onMain { focusedOnMain() }})") {
            focusedOnMain()?.contains(autoLabel) == true
        }
        host.press(KeyEvent.KEYCODE_DPAD_UP)
        host.waitUntil("按上回到「$downloadLabel」卡 (现在在 ${host.onMain { focusedOnMain() }})") {
            focusedOnMain()?.contains(downloadLabel) == true
        }
    }

    @Test
    fun `next keeps focus on the primary button and back returns to the selected card`() {
        val steps = showGuide(SubscribeDefaults())
        host.waitUntil("一打开焦点在「$onlineLabel」卡上 (现在在 ${host.onMain { focusedOnMain() }})", timeoutMillis = 5000) {
            focusedOnMain()?.contains(onlineLabel) == true
        }
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("走到「$nextLabel」(现在在 ${host.onMain { focusedOnMain() }})") { focusedOnMain()?.contains(nextLabel) == true }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("到了第 2 步, 焦点还在「$nextLabel」(现在在 ${host.onMain { focusedOnMain() }})") {
            steps.last() == TvSubscribeGuideStep.ADD && focusedOnMain()?.contains(nextLabel) == true
        }
        host.press(KeyEvent.KEYCODE_BACK)
        host.waitUntil("退回第 1 步, 落回「$onlineLabel」卡 (现在在 ${host.onMain { focusedOnMain() }})") {
            steps.last() == TvSubscribeGuideStep.START && focusedOnMain()?.contains(onlineLabel) == true
        }
        assertEquals(listOf(TvSubscribeGuideStep.START, TvSubscribeGuideStep.ADD, TvSubscribeGuideStep.START), steps.distinctConsecutive())
    }

    @Test
    fun `moving up from the buttons lands on the card above them instead of the selected one`() {
        showGuide(SubscribeDefaults())
        host.waitUntil("一打开焦点在「$onlineLabel」卡上 (现在在 ${host.onMain { focusedOnMain() }})", timeoutMillis = 5000) {
            focusedOnMain()?.contains(onlineLabel) == true
        }
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("走到「$nextLabel」(现在在 ${host.onMain { focusedOnMain() }})") { focusedOnMain()?.contains(nextLabel) == true }
        host.press(KeyEvent.KEYCODE_DPAD_UP)
        host.waitUntil("离开底下那一排") { focusedOnMain()?.contains(nextLabel) == false }
        // 主按钮在最右边, 上面是「需要自动下载」那张卡 (或卡里的胶囊)
        val landed = host.onMain { focusedOnMain() }.orEmpty()
        assertTrue(onlineLabel !in landed && airedLabel !in landed, "按位置落, 不跳回选中的卡: $landed")
    }

    /** 在弹窗窗口里画引导页 (默认下载方式 [defaults], 订阅方式 [advanced]), 换步照按钮与返回键; 返回走过的每一步 (主线程上记) */
    private fun showGuide(defaults: SubscribeDefaults, advanced: Boolean = true): List<TvSubscribeGuideStep> {
        val settings = SubscriptionSettings(defaults = defaults, advanced = advanced)
        val steps = mutableListOf<TvSubscribeGuideStep>()
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    var step by remember { mutableStateOf(TvSubscribeGuideStep.START) }
                    var picked by remember { mutableStateOf(tvSubscribeGuideRouteOf(settings)) }
                    steps += step
                    val actions = object : TvGuideActions {
                        override fun route(route: TvSubscribeGuideRoute) {
                            picked = route
                        }

                        override fun defaultMode(finished: Boolean, mode: DownloadMode) {}
                        override fun noticeTiming(timing: NewEpisodeNoticeTiming) {}
                        override fun lateAction(action: LateAction) {}
                        override fun noDownloadNotice(notice: NoDownloadNotice) {}
                        override fun binding(type: UnifiedCollectionType, subscribe: Boolean, checked: Boolean) {}
                        override fun overlay(overlay: TvGuideOverlay) {}
                        override fun skip() {}
                        override fun previous() {
                            picked.previous(step)?.let { step = it }
                        }

                        override fun primary() {
                            picked.next(step)?.let { step = it }
                        }
                    }
                    Dialog(onDismissRequest = actions::previous, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                        val data = TvGuideData(settings, SubscriptionBindings(), TvSubscribeMediaPrefs(), local = false)
                        TvSubscribeGuidePage(data, step, picked, actions)
                    }
                }
            }
        }
        return steps
    }

    private fun List<TvSubscribeGuideStep>.distinctConsecutive(): List<TvSubscribeGuideStep> =
        fold(mutableListOf()) { acc, s -> acc.apply { if (lastOrNull() != s) add(s) } }

    /** 弹窗里焦点所在那个节点的字; 在主线程上调 */
    private fun focusedOnMain(): String? {
        for (window in WindowInspector.getGlobalWindowViews()) {
            val root = allViews(window).firstOrNull { it is ViewRootForTest } as ViewRootForTest? ?: continue
            val node = focusedNode(root.semanticsOwner.unmergedRootSemanticsNode) ?: continue
            return labelOf(node)
        }
        return null
    }

    private fun focusedNode(node: SemanticsNode): SemanticsNode? {
        if (node.config.getOrNull(SemanticsProperties.Focused) == true) return node
        for (child in node.children) focusedNode(child)?.let { return it }
        return null
    }

    private fun labelOf(node: SemanticsNode): String {
        val parts = ArrayList<String>()
        fun collect(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.forEach { parts += it.text }
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.let { parts += it }
            n.children.forEach(::collect)
        }
        collect(node)
        return parts.joinToString(" ")
    }

    private fun allViews(root: View): List<View> {
        val found = ArrayList<View>()
        fun walk(v: View) {
            found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return found
    }
}
