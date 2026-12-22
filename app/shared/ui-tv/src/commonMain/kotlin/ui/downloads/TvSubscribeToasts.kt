/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_toast_joined

/** 两句提示并成一条 (提示一次只显示一条: 一次操作要说两件事时并成一条弹, 不连着弹两条) */
internal suspend fun tvJoinedToast(first: String, second: String): String = getStringOffMain(Lang.tv_subscribe_toast_joined, first, second)
