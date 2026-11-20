/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidedValue

/**
 * 平板模式 (触屏, 见 [LocalTvTouchInputEnabled]) 的 M3 涟漪: 只画按下, 焦点态层为 0. 给 TV 根部的 CompositionLocalProvider 加这一项,
 * 页面、弹窗与菜单的窗口都跟着继承; 不是平板模式时沿用外面的配置.
 *
 * 平板模式把输入模式一直留在键盘态 (见 [tvTouchKeyboardMode]): 弹窗 / 菜单一打开初始焦点就落在一项上, 点过的按钮也留着焦点,
 * 默认的焦点态层给它们罩一层底, 看着像选中了 (菜单第一项、弹窗的取消、上游页面一进来的返回键). 自己画焦点的控件在触屏上本来就不画
 * (见 FocusHighlight.kt), 这一项管的是 M3 组件自带的那层.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun tvTouchRipple(touchInput: Boolean): ProvidedValue<*> =
    LocalRippleConfiguration provides if (touchInput) TvTouchRippleConfiguration else LocalRippleConfiguration.current

/**
 * 焦点态层为 0 (焦点不画任何东西), 按下的比默认略重一点, 压在模糊底和剧照上也看得出.
 * 按透明度配置的构造器标了过时, 但只有它能同时管到 M3 按钮内部自带的涟漪 (主题级配置只有「透明度 / 内嵌描边」两种焦点样式, 没有「不画」).
 */
@Suppress("DEPRECATION")
@OptIn(ExperimentalMaterial3Api::class)
private val TvTouchRippleConfiguration = RippleConfiguration(
    rippleAlpha = RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = 0f, hoveredAlpha = 0.08f, pressedAlpha = 0.14f),
)
