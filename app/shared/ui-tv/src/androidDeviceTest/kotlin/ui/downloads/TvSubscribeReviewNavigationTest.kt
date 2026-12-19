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
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.subscription.schedule.VersionPreview
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonView
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheckView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionRowView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativePagerDotsView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.tv.nativeview.TvPagerDotsGeometry
import me.him188.ani.app.ui.foundation.tv.nativeview.centerX
import me.him188.ani.app.ui.foundation.tv.nativeview.tvPagerDotsLayout

/**
 * 逐部查看弹窗的按键 ([TvSubscribeReviewBody], 数据经假的 [TvSubscribeReviewSource]): 一打开焦点在「保存」; 左右键在一行里到了头再按换作品
 * (一排胶囊、底部那一排里先在排里走; 首尾循环; 在头上起手的按住接着换、到最后一部停住, 先在排里走的按住走到排头就停), 换过去焦点落在新一部同一颗、标题写新一部; 标题行右边「N 部作品 ›」
 * (第一行按上到它; 左右换部、焦点留在它上; 确定开作品列表, 列表关掉落回它); 底部正中的翻页圆点 (不能聚焦, 照面板居中、与「保存」同一排;
 * 存过的那几部的点用主题色; 触屏点点跳部、点当前那个不做事);
 * 「保存」只存这一部、转到下一部、焦点留在「保存」; 存完最后一部关掉; 改了下载、没动版本一行时版本跟着换; 改了没存的换过去再回来还在;
 * 各部内容行数不一样时弹窗照最多的那部定高, 换部不跳.
 */
class TvSubscribeReviewNavigationTest {
    private val host = TvNativeTestHost()
    private val scope = MainScope()
    private lateinit var compose: ComposeView
    private lateinit var state: TvSubscribeReviewState

    private class FakeSource(ids: List<Int>) : TvSubscribeReviewSource {
        val pending = MutableStateFlow<List<TvSubscribeReviewWork>?>(ids.map { TvSubscribeReviewWork(it) })
        val saved = mutableListOf<Triple<Int, VersionChoice?, DownloadChoice?>>()
        override val works: Flow<List<TvSubscribeReviewWork>?> get() = pending
        override suspend fun detailsOf(subjectId: Int): TvSubscribeReviewDetails = error("details are filled in before showing")
        override suspend fun save(subjectId: Int, version: VersionChoice?, download: DownloadChoice?) {
            saved += Triple(subjectId, version, download)
        }
    }

    private val ids = listOf(1, 2, 3)
    private val source = FakeSource(ids)

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() {
        scope.cancel()
        host.close()
    }

