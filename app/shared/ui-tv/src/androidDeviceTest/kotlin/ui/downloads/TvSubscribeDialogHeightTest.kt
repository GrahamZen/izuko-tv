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
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonSpec
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionRowView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 改选择时弹窗不变高:
 * - 逐部查看「下载」下面那一行 ([tvSubscribeDownloadRows]): 选着自动下载是一颗「已全选（5 集）›」(同「下载」一行的胶囊对齐), 不下载时没有这一行,
 *   逐部查看照选着自动下载的样子定高 ([TvSubscribeReviewPanel] 的 pages), 换着按弹窗一样高;
 * - 版本偏好弹窗 ([tvSubscribeVersionPrefsContent]): 换「播放 / 下载」签 (各自多出的一行不一样: 播放那栏可能有「更多选源偏好」、下载那栏有「默认设置」),
 *   下载那栏「默认设置」没改过的一句与改过的「恢复默认」, 弹窗都一样高 (选项框照另一个签的各行留高).
 */
class TvSubscribeDialogHeightTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView
    private val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {}
    }

    private var download by mutableStateOf(TvDownloadPick(on = true))
    private var tab by mutableStateOf(TvSubscribePrefsTab.PLAYBACK)
    private var reset by mutableStateOf(false)

    private val options = TvSubscribeOptions(
        finished = false,
        hasAired = true,
        aired = (1..5).map { TvDownloadEpisode(1, it, "$it", "Episode $it", watched = false, state = TvDownloadEpisodeState.NONE) },
    )
    private val prefs = TvSubscribePrefs(TvSubscribeMediaPrefs(), maxActiveDownloads = 2, downloadWatched = false)

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `the aired row lines up with the download chips`() {
        show(720.dp) { downloadContent(download) }
        host.waitUntil("选着自动下载: 一颗「已全选（5 集）」") { settled() && chip(TV_SUBSCRIBE_CHIP_PICK) != null }
        val (pick, off) = host.onMain { leftOf(chip(TV_SUBSCRIBE_CHIP_PICK)!!) to leftOf(chip(TV_SUBSCRIBE_CHIP_DOWNLOAD_OFF)!!) }
        assertEquals(off, pick, "「已全选」那一颗同「不下载」一颗左边对齐")
    }

    @Test
    fun `choosing not to download drops the aired row and keeps the review panel height`() {
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalTvTouchInputEnabled provides false, LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(720.dp)) {
                            // 同逐部查看: 定高的那页照选着自动下载排
                            TvSubscribeReviewPanel(downloadContent(download), listOf(downloadContent(download.copy(on = true))), listener, onStep = { _, _ -> })
                        }
                    }
                }
            }
        }
        host.waitUntil("选着自动下载: 有「已全选」那一行") { settled() && shown<TvNativeOptionRowView>().any { it.item?.id == TV_SUBSCRIBE_ROW_AIRED } }
        val on = host.onMain { panel()!!.height }
        host.onMain { download = TvDownloadPick.Off }
        host.waitUntil("不下载: 没有那一行") { settled() && shown<TvNativeOptionRowView>().none { it.item?.id == TV_SUBSCRIBE_ROW_AIRED } }
        val off = host.onMain { panel()!!.height }
        assertEquals(on, off, "换成不下载弹窗不变高 (自动下载 $on, 不下载 $off)")
    }

    @Test
    fun `version preferences keep their height across tabs and the defaults row`() {
        assertPrefsHeightsEqual(moreSources = true)
    }

    @Test
    fun `version preferences keep their height across tabs without more sources`() {
        assertPrefsHeightsEqual(moreSources = false)
    }

    private fun assertPrefsHeightsEqual(moreSources: Boolean) {
        show(TV_SUBSCRIBE_DIALOG_WIDE) {
            tvSubscribeVersionPrefsContent(
                prefs, tab, TvSubscribeDownloadDefaultRow(follow = "Following defaults", reset = reset),
                status = "Changes take effect immediately", statusLoading = false, moreSources = moreSources,
            )
        }
        val heights = LinkedHashMap<String, Int>()
        fun record(name: String, expectRow: String) {
            host.waitUntil("$name: 有 $expectRow 那一行") { settled() && shown<TvNativeOptionRowView>().any { it.item?.id == expectRow } }
            heights[name] = host.onMain { panel()!!.height }
        }
        record("playback", "row-kinds")
        host.onMain { tab = TvSubscribePrefsTab.DOWNLOAD }
        record("download defaults", "row-download-default")
        host.onMain { reset = true }
        host.waitUntil("改过: 「恢复默认」一颗") { settled() && shown<TvNativeChipView>().any { it.chip?.id == TV_SUBSCRIBE_PREFS_RESET } }
        heights["download reset"] = host.onMain { panel()!!.height }
        host.onMain { tab = TvSubscribePrefsTab.PLAYBACK }
        host.waitUntil("回到播放那栏") { settled() && shown<TvNativeOptionRowView>().none { it.item?.id == "row-download-default" } }
        heights["playback again"] = host.onMain { panel()!!.height }
        assertEquals(1, heights.values.distinct().size, "各种样子弹窗一样高: $heights")
    }

    private fun show(width: Dp, content: @Composable () -> TvNativeOptionPanelContent) {
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalTvTouchInputEnabled provides false, LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(width)) { TvNativeOptionPanel(content(), listener) }
                    }
                }
            }
        }
    }

    /** 框排好了 (没有等着重排的) */
    private fun settled(): Boolean = panel()?.let { it.isLaidOut && !it.isLayoutRequested && it.height > 0 } == true

    @Composable
    private fun downloadContent(pick: TvDownloadPick): TvNativeOptionPanelContent = TvNativeOptionPanelContent(
        header = TvNativeDialogHeader("Subscribe"),
        rows = tvSubscribeDownloadRows(options, pick),
        buttons = listOf(TvNativeButtonSpec("confirm", "Confirm")),
    )

    /** 画出来的那颗胶囊; 在主线程上调 */
    private fun chip(id: String): TvNativeChipView? = shown<TvNativeChipView>().firstOrNull { it.chip?.id == id }

    /** 屏上的左边; 在主线程上调 */
    private fun leftOf(view: View): Int = IntArray(2).also { view.getLocationOnScreen(it) }[0]

    private fun panel(): TvNativeOptionPanelView? = allViews(compose).firstOrNull { it is TvNativeOptionPanelView } as TvNativeOptionPanelView?

    /** 画出来的 (留高的那几行不画, 不算) */
    private inline fun <reified T : View> shown(): List<T> = allViews(compose).filterIsInstance<T>().filter { it.isShown }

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
