/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.app.domain.devicemigration.DataFileRule
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.app.domain.subscription.rules.SubjectMemory
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.utils.io.SystemPath
import kotlin.random.Random

/**
 * 协调器自己记的 (整机一份, 存 [CoordinatorMemory.FILE_NAME]).
 *
 * @property salt 每台设备固定的数, 算错峰 (见 rules.LookTimes.offsetOf)
 * @property subjects 各部记的 (见 [SubjectMemory])
 * @property preferenceChanges J1.3 两套版本偏好各自最近一次变的时刻: 变的那一刻存下 (进程结束不丢), 各部照
 *   [SubjectMemory.preferenceSeenAt] 补 (那一轮读不出来的作品下一轮再补)
 * @property failingSince J3a 各源从几点起一直没答上来 (长期不通的站, 见 [SourceOutages])
 * @property driveSignedInAt J3a 最近一次有启用着的网盘登录上的时刻 (见 [RuleInput.driveSignedInAtMillis]); 没有过为 0
 * @property deniedLines J6.7 这台设备上被视频服务器拒了的在线线路 (源 + 线路, 见 [DeniedLine])
 */
@Serializable
data class CoordinatorMemoryState(
    val salt: Int = 0,
    val subjects: Map<Int, SubjectMemory> = emptyMap(),
    val preferenceChanges: Map<VersionPreferenceKind, Long> = emptyMap(),
    val failingSince: Map<String, Long> = emptyMap(),
    val deniedLines: Map<String, DeniedLine> = emptyMap(),
    val driveSignedInAt: Long = 0,
)

/**
 * [CoordinatorMemoryState] 的读写: 读一次, 之后照内存; 改了就写 (读不懂留 `.unreadable` 当没有, IO 出错不盖文件, 见 [JsonUserDataFile]).
 * 第一次读时没有错峰的数就定一个. 控制台拨给规则的时刻不在这里 (只放内存: 重启后不该还拨着).
 */
class CoordinatorMemory internal constructor(private val file: File) {
    internal interface File {
        suspend fun read(): CoordinatorMemoryState?
        suspend fun write(state: CoordinatorMemoryState): Boolean
    }

    private val lock = Mutex()
    private var loaded: CoordinatorMemoryState? = null

    suspend fun state(): CoordinatorMemoryState = lock.withLock { loadLocked() }

    /** 照 [transform] 改, 变了就写; 返回改后的 (写不进时内存里的照用, 下次改再写) */
    suspend fun update(transform: (CoordinatorMemoryState) -> CoordinatorMemoryState): CoordinatorMemoryState = lock.withLock {
        val current = loadLocked()
        val next = transform(current)
        if (next != current) {
            loaded = next
            file.write(next)
        }
        next
    }

    private suspend fun loadLocked(): CoordinatorMemoryState {
        loaded?.let { return it }
        val read = file.read() ?: CoordinatorMemoryState()
        val state = if (read.salt == 0) read.copy(salt = Random.nextInt(1, Int.MAX_VALUE)) else read
        loaded = state
        return state
    }

    companion object {
        const val FILE_NAME = "subscription_coordinator.json"

        /** 换电视不搬: 错峰的数跟着这台、建过的下载是这台的缓存, 新电视自己重新记 */
        val deviceMigrationRules: DeviceMigrationFileRules = DeviceMigrationFileRules(listOf(DataFileRule.Excluded(FILE_NAME)))
    }
}

/** 存在 [path] 里的协调器记的 */
internal fun coordinatorMemory(path: SystemPath): CoordinatorMemory {
    val json = JsonUserDataFile(path, CoordinatorMemoryState.serializer())
    return CoordinatorMemory(
        object : CoordinatorMemory.File {
            override suspend fun read(): CoordinatorMemoryState? = json.read()
            override suspend fun write(state: CoordinatorMemoryState): Boolean = json.write(state)
        },
    )
}
