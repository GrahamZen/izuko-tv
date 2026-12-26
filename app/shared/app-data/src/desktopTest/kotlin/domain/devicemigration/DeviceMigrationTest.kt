/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.devicemigration

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.models.user.SelfInfo
import me.him188.ani.app.data.persistent.create
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.app.data.persistent.database.AniDatabaseConstructor
import me.him188.ani.app.data.persistent.database.DeviceAniDatabase
import me.him188.ani.app.data.persistent.database.dao.PlaybackHistoryRecordEntity
import me.him188.ani.app.data.persistent.database.dao.SearchHistoryEntity
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheInfoEntity
import me.him188.ani.app.data.repository.media.ManualBrowseMemories
import me.him188.ani.app.data.repository.media.MediaSourceSaves
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionsSaveData
import me.him188.ani.app.data.repository.player.EpisodeHistories
import me.him188.ani.app.data.repository.realTimeTest
import me.him188.ani.app.data.repository.testSubjectCollectionEntity
import me.him188.ani.app.data.repository.torrent.peer.PeerFilterSubscriptionsSaveData
import me.him188.ani.app.data.repository.user.TokenSave
import me.him188.ani.app.data.repository.user.UserSettingKeys
import me.him188.ani.app.domain.mediasource.instance.MediaSourceSave
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscription
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.profile.UserProfileKind
import me.him188.ani.app.domain.profile.UserProfileRegistry
import me.him188.ani.app.domain.profile.UserProfilesSave
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.DOING
import me.him188.ani.datasources.api.topic.UnifiedCollectionType.WISH
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.toKtPath
import me.him188.ani.utils.io.writeBytes
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.him188.ani.app.domain.media.continuation.SubjectSourceRow
import me.him188.ani.app.domain.media.continuation.SubjectSourceTable
import me.him188.ani.app.domain.media.fetch.SiteCooling
import me.him188.ani.app.domain.media.continuation.SubjectSourcesState

/**
 * 换电视 (DeviceMigrationExporter → DeviceMigrationImporter): 两台「电视」各有自己的库文件与 DataStore 文件, 走一遍旧电视交出、新电视写进.
 */
class DeviceMigrationTest {
    private val dir = createTempDirectory("device-migration").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tvs = mutableListOf<Tv>()

    @AfterTest
    fun cleanup() {
        tvs.forEach { it.close() }
        scope.cancel()
        dir.deleteRecursively()
    }

