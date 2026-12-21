/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/**
 * 订着的这几部 ([TvSubscribeModel.subscriptions]) 本地库里哪一集的看过状态变了: 播放器看到 90% 标的、详情页与继续观看上手动标的、
 * 别的设备上看了同步过来的都算. 每变一次发一次; 订阅变了时那一份 (模型自己会重读) 与开始收时的那一份不算.
 * 通知的来源据此当场重读 (新剧集通知跟着消失或出来), 不等每分钟那一拍.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun tvSubscribeWatchedChanges(model: TvSubscribeModel, collections: SubjectCollectionRepository): Flow<Unit> =
    model.subscriptions
        .map { it?.keys.orEmpty() }
        .distinctUntilChanged()
        .flatMapLatest { ids ->
            collections.subjectCollectionsOfflineFlow(ids)
                .map(::tvSubscribeWatchedStates)
                .distinctUntilChanged()
                .drop(1)
        }
        .map { }

/** 每部作品各集的看过状态 (只比这个: 条目别的字段刷新了不算) */
internal fun tvSubscribeWatchedStates(infos: List<SubjectCollectionInfo>): Map<Int, Map<Int, UnifiedCollectionType>> =
    infos.associate { info -> info.subjectId to info.episodes.associate { it.episodeId to it.collectionType } }
