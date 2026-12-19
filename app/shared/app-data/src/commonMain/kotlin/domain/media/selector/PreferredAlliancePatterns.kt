/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import me.him188.ani.app.data.models.preference.MediaPreference

/**
 * 偏好字幕组 ([MediaPreference.alliancePatterns]) 一条编一个正则, 先后照写的 (选源器挑字幕组、选版本排档都照这个先后).
 * 不是合法正则的 (只写了「*」、括号不成对) 按字面匹配, 不抛: 存着的偏好读出来就能用, 选源、选版本不因为一条写错停下 (同 [compileUserPatterns]).
 * 合法的照原样编 (空白的照旧对上所有字幕组).
 */
fun preferredAllianceRegexes(patterns: List<String>?): List<Regex> =
    patterns.orEmpty().map { pattern -> runCatching { Regex(pattern) }.getOrElse { Regex.fromLiteral(pattern) } }
