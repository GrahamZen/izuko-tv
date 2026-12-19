/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.subject

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 这一次登录里从服务端取过收藏没有 ([SubjectCollectionRepository.collectionsFetched]): 取到一页收藏 (哪一类都算) 时记下当时的登录代次,
 * 新登录时清掉. 取过而库里是空的就是真没有收藏, 不是还没同步进来.
 */
internal class CollectionFetchMark {
    private val fetchedGeneration = MutableStateFlow<Int?>(null)

    /** 登录代次 [generation] 时取到了一页收藏 */
    fun fetched(generation: Int) {
        fetchedGeneration.value = generation
    }

    /** 新登录了: 之前取的不算 */
    fun newLogin() {
        fetchedGeneration.value = null
    }

    /** 此刻的登录 ([currentGeneration]) 里取过没有 */
    fun fetchedFlow(currentGeneration: () -> Int): Flow<Boolean> =
        fetchedGeneration.map { it != null && it == currentGeneration() }.distinctUntilChanged()
}
