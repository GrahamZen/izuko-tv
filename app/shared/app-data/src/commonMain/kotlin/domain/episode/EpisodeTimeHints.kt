/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.episode

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.network.schedule.SiteTimes

/**
 * 各部作品的 [SubjectTimeHints], 整个进程一份, 只在内存里: 界面各处手里有条目就要当场算各集的时刻, 不能挂起去读.
 * 内容来自时间表缓存里各站点与电视差多少与首周连播表 (两样都落盘), 启动时挂上 ([attach]), 那两样变了跟着变. 没有的当 [SubjectTimeHints.None].
 */
object EpisodeTimeHints {
    private val _hints = MutableStateFlow<Map<Int, SubjectTimeHints>>(emptyMap())

    /** 此刻知道的 (作品 → 提示); 变了就发 */
    val hints: StateFlow<Map<Int, SubjectTimeHints>> = _hints.asStateFlow()

    fun of(subjectId: Int): SubjectTimeHints = _hints.value[subjectId] ?: SubjectTimeHints.None

    /** 进程启动时挂一次: [siteTimes] 作品 → 各站点与电视差多少; [doublePremieres] 首周连播两集的作品 */
    fun attach(scope: CoroutineScope, siteTimes: Flow<Map<Int, SiteTimes>>, doublePremieres: Flow<Set<Int>>) {
        scope.launch {
            combine(siteTimes.distinctUntilChanged(), doublePremieres, ::hintsOf).collect { _hints.value = it }
        }
    }

    internal fun hintsOf(siteTimes: Map<Int, SiteTimes>, doublePremieres: Set<Int>): Map<Int, SubjectTimeHints> =
        (siteTimes.keys + doublePremieres).associateWith { hintsOf(siteTimes[it] ?: SiteTimes(), it in doublePremieres) }
            .filterValues { it != SubjectTimeHints.None }

    internal fun hintsOf(siteTimes: SiteTimes, doublePremiere: Boolean) = SubjectTimeHints(siteTimes.streamLead, doublePremiere, siteTimes.siteOffset)
}

/** 这部作品的 [SubjectTimeHints] */
val SubjectCollectionInfo.timeHints: SubjectTimeHints get() = EpisodeTimeHints.of(subjectId)
