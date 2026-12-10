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

    /** 收起底栏的喂法 (试验): 0 推偏移、1 跟手势、2 原生列表、3 包住页面 (见 RootViewController.swift)。 */
    fun collapseModeChanged(mode: Int)

    /** 动作面板从常驻条长出来、盖住它时藏起常驻条 (连同系统的玻璃外壳), 标签栏压暗; 缩回去时再露出来。同 Izuko 的 PlatformPhoneTabBar.setAccessoryHidden。 */
    fun setAccessoryHidden(hidden: Boolean)
}

/** Compose 这边: 原生那层点了哪个标签、点了常驻条与播放键, 经这里告诉页面。 */
class ProtoController(private val nativeBar: NativeBar) {
    internal var tab by mutableIntStateOf(0)
    internal var panelOpen by mutableStateOf(false)
    internal var playing by mutableStateOf(false)
    internal var collapseMode by mutableIntStateOf(0)

    /** 按住常驻条: 动作面板从它长出来 (常驻条在 Compose 页面里的位置, 点); null = 没开 */
    internal var morph by mutableStateOf<MorphRequest?>(null)

    /** 面板开着时点了标签栏: 加一, 面板看到就收起 */
    internal var morphDismiss by mutableIntStateOf(0)

    fun selectTab(index: Int) {
        tab = index
        if (morph != null) morphDismiss++
    }

    /** 按住常驻条: [x] [y] [width] [height] 是它在 Compose 页面里的位置与大小 (点)。 */
    fun accessoryLongPressed(x: Double, y: Double, width: Double, height: Double) {
        morph = MorphRequest(x, y, width, height)
    }

    /** 原生那层自己切回了某种喂法 (原生列表顶上的「回到」按钮)。 */
    fun collapseModeSetByNative(mode: Int) {
        collapseMode = mode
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

/** 常驻条在 Compose 页面里的位置与大小 (点) */
internal class MorphRequest(val x: Double, val y: Double, val width: Double, val height: Double)
