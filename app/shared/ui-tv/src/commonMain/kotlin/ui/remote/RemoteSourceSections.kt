/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.ui.subject.episode.tv.source.TvSourceType
import me.him188.ani.app.ui.subject.episode.tv.source.tvSourceTypesFlow
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletSourceSection
import kotlin.time.Duration.Companion.milliseconds

/**
 * 控制台选源的「类型」一排 (全部 / 本地 / 网盘 / 在线 / BT, 同平板的数据源面板, 归类见 tabletSourceSectionOf):
 * 播放器标签与缓存页的 `sources` 里每个源带 `sec` ([key]), 网页按它分类、计数.
 */
internal object RemoteSourceSections {
    /** 数据源设置里各实例的类型 (按实例 id); 取不到时为空 (没有候选的源只按资源类型认: BT 是 BT, 其余算在线). */
    fun types(): Map<String, TvSourceType> =
        runBlocking { withTimeoutOrNull(TYPES_TIMEOUT) { tvSourceTypesFlow().first() } } ?: emptyMap()

    /** 网页上的写法. */
    fun key(section: TabletSourceSection): String = when (section) {
        TabletSourceSection.LOCAL -> "local"
        TabletSourceSection.DRIVE -> "drive"
        TabletSourceSection.WEB -> "web"
        TabletSourceSection.BT -> "bt"
    }

    private val TYPES_TIMEOUT = 500.milliseconds
}

/** 「类型」一排用到的网页文案 (见 REMOTE_I18N_TABLE); 类型名「本地」「网盘」「在线」与「全部」表里已有. */
internal fun sourceTypeTexts() = listOf(
    RemoteText("需登录", "Sign-in needed", "需登錄", "需登入"),
    RemoteText("{0} 个异常", "Issues: {0}", "{0} 個異常", "{0} 個異常"),
    RemoteText("这一类数据源没有匹配的结果", "No matching results from this type of source", "這一類數據源沒有匹配的結果", "這一類資料來源沒有符合的結果"),
)
