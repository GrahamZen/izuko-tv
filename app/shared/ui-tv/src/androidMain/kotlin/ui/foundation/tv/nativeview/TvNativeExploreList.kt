/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PointF
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Immutable
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.github.panpf.sketch.Sketch
import me.him188.ani.app.ui.foundation.focus.TvScrollSpring
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * 探索页海报墙: 顶上是热门轮播; 焦点一进卡片区, 整页往上滚, 第一行也停在屏幕正中, 轮播跟着上移、
 * 还露着一截 (照 Apple TV 首页, 见 [tvNativeCarouselShift]) —— 卡片区是按组分段的「海报 + 番名」行: 继续观看一行, 每组推荐一行 (12 张; 没登录时
 * 那一组「推荐」两百条按屏上完整放得下的张数切成几行, 不横滑), 组间一行标题. 行横滑不循环, 焦点停在正中那一列、整行从它底下滑过,
 * 到两头才靠边 (触屏平板按需挪, 见 [TvNativeStripFollow]). 纵向聚焦行尽量停在视口垂直正中 ([centeredScroll]).
 *
 * 列表结构: [hero 占位] + [继续观看标题, 继续观看行] + [各组: 标题, 行]. hero 占位是一段透明的空白, 轮播态列表停在顶上时它正好垫在轮播下面,
 * 第一组标题落在 hero 文字块 (连同轮播按钮) 下面; 进卡片区时它随列表滚上去, 轮播的文字与背景图跟着上移 (不变透明、不模糊、不压暗; 背景图多挪一截,
 * 见 [tvNativeCarouselShift]) —— 轮播的进退就是一次列表滚动, 与卡片同一条 spring.
 *
 * hero 态 (卡片上按确定): 背景与轮播文字换成聚焦卡、回到 hero 的位置, 聚焦行的组标题落到 hero 简介块下沿那条线上 ([heroScroll]),
 * 上面的项越线淡出; 再按确定放大进详情页.
 */

/**
 * 聚焦的 [rowKey] 那一行在换数据 ([oldItems] → [newItems]) 后没了, 焦点交给哪一行: 旧列表里它下面第一条还在的行 (顶上来占它位置的那条),
 * 下面都没了就上面最近的一条; 一行都不剩时 null.
 */
internal fun tvNativeReplacementRow(oldItems: List<TvNativeExploreItem>, newItems: List<TvNativeExploreItem>, rowKey: String): String? {
    val at = oldItems.indexOfFirst { it.key == rowKey }
    if (at < 0) return null
    val remaining = newItems.mapTo(HashSet()) { it.key }
    val below = oldItems.subList(at + 1, oldItems.size).asSequence()
    val above = oldItems.subList(0, at).asReversed().asSequence()
    return (below + above).firstOrNull { it is TvNativeExploreItem.Row && it.key in remaining }?.key
}

/**
 * 纵向列表每一项的高度 (px): 行 = 海报 + 两行番名 + 行距 (横版行是 [TvNativeExploreMetrics.wideRowPx], 横版卡比竖海报矮), 组标题定高,
 * hero 占位 = 轮播态下卡片区顶线到首组标题的距离.
 */
internal fun TvNativeExploreMetrics.heightOf(item: TvNativeExploreItem): Int = when (item) {
    is TvNativeExploreItem.Spacer -> spacerPx
    is TvNativeExploreItem.Header -> headerPx
    is TvNativeExploreItem.Row -> if (item.wide && wideRowPx > 0) wideRowPx else rowPx
}

/** 第 [index] 项的顶离列表内容顶多远 (px). */
internal fun TvNativeExploreMetrics.itemTop(items: List<TvNativeExploreItem>, index: Int): Int {
    var top = 0
    for (i in 0 until index.coerceAtMost(items.size)) top += heightOf(items[i])
    return top
}

/**
 * 聚焦第 [index] 行时列表该滚到哪 (px, 从列表内容顶算起): 行停在视口垂直正中 —— 同 Apple TV 首页, 焦点尽量在屏幕中间, 第一行也一样
 * (上面的热门轮播还露着一截, 见 [tvNativeCarouselShift]). 两头放不到正中就贴边: 不少于 0 (列表顶), 不多于"末行番名底边离视口底
 * [TvNativeExploreMetrics.endMarginPx]" 那一处.
 *
 * 停位只由聚焦行决定, 不看列表现在停在哪: 从详情页返回整页重建、分页迟到往头部插项、连按时目标跑在滚动前面,
 * 各条路径算出来的都是同一个位置, 不会先被拉到别处再滚回来.
 */
internal fun TvNativeExploreMetrics.centeredScroll(items: List<TvNativeExploreItem>, index: Int): Int {
    val rowHeight = (items.getOrNull(index)?.let(::heightOf) ?: rowPx) - rowGapPx
    val centered = itemTop(items, index) + rowHeight / 2 - viewportPx / 2
    return centered.coerceAtMost(wallEndScroll(items)).coerceAtLeast(0)
}