    /**
     * 一台电视: 库文件、按人配置与整机的 DataStore 都在自己的目录下. 数据目录里的文件照应用自带的规则搬, 再加上 [extraRules]
     * (当作另一个功能登记的那一份).
     */
    private inner class Tv(
        name: String,
        profiles: List<UserProfile>,
        private val currentId: Int = UserProfile.PRIMARY_ID,
        extraRules: (Tv) -> List<DataFileRule> = { emptyList() },
    ) {
        val root = File(dir, name).apply { mkdirs() }
        val registry: UserProfileRegistry = run {
            val file = File(root, "user-profiles.json")
            val save = UserProfilesSave(profiles, currentId, profiles.maxOf { it.id } + 1)
            file.writeText(DeviceMigrationJson.encodeToString(UserProfilesSave.serializer(), save))
            UserProfileRegistry.load(file.toKtPath().inSystem)
        }
        private val opened = mutableListOf<AniDatabase>()

        fun dbFile(fileName: String): SystemPath = File(root, "db/$fileName").also { it.parentFile.mkdirs() }.toKtPath().inSystem

        fun open(fileName: String): AniDatabase =
            Room.databaseBuilder<AniDatabase>(File(root, "db/$fileName").also { it.parentFile.mkdirs() }.path) { AniDatabaseConstructor.initialize() }
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
                .also { opened += it }

        /** 数据目录 (顶层的文件按文件搬, 见 DeviceMigrationDataFiles) */
        val files: File = File(root, "files").apply { mkdirs() }
        val dataDir: SystemPath = files.toKtPath().inSystem

        fun table(profileId: Int = 1): SubjectSourcesState = File(files, UserProfile(profileId).scopedFileName(SubjectSourceTable.FILE_NAME)).takeIf { it.exists() }
            ?.let { DeviceMigrationJson.decodeFromString(SubjectSourcesState.serializer(), it.readText()) } ?: SubjectSourcesState()

        fun writeTable(state: SubjectSourcesState, profileId: Int = 1) =
            File(files, UserProfile(profileId).scopedFileName(SubjectSourceTable.FILE_NAME)).writeText(DeviceMigrationJson.encodeToString(SubjectSourcesState.serializer(), state))

        val currentProfile get() = registry.find(currentId)!!
        val current = open(currentProfile.databaseFileName)
        val device = if (currentId == UserProfile.PRIMARY_ID) current else open(UserProfile.PRIMARY_DATABASE_FILE_NAME)

        fun scopedFile(profile: UserProfile, name: String): SystemPath =
            File(root, "ds/${profile.scopedFileName(name)}.json").also { it.parentFile.mkdirs() }.toKtPath().inSystem

        private fun <T> store(serializer: KSerializer<T>, default: T, file: () -> SystemPath) =
            DataStoreFactory.create(serializer, { default }, corruptionHandler = null, scope = scope, produceFile = file)

        private fun preferences(fileName: String) =
            PreferenceDataStoreFactory.create(scope = scope) { File(root, "ds/$fileName.preferences_pb").also { it.parentFile.mkdirs() } }

        val stores = DeviceMigrationStores(
            preferences = preferences("preferences"),
            subjectPreferences = preferences("preferredAlliances"),
            mediaSources = store(MediaSourceSaves.serializer(), MediaSourceSaves.Empty) { scopedFile(UserProfile(1), "mediaSourceSaves") },
            subscriptions = store(MediaSourceSubscriptionsSaveData.serializer(), MediaSourceSubscriptionsSaveData.Default.copy(list = emptyList())) {
                scopedFile(UserProfile(1), "mediaSourceSubscription")
            },
            peerFilterSubscriptions = store(PeerFilterSubscriptionsSaveData.serializer(), PeerFilterSubscriptionsSaveData(emptyList())) {
                scopedFile(UserProfile(1), "peerFilterSubscription")
            },
            danmakuFilters = store(ListSerializer(DanmakuRegexFilter.serializer()), emptyList()) { scopedFile(UserProfile(1), "danmakuFilter") },
            manualBrowseMemories = store(ManualBrowseMemories.serializer(), ManualBrowseMemories.Empty) { scopedFile(UserProfile(1), "manualBrowseMemories") },
            nsfwSubjects = store(ListSerializer(Int.serializer()), emptyList()) { scopedFile(UserProfile(1), "subjectNsfw") },
            tokens = store(TokenSave.serializer(), TokenSave.Initial) { scopedFile(currentProfile, "authSession") },
            selfInfo = store(SelfInfo.serializer().nullable, null) { scopedFile(currentProfile, "selfInfo") },
            episodeHistories = store(EpisodeHistories.serializer(), EpisodeHistories.Empty) { scopedFile(currentProfile, "episodeHistories") },
            scopedFile = ::scopedFile,
        )

        val fileRules = DeviceMigrationFileRules.of(
            listOf(builtInDataFileRules(), DeviceMigrationFileRules(extraRules(this))),
        )

        val exporter = DeviceMigrationExporter(
            registry = registry,
            currentProfileId = { currentId },
            currentDatabase = current,
            deviceDatabase = DeviceAniDatabase(device),
            openDatabase = ::open,
            stores = stores,
            appVersion = "1.0.6",
            fileRules = fileRules,
            dataDir = dataDir,
        )
        val importer = DeviceMigrationImporter(
            registry = registry,
            currentProfileId = { currentId },
            currentDatabase = current,
            openDatabase = ::open,
            databaseFile = ::dbFile,
            stores = stores,
            fileRules = fileRules,
            dataDir = dataDir,
        )

        fun close() {
            opened.forEach { runCatching { it.close() } }
        }

        init {
            tvs += this
        }
    }

    private fun source(instanceId: String, factory: String, subscriptionId: String? = null, arguments: Map<String, String?> = emptyMap()) =
        MediaSourceSave(
            instanceId = instanceId, mediaSourceId = factory, factoryId = FactoryId(factory), isEnabled = true,
            config = MediaSourceConfig(arguments = arguments, subscriptionId = subscriptionId),
        )

    private fun subscription(id: String, url: String) = MediaSourceSubscription(subscriptionId = id, url = url)

    private suspend fun Tv.setPreference(key: String, value: String) {
        stores.preferences.edit { it[stringPreferencesKey(key)] = value }
    }

    private suspend fun Tv.preference(key: String): String? = stores.preferences.data.first()[stringPreferencesKey(key)]

