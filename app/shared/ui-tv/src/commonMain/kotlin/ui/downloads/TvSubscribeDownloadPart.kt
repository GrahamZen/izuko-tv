/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Immutable
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
/*
 * 订阅界面里「下」的那一份 (下载的界面在哪些文件, 见 docs/contributing/code/tv/tv-subscribe-ui.md): 一部作品的 [TvSubscribedDownload].
 * 读它的那几处 (卡上的下载进度、每集的下载状态、下载的提醒) 只看这一份.
 */

/**
 * 一部订阅着的作品「下」的那一份 ([TvSubscribed.download]): 订阅整机一份, 开没开下载 [on] 照订阅记录的下载开关 (R5);
 * [episodes] 是领域层现算的、要下的各集 ([EpisodeStatus.wanted], J2; 集 → 状态), 还没算到为空.
 */
@Immutable
internal data class TvSubscribedDownload(
    val episodes: Map<Int, EpisodeStatus> = emptyMap(),
    val on: Boolean = true,
)
