/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 平台自己的返回手势 (iOS 的左边缘右滑): Compose 把它交给返回事件分发器, 默认由页面导航直接回上一页 (拖的时候页面跟着手指走),
 * 同左上角的返回. 返回前要先做别的地方 (关看大图、退出全屏 / 多选、设置页退一层、两栏退回列表、详情页缩回海报墙) 用
 * [BackHandlerWithGesture] / [PlatformBackGestureHandler] 也接这一下: 它们在页面里, 组合得比页面导航晚, 先接到; 打开着的弹窗、菜单又在它们前面.
 * 别的 [BackHandler] 只管返回键 (遥控器的分层: 焦点回首卡、回输入框等), 不接手势.
 *
 * 安卓的返回手势本来就经 [BackHandler], 不提供这个; iOS 由应用提供.
 */
interface PlatformBackGesture {
    @Composable
    fun Handler(enabled: Boolean, onBack: () -> Unit)
}

val LocalPlatformBackGesture: ProvidableCompositionLocal<PlatformBackGesture?> = staticCompositionLocalOf { null }

/** 只接平台的返回手势 (见 [PlatformBackGesture]), 不接返回键. 不在返回栈栈顶的页面不接. */
@Composable
fun PlatformBackGestureHandler(enabled: Boolean = true, onBack: () -> Unit) {
    LocalPlatformBackGesture.current?.Handler(enabled && LocalPageIsForeground.current.value, onBack)
}

/** 同 [BackHandler], 平台的返回手势也接 (见 [PlatformBackGesture]). */
@Composable
fun BackHandlerWithGesture(enabled: Boolean = true, onBack: () -> Unit) {
    BackHandler(enabled, onBack)
    PlatformBackGestureHandler(enabled, onBack)
}
