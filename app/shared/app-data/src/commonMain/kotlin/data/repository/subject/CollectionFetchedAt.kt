/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.subject

/**
 * 本地库里一部作品上次从服务端取到的时刻 (见 [SubjectCollectionRepository.collectionFetchedAtOffline]): 条目 [subjectMillis];
 * 分集与看过状态 [episodesMillis] (各集里最早的那一次, 库里没有分集为 null). 跨登录取回来的记 0, 当没取过.
 */
data class CollectionFetchedAt(val subjectMillis: Long, val episodesMillis: Long?)
