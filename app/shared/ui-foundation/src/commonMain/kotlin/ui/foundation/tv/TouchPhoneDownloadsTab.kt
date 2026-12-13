/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 手机底栏「下载」标签最上面那一页的顶栏由外壳画: 大标题「下载」、「选择」、头像, 同首页与追番 (见 ui-tv 的 TouchPhoneShell 与系统画的顶栏);
 * 下载页自己的顶栏只在多选 (「已选 N 项」、全选、退出) 与单栏里看着某一部的分集 (返回、番名) 时出来。下载页经 [touchPhoneDownloadsTabHeader] 报能不能选与怎么进多选,
 * 外壳点了「选择」调 [enterSelection]。
 */
object TouchPhoneDownloadsTab {
    /** 进入多选; 没有能选的 (一份下载都没有) 或下载页不在时 null */
    var enterSelection: (() -> Unit)? by mutableStateOf(null)
        internal set

    /** 下载页这时画自己的顶栏 (多选、看着某一部的分集): 外壳的顶栏让开 */
    var ownTopBar: Boolean by mutableStateOf(false)
        internal set
}

/** 外壳给「下载」标签那一格: true = 这里的下载页是标签最上面一页, 不在多选时顶栏由外壳画 */
val LocalTouchPhoneDownloadsTabRoot: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }

/**
 * 下载页的顶栏要不要交给外壳 (见 [TouchPhoneDownloadsTab]): 在手机「下载」标签最上面一页、下载页这时不画自己的顶栏 ([ownTopBar] 为 false: 不在多选、没在看某一部的分集) 时返回 true;
 * 同时把能不能选 ([hasEntries]) 与怎么进多选 ([onEnterSelection]) 报给外壳。别处 (推进来的下载页、平板、电视) 返回 false。
 */
@Composable
fun touchPhoneDownloadsTabHeader(ownTopBar: Boolean, hasEntries: Boolean, onEnterSelection: () -> Unit): Boolean {
    if (!LocalTouchPhoneDownloadsTabRoot.current) return false
    val current by rememberUpdatedState(onEnterSelection)
    DisposableEffect(hasEntries) {
        TouchPhoneDownloadsTab.enterSelection = if (hasEntries) ({ current() }) else null
        onDispose { TouchPhoneDownloadsTab.enterSelection = null }
    }
    SideEffect { TouchPhoneDownloadsTab.ownTopBar = ownTopBar }
    DisposableEffect(Unit) {
        onDispose { TouchPhoneDownloadsTab.ownTopBar = false }
    }
    return !ownTopBar
}
