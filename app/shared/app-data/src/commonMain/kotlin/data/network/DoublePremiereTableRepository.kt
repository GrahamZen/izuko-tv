/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import me.him188.ani.app.data.persistent.JsonFileCache
import me.him188.ani.app.domain.foundation.GitHubFileSources
import me.him188.ani.app.domain.foundation.RemoteFetch
import me.him188.ani.app.domain.foundation.RemoteRefresh
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration.Companion.hours

/**
 * 首周连播表: 第 1、2 集同时播出的作品 (一季几部), 来自 [GrahamZen/bangumi-sequel-seasons](https://github.com/GrahamZen/bangumi-sequel-seasons)
 * `wiki` 分支的 `premiere.tsv`, 每天更新一次. Bangumi 常把这些作品第 2 集起的日期晚记一周, 照它改正 (见 [me.him188.ani.app.domain.episode.EpisodeTimeline]).
 *
 * 表很小, 认出来的作品编号连同下载元数据存在 [file]. 从没取到过时是空的, 各集照 Bangumi 写的日期算.
 */
class DoublePremiereTableRepository(
    file: SystemPath,
    /** 惰性取, 构造期不碰 HttpClientProvider (同 [SeriesGraphTableRepository]) */
    private val client: () -> ScopedHttpClient,
    scope: CoroutineScope,
) {
    private val logger = logger<DoublePremiereTableRepository>()
    private val cache = JsonFileCache(file, DoublePremiereTableCache.serializer())
    private val localLoaded = CompletableDeferred<Unit>()

    /** 本机那一份; 还没读盘时为 null */
    private val table = MutableStateFlow<DoublePremiereTableCache?>(null)

    /** 首周连播两集的作品; 读完本机那一份就给 (没有时给空的), 换上新的再给 */
    val subjectIds: Flow<Set<Int>> = table.filterNotNull().map { it.subjectIds }.distinctUntilChanged()

    /** [subjectId] 是不是首周连播了两集 (照本机那一份; 正在读盘时等它读完) */
    suspend fun contains(subjectId: Int): Boolean = subjectId in subjectIds.first()

    init {
        scope.launch {
            try {
                table.value = cache.read() ?: DoublePremiereTableCache()
            } finally {
                localLoaded.complete(Unit)
            }
        }
        RemoteRefresh(
            name = "double premiere table",
            scope = scope,
            staleAfter = REFRESH_INTERVAL,
            checkEvery = CHECK_INTERVAL,
            lastFetchedAt = {
                localLoaded.await()
                table.value?.checkedAt?.takeIf { it > 0 }
            },
            fetch = ::fetch,
        )
    }

    /** 问一次; 没变或换上了新的返回 true */
    private suspend fun fetch(): Boolean {
        val current = table.value ?: DoublePremiereTableCache()
        val fetched = RemoteFetch.firstChanged(
            "double premiere table",
            TABLE_URLS,
            client,
            previous = RemoteFetch.Revision(current.source, current.etag),
        ) { _, bytes ->
            // 远程内容, 认不出格式就不用 (例如 CDN 回了一张错误页)
            parse(bytes.decodeToString()) ?: RemoteFetch.reject("not a table file")
        } ?: return false
        val updated = when (fetched) {
            is RemoteFetch.Conditional.NotModified -> current.copy(checkedAt = currentTimeMillis())
            is RemoteFetch.Conditional.Changed -> {
                logger.info { "double premiere table updated from ${fetched.source}: ${fetched.value.size} subjects" }
                DoublePremiereTableCache(fetched.value, fetched.etag, fetched.source, currentTimeMillis())
            }
        }
        table.value = updated
        cache.write(updated)
        return true
    }

    companion object {
        /** 表放在单独的分支上: 它的来源要求停用时整条分支删掉 */
        private val TABLE_URLS = GitHubFileSources.urls("GrahamZen/bangumi-sequel-seasons", "premiere.tsv", branch = "wiki")

        /** 表每天更新一次, 每天看一眼 (多数时候是 304) */
        private val REFRESH_INTERVAL = 20.hours
        private val CHECK_INTERVAL = 6.hours

        /** 表头 `bgm_id	first_air`, 其后一行一部, `#` 开头的是说明; 没有表头 (不是这张表) 为 null, 认不出的行跳过 */
        internal fun parse(text: String): Set<Int>? {
            val lines = text.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() && !it.startsWith("#") }.toList()
            if (lines.firstOrNull()?.startsWith("bgm_id\t") != true) return null
            return lines.drop(1).mapNotNullTo(LinkedHashSet()) { it.substringBefore('\t').toIntOrNull() }
        }
    }
}

/** [DoublePremiereTableRepository] 存在本机的: 认出来的作品与下载元数据 */
@Serializable
internal data class DoublePremiereTableCache(
    val subjectIds: Set<Int> = emptySet(),
    val etag: String? = null,
    /** 从哪个地址下的 (ETag 只对同一个入口有效) */
    val source: String? = null,
    /** 上次问的时刻 (取到新的或确认没变); 没问成过为 0 */
    val checkedAt: Long = 0,
)