    /** 旧电视: 1 号「甲」登录着 Bangumi, 2 号「乙」是本地用户; 开着的是 1 号. */
    private suspend fun oldTv(): Tv {
        val tv = Tv(
            "old",
            listOf(
                UserProfile(1, name = "甲", kind = UserProfileKind.BANGUMI, avatarUrl = "https://lain.bgm.tv/a.jpg"),
                UserProfile(2, name = "乙", kind = UserProfileKind.LOCAL),
            ),
        )
        tv.current.subjectCollection().upsert(testSubjectCollectionEntity(101, DOING))
        tv.current.searchHistory().insert(SearchHistoryEntity(content = "芙莉莲"))
        tv.current.playbackHistoryDao().upsertRecord(record(episodeId = 1001, subjectId = 101))
        tv.current.torrentCacheInfoDao().upsert(TorrentCacheInfoEntity(mediaId = "old-cache", torrentData = byteArrayOf(1), relativeDir = "old"))
        tv.stores.tokens.updateData { TokenSave(refreshToken = "refresh-甲", accessTokens = TokenSave.AccessTokens("access-甲", "", 9_999), loginFlowVersion = 1) }
        val other = tv.open(UserProfile(2).databaseFileName)
        other.subjectCollection().upsert(testSubjectCollectionEntity(201, WISH))
        other.close()

        tv.setPreference("uiSettings", "old-ui")
        tv.setPreference("cachePreferences", "old-dir")
        tv.stores.mediaSources.updateData {
            MediaSourceSaves(listOf(source("a-dmhy", "dmhy"), source("a-rss", "rss", arguments = mapOf("url" to "x")), source("a-sub", "web", subscriptionId = "a-x")))
        }
        tv.stores.subscriptions.updateData { it.copy(list = listOf(subscription("a-x", "https://sub/x.json"))) }
        tv.stores.danmakuFilters.updateData { listOf(DanmakuRegexFilter(id = "a1", regex = "剧透")) }
        tv.stores.nsfwSubjects.updateData { listOf(7) }
        return tv
    }

    private fun record(episodeId: Int, subjectId: Int) = PlaybackHistoryRecordEntity(
        episodeId = episodeId, positionMillis = 60_000, subjectId = subjectId, subjectName = "甲", episodeName = "第 1 集",
        durationMillis = 1_440_000, updatedAtMillis = 100, deletedAtMillis = null,
    )

    /** 走一遍: 旧电视交出清单、整机数据、每个用户 (配置 + 库快照), 新电视写进; 数据目录的文件暂存后当重启了一样换上. */
    private suspend fun migrate(
        from: Tv,
        to: Tv,
        profileOf: (DeviceMigrationProfile) -> DeviceMigrationProfile = { it },
    ): List<UserProfile> {
        val manifest = from.exporter.manifest()
        assertTrue(manifest.databaseVersion <= to.importer.databaseVersion())
        val takeOver = to.importer.canTakeOverPrimary()
        val shared = DeviceMigrationJson.decodeFromString(
            DeviceMigrationShared.serializer(),
            DeviceMigrationJson.encodeToString(DeviceMigrationShared.serializer(), from.exporter.shared()),
        )
        to.importer.applyShared(shared)
        val moved = manifest.profiles.map { summary ->
            val profile = DeviceMigrationJson.decodeFromString(
                DeviceMigrationProfile.serializer(),
                DeviceMigrationJson.encodeToString(DeviceMigrationProfile.serializer(), profileOf(from.exporter.profile(summary.id)!!)),
            )
            val snapshot = File(dir, "transfer-${to.root.name}-${summary.id}.db").toKtPath().inSystem
            assertTrue(from.exporter.snapshotDatabase(summary.id, snapshot))
            profile to to.importer.applyProfile(profile, snapshot, takeOverPrimary = takeOver && profile.profile.isPrimary, shared = shared)
        }
        to.importer.applyDataFiles(shared, moved)
        DeviceMigrationDataFiles.applyStaged(to.dataDir)
        return moved.map { it.second }
    }

