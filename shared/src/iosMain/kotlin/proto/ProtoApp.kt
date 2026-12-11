package proto

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val TAB_NAMES = listOf("首页", "追番", "搜索")

internal val PALETTE = listOf(
    listOf(Color(0xFFFF5F6D), Color(0xFFFFC371)),
    listOf(Color(0xFF36D1DC), Color(0xFF5B86E5)),
    listOf(Color(0xFF8E2DE2), Color(0xFF4A00E0)),
    listOf(Color(0xFF00B09B), Color(0xFF96C93D)),
    listOf(Color(0xFFF7971E), Color(0xFFFFD200)),
    listOf(Color(0xFFEC008C), Color(0xFFFC6767)),
    listOf(Color(0xFF1FA2FF), Color(0xFF12D8FA)),
)

internal val White = TextStyle(color = Color.White)

/**
 * 原型页面: 三个标签各一列彩色卡片 (各自记着滚到哪, 切标签回来还在原处); 顶上几颗按钮试弹层。
 * 底栏与常驻条是原生的, 压在这一层上面 (见 RootViewController.swift)。
 */
@Composable
internal fun ProtoApp(c: ProtoController, bar: NativeBar) {
    val listStates = remember { List(TAB_NAMES.size) { LazyListState() } }
    var dialog by remember { mutableStateOf(false) }
    var panelKeepsBar by remember { mutableStateOf(false) }
    // 顶上往下滚后的渐隐模糊: false = Compose 自己擦渐变 (Izuko 的修法), true = Haze 自带的 mask (Izuko 闪退的那种写法)
    var edgeHazeMask by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        c.pushNowPlaying()
        c.pushMenu()
        bar.systemMenuEnabledChanged(c.systemMenu)
        c.pushCast()
        bar.cardMenuHostChanged(c.cardMenuHost)
    }
    val density = LocalDensity.current.density
    SideEffect { c.density = density }
    // 点了已选中的标签: 滚回顶上
    LaunchedEffect(c.reselected) {
        if (c.reselected > 0) listStates[c.tab].animateScrollToItem(0)
    }
    val hideBar = c.detail != null || (c.panelOpen && !panelKeepsBar)
    LaunchedEffect(hideBar) { bar.barHiddenChanged(hideBar) }
    // 页面这一层是糊的来源: 从常驻条长出来的面板 (MorphPanel) 糊它
    val hazeState = rememberHazeState()

    Box(Modifier.fillMaxSize().background(Color(0xFF0E0E11))) {
        val tab = c.tab
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) { key(tab) {
            val state = listStates[tab]
            val connection = remember(tab) {
                object : NestedScrollConnection {
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        if (consumed.y != 0f) bar.contentScrolled((-consumed.y).toDouble(), atTop = false)
                        return Offset.Zero
                    }
                }
            }
            LaunchedEffect(state) {
                snapshotFlow { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }
                    .collect { atTop -> if (atTop) bar.contentScrolled(0.0, atTop = true) }
            }
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize().nestedScroll(connection),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 180.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BasicText(TAB_NAMES[tab], style = White.copy(fontSize = 34.sp, fontWeight = FontWeight.Bold))
                        // 原生那层的回调到没到 (点已选中的标签、长按卡片、菜单里点了哪项)
                        BasicText("最近: ${c.lastEvent.ifEmpty { "无" }}", style = White.copy(fontSize = 13.sp, color = Color(0xFF7CFC9A)))
                        BasicText("长按卡片 (系统菜单) 挂在哪; 点卡片进详情, 看点按、滚动还正不正常:", style = White.copy(fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f)))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("不挂", "外层视图", "Compose 视图").forEachIndexed { i, name ->
                                Chip(name, selected = c.cardMenuHost == i) {
                                    c.cardMenuHost = i
                                    bar.cardMenuHostChanged(i)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("面板 (藏底栏)") { panelKeepsBar = false; c.panelOpen = true }
                            Chip("面板 (不藏)") { panelKeepsBar = true; c.panelOpen = true }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("长按: 系统菜单", selected = c.systemMenu) { c.setSystemMenu(true) }
                            Chip("长按: 自画面板", selected = !c.systemMenu) { c.setSystemMenu(false) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("绑定过电视", selected = c.tvBound) { c.tvBound = true; c.pushCast(); c.pushMenu() }
                            Chip("没绑定电视", selected = !c.tvBound) { c.tvBound = false; c.pushCast(); c.pushMenu() }
                        }
                        BasicText("往下滚: 顶上一条渐隐模糊 (同 Izuko 首页顶栏)。右边那颗是闪退的写法, 点了往下滚应当崩:", style = White.copy(fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f)))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("顶边: Compose 擦", selected = !edgeHazeMask) { edgeHazeMask = false }
                            Chip("顶边: Haze mask (会崩)", selected = edgeHazeMask) { edgeHazeMask = true }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("进详情页") { c.detailLabel = DETAIL_LABEL; c.detail = tab }
                            Chip("Compose 弹窗") { dialog = true }
                        }
                        BasicText("按住常驻条: 系统菜单 (照 Apple Music) 或自己画的面板。收起底栏的喂法 (往下滚看底栏收不收):", style = White.copy(fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f)))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("A 推偏移", "B 跟手势", "C 原生列表", "D 包住页面").forEachIndexed { i, name ->
                                Chip(name, selected = c.collapseMode == i) {
                                    c.collapseMode = i
                                    bar.collapseModeChanged(i)
                                }
                            }
                        }
                    }
                }
                items(40) { i -> Card(tab, i, c) }
            }
        } }

        // 顶上往下滚后的渐隐模糊 (同 Izuko 首页顶栏, 画在页面那一层外面)
        val edgeState = listStates[tab]
        TopEdgeBlur(
            hazeState,
            solid = { if (edgeState.firstVisibleItemIndex > 0) 1f else (edgeState.firstVisibleItemScrollOffset / 120f).coerceIn(0f, 1f) },
            hazeMask = edgeHazeMask,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // 按住常驻条: 动作面板从它长出来, 用常驻条那块玻璃 (见 MorphPanel)
        c.morph?.let { request ->
            key(request) { MorphPanel(request, hazeState, bar, c.morphDismiss, onClosed = { c.morph = null }) }
        }

        // 动作面板的替身: Compose 画的底部面板
        AnimatedVisibility(c.panelOpen, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))
                    .clickable(remember { MutableInteractionSource() }, indication = null) { c.panelOpen = false },
            )
        }
        AnimatedVisibility(
            c.panelOpen,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            Column(
                Modifier.fillMaxWidth().height(380.dp)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(Color(0xFF26262B))
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BasicText("动作面板 (Compose 画的)", style = White.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold))
                BasicText(
                    if (panelKeepsBar) "这次没藏底栏: 看原生底栏是压在面板上面还是下面" else "打开时原生底栏藏起来, 关掉再出来",
                    style = White.copy(fontSize = 15.sp, color = Color.White.copy(alpha = 0.7f)),
                )
                Chip("关掉") { c.panelOpen = false }
            }
        }

        // 详情页: 从右边滑进来 (同 Izuko 的 iOS 横滑), 返回时滑出去; 顶上一行系统玻璃按钮在原生那层淡入淡出 (见 DetailPage)
        val lastDetail = remember { mutableStateOf(0) }
        c.detail?.let { lastDetail.value = it }
        LaunchedEffect(c.detail) { c.pushTopButtons() }
        AnimatedVisibility(
            c.detail != null,
            enter = slideInHorizontally(tween(380, easing = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f))) { it },
            exit = slideOutHorizontally(tween(300)) { it },
        ) {
            DetailPage(c, lastDetail.value)
        }

        if (dialog) {
            Dialog(onDismissRequest = { dialog = false }) {
                Column(
                    Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFF2C2C31)).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BasicText("Compose 弹窗", style = White.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold))
                    BasicText("底栏没藏: 看弹窗的压暗盖不盖得住原生底栏", style = White.copy(fontSize = 15.sp))
                    Chip("关掉") { dialog = false }
                }
            }
        }
    }
}

