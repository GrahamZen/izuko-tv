/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.web

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import me.him188.ani.app.data.persistent.database.dao.WebSearchCachePageRowCount
import me.him188.ani.app.data.persistent.database.dao.WebSearchSessionCacheDao
import me.him188.ani.app.data.persistent.database.dao.WebSearchSessionCacheEntity
import me.him188.ani.app.data.repository.media.SelectorMediaSourceEpisodeCacheRepository
import me.him188.ani.app.domain.mediasource.web.captcha.UnsupportedCaptchaBrowserFactory
import me.him188.ani.app.domain.mediasource.web.captcha.WebSessionManager
import me.him188.ani.app.domain.mediasource.web.captcha.WebSourceCookieJar
import me.him188.ani.app.domain.mediasource.web.captcha.WebSourceIdentityRegistry
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.source.serializeArguments
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.time.Duration

/**
 * 用 [MockEngine] 模拟站点, 构造一个走真实 [WebSessionManager] 链路、不命中搜索缓存的 [SelectorMediaSource].
 */
internal fun TestScope.createTestSelectorMediaSource(
    searchConfig: SelectorSearchConfig,
    engine: MockEngine,
    mediaSourceId: String = "test-source",
    cacheDao: WebSearchSessionCacheDao = NoopWebSearchSessionCacheDao,
    /** 用户设置的搜索缓存有效期. 默认 0, 即不写缓存. */
    cacheTtl: Duration = Duration.ZERO,
    /** 几个数据源共用同一份缓存与站点搜索记忆时传同一个 */
    repository: SelectorMediaSourceEpisodeCacheRepository = SelectorMediaSourceEpisodeCacheRepository(cacheDao, flowOf(cacheTtl)),
): SelectorMediaSource {
    val client = HttpClient(engine).asScopedHttpClient()
    val sessionManager = WebSessionManager(
        browserFactory = UnsupportedCaptchaBrowserFactory,
        evaluator = PageEvaluator(),
        cookieJar = WebSourceCookieJar(),
        identityRegistry = WebSourceIdentityRegistry(),
        client = client,
        backgroundScope = backgroundScope,
    )
    val arguments = SelectorMediaSourceArguments.Default.copy(searchConfig = searchConfig)
    return SelectorMediaSource(
        mediaSourceId = mediaSourceId,
        config = MediaSourceConfig(
            serializedArguments = MediaSourceConfig.serializeArguments(
                SelectorMediaSourceArguments.serializer(),
                arguments,
            ),
        ),
        repository = repository,
        client = client,
        sessionManager = sessionManager,
    )
}

/**
 * 不存储任何行的 [WebSearchSessionCacheDao]: 搜索缓存永远不命中, 每次都请求站点.
 */
/**
 * 真的存行的 [WebSearchSessionCacheDao], 用于验证搜索缓存与关键词记忆.
 */
internal class InMemoryWebSearchSessionCacheDao : WebSearchSessionCacheDao {
    val rows = mutableListOf<WebSearchSessionCacheEntity>()
    private var nextId = 1L

    /** 几个条目页同时取、同时写缓存: 同 Room 一样一次一个 (可重入: 几个查询互相调用) */
    private val lock = SynchronizedObject()

    override suspend fun subjectUrlOf(mediaSourceId: String, playUrl: String): String? = synchronized(lock) {
        rows.filter { it.mediaSourceId == mediaSourceId && it.playUrl == playUrl }.maxByOrNull { it.cachedAt }?.subjectUrl
    }

    override suspend fun insertAll(items: List<WebSearchSessionCacheEntity>) = synchronized(lock) {
        items.forEach { rows += it.copy(id = nextId++) }
    }

    override suspend fun markRoundComplete(requesterSubjectId: Int?, mediaSourceId: String, subjectName: String) = synchronized(lock) {
        rows.replaceAll {
            if (it.requesterSubjectId == requesterSubjectId && it.mediaSourceId == mediaSourceId && it.subjectName == subjectName) {
                it.copy(roundComplete = true)
            } else {
                it
            }
        }
    }

    override suspend fun deletePage(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        subjectName: String,
        subjectUrl: String,
    ) = synchronized(lock) {
        rows.removeAll {
            it.requesterSubjectId == requesterSubjectId && it.mediaSourceId == mediaSourceId &&
                    it.subjectName == subjectName && it.subjectUrl == subjectUrl
        }
        Unit
    }

