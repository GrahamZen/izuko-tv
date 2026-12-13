/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.datasources.dmhy.impl.protocol

import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.datasources.api.topic.FileSize.Companion.Unspecified
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes

/**
 * 列表页「大小」一栏的文字: 「430.1MB」「1.2GB」「0.5TB」「12KB」「166Bytes」「0B」(数字与单位间可以有空格, 单位不分大小写, 「MiB」这类同「MB」按 1024 算).
 * 认不出的这一条大小未知 ([Unspecified]), 不抛异常: 一条资源的大小写法古怪不能让整页结果作废.
 */
internal fun dmhySizeOf(text: String): FileSize {
    val match = SIZE.matchEntire(text.trim()) ?: return Unspecified
    val number = match.groupValues[1].toDoubleOrNull() ?: return Unspecified
    val unit = when (match.groupValues[2].uppercase()) {
        "T" -> 1024.0 * 1024 * 1024 * 1024
        "G" -> 1024.0 * 1024 * 1024
        "M" -> 1024.0 * 1024
        "K" -> 1024.0
        else -> 1.0
    }
    return (number * unit).toLong().bytes
}

private val SIZE = Regex("""(\d+(?:\.\d+)?)\s*([TGMK]?)(?:i?B|Bytes?)""", RegexOption.IGNORE_CASE)
