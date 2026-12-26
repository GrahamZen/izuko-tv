/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.user

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.data.persistent.DataStoreJson
import me.him188.ani.app.domain.profile.UserProfile

/**
 * 每人一份的设置 (docs/contributing/code/user-profiles.md): 与整机的设置存在同一个文件里, 1 号用户用原来的键, 别的用户的键加
 * [UserProfile.keyPrefix]。这里列的是不加前缀的键; 没列的整机一份。
 */
object UserSettingKeys {
    const val DANMAKU_ENABLED = "danmaku_enabled"
    const val DANMAKU_CONFIG = "danmaku_config"
    const val DANMAKU_FILTER_CONFIG = "danmaku_filter_config"
    const val DANMAKU_SETTINGS = "danmakuSettings"
    const val MEDIA_SELECTOR = "mediaSelectorSettings"
    const val MEDIA_PREFERENCE = "defaultMediaPreference"
    const val PLAYER = "videoScaffoldConfig"

    val all: Set<String> = setOf(
        DANMAKU_ENABLED, DANMAKU_CONFIG, DANMAKU_FILTER_CONFIG, DANMAKU_SETTINGS, MEDIA_SELECTOR, MEDIA_PREFERENCE, PLAYER,
    )
}

/** 播放器设置里跟着设备的几项 (解码、画质、音频输出、屏幕) 换成 [device] 的; 别的是播放习惯, 每人一份 */
internal fun VideoScaffoldConfig.withDeviceFieldsOf(device: VideoScaffoldConfig): VideoScaffoldConfig = copy(
    videoEnhancementDefaultMode = device.videoEnhancementDefaultMode,
    enableHighQualityAudioTimeStretch = device.enableHighQualityAudioTimeStretch,
    enablePlaybackDiskCache = device.enablePlaybackDiskCache,
    audioPassthrough = device.audioPassthrough,
    tunneledPlayback = device.tunneledPlayback,
    displayModeId = device.displayModeId,
    playerVolume = device.playerVolume,
)

/** 选源设置里跟着设备的几项 (搜索怎么跑、数据源订阅的顺序) 换成 [device] 的; 别的是选源偏好, 每人一份 */
internal fun MediaSelectorSettings.withDeviceFieldsOf(device: MediaSelectorSettings): MediaSelectorSettings = copy(
    enableImageCaptchaAutoSolve = device.enableImageCaptchaAutoSolve,
    webSearchCacheTtl = device.webSearchCacheTtl,
    fullSearchMode = device.fullSearchMode,
    searchConcurrency = device.searchConcurrency,
    restoreSubscriptionOrder = device.restoreSubscriptionOrder,
)

/**
 * 存着的一份设置 [own] (JSON, null = 没存过, 是默认的) 里跟着设备的几项换成 [device] 的. 只有播放器与选源设置 (键 [key]) 有这样的项, 别的原样.
 * 哪边读不懂也原样.
 */
internal fun storedWithDeviceFieldsOf(key: String, own: String?, device: String?): String? {
    fun <T> replaced(serializer: KSerializer<T>, default: T, withDeviceFieldsOf: (T, T) -> T): String? {
        fun decode(text: String?): T = text?.let { DataStoreJson.decodeFromString(serializer, it) } ?: default
        return try {
            DataStoreJson.encodeToString(serializer, withDeviceFieldsOf(decode(own), decode(device)))
        } catch (_: IllegalArgumentException) {
            own
        }
    }
    return when (key) {
        UserSettingKeys.PLAYER -> replaced(VideoScaffoldConfig.serializer(), VideoScaffoldConfig.Default, VideoScaffoldConfig::withDeviceFieldsOf)
        UserSettingKeys.MEDIA_SELECTOR ->
            replaced(MediaSelectorSettings.serializer(), MediaSelectorSettings.Default, MediaSelectorSettings::withDeviceFieldsOf)

        else -> own
    }
}

/**
 * 每人一份、但有几项跟着设备的设置 [name]: 1 号用户就是整机的那一份; 别的用户自己存一份, 跟着设备的几项读写都走整机的那一份。
 *
 * @param create 建出存在某个键下的那一份
 * @param withDeviceFieldsOf 第一个参数里跟着设备的几项换成第二个的
 */
internal fun <T> userSettings(
    profile: UserProfile,
    name: String,
    withDeviceFieldsOf: (T, T) -> T,
    create: (key: String) -> Settings<T>,
): Settings<T> {
    val device = create(name)
    return if (profile.isPrimary) device else UserSettings(create(profile.keyPrefix + name), device, withDeviceFieldsOf)
}

private class UserSettings<T>(
    private val own: Settings<T>,
    private val device: Settings<T>,
    private val withDeviceFieldsOf: (T, T) -> T,
) : Settings<T> {
    private val lock = Mutex()

    override val flow: Flow<T> = combine(own.flow, device.flow, withDeviceFieldsOf).distinctUntilChanged()

    override suspend fun set(value: T) = update { value }

    override suspend fun update(update: T.() -> T) = lock.withLock {
        val shared = device.flow.first()
        val next = withDeviceFieldsOf(own.flow.first(), shared).update()
        own.set(next)
        if (withDeviceFieldsOf(shared, next) != shared) device.update { withDeviceFieldsOf(this, next) }
    }
}
