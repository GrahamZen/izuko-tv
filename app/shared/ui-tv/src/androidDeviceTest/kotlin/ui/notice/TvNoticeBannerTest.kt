/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import android.graphics.RectF
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.LONG_PRESS_MIN_HOLD
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.animation.AniMotionScheme
import me.him188.ani.app.ui.foundation.animation.LocalAniMotionScheme
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.tv.TvAniUiBehavior
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 右上角的通知横幅 ([TvNoticeBubbleHost]): 出来时焦点在横幅上; 按确定做它的操作, 按返回、方向键关掉; 关掉时焦点还给页面上原来那一颗
 * (Compose 里套在几层焦点组里面的、原生视图的都是).
 */
class TvNoticeBannerTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView
    private lateinit var nativeItem: View
    private val pageFocus = FocusRequester()
    private val deepFocus = FocusRequester()
    private var actions = 0
    private var dismissals = 0
    private var longActions = 0
    private lateinit var banner: TvNoticeBubble

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            // 页面上一个原生视图 (原生的海报墙、选项框那类): 横幅关掉时焦点也要还给它
            nativeItem = View(host.activity).apply { isFocusable = true }
            host.root.addView(nativeItem, FrameLayout.LayoutParams(100, 100))
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(
                    LocalAniUiBehavior provides TvAniUiBehavior,
                    LocalAniMotionScheme provides AniMotionScheme.calculate(LocalDensity.current),
                    // 横幅第一行的走马灯读视觉效果档位
                    LocalThemeSettings provides ThemeSettings.Default,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Column {
                            Box(Modifier.size(100.dp).focusRequester(pageFocus).testTag(PAGE).focusable())
                            // 套在两层焦点组里面的一颗 (同详情页圆钮行里的一颗): 页面按区块补焦点落不回它
                            Column(Modifier.focusGroup()) {
                                Row(Modifier.focusGroup()) {
                                    Box(Modifier.size(60.dp).testTag(SIDE).focusable())
                                    Box(Modifier.size(60.dp).focusRequester(deepFocus).testTag(DEEP).focusable())
                                }
                            }
                        }
                        // 横幅区让开状态栏: 测试的窗口不给状态栏的 inset, 横幅会压在状态栏底下, 点上去的触摸被状态栏接走
                        Box(Modifier.fillMaxSize().padding(top = 120.dp)) { TvNoticeBubbleHost() }
                    }
                }
            }
        }
        host.waitUntil("页面先拿到焦点") { runCatching { pageFocus.requestFocus() }; focused() == PAGE }
    }

    @AfterTest
    fun tearDown() {
        host.onMain { if (::banner.isInitialized) TvNoticeBubbles.hide(banner) }
        host.close()
    }

    private fun show() = host.onMain {
        banner = TvNoticeBubble(
            icon = Icons.Outlined.Feedback,
            title = TITLE,
            hint = "Press OK to view",
            onAction = {
                actions++
                TvNoticeBubbles.hide(banner)
            },
            onLongAction = {
                longActions++
                TvNoticeBubbles.hide(banner)
            },
            onDismiss = {
                dismissals++
                TvNoticeBubbles.hide(banner)
            },
        )
        TvNoticeBubbles.show(banner)
    }

    @Test
    fun `an arrow key closes the banner`() {
        show()
        host.waitUntil("横幅出来, 焦点在它身上 (现在在 ${focused()})") { focused() == TV_NOTICE_BANNER_TAG }
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        host.waitUntil("方向键关掉横幅 (同返回)") { dismissals == 1 }
        assertEquals(0, host.onMain { actions })
        assertEquals(0, host.onMain { longActions })
    }

    @Test
    fun `the banner takes focus and ok does its action`() {
        show()
        host.waitUntil("横幅出来, 焦点在它身上 (现在在 ${focused()})") { focused() == TV_NOTICE_BANNER_TAG }
        // 刚出来那一下的确定不算 (见下一条), 过了那段再按
        SystemClock.sleep(TV_NOTICE_BANNER_CONFIRM_GUARD.inWholeMilliseconds)
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("按确定做它的操作") { actions == 1 }
        assertEquals(0, host.onMain { dismissals })
        assertEquals(0, host.onMain { longActions })
    }

    @Test
    fun `ok right after the banner appears does nothing`() {
        show()
        host.waitUntil("横幅出来") { focused() == TV_NOTICE_BANNER_TAG }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(0, host.onMain { actions }, "横幅刚出来那一下的确定多半是按给下面页面的, 不算")
        assertEquals(TV_NOTICE_BANNER_TAG, host.onMain { focused() }, "横幅还在")
        SystemClock.sleep(TV_NOTICE_BANNER_CONFIRM_GUARD.inWholeMilliseconds)
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("过了那段再按就算") { actions == 1 }
    }

    @Test
    fun `holding ok does the long action instead of the short one`() {
        show()
        host.waitUntil("横幅出来") { focused() == TV_NOTICE_BANNER_TAG }
        SystemClock.sleep(TV_NOTICE_BANNER_CONFIRM_GUARD.inWholeMilliseconds)
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER)
        SystemClock.sleep(LONG_PRESS_MIN_HOLD.inWholeMilliseconds + 100)
        for (repeat in 1..3) {
            host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = repeat)
            SystemClock.sleep(50)
        }
        host.waitUntil("按住到长按的门槛当场做长按的操作 (不等松手)") { longActions == 1 }
        host.keyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        SystemClock.sleep(200)
        assertEquals(0, host.onMain { actions }, "松手不再算短按")
    }

    @Test
    fun `closing the banner gives focus back to the item deep in the page that had it`() {
        host.waitUntil("页面里套在焦点组里的那一颗拿到焦点 (现在在 ${focused()})") { runCatching { deepFocus.requestFocus() }; focused() == DEEP }
        show()
        host.waitUntil("横幅出来, 焦点在它身上 (现在在 ${focused()})") { focused() == TV_NOTICE_BANNER_TAG }
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        host.waitUntil("横幅收起, 焦点回到原来那一颗 (现在在 ${focused()})") { dismissals == 1 && focused() == DEEP }
    }

    @Test
    fun `closing the banner with back gives focus back to a native view that had it`() {
        host.onMain { nativeItem.requestFocus() }
        host.waitUntil("原生视图拿到焦点") { nativeItem.isFocused }
        show()
        host.waitUntil("横幅出来, 焦点在它身上 (现在在 ${focused()})") { focused() == TV_NOTICE_BANNER_TAG }
        host.press(KeyEvent.KEYCODE_BACK)
        host.waitUntil("横幅收起, 焦点回到原生视图") { dismissals == 1 && nativeItem.isFocused }
    }

    @Test
    fun `back closes the banner`() {
        show()
        host.waitUntil("横幅出来") { focused() == TV_NOTICE_BANNER_TAG }
        host.press(KeyEvent.KEYCODE_BACK)
        host.waitUntil("返回键关掉") { dismissals == 1 }
        assertEquals(0, host.onMain { actions })
    }

    private fun bannerNode(): SemanticsNode = nodes().first { it.config.getOrNull(SemanticsProperties.TestTag) == TV_NOTICE_BANNER_TAG }

    /** 横幅在屏幕上的框 (挪到屏幕外的那截被裁掉; 量挪了多少用 [bannerAt]); 在主线程上调 */
    private fun bannerBounds(): RectF {
        val b = bannerNode().boundsInRoot
        val location = IntArray(2).also(compose::getLocationOnScreen)
        return RectF(location[0] + b.left, location[1] + b.top, location[0] + b.right, location[1] + b.bottom)
    }

    private fun bannerOnScreen(): RectF = host.onMain { bannerBounds() }

    /**
     * 横幅挪到哪了: 量横幅里第一行字的左上角 (不裁, 挪出屏幕也照算). 不量横幅那个节点: 它的位置取自最外面的焦点那一层, 在划动的平移外面.
     * 在主线程上调
     */
    private fun bannerAt(): Offset = nodes().first { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == TITLE } == true
    }.positionInRoot

    /**
     * 从横幅中间拖 ([dx], [dy]) (分 10 步, 每步 40ms), 停一下, 先等横幅挪了
     * ([followX], [followY]) (往左、往下的打了折扣), 再松手 (松手时不带速度).
     */
    private fun dragBanner(dx: Float, dy: Float, followX: Float = dx, followY: Float = dy) {
        val box = bannerOnScreen()
        val start = host.onMain { bannerAt() }
        // 时间戳不能在将来, 整笔往前倒着排, 停住那一下正好是现在 (同别的触摸测试)
        val down = SystemClock.uptimeMillis() - 700L
        fun send(action: Int, at: Long, f: Float) {
            val event = MotionEvent.obtain(down, at, action, box.centerX() + dx * f, box.centerY() + dy * f, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            host.instrumentation.sendPointerSync(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, down, 0f)
        for (i in 1..10) send(MotionEvent.ACTION_MOVE, down + i * 40L, i / 10f)
        send(MotionEvent.ACTION_MOVE, down + 700L, 1f)
        host.waitUntil("横幅跟着手指挪 ($followX, $followY)") {
            val moved = bannerAt() - start
            abs(moved.x - followX) < 2f && abs(moved.y - followY) < 2f
        }
        send(MotionEvent.ACTION_UP, SystemClock.uptimeMillis(), 1f)
        host.instrumentation.waitForIdleSync()
    }

    @Test
    fun `swiping the banner to the right closes it`() {
        show()
        host.waitUntil("横幅出来") { focused() == TV_NOTICE_BANNER_TAG }
        dragBanner(dx = bannerOnScreen().width() * 0.45f, dy = 0f)
        host.waitUntil("划走就关掉 (同返回)") { dismissals == 1 }
        assertEquals(0, host.onMain { actions }, "划的那一下不算点")
        assertEquals(0, host.onMain { longActions })
    }

    @Test
    fun `swiping the banner up closes it`() {
        show()
        host.waitUntil("横幅出来") { focused() == TV_NOTICE_BANNER_TAG }
        // 手指从横幅中间拖到屏幕顶 (横幅挪了比半个高多)
        dragBanner(dx = 0f, dy = -(bannerOnScreen().centerY() - 2f))
        host.waitUntil("往上划走也关掉") { dismissals == 1 }
        assertEquals(0, host.onMain { actions }, "划的那一下不算点")
    }

    @Test
    fun `a short swipe or a pull to the left puts the banner back without closing it`() {
        show()
        host.waitUntil("横幅出来") { focused() == TV_NOTICE_BANNER_TAG }
        val home = host.onMain { bannerAt() }
        val width = bannerOnScreen().width()
        dragBanner(dx = width * 0.15f, dy = 0f)
        host.waitUntil("松手弹回原处") { (bannerAt() - home).getDistance() < 1f }
        val pull = width * 0.5f
        dragBanner(dx = -pull, dy = 0f, followX = -pull * 0.2f)
        host.waitUntil("往左拉得很沉, 松手也弹回") { (bannerAt() - home).getDistance() < 1f }
        SystemClock.sleep(300)
        assertEquals(0, host.onMain { dismissals }, "没划够不关")
        assertEquals(0, host.onMain { actions }, "划的那一下不算点")
    }

    /** 焦点所在的节点的测试标记; 在主线程上调 */
    private fun focused(): String? = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }
        ?.config?.getOrNull(SemanticsProperties.TestTag)

    private fun nodes(): List<SemanticsNode> {
        val root = (compose.getChildAt(0) as? ViewRootForTest)?.semanticsOwner?.unmergedRootSemanticsNode ?: return emptyList()
        return listOf(root) + root.descendants()
    }

    private fun SemanticsNode.descendants(): List<SemanticsNode> = children.flatMap { listOf(it) + it.descendants() }

    private companion object {
        const val PAGE = "page"
        const val SIDE = "side"
        const val DEEP = "deep"
        const val TITLE = "A notice"
    }
}