/** 卡片墙最远滚到哪: 末行番名底边离视口底 [TvNativeExploreMetrics.endMarginPx]. 列表末尾补的空白只给 hero 态的停位用. */
internal fun TvNativeExploreMetrics.wallEndScroll(items: List<TvNativeExploreItem>): Int =
    (itemTop(items, items.size) - rowGapPx + endMarginPx - viewportPx).coerceAtLeast(0)

/**
 * hero 态聚焦第 [index] 行时列表该滚到哪: 这一行的组标题位置落在 hero 线 [TvNativeExploreMetrics.heroHeaderTopPx] 上 (hero 简介块下沿),
 * 行紧跟在下面; 没有组标题的行 (同组第二行起) 上一行越线淡出. 开头滚不到 (负数) 就停在顶, 差的那截见 [heroShortfall].
 */
internal fun TvNativeExploreMetrics.heroScroll(items: List<TvNativeExploreItem>, index: Int): Int =
    (itemTop(items, index) - headerPx - heroHeaderTopPx).coerceAtLeast(0)

/**
 * hero 态聚焦第 [index] 行时滚不到 hero 线的那截 (px, ≥ 0): 列表上面没有顶部区域的占位时开头几行停在顶也还在 hero 线之上,
 * 由列表整片往下推这么多补上. 有轮播占位的探索页恒 0.
 */
internal fun TvNativeExploreMetrics.heroShortfall(items: List<TvNativeExploreItem>, index: Int): Int =
    (headerPx + heroHeaderTopPx - itemTop(items, index)).coerceAtLeast(0)

/**
 * 热门轮播的背景图此刻往上挪了多少 (px), 照 Apple TV 首页的 hero: 跟着列表一起滚, 再按进度额外上移 [overhangPx] —— 进度 = 列表滚过的量 /
 * 第一行居中时的量 [firstRowStopPx], 到 1 为止. [overhangPx] 是背景图比 hero 占位长出去的那一截 (压在第一组标题与海报上面): 第一行居中时
 * 正好挪完, 图的下缘 (羽化到底色) 停在第一组标题上沿, 第一行整个落在底色上; 再往下翻就与列表同步滚出屏.
 * 轮播的文字不多挪这一截, 与列表 1:1.
 */
internal fun tvNativeCarouselShift(scrolledPx: Float, firstRowStopPx: Int, overhangPx: Int): Float {
    val progress = if (firstRowStopPx > 0) (scrolledPx / firstRowStopPx).coerceIn(0f, 1f) else 1f
    return scrolledPx + overhangPx * progress
}

/**
 * 探索页海报墙的纵向列表: RecyclerView (纵向 LinearLayoutManager), 项为 [TvNativeExploreItem]. 焦点换行时**不让框架自动滚**
 * (requestChildRectangleOnScreen 一律不滚), 停位按定高公式算好 ([centeredScroll] / [heroScroll]), 用 [TvNativeSpringScroll] 按像素距离滚
 * ([scrollToStop]), 与页面其余滚动同一组 spring.
 *
 * 视口上下各多排一屏 ([TvNativeExploreMetrics.viewportPx]): 连按上下键时目标行已经排好, 焦点当场给得出去.
 * 横滑行共用一个卡片回收池.
 */
