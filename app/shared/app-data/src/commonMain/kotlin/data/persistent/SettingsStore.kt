/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.persistent

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.builtins.nullable
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.network.schedule.AnimeScheduleCache
import me.him188.ani.app.data.models.user.SelfInfo
import me.him188.ani.app.data.network.TmdbImageCache
import me.him188.ani.app.data.network.SeriesGraphTableCache
import me.him188.ani.app.data.network.TmdbSubjectMapCache
import me.him188.ani.app.data.repository.SavedWindowState
import me.him188.ani.app.data.repository.media.ManualBrowseMemories
import me.him188.ani.app.data.repository.media.MediaSourceSaves
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionsSaveData
import me.him188.ani.app.data.repository.media.MikanIndexes
import me.him188.ani.app.data.repository.player.EpisodeHistories
import me.him188.ani.app.data.repository.torrent.TrackerSubscriptionSaveData
import me.him188.ani.app.data.repository.torrent.peer.PeerFilterSubscriptionsSaveData
import me.him188.ani.app.data.repository.user.TokenSave
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.utils.httpdownloader.DownloadState
import me.him188.ani.utils.io.SystemPath

// 一个对象, 可都写到 common 里, 不用每个 store 都 expect/actual
abstract class PlatformDataStoreManager {
    val mikanIndexStore: DataStore<MikanIndexes>
        get() = DataStoreFactory.create(
            serializer = MikanIndexes.serializer().asDataStoreSerializer({ MikanIndexes.Empty }),
            produceFile = { resolveDataStoreFile("mikanIndexes") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                MikanIndexes.Empty
            },
        )

    val mediaSourceSaveStore by lazy {
        DataStoreFactory.create(
            serializer = MediaSourceSaves.serializer()
                .asDataStoreSerializer({ MediaSourceSaves.Default }),
            produceFile = { resolveDataStoreFile("mediaSourceSaves") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                MediaSourceSaves.Default
            },
        )
    }

    val mediaSourceSubscriptionStore by lazy {
        DataStoreFactory.create(
            serializer = MediaSourceSubscriptionsSaveData.serializer()
                .asDataStoreSerializer({ MediaSourceSubscriptionsSaveData.Default }),
            produceFile = { resolveDataStoreFile("mediaSourceSubscription") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                MediaSourceSubscriptionsSaveData.Default
            },
        )
    }

    val episodeHistoryStore by lazy {
        DataStoreFactory.create(
            serializer = EpisodeHistories.serializer()
                .asDataStoreSerializer({ EpisodeHistories.Empty }),
            produceFile = { resolveDataStoreFile(profileScoped("episodeHistories")) },
            corruptionHandler = ReplaceFileCorruptionHandler {
                EpisodeHistories.Empty
            },
        )
    }

    // creata a datastore<List<DanmakuFilter>>
    val danmakuFilterStore by lazy {
        DataStoreFactory.create(
            serializer = ListSerializer(DanmakuRegexFilter.serializer())
                .asDataStoreSerializer({ emptyList() }),
            produceFile = { resolveDataStoreFile(profileScoped("danmakuFilter")) },
            corruptionHandler = ReplaceFileCorruptionHandler {
                emptyList()
            },
        )
    }

    val tmdbImageCacheStore by lazy {
        DataStoreFactory.create(
            serializer = TmdbImageCache.serializer()
                .asDataStoreSerializer({ TmdbImageCache.Empty }),
            produceFile = { resolveDataStoreFile("tmdbImageCache") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                TmdbImageCache.Empty
            },
        )
    }

    /** 对应表 (bangumi-tmdb-map) 的下载元数据; 表的原文在单独的文件里, 见 TmdbSubjectMapRepository. */
    val tmdbSubjectMapStore by lazy {
        DataStoreFactory.create(
            serializer = TmdbSubjectMapCache.serializer()
                .asDataStoreSerializer({ TmdbSubjectMapCache.Empty }),
            produceFile = { resolveDataStoreFile("tmdbSubjectMap") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                TmdbSubjectMapCache.Empty
            },
        )
    }

    /** 系列关系图 (bangumi-sequel-seasons 的 bgm-series-graph.tsv) 的下载元数据; 表的原文在单独的文件里, 见 SeriesGraphTableRepository. */
    val seriesGraphTableStore by lazy {
        DataStoreFactory.create(
            serializer = SeriesGraphTableCache.serializer()
                .asDataStoreSerializer({ SeriesGraphTableCache.Empty }),
            produceFile = { resolveDataStoreFile("seriesGraphTable") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                SeriesGraphTableCache.Empty
            },
        )
    }

    /** 登记过是 NSFW 的条目 id (见 SubjectNsfw); 不分用户, 是条目本身的属性. */
    val subjectNsfwStore by lazy {
        DataStoreFactory.create(
            serializer = ListSerializer(Int.serializer()).asDataStoreSerializer({ emptyList() }),
            produceFile = { resolveDataStoreFile("subjectNsfw") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                emptyList()
            },
        )
    }

