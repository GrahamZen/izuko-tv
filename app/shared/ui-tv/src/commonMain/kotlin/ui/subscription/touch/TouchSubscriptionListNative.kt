/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.him188.ani.app.navigation.AniNavigator

/**
 * iPhone、iPad 上「全部订阅」整页由 Swift 画 (系统的导航栏、列表与搜索, 见 me.him188.ani.app.platform.PlatformSubscriptionList), 这里只推内容、
 * 接操作: 画了交 true。别处 (安卓、电脑) 交 false, 调用方照旧画 Compose 那一页 ([TouchSubscriptionListPage])。
 */
@Composable
internal expect fun TouchSubscriptionListNative(navigator: AniNavigator, modifier: Modifier): Boolean
