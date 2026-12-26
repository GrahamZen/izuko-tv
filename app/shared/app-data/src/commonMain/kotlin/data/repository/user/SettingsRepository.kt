/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.user

import androidx.compose.runtime.Stable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import me.him188.ani.app.data.models.danmaku.DanmakuConfigSerializer
import me.him188.ani.app.data.models.danmaku.DanmakuFilterConfig
import me.him188.ani.app.data.models.feedback.FeedbackRecords
import me.him188.ani.app.data.models.preference.AnalyticsSettings
import me.him188.ani.app.data.models.preference.AnitorrentConfig
import me.him188.ani.app.data.models.preference.CloudDriveAccounts
import me.him188.ani.app.data.models.preference.CloudDriveAddedShares
import me.him188.ani.app.data.models.preference.DanmakuSettings
import me.him188.ani.app.data.models.preference.DebugSettings
import me.him188.ani.app.data.models.preference.EndpointSelection
import me.him188.ani.app.data.models.preference.MediaCacheSettings
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.models.preference.OneshotActionConfig
import me.him188.ani.app.data.models.preference.PikPakConfig
import me.him188.ani.app.data.models.preference.PlayerKernelConfig
import me.him188.ani.app.data.models.preference.ProfileSettings
import me.him188.ani.app.data.models.preference.BangumiEndpointSettings
import me.him188.ani.app.data.models.preference.ProxySettings
import me.him188.ani.app.data.models.preference.RepoHostedListCache
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.data.models.preference.TogetherSettings
import me.him188.ani.app.data.models.preference.TorrentPeerConfig
import me.him188.ani.app.data.models.preference.UISettings
import me.him188.ani.app.data.models.preference.UpdateSettings
import me.him188.ani.app.data.models.preference.VideoResolverSettings
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.data.persistent.DataStoreJson
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.danmaku.ui.DanmakuConfig
import me.him188.ani.utils.logging.debug
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.logger

/**
 * 所有设置
 */
interface SettingsRepository {
    val danmakuEnabled: Settings<Boolean>
    val danmakuConfig: Settings<DanmakuConfig>
    val danmakuFilterConfig: Settings<DanmakuFilterConfig>

    /** 设置 → 代理页底部「不加载 TMDB 背景图」, 见 `TmdbImageService.disabledByUser`. */
    val tmdbImagesDisabled: Settings<Boolean>

    /** TMDB 图片走哪个入口, 见 `TmdbImageEndpoints`. */
    val tmdbImageEndpoint: Settings<EndpointSelection>

    /** TMDB 图片入口清单的本地缓存, 见 `RepoHostedList`. */
    val tmdbImageHostCache: Settings<RepoHostedListCache>

    /** 更新包下载镜像清单的本地缓存, 见 `GitHubDownloadMirrors`. */
    val githubDownloadMirrorCache: Settings<RepoHostedListCache>

    /** 详情页「反馈」的中转地址清单的本地缓存, 见 `SubjectFeedbackService`. */
    val feedbackEndpointCache: Settings<RepoHostedListCache>

    /** 工单服务地址清单的本地缓存, 见 `FeedbackTicketEndpoints`. */
    val ticketEndpointCache: Settings<RepoHostedListCache>

    /** Bangumi 服务状态站地址清单的本地缓存, 见 `BangumiStatusPage`. */
    val bangumiStatusHostCache: Settings<RepoHostedListCache>

    /** 这台电视提交过的反馈 (见 FeedbackRecordRepository). */
    val feedbackRecords: Settings<FeedbackRecords>

    val mediaSelectorSettings: Settings<MediaSelectorSettings>

    /**
     * 全局默认选择资源的偏好设置
     *
     * @see EpisodePreferencesRepository
     */
    val defaultMediaPreference: Settings<MediaPreference>

    /**
     * @since 3.5
     */
    val profileSettings: Settings<ProfileSettings>
    val proxySettings: Settings<ProxySettings>

    /** bangumi 走原站还是镜像, 见 [BangumiEndpointSettings]. */
    val bangumiEndpointSettings: Settings<BangumiEndpointSettings>

    /** 镜像清单的本地缓存, 见 `BangumiMirrorListRepository`. */
    val bangumiMirrorCache: Settings<RepoHostedListCache>

    /** 加密直连地址清单的本地缓存, 见 `BangumiEchAddressList`. */
    val bangumiEchAddressCache: Settings<RepoHostedListCache>

