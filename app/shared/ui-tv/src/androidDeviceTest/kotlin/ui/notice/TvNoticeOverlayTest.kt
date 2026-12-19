/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.domain.notice.NoticeEntry
import me.him188.ani.app.ui.foundation.LocalSketch
import me.him188.ani.app.ui.foundation.dialogs.AniDialogSwitch
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.CENTERED_PANEL_WINDOW_DIM
import me.him188.ani.app.ui.settings.SettingChoiceDialog
import me.him188.ani.app.ui.settings.SettingChoiceDialogAction

/**
 * 通知弹窗里一条的操作开的弹窗 ([TvNoticeDestination.Dialog]), 照 TvNoticeHost 的做法 ([AniDialogSwitch]): 换掉通知弹窗 (同一时刻只一层面板),
 * 这一层照常压暗; 换的时候新窗口不带窗口动画、开始画时旧窗口还在 (不空一下), 画出来后旧的撤掉; 关掉后换回通知弹窗 ([tvNoticeReopenOf] 给的落点),
 * 同样不带动画、不空一下, 焦点回到打开它的那颗操作上.
 * 挂在根上、随时会弹的窗口 (应用自己改设置前的询问, 同 TvSettingAdjustmentHost) 盖在开着的通知弹窗上时: 通知弹窗不收起, 焦点留着、聚焦的样子不画,
 * 关掉以后画回来.
 */
class TvNoticeOverlayTest {
    private val host = TvNativeTestHost()
    private var overlayShown by mutableStateOf(false)
    private var questionShown by mutableStateOf(false)
    private var state by mutableStateOf(TvNoticeDialogState(fresh = emptySet(), focusKey = null, focusIndex = 0))
    private var noticeRoot: View? = null
    private var overlayRoot: View? = null