@SuppressLint("ViewConstructor", "NotifyDataSetChanged")
class TvNativeExploreList(
    context: Context,
    private val sketch: Sketch,
    style: TvNativeWallStyle,
    metrics: TvNativeExploreMetrics,
    private val headerStyle: TvNativeTextStyle,
) : RecyclerView(context) {
    var style: TvNativeWallStyle = style
        private set
    var metrics: TvNativeExploreMetrics = metrics
        private set

    /** 横版行 ([TvNativeExploreItem.Row.wide]) 的卡片样式 (同 [style] 一样高、按 16:9 加宽); null = 横版行照竖海报画. 见 [update]. */
    var wideStyle: TvNativeWallStyle? = null
        private set

    private val cardPool = RecycledViewPool().apply { setMaxRecycledViews(TV_NATIVE_CARD_VIEW_TYPE, TV_NATIVE_EXPLORE_CARD_POOL) }

    /** 横版行的卡另放一个池: 卡片视图的尺寸建的时候就定了, 不能和竖的混着复用 */
    private val wideCardPool = RecycledViewPool().apply { setMaxRecycledViews(TV_NATIVE_CARD_VIEW_TYPE, TV_NATIVE_EXPLORE_WIDE_CARD_POOL) }
    private val lm = ListLayoutManager(context)
    val scroll = TvNativeSpringScroll()

    var items: List<TvNativeExploreItem> = emptyList()
        private set

    /** 各行记住的行首 (回收重绑时恢复横向位置), 按行键. */
    val rowLeftIndex = HashMap<String, Int>()

    /** 记下 [row] 此刻的行首. */
    private fun rememberRowPlace(key: String, row: TvNativeRowView) {
        rowLeftIndex[key] = row.leftIndex()
    }

    /**
     * 屏上各行此刻的行首写进 [rowLeftIndex]: 手指拖过的行不经焦点挪动, 平时只在回收 / 换绑时记. 按触屏的规矩走时 ([freeTouchScroll])
     * 才做 —— 遥控器下各行的行首由焦点挪动记账, 那里记的是挪到位之后的.
     */
    fun syncBoundRowLeftIndex() {
        if (!freeTouchScroll) return
        for (i in 0 until childCount) {
            val row = getChildAt(i) as? TvNativeRowView ?: continue
            (row.tag as? String)?.let { rememberRowPlace(it, row) }
        }
    }

    /** 横滑行钉死锚点 ([TvNativeStripFollow.Anchor]). 建行时定, 在有行之前设 (宿主改了就整块重建). */
    var fixedAnchor: Boolean = false

    /** 焦点左右走时各横滑行怎么跟. */
    val rowFollow: TvNativeStripFollow get() = if (fixedAnchor) TvNativeStripFollow.Anchor else TvNativeStripFollow.default()

    /** 各行的卡片事件 (页面实现, 带上行键). */
    var cardListener: ((row: String) -> TvNativeCardListener)? = null

    /** 卡片被绑定 (分页的访问提示: 页面据此触发继续观看分页往后取). */
    var onBindCard: ((row: String, index: Int) -> Unit)? = null

    /** 行绑定 / 滚动 / 布局后调, 页面据此重算各项的淡化 (hero 态越线淡没). */
    var onItemsMoved: (() -> Unit)? = null

    /**
     * 按下点 (屏幕坐标) 落在这里返回 true 时整个手势不归列表, 交给叠在下面的视图 (列表整页大、叠在 hero 按钮之上).
     * 只在触屏设备上给 (见 TvNativeExploreView.touchInput), 电视上为 null.
     */
    var touchPassThrough: ((rawX: Float, rawY: Float) -> Boolean)? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && touchPassThrough?.invoke(ev.rawX, ev.rawY) == true) return false
        return super.dispatchTouchEvent(ev)
    }

    private val scrollSpeed = TvNativeScrollSpeed().also { addOnScrollListener(it) }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            pullAtDown = touchPullPx
            downOnRow = if (TvNativeTouchScroll.enabled && findChildViewUnder(e.x, e.y) is TvNativeRowView) PointF(e.rawX, e.rawY) else null
        }
        val caught = freeTouchScroll && stopScrollOnTouchDown(e, scrollSpeed)
        if (e.actionMasked == MotionEvent.ACTION_MOVE && scrollState != SCROLL_STATE_DRAGGING && sidewaysOnRow(e)) return false
        return inDragFrame(e) { super.onInterceptTouchEvent(it) } || caught
    }

    /** 这一下按在横滑行上时按下点 (屏幕坐标), 否则 null (见 [sidewaysOnRow]). */
    private var downOnRow: PointF? = null

    /**
     * 按在横滑行上、手指横着挪得不比竖着少: 这一下留给那一行 (行过触摸阈值时自己拦住外面, 见 TvNativeTouchScroll 的方向锁), 本列表不接 ——
     * 一个移动事件里横竖都过了触摸阈值时, 本列表先看到、照 RecyclerView 的判法 (竖着过了阈值就接) 会抢在那一行之前.
     */
    private fun sidewaysOnRow(e: MotionEvent): Boolean {
        val from = downOnRow ?: return false
        return abs(e.rawX - from.x) >= abs(e.rawY - from.y)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) pullAtDown = touchPullPx
        return inDragFrame(e) { super.onTouchEvent(it) }
    }

    /** 这一下按下时拉过头的量 (见 [inDragFrame]). */
    private var pullAtDown = 0f

    /**
     * 拉过头时本列表整片真挪 (见 [touchPullPx]), 拖动的手势照它算会自己抵消: 手指往下拖一截, 列表跟着往下挪一截, 下一个事件里手指在列表里看着没动,
     * 慢慢拖就成了「挪一截、停一下」交替地抖. 算拖动时把这一下手势里列表自己挪的量加回去 (按下那一刻的位置为准); 子视图的点按照常用列表里的坐标.
     */
    private inline fun inDragFrame(e: MotionEvent, block: (MotionEvent) -> Boolean): Boolean {
        val shift = touchPullPx - pullAtDown
        if (shift == 0f) return block(e)
        e.offsetLocation(0f, shift)
        try {
            return block(e)
        } finally {
            e.offsetLocation(0f, -shift)
        }
    }

    /** 手指拖完松手时的竖向速度 (见 [fling]); 页面停稳就近停时取走 ([takeTouchFlingVelocity]). */
    private var touchFlingVelocity = 0

    /**
     * 平板模式拉过头时内容此刻挪了多少 (px, 橡皮筋之后; 顶上那头拉开为正, 见 TvNativeTouchScroll). 本列表整片真挪这么多 (叠在 [heroShiftY] 上,
     * 停在停靠位上时点击与框的位置跟着走); 变了就调 [onTouchPull].
     */
    var touchPullPx: Float = 0f
        private set

    /** 拉过头的量变了 (每帧): 页面据此让顶部区域跟着动 (见 TvNativeExploreView). */
    var onTouchPull: (() -> Unit)? = null

    /** 顶上那头的停靠位 (px, 0 = 没有): 页面按此刻能不能拉出大图给 (见 TvNativeExploreView 与 TvPadHeroGeometry 的「往下拉出大图」). */
    var touchDetentPx: Float = 0f

    /** 整片往下推的量 (hero 态开头几行补位, 见 TvNativeRowWallView.shiftToStop); 拉过头的位移叠在它上面. */
    var heroShiftY: Float = 0f
        set(value) {
            field = value
            translationY = value + touchPullPx
        }

    private val touchScroll: TvNativeTouchScrollHandle

    /** 停在顶上的停靠位上 (大图状态). */
    val touchRestingOnDetent: Boolean get() = touchScroll.restingOnStartDetent

    /** 顶上拉开着 (停靠位或半路) 就弹回去. */
    fun collapseTouchDetent() = touchScroll.collapseStart()

    /** 当场停到顶上的停靠位 (大图状态), 不弹; 此刻没有停靠位就不动. */
    fun restOnTouchDetent() = touchScroll.restOnStartDetent()

    /**
     * 按触屏的规矩走 (平板, 见 TvNativeRowWallView.touchMode): 手指拖完照惯性甩, 停在哪是哪; 手指拖 / 甩最远到卡片墙的末端 ([wallEndScroll]),
     * 末尾为 hero 停位补的空白进不去 (已经在那以下时只能往回拉). 程序滚动 (停位) 不受限. false 时见 [fling].
     */
    var freeTouchScroll: Boolean = false

    /** 这一段滚动是手指甩出去的惯性 (见 [freeTouchScroll]); 停下或程序接手滚动时清掉. */
    private var touchFling = false

    /** 这一下的滚动是手指带的 (拖着, 或拖完甩出去的惯性). */
    private val touchDriven: Boolean get() = freeTouchScroll && (scrollState == SCROLL_STATE_DRAGGING || touchFling)

    /**
     * 手指拖完甩出去 (只有触摸会进 SCROLL_STATE_DRAGGING): 按触屏的规矩走时照惯性滚 (见 [freeTouchScroll]; 拉过头松手、弹回时越过边界接着甩的
     * 那一下也算, 见 TvNativeTouchScroll); 否则不照惯性滚 —— 停在哪是哪, 常停在两行之间: 记下速度、当场停住, 由页面按它预判的落点就近停到一行
     * (见 TvNativeRowWallView.settleAfterTouch).
     */
    override fun fling(velocityX: Int, velocityY: Int): Boolean {
        if (freeTouchScroll) {
            touchFling = true
            // 没甩起来 (太慢) 就不算
            return super.fling(velocityX, velocityY).also { if (scrollState == SCROLL_STATE_IDLE) touchFling = false }
        }
        if (scrollState == SCROLL_STATE_DRAGGING) {
            touchFlingVelocity = velocityY
            return false
        }
        return super.fling(velocityX, velocityY)
    }

    /**
     * 按触屏的规矩走时手指拖到卡片墙的末端 ([wallEndScroll]) 就算到底 (同 [ListLayoutManager.scrollVerticallyBy] 里的限制): RecyclerView 据此
     * 让往回拖先收拉过头的那截 (见 TvNativeTouchScroll).
     */
    override fun canScrollVertically(direction: Int): Boolean {
        if (direction > 0 && freeTouchScroll && scrolledPx() >= metrics.wallEndScroll(items)) return false
        return super.canScrollVertically(direction)
    }

    override fun onScrollStateChanged(state: Int) {
        super.onScrollStateChanged(state)
        if (state == SCROLL_STATE_IDLE) touchFling = false
    }

    /** 横滑行被手指横着拖起来了 (页面据此按触屏的规矩把焦点停放, 见 TvNativeRowWallView.touchPark). */
    var onRowDragStart: (() -> Unit)? = null

    fun takeTouchFlingVelocity(): Int = touchFlingVelocity.also { touchFlingVelocity = 0 }

    /**
     * 远跳途中压住所有卡的聚焦效果. 屏上的行当场改; 回收缓存 / 回收池里的行 (远跳一路滚出去的那些) 重新上屏或重绑时照此补上 ——
     * 只改屏上的行的话, 按返回那一刻屏上的行放开时已经离屏, 回来时一直画成未聚焦.
     */
    var focusEffectSuppressed: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            for (i in 0 until childCount) (getChildAt(i) as? TvNativeRowView)?.let { it.cards.setFocusEffectSuppressed(it, value) }
        }

    /** 按触屏的规矩走时卡片墙上不画聚焦效果 (见 [TvNativeCardView.touchLookHidden]). 屏上的行当场改, 之后排出来 / 重新上屏的行补上. */
    var touchLookHidden: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            for (i in 0 until childCount) (getChildAt(i) as? TvNativeRowView)?.let { it.cards.setTouchLookHidden(it, value) }
        }

    /**
     * 没有焦点也画成聚焦态的那张 (行键, 下标; 见 [TvNativeCardAdapter.setFocusLookHeld]), null = 没有. 屏上的行当场改, 之后排出来 / 重新上屏的
     * 行绑定时补上.
     */
    var heldFocus: Pair<String, Int>? = null
        set(value) {
            if (field == value) return
            field = value
            for (i in 0 until childCount) (getChildAt(i) as? TvNativeRowView)?.let { applyHeldFocus(it) }
        }

    private fun applyHeldFocus(row: TvNativeRowView) {
        val held = heldFocus
        row.cards.setFocusLookHeld(row, if (held != null && held.first == row.tag) held.second else -1)
    }

    /** 焦点不在那一组时组标题的不透明度 (见 [TvNativeExploreHeaderView]); 1 = 不淡. */
    var headerIdleAlpha: Float = 1f
        set(value) {
            if (field == value) return
            field = value
            for (i in 0 until childCount) (getChildAt(i) as? TvNativeExploreHeaderView)?.idleAlpha = value
        }

    /** 全亮的那个组标题 (项键; null = 没有), 见 [setEmphasizedHeader]. */
    var emphasizedHeaderKey: String? = null
        private set

    /**
     * 焦点所在那一组的标题 [key] 全亮, 其余组标题淡一档 (null = 都淡). 屏上的标题 [animate] 时按卡片聚焦的节奏过渡;
     * 之后排出来 / 重新上屏的标题绑定时直接到位.
     */
    fun setEmphasizedHeader(key: String?, animate: Boolean) {
        if (emphasizedHeaderKey == key) return
        emphasizedHeaderKey = key
        val millis = if (animate) style.focusMillis else 0L
        for (i in 0 until childCount) {
            val header = getChildAt(i) as? TvNativeExploreHeaderView ?: continue
            header.setEmphasized(header.tag == key, millis)
        }
    }

    /** 回收缓存里原样拿回、或换绑到别的组的标题: 淡化档位与是否全亮当场对上. */
    private fun syncHeader(header: TvNativeExploreHeaderView) {
        header.idleAlpha = headerIdleAlpha
        header.setEmphasized(header.tag == emphasizedHeaderKey, 0L)
    }

    private val adapterImpl = Adapter()

    init {
        clipChildren = false
        clipToPadding = false
        itemAnimator = null
        overScrollMode = OVER_SCROLL_NEVER
        touchScroll = TvNativeTouchScroll.install(this, startDetent = { touchDetentPx }) { px ->
            touchPullPx = px
            translationY = heroShiftY + px
            onTouchPull?.invoke()
        }
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        layoutManager = lm
        adapter = adapterImpl
        setItemViewCacheSize(2)
        applyMetrics()
        addOnScrollListener(object : OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                onItemsMoved?.invoke()
            }
        })
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> onItemsMoved?.invoke() }
    }

    fun update(style: TvNativeWallStyle, metrics: TvNativeExploreMetrics, wideStyle: TvNativeWallStyle? = this.wideStyle) {
        val styleChanged = this.style != style || this.wideStyle != wideStyle
        val metricsChanged = this.metrics != metrics
        this.style = style
        this.wideStyle = wideStyle
        this.metrics = metrics
        if (metricsChanged) applyMetrics()
        if (styleChanged || metricsChanged) adapterImpl.notifyDataSetChanged()
    }

    private fun applyMetrics() {
        val m = metrics
        // 顶上出血一截 (离场行越过顶线继续上移), 末尾补一整屏: 任何一行的停位都滚得到
        setPadding(0, m.listTopBleedPx, 0, m.viewportPx + m.listBottomBleedPx)
        lm.extraPx = m.viewportPx
    }

    fun submit(items: List<TvNativeExploreItem>) {
        if (items == this.items) return
        // 同一行键换了横竖 (设置里换了「继续观看」): 行视图的样式建的时候就定了, 按结构变了整体刷新, 换一种视图
        val keysChanged = items.size != this.items.size ||
            items.indices.any { items[it].key != this.items[it].key || isWide(items[it]) != isWide(this.items[it]) }
        this.items = items
        if (keysChanged) {
            adapterImpl.notifyDataSetChanged()
        } else {
            // 结构没变只换内容 (推荐重算 / 分页到货): 按位置刷新, 已排好的行原地重绑
            for (i in items.indices) {
                val holder = findViewHolderForAdapterPosition(i)
                if (holder != null) adapterImpl.bindItem(holder, i) else adapterImpl.notifyItemChanged(i)
            }
        }
    }

    /** 行键 → 下标. */
    fun indexOfKey(key: String): Int = items.indexOfFirst { it.key == key }

    /** 这一项是横版行 (给了横版样式时才算). */
    private fun isWide(item: TvNativeExploreItem): Boolean = item is TvNativeExploreItem.Row && item.wide && wideStyle != null

    /** [rowKey] 那一行不进 hero 态、按确定直接交给页面 (横版行, 见 [TvNativeExploreItem.Row.wide]). */
    fun isDirect(rowKey: String): Boolean = items.firstOrNull { it.key == rowKey }?.let(::isWide) == true

    /** [rowKey] 那一行的卡片样式: 横版行是 [wideStyle], 其余 (连同找不到的) 是 [style]. */
    fun styleOfRow(rowKey: String): TvNativeWallStyle {
        val item = items.firstOrNull { it.key == rowKey } ?: return style
        return if (isWide(item)) wideStyle ?: style else style
    }

    /** [rowKey] 那一行屏上完整放得下几张 (见 [columnsOf]); 找不到这一行时照竖海报. 行首、聚焦卡在屏上第几列都按它算. */
    fun columnsOfRow(rowKey: String): Int {
        val item = items.firstOrNull { it.key == rowKey } as? TvNativeExploreItem.Row ?: return metrics.columns.coerceAtLeast(1)
        return columnsOf(item)
    }

    /** [item] 那一行屏上完整放得下几张: 竖海报照几何给的列数, 横版按它的卡宽算. */
    private fun columnsOf(item: TvNativeExploreItem.Row): Int {
        val wide = wideStyle?.takeIf { isWide(item) } ?: return metrics.columns.coerceAtLeast(1)
        return wideColumns(wide)
    }

    private fun wideColumns(wide: TvNativeWallStyle): Int {
        val m = metrics
        // 页面给了就照它: 卡宽按它铺满一排, 各项分别取整可能多出一两像素, 现算会少算一张
        if (m.wideColumns > 0) return m.wideColumns
        val step = wide.cardWidthPx + wide.columnSpacingPx
        return ((m.pageWidthPx + m.bleedLeftPx - m.rowStartPx - m.endPadPx + wide.columnSpacingPx) / step).coerceAtLeast(1)
    }

    /**
     * 横版行的行尾留白: 行宽 − 行首 − 屏上完整放得下的那几张横版卡. 行挪到底时最后一张贴在留白线上 (见 [TvNativeStripView]),
     * 留白这么取停下时卡片才贴在行首停靠线上. 横版卡宽按铺满整排定 (见 [TvNativeExploreMetrics.wideColumns]) 时它就是右边距
     * (差取整的一两像素); 排不满时多出来的那一截算进留白.
     */
    private fun wideEndPx(wide: TvNativeWallStyle): Int {
        val m = metrics
        val cardsPx = wideColumns(wide) * (wide.cardWidthPx + wide.columnSpacingPx) - wide.columnSpacingPx
        return (m.pageWidthPx + m.bleedLeftPx - m.rowStartPx - cardsPx).coerceAtLeast(0)
    }

    /** 此刻滚过了多少像素 (各项定高, 由第一个排出来的项推出). */
    fun scrolledPx(): Int {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val pos = getChildAdapterPosition(child)
            if (pos == NO_POSITION) continue
            return metrics.itemTop(items, pos) - (child.top - paddingTop)
        }
        return 0
    }

    /** 此刻的停位换算到另一套尺寸 [target] 里: 最上面看得见的那一项不变, 露出的比例也不变. 还没排版时为 null. */
    fun scrolledPxIn(target: TvNativeExploreMetrics): Int? {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val pos = getChildAdapterPosition(child)
            // 屏幕上面多排着一屏 (见 ListLayoutManager), 跳过
            if (pos == NO_POSITION || pos >= items.size || child.bottom <= paddingTop) continue
            val item = items[pos]
            val passed = (paddingTop - child.top).coerceAtLeast(0).toFloat() / metrics.heightOf(item).coerceAtLeast(1)
            return target.itemTop(items, pos) + (passed * target.heightOf(item)).roundToInt()
        }
        return null
    }

    /** 已排出来的第 [index] 项. */
    fun viewAt(index: Int): View? = findViewHolderForAdapterPosition(index)?.itemView

    /** 第 [index] 项的横滑行 (已排出来时). */
    fun rowAt(index: Int): TvNativeRowView? = viewAt(index) as? TvNativeRowView

    /**
     * 滚到停位 [targetPx] (列表内容坐标). [pace] = 这一段的 spring (远跳 / 进出 hero 态用 Far); [animated] = false 时当场到位.
     */
    fun scrollToStop(targetPx: Int, pace: TvScrollSpring, animated: Boolean) {
        // 本列表正在布局 (窗口没焦点时, 行在这一趟里第一次排卡, leanback 经 ViewRootImpl.focusableViewAvailable 当场把焦点给卡, 卡的聚焦回调
        // 一路调到这里): 这时同步 scrollBy 会重入布局, RecyclerView 的布局步骤断言当场失败. 挪到这一趟布局之后
        if (isComputingLayout) {
            post { scrollToStop(targetPx, pace, animated) }
            return
        }
        touchFling = false
        val dy = targetPx - scrolledPx()
        if (dy == 0) return
        if (!animated || !scroll.animated) {
            stopScroll()
            scroll.reset()
            scrollBy(0, dy)
            return
        }
        scroll.pace = pace
        val plan = scroll.plan(dy.toFloat())
        smoothScrollBy(0, dy, plan.interpolator, plan.durationMillis)
    }

    /** 当场跳到 [targetPx] (进页恢复). */
    fun jumpTo(targetPx: Int) {
        touchFling = false
        stopScroll()
        scroll.reset()
        val m = metrics
        // 按定高换算成 (项, 项内偏移), 交给 LinearLayoutManager 一步定位
        var remaining = targetPx.coerceAtLeast(0)
        var index = 0
        while (index < items.size) {
            val h = m.heightOf(items[index])
            if (remaining < h) break
            remaining -= h
            index++
        }
        if (index >= items.size) {
            index = (items.size - 1).coerceAtLeast(0)
            remaining = 0
        }
        lm.scrollToPositionWithOffset(index, -remaining)
    }

    private inner class ListLayoutManager(context: Context) : LinearLayoutManager(context, VERTICAL, false) {
        var extraPx = 0

        override fun calculateExtraLayoutSpace(state: State, extraLayoutSpace: IntArray) {
            extraLayoutSpace[0] = extraPx
            extraLayoutSpace[1] = extraPx
        }

        // 焦点换行不自动滚: 停位由页面按公式算 (见类说明)
        override fun requestChildRectangleOnScreen(
            parent: RecyclerView,
            child: View,
            rect: Rect,
            immediate: Boolean,
            focusedChildVisible: Boolean,
        ): Boolean = false

        override fun requestChildRectangleOnScreen(parent: RecyclerView, child: View, rect: Rect, immediate: Boolean): Boolean = false

        // 手指拖 / 甩不进卡片墙末端以下 (见 freeTouchScroll)
        override fun scrollVerticallyBy(dy: Int, recycler: Recycler, state: State): Int {
            val limited = if (dy > 0 && touchDriven) dy.coerceAtMost((metrics.wallEndScroll(items) - scrolledPx()).coerceAtLeast(0)) else dy
            return super.scrollVerticallyBy(limited, recycler, state)
        }

        override fun supportsPredictiveItemAnimations(): Boolean = false
    }

    private inner class Adapter : RecyclerView.Adapter<ViewHolder>() {
        init {
            setHasStableIds(true)
        }

        override fun getItemCount(): Int = items.size

        override fun getItemId(position: Int): Long = items[position].key.hashCode().toLong()

        override fun getItemViewType(position: Int): Int = when (val item = items[position]) {
            is TvNativeExploreItem.Spacer -> TYPE_SPACER
            is TvNativeExploreItem.Header -> TYPE_HEADER
            is TvNativeExploreItem.Row -> if (isWide(item)) TYPE_WIDE_ROW else TYPE_ROW
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val m = metrics
            val view = when (viewType) {
                TYPE_SPACER -> View(parent.context).apply { isFocusable = false }
                TYPE_HEADER -> TvNativeExploreHeaderView(parent.context).apply {
                    headerStyle.applyTo(this)
                    maxLines = 1
                    setPadding(m.rowStartPx, 0, m.endPadPx, 0)
                    isFocusable = false
                }

                else -> {
                    val wide = if (viewType == TYPE_WIDE_ROW) wideStyle else null
                    TvNativeRowView(
                        parent.context, wide ?: style, sketch, if (wide != null) wideCardPool else cardPool,
                        startPx = m.rowStartPx, endPx = wide?.let(::wideEndPx) ?: m.endPadPx, bottomPx = m.rowGapPx,
                        fadeDistancePx = m.fadeDistancePx,
                        follow = rowFollow,
                    ).also { row ->
                        row.tapStopsScroll = { freeTouchScroll }
                        row.addOnScrollListener(
                            object : OnScrollListener() {
                                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                                    if (newState == SCROLL_STATE_DRAGGING) onRowDragStart?.invoke()
                                }
                            },
                        )
                    }
                }
            }
            return object : ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) = bindItem(holder, position)

        fun bindItem(holder: ViewHolder, position: Int) {
            val m = metrics
            val item = items[position]
            val view = holder.itemView
            val height = m.heightOf(item)
            val lp = view.layoutParams as? LayoutParams
            if (lp == null || lp.height != height || lp.width != LayoutParams.MATCH_PARENT) {
                view.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, height)
            }
            when (item) {
                is TvNativeExploreItem.Spacer -> Unit
                is TvNativeExploreItem.Header -> {
                    val header = view as TvNativeExploreHeaderView
                    header.text = item.title
                    // 同一组原地刷新内容时在走的过渡照走; 换绑到别的组才当场到位
                    if (header.tag != item.key) {
                        header.tag = item.key
                        syncHeader(header)
                    }
                }
                is TvNativeExploreItem.Row -> {
                    val row = view as TvNativeRowView
                    val previousKey = row.tag as? String
                    if (previousKey != null && previousKey != item.key) rememberRowPlace(previousKey, row)
                    row.tag = item.key
                    row.animatedScroll = scroll.animated
                    row.cards.setFocusEffectSuppressed(row, focusEffectSuppressed)
                    row.cards.setTouchLookHidden(row, touchLookHidden)
                    applyHeldFocus(row)
                    row.cards.listener = cardListener?.invoke(item.key)
                    row.cards.onBind = { index -> onBindCard?.invoke(item.key, index) }
                    val columns = columnsOf(item)
                    if (previousKey != item.key) {
                        row.bind(item.cards, { it.toLong() }, rowLeftIndex[item.key] ?: 0, columns)
                    } else if (row.cards.items != item.cards) {
                        if (item.cards.size >= row.cards.items.size - TV_NATIVE_CARDS_TAIL_SLACK) {
                            // 末尾接上新卡顶掉占位、个别几张换了一部 (续作换成最早一季): 行的位置与持焦的卡不动,
                            // 只重绑换了的那几张 (卡按下标作键, 见 submitByPosition)
                            row.cards.submitByPosition(item.cards)
                        } else {
                            // 同一行换内容 (推荐重算落库): 适配器整体刷新后 leanback 从第 0 张重新排起, 行首与选中的
                            // 那张照原样放回 —— 不然走到行后面时换内容, 行滚回开头, 持焦的卡被甩出屏, 要再按一下方向键才回来
                            row.bind(item.cards, { it.toLong() }, row.leftIndex(), columns, focusIndex = row.selectedPosition)
                        }
                    }
                }
            }
            onItemsMoved?.invoke()
        }

        override fun onViewRecycled(holder: ViewHolder) {
            val row = holder.itemView as? TvNativeRowView ?: return
            (row.tag as? String)?.let { rememberRowPlace(it, row) }
        }

        override fun onViewAttachedToWindow(holder: ViewHolder) {
            // 回收缓存里原样拿回同一位置的项不重绑 (见 focusEffectSuppressed)
            when (val view = holder.itemView) {
                is TvNativeRowView -> {
                    view.cards.setFocusEffectSuppressed(view, focusEffectSuppressed)
                    view.cards.setTouchLookHidden(view, touchLookHidden)
                    applyHeldFocus(view)
                }

                is TvNativeExploreHeaderView -> syncHeader(view)
            }
        }
    }

    private companion object {
        const val TYPE_SPACER = 0
        const val TYPE_HEADER = 1
        const val TYPE_ROW = 2
        const val TYPE_WIDE_ROW = 3
    }
}