    /** 拉加密直连配置用的 DoH 清单的本地缓存, 见 `BangumiEchDohList`. */
    val bangumiEchDohCache: Settings<RepoHostedListCache>
    val mediaCacheSettings: Settings<MediaCacheSettings>
    val danmakuSettings: Settings<DanmakuSettings>
    val uiSettings: Settings<UISettings>
    val themeSettings: Settings<ThemeSettings>
    val updateSettings: Settings<UpdateSettings>
    val videoScaffoldConfig: Settings<VideoScaffoldConfig>

    /**
     * 播放器内核配置.
     *
     * @since 6.1.0
     */
    val playerKernelConfig: Settings<PlayerKernelConfig>

    val videoResolverSettings: Settings<VideoResolverSettings>
    val anitorrentConfig: Settings<AnitorrentConfig>
    val pikpakConfig: Settings<PikPakConfig>
    /** 各网盘的账号, 见 `CloudDriveRegistry`. */
    val cloudDriveAccounts: Settings<CloudDriveAccounts>

    /** 各网盘里给条目添加的分享. */
    val cloudDriveAddedShares: Settings<CloudDriveAddedShares>

    /** 一起看: 跟不跟随房主、上次的房间、这台设备的成员编号 */
    val togetherSettings: Settings<TogetherSettings>

    /** 一起看连的公共代理清单的本地缓存, 见 `TogetherBrokerList`. */
    val togetherBrokerCache: Settings<RepoHostedListCache>
    val torrentPeerConfig: Settings<TorrentPeerConfig>

    val oneshotActionConfig: Settings<OneshotActionConfig>

    val analyticsSettings: Settings<AnalyticsSettings>
    val debugSettings: Settings<DebugSettings>

    /** 以前版本按设置键 [key] 存的一份设置的原文 (JSON); 没有时为 null. 网盘认领旧数据时用, 见 `DriveLegacyData`. */
    suspend fun readLegacyPreference(key: String): String? = null

    /** 删掉设置键 [key] 那份设置 (认领完旧数据后). */
    suspend fun removeLegacyPreference(key: String) {}

    /** 一次性的事 [key] (如补上自带的订阅) 做过没有. */
    suspend fun isMarked(key: String): Boolean = false

    /** 记下一次性的事 [key] 做过了. */
    suspend fun mark(key: String) {}

    /** 按设置键 [key] 存的一段文本 (如数据源画像, 见 `SourceProfiles`); 没有时为 null. */
    suspend fun readText(key: String): String? = null

    suspend fun writeText(key: String, value: String) {}
}

@Stable
interface Settings<T> {
    val flow: Flow<T>
    suspend fun set(value: T)
    suspend fun update(update: T.() -> T) = set(flow.first().update())
}

