/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.platform.PlatformPhoneTabBar
import me.him188.ani.app.platform.PlatformPhoneTabBarListener
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionEntry
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.tv.LocalTvOpenActionPanel
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.playback_nothing_to_play
import org.jetbrains.compose.resources.stringResource

/**
 * 底栏交给平台画时 (iPhone iOS 26 起是系统的标签栏 + 常驻条, 见 [PlatformPhoneTabBar]) 外壳这边的同步, 取代 [TouchPhoneBottomBar]:
 *
 * - 显示: 手机主页在导航栈最上面时显示, 进了别的页面 (详情、播放、设置…) 藏起来; 外壳离开组合时也藏;
 * - 标签: 名字、选中哪个同步过去; 原生那边点了标签交给 [onSelect];
 * - 常驻条: 写 [rememberTouchPhoneNowPlaying] 给的 (图是那一集的剧照, 没有就整部的背景图, 要打码时不给图); 点按同 Compose 画的常驻条:
 *   点了进播放页 (没得播时开动作面板)、按住开动作面板、右边的按钮见 [TouchPhoneNowPlaying.onButton]; 左右滑翻播放记录 (翻到哪页记在 [pager],
 *   见 [rememberTouchPhoneNowPlayingView]), 滑的动画原生那边自己做;
 * - 收起: 系统自己照手指拖动收起 / 展开, 这边只报页面在不在顶上 ([TouchPhoneBottomBarState.atTop])。
 */
@Composable
internal fun TouchPhoneNativeBarSync(
    bar: PlatformPhoneTabBar,
    selected: TouchPhoneTab,
    onSelect: (TouchPhoneTab) -> Unit,
    state: TouchPhoneBottomBarState,
    pager: TouchPhoneNowPlayingPager,
    navigator: AniNavigator,
    playback: PlaybackSessionEntry,
) {
    val currentOnSelect by rememberUpdatedState(onSelect)
    val openActionPanel by rememberUpdatedState(LocalTvOpenActionPanel.current)
    val view = rememberTouchPhoneNowPlayingView(playback, pager)
    val nowPlaying = view.item
    val currentView by rememberUpdatedState(view)
    val currentNowPlaying by rememberUpdatedState(nowPlaying)
    val context = LocalContext.current
    val currentDensity by rememberUpdatedState(LocalDensity.current)
    DisposableEffect(bar) {
        bar.setListener(
            object : PlatformPhoneTabBarListener {
                override fun onTabSelected(index: Int) {
                    // 动作面板开着时点了标签栏: 面板收起 (见 TouchPhoneMorphPanel)
                    TouchPhoneMorphAnchor.dismissOpen?.invoke()
                    TouchPhoneTab.entries.getOrNull(index)?.let { currentOnSelect(it) }
                }

                override fun onAccessoryTap() {
                    val playing = currentNowPlaying
                    if (playing != null) playing.open(navigator) else openActionPanel?.invoke()
                }

                override fun onAccessoryLongPress(x: Double, y: Double, width: Double, height: Double) {
                    // 动作面板从常驻条长出来 (见 TouchPhoneMorphPanel): 点换成像素 (iOS 上 Compose 的 dp 就是点)
                    val scale = currentDensity.density
                    TouchPhoneMorphAnchor.set(Rect((x * scale).toFloat(), (y * scale).toFloat(), ((x + width) * scale).toFloat(), ((y + height) * scale).toFloat()))
                    openActionPanel?.invoke()
                }

                override fun onAccessoryButton() {
                    currentNowPlaying?.onButton(playback, context)
                }

                override fun onAccessorySwipe(older: Boolean) {
                    pager.swipe(currentView, older)
                }
            },
        )
        onDispose {
            bar.setVisible(false)
            bar.setListener(null)
        }
    }

    // 手机主页在最上面才显示 (读导航栈会跟着它变)
    val onTop = runCatching { navigator.backStack.lastOrNull() is NavRoutes.Main }.getOrDefault(false)
    LaunchedEffect(bar, onTop) { bar.setVisible(onTop) }

    val labels = TouchPhoneTab.entries.map { it.iconAndLabel().second }
    LaunchedEffect(bar, labels) { bar.setTabLabels(labels[0], labels[1], labels[2]) }
    LaunchedEffect(bar, selected) { bar.setSelectedTab(selected.ordinal) }
    LaunchedEffect(bar, state.atTop) { bar.setContentAtTop(state.atTop) }
    // 动作面板从常驻条长出来、盖住它时藏起常驻条 (见 TouchPhoneMorphPanel)
    LaunchedEffect(bar, TouchPhoneMorphAnchor.sourceHidden) { bar.setAccessoryHidden(TouchPhoneMorphAnchor.sourceHidden) }
    LaunchedEffect(bar, view.canNewer, view.canOlder) { bar.setPaging(view.canNewer, view.canOlder) }

    val nothingLabel = stringResource(Lang.playback_nothing_to_play)
    val artworkUrl = nowPlaying?.let { rememberTouchPhoneNowPlayingArtwork(it.subjectId, it.episodeId) }
    LaunchedEffect(bar, nowPlaying, artworkUrl, nothingLabel) {
        if (nowPlaying == null) {
            bar.setNowPlaying(nothingLabel, "", null, button = 0)
        } else {
            bar.setNowPlaying(nowPlaying.title, nowPlaying.subtitle, artworkUrl, button = if (nowPlaying.playing) 2 else 1)
        }
    }
}

/** 常驻条那张图的地址: 那一集的剧照, 没有就整部的背景图 (同动作面板那张卡); 要打码的作品不给图 (原生那边画占位)。 */
@Composable
private fun rememberTouchPhoneNowPlayingArtwork(subjectId: Int, episodeId: Int): String? {
    val tmdb = remember { GlobalKoin.get<TmdbImageService>() }
    val stillUrl = rememberTvPlayingEpisodeStill(subjectId, episodeId)
    if (rememberNsfwPolicy().obscuresOwned(subjectId)) return null
    return stillUrl ?: tmdb.peekBackdropUrl(subjectId)
}
