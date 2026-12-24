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
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * 手机上通知中心那一页 (页面导航里的 `NavRoutes.Notices`) 的内容: 实现在 ui-tv, 由装电视界面的地方提供; 没装时为 null。
 */
val LocalTouchPhoneNoticesPage: ProvidableCompositionLocal<(@Composable (Modifier) -> Unit)?> = staticCompositionLocalOf { null }

/**
 * 手机上 Web 控制台那一页 (页面导航里的 `NavRoutes.TvWebConsole`) 的内容, 参数是停在哪一页 (`NavRoutes.TvWebConsole.page`): 实现在 ui-tv, 由装电视界面的地方提供; 没装时为 null。
 */
val LocalTouchPhoneWebConsolePage: ProvidableCompositionLocal<(@Composable (page: String?, Modifier) -> Unit)?> = staticCompositionLocalOf { null }

/**
 * 手机与 iPad 上「全部订阅」那一页 (页面导航里的 `NavRoutes.SubscriptionList`) 的内容: 实现在 ui-tv, 由装电视界面的地方提供; 没装时为 null。
 */
val LocalTouchSubscriptionListPage: ProvidableCompositionLocal<(@Composable (Modifier) -> Unit)?> = staticCompositionLocalOf { null }