class PreferencesRepositoryImpl(
    private val preferences: DataStore<Preferences>,
    /** 读写谁的设置: [UserSettingKeys] 里的每人一份, 别的整机一份 */
    private val profile: UserProfile = UserProfile(UserProfile.PRIMARY_ID),
) : SettingsRepository {
    private val format get() = DataStoreJson

    inner class BooleanPreference(
        val name: String,
        private val default: Boolean,
    ) : Settings<Boolean> {
        private val key = booleanPreferencesKey(name)
        override val flow: Flow<Boolean> = preferences.data.map { it[key] ?: default }
        override suspend fun update(update: (Boolean) -> Boolean) {
            preferences.edit {
                it[key] = update(it[key] ?: default)
            }
        }

        override suspend fun set(value: Boolean) {
            preferences.edit { it[key] = value }
        }
    }

    inner class SerializablePreference<T : Any>(
        val name: String,
        private val serializer: KSerializer<T>,
        private val default: () -> T,
    ) : Settings<T> {
        private val key = stringPreferencesKey(name)
        override val flow: Flow<T> = preferences.data
            .map { it[key] }
            .distinctUntilChanged()
            .map { string ->
                if (string == null) {
                    default()
                } else try {
                    format.decodeFromString(serializer, string)
                } catch (e: Exception) {
                    logger.error(e) { "Failed to decode preference '$name'. Using default. Failed json: $string" }
                    default()
                }
            }

        override suspend fun update(update: (T) -> T) {
            logger.debug { "Updating preference '$key' with lambda" }
            preferences.edit { pref ->
                pref[key] = format.encodeToString(
                    serializer,
                    update(
                        pref[key]?.let { format.decodeFromString(serializer, it) }
                            ?: default(),
                    ),
                )
            }
        }

        override suspend fun set(value: T) {
            logger.debug { "Updating preference '$key' with: $value" }
            preferences.edit {
                it[key] = format.encodeToString(serializer, value)
            }
        }
    }

    override val danmakuEnabled: Settings<Boolean> = BooleanPreference(profile.keyPrefix + UserSettingKeys.DANMAKU_ENABLED, default = true)
    override val tmdbImagesDisabled: Settings<Boolean> = BooleanPreference("tmdb_images_disabled", default = false)
    override val tmdbImageEndpoint: Settings<EndpointSelection> = SerializablePreference(
        "tmdbImageEndpoint",
        EndpointSelection.serializer(),
        default = { EndpointSelection.Default },
    )
    override val tmdbImageHostCache: Settings<RepoHostedListCache> = SerializablePreference(
        "tmdbImageHostCache",
        RepoHostedListCache.serializer(),
        default = { RepoHostedListCache.Default },
    )
    override val githubDownloadMirrorCache: Settings<RepoHostedListCache> = SerializablePreference(
        "githubDownloadMirrorCache",
        RepoHostedListCache.serializer(),
        default = { RepoHostedListCache.Default },
    )
    override val feedbackEndpointCache: Settings<RepoHostedListCache> = SerializablePreference(
        "feedbackEndpointCache",
        RepoHostedListCache.serializer(),
        default = { RepoHostedListCache.Default },
    )
    override val ticketEndpointCache: Settings<RepoHostedListCache> = SerializablePreference(
        "ticketEndpointCache",
        RepoHostedListCache.serializer(),
        default = { RepoHostedListCache.Default },
    )
    override val bangumiStatusHostCache: Settings<RepoHostedListCache> = SerializablePreference(
        "bangumiStatusHostCache",
        RepoHostedListCache.serializer(),
        default = { RepoHostedListCache.Default },
    )
    override val feedbackRecords: Settings<FeedbackRecords> = SerializablePreference(
        "feedbackRecords",
        FeedbackRecords.serializer(),
        default = { FeedbackRecords.Empty },
    )
    override val danmakuConfig: Settings<DanmakuConfig> =
        SerializablePreference(profile.keyPrefix + UserSettingKeys.DANMAKU_CONFIG, DanmakuConfigSerializer, default = { DanmakuConfig.Default })
    override val danmakuFilterConfig: Settings<DanmakuFilterConfig> =
        SerializablePreference(
            profile.keyPrefix + UserSettingKeys.DANMAKU_FILTER_CONFIG,
            DanmakuFilterConfig.serializer(),
            default = { DanmakuFilterConfig.Default },
        )
    override val mediaSelectorSettings: Settings<MediaSelectorSettings> =
        userSettings(profile, UserSettingKeys.MEDIA_SELECTOR, MediaSelectorSettings::withDeviceFieldsOf) { key ->
            SerializablePreference(key, MediaSelectorSettings.serializer(), default = { MediaSelectorSettings.Default })
        }
    override val defaultMediaPreference: Settings<MediaPreference> =
        SerializablePreference(
            profile.keyPrefix + UserSettingKeys.MEDIA_PREFERENCE,
            MediaPreference.serializer(),
            default = { MediaPreference.PlatformDefault },
        )
    override val profileSettings: Settings<ProfileSettings> = SerializablePreference(
        "profileSettings",
        ProfileSettings.serializer(),
        default = { ProfileSettings.Default },
    )
    override val proxySettings: Settings<ProxySettings> = SerializablePreference(
        "proxyPreferences",
        ProxySettings.serializer(),
        default = { ProxySettings.Default },
    )
    override val bangumiEndpointSettings: Settings<BangumiEndpointSettings> = SerializablePreference(
        "bangumiEndpointPreferences",
        BangumiEndpointSettings.serializer(),
        default = { BangumiEndpointSettings.Default },
    )
    override val bangumiMirrorCache: Settings<RepoHostedListCache> = SerializablePreference(
        "bangumiMirrorCache",
        RepoHostedListCache.serializer(),
        default = { RepoHostedListCache.Default },
    )
    override val bangumiEchAddressCache: Settings<RepoHostedListCache> = SerializablePreference(
        "bangumiEchAddressCache",
        RepoHostedListCache.serializer(),
        default = { RepoHostedListCache.Default },
    )
    override val bangumiEchDohCache: Settings<RepoHostedListCache> = SerializablePreference(
        "bangumiEchDohCache",
        RepoHostedListCache.serializer(),
        default = { RepoHostedListCache.Default },
    )
    override val mediaCacheSettings: Settings<MediaCacheSettings> = SerializablePreference(
        "cachePreferences",
        MediaCacheSettings.serializer(),
        default = { MediaCacheSettings.Default },
    )
    override val danmakuSettings: Settings<DanmakuSettings> = SerializablePreference(
        profile.keyPrefix + UserSettingKeys.DANMAKU_SETTINGS,
        DanmakuSettings.serializer(),
        default = { DanmakuSettings.Default },
    )
    override val uiSettings: Settings<UISettings> = SerializablePreference(
        "uiSettings",
        UISettings.serializer(),
        default = { UISettings.Default },
    )
    override val themeSettings: Settings<ThemeSettings> = SerializablePreference(
        "themeSettings",
        ThemeSettings.serializer(),
        default = { ThemeSettings.Default },
    )
    override val updateSettings: Settings<UpdateSettings> = SerializablePreference(
        "updateSettings",
        UpdateSettings.serializer(),
        default = { UpdateSettings.Default },
    )
    override val videoScaffoldConfig: Settings<VideoScaffoldConfig> =
        userSettings(profile, UserSettingKeys.PLAYER, VideoScaffoldConfig::withDeviceFieldsOf) { key ->
            SerializablePreference(key, VideoScaffoldConfig.serializer(), default = { VideoScaffoldConfig.Default })
        }
    override val playerKernelConfig: Settings<PlayerKernelConfig> = SerializablePreference(
        "playerKernelConfig",
        PlayerKernelConfig.serializer(),
        default = { PlayerKernelConfig.Default },
    )
    override val videoResolverSettings: Settings<VideoResolverSettings> = SerializablePreference(
        "videoResolverSettings",
        VideoResolverSettings.serializer(),
        default = { VideoResolverSettings.Default },
    )
    override val anitorrentConfig: Settings<AnitorrentConfig> = SerializablePreference(
        "anitorrentConfig",
        AnitorrentConfig.serializer(),
        default = { AnitorrentConfig.Default },
    )

    override val pikpakConfig: Settings<PikPakConfig> = SerializablePreference(
        "pikpakConfig",
        PikPakConfig.serializer(),
        default = { PikPakConfig.Default },
    )

    override val cloudDriveAccounts: Settings<CloudDriveAccounts> = SerializablePreference(
        "cloudDriveAccounts",
        CloudDriveAccounts.serializer(),
        default = { CloudDriveAccounts.Default },
    )

    override val cloudDriveAddedShares: Settings<CloudDriveAddedShares> = SerializablePreference(
        "cloudDriveAddedShares",
        CloudDriveAddedShares.serializer(),
        default = { CloudDriveAddedShares.Default },
    )

    override val togetherSettings: Settings<TogetherSettings> = SerializablePreference(
        "togetherSettings",
        TogetherSettings.serializer(),
        default = { TogetherSettings.Default },
    )
    override val togetherBrokerCache: Settings<RepoHostedListCache> = SerializablePreference(
        "togetherBrokerCache",
        RepoHostedListCache.serializer(),
        default = { RepoHostedListCache.Default },
    )

    override suspend fun readLegacyPreference(key: String): String? =
        preferences.data.first()[stringPreferencesKey(key)]

    override suspend fun removeLegacyPreference(key: String) {
        preferences.edit { it.remove(stringPreferencesKey(key)) }
    }

    override suspend fun isMarked(key: String): Boolean = preferences.data.first()[booleanPreferencesKey(key)] == true

    override suspend fun mark(key: String) {
        preferences.edit { it[booleanPreferencesKey(key)] = true }
    }

    override suspend fun readText(key: String): String? = preferences.data.first()[stringPreferencesKey(key)]

    override suspend fun writeText(key: String, value: String) {
        preferences.edit { it[stringPreferencesKey(key)] = value }
    }

    override val torrentPeerConfig: Settings<TorrentPeerConfig> = SerializablePreference(
        "torrentPeerConfig",
        TorrentPeerConfig.serializer(),
        default = { TorrentPeerConfig.Default },
    )

    override val oneshotActionConfig: Settings<OneshotActionConfig> = SerializablePreference(
        "oneshotActionConfig",
        OneshotActionConfig.serializer(),
        default = { OneshotActionConfig.Default },
    )

    override val analyticsSettings: Settings<AnalyticsSettings> = SerializablePreference(
        "analyticsSettings",
        AnalyticsSettings.serializer(),
        default = { AnalyticsSettings.default() },
    )

    override val debugSettings: Settings<DebugSettings> = SerializablePreference(
        "debugSettings",
        DebugSettings.serializer(),
        default = { DebugSettings.Default },
    )

    private companion object {
        private val logger = logger<SettingsRepository>()
    }
}
