/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.preference.CloudDriveAddedShares
import me.him188.ani.app.data.models.preference.DriveAddedShare
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.app.domain.tvremote.TvSyncJson

/** 给每部番自己添加的分享 (按网盘、条目、分享认): [TvSyncMediaSourcesPart] 里的一部分 */
internal class TvSyncAddedShares(
    private val shares: Settings<CloudDriveAddedShares>,
    /** 给这个网盘加了第一个分享: 要有打开它们的那个数据源 */
    private val ensureShareSource: suspend (driveId: String) -> Unit,
) {
    val changes: Flow<Unit> get() = shares.flow.map { }

    suspend fun read(): Map<String, TvSyncLocal> = buildMap {
        for ((driveId, added) in shares.flow.first().drives) {
            for ((subjectId, list) in added.subjects) for (share in list) {
                // 记下的剧集文件各设备自己打开分享时再记
                val value = TvSyncJson.encodeToJsonElement(DriveAddedShare.serializer(), share.copy(files = emptyList()))
                put("$SHARE$driveId:$subjectId:${share.shareId}", TvSyncLocal(value))
            }
        }
    }

    suspend fun write(all: Map<String, TvSyncEntry>) {
        val entries = all.under(SHARE)
        if (entries.isEmpty()) return
        val addedTo = HashSet<String>()
        var next: CloudDriveAddedShares = shares.flow.first()
        for ((key, entry) in entries) {
            val (driveId, subject, shareId) = key.split(':', limit = 3).takeIf { it.size == 3 } ?: continue
            val subjectId = subject.toIntOrNull() ?: continue
            val current = next.of(driveId)
            next = if (entry.gone) {
                next.with(driveId, current.minus(subjectId, shareId))
            } else {
                addedTo += driveId
                next.with(driveId, current.plus(subjectId, TvSyncJson.decodeFromJsonElement(DriveAddedShare.serializer(), entry.value)))
            }
        }
        shares.set(next)
        addedTo.forEach { ensureShareSource(it) }
    }

    companion object {
        const val SHARE = "share:"
    }
}
