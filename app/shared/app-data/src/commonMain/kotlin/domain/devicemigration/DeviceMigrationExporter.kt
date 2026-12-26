/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.devicemigration

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.persistent.DataStoreJson
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.app.data.persistent.database.DeviceAniDatabase
import me.him188.ani.app.data.persistent.ownedBy
import me.him188.ani.app.data.repository.media.ManualBrowseMemories
import me.him188.ani.app.data.repository.user.TokenSave
import me.him188.ani.app.data.repository.user.UserSettingKeys
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.profile.UserProfileRegistry
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.readText
import me.him188.ani.app.data.repository.subject.readSubjectRewatches
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences

/**
 * 换电视的旧电视一侧: 交出清单、整机数据、每个用户的配置与库文件快照 (见 [DeviceMigrationShared] 前的说明).
 *
 * 任何一个用户都能交: 当前用户用开着的库, 1 号用户用 [deviceDatabase], 其余临时打开他的库文件、用完关掉
 * (同一个文件不能再开第二个 Room 实例, 同 `ProfileArchiver`).
 */
class DeviceMigrationExporter(
    private val registry: UserProfileRegistry,
    private val currentProfileId: () -> Int,
    /** 当前用户的库. */
    private val currentDatabase: AniDatabase,
    private val deviceDatabase: DeviceAniDatabase,
    /** 打开某个用户的库文件 (当前用户与 1 号用户除外: 它们已经开着). */
    private val openDatabase: (fileName: String) -> AniDatabase,
    private val stores: DeviceMigrationStores,
    /**
     * 当前用户的播放线索 (键 → 内容): 按存在选源偏好里时的键带过去, 只认这种的版本也接得上 (见 SubjectSourceTable). 每个用户自己的按文件搬.
     */
    private val playedLineages: suspend () -> Map<String, String> = { emptyMap() },
    private val appVersion: String,
    /** 某个用户的重温记录 (见 `SubjectRewatch`): 快照里重温中的番按开始时的看过算, 重温不跟去新电视. null = 不看重温 (测试). */
    private val rewatchFile: (UserProfile) -> SystemPath? = { null },
    /** 各功能登记的数据目录里的文件怎么搬 (见 [DataFileRule]). */
    private val fileRules: DeviceMigrationFileRules,
    /** 数据目录: 顶层的文件按 [DeviceMigrationDataFiles] 搬. null = 不搬 (测试). */
    private val dataDir: SystemPath? = null,
) {
    suspend fun manifest(): DeviceMigrationManifest = withContext(Dispatchers.IO_) {
        DeviceMigrationManifest(
            appVersion = appVersion,
            databaseVersion = DeviceMigrationDatabases.userVersion(currentDatabase),
            profiles = registry.state.value.profiles.map { profile ->
                withDatabase(profile) { database ->
                    DeviceMigrationProfileSummary(
                        id = profile.id,
                        name = profile.name,
                        kind = profile.kind,
                        loggedIn = !profile.isLocal && readTokens(profile)?.let { it.refreshToken != null || it.accessTokens != null } == true,
                        collections = database.subjectCollection().countSelfCollected(),
                        playbackRecords = database.playbackHistoryDao().getActiveRecords().size,
                    )
                }
            },
            mediaSources = stores.mediaSources.data.first().instances.size,
            subscriptions = stores.subscriptions.data.first().list.size,
        )
    }

    suspend fun shared(): DeviceMigrationShared = withContext(Dispatchers.IO_) {
        val primary = UserProfile(UserProfile.PRIMARY_ID)
        val lineages = if (currentProfileId() == UserProfile.PRIMARY_ID) playedLineages() else emptyMap()
        DeviceMigrationShared(
            preferences = ownEntries(stores.preferences, primary),
            subjectPreferences = ownEntries(stores.subjectPreferences, primary) +
                    lineages.map { (key, value) -> PreferenceEntry(key, PreferenceEntry.Type.STRING, value) },
            mediaSources = stores.mediaSources.data.first(),
            subscriptions = stores.subscriptions.data.first().list,
            peerFilterSubscriptions = stores.peerFilterSubscriptions.data.first().list,
            danmakuFilters = decodeScoped(primary, DANMAKU_FILTER, ListSerializer(DanmakuRegexFilter.serializer())).orEmpty(),
            manualBrowseMemories = decodeScoped(primary, MANUAL_BROWSE_MEMORIES, ManualBrowseMemories.serializer()) ?: ManualBrowseMemories.Empty,
            nsfwSubjects = stores.nsfwSubjects.data.first(),
            files = dataDir?.let { DeviceMigrationDataFiles.deviceFiles(it, fileRules) }.orEmpty(),
        )
    }

    /** @return 没有这个用户时为 `null` */
    suspend fun profile(id: Int): DeviceMigrationProfile? = withContext(Dispatchers.IO_) {
        val profile = registry.find(id) ?: return@withContext null
        DeviceMigrationProfile(
            profile = profile,
            scopedStores = UserProfile.SCOPED_DATASTORE_NAMES.mapNotNull { name ->
                readScoped(profile, name)?.let { name to it }
            }.toMap(),
            files = dataDir?.let { DeviceMigrationDataFiles.profileFiles(it, profile.id, fileRules) }.orEmpty(),
            preferences = ownEntries(stores.preferences, profile).filter { it.key in UserSettingKeys.all },
            subjectPreferences = ownEntries(stores.subjectPreferences, profile),
        )
    }

    /** 几个用户共用的 [store] 里 [profile] 自己的那几条, 键不带用户前缀; 1 号用户的没有前缀, 整机的也在里面 */
    private suspend fun ownEntries(store: DataStore<Preferences>, profile: UserProfile): List<PreferenceEntry> =
        PreferenceEntries.of(store.data.first().ownedBy(profile.keyPrefix)).filter { !UserProfile.isPrefixedKey(it.key) }

    /**
     * 把用户 [id] 的库拍一份快照写到 [target] (见 [DeviceMigrationDatabases.snapshot]).
     * @return 没有这个用户时为 `false`
     */
    suspend fun snapshotDatabase(id: Int, target: SystemPath): Boolean {
        val profile = registry.find(id) ?: return false
        val rewatches = rewatchFile(profile)?.let { readSubjectRewatches(it) }.orEmpty()
        withDatabase(profile) { DeviceMigrationDatabases.snapshot(it, target, rewatches) }
        return true
    }

    private suspend fun <R> withDatabase(profile: UserProfile, block: suspend (AniDatabase) -> R): R {
        val isCurrent = profile.id == currentProfileId()
        val database = when {
            isCurrent -> currentDatabase
            profile.isPrimary -> deviceDatabase.database
            else -> openDatabase(profile.databaseFileName)
        }
        try {
            return block(database)
        } finally {
            if (!isCurrent && !profile.isPrimary) database.close()
        }
    }

    private fun readScoped(profile: UserProfile, name: String): String? {
        val file = stores.scopedFile(profile, name)
        return if (file.exists()) file.readText() else null
    }

    private fun readTokens(profile: UserProfile): TokenSave? = decodeScoped(profile, TOKENS, TokenSave.serializer())

    private fun <T> decodeScoped(profile: UserProfile, name: String, serializer: KSerializer<T>): T? = readScoped(profile, name)?.let { text ->
        runCatching { DataStoreJson.decodeFromString(serializer, text) }.getOrNull()
    }

    internal companion object {
        /** 登录凭据那份按人配置的名字 (见 [UserProfile.SCOPED_DATASTORE_NAMES]). */
        const val TOKENS = "authSession"
        const val SELF_INFO = "selfInfo"
        const val EPISODE_HISTORIES = "episodeHistories"
        const val DANMAKU_FILTER = "danmakuFilter"
        const val MANUAL_BROWSE_MEMORIES = "manualBrowseMemories"
    }
}
