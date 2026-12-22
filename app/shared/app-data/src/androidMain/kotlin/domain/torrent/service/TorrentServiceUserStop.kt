/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.service

import android.content.Context
import java.io.File

/**
 * 用户在 BT 服务的通知里按了「停止」([ServiceNotification]) 的记号 ([TorrentServiceStopMark]): 服务进程按停止时记下 ([AniTorrentService]),
 * 应用进程照它不在后台重起服务 ([TorrentServiceKeepAlive]).
 *
 * 记在文件里: 两个进程共用应用目录, 用户按停止时应用进程可能不在. 放在缓存目录: 被系统清掉只是后台又会起服务.
 */
internal class TorrentServiceUserStop(context: Context) : TorrentServiceStopMark {
    private val file = File(context.cacheDir, FILE_NAME)

    fun mark() {
        runCatching { file.writeText(System.currentTimeMillis().toString()) }
    }

    override fun isMarked(): Boolean = file.exists()

    override fun clear() {
        runCatching { file.delete() }
    }

    private companion object {
        const val FILE_NAME = "torrent-service-stopped-by-user"
    }
}