    val animeScheduleCacheStore by lazy {
        DataStoreFactory.create(
            serializer = AnimeScheduleCache.serializer()
                .asDataStoreSerializer({ AnimeScheduleCache.Empty }),
            produceFile = { resolveDataStoreFile("animeScheduleCache") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                AnimeScheduleCache.Empty
            },
        )
    }

    val savedWindowStateStore by lazy {
        DataStoreFactory.create(
            serializer = SavedWindowState.serializer().nullable
                .asDataStoreSerializer({ null }),
            produceFile = { resolveDataStoreFile("windowState") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                null
            },
        )
    }

    val peerFilterSubscriptionStore by lazy {
        DataStoreFactory.create(
            serializer = PeerFilterSubscriptionsSaveData.serializer()
                .asDataStoreSerializer({ PeerFilterSubscriptionsSaveData.Default }),
            produceFile = { resolveDataStoreFile("peerFilterSubscription") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                PeerFilterSubscriptionsSaveData.Default
            },
        )
    }

    val trackerSubscriptionStore by lazy {
        DataStoreFactory.create(
            serializer = TrackerSubscriptionSaveData.serializer().asDataStoreSerializer({ TrackerSubscriptionSaveData.Default }),
            produceFile = { resolveDataStoreFile("trackerSubscription") },
            corruptionHandler = ReplaceFileCorruptionHandler { TrackerSubscriptionSaveData.Default },
        )
    }

    val m3u8DownloaderStore by lazy {
        DataStoreFactory.create(
            serializer = ListSerializer(DownloadState.serializer()).asDataStoreSerializer({ emptyList() }),
            produceFile = { resolveDataStoreFile("m3u8Downloader") },
            corruptionHandler = ReplaceFileCorruptionHandler {
                emptyList()
            },
        )
    }

    /**
     * For [me.him188.ani.app.data.repository.user.TokenRepository]
     * @since 4.9
     */
    val tokenStore by lazy {
        DataStoreFactory.create(
            serializer = TokenSave.serializer().asDataStoreSerializer({ TokenSave.Initial }),
            produceFile = { resolveDataStoreFile(profileScoped("authSession")) },
            corruptionHandler = ReplaceFileCorruptionHandler { TokenSave.Initial },
        )
    }

    val selfInfoStore by lazy {
        DataStoreFactory.create(
            serializer = SelfInfo.serializer().nullable.asDataStoreSerializer({ null }),
            produceFile = { resolveDataStoreFile(profileScoped("selfInfo")) },
            corruptionHandler = ReplaceFileCorruptionHandler { null },
        )
    }

    /**
     * 手动查找记忆, 按条目隔离. 供 [me.him188.ani.app.data.repository.media.ManualBrowseMemoryRepository].
     * @since 6.2
     */
    val manualBrowseMemoryStore by lazy {
        DataStoreFactory.create(
            serializer = ManualBrowseMemories.serializer().asDataStoreSerializer({ ManualBrowseMemories.Empty }),
            produceFile = { resolveDataStoreFile(profileScoped("manualBrowseMemories")) },
            corruptionHandler = ReplaceFileCorruptionHandler { ManualBrowseMemories.Empty },
        )
    }

    abstract val legacyTokenStore: DataStore<Preferences>
    abstract val preferencesStore: DataStore<Preferences>
    abstract val preferredAllianceStore: DataStore<Preferences>

    /** [preferredAllianceStore] (每部番的选源偏好、搜索名、音轨字幕) 里这个用户自己的那部分 */
    val userSubjectPreferencesStore: DataStore<Preferences> by lazy {
        UserPreferencesStore.of(preferredAllianceStore, UserProfiles.current)
    }

    /**
     * On Android, we use `MultiProcessDataStoreFactory` to create a [DataStore] that can be shared between torrent service and app process.
     */
    abstract val mediaCacheMetadataStore: DataStore<List<MediaCacheSave>>

    abstract fun resolveDataStoreFile(name: String): SystemPath

    /** 删用户 [profile] 时: 去掉整机一个文件的设置与每部番的偏好里他自己的那部分 (见 [UserPreferencesStore]). 1 号用户不能删 */
    suspend fun removeUserPreferences(profile: UserProfile) {
        require(!profile.isPrimary) { "The primary profile owns the unprefixed keys" }
        for (store in listOf(preferencesStore, preferredAllianceStore)) store.edit { it.removeAllOf(profile.keyPrefix) }
    }

    /**
     * 按人的配置文件名 (登录会话、个人信息、旧的播放进度存储、弹幕屏蔽词、手动查找记忆): 每个用户一份, 见 [UserProfile.scopedFileName].
     * 其余配置 (数据源、缓存清单…) 整机一个文件; 设置与每部番的偏好也是一个文件, 按人的那几项用键分开 (见 [UserPreferencesStore]).
     */
    private fun profileScoped(name: String): String {
        check(name in UserProfile.SCOPED_DATASTORE_NAMES) { "$name is not a per-user data store" }
        return UserProfiles.current.scopedFileName(name)
    }

    protected val replaceFileCorruptionHandlerForPreferences: ReplaceFileCorruptionHandler<Preferences> =
        ReplaceFileCorruptionHandler { mutablePreferencesOf() }
}

