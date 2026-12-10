package proto

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/**
 * 原生那层 (Swift 的 RootViewController) 实现: Compose 告诉它底栏该不该藏、页面滚了多少、常驻条写什么。
 */
interface NativeBar {
    /** 详情页、动作面板打开时藏起底栏, 关掉再出来。 */
    fun barHiddenChanged(hidden: Boolean)

    /** 页面内容往下滚了 [dy] 点 (往上滚为负); [atTop] = 滚回了顶上。原生那层拿它推动一个看不见的滚动视图, 让系统底栏照滑动收起。 */
    fun contentScrolled(dy: Double, atTop: Boolean)

    /** 常驻条上写的: 番名、第几集与状态、播没播着。 */
    fun nowPlayingChanged(title: String, subtitle: String, playing: Boolean)
}

/** Compose 这边: 原生那层点了哪个标签、点了常驻条与播放键, 经这里告诉页面。 */
class ProtoController(private val nativeBar: NativeBar) {
    internal var tab by mutableIntStateOf(0)
    internal var panelOpen by mutableStateOf(false)
    internal var playing by mutableStateOf(false)

    fun selectTab(index: Int) {
        tab = index
    }

    fun accessoryTapped() {
        panelOpen = true
    }

    fun playPauseTapped() {
        playing = !playing
        pushNowPlaying()
    }

    internal fun pushNowPlaying() {
        nativeBar.nowPlayingChanged("示例番名", if (playing) "第 10 集 · 正在播放" else "第 10 集 · 已暂停", playing)
    }

    fun viewController(): UIViewController = ComposeUIViewController { ProtoApp(this, nativeBar) }
}