    /** 旧电视数据目录里: 两个用户的待处理收藏与通知记录、片库索引 (跟着盘, 不搬)、番 × 源的表、下载来的表、以后新加的文件 */
    private fun Tv.writeOldDataFiles() {
        File(files, "pending-local-collections.json").writeText("pending-1")
        File(files, "pending-local-collections_user2.json").writeText("pending-2")
        File(files, "notices.json").writeText("notices-1")
        File(files, "notices_user2.json").writeText("notices-2")
        File(files, "media-library-index.json").writeText("index-old")
        File(files, "bgm-series-graph.tsv").writeText("graph")
        File(files, "some-new-feature.json").writeText("new-feature")
        File(files, "rec-catalog").mkdirs()
        writeTable(
            SubjectSourcesState(
                mapOf(
                    101 to SubjectSourceRow(played = "{\"old\":1}", lastPlayedMillis = 5),
                    102 to SubjectSourceRow(played = "{}", lastPlayedMillis = 9),
                ),
            ),
        )
        writeTable(SubjectSourcesState(mapOf(201 to SubjectSourceRow(played = "{\"old\":2}", lastPlayedMillis = 3))), profileId = 2)
    }

    @Test
    fun `data files move along on a fresh tv with the primary taken over`() = realTimeTest {
        val old = oldTv().apply { writeOldDataFiles() }
        val new = Tv("new", listOf(UserProfile(1)))

        migrate(old, new)

        assertEquals("pending-1", File(new.files, "pending-local-collections.json").readText())
        assertEquals("pending-2", File(new.files, "pending-local-collections_user2.json").readText())
        assertEquals("notices-1", File(new.files, "notices.json").readText())
        assertEquals("notices-2", File(new.files, "notices_user2.json").readText())
        assertEquals("new-feature", File(new.files, "some-new-feature.json").readText())
        assertFalse(File(new.files, "media-library-index.json").exists())
        assertFalse(File(new.files, "bgm-series-graph.tsv").exists())
        assertFalse(File(new.files, DeviceMigrationDataFiles.STAGED_DIR).exists())
        assertEquals("{\"old\":1}", new.table().rows.getValue(101).played)
        assertEquals("{}", new.table().rows.getValue(102).played)
        assertEquals(setOf(201), new.table(2).rows.keys)
    }

    @Test
    fun `data files of moved users take the new numbers and those already here stay`() = realTimeTest {
        val old = oldTv().apply { writeOldDataFiles() }
        val new = Tv("new", listOf(UserProfile(1, name = "丙")))
        new.current.subjectCollection().upsert(testSubjectCollectionEntity(301, WISH))
        File(new.files, "pending-local-collections.json").writeText("pending-own")
        File(new.files, "notices.json").writeText("notices-own")
        File(new.files, "some-new-feature.json").writeText("new-feature-own")
        new.writeTable(SubjectSourcesState(mapOf(101 to SubjectSourceRow(played = "{\"own\":1}", lastPlayedMillis = 7))))

        assertEquals(listOf(2, 3), migrate(old, new).map { it.id })

        assertEquals("pending-own", File(new.files, "pending-local-collections.json").readText())
        assertEquals("pending-1", File(new.files, "pending-local-collections_user2.json").readText())
        assertEquals("pending-2", File(new.files, "pending-local-collections_user3.json").readText())
        assertEquals("notices-own", File(new.files, "notices.json").readText())
        assertEquals("notices-1", File(new.files, "notices_user2.json").readText())
        assertEquals("notices-2", File(new.files, "notices_user3.json").readText())
        assertEquals("new-feature", File(new.files, "some-new-feature.json").readText())
        assertEquals(mapOf(101 to "{\"own\":1}"), new.table().rows.mapValues { it.value.played })
        assertEquals(mapOf(101 to "{\"old\":1}", 102 to "{}"), new.table(2).rows.mapValues { it.value.played })
        assertEquals(setOf(201), new.table(3).rows.keys)
    }

    @Test
    fun `which data files belong to whom`() {
        val rules = builtInDataFileRules()
        val names = setOf("pending-local-collections.json", "pending-local-collections_user2.json", "authSession", "authSession_user3", "x.json", "x.json.tmp")
        fun owner(name: String) = DeviceMigrationDataFiles.ownerOf(name, names, rules)
        assertEquals(DataFileOwner.Profile(1, "pending-local-collections.json"), owner("pending-local-collections.json"))
        assertEquals(DataFileOwner.Profile(2, "pending-local-collections.json"), owner("pending-local-collections_user2.json"))
        assertEquals(DataFileOwner.Profile(1, "authSession"), owner("authSession"))
        assertEquals(DataFileOwner.Profile(3, "authSession"), owner("authSession_user3"))
        assertEquals(DataFileOwner.Device, owner("x.json"))
        assertEquals(DataFileOwner.Excluded, owner("x.json.tmp"))
        assertEquals(DataFileOwner.Excluded, owner("subject-rewatch_user2.json"))
        assertEquals(DataFileOwner.Excluded, owner("media-library-index.json"))
        // 只有 1 号用户时也认得出它的待处理收藏与通知记录
        assertEquals(
            DataFileOwner.Profile(1, "pending-local-collections.json"),
            DeviceMigrationDataFiles.ownerOf("pending-local-collections.json", setOf("pending-local-collections.json"), rules),
        )
        assertEquals(DataFileOwner.Profile(1, "notices.json"), DeviceMigrationDataFiles.ownerOf("notices.json", setOf("notices.json"), rules))
    }

