/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.serialization.Serializable

/** 一类作品 (连载中 / 已完结) 的默认设置 (产品设计 T9、§15): 只决定订上那一刻下载开关 (R5) 的初始值 */
@Serializable
enum class DownloadMode {
    /** 不下载: 只通知; 仍可以在通知、订阅详情里自己挑集下 */
    OFF,

    /** 自动下载: 照用的那一路下 (T8) */
    AUTO,
}

/** 订阅的默认设置 (整台电视一份; 设置「未完结作品」「已完结作品」): 两类作品各一项 ([DownloadMode]). 出厂两类都不下载 */
@Serializable
data class SubscribeDefaults(
    val airing: DownloadMode = DownloadMode.OFF,
    val finished: DownloadMode = DownloadMode.OFF,
) {
    /** [finished] (已完结) 或连载中那一类的默认 */
    fun of(finished: Boolean): DownloadMode = if (finished) this.finished else airing

    /** [finished] 那一类换成 [mode], 另一类不动 */
    fun with(finished: Boolean, mode: DownloadMode): SubscribeDefaults =
        if (finished) copy(finished = mode) else copy(airing = mode)
}
