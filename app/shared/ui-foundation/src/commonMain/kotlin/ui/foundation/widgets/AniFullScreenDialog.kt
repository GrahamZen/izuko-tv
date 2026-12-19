/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.window.DialogProperties
import me.him188.ani.app.ui.foundation.dialogs.AniDialog
import me.him188.ani.app.ui.foundation.dialogs.DialogWindowDimAmount
import me.him188.ani.app.ui.foundation.dialogs.PlatformDialogProperties
import me.him188.ani.app.ui.foundation.effects.DialogSystemBarsAppearance
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled

/**
 * 整屏窗口: 盖住整个应用的一页 (第一次连接的配对码、本版新功能、缓存放在哪的引导), 铺满窗口、主题底色不透明、点外面不关.
 * 跟 [AniCenteredPanelDialog] 是一对: 那个是居中的面板, 下层页面透得出来; 这个把下层整个盖住.
 *
 * 返回键给 [onDismissRequest] (独立窗口, 调用方不用再装 BackHandler); 内容自己排版 (留边、焦点, 初始焦点用 `tvWindowInitialFocus`).
 * 不压暗下层: 整页不透明, 进出场时从下面那页直接淡过去.
 *
 * 触屏上 (平板、手机、iPad) 有状态栏与导航条: 窗口铺到系统栏底下, 底色盖满整屏 (不然导航条那一截漏出下层的页面),
 * 内容让开系统栏 (安全区), 系统栏图标照底色的深浅换. 电视上没有系统栏, 窗口照常.
 */
@Composable
fun AniFullScreenDialog(
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    val touch = LocalTvTouchInputEnabled.current
    // 弹窗换弹窗时不播窗口动画 (见 AniDialogSwitch: 通知中心里打开本版新功能)
    AniDialog(
        onDismissRequest = onDismissRequest,
        properties = if (touch) {
            PlatformDialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnClickOutside = false,
                decorFitsSystemWindows = false,
                usePlatformInsets = false,
            )
        } else {
            DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
        },
    ) {
        DialogWindowDimAmount(0f)
        val scheme = MaterialTheme.colorScheme
        if (touch) DialogSystemBarsAppearance(lightBars = scheme.background.luminance() > 0.5f)
        Surface(
            // 不超过窗口: iOS 转屏那一下弹窗拿到不限的约束, 里面可滚的会抛异常 (见 windowSizeCap)
            Modifier.windowSizeCap().fillMaxSize(),
            color = scheme.background,
            contentColor = scheme.onBackground,
        ) {
            if (touch) {
                Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) { content() }
            } else {
                content()
            }
        }
    }
}