    @Test
    fun `files registered by another feature are left behind or merged as it says`() = realTimeTest {
        // 另一个功能登记的: 一个缓存不搬, 一个状态并进这台的那份, 一个读不懂的那份不动这台的
        fun featureRules(tv: Tv) = listOf(
            DataFileRule.Excluded("feature-cache.json"),
            DataFileRule.Merged("feature-state.json") { incoming, _ ->
                (File(tv.files, "feature-state.json").readText() + "+" + incoming.decodeToString()).encodeToByteArray()
            },
            DataFileRule.Merged("feature-broken.json") { _, _ -> null },
        )
        val old = Tv("old", listOf(UserProfile(1)), extraRules = ::featureRules)
        File(old.files, "feature-cache.json").writeText("cache-old")
        File(old.files, "feature-state.json").writeText("state-old")
        File(old.files, "feature-broken.json").writeText("broken-old")
        val new = Tv("new", listOf(UserProfile(1)), extraRules = ::featureRules)
        File(new.files, "feature-state.json").writeText("state-own")
        File(new.files, "feature-broken.json").writeText("broken-own")

        migrate(old, new)

        assertFalse(File(new.files, "feature-cache.json").exists())
        assertEquals("state-own+state-old", File(new.files, "feature-state.json").readText())
        assertEquals("broken-own", File(new.files, "feature-broken.json").readText())
    }

    @Test
    fun `the site cooling file stays on the old tv`() = realTimeTest {
        val old = Tv("old", listOf(UserProfile(1)), extraRules = { SiteCooling.deviceMigrationRules.rules })
        File(old.files, SiteCooling.FILE_NAME).writeText("""{"sites":{}}""")
        val new = Tv("new", listOf(UserProfile(1)), extraRules = { SiteCooling.deviceMigrationRules.rules })

        migrate(old, new)

        assertFalse(File(new.files, SiteCooling.FILE_NAME).exists())
    }

    @Test
    fun `rules registered under different names are all collected`() {
        val koin = koinApplication {
            modules(
                module {
                    single(named("builtIn")) { DeviceMigrationFileRules(listOf(DataFileRule.Excluded("a.json"))) }
                    single(named("feature")) { DeviceMigrationFileRules(listOf(DataFileRule.PerProfile("b.json"))) }
                },
            )
        }.koin
        val rules = DeviceMigrationFileRules.of(koin.getAll<DeviceMigrationFileRules>())
        assertEquals(setOf("a.json"), rules.excluded)
        assertEquals(setOf("b.json"), rules.perProfile)
    }

