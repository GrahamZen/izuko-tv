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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import me.him188.ani.app.ui.foundation.tv.TouchRowHighlight
import me.him188.ani.app.ui.foundation.tv.isTouchPhone

/**
 * 手机上列表行的点按照 iOS ([content] 里): 默认的点按效果 (列表行、设置项这类直接用 clickable 的) 换成按下垫灰、松手淡掉 ([TouchRowHighlight])。
 * Material 的按钮、卡片、开关自带的点按效果不动。不是手机时原样。
 * 每套一层 MaterialTheme 都会把默认的点按效果换回水波纹, 所以手机上的几层配色 (TouchPhoneTheme、TvDetailsTheme) 都在 MaterialTheme 里面套它。
 * 窗口在手机与平板宽度之间变时 (平板拉动分屏) 只换提供的值, 组合的结构不变: [content] 底下是整个应用 (导航栈、各页的 ViewModel), 换位置会全部重建。
 */
@Composable
internal fun TouchPhonePressStyle(content: @Composable () -> Unit) {
    val indication = if (isTouchPhone()) TouchRowHighlight else LocalIndication.current
    CompositionLocalProvider(LocalIndication provides indication, content = content)
}
