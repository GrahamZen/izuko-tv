/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.selector.SourceCategory

/**
 * 选源设置里挑版本真正读到的几项 ([SourceSelectionService] 经 MediaSelectorFilterSortAlgorithm、MediaSelectionDecider、KindOrder 读的):
 * 数据源类型的先后 ([kindOrder], 即 [MediaSelectorSettings.effectiveKindOrder])、完结作品优先整季 ([preferSeasons]).
 * 这两项变了才算选源设置变了 (订阅照存着的结果重挑, J1.3); 别的 (隐藏完结作品的单集、界面显示、搜索缓存多久、播放时自动选源) 挑版本不看
 * (隐藏完结作品的单集只管播放, 订阅设计 J0).
 */
data class SelectionSettingsKey(
    val kindOrder: List<SourceCategory>,
    val preferSeasons: Boolean,
)

/** 这一套选源设置里挑版本读到的那几项 (见 [SelectionSettingsKey]) */
fun MediaSelectorSettings.selectionKey(): SelectionSettingsKey = SelectionSettingsKey(effectiveKindOrder, preferSeasons)
