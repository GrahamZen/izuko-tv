/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.layout.Layout
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.AniSelectionContainer
import me.him188.ani.app.ui.foundation.consumeHeldConfirmKey
import me.him188.ani.app.ui.foundation.focus.tvWindowInitialFocus
import kotlin.math.ceil
import kotlin.math.roundToInt

/** 正文右侧为滚动条预留的宽度. */
private val SCROLLBAR_RESERVE = 12.dp

/** 按行滚动的动画时长 (毫秒): 短到不拖沓, 又能看出方向. */
private const val SCROLL_ANIM_MS = 120

/**
 * 居中的可滚动纯文字弹窗: 标题 + 全文 (方向键按行滚动) + 底行 (可选的单个操作按钮与一行元信息).
 *
 * 用途是给「放不下的长文」一个焦点友好的归宿: 页面上的正文块按可用高度截断且**不可聚焦**
 * (遥控器上每个焦点停留点都要一次按键, 而正文一旦可聚焦就有「按下键是滚动还是移到下一行」的
 * 歧义), 全文改由显式入口开本弹窗读 —— 弹窗是模态, 里面没有别的焦点目标, 上下键滚动天然无歧义.
 *
 * 视口高就是整几行 (先量底下的按钮, 剩下的高里放得下几整行按排版结果算), 按钮紧跟在正文下面, 不满一行的零头留在按钮下方:
 * 底边落在行界上, 不露半行; 一颗、两颗按钮都一样. 滚动也按**精确行界**推进.
 * 不用标称行高估算 —— 首行的字体内衬会摊不平, 差几像素就会裁掉末行.
 *
 * 按键分工: 上下 = 滚动全文, 确认 = 触发操作按钮, 返回 = 关闭. [action] 只放**一个**按钮
 * (调用方按当前状态给出唯一可执行的那个), 因此左右键不占用焦点导航 —— 默认吞掉,
 * 调用方可经 [onHorizontalNav] 把它们用作切换弹窗内容 (如相邻集).
 */
