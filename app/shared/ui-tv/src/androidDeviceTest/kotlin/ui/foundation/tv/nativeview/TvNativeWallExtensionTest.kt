/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 海报墙的扩展 ([TvNativeWallExtension]) 挂在两种墙上, 墙对它做的事一样: 视图量好排好、每帧都跟、进出 hero 态告诉它; hero 态里聚焦卡上的上下键 /
 * 确认键先给扩展, 扩展接了墙就不换行、不进详情页; 焦点在扩展里时方向键给扩展; 焦点进出时告诉扩展, 扩展要按住聚焦态时那张卡一直画成聚焦态,
 * 送回卡上接得上; 扩展退出 hero 态.
 * 网格页另测墙不动、换成海报的 hero 态: 卡片墙原地淡没, 海报画聚焦那张, 左右翻只换海报 (跨行), 退出时墙挪到翻到的那张.
 */
class TvNativeWallExtensionTest {
    private val host = TvNativeTestHost()
    private val scope = MainScope()
    private lateinit var extension: TestExtension

    /** 页面外的一个落点 (代替侧边栏) */
    private lateinit var outside: View

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            extension = TestExtension(host.activity)
            outside = View(host.activity).apply { isFocusable = true }
            host.root.addView(outside, FrameLayout.LayoutParams(10, 10))
        }
    }

    @AfterTest
    fun tearDown() {
        host.onMain { scope.cancel() }
        host.close()
    }

    private fun press(keyCode: Int, times: Int = 1) = repeat(times) { host.press(keyCode) }

    private fun waitInside(inside: Boolean) =
        host.waitUntil(if (inside) "焦点进了扩展" else "焦点离开扩展") { extension.inside == inside && extension.box.isFocused == inside }

    // ---- 网格页 ----

    private lateinit var page: TvNativeGridPageView
    private val pageClicks = mutableListOf<Int>()
    private val pageFocused = mutableListOf<Int>()

    private fun setUpGrid(poster: Boolean = false) {
        host.onMain {
            page = TvNativeGridPageView(host.activity, host.sketch, scope, testWallStyle(), testGridPageMetrics(), testHeroTextStyle())
            page.transitions = false
            page.animatedScroll = false
            if (poster) page.heroPosterTopPx = 40
            page.listener = object : TvNativeGridPageListener {
                override fun onFocused(index: Int) {
                    pageFocused += index
                }
                override fun onClick(index: Int) {
                    pageClicks += index
                }

                override fun onTopRowUp(): Boolean = false
                override fun onHeroActiveChanged(active: Boolean) = Unit
                override fun onToneChanged(tone: Float) = Unit
                override fun onScrollingChanged(scrolling: Boolean) = Unit
                override fun onGridFocusChanged(hasFocus: Boolean) = Unit
                override fun onFocusParkedChanged(parked: Boolean) = Unit
            }
            page.addExtension(extension)
            host.root.addView(page, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            page.showGrid(0, direction = 0, animated = false)
            page.setCards(0, testCards(24))
        }
        host.waitUntil("卡片排出来") { (page.grid?.childCount ?: 0) > 0 }
    }

    /** 焦点所在的那张 (在主线程上读, 用在 waitUntil 里). */
    private fun gridFocused(): Int? {
        val grid = page.grid ?: return null
        return grid.focusedChild?.let { grid.getChildAdapterPosition(it) }
    }

    private fun focusGridCard(index: Int) {
        host.onMain { page.focusItem(index) }
        host.waitUntil("焦点到第 $index 张") { gridFocused() == index }
    }

    @Test
    fun `grid hero keys go to the extension and focus inside it holds the card look`() {
        setUpGrid()
        assertTrue(host.onMain { extension.box.isLaidOut && extension.frames > 0 })
        focusGridCard(7)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("进了 hero 态") { page.heroActive }

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitInside(true)
        assertEquals(7, host.onMain { page.grid?.cards?.heldFocusIndex })
        // 焦点在扩展里: 方向键给扩展 (左右它吞掉, 按上它送回卡上)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_LEFT), host.onMain { extension.keys.toList() })
        assertTrue(host.onMain { extension.box.isFocused })
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitInside(false)
        host.waitUntil("回到那张卡") { gridFocused() == 7 }
        assertTrue(host.onMain { page.heroActive })

        // hero 态里按确定: 扩展接走, 不交给页面进详情页
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitInside(true)
        assertEquals(1, host.onMain { extension.heroConfirms })
        assertEquals(emptyList(), host.onMain { pageClicks.toList() })
        // 扩展退出 hero 态
        host.onMain { extension.wall?.exitHero() }
        host.waitUntil("退出了 hero 态") { !page.heroActive }
        assertEquals(listOf(true, false), host.onMain { extension.heroChanges.toList() })
    }

    @Test
    fun `grid poster hero fades the wall in place and flips only the poster`() {
        setUpGrid(poster = true)
        focusGridCard(7)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("进了 hero 态") { page.heroActive }
        host.waitUntil("墙淡没、海报画第 7 张") { posterShows(7) && page.wallAlpha == 0f }
        // 墙不动: 不平移, 焦点还在原来那张上
        host.onMain {
            assertEquals(0f, page.grid!!.translationY)
            assertEquals(0f, gridCard(7)!!.translationX)
        }
        // 只换海报, 墙不动; 跨行接着换, 两头不动
        assertTrue(host.onMain { page.flipHero(1) })
        host.waitUntil("海报换到第 8 张") { posterShows(8) }
        assertEquals(7, gridFocused())
        host.onMain { repeat(4) { page.flipHero(1) } }
        host.waitUntil("跨到下一行行首") { posterShows(12) }
        host.onMain { page.flipHero(-1) }
        host.waitUntil("回到上一行行尾") { posterShows(11) }
        assertEquals(7, gridFocused())
        host.onMain { repeat(11) { page.flipHero(-1) } }
        host.waitUntil("到头") { posterShows(0) }
        assertFalse(host.onMain { page.flipHero(-1) })
        // 退回卡片墙: 墙当场挪到海报那张、焦点跟过去, 再淡回来
        host.onMain { page.flipHero(1) }
        host.onMain { page.setHeroActive(false, animated = false) }
        host.waitUntil("落在换到的那张") { gridFocused() == 1 && page.wallAlpha == 1f && page.heroPoster?.visibility != View.VISIBLE }
    }

    @Test
    fun `grid poster hero flips past the end onto another grid behind the faded wall`() {
        setUpGrid(poster = true)
        focusGridCard(23)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("进了 hero 态") { page.heroActive }
        host.waitUntil("海报画最后一张") { posterShows(23) && page.wallAlpha == 0f }
        assertFalse(host.onMain { page.flipHero(1) })
        // 页面换到另一份网格的第一张: 墙看不见, 背后换, 海报跟上, 卡到了报一次聚焦
        host.onMain {
            pageFocused.clear()
            assertTrue(page.flipHeroTo(1, 0))
            page.showGrid(1, direction = 1, animated = false)
            page.setCards(1, testCards(5, prefix = "乙"))
        }
        host.waitUntil("海报换到另一份的第一张") { page.currentKey == 1 && posterShows(0) }
        assertEquals(listOf(0), host.onMain { pageFocused.toList() })
        assertEquals(0f, host.onMain { page.wallAlpha })
        assertTrue(host.onMain { page.heroActive })
        // 往回翻过头: 落在原来那份的最后一张
        host.onMain {
            assertTrue(page.flipHeroTo(0, 23))
            page.showGrid(0, direction = -1, animated = false)
            page.setCards(0, testCards(24))
        }
        host.waitUntil("回到原来那份的最后一张") { page.currentKey == 0 && posterShows(23) }
        // 退回卡片墙: 墙停在翻到的那张; 扩展把焦点送回卡上 (订阅页 hero 态里焦点一直在扩展里, 换网格时卡上没有焦点) 就落在它上面
        host.onMain { page.setHeroActive(false, animated = false) }
        assertEquals(23, host.onMain { page.grid?.selectedPosition })
        host.onMain { page.focusCurrentCard() }
        host.waitUntil("落在翻到的那张") { gridFocused() == 23 && page.wallAlpha == 1f }
        // 不在 hero 态时不认
        assertFalse(host.onMain { page.flipHeroTo(1, 0) })
    }

    @Test
    fun `grid poster hero fades the poster through the card dim and keeps the view opaque`() {
        setUpGrid(poster = true)
        host.onMain { page.transitions = true }
        focusGridCard(7)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        // 淡入途中: 卡自己淡 (dim), 视图不半透明 —— 半透明的视图先画进自己大小的离屏层, 聚焦放大伸出去的那截与投影都被裁掉
        host.waitUntil("海报淡入途中") { page.heroPoster?.let { it.visibility == View.VISIBLE && it.dim > 0f && it.dim < 1f } == true }
        host.onMain { assertEquals(1f, page.heroPoster!!.alpha) }
        host.waitUntil("海报淡满") { page.heroPoster?.dim == 1f }
        host.onMain { assertEquals(1f, page.heroPoster!!.alpha) }
    }

    /** 第 [index] 张卡 (在主线程上读, 用在 waitUntil 里). */
    private fun gridCard(index: Int): TvNativeCardView? = page.grid?.findViewHolderForAdapterPosition(index)?.itemView as? TvNativeCardView

    /** hero 的海报画的是第 [index] 张 (画成聚焦态, 看得见) */
    private fun posterShows(index: Int): Boolean {
        val poster = page.heroPoster ?: return false
        return page.heroPosterIndex == index && poster.visibility == View.VISIBLE && poster.focusLookHeld &&
            poster.contentDescription == page.grid?.cards?.cardAt(index)?.title
    }

    // ---- 行式海报墙 ----

    private lateinit var wall: TvNativeRowWallView
    private val wallClicks = mutableListOf<Pair<String, Int>>()

    private fun setUpRows() {
        host.onMain {
            val style = testWallStyle()
            wall = TvNativeRowWallView(host.activity, host.sketch, scope, style, testExploreMetrics(style).copy(spacerPx = 0), testHeroTextStyle(), testTextStyle(32f, 44))
            wall.transitions = false
            wall.animatedScroll = false
            wall.hideRowsBelowInHero = true
            wall.openFocusesWall = false
            wall.rowListener = object : TvNativeRowWallListener {
                override fun onCardFocused(rowKey: String, index: Int, column: Int) = Unit
                override fun onCardClick(rowKey: String, index: Int) {
                    wallClicks += rowKey to index
                }

                override fun onCardLongPress(rowKey: String, index: Int, anchor: Rect) = Unit
                override fun onBindCard(rowKey: String, index: Int) = Unit
                override fun onExitLeft() = Unit
                override fun onHeroActiveChanged(active: Boolean) = Unit
                override fun onCardAreaFocusChanged(hasFocus: Boolean) = Unit
                override fun onToneChanged(tone: Float, splitY: Float) = Unit
                override fun onScrollingChanged(scrolling: Boolean) = Unit
            }
            wall.setItems(
                listOf(
                    TvNativeExploreItem.Row(ROW_A, testCards(8, "a")),
                    TvNativeExploreItem.Row(ROW_B, testCards(8, "b")),
                ),
            )
            wall.addExtension(extension)
            host.root.addView(wall, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        host.waitUntil("页面排好") { wall.isLaidOut }
        host.onMain { wall.requestFocus() }
        waitWallCard(ROW_A, 0)
    }

    private fun waitWallCard(rowKey: String, index: Int) =
        host.waitUntil("焦点到 $rowKey 第 $index 张") { wall.cardAreaHasFocus && wall.focusedRowKey == rowKey && wall.focusedCardIndex == index }

    @Test
    fun `row wall hero keys go to the extension and focus returns to the card`() {
        setUpRows()
        assertTrue(host.onMain { extension.box.isLaidOut && extension.frames > 0 })
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitWallCard(ROW_A, 1)
        // 卡片墙上的上下照常换行
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitWallCard(ROW_B, 1)
        assertFalse(host.onMain { extension.inside })
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("进了 hero 态") { wall.heroActive }

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitInside(true)
        assertFalse(host.onMain { wall.cardAreaHasFocus })
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_RIGHT), host.onMain { extension.keys.toList() })
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitInside(false)
        waitWallCard(ROW_B, 1)

        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitInside(true)
        assertEquals(1, host.onMain { extension.heroConfirms })
        assertEquals(emptyList(), host.onMain { wallClicks.toList() })
        // 焦点离开墙 (去侧边栏): 告诉扩展
        host.onMain { outside.requestFocus() }
        waitInside(false)
        host.onMain { extension.wall?.exitHero() }
        host.waitUntil("退出了 hero 态") { !wall.heroActive }
        assertEquals(listOf(true, false), host.onMain { extension.heroChanges.toList() })
    }

    private companion object {
        const val ROW_A = "row-a"
        const val ROW_B = "row-b"
    }
}

