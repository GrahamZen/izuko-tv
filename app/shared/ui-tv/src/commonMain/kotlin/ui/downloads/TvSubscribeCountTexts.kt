/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import me.him188.ani.app.ui.foundation.getPluralStringOffMain
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.pluralStringResource

/*
 * 订阅里带数量的文案分单复数 (英文数量为 1 时写单数, 中文只有一种写法). 界面上当场填数的用 pluralStringResource, 挂起读的用
 * getPluralStringOffMain; 先取好模板、算的时候再填数的 (纯函数读的那几套文案, 见 [tvFill]) 拿 [TvCountText]: 两种写法都先取好, 照数量挑.
 */

/** 带数量的一句的两种写法 (模板, 照 [tvFill] 填): 数量为 1 时 [one], 别的 [other] */
@Immutable
internal data class TvCountText(val one: String, val other: String) {
    /** 两种写法一样 */
    constructor(text: String) : this(text, text)

    /** 数量为 [count] 时的写法 (应用的几种语言里只有英文分单复数, 数量为 1 是单数) */
    fun of(count: Number): String = if (count.toLong() == 1L) one else other
}

/** [resource] 的两种写法, 占位符 [placeholders] 原样留着 (同 stringResource 取模板), 算的时候照数量挑 ([TvCountText.of]) 再填 */
@Composable
internal fun tvCountText(resource: PluralStringResource, vararg placeholders: Any): TvCountText =
    TvCountText(pluralStringResource(resource, 1, *placeholders), pluralStringResource(resource, 2, *placeholders))

/** 同 [tvCountText], 在主线程外读 (通知右栏这类挂起读的) */
internal suspend fun tvCountTextOffMain(resource: PluralStringResource, vararg placeholders: Any): TvCountText =
    TvCountText(getPluralStringOffMain(resource, 1, *placeholders), getPluralStringOffMain(resource, 2, *placeholders))
