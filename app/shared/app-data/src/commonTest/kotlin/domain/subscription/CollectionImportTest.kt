/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals

class CollectionImportTest {
    @Test
    fun `importable collections leave out subscribed and uncollected ones and group by status keeping recency`() {
        val collections = listOf(
            CollectedSubject(1, "a", UnifiedCollectionType.DONE),
            CollectedSubject(2, "b", UnifiedCollectionType.WISH),
            CollectedSubject(3, "c", UnifiedCollectionType.DOING),
            CollectedSubject(4, "d", UnifiedCollectionType.WISH),
            CollectedSubject(5, "e", UnifiedCollectionType.NOT_COLLECTED),
            CollectedSubject(6, "f", UnifiedCollectionType.DOING),
        )
        assertEquals(listOf(3, 2, 4, 1), importableCollections(collections, subscribed = setOf(6)).map { it.subjectId })
    }
}
