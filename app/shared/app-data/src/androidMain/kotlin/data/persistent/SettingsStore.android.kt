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
import androidx.datastore.core.MultiProcessDataStoreFactory
import androidx.datastore.dataStoreFile
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.profile.UserSettingsSplit
import me.him188.ani.app.platform.Context
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.toFile
import me.him188.ani.utils.io.toKtPath

actual fun Context.createPlatformDataStoreManager(): PlatformDataStoreManager = PlatformDataStoreManagerAndroid(this)

internal class PlatformDataStoreManagerAndroid(
    private val context: Context,
) : PlatformDataStoreManager() {
    override fun resolveDataStoreFile(name: String): SystemPath {
        return context.applicationContext.dataStoreFile(name).toKtPath().inSystem
    }

    private val Context.legacyTokenStoreImpl by preferencesDataStore(
        "tokens",
        corruptionHandler = replaceFileCorruptionHandlerForPreferences,
    )
    override val legacyTokenStore: DataStore<Preferences> get() = context.legacyTokenStoreImpl

    private val Context.preferencesStoreImpl by preferencesDataStore(
        PREFERENCES,
        corruptionHandler = replaceFileCorruptionHandlerForPreferences,
    )
    override val preferencesStore: DataStore<Preferences> get() = context.preferencesStoreImpl

    private val Context.preferredAlliancesStoreImpl by preferencesDataStore(
        PREFERRED_ALLIANCES,
        corruptionHandler = replaceFileCorruptionHandlerForPreferences,
    )
    override val preferredAllianceStore: DataStore<Preferences> get() = context.preferredAlliancesStoreImpl

    private val Context.mediaCacheMetadataStoreImpl by lazy {
        MultiProcessDataStoreFactory.create(
            serializer = ListSerializer(MediaCacheSave.serializer()).asDataStoreSerializer({ emptyList() }),
            produceFile = { resolveDataStoreFile("mediaCacheMetadataV2").toFile() },
            corruptionHandler = ReplaceFileCorruptionHandler { emptyList() },
        )
    }

    override val mediaCacheMetadataStore: DataStore<List<MediaCacheSave>>
        get() = context.mediaCacheMetadataStoreImpl
}

/**
 * 设置整机一份的版本升级上来、有几个用户时, 给每人复制一份 (见 [UserSettingsSplit]). 应用入口里 [UserProfiles.install] 之后、打开设置之前调:
 * 要在这时做完, 之后设置的存储就开着了. 做过一次之后什么都不做.
 */
fun Context.splitUserSettingsIfNeeded() {
    val split = UserSettingsSplit(
        registry = UserProfiles.registry,
        preferences = dataStores.resolveDataStoreFile("$PREFERENCES.preferences_pb"),
        subjectPreferences = dataStores.resolveDataStoreFile("$PREFERRED_ALLIANCES.preferences_pb"),
        dataStoreFile = dataStores::resolveDataStoreFile,
        dataDir = filesDir.toKtPath().inSystem,
    )
    if (split.needed) runBlocking { split.apply() }
}

private const val PREFERENCES = "preferences"
private const val PREFERRED_ALLIANCES = "preferredAlliances"