    /** 这个窗口第一次组合时的窗口动画、那时另一个窗口还在不在 (换的时候记; 新开的一个窗口从 null 记起) */
    private var noticeStart: Pair<Int?, Boolean>? = null
    private var overlayStart: Pair<Int?, Boolean>? = null
    private val refreshUi = TvNoticeRefreshUi(label = "Refresh", status = null, statusHighlight = false, busy = false, cooling = false)
    private val notices = listOf(
        TvShownNotice(
            NoticeEntry(Notice(kind = TestKind.id, key = NOTICE, atMillis = 1), pending = false, seen = true),
            NOTICE,
            TestKind,
            actions = listOf(TvNoticeAction(OTHER, TvNoticeDestination.Run {}), TvNoticeAction(DETAILS, TvNoticeDestination.Dialog { })),
        ),
    )

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                // 签那一排读视觉效果档位, 封面要图片加载器
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default, LocalSketch provides host.sketch) {
                    Body()
                }
            }
        }
        // 开着系统窗口动画时弹窗进场还要一会儿才拿到窗口焦点, 那之前按的键收不到
        host.waitUntil("一打开焦点在那一条、通知弹窗拿到窗口焦点 (现在在 ${focusedText()})") { focusedText() == NOTICE && noticeRoot?.hasWindowFocus() == true }
    }

    @Composable
    private fun Body() {
        AniDialogSwitch(if (overlayShown) OVERLAY else NOTICE) { shown ->
            if (shown == OVERLAY) {
                // 一条的操作开的弹窗: 换掉通知弹窗; 关掉照 tvNoticeReopenOf 换回来
                AniCenteredPanelDialog(
                    onDismissRequest = {
                        overlayShown = false
                        val reopen = tvNoticeReopenOf(TvNoticeOverlayFrom(index = 0, key = NOTICE, action = DETAILS), state, mapOf(NOTICE to listOf(OTHER, DETAILS)))!!
                        state = TvNoticeDialogState(reopen.fresh, reopen.focusKey, reopen.focusIndex, reopen.focusAction, reopen.tab)
                    },
                ) {
                    val view = LocalView.current
                    SideEffect {
                        overlayRoot = view.rootView
                        if (overlayStart == null) overlayStart = view.rootView.windowAnimations() to (noticeRoot?.isAttachedToWindow == true)
                    }
                    Text(OVERLAY)
                }
            } else {
                AniCenteredPanelDialog(onDismissRequest = {}, heightFraction = null, maxWidth = 880.dp) {
                    val view = LocalView.current
                    SideEffect {
                        noticeRoot = view.rootView
                        if (noticeStart == null) noticeStart = view.rootView.windowAnimations() to (overlayRoot?.isAttachedToWindow == true)
                    }
                    TvNoticeNativeBody(
                        notices,
                        state,
                        tabs = emptyList(),
                        onAction = { _, _, action -> if (action.label == DETAILS) overlayShown = true },
                        onRead = {},
                        onSelectTab = { _, _, _ -> },
                        refreshUi = { refreshUi },
                        onRefresh = {},
                    )
                }
            }
        }
        // 应用自己改设置前的询问 (同 TvSettingAdjustmentHost): 通知弹窗开着也照弹, 盖在上面
        if (questionShown) {
            SettingChoiceDialog(
                title = QUESTION,
                message = QUESTION,
                actions = listOf(SettingChoiceDialogAction(ANSWER) { questionShown = false }),
                cancel = LATER,
                onDismissRequest = { questionShown = false },
            )
        }
    }

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `the notice dialog folds while an action dialog is open and comes back on that action`() {
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("按确定键进右栏第一颗 (现在在 ${focusedText()})") { focusedText() == OTHER }
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("右栏第二颗 (现在在 ${focusedText()})") { focusedText() == DETAILS }
        val noticeAnimations = host.onMain { noticeRoot?.windowAnimations() }
        assertNotEquals(0, noticeAnimations, "第一次打开照常有窗口动画")
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("开的弹窗出来了, 拿到窗口焦点", timeoutMillis = 8000) { overlayRoot?.hasWindowFocus() == true }
        assertEquals(0 to true, host.onMain { overlayStart }, "换进来的不带窗口动画, 开始画时通知弹窗还在")
        host.waitUntil("画出来后通知弹窗撤掉") { noticeRoot?.isAttachedToWindow == false }
        val dim = host.onMain { (overlayRoot?.layoutParams as? WindowManager.LayoutParams)?.dimAmount }
        assertEquals(CENTERED_PANEL_WINDOW_DIM, dim, "开的弹窗照常压暗")
        assertEquals(noticeAnimations, host.onMain { overlayRoot?.windowAnimations() }, "换完以后照常 (最后关掉有动画)")
        host.onMain { noticeStart = null }
        host.press(KeyEvent.KEYCODE_BACK)
        host.waitUntil("返回键关掉它, 通知弹窗回来、焦点回到那颗操作上 (现在在 ${focusedText()})") {
            !overlayShown && noticeRoot?.hasWindowFocus() == true && focusedText() == DETAILS
        }
        assertEquals(0 to true, host.onMain { noticeStart }, "换回来的同样不带窗口动画, 开始画时开的弹窗还在")
        host.waitUntil("换回来以后开的弹窗撤掉") { overlayRoot?.isAttachedToWindow == false }
        host.press(KeyEvent.KEYCODE_DPAD_LEFT)
        host.waitUntil("回来后照样能按 (现在在 ${focusedText()})") { focusedText() == OTHER }
    }

    @Test
    fun `a window opened over the open notice dialog hides its focus look until it closes`() {
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("按确定键进右栏第一颗 (现在在 ${focusedText()})") { focusedText() == OTHER }
        host.onMain { questionShown = true }
        host.waitUntil("询问拿走窗口焦点") { noticeRoot?.hasWindowFocus() == false }
        host.waitUntil("盖上时通知里不画聚焦的样子") { noticeView()?.coveredForTest == true }
        assertEquals(OTHER, host.onMain { focusedText() }, "通知弹窗没收起, 焦点留在那颗操作上")
        host.press(KeyEvent.KEYCODE_BACK)
        host.waitUntil("返回键关掉询问, 通知弹窗拿回窗口焦点、聚焦的样子画回来") {
            !questionShown && noticeRoot?.hasWindowFocus() == true && noticeView()?.coveredForTest == false
        }
        assertEquals(OTHER, host.onMain { focusedText() })
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("关掉以后照样能按 (现在在 ${focusedText()})") { focusedText() == DETAILS }
    }

    private fun View.windowAnimations(): Int? = (layoutParams as? WindowManager.LayoutParams)?.windowAnimations

    private fun noticeView(): TvNoticeView? = noticeRoot?.takeIf { it.isAttachedToWindow }?.let { find(it) }

    private fun focusedText(): String? = noticeView()?.focusedText()

    private fun find(view: View): TvNoticeView? {
        if (view is TvNoticeView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
        return null
    }

    private object TestKind : TvNoticeKind {
        override val id: String = "test"
        override val category: TvNoticeCategory = TvNoticeCategory.Announcement
        override suspend fun title(notice: Notice): String = notice.key
        override fun destination(notice: Notice): TvNoticeDestination? = null
    }

    private companion object {
        const val NOTICE = "Notice with details"
        const val DETAILS = "Details"
        const val OTHER = "Other"
        const val OVERLAY = "Overlay"
        const val QUESTION = "Switch the route?"
        const val ANSWER = "Switch"
        const val LATER = "Later"
    }
}
