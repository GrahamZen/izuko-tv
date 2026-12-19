/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.graphics.Color
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCardView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.tv.nativeview.testCards
import me.him188.ani.app.ui.foundation.tv.nativeview.testGridPageMetrics
import me.him188.ani.app.ui.foundation.tv.nativeview.testHeroTextStyle
import me.him188.ani.app.ui.foundation.tv.nativeview.testTextStyle
import me.him188.ani.app.ui.foundation.tv.nativeview.testWallStyle
import me.him188.ani.app.ui.foundation.tv.nativeview.tvNativeIsInside
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 订阅页: 网格 ([TvNativeGridPageView], 同追番页, 只留一张的 hero 态) 挂着 hero 那张卡右边的信息、一排按钮与下面每集一行的列表
 * ([TvSubscribePanelExtension]). 卡片墙上按钮与列表拿不到焦点; 卡片墙上按确定进 hero 态, 焦点直接到「播放」、当场放大好 (卡片墙原地淡没不挪,
 * 左上角的海报画这一部, 卡上不落焦点);
 * 按钮之间左右走、两头停住, 只有图标的那颗聚焦时底下写名字; 按钮上按上不动、按下进列表; 列表里上下跳过说明, 第一行按上回按钮,
 * 左右按顺序换上一部 / 下一部 (跨行), 焦点留在列表; 只有一行能聚焦的说明时也进得去、照样能换; 确定把按钮或行的动作交给页面 (按不了的按钮没反应);
 * 内容换了焦点留在原处或就近; 退出 hero 态时焦点回卡片墙, 落在换到的那张.
 *
 * 网格 6 列 8 张 (第二行只有两张). 列表: 第 3 集 (播放) / 说明 / 第 2 集 (换个资源) / 第 1 集 (订阅前播出, 下载).
 */
class TvSubscribePanelNavigationTest {
    private val host = TvNativeTestHost()
    private val scope = MainScope()
    private lateinit var page: TvNativeGridPageView
    private lateinit var panel: TvSubscribePanelExtension
    private val actions = mutableListOf<TvSubscribePanelAction>()
    private val clicks = mutableListOf<TvSubscribeButton>()
    private var exitedLeft = 0

