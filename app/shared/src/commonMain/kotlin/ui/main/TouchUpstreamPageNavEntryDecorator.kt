/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation3.runtime.NavEntry
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntryDecorator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.LocalTouchShellUiBehavior
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.TouchRowHighlight
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.subject.episode.forTouchUpstreamUi

/**
 * 触屏设备上的电视界面 (平板装电视包、iPad, 见 [LocalTvTouchInputEnabled]) 里没有电视版的页面 ([isTouchUpstreamPage]: 缓存、人物、
 * 观看记录、数据源编辑等) 照上游的指针设备写法: 页面子树换回指针设备的界面行为 ([forTouchUpstreamUi]), 不画电视焦点框、不抢初始焦点.
 * 有电视版的页面 (播放页也是: 用的是电视播放器) 与遥控器形态原样不动.
 *
 * 条目只带 contentKey, 路由对象从 [backStack] 里按同一个 contentKey 找回来 (同 [rememberPageForegroundNavEntryDecorator]),
 * 条目第一次组合时定下, 之后出栈途中 (返回栈里已经没有它) 也不变.
 * 这些页面单独成页时垫一层外壳底色, 遥控器形态也一样 (见 [UpstreamPageBackground])。
 */
@Composable
fun rememberTouchUpstreamPageNavEntryDecorator(backStack: List<NavRoutes>): NavEntryDecorator<NavRoutes> {
    val currentBackStack = rememberUpdatedState(backStack)
    return remember {
        NavEntryDecorator { entry ->
            val upstream = remember(entry.contentKey) {
                currentBackStack.value.firstOrNull { NavEntry(it) {}.contentKey == entry.contentKey }?.isTouchUpstreamPage() == true
            }
            if (upstream) ProvideTouchUpstreamUi { UpstreamPageBackground { entry.Content() } } else entry.Content()
        }
    }
}

/**
 * 触屏设备上的电视界面里 (见 [LocalTvTouchInputEnabled]), [content] 换回上游的指针设备界面行为 ([forTouchUpstreamUi]); 别处原样.
 * 给没有电视版的上游界面用: 这些单独的页面 (见 [rememberTouchUpstreamPageNavEntryDecorator]), 以及主壳里的缓存管理页.
 * 外壳带来的样式 (两栏的详情侧铺在页面底上、顶栏不放头像) 按 immersiveShell 走, 换了也不变.
 * 换掉之前的那份留在 [LocalTouchShellUiBehavior], 页面里个别入口要打开电视版弹窗时换回来 (人物页的「查看全部」与评论).
 * 手机上 ([isTouchPhone]) 列表行的点按照 iOS: 按下垫灰、松手淡掉 ([TouchRowHighlight]); Material 的按钮、卡片自带的点按效果不动.
 */
@Composable
fun ProvideTouchUpstreamUi(content: @Composable () -> Unit) {
    if (!LocalTvTouchInputEnabled.current) {
        content()
        return
    }
    val shell = LocalAniUiBehavior.current
    val phone = isTouchPhone()
    CompositionLocalProvider(
        LocalAniUiBehavior provides shell.forTouchUpstreamUi(),
        LocalTouchShellUiBehavior provides shell,
        LocalIndication provides if (phone) TouchRowHighlight else LocalIndication.current,
        content = content,
    )
}

/** 没有电视版、在触屏上照上游写法的页面. */
internal fun NavRoutes.isTouchUpstreamPage(): Boolean = when (this) {
    is NavRoutes.PlaybackHistory,
    is NavRoutes.Caches,
    is NavRoutes.CacheDetail,
    is NavRoutes.PersonDetail,
    is NavRoutes.CharacterDetail,
    is NavRoutes.SubjectCaches,
    is NavRoutes.TvSubjectCaches,
    is NavRoutes.EditMediaSource,
    is NavRoutes.TorrentPeerSettings -> true

    else -> false
}

/**
 * 沉浸式外壳 (电视、平板、手机的电视界面) 里, 单独成页的上游页面底下垫一层外壳底色: 下载页在沉浸式外壳里把自己的底设成透明, 在主壳里靠外壳的底色垫着;
 * 单独推进来时 (电视订阅页「存储空间不足」那一行、手机「我的」) 后面只有根底色 (电视界面是黑的), 不垫的话页面黑一块灰一块, 转场时还会透出下面那页。
 */
@Composable
private fun UpstreamPageBackground(content: @Composable () -> Unit) {
    if (!LocalAniUiBehavior.current.immersiveShell) return content()
    Box(Modifier.fillMaxSize().background(AniThemeDefaults.shellBackgroundColor)) { content() }
}
