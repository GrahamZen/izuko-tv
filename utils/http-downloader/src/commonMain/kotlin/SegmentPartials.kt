/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import me.him188.ani.utils.coroutines.update
import kotlin.concurrent.Volatile

/** 这一段收到一半停下时, 收到的留着、下次接着要. */
internal fun SegmentInfo.keepsPartials(options: DownloadOptions): Boolean =
    options.hasSlowConnections && rangeStart != null && rangeEnd != null

/**
 * 每条连接都很慢的下载 (见 [SLOW_CONNECTIONS_HINT]) 里, 各段收到一半的部分: 断网重试、给播放让路、暂停后继续时从那里接着要.
 * 这样的一段要传几分钟、同时开几十段, 每次从头下的话停一次就丢掉一百多 MB.
 *
 * 只记在内存里: 应用重启后不知道文件里的内容有没有真的写进盘 (断电会留下长度对、内容不对的文件), 那一段从头下.
 */
internal class SegmentPartials(private val fileSystem: FileSystem) {
    /** 一段收到一半的文件. */
    class Partial {
        internal val lock = Mutex()

        /** 从这一段开头起已经写进文件的字节数. */
        @Volatile
        var bytes = 0L
    }

    private val partials = MutableStateFlow(persistentMapOf<String, Partial>())

    /**
     * 下 [file] 这一段. 同一段同时只有一处在写: 暂停后马上继续时, 先等上一次的写完、关掉文件, 否则两边写的会错位.
     *
     * @param block 参数是从第几个字节起接着要 (0 是从头), 以及记进度用的 [Partial]
     */
    suspend fun <R> use(file: Path, block: suspend (from: Long, partial: Partial) -> R): R {
        partials.update { if (file.toString() in this) this else put(file.toString(), Partial()) }
        val partial = partials.value[file.toString()] ?: Partial()
        return partial.lock.withLock {
            // 文件被删了、或有没写进去的 (盘满、盘拔了): 从头下
            if (partial.bytes != 0L && fileSystem.metadataOrNull(file)?.size != partial.bytes) partial.bytes = 0
            block(partial.bytes, partial)
        }
    }

    fun bytesOf(file: Path): Long = partials.value[file.toString()]?.bytes ?: 0L

    /** 这一段下完了. */
    fun forget(file: Path) {
        partials.update { remove(file.toString()) }
    }

    /** [files] 都不要了 (任务删了). */
    fun forgetAll(files: Collection<Path>) {
        partials.update { files.fold(this) { map, file -> map.remove(file.toString()) } }
    }
}
