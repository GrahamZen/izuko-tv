/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import kotlinx.serialization.Serializable
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.app.domain.devicemigration.DataFileRule
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.utils.io.SystemPath

/**
 * 一组下载 (BT 是整个种子, 别的是这一份自己; 见 [ProgressWatch]) 在应用开着时连着没进度累计了 [stalledMillis], 那时组里各份 (按 cacheId) 的进度是 [parts]
 * (重启后有一份的进度变了整组从零算, 没变的照它接着算).
 */
@Serializable
internal data class StallRecord(
    val stalledMillis: Long,
    val parts: Map<String, Float> = emptyMap(),
)

/** 各组下载 (组键: BT 是种子的名额键 [DownloadQueue.slotOf], 别的是 cacheId) 没进度累计的, 只列累计着的 */
@Serializable
internal data class DownloadStallsState(val stalls: Map<String, StallRecord> = emptyMap())

/**
 * 下载监督存「没进度累计了多久」的地方 (存 [FILE_NAME]; 换设备不搬, 下载不跟着搬): 下载监督隔 [DownloadSupervisor.STALL_SAVE_EVERY] 写一次,
 * 进程起来读一次. 写不进、读不出的当没有 (从这次看到它起算).
 */
internal interface DownloadStalls {
    suspend fun read(): Map<String, StallRecord>?
    suspend fun write(stalls: Map<String, StallRecord>): Boolean

    companion object {
        const val FILE_NAME = "download_stalls.json"

        val deviceMigrationRules: DeviceMigrationFileRules = DeviceMigrationFileRules(listOf(DataFileRule.Excluded(FILE_NAME)))

        fun inFile(file: SystemPath): DownloadStalls = object : DownloadStalls {
            private val json = JsonUserDataFile(file, DownloadStallsState.serializer())
            override suspend fun read(): Map<String, StallRecord>? = json.read()?.stalls
            override suspend fun write(stalls: Map<String, StallRecord>): Boolean = json.write(DownloadStallsState(stalls))
        }

        /** 不存 (单测、没登记文件时): 每次进程起来从头算 */
        val None: DownloadStalls = object : DownloadStalls {
            override suspend fun read(): Map<String, StallRecord> = emptyMap()
            override suspend fun write(stalls: Map<String, StallRecord>): Boolean = true
        }
    }
}
