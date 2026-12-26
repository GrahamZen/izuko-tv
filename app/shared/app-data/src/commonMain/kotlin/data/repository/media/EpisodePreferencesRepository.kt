/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.media

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.SubjectSearchKeywords
import me.him188.ani.app.data.persistent.DataStoreJson
import me.him188.ani.app.data.persistent.database.dao.PreferredWebMediaSource
import me.him188.ani.app.data.persistent.database.dao.PreferredWebMediaSourceDao
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.core.component.KoinComponent
import org.koin.mp.KoinPlatform

/**
 * 编辑查询请求后按条目记住搜索名 (主搜索名 + 次要名): 与 Bangumi 名字 ([default], 由 Bangumi 信息生成、未套用改动的请求)
 * 一致时删掉记录. 分集字段每集不同, 不记. 缓存页选资源与 Web 控制台缓存面板共用, 规则同播放页 (`EpisodeViewModel.updateFetchRequest`).
 */
suspend fun EpisodePreferencesRepository.rememberSearchNames(subjectId: Int, edited: MediaFetchRequest, default: MediaFetchRequest) {
    setSearchKeywords(subjectId, SubjectSearchKeywords(edited.subjectNames).takeIf { edited.subjectNames != default.subjectNames })
}

interface EpisodePreferencesRepository : KoinComponent {
    /**
     * 获取用户对这个条目的设置, 当不存在时返回全局默认设置 [SettingsRepository.defaultMediaPreference]
     * @see SettingsRepository.defaultMediaPreference
     */
    fun mediaPreferenceFlow(subjectId: Int): Flow<MediaPreference>
    suspend fun setMediaPreference(subjectId: Int, mediaPreference: MediaPreference)

    /** 忘掉这个条目记的设置, 之后 [mediaPreferenceFlow] 照全局默认设置 */
    suspend fun removeMediaPreference(subjectId: Int)

    suspend fun setPreferredWebMediaSource(subjectId: Int, webSourceId: String)

    fun getPreferredWebMediaSource(subjectId: Int): Flow<String?>

    suspend fun removePreferredWebMediaSource(subjectId: Int)

    /**
     * 用户为该条目改过的数据源搜索关键词. 没改过时为 `null`.
     * @see SubjectSearchKeywords
     */
    fun searchKeywordsFlow(subjectId: Int): Flow<SubjectSearchKeywords?>

    /**
     * 这台设备上几个用户为该条目改过的搜索关键词合在一起 (按用户编号先后), 都没改过时为 `null`. 后台替所有用户查更新的 (订阅) 用它:
     * 用户改过名多半是照默认的名字搜不到, 换别人在用时照样要搜得到.
     */
    suspend fun searchKeywordsOfAllUsers(subjectId: Int): SubjectSearchKeywords? = searchKeywordsFlow(subjectId).first()

    /**
     * 保存该条目的搜索关键词; 传 `null` 表示恢复成 Bangumi 的名字.
     */
    suspend fun setSearchKeywords(subjectId: Int, keywords: SubjectSearchKeywords?)
}

class EpisodePreferencesRepositoryImpl(
    private val store: DataStore<Preferences>,
    private val preferredWebMediaSourceDao: PreferredWebMediaSourceDao,
    private val defaultMediaPreference: Flow<MediaPreference> = KoinPlatform.getKoin()
        .get<SettingsRepository>().defaultMediaPreference.flow,
    /** [store] 是这个用户自己的那部分, 这是几个用户的都在里面的那一份 */
    private val allUsers: DataStore<Preferences> = store,
) : EpisodePreferencesRepository, KoinComponent {
    private val logger = logger<EpisodePreferencesRepositoryImpl>()
    private val json = DataStoreJson

    override fun mediaPreferenceFlow(subjectId: Int): Flow<MediaPreference> {
        return store.data.map {
            it[stringPreferencesKey(subjectId.toString())]
        }.map {
            if (it.isNullOrBlank()) {
//                logger.info { "Loaded user MediaPreference for subject $subjectId: null, use default" }
                return@map defaultMediaPreference.first()
            }
            val res = kotlin.runCatching {
                json.decodeFromString(MediaPreference.serializer(), it)
            }.getOrNull() ?: defaultMediaPreference.first()
//            logger.info { "Loaded user MediaPreference for subject $subjectId: $res" }
            res
        }
    }

    override suspend fun setMediaPreference(subjectId: Int, mediaPreference: MediaPreference) {
        logger.info { "Saved user MediaPreference for subject $subjectId: $mediaPreference" }
        store.edit {
            it[stringPreferencesKey(subjectId.toString())] =
                json.encodeToString(MediaPreference.serializer(), mediaPreference)
        }
    }

    override suspend fun removeMediaPreference(subjectId: Int) {
        logger.info { "Removed user MediaPreference for subject $subjectId" }
        store.edit { it.remove(stringPreferencesKey(subjectId.toString())) }
    }

    override suspend fun setPreferredWebMediaSource(subjectId: Int, webSourceId: String) {
        logger.info { "Saved user preferred web source for subject $subjectId to $webSourceId" }
        preferredWebMediaSourceDao.setPreferredMediaSource(PreferredWebMediaSource(subjectId, webSourceId))
    }

    override fun getPreferredWebMediaSource(subjectId: Int): Flow<String?> {
        return preferredWebMediaSourceDao.getPreferredMediaSourceId(subjectId)
    }

    override suspend fun removePreferredWebMediaSource(subjectId: Int) {
        preferredWebMediaSourceDao.deletePreferredMediaSource(subjectId)
    }

    // 与 MediaPreference 共用一个 store; MediaPreference 的键是裸 subjectId, 这里加前缀区分
    private fun searchKeywordsKey(subjectId: Int) = stringPreferencesKey("search_keywords:$subjectId")

    override fun searchKeywordsFlow(subjectId: Int): Flow<SubjectSearchKeywords?> {
        return store.data.map { it[searchKeywordsKey(subjectId)] }.map(::decodeSearchKeywords)
    }

    private fun decodeSearchKeywords(encoded: String?): SubjectSearchKeywords? {
        if (encoded.isNullOrBlank()) return null
        return runCatching {
            json.decodeFromString(SubjectSearchKeywords.serializer(), encoded)
        }.getOrNull()
    }

    override suspend fun searchKeywordsOfAllUsers(subjectId: Int): SubjectSearchKeywords? {
        val own = searchKeywordsKey(subjectId).name
        val names = allUsers.data.first().asMap().entries
            .mapNotNull { (key, value) -> UserProfile.idOfScopedKey(key.name, own)?.let { it to decodeSearchKeywords(value as? String) } }
            .sortedBy { it.first }
            .flatMap { it.second?.names.orEmpty() }
            .distinct()
        return if (names.isEmpty()) null else SubjectSearchKeywords(names)
    }

    override suspend fun setSearchKeywords(subjectId: Int, keywords: SubjectSearchKeywords?) {
        logger.info { "Saved search keywords for subject $subjectId: $keywords" }
        store.edit {
            val key = searchKeywordsKey(subjectId)
            if (keywords == null) {
                it.remove(key)
            } else {
                it[key] = json.encodeToString(SubjectSearchKeywords.serializer(), keywords)
            }
        }
    }
}