/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.persistent.database.dao

import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/** 一部收藏只取编号、名字与收藏状态 ([SubjectCollectionDao.collectedNames]): 导入收藏列全部收藏时不读整行 */
data class CollectedSubjectRow(
    val subjectId: Int,
    val name: String,
    val nameCn: String,
    val collectionType: UnifiedCollectionType,
)