    /** 挂上逐部查看弹窗的内容 (三部, 都读好了; [details] 照给的), 等焦点落在「保存」上 */
    private fun show(start: Int = 1, details: (Int) -> TvSubscribeReviewDetails = ::detailsOf, touch: Boolean = false) {
        state = TvSubscribeReviewState(ids, start).also { s ->
            for (id in ids) s.details[id] = details(id)
            s.onWorks(source.pending.value!!)
        }
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default, LocalTvTouchInputEnabled provides touch, LocalToaster provides NoToasts) {
                    Box(Modifier.fillMaxSize()) {
                        // 同逐部查看弹窗的面板: 窄档, 最高 MAX_HEIGHT, 高随内容
                        Box(Modifier.width(TV_SUBSCRIBE_DIALOG_NARROW).heightIn(max = MAX_HEIGHT)) { TvSubscribeReviewBody(state, source, scope, onSaveFailed = {}) }
                    }
                }
            }
        }
        if (touch) {
            host.waitUntil("画出底部正中的圆点") { allViews(compose).any { it is TvNativePagerDotsView && it.isShown } }
        } else {
            host.waitUntil("一打开焦点在「保存」上 (现在在 ${focusedId()})") { focusedIdOnMain() == TV_SUBSCRIBE_REVIEW_SAVE }
        }
    }

    /** 从「保存」往上走到「版本」一行写着版本的那一颗(「下载」一行、「版本」一行) */
    private fun upToTheVersionRow() {
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF)
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_REVIEW_PIN)
    }

    @Test
    fun `right at the end of a row switches works and wraps around at the first and last`() {
        show()
        upToTheVersionRow()
        // 「版本」一行只有写着版本的那一颗: 按左右就是到了头
        stepTo(KeyEvent.KEYCODE_DPAD_RIGHT, 2, focus = TV_SUBSCRIBE_REVIEW_PIN)
        stepTo(KeyEvent.KEYCODE_DPAD_RIGHT, 3, focus = TV_SUBSCRIBE_REVIEW_PIN)
        // 最后一部按右回到第一部, 第一部按左到最后一部
        stepTo(KeyEvent.KEYCODE_DPAD_RIGHT, 1, focus = TV_SUBSCRIBE_REVIEW_PIN)
        stepTo(KeyEvent.KEYCODE_DPAD_LEFT, 3, focus = TV_SUBSCRIBE_REVIEW_PIN)
        stepTo(KeyEvent.KEYCODE_DPAD_LEFT, 2, focus = TV_SUBSCRIBE_REVIEW_PIN)
        assertTrue(source.saved.isEmpty(), "换作品不存")
    }

    @Test
    fun `right in a row of chips moves along the chips before switching works`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_ON)
        assertEquals(1, current(), "排里还能往右走: 先走到下一颗, 不换作品")
        stepTo(KeyEvent.KEYCODE_DPAD_RIGHT, 2, focus = TV_SUBSCRIBE_CHIP_DOWNLOAD_ON)
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF)
        assertEquals(2, current(), "往左也先在排里走")
    }

    @Test
    fun `right on save and left on unsubscribe switch works`() {
        show(start = 2)
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE)
        assertEquals(2, current(), "「取消订阅」在「保存」左边: 先到它, 不换作品")
        stepTo(KeyEvent.KEYCODE_DPAD_LEFT, 1, focus = TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = TV_SUBSCRIBE_REVIEW_SAVE)
        stepTo(KeyEvent.KEYCODE_DPAD_RIGHT, 2, focus = TV_SUBSCRIBE_REVIEW_SAVE)
    }

    @Test
    fun `switching download before the other set is chosen spins on the version line and fills it in place`() {
        // 此刻用播放那套; 切成下载时下载那套还没算好: 「版本」那一颗写在挑、转圈, 算好了原地换上
        show(details = { id -> detailsOf(id).copy(kind = VersionPreferenceKind.PLAYBACK) })
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_ON)
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("那一颗在转圈") { versionChip().loading }
        host.onMain { state.previews[1 to VersionPreferenceKind.DOWNLOAD] = VersionPreviewState.Ready(VersionPreview(testPicked("Other Group", "bt"), null)) }
        host.waitUntil("算好了原地换上 (现在写 ${host.onMain { versionChip().label }})") {
            !versionChip().loading && "Other Group" in versionChip().label
        }
        assertEquals(TV_SUBSCRIBE_CHIP_DOWNLOAD_ON, focusedId(), "焦点不动")
    }

    @Test
    fun `unsubscribe opens its confirm and back lands on it while confirming moves to the next work`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE)
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("开了取消订阅的确认") { state.layer == TvSubscribeReviewLayer.UNSUBSCRIBE }
        // 返回: 回到这一部, 焦点落回「取消订阅」
        host.onMain { state.back() }
        host.waitUntil("焦点落回「取消订阅」(现在在 ${focusedId()})") { focusedIdOnMain() == TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE }
        assertEquals(1, current())
        // 再开一次确认了: 这一部离开弹窗, 转到下一部, 焦点落「保存」
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("又开了取消订阅的确认") { state.layer == TvSubscribeReviewLayer.UNSUBSCRIBE }
        assertEquals(1, host.onMain { state.unsubscribing?.subjectId })
        host.onMain { state.unsubscribed(1) }
        host.waitUntil("转到第 2 部 (现在在 ${focusedId()})") { state.queue.current == 2 && focusedIdOnMain() == TV_SUBSCRIBE_REVIEW_SAVE }
        host.waitUntil("圆点少一个") { dots().dots?.count == 2 }
    }

    @Test
    fun `the dots sit in the middle of the footer and only show which work is open`() {
        show()
        host.onMain {
            val dots = dots()
            assertFalse(dots.isFocusable, "圆点不能聚焦")
            assertEquals("1 / 3", dots.contentDescription)
            val panelBox = IntArray(2).also { panel().getLocationOnScreen(it) }
            val dotsBox = IntArray(2).also { dots.getLocationOnScreen(it) }
            val panelCenter = panelBox[0] + panel().width / 2f
            assertTrue(abs(dotsBox[0] + dots.width / 2f - panelCenter) <= 1f, "圆点照面板居中")
            val save = allViews(panel()).first { it is TvNativeButtonView && it.spec?.id == TV_SUBSCRIBE_REVIEW_SAVE }
            val saveBox = IntArray(2).also { save.getLocationOnScreen(it) }
            assertTrue(
                dotsBox[1] >= saveBox[1] && dotsBox[1] + dots.height <= saveBox[1] + save.height,
                "圆点与「保存」同一排",
            )
        }
        upToTheVersionRow()
        stepTo(KeyEvent.KEYCODE_DPAD_RIGHT, 2, focus = TV_SUBSCRIBE_REVIEW_PIN)
        assertEquals(1, host.onMain { dots().dots?.current }, "圆点的当前那个跟着换")
    }

    @Test
    fun `up from the first row reaches the works chip that opens the list and closing it lands back on the chip`() {
        show()
        upToTheVersionRow()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_REVIEW_LIST)
        assertTrue(host.onMain { (panel().findFocus() as TvNativeChipView).chip?.label.orEmpty() }.contains("3"), "写几部")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = TV_SUBSCRIBE_REVIEW_PIN, "「N 部作品 ›」往下落第一行")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_REVIEW_LIST)
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("按确定开作品列表") { state.layer == TvSubscribeReviewLayer.LIST }
        assertEquals(1, current(), "开列表不换作品")
        host.onMain { state.back() }
        assertEquals(TV_SUBSCRIBE_REVIEW_LIST, host.onMain { state.landingTarget }, "列表关掉落回「N 部作品 ›」")
        assertTrue(source.saved.isEmpty())
    }

    @Test
    fun `left and right on the works chip switch works with focus kept on the chip`() {
        show()
        upToTheVersionRow()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_REVIEW_LIST)
        stepTo(KeyEvent.KEYCODE_DPAD_RIGHT, 2, focus = TV_SUBSCRIBE_REVIEW_LIST)
        stepTo(KeyEvent.KEYCODE_DPAD_LEFT, 1, focus = TV_SUBSCRIBE_REVIEW_LIST)
        assertTrue(source.saved.isEmpty(), "换作品不存")
    }

    @Test
    fun `holding right at the end of a row keeps switching and stops at the last work`() {
        show()
        upToTheVersionRow()
        host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        for (i in 1..5) host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = i)
        host.keyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("换到最后一部") { state.queue.current == 3 }
        host.waitUntil("标题写第 3 部") { allViews(panel()).any { it is TextView && it.text.toString() == "Work 3" } }
        assertEquals(TV_SUBSCRIBE_REVIEW_PIN, focusedId(), "焦点留在「版本」一行")
        assertEquals(3, current(), "按住的连发到最后一部停住, 不绕回第一部")
    }

    @Test
    fun `holding right that starts inside a row stops at the end of the row`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF)
        host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        for (i in 1..4) host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = i)
        host.keyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("走到这一排最后一颗 (现在在 ${focusedId()})") { focusedIdOnMain() == TV_SUBSCRIBE_CHIP_DOWNLOAD_ON }
        assertEquals(1, current(), "先在一排里走的, 按住走到头就停, 不换作品")
    }

    @Test
    fun `save stores only this work and moves to the next one with focus kept on save`() {
        show()
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("存了第一部") { source.saved.size == 1 }
        assertEquals(Triple(1, null, null), source.saved.single(), "没动「版本」一行的版本不动, 没改的下载不交")
        host.waitUntil("转到第二部") { state.queue.current == 2 }
        assertEquals(TV_SUBSCRIBE_REVIEW_SAVE, focusedId(), "焦点留在「保存」上 (同一格)")
        assertFalse(state.finished)
    }

    @Test
    fun `a saved work stays with its dot in the theme color and left goes back to it`() {
        show()
        val unsaved = host.onMain { saveLabel() }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("存了第一部, 转到第二部") { state.queue.current == 2 }
        host.waitUntil("存过的那一部的点标上 (主题色)") { dots().dots?.marked == setOf(0) }
        assertEquals(1, host.onMain { dots().dots?.current })
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE)
        stepTo(KeyEvent.KEYCODE_DPAD_LEFT, 1, focus = TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE)
        host.waitUntil("当前那一部 (长条) 也照存过的标上") { dots().dots?.let { it.current == 0 && 0 in it.marked } == true }
        host.waitUntil("「保存」写成「已保存」") { saveLabel() != unsaved }
        // 按「已保存」: 不写, 转到下一部还没存的
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = TV_SUBSCRIBE_REVIEW_SAVE)
        val width = host.onMain { saveButton().width }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("转到第二部") { state.queue.current == 2 }
        assertEquals(1, source.saved.size, "已保存的不再写")
        assertEquals(width, host.onMain { saveButton().width }, "换字时按钮宽不变")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE)
        stepTo(KeyEvent.KEYCODE_DPAD_LEFT, 1, focus = TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE)
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF, "照存下的样子")
    }

    @Test
    fun `on touch a tap on a dot jumps to that work and a tap on the current one does nothing`() {
        show(touch = true)
        tapDot(2)
        host.waitUntil("点第三个点换到第三部") { state.queue.current == 3 }
        // 圆点换上新一部的内容 (当前那个是第三个) 以后再点
        host.waitUntil("圆点的当前那个换成第三个") { dots().dots?.current == 2 }
        tapDot(2)
        host.onMain { }
        assertEquals(3, current(), "点当前那个不换")
        assertFalse(host.onMain { state.layer == TvSubscribeReviewLayer.LIST }, "点当前那个不开列表")
    }

    @Test
    fun `the panel takes the height of the tallest work so the save button stays put`() {
        // 第二部多一行「已播出的 N 集」(选着下载)
        show(details = { id -> if (id == 2) detailsOf(id, aired = true, download = true) else detailsOf(id) })
        val first = host.onMain { saveTop() }
        val height = host.onMain { panel().height }
        upToTheVersionRow()
        stepTo(KeyEvent.KEYCODE_DPAD_RIGHT, 2, focus = TV_SUBSCRIBE_REVIEW_PIN)
        val second = host.onMain { saveTop() }
        assertEquals(height, host.onMain { panel().height }, "换部不变高")
        assertEquals(height, host.onMain { naturalHeight() }, "照最高的那部 (第二部) 定高: 它的行区下面不留空")
        stepTo(KeyEvent.KEYCODE_DPAD_RIGHT, 3, focus = TV_SUBSCRIBE_REVIEW_PIN)
        val third = host.onMain { saveTop() }
        assertEquals(first, second, "矮的那部多出来的高留在行区下面, 底部贴底: 「保存」不挪")
        assertEquals(first, third)
        assertTrue(height < host.onMain { MAX_HEIGHT.value * host.activity.resources.displayMetrics.density }, "不照最高撑满")
        assertTrue(host.onMain { naturalHeight() } < height, "第三部比第二部矮")
    }

    @Test
    fun `the list of works is a grid where right goes to the next work and OK goes to it`() {
        show()
        host.onMain {
            state.open(TvSubscribeReviewLayer.LIST)
            // 作品列表开着时逐部查看弹窗不画: 拿掉主体, 只画作品列表
            host.root.removeView(compose)
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default, LocalToaster provides NoToasts) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(900.dp)) { TvSubscribeReviewListBody(state) }
                    }
                }
            }
        }
        host.waitUntil("焦点落在正看着的那一部 (现在在 ${listFocused()})") { listFocused() == "Work 1" }
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("同一行按右到第二部 (现在在 ${listFocused()})") { listFocused() == "Work 2" }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("按确定转到第二部、列表关掉") { state.queue.current == 2 && state.layer != TvSubscribeReviewLayer.LIST }
    }

    @Test
    fun `saving the last open work closes the dialog`() {
        show(start = 2)
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("存了第二部, 转到第三部") { state.queue.current == 3 }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("存了第三部, 到底从头转到第一部") { state.queue.current == 1 }
        assertEquals(TV_SUBSCRIBE_REVIEW_SAVE, focusedId())
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("存完最后一部关掉") { state.finished }
        assertEquals(listOf(2, 3, 1), source.saved.map { it.first })
        assertEquals(setOf(1, 2, 3), host.onMain { state.queue.saved })
    }

    @Test
    fun `unsaved edits stay when switching works and back`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_ON)
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("选了自动下载") { state.edits[1]?.download?.on == true }
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_REVIEW_PIN, "改下载不动版本: 版本一行照旧")
        stepTo(KeyEvent.KEYCODE_DPAD_RIGHT, 2, focus = TV_SUBSCRIBE_REVIEW_PIN)
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF, "第二部照它一打开的")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_REVIEW_PIN)
        stepTo(KeyEvent.KEYCODE_DPAD_LEFT, 1, focus = TV_SUBSCRIBE_REVIEW_PIN)
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_ON, "回来时改了没存的还在")
        downToSave()
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("存了第一部") { source.saved.size == 1 }
        assertEquals(Triple(1, null, DownloadChoice.Auto(chosen = emptySet(), unchosen = emptySet())), source.saved.single(), "打开下载; 认不出已播出的集, 没有能交的勾")
    }

    @Test
    fun `auto download shows the aired row that opens the pick dialog and saves the ticked episodes`() {
        show(details = { id -> detailsOf(id, aired = true) })
        // 选着不下载时「已播出的 N 集」那一行不能选
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = TV_SUBSCRIBE_CHIP_DOWNLOAD_ON)
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("选了自动下载") { state.edits[1]?.download?.on == true }
        // 选了自动下载: 下面一行「已播出的 2 集：全部 ›」, 按确定开勾选弹窗
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = TV_SUBSCRIBE_CHIP_PICK)
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("开了勾选弹窗") { state.layer == TvSubscribeReviewLayer.EPISODES }
        host.onMain { state.pick(setOf(102)) }
        // 回来的内容 (那一颗改写跳过几集, 同一次交上落点) 交到选项框以后再按: 这里勾选弹窗没真开, 焦点一直在那一颗上
        host.waitUntil("勾选弹窗关掉回来落回那一行、写跳过 1 集 (现在在 ${focusedId()})") {
            focusedIdOnMain() == TV_SUBSCRIBE_CHIP_PICK && (panel().findFocus() as? TvNativeChipView)?.chip?.label?.contains("1") == true
        }
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = TV_SUBSCRIBE_REVIEW_SAVE)
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("存了第一部") { source.saved.size == 1 }
        assertEquals(Triple(1, null, DownloadChoice.Auto(chosen = setOf(102), unchosen = setOf(101))), source.saved.single(), "打开下载: 交能勾的各集的完整选择")
    }

    /** 按 [keyCode] 换到第 [work] 部: 标题区写它, 焦点落在新一部同一颗 [focus] 上 */
    private fun stepTo(keyCode: Int, work: Int, focus: String) {
        host.press(keyCode)
        host.waitUntil("换到第 $work 部 (现在是 ${state.queue.current})") { state.queue.current == work }
        // 选项框换成这一部的内容 (标题写它) 以后再按下一个键
        host.waitUntil("标题写第 $work 部") { allViews(panel()).any { it is TextView && it.text.toString() == "Work $work" } }
        assertEquals(focus, focusedId(), "换作品时焦点落在新一部同一颗")
    }

    /** 往下走到底部的「保存」(最后一行往下落主按钮) */
    private fun downToSave() = press(KeyEvent.KEYCODE_DPAD_DOWN, expect = TV_SUBSCRIBE_REVIEW_SAVE)

    /** 触屏点第 [index] 个圆点 (按下、抬起) */
    private fun tapDot(index: Int) = host.onMain {
        val view = dots()
        val count = view.dots!!.count
        val geometry = TvPagerDotsGeometry.of(Density(host.activity))
        val dot = tvPagerDotsLayout(count, view.dots!!.current, geometry).first { it.index == index }
        val x = (view.width - geometry.width(count)) / 2f + dot.centerX
        val y = view.height / 2f
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun current(): Int = host.onMain { state.queue.current }

    private fun press(keyCode: Int, expect: String, message: String = "") {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focusedId()}) $message") { focusedIdOnMain() == expect }
    }

    private fun panel(): TvNativeOptionPanelView = assertNotNull(allViews(compose).firstOrNull { it is TvNativeOptionPanelView } as TvNativeOptionPanelView?, "没有画出选项框")

    /** 选项框照此刻这一部的内容量出的天然高 (不照定下的高); 在主线程上调 */
    private fun naturalHeight(): Int {
        val panel = panel()
        panel.measure(View.MeasureSpec.makeMeasureSpec(panel.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(10000, View.MeasureSpec.AT_MOST))
        val natural = panel.measuredHeight
        panel.requestLayout()
        return natural
    }

    private fun dots(): TvNativePagerDotsView = panel().dotsForTest

    /** 「版本」那一行 (有写着用的那一路、按下开版本列表的那一颗的); 在主线程上调 */
    private fun versionRow(): TvNativeOptionRowView = allViews(panel()).filterIsInstance<TvNativeOptionRowView>()
        .first { row -> row.item?.controls?.any { (it as? TvNativeChip)?.id == TV_SUBSCRIBE_REVIEW_PIN } == true }

    /** 「版本」那一颗 (写着用的那一路); 在主线程上调 */
    private fun versionChip(): TvNativeChip = versionRow().item!!.controls.first { (it as? TvNativeChip)?.id == TV_SUBSCRIBE_REVIEW_PIN } as TvNativeChip

    /** 「保存」那一颗; 在主线程上调 */
    private fun saveButton(): TvNativeButtonView = allViews(panel()).first { it is TvNativeButtonView && it.spec?.id == TV_SUBSCRIBE_REVIEW_SAVE } as TvNativeButtonView

    /** 「保存」上写的字; 在主线程上调 */
    private fun saveLabel(): String? = saveButton().spec?.label

    /** 「保存」在屏幕上的顶边; 在主线程上调 */
    private fun saveTop(): Int {
        val save = allViews(panel()).first { it is TvNativeButtonView && it.spec?.id == TV_SUBSCRIBE_REVIEW_SAVE }
        return IntArray(2).also { save.getLocationOnScreen(it) }[1]
    }

    /** 焦点所在那一颗的 id; 在测试线程上调 */
    private fun focusedId(): String? = host.onMain { focusedIdOnMain() }

    /** 焦点所在那一颗的 id; 在主线程上调 (waitUntil 里) */
    private fun focusedIdOnMain(): String? = when (val focused = panel().findFocus()) {
        is TvNativeChipView -> focused.chip?.id
        is TvNativeButtonView -> focused.spec?.id
        is TvNativeCheckView -> focused.check?.id
        else -> null
    }

    /** 作品列表 ([TvSubscribeReviewListBody] 的列表框) 里焦点所在那一格的名字; 列表还没画出来为 null. 在主线程上调 (waitUntil 里) */
    private fun listFocused(): String? = (allViews(compose).firstOrNull { it is TvNativeListPanelView } as TvNativeListPanelView?)?.focusedText()

    private fun allViews(root: View): List<View> {
        val found = ArrayList<View>()
        fun walk(v: View) {
            found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return found
    }

    private companion object {
        /** 同逐部查看弹窗的最高 (窗口高的 85% 以内) */
        val MAX_HEIGHT = 600.dp

        /**
         * 三部都是连载中、已有集播出 (下载一行: 不下载 / 自动下载), 一打开不下载 ([download] 时自动下载)、版本自动; [aired] 时认得出已播出而本机没有的第 1、2 集
         * (选着自动下载时「下载」下面多一行「已播出的 2 集」)
         */
        fun detailsOf(id: Int, aired: Boolean = false, download: Boolean = false) = TvSubscribeReviewDetails(
            title = "Work $id",
            headline = TvSubscribeHeadline.Airing(aired = 3, total = 12),
            options = TvSubscribeOptions(
                finished = false, hasAired = true,
                aired = listOf(101, 102).map { TvDownloadEpisode(id, it, "${it - 100}", "", watched = false, TvDownloadEpisodeState.NONE) }.takeIf { aired },
            ),
            initialDownload = if (download) TvDownloadPick(on = true) else TvDownloadPick.Off,
            versions = TvSubscribeReviewVersions(VersionMode.AUTO, auto = testPicked("ANi 1080P", "bt")),
        )
    }

    private object NoToasts : Toaster {
        override fun toast(text: String) = Unit
    }
}
