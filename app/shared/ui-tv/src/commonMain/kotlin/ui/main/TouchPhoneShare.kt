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

/** 用系统的分享面板分享一段文字 (如条目的名字与链接): 安卓是分享选择器, iOS 是系统的分享面板。 */
@Composable
internal expect fun rememberTouchPhoneShareText(): (text: String) -> Unit