/**
 * 探索页海报墙的组标题: 一行字. 焦点在它这一组里时全亮, 否则淡到 [idleAlpha] —— 照 tvOS 的货架标题 (焦点所在那一行的标题 100%, 其余 50%);
 * 换组时按卡片聚焦的节奏过渡. hero 态越线的淡化 ([fade]) 与它相乘. 两者都只动视图的透明度 (逐绘制指令乘, 文字不重录).
 */
internal class TvNativeExploreHeaderView(context: Context) : TvNativeTextView(context) {
    var idleAlpha: Float = 1f
        set(value) {
            if (field == value) return
            field = value
            applyAlpha()
        }

    /** hero 态里越过 hero 线的淡化 (0..1, 1 = 不淡), 页面逐帧给. */
    var fade: Float = 1f
        set(value) {
            if (field == value) return
            field = value
            applyAlpha()
        }

    private var emphasized = false

    /** 全亮的程度 (0 = 淡到 [idleAlpha], 1 = 全亮). */
    private var emphasis = 0f
    private var animator: ValueAnimator? = null

    /** 焦点在不在这一组. [millis] > 0 时过渡这么久; 0 = 当场到位 (在走的过渡也收掉). */
    fun setEmphasized(on: Boolean, millis: Long) {
        if (emphasized == on && (millis > 0L || animator == null)) return
        emphasized = on
        animator?.cancel()
        animator = null
        val target = if (on) 1f else 0f
        if (millis <= 0L) {
            emphasis = target
            applyAlpha()
            return
        }
        animator = ValueAnimator.ofFloat(emphasis, target).apply {
            duration = millis
            interpolator = TV_NATIVE_FAST_OUT_SLOW_IN
            addUpdateListener {
                emphasis = it.animatedValue as Float
                applyAlpha()
            }
            start()
        }
    }

    private fun applyAlpha() {
        alpha = (idleAlpha + (1f - idleAlpha) * emphasis) * fade
    }
}

/** 探索页各行共用的卡片回收池容量: 屏上约三行、每行放得下的张数加露一截的那张, 外加预取的一行. */
private const val TV_NATIVE_EXPLORE_CARD_POOL = 40

/** 横版卡的回收池: 只有继续观看一行, 一屏三四张加两边预排的 */
private const val TV_NATIVE_EXPLORE_WIDE_CARD_POOL = 12
