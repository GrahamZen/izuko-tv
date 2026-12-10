package proto

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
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
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private val TAB_NAMES = listOf("首页", "追番", "我的")

private val PALETTE = listOf(
    listOf(Color(0xFFFF5F6D), Color(0xFFFFC371)),
    listOf(Color(0xFF36D1DC), Color(0xFF5B86E5)),
    listOf(Color(0xFF8E2DE2), Color(0xFF4A00E0)),
    listOf(Color(0xFF00B09B), Color(0xFF96C93D)),
    listOf(Color(0xFFF7971E), Color(0xFFFFD200)),
    listOf(Color(0xFFEC008C), Color(0xFFFC6767)),
    listOf(Color(0xFF1FA2FF), Color(0xFF12D8FA)),
)

private val White = TextStyle(color = Color.White)

/**
 * 原型页面: 三个标签各一列彩色卡片 (各自记着滚到哪, 切标签回来还在原处); 顶上几颗按钮试弹层。
 * 底栏与常驻条是原生的, 压在这一层上面 (见 RootViewController.swift)。
 */
@Composable
internal fun ProtoApp(c: ProtoController, bar: NativeBar) {
    val listStates = remember { List(TAB_NAMES.size) { LazyListState() } }
    var dialog by remember { mutableStateOf(false) }
    var panelKeepsBar by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        c.pushNowPlaying()
        c.pushMenu()
        bar.systemMenuEnabledChanged(c.systemMenu)
        bar.menuPreviewModeChanged(c.menuPreviewMode)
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("面板 (藏底栏)") { panelKeepsBar = false; c.panelOpen = true }
                            Chip("面板 (不藏)") { panelKeepsBar = true; c.panelOpen = true }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("长按: 系统菜单", selected = c.systemMenu) { c.setSystemMenu(true) }
                            Chip("长按: 自画面板", selected = !c.systemMenu) { c.setSystemMenu(false) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("按下: 系统默认", "连玻璃", "只内容").forEachIndexed { i, name ->
                                Chip(name, selected = c.menuPreviewMode == i) {
                                    c.menuPreviewMode = i
                                    bar.menuPreviewModeChanged(i)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("进详情页") { c.detailLabel = DETAIL_LABEL; c.detail = tab }
                            Chip("Compose 弹窗") { dialog = true }
                        }
                        BasicText("按住常驻条: 系统菜单 (照 Apple Music, 「按下」那排试按下去时的起点画什么) 或自己画的面板。收起底栏的喂法 (往下滚看底栏收不收):", style = White.copy(fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f)))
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
                items(40) { i -> Card(tab, i) }
            }
        } }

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

        c.detail?.let { n ->
            Box(
                Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(PALETTE[n % PALETTE.size]))
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp),
            ) {
                Chip("‹ 返回") { c.detail = null }
                BasicText(
                    c.detailLabel,
                    Modifier.align(Alignment.Center),
                    style = White.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                )
            }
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

@Composable
private fun Chip(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape).background(if (selected) Color(0xFF0A84FF) else Color.White.copy(alpha = 0.16f)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        BasicText(text, style = White.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium))
    }
}

/** 一张彩色卡: 渐变底、大字标题、两行小字 (玻璃糊过去时看得出糊没糊、折没折)。 */
@Composable
private fun Card(tab: Int, i: Int) {
    val colors = PALETTE[(i + tab * 3) % PALETTE.size]
    Row(
        Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(colors)).padding(16.dp),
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
