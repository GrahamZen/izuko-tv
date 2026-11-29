/*
 * Copyright (C) 2024 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.rss

import me.him188.ani.app.domain.rss.RssParser_parseTimeUsingKtx
import kotlin.time.Instant

@Suppress("FunctionName")
internal actual fun RssParser_parseTime(text: String): Instant? {
    return RssParser_parseTimeUsingKtx(text)
}
