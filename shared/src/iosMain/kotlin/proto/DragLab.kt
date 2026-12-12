package proto

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/** 拖动测试页上的一张卡: 第几张 [index], 在 Compose 视图里的框 (点)。 */
class DragLabCard(val index: Int, val x: Double, val y: Double, val width: Double, val height: Double)

/** 点了卡片 (Compose 的 clickable 认下了点按) 时告诉原生那层, 写进日志 */
interface DragLabListener {
    fun cardClicked(index: Int)
}

/**
 * 拖动测试页 (DragLab.swift) 里 Compose 画的那一列卡片: 同 Izuko 的海报墙, 卡片只认点按, 长按与拖出去都交给系统的菜单与拖放,
 * 系统按位置问 [cardAt] 是哪张卡。
 */
object DragLab {
    private val cards = mutableMapOf<Int, Rect>()
    private var density = 1f
    var listener: DragLabListener? = null

    fun viewController(): UIViewController {
        cards.clear()
        return ComposeUIViewController { Page() }
    }

    /** 点 ([x], [y], Compose 视图里的点) 落在哪张卡上; 不在卡上是 null */
    fun cardAt(x: Double, y: Double): DragLabCard? {
        val point = Offset((x * density).toFloat(), (y * density).toFloat())
        val (index, rect) = cards.entries.firstOrNull { it.value.contains(point) }?.toPair() ?: return null
        return DragLabCard(
            index = index,
            x = (rect.left / density).toDouble(),
            y = (rect.top / density).toDouble(),
            width = (rect.width / density).toDouble(),
            height = (rect.height / density).toDouble(),
        )
    }

    @Composable
    private fun Page() {
        density = LocalDensity.current.density
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(Color(0xFF101014)),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) {
            items(40) { index -> Card(index) }
        }
    }

    @Composable
    private fun Card(index: Int) {
        val colors = palette[index % palette.size]
        DisposableEffect(index) { onDispose { cards.remove(index) } }
        Box(
            modifier = Modifier
                .padding(vertical = 6.dp)
                .fillMaxWidth()
                .height(96.dp)
                .onGloballyPositioned { cards[index] = it.boundsInRoot() }
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(colors))
                .clickable { listener?.cardClicked(index) },
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicText(
                "Compose 卡片 ${index + 1}",
                modifier = Modifier.padding(start = 20.dp),
                style = TextStyle(color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold),
            )
        }
    }

    private val palette = listOf(
        listOf(Color(0xFFFF2D55), Color(0xFFFF9500)),
        listOf(Color(0xFF5856D6), Color(0xFF007AFF)),
        listOf(Color(0xFF34C759), Color(0xFF30B0C7)),
        listOf(Color(0xFFAF52DE), Color(0xFFFF2D55)),
    )
}
