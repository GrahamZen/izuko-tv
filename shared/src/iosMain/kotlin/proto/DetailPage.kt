package proto

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState

/**
 * 推进来的详情页 (从右边滑进来, 返回时滑出去, 见 ProtoApp): 顶上一张满幅的彩色头图, 下面一列能滚的彩色卡片 (按钮压在上面看透不透)。
 * 最上面一行是系统玻璃按钮 (返回、投屏开关、更多), 画在原生那层 (RootViewController 的 TopGlassBar): 翻页时不跟着滑, 只淡入淡出 (同 iOS 的导航栏)。
 * 往下一行是 Compose 仿的同样三颗 (同 Izuko 现在的 touchPhoneGlass, 糊这一页), 同一块背景上对比两种玻璃。
 */
@Composable
internal fun DetailPage(c: ProtoController, n: Int) {
    val colors = if (isSystemInDarkTheme()) GlassColors.Dark else GlassColors.Light
    val haze = rememberHazeState()
    // 左边缘右滑返回: 同 Izuko 在 iOS 上的做法 (Compose 自带的边缘手势进 NavigationEventDispatcher, 见 IosBackGesture);
    // 看挂了长按卡片的系统菜单之后还灵不灵
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = true,
        onBackCompleted = { c.detail = null },
    )
    Box(
        Modifier.fillMaxSize().background(Color(0xFF0E0E11))
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
    ) {
        LazyColumn(
            Modifier.fillMaxSize().hazeSource(haze),
            contentPadding = PaddingValues(bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Box(Modifier.fillMaxWidth().height(340.dp).background(Brush.verticalGradient(PALETTE[n % PALETTE.size]))) {
                    Column(Modifier.align(Alignment.BottomStart).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BasicText(c.detailLabel, style = White.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold))
                        BasicText(
                            "最上面一行: 系统玻璃 (原生那层, 翻页只淡入淡出)\n下面一行: Compose 仿的 (同 Izuko 现在的)",
                            style = White.copy(fontSize = 14.sp, color = Color.White.copy(alpha = 0.85f)),
                        )
                    }
                }
            }
            items(30) { i -> Box(Modifier.padding(horizontal = 16.dp)) { Card(n % 3, i) } }
        }
        // Compose 仿的那一行: 在系统玻璃那一行 (安全区下 6、44 高) 下面隔 10
        Row(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(start = 16.dp, end = 16.dp, top = 6.dp + 44.dp + 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ComposeGlassCircle("‹", colors, haze) { c.detail = null }
            Spacer(Modifier.weight(1f))
            ComposeGlassCircle("TV", colors, haze) { c.castTapped() }
            Spacer(Modifier.width(8.dp))
            ComposeGlassCircle("⋯", colors, haze) {}
        }
    }
}

/** Compose 仿的玻璃圆钮 (44 见方, 同 Izuko 的 TouchPhoneGlassCircle)。 */
@Composable
private fun ComposeGlassCircle(glyph: String, colors: GlassColors, haze: HazeState, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).glass(haze, CircleShape, colors).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(glyph, style = White.copy(color = colors.content, fontSize = if (glyph.length > 1) 14.sp else 22.sp, fontWeight = FontWeight.SemiBold))
    }
}
