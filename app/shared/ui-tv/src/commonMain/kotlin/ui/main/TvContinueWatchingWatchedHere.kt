/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.subscription.withWatchedHere

/*
 * 「继续观看」来源是订阅 / 订阅的下一集时用的条目, 并上当前用户档本机记的看过 (Bangumi 上没收藏的作品看过的集记在本机,
 * 见 SubscriptionReads.watchedHereFlow): 探索页那一行与系统主屏「接下来播放」都照并好的算接着看哪一集、这一季看完了没有,
 * 同订阅详情、新剧集通知. 「在看」那一种全是收藏着的, 不用并.
 */

/** 订着的番的条目, 并上本机记的看过 [watchedHere] (作品 → 集) */
fun Flow<List<SubjectCollectionInfo>>.withWatchedHere(watchedHere: Flow<Map<Int, Set<Int>>>): Flow<List<SubjectCollectionInfo>> =
    combine(this, watchedHere) { infos, watched -> infos.map { it.withWatchedHere(watched[it.subjectId]) } }

/** 订着的番与接上的下一季 ([TvContinueWatchingSources.nextSeasons]) 都并上本机记的看过 [watched] (作品 → 集) */
fun TvContinueWatchingSources.withWatchedHere(watched: Map<Int, Set<Int>>): TvContinueWatchingSources =
    TvContinueWatchingSources(
        infos.map { it.withWatchedHere(watched[it.subjectId]) },
        nextSeasons.mapValues { (_, info) -> info.withWatchedHere(watched[info.subjectId]) },
    )
