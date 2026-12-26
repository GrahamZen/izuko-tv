/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.devicemigration

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.models.user.SelfInfo
import me.him188.ani.app.data.repository.media.ManualBrowseMemories
import me.him188.ani.app.data.persistent.DataStoreJson
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.app.data.persistent.removeAllOf
import me.him188.ani.app.data.repository.player.EpisodeHistories
import me.him188.ani.app.data.repository.user.TokenSave
import me.him188.ani.app.data.repository.user.UserSettingKeys
import me.him188.ani.app.domain.devicemigration.DeviceMigrationExporter.Companion.DANMAKU_FILTER
import me.him188.ani.app.domain.devicemigration.DeviceMigrationExporter.Companion.EPISODE_HISTORIES
import me.him188.ani.app.domain.devicemigration.DeviceMigrationExporter.Companion.MANUAL_BROWSE_MEMORIES
import me.him188.ani.app.domain.devicemigration.DeviceMigrationExporter.Companion.SELF_INFO
import me.him188.ani.app.domain.devicemigration.DeviceMigrationExporter.Companion.TOKENS
import me.him188.ani.app.domain.media.continuation.SubjectSourceTable
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.profile.UserProfileRegistry
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.copyTo
import me.him188.ani.utils.io.delete
import me.him188.ani.utils.io.moveTo
import me.him188.ani.utils.io.writeText
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/**
 * 换电视的新电视一侧: 把旧电视交来的数据写进这台 (见 [DeviceMigrationShared] 前的说明).
 *
 * - 整机共用的 ([applyShared]): 设置换成旧电视的 (缓存目录这类跟着设备走的、每人一份的除外), 其余并进来, 规则见 [DeviceMigrationMerge];
 * - 用户 ([applyProfile]): 这台是刚装好的 (只有一个没登录、没记录的 1 号用户, 见 [canTakeOverPrimary]) 时, 旧电视的 1 号直接放进
 *   这台的 1 号; 其余 (以及这台已经有人用时的全部) 作为新用户加进来, 这台原有的用户不动. 带着他自己的设置 ([applySettings]) 与登录凭据, 搬来的 Bangumi 用户不用重新登录.
 *
 * 写完之后要重启进程: 1 号的库是在开着时逐表换的, Room 与各处的内存缓存不知道.
 */
