/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.getSystemResourceEnvironment

/**
 * 通知中心取文案用的语言 (见 [TvNotices.shown]): 列出来的标题、摘要、说明与按钮是在后台照取的那一刻的语言取好存着的, 换了语言要重算.
 * [current] 是此刻取文案照的那一套 (资源环境: 语言、文字、地区; 安卓上跟着进程默认语言, 设置里切语言、系统语言变了都会换);
 * 每次 [check] 记下它, 跟上次记下的不一样时 [changes] 发一次. 头一次记下的不算换了.
 */
internal class TvNoticeLanguage<T : Any>(private val current: () -> T?) {
    private val last = MutableStateFlow<T?>(null)

    /** 记下此刻的语言 (取不到时不动) */
    fun check() {
        current()?.let { last.value = it }
    }

    /** 语言换了 (同一种不重复发) */
    val changes: Flow<Unit> = last.filterNotNull().drop(1).map { }
}

/** 通知中心用的那一份: 照资源库取文案时的环境 */
internal fun tvNoticeLanguage(): TvNoticeLanguage<Any> = TvNoticeLanguage { runCatching { getSystemResourceEnvironment() }.getOrNull() }
