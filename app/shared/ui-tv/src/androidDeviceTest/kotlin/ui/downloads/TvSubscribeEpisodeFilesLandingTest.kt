/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import androidx.leanback.widget.VerticalGridView
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.domain.media.cache.engine.TorrentFilesState
import me.him188.ani.app.domain.media.cache.engine.TorrentVideoFile
import me.him188.ani.app.domain.media.selection.TitleEpisodes
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.datasources.api.EpisodeSort
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * 「选择文件 · 第 N 集」一打开落在这一集现在取的那个文件上 (12-14 上机: 合集里那一行排在第 13 行、在框外时焦点停在列表框自己身上, 哪一行都没亮,
 * 按下才到第一行; 在框里的第 7 行落得上). 照大小排的合集里当前那个常在框外. 叠在资源列表与版本详情上开时落点是在列表排完的回调里落的,
 * 那时要列表滚过去的重排被吞掉 (见 TvNativeListPanelView.scrollToWaiting), 单开一层时不是, 所以两种都测.
 */
class TvSubscribeEpisodeFilesLandingTest {
    private val host = TvNativeTestHost()

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `the file list lands on the current file below the fold`() {
        show(listed(current = 20))
        host.waitUntil("落在当前那个文件第 20 集 (现在在 ${focusedText()})", timeoutMillis = 8000) { focusedText() == name(20) }
    }

    /** 同应用里: 叠在资源列表 (同框) 与版本详情上开, 一层层等上一层拿到窗口焦点再开 */
    @Test
    fun `the file list over the release list and details lands on the current file below the fold`() {
        var layers by mutableStateOf(1)
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    AniCenteredPanelDialog(onDismissRequest = {}, title = null, maxWidth = TV_SUBSCRIBE_DIALOG_WIDE, stackSameFrame = true) {
                        TvNativeListPanel(panelOf("Releases", "release"), NoopListener, Modifier.fillMaxHeight())
                        if (layers >= 2) {
                            AniCenteredPanelDialog(onDismissRequest = {}, title = null, maxWidth = TV_SUBSCRIBE_DIALOG_WIDE, stackSameFrame = true) {
                                TvNativeListPanel(panelOf("Details", "detail"), NoopListener, Modifier.fillMaxHeight())
                            }
                        }
                        if (layers >= 3) TvSubscribeEpisodeFilesDialog(listed(current = 20), sort = "20", onPick = {}, onDismiss = {})
                    }
                }
            }
        }
        host.waitUntil("资源列表打开 (现在在 ${focusedText()})", timeoutMillis = 8000) { focusedText() == "release 1" }
        host.onMain { layers = 2 }
        host.waitUntil("版本详情打开 (现在在 ${focusedText()})", timeoutMillis = 8000) { focusedText() == "detail 1" }
        host.onMain { layers = 3 }
        runCatching { host.waitUntil("落在当前那个文件第 20 集", timeoutMillis = 8000) { focusedText() == name(20) } }.onFailure {
            // 等的时候的样子 (waitUntil 的说明是开始等时写的)
            throw AssertionError("落在当前那个文件第 20 集; 等完时在 ${host.onMain { focusedText() }}; 各窗口 ${host.onMain { windows() }}", it)
        }
    }

    /** 各个窗口: 有没有窗口焦点、里面列表框的焦点在哪 (排查用); 在主线程上调 */
    private fun windows(): String = WindowInspector.getGlobalWindowViews().joinToString(" | ") { window ->
        val panels = allViews(window).filterIsInstance<TvNativeListPanelView>()
        "focus=${window.hasWindowFocus()} panels=" + panels.joinToString { p ->
            val grid = allViews(p).filterIsInstance<VerticalGridView>().firstOrNull()
            "[shown=${p.isShown} focused=${p.isFocused} hasFocus=${p.hasFocus()} at=${p.focusedText()} " +
                "grid(selected=${grid?.selectedPosition} children=${grid?.childCount} items=${grid?.adapter?.itemCount} h=${grid?.height} " +
                "first=${grid?.getChildAt(0)?.let { grid.getChildAdapterPosition(it) }} laidOut=${grid?.isLaidOut} layoutRequested=${grid?.isLayoutRequested})]"
        }
    }

    private fun panelOf(title: String, row: String) = TvNativeListPanelContent(
        header = TvNativeDialogHeader(title),
        items = (1..6).map { TvNativeListItem.Choice("$row-$it", "$row $it") },
        landing = TvNativeLanding(target = "$row-1", token = title),
    )

    private object NoopListener : TvNativeDialogListener {
        override fun onClick(id: String) {}
    }

    // 不该变的: 在框里的照旧落上

    @Test
    fun `the file list lands on the current file in view`() {
        show(listed(current = 3))
        host.waitUntil("落在当前那个文件第 3 集 (现在在 ${focusedText()})", timeoutMillis = 8000) { focusedText() == name(3) }
    }

    @Test
    fun `the file list lands on the first row without a current file`() {
        show(TorrentFilesState.Listed(files(), defaultPath = null, cachedPath = null))
        host.waitUntil("没有当前那个文件时落第一行 (现在在 ${focusedText()})", timeoutMillis = 8000) { focusedText() == name(1) }
    }

    private fun show(listed: TorrentFilesState.Listed) {
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    TvSubscribeEpisodeFilesDialog(listed, sort = "20", onPick = {}, onDismiss = {})
                }
            }
        }
    }

    /** 一个合集的 24 个文件, 照建缓存挑文件的先后 (同一档大的在前); 这一集现在取的是第 [current] 集那个 */
    private fun listed(current: Int) = TorrentFilesState.Listed(files(), defaultPath = path(current), cachedPath = path(current))

    private fun files() = (1..24).map { episode ->
        TorrentVideoFile(path(episode), size = 2_000_000_000L - episode, episodes = TitleEpisodes.Single(EpisodeSort(episode), null, false), matches = true)
    }

    private fun path(episode: Int) = "Pack/${name(episode)}"

    private fun name(episode: Int) = "[Group][Work][%02d][1080P].mkv".format(episode)

    /**
     * 拿着窗口焦点的弹窗里焦点那一行的名字 (行名是「文件名 · 大小」, 只取文件名); 在主线程上调.
     * 弹窗里先有焦点、窗口焦点后到, 只认拿着窗口焦点的窗口
     */
    private fun focusedText(): String? =
        WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }.firstNotNullOfOrNull { window ->
            allViews(window).firstOrNull { it is TvNativeListPanelView && it.isShown } as TvNativeListPanelView?
        }?.focusedText()?.substringBefore(" · ")

    private fun allViews(root: View): List<View> {
        val found = ArrayList<View>()
        fun walk(v: View) {
            found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return found
    }
}