@Composable
fun AniScrollableTextDialog(
    title: String,
    text: String,
    onDismissRequest: () -> Unit,
    /** 每次上下键滚动的行数. */
    scrollLines: Int = 3,
    /**
     * 非 null 时左右键调用它 (`delta` = -1/+1), 供调用方原地切换弹窗内容 (如相邻集的详情);
     * 到端点等无效场合由调用方自行忽略. null 时左右键只是被吞掉 (防焦点飘出弹窗).
     */
    onHorizontalNav: ((delta: Int) -> Unit)? = null,
    /**
     * [onHorizontalNav] 往 `delta` 那一侧还有没有内容. 给了 [onHorizontalNav] 时触屏上面板两侧有左右箭头、横滑也切
     * (见 [AniPanelSideNavHost]), 没有内容的那一侧箭头变淡、点和滑都不切.
     */
    canHorizontalNav: (delta: Int) -> Boolean = { true },
    /**
     * 满幅铺在弹窗里的背景 (如剧照), 上方自动压遮罩. 不做成正文上方的图块 ——
     * 图按宽高比铺开会吃掉大半高度, 把正文和按钮挤出布局; 当背景既不占布局又有氛围.
     */
    background: (@Composable BoxScope.() -> Unit)? = null,
    /** 非 null 时面板按此宽高比定尺寸 (见 [AniCenteredPanelDialog]). */
    aspectRatio: Float? = null,
    /**
     * 底部唯一的操作按钮; 收到的 Modifier 必须挂上 —— 弹窗靠它把打开后的初始焦点送进来.
     * 为 null 时焦点落在一个隐形节点上 (仅用于接收滚动键).
     */
    action: (@Composable (Modifier) -> Unit)? = null,
    /**
     * 底部按钮 ([action]) 上面的另一颗按钮; 收到的 Modifier 必须挂上 (弹窗靠它送焦点、认出焦点在它上面). 有它时上下键先在两颗按钮之间走:
     * 焦点在 [action] 上按上到它, 在它上面按下回 [action]; 焦点在它上面再按上、在 [action] 上按下照常滚正文.
     */
    topAction: (@Composable (Modifier) -> Unit)? = null,
    /**
     * 底行右端的一行元信息 (如 "24 分钟 · 2024-01-15"): 与 [action] 同一行右对齐, 字号同正文.
     *
     * 由本弹窗而不是调用方渲染: 有背景图时正文要靠投影而非压暗背景来保证可读 (见 [background]),
     * 这份对比度处理只有弹窗自己知道 —— 交给调用方就会出现"同一个面板里两处文字在图上的观感
     * 不一样". 调用方只管把字凑好.
     */
    meta: String? = null,
) {
    val textScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val actionFocus = remember { FocusRequester() }
    val topFocus = remember { FocusRequester() }
    var topFocused by remember { mutableStateOf(false) }
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    var fitLines by remember { mutableStateOf(1) }
    var topLine by remember(text) { mutableStateOf(0) }

    fun scrollByLines(delta: Int) {
        val l = layout ?: return
        val maxTop = (l.lineCount - fitLines).coerceAtLeast(0)
        val target = (topLine + delta).coerceIn(0, maxTop)
        if (target == topLine) return
        topLine = target
        scope.launch {
            textScroll.animateScrollTo(
                l.getLineTop(target).roundToInt(),
                animationSpec = tween(SCROLL_ANIM_MS),
            )
        }
    }

    // 内容被原地切换 (见 [onHorizontalNav]) 时回到顶部: [topLine]/[layout] 都键在 text 上
    // 自动重置, 唯独滚动像素值残留在旧文位置, 不归零的话新文从半截开始显示
    LaunchedEffect(text) {
        textScroll.scrollTo(0)
    }

    // 有背景图时给文字加投影: 遮罩只压到 0.45 (见 CENTERED_PANEL_SCRIM_ALPHA), 亮部剧照上的白字
    // 靠投影而不是靠把图压暗来保证可读 —— 这是那条常量的 KDoc 里定下的偏好.
    // 无背景图时不加: 纯色面板上的投影只会让字发脏.
    val titleShadow = if (background != null) backgroundTitleShadow else null
    val bodyShadow = if (background != null) backgroundBodyShadow else null
    AniCenteredPanelDialog(
        onDismissRequest = onDismissRequest,
        title = {
            AniSelectionContainer { Text(title, style = aniPanelTitleStyle.copy(shadow = titleShadow)) }
        },
        background = background,
        aspectRatio = aspectRatio,
        sideNav = onHorizontalNav?.let { nav -> AniPanelSideNav(nav, canHorizontalNav) },
    ) {
        // **必须在面板里面读**: 有背景图时白色是面板的 Surface 给的 (见 AniCenteredPanelDialog 的 contentColor),
        // 在外面读到的是弹窗宿主那一层的颜色 —— 浅色主题下是黑的, 压在剧照上看不清 (用户 10-01 报的日期那一行)
        val contentColor = LocalContentColor.current
        val bodyStyle = MaterialTheme.typography.bodyLarge.copy(shadow = bodyShadow)
        val measurer = rememberTextMeasurer()
        Layout(
            content = {
                // 正文: 视口高是整几行 (下面量的时候定), 方向键按行滚
                Box(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxSize().verticalScroll(textScroll)) {
                        AniSelectionContainer {
                            Text(
                                text,
                                Modifier.fillMaxWidth().padding(end = SCROLLBAR_RESERVE),
                                style = bodyStyle,
                                onTextLayout = { layout = it },
                            )
                        }
                    }
                    // 右侧滚动条: 轨道与视口同高, 滑块位置/长度按滚动进度与视口占比算
                    if (textScroll.maxValue > 0) {
                        BoxWithConstraints(
                            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(4.dp),
                        ) {
                            val total = (textScroll.maxValue + textScroll.viewportSize).coerceAtLeast(1)
                            Box(
                                Modifier.fillMaxSize().clip(CircleShape)
                                    .background(contentColor.copy(alpha = 0.24f)),
                            )
                            Box(
                                Modifier
                                    .offset(y = maxHeight * (textScroll.value.toFloat() / total))
                                    .fillMaxWidth()
                                    .height(maxHeight * (textScroll.viewportSize.toFloat() / total))
                                    .clip(CircleShape)
                                    .background(contentColor.copy(alpha = 0.72f)),
                            )
                        }
                    }
                }
                // 底行: 左边唯一的操作按钮, 右端可选的一行元信息 (见 [meta]).
                //
                // 元信息**不放在正文里**: 正文是可滚动的长简介, 元信息跟着滚出视口就等于没有;
                // 而它与按钮同处一行时, 面板底边成了一条完整的信息带 (做什么 | 这一集多长、哪天播),
                // 上方的标题与正文都不必为它让位.
                // 有 [topAction] 时两颗按钮上下叠着, 彼此挨近 ([STACKED_ACTION_GAP]); 按钮同正文之间是 [BODY_ACTION_GAP]
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(STACKED_ACTION_GAP)) {
                    topAction?.invoke(Modifier.focusRequester(topFocus).onFocusChanged { topFocused = it.isFocused })
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (action != null) {
                            action(
                                // 弹窗自身不分配焦点, 显式送进来; 锚点附着即送, 不重试
                                Modifier.tvWindowInitialFocus().focusRequester(actionFocus),
                            )
                        } else {
                            Box(
                                Modifier.size(1.dp)
                                    .tvWindowInitialFocus()
                                    .focusable(),
                            )
                        }
                        if (meta != null) {
                            Text(
                                meta,
                                // 占满按钮之外的整段并右对齐: 按钮文案长短不一 (「标记看过」/「取消看过」),
                                // 贴着按钮摆的话这一行会跟着左右晃.
                                //
                                // 右边距要与**正文**取齐 ([SCROLLBAR_RESERVE]): 正文恒为滚动条留着那一段
                                // (哪怕没滚动条), 本行不留的话右缘会比正文多伸出 12dp —— 两行右端对不齐
                                Modifier.weight(1f).padding(end = SCROLLBAR_RESERVE),
                                color = contentColor.copy(alpha = 0.75f),
                                // **字号跟正文 (简介) 同档, 不跟按钮**: 按钮文字外面还包着一圈按钮本体,
                                // 视觉重量本来就比裸文字大, 字号再取齐反而显得这一行比按钮小一号
                                // (2026-09-07 用户反馈). 与正文同档之后, 面板里所有裸文字是一个尺度
                                style = MaterialTheme.typography.bodyLarge.copy(shadow = bodyShadow),
                                textAlign = TextAlign.End,
                                maxLines = 1,
                            )
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
                // 本弹窗可能被长按开出来 (按住途中已弹出, 见 tvLongPressKey), 而打开后焦点又
                // 直接送到 action 按钮上 —— 不吞掉那次按住的残余确认键, 按钮会当场被按下.
                // 短按开出来的场合它也安全 (见 consumeHeldConfirmKey), 所以恒挂.
                .consumeHeldConfirmKey()
                .onPreviewKeyEvent { event ->
                    when (event.key) {
                        // 有 topAction 时先在两颗按钮之间走 (见 topAction)
                        Key.DirectionUp -> {
                            if (event.type == KeyEventType.KeyDown) {
                                if (topAction != null && !topFocused) runCatching { topFocus.requestFocus() } else scrollByLines(-scrollLines)
                            }
                            true
                        }

                        Key.DirectionDown -> {
                            if (event.type == KeyEventType.KeyDown) {
                                if (topAction != null && topFocused) runCatching { actionFocus.requestFocus() } else scrollByLines(scrollLines)
                            }
                            true
                        }

                        // 只有一个操作按钮, 左右键不用于焦点导航: 交给调用方切换内容
                        // (未提供时纯吞掉). 恒返回 true, 防止焦点飘出弹窗
                        Key.DirectionLeft, Key.DirectionRight -> {
                            if (event.type == KeyEventType.KeyDown) {
                                onHorizontalNav?.invoke(if (event.key == Key.DirectionLeft) -1 else 1)
                            }
                            true
                        }

                        else -> false
                    }
                },
        ) { measurables, constraints ->
            // 先量底下的按钮, 剩下的高里放得下几整行正文, 视口就那么高, 按钮紧跟在它下面 (隔 [BODY_ACTION_GAP]);
            // 不满一行的零头留在按钮下面 —— 视口不落在行界上时底边会切掉半行字
            val width = constraints.maxWidth
            val actions = measurables[1].measure(constraints.copy(minHeight = 0))
            val gap = BODY_ACTION_GAP.roundToPx()
            val room = if (constraints.hasBoundedHeight) (constraints.maxHeight - actions.height - gap).coerceAtLeast(0) else Int.MAX_VALUE
            val lines = measurer.measure(text, bodyStyle, constraints = Constraints(maxWidth = (width - SCROLLBAR_RESERVE.roundToPx()).coerceAtLeast(0)))
            val fit = wholeLinesIn(lines, room, bodyStyle.lineHeight.takeIf { it.isSp }?.toPx())
            fitLines = fit.lines
            val viewport = measurables[0].measure(Constraints.fixed(width, fit.height))
            val height = if (constraints.hasBoundedHeight) constraints.maxHeight else fit.height + gap + actions.height
            layout(width, height) {
                viewport.place(0, 0)
                actions.place(0, fit.height + gap)
            }
        }
    }
}

/**
 * 上下叠着的两颗按钮 ([AniScrollableTextDialog] 的 topAction 与 action) 之间的距离: 同 Material 3 弹窗按钮的间距 (并排、放不下叠起来都是 8dp),
 * 也同取消订阅确认里竖排那一列. 按钮画 40dp 高、占 48dp (最小触摸区), 看得见的间隔是 8 + 4 + 4 = 16dp;
 * 外层 16dp 是正文与按钮之间的, 两颗按钮照它隔开 (看得见 24dp) 就像两块不相干的东西.
 */
private val STACKED_ACTION_GAP = 8.dp

/** 正文与底下按钮之间的距离 */
private val BODY_ACTION_GAP = 16.dp

/** [wholeLinesIn] 的结果: 放得下 [lines] 整行, 到最后一整行的底 [height] 像素 */
private class WholeLines(val lines: Int, val height: Int)

/**
 * 高 [room] 像素里放得下几整行正文 [text] 与到最后一整行的底有多高. 正文没那么多行时照行高往下推 (有第二行时取第一、二行底的差, 没有时 [lineHeight],
 * 再没有时第一行的高): 长短不同的正文 (左右换集) 视口一样高, 按钮不跟着上下挪. 一行都放不下时为一行、高 [room].
 */
private fun wholeLinesIn(text: TextLayoutResult, room: Int, lineHeight: Float?): WholeLines {
    if (room == Int.MAX_VALUE) return WholeLines(text.lineCount.coerceAtLeast(1), ceil(text.size.height.toFloat()).toInt())
    val last = text.lineCount - 1
    if (last < 0) return WholeLines(1, room)
    val step = if (text.lineCount >= 2) text.getLineBottom(1) - text.getLineBottom(0) else lineHeight ?: (text.getLineBottom(0) - text.getLineTop(0))
    fun bottomOf(line: Int): Float = if (line <= last) text.getLineBottom(line) else text.getLineBottom(last) + (line - last) * step
    var fit = 0
    while (step > 0f && bottomOf(fit) <= room) fit++
    if (fit == 0) return WholeLines(1, room)
    return WholeLines(fit, ceil(bottomOf(fit - 1)).toInt().coerceAtMost(room))
}

/**
 * 背景图上的**标题**投影: 参数与 TV 详情页 hero 的标题投影逐项一致 (黑 0.6 / 下移 1dp / 模糊 6dp),
 * 免得同一个界面里两处白字在图上的观感不一样.
 *
 * 它是"遮罩只压到 0.45"的配套 (见 `CENTERED_PANEL_SCRIM_ALPHA`): 亮部剧照上的白字靠这层投影撑住
 * 对比, 而不是靠把整张图压暗 —— 后者会把图连同它的清晰度一起抹平 (2026-08-21 实测: 背景升到
 * w1280、分辨率提升 1.64 倍, 在 0.55 的遮罩下肉眼看不出任何差别).
 */
private val backgroundTitleShadow: Shadow
    @Composable get() = backgroundShadow(alpha = 0.6f, blur = 6.dp)

/**
 * 背景图上的**正文**投影: 比标题深一档 (黑 0.8 / 模糊 8dp).
 *
 * 正文是 bodyLarge, 字号更小、笔画更细, 同样一档投影在亮部剧照上撑不住 —— 标题靠字重就能立住,
 * 正文是整段小字, 任何一处底色变亮都会糊掉一行. 标题那一档**不跟着加深**: 它要与 hero 的标题
 * 对齐 (见 [backgroundTitleShadow]), 而且它本来就够用.
 */
private val backgroundBodyShadow: Shadow
    @Composable get() = backgroundShadow(alpha = 0.8f, blur = 8.dp)

/** 投影只在**有背景图**时挂 (纯色面板上的投影只会让字发脏), 调用点按 `background != null` 判. */
@Composable
private fun backgroundShadow(alpha: Float, blur: Dp): Shadow = with(LocalDensity.current) {
    Shadow(
        color = Color.Black.copy(alpha = alpha),
        offset = Offset(0f, 1.dp.toPx()),
        blurRadius = blur.toPx(),
    )
}
