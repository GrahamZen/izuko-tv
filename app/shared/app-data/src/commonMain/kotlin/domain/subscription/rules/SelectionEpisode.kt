/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.MissReason

/**
 * 整部选版本照哪一集认版本 (J1「最近一集」): [episodes] (照条目排好的正片, 见 [scheduledEpisodesOf]) 里播出了的最近一集 (T2, 照 Bangumi 的日期).
 * 电视一集都还没播、有平台先上线了的 (J3.2) 照平台上线了的最近一集. 平台上线的时刻只决定什么时候去查 ([newestReleasedEpisodeOf]), 照电视更新的组不算落后.
 * 没有为 null: 还没开播、连载中的正片都没写播出日期 ([unlistedOf] 判 [MissReason.UNDATED])、没有正片分集. 完结的没写日期的正片当早就播出了, 照算.
 * 自动选版本、整部的版本列表与预览都照它, 选不出就都不查.
 */
internal fun selectionEpisodeOf(episodes: List<ScheduledEpisode>): ScheduledEpisode? = episodes.lastOrNull { it.aired } ?: newestReleasedEpisodeOf(episodes)

/** 首发了的最近一集 (J3.2: 有平台先上线的照平台上线那一刻): 什么时候去选版本、在全站列表里等哪一集照它; 没有为 null */
internal fun newestReleasedEpisodeOf(episodes: List<ScheduledEpisode>): ScheduledEpisode? = episodes.lastOrNull { it.released }
