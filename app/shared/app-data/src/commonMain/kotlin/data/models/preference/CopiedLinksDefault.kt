/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.models.preference

import me.him188.ani.utils.platform.currentPlatform
import me.him188.ani.utils.platform.isIos

/** 识别复制的链接开没开. 没改过时安卓开、iOS 关: iOS 上每次读剪贴板系统都会先问用户. */
val ThemeSettings.recognizesCopiedLinks: Boolean
    get() = recognizeCopiedLinks ?: !currentPlatform().isIos()