    override suspend fun filterBySubjectName(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        subjectName: String,
        now: Long,
    ): List<WebSearchSessionCacheEntity> = synchronized(lock) {
        rows.filter {
            it.requesterSubjectId == requesterSubjectId && it.mediaSourceId == mediaSourceId &&
                    it.subjectName == subjectName && it.expiresAt > now
        }.sortedBy { it.id }
    }

    override suspend fun subjectNamesWithCache(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        now: Long,
    ): List<String> = synchronized(lock) {
        rows.filter {
            it.requesterSubjectId == requesterSubjectId && it.mediaSourceId == mediaSourceId && it.expiresAt > now
        }.map { it.subjectName }.distinct()
    }

    // 与 DAO 里的 SQL 同一判据: 集号就是 sort / ep 的, 以及不是纯数字的 (没有集号、特殊剧集、解析不出的)
    override suspend fun filterForEpisode(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        subjectName: String,
        sort: String,
        ep: String?,
        now: Long,
    ): List<WebSearchSessionCacheEntity> = filterBySubjectName(requesterSubjectId, mediaSourceId, subjectName, now).filter {
        val episode = it.episodeSortOrEp?.toString()
        episode == null || episode == sort || episode == ep || episode.isEmpty() || episode.any { c -> c !in '0'..'9' }
    }

    override suspend fun countRowsByPage(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        subjectName: String,
        now: Long,
    ): List<WebSearchCachePageRowCount> = filterBySubjectName(requesterSubjectId, mediaSourceId, subjectName, now)
        .groupingBy { it.subjectUrl }.eachCount()
        .map { (url, count) -> WebSearchCachePageRowCount(url, count) }

    override suspend fun filterByPage(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        subjectName: String,
        subjectUrl: String,
        now: Long,
    ): List<WebSearchSessionCacheEntity> =
        filterBySubjectName(requesterSubjectId, mediaSourceId, subjectName, now).filter { it.subjectUrl == subjectUrl }

    override suspend fun deleteExpired(now: Long) = synchronized(lock) {
        rows.removeAll { it.expiresAt <= now }
        Unit
    }

    override suspend fun deleteByRequestedSubject(requesterSubjectId: Int?) = synchronized(lock) {
        rows.removeAll { it.requesterSubjectId == requesterSubjectId }
        Unit
    }

    override suspend fun deleteByRequestedSubjectAndSource(requesterSubjectId: Int?, mediaSourceId: String) = synchronized(lock) {
        rows.removeAll { it.requesterSubjectId == requesterSubjectId && it.mediaSourceId == mediaSourceId }
        Unit
    }
}

internal object NoopWebSearchSessionCacheDao : WebSearchSessionCacheDao {
    override suspend fun subjectUrlOf(mediaSourceId: String, playUrl: String): String? = null

    override suspend fun insertAll(items: List<WebSearchSessionCacheEntity>) {}
    override suspend fun markRoundComplete(requesterSubjectId: Int?, mediaSourceId: String, subjectName: String) {}
    override suspend fun deletePage(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        subjectName: String,
        subjectUrl: String,
    ) {
    }

    override suspend fun filterBySubjectName(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        subjectName: String,
        now: Long,
    ): List<WebSearchSessionCacheEntity> = emptyList()

    override suspend fun subjectNamesWithCache(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        now: Long,
    ): List<String> = emptyList()

    override suspend fun filterForEpisode(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        subjectName: String,
        sort: String,
        ep: String?,
        now: Long,
    ): List<WebSearchSessionCacheEntity> = emptyList()

    override suspend fun countRowsByPage(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        subjectName: String,
        now: Long,
    ): List<WebSearchCachePageRowCount> = emptyList()

    override suspend fun filterByPage(
        requesterSubjectId: Int?,
        mediaSourceId: String,
        subjectName: String,
        subjectUrl: String,
        now: Long,
    ): List<WebSearchSessionCacheEntity> = emptyList()

    override suspend fun deleteExpired(now: Long) {}
    override suspend fun deleteByRequestedSubject(requesterSubjectId: Int?) {}
    override suspend fun deleteByRequestedSubjectAndSource(requesterSubjectId: Int?, mediaSourceId: String) {}
}
