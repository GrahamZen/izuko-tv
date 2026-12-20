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
import androidx.compose.runtime.rememberUpdatedState
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBar
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.platform.PlatformPhoneTabBar
import me.him188.ani.app.platform.PlatformPhoneTabBarListener
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionEntry
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.playback_nothing_to_play
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.stringResource

private val logger = logger("TouchPhoneNativeBar")

/**
 * 底栏交给平台画时 (iPhone iOS 26 起是系统的标签栏 + 常驻条, 见 [PlatformPhoneTabBar]) 外壳这边的同步, 取代 [TouchPhoneBottomBar]:
 *
 * - 显示: [visible] (根上的外壳按最上面那一页定, 播放页这类整屏的页没有, 见 TouchPhoneChromeHost); 冷启动的开屏盖着时也不出来; 离开组合时藏;
 * - 标签: 名字、选中哪个同步过去; 原生那边点了标签交给 [onSelect];
 * - 常驻条: 写 [rememberTouchPhoneNowPlaying] 给的 (图见 [rememberTouchPhoneNowPlayingArtwork]); 点了进播放页 (没得播时不做什么)、右边的按钮见
 *   [TouchPhoneNowPlaying.onButton]、播放键左边的投屏开关与按住出的系统菜单见 [rememberTouchPhoneAccessoryMenu] (动作面板在这里不用);
 *   左右滑翻播放记录 (翻到哪页记在 [pager], 见 [rememberTouchPhoneNowPlayingView]), 滑的动画原生那边自己做;
 * - 收起: 系统自己照手指拖动收起 / 展开, 这边只报页面在不在顶上 ([TouchPhoneBottomBarState.atTop]); 收起 / 展开后底栏多高由它报回来
 *   ([TouchPhoneBottomBarState.nativeHeight])。
 */
@Composable
internal fun TouchPhoneNativeBarSync(
    bar: PlatformPhoneTabBar,
    visible: Boolean,
    selected: TouchPhoneTab,
    onSelect: (TouchPhoneTab) -> Unit,
    state: TouchPhoneBottomBarState,
    pager: TouchPhoneNowPlayingPager,
    navigator: AniNavigator,
    playback: PlaybackSessionEntry,
) {
    val currentOnSelect by rememberUpdatedState(onSelect)
    val view = rememberTouchPhoneNowPlayingView(playback, pager)
    val nowPlaying = view.item
    val currentView by rememberUpdatedState(view)
    val currentNowPlaying by rememberUpdatedState(nowPlaying)
    // 设置里切「保留播放会话」会换成另一个 (会话持有者 / 空实现): 监听只装一次, 按的时候读最新的
    val currentPlayback by rememberUpdatedState(playback)
    val context = LocalContext.current
    // 按住常驻条出的系统菜单与常驻条上的投屏开关 (见 TouchPhoneAccessoryMenu)
    val menu = rememberTouchPhoneAccessoryMenu(bar, nowPlaying, playback, navigator)
    if (menu.tvPageOpen) TouchPhoneTvPage(onDismiss = { menu.tvPageOpen = false })
    DisposableEffect(bar) {
        bar.setListener(
            object : PlatformPhoneTabBarListener {
                override fun onTabSelected(index: Int) {
                    TouchPhoneTab.entries.getOrNull(index)?.let { currentOnSelect(it) }
                }

                override fun onAccessoryTap() {
                    logger.info { "Accessory tapped: subject ${currentNowPlaying?.subjectId} episode ${currentNowPlaying?.episodeId}" }
                    currentNowPlaying?.open(navigator)
                }

                override fun onAccessoryButton() {
                    currentNowPlaying?.onButton(currentPlayback, context, navigator)
                }

                override fun onAccessorySwipe(older: Boolean) {
                    pager.swipe(currentView, older)
                }

                override fun onAccessoryCast() = menu.onCast()

                override fun onAccessoryMenuRequested() = menu.onRequested()

                override fun onAccessoryMenuShown() {
                    logger.info { "Accessory menu shown" }
                }

                override fun onAccessoryMenuAction(key: String) = menu.onAction(key)

                override fun onAccessoryPreviewTapped() = menu.onPreviewTapped()

                override fun onBarHeightChanged(height: Double) {
                    state.nativeHeight = height
                }

                override fun onStatusBarTap() {
                    logger.info { "Status bar tapped: foreground page scrolls to top" }
                    TouchPhoneStatusBar.tap()
                }
            },
        )
        onDispose {
            bar.setVisible(false)
            bar.setListener(null)
        }
    }

    // 冷启动的开屏盖着时先不出来 (它在 Compose 上面, 开屏盖不住, 见 TouchPhoneLaunchCover)
    val shown = visible && !TouchPhoneLaunch.covering
    LaunchedEffect(bar, shown) {
        logger.info { "Native tab bar visible=$shown (page has bar=$visible)" }
        bar.setVisible(shown)
    }

    val labels = TouchPhoneTab.entries.map { it.iconAndLabel().second }
    LaunchedEffect(bar, labels) { bar.setTabLabels(labels) }
    // 「订阅」角上的没看集数 (系统画的角标)
    val badges = rememberTouchPhoneTabBadges()
    LaunchedEffect(bar, badges) { bar.setTabBadges(TouchPhoneTab.entries.map { badges[it].orEmpty() }) }
    LaunchedEffect(bar, selected) { bar.setSelectedTab(selected.ordinal) }
    LaunchedEffect(bar, state.atTop) { bar.setContentAtTop(state.atTop) }
    LaunchedEffect(bar, view.canNewer, view.canOlder) { bar.setPaging(view.canNewer, view.canOlder) }

    val nothingLabel = stringResource(Lang.playback_nothing_to_play)
    val artworkUrl = nowPlaying?.let { rememberTouchPhoneNowPlayingArtwork(it) }
    LaunchedEffect(bar, nowPlaying, artworkUrl, nothingLabel) {
        if (nowPlaying == null) {
            bar.setNowPlaying(nothingLabel, "", null, button = 0)
        } else {
            bar.setNowPlaying(nowPlaying.title, nowPlaying.subtitle, artworkUrl, button = if (nowPlaying.playing) 2 else 1)
        }
    }
}