/** 测试用的扩展: 一块能聚焦的方块, 记下墙给它的回调. hero 态里按下 / 按确定把焦点拿进来, 里面按上送回卡上, 其余方向键吞掉. */
private class TestExtension(context: Context) : TvNativeWallExtension {
    val box = View(context).apply { isFocusable = true }
    override val views: List<View> = listOf(box)

    var wall: TvNativeWallHost? = null
    var frames = 0
    var heroConfirms = 0
    var inside = false
    val keys = mutableListOf<Int>()
    val heroChanges = mutableListOf<Boolean>()

    override fun onAttach(wall: TvNativeWallHost) {
        this.wall = wall
    }

    override fun onMeasure(wall: TvNativeWallHost) {
        box.measure(MeasureSpec.makeMeasureSpec(200, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY))
    }

    override fun onLayout(wall: TvNativeWallHost) {
        val top = wall.pageHeightPx - 200
        box.layout(wall.cardsStartPx, top, wall.cardsStartPx + box.measuredWidth, top + box.measuredHeight)
    }

    override fun onFrame(wall: TvNativeWallHost) {
        frames++
    }

    override fun onHeroActiveChanged(wall: TvNativeWallHost, active: Boolean) {
        heroChanges += active
    }

    override fun onKey(wall: TvNativeWallHost, focused: View, keyCode: Int): Boolean {
        keys += keyCode
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) wall.focusCurrentCard()
        return true
    }

    override fun onHeroVerticalKey(wall: TvNativeWallHost, down: Boolean): Boolean {
        if (down) box.requestFocus()
        return true
    }

    override fun onHeroConfirm(wall: TvNativeWallHost): Boolean {
        heroConfirms++
        box.requestFocus()
        return true
    }

    override fun onFocusInside(wall: TvNativeWallHost, inside: Boolean) {
        this.inside = inside
        wall.holdCardLook(inside)
    }
}

/** 1080p 的网格页几何 (6 列, hero 线在网格顶线下 400). */
internal fun testGridPageMetrics(heroLinePx: Int = 400): TvNativeGridPageMetrics = TvNativeGridPageMetrics(
    pageWidthPx = 1920,
    pageHeightPx = 1080,
    gridTopPx = 120,
    grid = TvNativeGridMetrics(
        columns = 6,
        startPx = 128,
        endPx = 48,
        topBleedPx = 0,
        bottomBleedPx = 0,
        endMarginPx = 60,
        heroLinePx = heroLinePx,
        fadeDistancePx = 128f,
    ),
    backdropWidthPx = 1344,
    backdropHeightPx = 756,
    heroLeftPx = 128,
    heroTopPx = 120,
    heroWidthPx = 900,
    heroHeightPx = 300,
    titleWidthPx = 900,
    summaryWidthPx = 800,
)