    private val panelRows = listOf(
        TvSubscribePanelRow.Line("episode-3", listOf(TvPanelCell("ep 3"), TvPanelCell("done")), TvSubscribePanelAction.Play(3), focusHint = "OK play"),
        TvSubscribePanelRow.Message("message", "note", loading = false),
        TvSubscribePanelRow.Line("episode-2", listOf(TvPanelCell("ep 2"), TvPanelCell("stuck")), TvSubscribePanelAction.Download(2), focusHint = "OK replace"),
        TvSubscribePanelRow.Line("episode-1", listOf(TvPanelCell("ep 1"), TvPanelCell("earlier")), TvSubscribePanelAction.Download(1)),
    )

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            val text = testTextStyle(24f, 32)
            val panelStyle = TvSubscribePanelStyle(
                density = host.activity.resources.displayMetrics.density,
                title = testTextStyle(32f, 44), body = text, small = text, button = text, header = text,
                content = Color.WHITE, muted = Color.LTGRAY, faint = Color.GRAY, warn = Color.RED, focusContainer = Color.WHITE, focusContent = Color.BLACK,
                buttonIdle = Color.DKGRAY, track = Color.DKGRAY, progress = Color.BLUE,
            )
            val wallStyle = testWallStyle()
            panel = TvSubscribePanelExtension(host.activity, panelStyle)
            panel.heroTopPx = 40
            panel.cardWidthPx = wallStyle.cardWidthPx
            panel.cardHeightPx = wallStyle.cardWidthPx * 3 / 2
            panel.panel.onAction = { actions += it }
            panel.panel.setContent(panelRows, reset = true)
            panel.buttons.onClick = { clicks += it }
            panel.buttons.onExitLeft = { exitedLeft++ }
            for (button in TvSubscribeButton.entries) panel.buttons.setLabel(button, button.name)
            panel.buttons.setEnabled(TvSubscribeButton.SETTINGS, false)
            panel.setInfo("title", TvSubscribeLine("version", "late", "label"), TvSubscribeLine("preference", label = "label"), "airing")
            panel.setHeader("episodes", "downloaded · downloading")
            // hero 线在网格顶线上面: 那张卡顶到页面上方
            page = TvNativeGridPageView(host.activity, host.sketch, scope, wallStyle, testGridPageMetrics(heroLinePx = -80), testHeroTextStyle())
            page.transitions = false
            page.animatedScroll = false
            page.heroPosterTopPx = 40
            page.listener = object : TvNativeGridPageListener {
                override fun onFocused(index: Int) = Unit
                override fun onClick(index: Int) = Unit
                override fun onTopRowUp(): Boolean = false
                override fun onHeroActiveChanged(active: Boolean) = Unit
                override fun onToneChanged(tone: Float) = Unit
                override fun onScrollingChanged(scrolling: Boolean) = Unit
                override fun onGridFocusChanged(hasFocus: Boolean) = Unit
                override fun onFocusParkedChanged(parked: Boolean) = Unit
            }
            page.addExtension(panel)
            host.root.addView(page, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            page.showGrid(0, direction = 0, animated = false)
            page.setCards(0, testCards(8))
        }
        host.waitUntil("卡片排出来") { (page.grid?.childCount ?: 0) > 0 }
        host.onMain { page.focusItem(0) }
        waitCard(0)
    }

    @AfterTest
    fun tearDown() {
        host.onMain { scope.cancel() }
        host.close()
    }

    /** 焦点所在的那张 (在主线程上读, 用在 waitUntil 里). */
    private fun focusedCard(): Int? {
        val grid = page.grid ?: return null
        return grid.focusedChild?.let { grid.getChildAdapterPosition(it) }
    }

    private fun waitCard(index: Int) = host.waitUntil("焦点到第 $index 张") { focusedCard() == index }

    /** 第 [index] 张卡 (在主线程上读, 用在 waitUntil 里). */
    private fun card(index: Int): TvNativeCardView? = page.grid?.findViewHolderForAdapterPosition(index)?.itemView as? TvNativeCardView

    private fun waitButton(button: TvSubscribeButton) = host.waitUntil("焦点到按钮 $button") { panel.buttons.focusedButton() == button }

    private fun waitRow(rowKey: String) = host.waitUntil("焦点到列表 $rowKey") { panel.panel.focusedPosition() == rowKey }

    private fun press(keyCode: Int, times: Int = 1) = repeat(times) { host.press(keyCode) }

    /** 卡片墙上按确定: 进 hero 态, 焦点直接到「播放」, hero 那张是第 [index] 张 */
    private fun enterHero(index: Int) {
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("进了 hero 态") { page.heroActive }
        waitButton(TvSubscribeButton.PLAY)
        assertEquals(index, host.onMain { page.heroPosterIndex })
    }

    private fun waitShown(index: Int) = host.waitUntil("hero 换到第 $index 张") { page.heroPosterIndex == index }

    /** hero 的海报画的是第 [index] 张 (那张卡的数据, 画成聚焦态, 没有焦点), 卡片墙整片淡没 */
    private fun waitPoster(index: Int) = host.waitUntil("海报是第 $index 张") {
        val poster = page.heroPoster ?: return@waitUntil false
        page.heroPosterIndex == index && poster.visibility == View.VISIBLE && poster.dim == 1f && poster.alpha == 1f && poster.focusLookHeld && !poster.isFocused &&
            poster.contentDescription == page.grid?.cards?.cardAt(index)?.title && page.wallAlpha == 0f
    }

    @Test
    fun `entering the hero state puts focus on play and the card takes no focus`() {
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitCard(6)
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitCard(0)
        assertFalse(host.onMain { panel.hasFocus })

        enterHero(0)
        // 「播放」聚焦的样子当场到位 (这一排正滑进来, 不再放大一遍)
        assertEquals(TV_SUBSCRIBE_BUTTON_FOCUS_SCALE, host.onMain { panel.buttons.scaleOf(TvSubscribeButton.PLAY) }, absoluteTolerance = 0.001f)
        // 这一排淡入淡出不开离屏层: 放大的「播放」与底下的名字、小字都画在这一排外面, 开层会被裁掉
        assertFalse(host.onMain { panel.buttons.hasOverlappingRendering() })
        // 卡片墙原地淡没 (不平移、不换停位), 左上角的海报画这一部
        waitPoster(0)
        host.onMain { assertEquals(0f, page.grid!!.translationY) }
        // 按钮上按上不动 (上面那张卡在 hero 态里不落焦点)
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitButton(TvSubscribeButton.PLAY)
        assertEquals(null, host.onMain { focusedCard() })
    }

    @Test
    fun `left and right in the list flip in order across rows and the wall lands on the last one`() {
        enterHero(0)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-3")
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitShown(0)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 5)
        waitShown(5)
        waitPoster(5)
        // 行尾按右: 接下一行行首; 墙不动 (还停在进来时那张)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitShown(6)
        waitPoster(6)
        assertTrue(host.onMain { page.heroActive })
        assertEquals(0, host.onMain { page.grid?.selectedPosition })
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitShown(5)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        waitShown(7)
        // 最后一张按右不动; 焦点一直在列表里
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitShown(7)
        waitRow("episode-3")
        host.onMain { page.setHeroActive(false) }
        host.waitUntil("退出了 hero 态") { !page.heroActive }
        // 墙挪到换到的那张、焦点回到它上面, 墙淡回来、海报收起
        waitCard(7)
        host.waitUntil("墙回来了") { page.wallAlpha == 1f && page.heroPoster?.visibility != View.VISIBLE }
    }

    @Test
    fun `new rows with other keys keep the focus inside the list while they come in`() {
        enterHero(0)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-3")
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        waitRow("episode-1")
        // 换番: 新那部的行键全换了, 持焦那一行的视图会被回收; 焦点一直不能离开列表 (掉出去会先落到别处再被送回来, 中间几帧哪儿都不亮)
        val left = mutableListOf<String>()
        val watcher = ViewTreeObserver.OnGlobalFocusChangeListener { _, now ->
            if (now == null || !tvNativeIsInside(now, panel.panel)) left += now?.javaClass?.simpleName ?: "null"
        }
        val otherRows = listOf(
            TvSubscribePanelRow.Line("other-2", listOf(TvPanelCell("ep 2"), TvPanelCell("done")), TvSubscribePanelAction.Play(22)),
            TvSubscribePanelRow.Line("other-1", listOf(TvPanelCell("ep 1"), TvPanelCell("done")), TvSubscribePanelAction.Play(21)),
        )
        host.onMain {
            page.viewTreeObserver.addOnGlobalFocusChangeListener(watcher)
            panel.panel.setContent(otherRows, reset = true)
        }
        waitRow("other-2")
        host.onMain { page.viewTreeObserver.removeOnGlobalFocusChangeListener(watcher) }
        assertEquals(emptyList(), left)
    }

    @Test
    fun `left and right walk the buttons and left on the first one leaves for the side rail and every icon shows its name`() {
        enterHero(0)
        // 头一颗按左交给页面进侧边栏 (这里没有侧边栏, 焦点不动)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitButton(TvSubscribeButton.PLAY)
        assertEquals(1, host.onMain { exitedLeft })
        // 只有图标的几颗底下都常驻写名字, 不管焦点在哪
        val icons = listOf(TvSubscribeButton.VERSION, TvSubscribeButton.DOWNLOAD, TvSubscribeButton.DETAILS, TvSubscribeButton.SETTINGS, TvSubscribeButton.UNSUBSCRIBE)
        assertTrue(host.onMain { icons.all { panel.buttons.labelShown(it) } })
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitButton(TvSubscribeButton.VERSION)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitButton(TvSubscribeButton.DOWNLOAD)
        assertTrue(host.onMain { panel.buttons.labelShown(TvSubscribeButton.VERSION) })
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitButton(TvSubscribeButton.DETAILS)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 2)
        waitButton(TvSubscribeButton.UNSUBSCRIBE)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitButton(TvSubscribeButton.UNSUBSCRIBE)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitButton(TvSubscribeButton.SETTINGS)
        assertEquals(1, host.onMain { exitedLeft })
        // 进列表再上来: 落在上次那颗; 焦点不在这一排时名字照样写着
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-3")
        assertTrue(host.onMain { icons.all { panel.buttons.labelShown(it) } })
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitButton(TvSubscribeButton.SETTINGS)
    }

    @Test
    fun `the buttons land on the one the page hands back after it was rebuilt`() {
        val focused = mutableListOf<TvSubscribeButton>()
        host.onMain { panel.buttons.onFocused = { focused += it } }
        enterHero(0)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitButton(TvSubscribeButton.VERSION)
        // 页面记下聚焦到的那颗 (存进页面状态, 跨导航保存)
        host.waitUntil("报给页面") { focused.lastOrNull() == TvSubscribeButton.VERSION }
        // 从详情页返回、页面重建: 新的一排拿回存着的那颗, 进页落点回到它
        host.onMain {
            panel.buttons.lastFocused = TvSubscribeButton.DETAILS
            panel.focusButtons(instant = true)
        }
        waitButton(TvSubscribeButton.DETAILS)
    }

    @Test
    fun `down from the buttons enters the list and up from its top returns to the buttons`() {
        enterHero(0)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-3")
        // 说明拿不到焦点: 跳过
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-2")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-1")
        // 最后一行再按下吞掉
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-1")
        press(KeyEvent.KEYCODE_DPAD_UP, 2)
        waitRow("episode-3")
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitButton(TvSubscribeButton.PLAY)
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitButton(TvSubscribeButton.PLAY)
    }

    @Test
    fun `a list with only a message still takes focus and flips`() {
        host.onMain { panel.panel.setContent(listOf(TvSubscribePanelRow.Message("empty", "waiting", loading = false, focusable = true)), reset = true) }
        enterHero(0)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("empty")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitShown(1)
        waitRow("empty")
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitButton(TvSubscribeButton.PLAY)
    }

    @Test
    fun `the short last row enters the hero state the same way`() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 5)
        waitCard(5)
        // 下面那一行只有两张: 落到它的最后一张
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitCard(7)
        enterHero(7)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-3")
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitButton(TvSubscribeButton.PLAY)
        assertTrue(host.onMain { page.heroActive })
    }

    @Test
    fun `hidden buttons take no place and left and right skip them`() {
        enterHero(0)
        // 再藏起一颗 (详情): 不占位置, 左右跳过它
        host.onMain { panel.buttons.setShown(TvSubscribeButton.DETAILS, false) }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 3)
        waitButton(TvSubscribeButton.SETTINGS)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitButton(TvSubscribeButton.UNSUBSCRIBE)
        press(KeyEvent.KEYCODE_DPAD_LEFT, 2)
        waitButton(TvSubscribeButton.DOWNLOAD)
        // 交回的那颗藏起来了 (从列表上来): 落在播放
        host.onMain { panel.buttons.lastFocused = TvSubscribeButton.DETAILS }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-3")
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitButton(TvSubscribeButton.PLAY)
    }

    @Test
    fun `confirm on a button or a row hands it to the page and a disabled button does nothing`() {
        enterHero(0)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("按钮交给页面") { clicks == listOf(TvSubscribeButton.PLAY) }
        // 订阅设置在这里设成按不了: 照样能聚焦, 按了没反应 (播放 → 订阅版本 → 下载 → 详情 → 订阅设置)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 4)
        waitButton(TvSubscribeButton.SETTINGS)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitButton(TvSubscribeButton.UNSUBSCRIBE)
        assertEquals(listOf(TvSubscribeButton.PLAY), host.onMain { clicks.toList() })
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-3")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-2")
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("行交给页面") { actions == listOf(TvSubscribePanelAction.Download(2)) }
    }

    @Test
    fun `new content keeps focus on the same row and a gone row moves focus nearby`() {
        enterHero(0)
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        waitRow("episode-2")
        // 进度变了: 同一行, 焦点不动
        host.onMain {
            val stuck = panelRows[2] as TvSubscribePanelRow.Line
            panel.panel.setContent(panelRows.toMutableList().also { it[2] = stuck.copy(cells = listOf(TvPanelCell("ep 2"), TvPanelCell("failed"))) }, reset = false)
        }
        waitRow("episode-2")
        // 那一行没了: 落到原位置往下最近的行
        host.onMain { panel.panel.setContent(panelRows.filter { it.key != "episode-2" }, reset = false) }
        waitRow("episode-1")
        // 换了番: 回第一行
        host.onMain { panel.panel.setContent(panelRows, reset = true) }
        waitRow("episode-3")
    }

    @Test
    fun `a content update that lands before the list lays out leaves the focused row where it is`() {
        val many = (1..8).map { TvSubscribePanelRow.Line("row-$it", listOf(TvPanelCell("ep $it")), TvSubscribePanelAction.Play(it)) }
        host.onMain { panel.panel.setContent(many, reset = true) }
        enterHero(0)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("row-1")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("row-2")
        host.waitUntil("列表停稳") { panel.panel.listScrollIdle() }
        val top = host.onMain { panel.panel.focusedRowTop() }
        // 下载进度一变页面就推一遍内容 (行键不变); 宿主在 Compose 里时, 列表的重排要等 Compose 下一次排版, 画之前那一下来的时候列表还没排:
        // 这里推完当场派一次「画之前」, 不排版, 照这个先后来
        val updated = many.map { it.copy(cells = listOf(TvPanelCell("ep " + it.key.removePrefix("row-")), TvPanelCell("updated"))) }
        host.onMain {
            panel.panel.setContent(updated, reset = false)
            page.viewTreeObserver.dispatchOnPreDraw()
        }
        host.waitUntil("列表停稳") { panel.panel.listScrollIdle() }
        waitRow("row-2")
        assertEquals(top, host.onMain { panel.panel.focusedRowTop() }, "焦点那一行被挪了位置 (跳了一下)")
    }

    @Test
    fun `going up through rows scrolled off the top moves one row at a time and stops clear of the fade`() {
        val many = (1..20).map { TvSubscribePanelRow.Line("row-$it", listOf(TvPanelCell("ep $it")), TvSubscribePanelAction.Play(it)) }
        host.onMain { panel.panel.setContent(many, reset = true) }
        enterHero(0)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("row-1")
        press(KeyEvent.KEYCODE_DPAD_DOWN, 19)
        waitRow("row-20")
        // 焦点在第 i+1 行 (下标 i): 上面那行滚出去了也还排着, 送焦时平滑滚过去, 不先跳到那一行
        for (i in 19 downTo 1) {
            assertTrue(host.onMain { panel.panel.isRowLaidOut(i - 1) }, "第 $i 行应当排着")
            press(KeyEvent.KEYCODE_DPAD_UP)
            waitRow("row-$i")
            if (i > 1) {
                host.waitUntil("列表停稳") { panel.panel.listScrollIdle() }
                val top = host.onMain { panel.panel.focusedRowTop() ?: -1 }
                val margin = host.onMain { panel.panel.focusMarginForTest }
                assertTrue(top >= margin - 1, "第 $i 行停在上缘渐隐外: top=$top margin=$margin")
            }
        }
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitButton(TvSubscribeButton.PLAY)
    }

    @Test
    fun `when the rows just fit going down to the last one leaves the list where it is`() {
        enterHero(0)
        // 正好放得下的行数: 末一行的底离列表底边留着那一截
        val fit = host.onMain {
            val row = panel.panel.rowHeightForTest()
            (panel.panel.height - panel.panel.lastRowSafeForTest) / row
        }
        assertTrue(fit >= 2, "列表至少放得下两行: $fit")
        val rows = (1..fit).map { TvSubscribePanelRow.Line("fit-$it", listOf(TvPanelCell("ep $it")), TvSubscribePanelAction.Play(it)) }
        host.onMain { panel.panel.setContent(rows, reset = true) }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("fit-1")
        press(KeyEvent.KEYCODE_DPAD_DOWN, fit - 1)
        waitRow("fit-$fit")
        host.waitUntil("列表停稳") { panel.panel.listScrollIdle() }
        // 第一行没被推进上缘的渐隐
        assertEquals(0, host.onMain { panel.panel.listScrollOffset() })
    }

    @Test
    fun `leaving the hero state with focus in the buttons or the list returns focus to the card`() {
        enterHero(0)
        host.onMain { page.setHeroActive(false) }
        host.waitUntil("退出了 hero 态") { !page.heroActive }
        waitCard(0)
        assertFalse(host.onMain { panel.hasFocus })

        enterHero(0)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitRow("episode-3")
        host.onMain { page.setHeroActive(false) }
        host.waitUntil("退出了 hero 态") { !page.heroActive }
        waitCard(0)
        assertFalse(host.onMain { panel.hasFocus })
    }
}
