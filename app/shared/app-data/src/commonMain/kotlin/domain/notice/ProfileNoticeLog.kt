/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.notice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.him188.ani.app.data.models.notice.NoticeLog
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.files
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/**
 * 一个用户档的通知记录 ([NoticeLog]: 消息、看过与读过、不知道时间的那几条第一次出现的时刻), 给 [Notices] 用. 存在这个档自己的文件里
 * ([FILE_NAME], 别的档带用户后缀, 见 [profileNoticesFile]): 换电视跟着这个档走, 删用户档时一起删. 还没有文件时从空的开始.
 * 读、改、写在一把锁里.
 */
internal class ProfileNoticeLog(private val store: Store) : Settings<NoticeLog> {
    internal interface Store {
        /** 还没有文件 (或读不出来) 为 null */
        suspend fun read(): NoticeLog?

        /** 写成了没有 */
        suspend fun write(log: NoticeLog): Boolean
    }

    private val lock = Mutex()

    /** null = 还没读 */
    private val current = MutableStateFlow<NoticeLog?>(null)

    override val flow: Flow<NoticeLog> = flow {
        current.value ?: lock.withLock { load() }
        emitAll(current.filterNotNull())
    }

    override suspend fun set(value: NoticeLog) = update { value }

    /** 没改时不写文件. 写不进文件时内存里的照用 (这个进程里看到的是改过的), 下一次改再写. */
    override suspend fun update(update: NoticeLog.() -> NoticeLog) {
        lock.withLock {
            val before = load()
            val after = before.update()
            if (after == before) return
            current.value = after
            if (!store.write(after)) logger.warn { "ProfileNoticeLog: the notices were not written, keeping them in memory" }
        }
    }

    private suspend fun load(): NoticeLog {
        current.value?.let { return it }
        val log = store.read() ?: NoticeLog.Empty
        current.value = log
        return log
    }

    companion object {
        /** 1 号用户档的文件名 (别的档见 [UserProfile.scopedFileName]) */
        const val FILE_NAME = "notices.json"

        private val logger = logger<ProfileNoticeLog>()
    }
}

/** [profile] 的通知记录文件, 在应用的数据目录下; 删用户时一起删. */
fun profileNoticesFile(context: Context, profile: UserProfile): SystemPath =
    context.files.dataDir.resolve(profile.scopedFileName(ProfileNoticeLog.FILE_NAME))

/** [profile] 的通知记录 (见 [ProfileNoticeLog]). */
fun profileNoticeLog(context: Context, profile: UserProfile): Settings<NoticeLog> =
    ProfileNoticeLog(FileNoticeLogStore(profileNoticesFile(context, profile)))

internal class FileNoticeLogStore(file: SystemPath) : ProfileNoticeLog.Store {
    private val file = JsonUserDataFile(file, NoticeLog.serializer())

    override suspend fun read(): NoticeLog? = file.read()
    override suspend fun write(log: NoticeLog): Boolean = file.write(log)
}
