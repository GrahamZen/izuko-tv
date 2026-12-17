/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.torrent.anitorrent

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.io.IOException
import kotlinx.io.files.SystemTemporaryDirectory
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createTempFile
import me.him188.ani.utils.io.delete
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.list
import me.him188.ani.utils.io.name
import me.him188.ani.utils.io.writeBytes
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/**
 * 交给引擎的 .torrent 内容要落成临时文件 (native 接口只收路径). 引擎在 startDownload 返回前就读完它, 用完当场删 ([delete]);
 * 进程在这中间被杀、1.1.0-alpha01 及更早的版本 (从来不删) 留下的, 建下载器时一次清掉 ([deleteLeftovers]).
 */
internal object TempTorrentFiles {
    private const val PREFIX = "anitorrent"
    private const val SUFFIX = ".torrent"

    private val logger = logger<TempTorrentFiles>()
    private val lock = SynchronizedObject()

    /** 这个进程里写了还没删的, 清留下的时候跳过 */
    private val inUse = HashSet<String>()

    fun write(data: ByteArray): SystemPath {
        val file = synchronized(lock) {
            SystemPaths.createTempFile(PREFIX, SUFFIX).also { inUse += it.name }
        }
        file.writeBytes(data)
        return file
    }

    fun delete(file: SystemPath) {
        try {
            file.delete()
        } catch (e: IOException) {
            logger.warn(e) { "Failed to delete the temporary torrent file $file" }
        } finally {
            synchronized(lock) { inUse -= file.name }
        }
    }

    /** 删掉临时目录 [directory] 里以前留下的, 返回删了几个 */
    fun deleteLeftovers(directory: SystemPath = SystemTemporaryDirectory.inSystem): Int {
        if (!directory.exists()) return 0
        val deleted = directory.list().map { it.inSystem }.count { file ->
            file.name.startsWith(PREFIX) && file.name.endsWith(SUFFIX) && synchronized(lock) {
                if (file.name in inUse) return@synchronized false
                try {
                    file.delete()
                    true
                } catch (e: IOException) {
                    logger.warn(e) { "Failed to delete the leftover torrent file $file" }
                    false
                }
            }
        }
        if (deleted > 0) logger.info { "Deleted $deleted leftover temporary torrent files" }
        return deleted
    }
}