class DeviceMigrationImporter(
    private val registry: UserProfileRegistry,
    private val currentProfileId: () -> Int,
    /** 当前用户的库. */
    private val currentDatabase: AniDatabase,
    /** 打开某个库文件 (按名字, 在库文件的目录里; 版本旧的在打开时升级). */
    private val openDatabase: (fileName: String) -> AniDatabase,
    /** 库文件的位置 (同 [openDatabase] 的名字). */
    private val databaseFile: (fileName: String) -> SystemPath,
    private val stores: DeviceMigrationStores,
    /** 各功能登记的数据目录里的文件怎么搬 (见 [DataFileRule]); 登记了合并的并进这台的那份. */
    private val fileRules: DeviceMigrationFileRules,
    /** 数据目录: 搬来的文件暂存在这里, 重启时换上 (见 [DeviceMigrationDataFiles]). null = 不写 (测试). */
    private val dataDir: SystemPath? = null,
) {
    /** 这台的库版本. 旧电视的库比它新时打不开 (见 [DeviceMigrationManifest.databaseVersion]). */
    suspend fun databaseVersion(): Int = DeviceMigrationDatabases.userVersion(currentDatabase)

    /**
     * 旧电视的 1 号用户能不能直接放进这台的 1 号: 这台只有 1 号一个用户、正用着他、他没登录 Bangumi、没有收藏与播放记录.
     */
    suspend fun canTakeOverPrimary(): Boolean = withContext(Dispatchers.IO_) {
        if (registry.state.value.profiles.size != 1 || currentProfileId() != UserProfile.PRIMARY_ID) return@withContext false
        val tokens = stores.tokens.data.first()
        if (tokens.refreshToken != null || tokens.accessTokens != null) return@withContext false
        val collections = currentDatabase.subjectCollection()
        collections.countSelfCollected() == 0 &&
                collections.countEpisodesBySelfType(UnifiedCollectionType.DONE) == 0 &&
                currentDatabase.playbackHistoryDao().getActiveRecords().isEmpty()
    }

    suspend fun applyShared(shared: DeviceMigrationShared) = withContext(Dispatchers.IO_) {
        stores.preferences.updateData { existing ->
            PreferenceEntries.toPreferences(DeviceMigrationMerge.preferences(shared.preferences, PreferenceEntries.of(existing)))
        }
        var replacedSubscriptions = emptySet<String>()
        stores.subscriptions.updateData { existing ->
            val merged = DeviceMigrationMerge.subscriptions(shared.subscriptions, existing.list)
            replacedSubscriptions = merged.replacedIds
            existing.copy(list = merged.kept)
        }
        stores.mediaSources.updateData { existing ->
            DeviceMigrationMerge.mediaSources(shared.mediaSources, existing, replacedSubscriptions)
        }
        stores.peerFilterSubscriptions.updateData { existing ->
            existing.copy(list = DeviceMigrationMerge.peerFilterSubscriptions(shared.peerFilterSubscriptions, existing.list))
        }
        stores.nsfwSubjects.updateData { DeviceMigrationMerge.nsfwSubjects(shared.nsfwSubjects, it) }
        logger.info {
            "Device migration: applied ${shared.preferences.size} preferences, ${shared.mediaSources.instances.size} media sources, " +
                    "${shared.subscriptions.size} subscriptions"
        }
    }

    /**
     * 写进一个用户. [database] 是旧电视给的他的库文件快照, 调用后归这里处理 (挪走或删掉).
     *
     * @param shared 整机共用的那份: 旧电视上设置整机一份时, 每个用户都从这里复制
     * @param takeOverPrimary 放进这台的 1 号用户 (要先确认 [canTakeOverPrimary]), 否则新建一个用户
     * @return 这台电视上的这个用户
     */
    suspend fun applyProfile(
        incoming: DeviceMigrationProfile,
        database: SystemPath,
        takeOverPrimary: Boolean,
        shared: DeviceMigrationShared,
    ): UserProfile {
        val settings = incoming.withSettingsOf(shared)
        val target = if (takeOverPrimary) takeOverPrimary(settings, database) else addProfile(settings, database)
        logger.info { "Device migration: user profile ${incoming.profile.id} -> ${target.id} (${target.kind})" }
        return target
    }

    /** 旧电视上设置整机一份时, 把那一份补成他自己的 */
    private fun DeviceMigrationProfile.withSettingsOf(shared: DeviceMigrationShared): DeviceMigrationProfile {
        if (preferences != null) return this
        // 播放线索的表按文件搬来时 (applyDataFiles), 按旧键带来的那份不要: 写了的话重启后表把它当成升级前留下的再导入一遍
        val lineagesComeWithTable = shared.files.any { it.name == SubjectSourceTable.FILE_NAME }
        return copy(
            preferences = shared.preferences.filter { it.key in UserSettingKeys.all },
            subjectPreferences = shared.subjectPreferences.filterNot { lineagesComeWithTable && it.key.startsWith(SubjectSourceTable.LEGACY_KEY_PREFIX) },
            scopedStores = scopedStores + mapOf(
                DANMAKU_FILTER to DataStoreJson.encodeToString(ListSerializer(DanmakuRegexFilter.serializer()), shared.danmakuFilters),
                MANUAL_BROWSE_MEMORIES to DataStoreJson.encodeToString(ManualBrowseMemories.serializer(), shared.manualBrowseMemories),
            ),
        )
    }

    /** 他自己的设置与每部番的偏好写到 [target] 的那几个键 (见 [UserProfile.keyPrefix]) */
    private suspend fun applySettings(incoming: DeviceMigrationProfile, target: UserProfile) {
        suspend fun write(store: DataStore<Preferences>, entries: List<PreferenceEntry>) {
            val own = entries.map { it.copy(key = target.keyPrefix + it.key) }
            store.updateData { existing -> PreferenceEntries.toPreferences(DeviceMigrationMerge.keyed(own, PreferenceEntries.of(existing))) }
        }
        write(stores.preferences, incoming.preferences.orEmpty())
        write(stores.subjectPreferences, incoming.subjectPreferences.orEmpty())
    }

    /**
     * 数据目录里按文件搬的 (见 [DeviceMigrationDataFiles]) 暂存起来, 重启时换上. 用户都写进来之后调 ([profiles]: 搬来的 → 这台上的).
     * - 整机的照搬: 这台同名的换成旧电视的 (同设置);
     * - 登记了合并的 ([DataFileRule.Merged]): 并进这台的那份, 合并读不懂旧电视那份时这台的不动;
     * - 每个用户的: 按这台上的编号改名. 登记成按人的、旧电视上还是整机一份的, 每个搬来的用户都给一份.
     * 名字带路径的不写. 中途出错时暂存的都删掉.
     */
    suspend fun applyDataFiles(shared: DeviceMigrationShared, profiles: List<Pair<DeviceMigrationProfile, UserProfile>>) {
        val dir = dataDir ?: return
        val profileIds = profiles.associate { (incoming, target) -> incoming.profile.id to target.id }
        withContext(Dispatchers.IO_) {
            try {
                for (file in shared.files) {
                    if (!file.isPlainName()) continue
                    if (file.name in fileRules.perProfile) {
                        for ((incoming, target) in profiles) {
                            if (incoming.files.none { it.name == file.name }) DeviceMigrationDataFiles.stage(dir, target.scopedFileName(file.name), file.bytes)
                        }
                        continue
                    }
                    val rule = fileRules.merged[file.name]
                    val bytes = if (rule == null) file.bytes else rule.merge(file.bytes, profileIds) ?: continue
                    DeviceMigrationDataFiles.stage(dir, file.name, bytes)
                }
                for ((incoming, target) in profiles) {
                    for (file in incoming.files) {
                        if (file.isPlainName()) DeviceMigrationDataFiles.stage(dir, target.scopedFileName(file.name), file.bytes)
                    }
                }
            } catch (e: Throwable) {
                withContext(NonCancellable) { DeviceMigrationDataFiles.clearStaged(dir) }
                throw e
            }
        }
        logger.info { "Device migration: staged ${shared.files.size} device files and ${profiles.sumOf { it.first.files.size }} profile files" }
    }

    private fun DeviceMigrationFile.isPlainName() = name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\\' !in name

    /**
     * 先用一个用完就关的连接看一眼: 是 SQLite 库, 版本不比这台新 (更新的库 Room 打开时会整个清掉).
     * 坏文件交给 Room 打开会留下没关的连接.
     */
    private suspend fun checkDatabase(database: SystemPath) {
        val version = try {
            DeviceMigrationDatabases.userVersion(database)
        } catch (e: Exception) {
            throw IllegalArgumentException("The transferred database is not readable", e)
        }
        require(version <= databaseVersion()) { "The transferred database is newer ($version) than this one" }
    }

    private suspend fun addProfile(incoming: DeviceMigrationProfile, database: SystemPath): UserProfile {
        checkDatabase(database)
        val id = registry.reserveId()
        val target = incoming.profile.copy(id = id)
        try {
            withContext(Dispatchers.IO_) {
                deleteDatabaseFiles(target.databaseFileName)
                database.moveOrCopyTo(databaseFile(target.databaseFileName))
            }
            // 打开一次: 旧电视的库版本旧时在这里升级, 文件坏了也在这里发现
            openOnce(target.databaseFileName)
            withContext(Dispatchers.IO_) {
                for ((name, text) in incoming.scopedStores) {
                    if (name in UserProfile.SCOPED_DATASTORE_NAMES) stores.scopedFile(target, name).writeText(text)
                }
            }
            applySettings(incoming, target)
            registry.addReserved(target)
        } catch (e: Throwable) {
            withContext(NonCancellable + Dispatchers.IO_) {
                for (store in listOf(stores.preferences, stores.subjectPreferences)) store.edit { it.removeAllOf(target.keyPrefix) }
                deleteDatabaseFiles(target.databaseFileName)
                for (name in UserProfile.SCOPED_DATASTORE_NAMES) deleteQuietly(stores.scopedFile(target, name))
                deleteQuietly(database)
            }
            throw e
        }
        return target
    }

    private suspend fun takeOverPrimary(incoming: DeviceMigrationProfile, database: SystemPath): UserProfile {
        check(currentProfileId() == UserProfile.PRIMARY_ID) { "Only the primary profile can be taken over" }
        checkDatabase(database)
        try {
            withContext(Dispatchers.IO_) {
                deleteDatabaseFiles(STAGING_DATABASE)
                database.moveOrCopyTo(databaseFile(STAGING_DATABASE))
            }
            // 先升到与这台相同的版本, 两边的表与列才对得上
            openOnce(STAGING_DATABASE)
            DeviceMigrationDatabases.copyInto(currentDatabase, databaseFile(STAGING_DATABASE))
        } finally {
            withContext(NonCancellable + Dispatchers.IO_) {
                deleteDatabaseFiles(STAGING_DATABASE)
                deleteQuietly(database)
            }
        }
        stores.tokens.updateData { incoming.decode(TOKENS, TokenSave.serializer()) ?: TokenSave.Initial }
        stores.selfInfo.updateData { incoming.decode(SELF_INFO, SelfInfo.serializer().nullable) }
        stores.episodeHistories.updateData { incoming.decode(EPISODE_HISTORIES, EpisodeHistories.serializer()) ?: EpisodeHistories.Empty }
        stores.danmakuFilters.updateData { own ->
            DeviceMigrationMerge.danmakuFilters(incoming.decode(DANMAKU_FILTER, ListSerializer(DanmakuRegexFilter.serializer())).orEmpty(), own)
        }
        stores.manualBrowseMemories.updateData { own ->
            incoming.decode(MANUAL_BROWSE_MEMORIES, ManualBrowseMemories.serializer())?.let { DeviceMigrationMerge.manualBrowseMemories(it, own) } ?: own
        }
        val target = incoming.profile.copy(id = UserProfile.PRIMARY_ID)
        applySettings(incoming, target)
        registry.update(UserProfile.PRIMARY_ID) { target }
        return target
    }

    private suspend fun openOnce(fileName: String) {
        val database = openDatabase(fileName)
        try {
            DeviceMigrationDatabases.userVersion(database)
        } finally {
            database.close()
        }
    }

    /** 库文件连同 SQLite 旁边的几个文件与 Room 的文件锁. */
    private fun deleteDatabaseFiles(fileName: String) {
        for (suffix in listOf("", "-wal", "-shm", "-journal", ".lck")) deleteQuietly(databaseFile(fileName + suffix))
    }

    /** 收尾时删不掉 (还被谁开着) 只记一笔, 不盖掉原来的异常. */
    private fun deleteQuietly(file: SystemPath) {
        try {
            file.delete()
        } catch (e: Exception) {
            logger.warn { "Device migration: failed to delete $file: ${e::class.simpleName}" }
        }
    }

    private fun SystemPath.moveOrCopyTo(target: SystemPath) {
        try {
            moveTo(target)
        } catch (e: Exception) {
            // 不在同一个文件系统上时挪不了
            copyTo(target)
            delete()
        }
    }

    private fun <T> DeviceMigrationProfile.decode(name: String, serializer: KSerializer<T>): T? {
        val text = scopedStores[name] ?: return null
        return try {
            DataStoreJson.decodeFromString(serializer, text)
        } catch (e: Exception) {
            // 内容里可能有登录凭据, 不进日志
            logger.warn { "Device migration: failed to read $name of user profile ${profile.id}: ${e::class.simpleName}" }
            null
        }
    }

    private companion object {
        private val logger = logger<DeviceMigrationImporter>()

        /** 接管 1 号用户时, 搬来的库先放在这里升级版本, 拷完就删. */
        const val STAGING_DATABASE = "device_migration_incoming.db"
    }
}