/**
 * 顶上往下滚后的渐隐模糊, 照 Apple Music 只盖状态栏 (安全区那么高, 上三成最浓、到安全区底边没了, 压暗 0.55), [solid] 绘制前读。
 * [hazeMask] = false: Haze 只糊 + 垫色, 渐隐由这一层自己画完再用渐变 DstIn 擦 (Izuko 的修法);
 * true: Haze 自带的 mask (Haze 1.7.2 + Compose 1.12 在 iOS 上把渐变交给 Skia 时拿错对象, 应当一画就崩)。
 */
@Composable
private fun TopEdgeBlur(hazeState: HazeState, solid: () -> Float, hazeMask: Boolean, modifier: Modifier) {
    val fade = remember { Brush.verticalGradient(0.3f to Color.Black, 1f to Color.Transparent) }
    val tint = Color(0xFF0E0E11).copy(alpha = 0.55f)
    Box(modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).then(
                if (hazeMask) {
                    Modifier.hazeEffect(hazeState) {
                        blurRadius = 16.dp
                        tints = listOf(HazeTint(tint))
                        mask = fade
                        noiseFactor = 0f
                        alpha = solid()
                    }
                } else {
                    Modifier
                        .graphicsLayer {
                            alpha = solid()
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                        .drawWithContent {
                            drawContent()
                            drawRect(fade, blendMode = BlendMode.DstIn)
                        }
                        .hazeEffect(hazeState) {
                            blurRadius = 16.dp
                            tints = listOf(HazeTint(tint))
                            noiseFactor = 0f
                        }
                },
            ),
        )
    }
}

@Composable
private fun Chip(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape).background(if (selected) Color(0xFF0A84FF) else Color.White.copy(alpha = 0.16f)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        BasicText(text, style = White.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium))
    }
}

/**
 * 一张彩色卡: 渐变底、大字标题、两行小字 (玻璃糊过去时看得出糊没糊、折没折)。给了 [c] 时: 点了进详情页, 并把自己在 Compose 视图里的框记下来
 * (长按卡片的系统菜单按位置问是哪张, 见 ProtoController.cardAt)。
 */
@Composable
internal fun Card(tab: Int, i: Int, c: ProtoController? = null) {
    val colors = PALETTE[(i + tab * 3) % PALETTE.size]
    if (c != null) {
        DisposableEffect(c, i) { onDispose { c.cards.remove(i) } }
    }
    Row(
        Modifier.fillMaxWidth().height(116.dp)
            .then(
                if (c == null) Modifier else Modifier
                    .onGloballyPositioned { c.cards[i] = it.boundsInRoot() to colors }
                    .clickable {
                        c.detailLabel = "点了第 ${i + 1} 张卡"
                        c.detail = tab
                    },
            )
            .clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(colors)).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
            BasicText("${i + 1}", style = White.copy(fontSize = 34.sp, fontWeight = FontWeight.Bold))
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText("${TAB_NAMES[tab]} 第 ${i + 1} 张卡片", style = White.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold))
            BasicText("Liquid Glass 原型 · 文字从底栏下面滚过去", style = White.copy(fontSize = 14.sp, color = Color.White.copy(alpha = 0.85f)))
            Spacer(Modifier.height(2.dp))
            BasicText("ABCDEFG 0123456789 あいうえお", style = White.copy(fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f)))
        }
    }
}