    @Test
    fun `a file registered twice is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            DeviceMigrationFileRules.of(
                listOf(
                    DeviceMigrationFileRules(listOf(DataFileRule.Excluded("a.json"))),
                    DeviceMigrationFileRules(listOf(DataFileRule.PerProfile("a.json"))),
                ),
            )
        }
    }

    @Test
    fun `a staged file that would escape the data dir is not written`() = realTimeTest {
        val new = Tv("new", listOf(UserProfile(1)))
        val shared = DeviceMigrationShared(
            preferences = emptyList(), subjectPreferences = emptyList(), mediaSources = MediaSourceSaves.Empty, subscriptions = emptyList(),
            peerFilterSubscriptions = emptyList(), danmakuFilters = emptyList(), manualBrowseMemories = ManualBrowseMemories.Empty, nsfwSubjects = emptyList(),
            files = listOf(DeviceMigrationFile.of("../escape.json", byteArrayOf(1)), DeviceMigrationFile.of("ok.json", byteArrayOf(2))),
        )
        new.importer.applyDataFiles(shared, emptyList())
        DeviceMigrationDataFiles.applyStaged(new.dataDir)
        assertFalse(File(new.root, "escape.json").exists())
        assertTrue(File(new.files, "ok.json").exists())
    }

    @Test
    fun `a lineage that comes with the table is not also written as a preference of the old layout`() = realTimeTest {
        val old = oldTv().apply { writeOldDataFiles() }
        val new = Tv("new", listOf(UserProfile(1)))
        val legacyKey = SubjectSourceTable.LEGACY_KEY_PREFIX + 102
        // 旧版本的旧电视: 整机一份的设置与表都在共用的那份里
        val exported = old.exporter.shared()
        val shared = exported.copy(
            subjectPreferences = exported.subjectPreferences + PreferenceEntry(legacyKey, PreferenceEntry.Type.STRING, "{}"),
            files = exported.files + DeviceMigrationFile.of(SubjectSourceTable.FILE_NAME, File(old.files, SubjectSourceTable.FILE_NAME).readBytes()),
        )
        val profile = old.exporter.profile(1)!!.copy(preferences = null, subjectPreferences = null, files = emptyList())
        val snapshot = File(dir, "legacy.db").toKtPath().inSystem
        old.exporter.snapshotDatabase(1, snapshot)

        new.importer.applyShared(shared)
        val target = new.importer.applyProfile(profile, snapshot, takeOverPrimary = true, shared = shared)
        new.importer.applyDataFiles(shared, listOf(profile to target))
        DeviceMigrationDataFiles.applyStaged(new.dataDir)

        // 按旧键带来的那份再写进选源偏好的话, 重启后会被当成升级前留下的整个导入
        assertEquals("{}", new.table().rows.getValue(102).played)
        assertNull(new.stores.subjectPreferences.data.first()[stringPreferencesKey(legacyKey)])
    }

    @Test
    fun `a staged file that cannot replace its target does not stop the others or the start`() = realTimeTest {
        val new = Tv("new", listOf(UserProfile(1)))
        DeviceMigrationDataFiles.stage(new.dataDir, "blocked.json", byteArrayOf(1))
        DeviceMigrationDataFiles.stage(new.dataDir, "ok.json", byteArrayOf(2))
        // 要换的位置上是个放着东西的目录: 换不上
        File(new.files, "blocked.json").mkdirs()
        File(new.files, "blocked.json/inner").writeText("x")

        DeviceMigrationDataFiles.applyStaged(new.dataDir)

        assertTrue(File(new.files, "ok.json").isFile)
        assertFalse(File(new.files, DeviceMigrationDataFiles.STAGED_DIR).exists())
    }

    @Test
    fun `清单 每个用户的种类 登录 收藏与播放记录`() = realTimeTest {
        val old = oldTv()
        val manifest = old.exporter.manifest()
        assertEquals(DeviceMigrationManifest.FORMAT, manifest.format)
        assertEquals(old.importer.databaseVersion(), manifest.databaseVersion)
        assertEquals(
            listOf(
                DeviceMigrationProfileSummary(1, "甲", UserProfileKind.BANGUMI, loggedIn = true, collections = 1, playbackRecords = 1),
                DeviceMigrationProfileSummary(2, "乙", UserProfileKind.LOCAL, loggedIn = false, collections = 1, playbackRecords = 0),
            ),
            manifest.profiles,
        )
        assertEquals(3, manifest.mediaSources)
        assertEquals(1, manifest.subscriptions)
    }

    @Test
    fun `快照 清掉缓存索引 保留版本号与用户的表`() = realTimeTest {
        val old = oldTv()
        val snapshot = File(dir, "snapshot.db").toKtPath().inSystem
        old.exporter.snapshotDatabase(1, snapshot)
        assertEquals(old.importer.databaseVersion(), DeviceMigrationDatabases.userVersion(snapshot))
        // 打开快照看内容
        File(snapshot.toString()).copyTo(File(old.root, "db/snapshot-copy.db"))
        val opened = old.open("snapshot-copy.db")
        assertEquals(DOING, opened.subjectCollection().getById(101)?.collectionType)
        assertEquals(listOf("芙莉莲"), opened.searchHistory().recent(10))
        assertEquals(emptyList(), opened.torrentCacheInfoDao().getAll().first())
        // 旧电视自己的不动
        assertEquals(1, old.current.torrentCacheInfoDao().getAll().first().size)
    }

    @Test
    fun `新电视刚装好 旧电视的 1 号放进这台的 1 号 其余作为新用户`() = realTimeTest {
        val old = oldTv()
        val new = Tv("new", listOf(UserProfile(1)))
        new.current.torrentCacheInfoDao().upsert(TorrentCacheInfoEntity(mediaId = "new-cache", torrentData = byteArrayOf(2), relativeDir = "new"))
        new.setPreference("cachePreferences", "new-dir")
        new.setPreference("onlyOnNew", "x")
        new.stores.mediaSources.updateData {
            MediaSourceSaves(
                listOf(
                    source("b-dmhy", "dmhy"), // 与旧电视的内置源同种类同配置: 去掉
                    source("b-own", "rss", arguments = mapOf("url" to "mine")), // 自己加的: 留下
                    source("b-sub-x", "web", subscriptionId = "b-x"), // 订阅地址旧电视也有: 换成旧电视那份
                    source("b-sub-y", "web2", subscriptionId = "b-y"), // 订阅地址只有这台有: 留下
                ),
            )
        }
        new.stores.subscriptions.updateData { it.copy(list = listOf(subscription("b-x", "https://sub/x.json"), subscription("b-y", "https://sub/y.json"))) }
        new.stores.danmakuFilters.updateData { listOf(DanmakuRegexFilter(id = "b1", regex = "剧透"), DanmakuRegexFilter(id = "b2", regex = "空降")) }
        assertTrue(new.importer.canTakeOverPrimary())

        val targets = migrate(old, new)

        assertEquals(listOf(1, 2), targets.map { it.id })
        assertEquals(
            listOf(
                UserProfile(1, name = "甲", kind = UserProfileKind.BANGUMI, avatarUrl = "https://lain.bgm.tv/a.jpg"),
                UserProfile(2, name = "乙", kind = UserProfileKind.LOCAL),
            ),
            new.registry.state.value.profiles,
        )
        // 1 号: 逐表换进开着的库, 缓存索引留这台自己的
        assertEquals(DOING, new.current.subjectCollection().getById(101)?.collectionType)
        assertEquals(listOf("芙莉莲"), new.current.searchHistory().recent(10))
        assertEquals(1, new.current.playbackHistoryDao().getActiveRecords().size)
        assertEquals(listOf("new-cache"), new.current.torrentCacheInfoDao().getAll().first().map { it.mediaId })
        assertEquals("refresh-甲", new.stores.tokens.data.first().refreshToken)
        assertFalse(new.dbFile("device_migration_incoming.db").exists())
        // 2 号: 新的库文件
        val second = new.open(UserProfile(2).databaseFileName)
        assertEquals(WISH, second.subjectCollection().getById(201)?.collectionType)
        // 设置换成旧电视的, 缓存目录留这台的
        assertEquals("old-ui", new.preference("uiSettings"))
        assertEquals("new-dir", new.preference("cachePreferences"))
        assertNull(new.preference("onlyOnNew"))
        assertEquals(
            listOf("a-dmhy", "a-rss", "a-sub", "b-own", "b-sub-y"),
            new.stores.mediaSources.data.first().instances.map { it.instanceId },
        )
        assertEquals(listOf("a-x", "b-y"), new.stores.subscriptions.data.first().list.map { it.subscriptionId })
        assertEquals(listOf("a1", "b2"), new.stores.danmakuFilters.data.first().map { it.id })
        assertEquals(listOf(7), new.stores.nsfwSubjects.data.first())
    }

    @Test
    fun `新电视有人用过 旧电视的用户都作为新用户加进来 原有的不动`() = realTimeTest {
        val old = oldTv()
        val new = Tv("new", listOf(UserProfile(1, name = "丙")))
        new.current.subjectCollection().upsert(testSubjectCollectionEntity(301, WISH))
        assertFalse(new.importer.canTakeOverPrimary())

        val targets = migrate(old, new)

        assertEquals(listOf(2, 3), targets.map { it.id })
        assertEquals(listOf("丙", "甲", "乙"), new.registry.state.value.profiles.map { it.name })
        assertEquals(WISH, new.current.subjectCollection().getById(301)?.collectionType)
        assertNull(new.current.subjectCollection().getById(101))
        assertEquals(TokenSave.Initial, new.stores.tokens.data.first())
        // 搬来的 1 号成了这台的 2 号: 库与登录凭据都跟着
        val moved = new.open(UserProfile(2).databaseFileName)
        assertEquals(DOING, moved.subjectCollection().getById(101)?.collectionType)
        assertEquals(emptyList(), moved.torrentCacheInfoDao().getAll().first())
        assertTrue(new.scopedFile(UserProfile(2), "authSession").exists())
        assertFalse(new.scopedFile(UserProfile(3), "authSession").exists())
    }

    @Test
    fun `库文件坏了 不留下半个用户`() = realTimeTest {
        val old = oldTv()
        val new = Tv("new", listOf(UserProfile(1, name = "丙")))
        val broken = File(dir, "broken.db").toKtPath().inSystem.also { it.writeBytes("not a database".encodeToByteArray()) }
        assertFailsWith<Exception> {
            new.importer.applyProfile(old.exporter.profile(2)!!, broken, takeOverPrimary = false, shared = old.exporter.shared())
        }
        assertEquals(listOf(1), new.registry.state.value.profiles.map { it.id })
        assertFalse(new.dbFile(UserProfile(2).databaseFileName).exists())
        assertTrue(new.stores.preferences.data.first().asMap().keys.none { UserProfile.isPrefixedKey(it.name) })
    }

    /** 旧电视两个用户的弹幕样式、搜索名、屏蔽词各不一样 */
    private suspend fun Tv.giveUsersTheirOwnSettings() {
        setPreference(UserSettingKeys.DANMAKU_CONFIG, "danmaku-1")
        setPreference("user2/" + UserSettingKeys.DANMAKU_CONFIG, "danmaku-2")
        stores.subjectPreferences.edit {
            it[stringPreferencesKey("search_keywords:100")] = """["one"]"""
            it[stringPreferencesKey("user2/search_keywords:100")] = """["two"]"""
        }
        scopedFile(UserProfile(2), "danmakuFilter").writeBytes("""[{"id":"a2","regex":"空降"}]""".encodeToByteArray())
    }

    private suspend fun Tv.subjectPreference(key: String) = stores.subjectPreferences.data.first()[stringPreferencesKey(key)]
    private fun Tv.filtersOf(profileId: Int) = File(scopedFile(UserProfile(profileId), "danmakuFilter").toString()).readText()

    @Test
    fun `every user brings their own settings and those already here keep theirs`() = realTimeTest {
        val old = oldTv().apply { giveUsersTheirOwnSettings() }
        val new = Tv("new", listOf(UserProfile(1, name = "丙")))
        new.current.subjectCollection().upsert(testSubjectCollectionEntity(301, WISH))
        new.setPreference(UserSettingKeys.DANMAKU_CONFIG, "danmaku-own")
        new.stores.danmakuFilters.updateData { listOf(DanmakuRegexFilter(id = "own", regex = "own")) }

        assertEquals(listOf(2, 3), migrate(old, new).map { it.id })

        assertEquals("old-ui", new.preference("uiSettings"))
        assertEquals(
            listOf("danmaku-own", "danmaku-1", "danmaku-2"),
            listOf("", "user2/", "user3/").map { new.preference(it + UserSettingKeys.DANMAKU_CONFIG) },
        )
        assertEquals(
            listOf(null, """["one"]""", """["two"]"""),
            listOf("", "user2/", "user3/").map { new.subjectPreference(it + "search_keywords:100") },
        )
        assertEquals(listOf("own"), new.stores.danmakuFilters.data.first().map { it.id })
        assertTrue("剧透" in new.filtersOf(2))
        assertTrue("空降" in new.filtersOf(3))
    }

    @Test
    fun `the first user of a fresh tv takes their settings and the second gets their own`() = realTimeTest {
        val old = oldTv().apply { giveUsersTheirOwnSettings() }
        val new = Tv("new", listOf(UserProfile(1)))
        migrate(old, new)
        assertEquals(
            listOf("danmaku-1", "danmaku-2"),
            listOf("", "user2/").map { new.preference(it + UserSettingKeys.DANMAKU_CONFIG) },
        )
        assertEquals("""["one"]""" to """["two"]""", new.subjectPreference("search_keywords:100") to new.subjectPreference("user2/search_keywords:100"))
        assertEquals(listOf("a1"), new.stores.danmakuFilters.data.first().map { it.id })
    }

    @Test
    fun `users of a tv whose settings were shared each get a copy`() = realTimeTest {
        val old = oldTv().apply { giveUsersTheirOwnSettings() }
        val new = Tv("new", listOf(UserProfile(1, name = "丙")))
        new.current.subjectCollection().upsert(testSubjectCollectionEntity(301, WISH))
        migrate(old, new) { it.copy(preferences = null, subjectPreferences = null, scopedStores = it.scopedStores - "danmakuFilter") }
        assertEquals(
            listOf(null, "danmaku-1", "danmaku-1"),
            listOf("", "user2/", "user3/").map { new.preference(it + UserSettingKeys.DANMAKU_CONFIG) },
        )
        assertEquals("""["one"]""", new.subjectPreference("user3/search_keywords:100"))
        assertTrue("剧透" in new.filtersOf(3))
    }
}
