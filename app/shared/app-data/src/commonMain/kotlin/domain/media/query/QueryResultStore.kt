/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.toLocalDateOrNull
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.createDirectories
import me.him188.ani.utils.io.delete
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.length
import me.him188.ani.utils.io.list
import me.him188.ani.utils.io.moveTo
import me.him188.ani.utils.io.readBytes
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.writeBytes
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

/**
 * 查询结果的存盘 (见 [QueryCenter]): 一个键一个文件, 放在缓存目录里 (系统清缓存时一起清, 换电视不带).
 * 进程在后台被杀、重启以后, 够新的照存着的答, 写的仍是当初查的时刻.
 *
 * - 只存查成了的 ([QueryResult.Found]); 有存不下的资源 (不是 [DefaultMedia]) 或多于 [MAX_MEDIA] 条时整份不存:
 *   存一半会当成查过了只有这些;
 * - 到期作废: 这部下一集播出的那天 (请求的分集列表里的播出日期; 当天播出的算到当天结束), 至多 [KEEP_FOR];
 * - 至多 [MAX_KEYS] 个键、共 [MAX_BYTES] 字节, 超了丢最久没用的 (读或写都算用过);
 * - 读坏的文件当没有, 删掉.
 */
internal class QueryResultStore(
    private val files: Files,
    private val clock: () -> Long = { currentTimeMillis() },
    private val maxKeys: Int = MAX_KEYS,
    private val maxBytes: Long = MAX_BYTES,
) {
    /** 存盘的地方: 正式的是缓存目录 ([inDirectory]), 单测在内存里 */
    interface Files {
        suspend fun read(name: String): String?
        suspend fun write(name: String, text: String)
        suspend fun delete(name: String)

        /** 现有的文件与大小 */
        suspend fun list(): Map<String, Long>
    }

    @Serializable
    class Stored(
        val key: String,
        val fetchedAt: Long,
        val expiresAt: Long,
        val episodesDigest: String,
        val relocated: Boolean = false,
        val media: List<DefaultMedia>,
    )

    @Serializable
    private class Index(val files: List<IndexEntry> = emptyList())

    /** [name] 的文件 [bytes] 字节, [lastUsedAt] 最近一次读写 */
    @Serializable
    private class IndexEntry(val name: String, val bytes: Long, val lastUsedAt: Long)

    private val lock = Mutex()

    /** 文件名 → 大小与最近用过的时刻, 按最近用过的先后排 (最久没用的在前); 第一次用时读回来 */
    private var index: LinkedHashMap<String, IndexEntry>? = null

    /** [key] 存着、没到期的结果; 没有为 null */
    suspend fun get(key: QueryKey): Stored? = lock.withLock {
        val index = indexLocked()
        val name = fileNameOf(key)
        val entry = index[name] ?: return null
        val stored = try {
            files.read(name)?.let { json.decodeFromString(Stored.serializer(), it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Query result $name is unreadable, discarding it" }
            null
        }
        if (stored == null || stored.key != key.toString() || stored.expiresAt <= clock()) {
            index.remove(name)
            files.delete(name)
            writeIndexLocked()
            return null
        }
        index.remove(name)
        index[name] = IndexEntry(name, entry.bytes, clock())
        writeIndexLocked()
        stored
    }

    /** 存 [key] 查成了的 [result] (照 [request] 的分集列表算到期); 存不下 (见类说明) 不存 */
    suspend fun put(key: QueryKey, result: QueryResult.Found, fetchedAt: Long, request: MediaFetchRequest) {
        val media = result.media.filterIsInstance<DefaultMedia>()
        if (media.size != result.media.size || media.size > MAX_MEDIA) return
        val stored = Stored(key.toString(), fetchedAt, expiresAtOf(request, fetchedAt), result.episodesDigest, result.relocated, media)
        val text = json.encodeToString(Stored.serializer(), stored)
        lock.withLock {
            val index = indexLocked()
            val name = fileNameOf(key)
            files.write(name, text)
            index.remove(name)
            index[name] = IndexEntry(name, text.encodeToByteArray().size.toLong(), clock())
            evictLocked(index)
            writeIndexLocked()
        }
    }

    /** 不要 [key] 存着的了; [key] 为 null 时全不要 */
    suspend fun forget(key: QueryKey?) = lock.withLock {
        val index = indexLocked()
        val names = if (key == null) index.keys.toList() else listOf(fileNameOf(key))
        for (name in names) {
            index.remove(name)
            files.delete(name)
        }
        writeIndexLocked()
    }

    /** 存着几个键、共多少字节 */
    suspend fun usage(): Pair<Int, Long> = lock.withLock {
        val index = indexLocked()
        index.size to index.values.sumOf { it.bytes }
    }

    private fun evictLocked(index: LinkedHashMap<String, IndexEntry>) {
        var bytes = index.values.sumOf { it.bytes }
        val iterator = index.entries.iterator()
        while ((index.size > maxKeys || bytes > maxBytes) && iterator.hasNext()) {
            val (name, entry) = iterator.next()
            iterator.remove()
            bytes -= entry.bytes
            // 在锁里删: 文件少, 一次只删超出的那几个
            pendingDeletes += name
        }
    }

    private val pendingDeletes = mutableListOf<String>()

    private suspend fun writeIndexLocked() {
        for (name in pendingDeletes) files.delete(name)
        pendingDeletes.clear()
        val index = index ?: return
        files.write(INDEX_NAME, json.encodeToString(Index.serializer(), Index(index.values.toList())))
    }

    /** 读回目录: 照索引排先后; 索引里没有的文件 (索引坏了、写索引前进程没了) 当最久没用的; 索引里有、文件没了的去掉 */
    private suspend fun indexLocked(): LinkedHashMap<String, IndexEntry> {
        index?.let { return it }
        val existing = files.list() - INDEX_NAME
        val recorded = try {
            files.read(INDEX_NAME)?.let { json.decodeFromString(Index.serializer(), it) }?.files.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Query result index is unreadable, rebuilding it" }
            emptyList()
        }
        val byName = recorded.associateBy { it.name }
        val unknown = existing.filterKeys { it !in byName }.map { (name, bytes) -> IndexEntry(name, bytes, 0) }
        val known = recorded.filter { it.name in existing }.sortedBy { it.lastUsedAt }
        return LinkedHashMap<String, IndexEntry>().also { map ->
            for (entry in unknown + known) map[entry.name] = entry
            index = map
            evictLocked(map)
        }
    }

    companion object {
        /** 至多存几个键 */
        const val MAX_KEYS = 300

        /** 至多共存多少字节 (32 MB): 一个源的一份结果大多几十 KB, 整部的 BT 结果几百 KB */
        const val MAX_BYTES = 32L * 1024 * 1024

        /** 一份结果至多几条, 多了不存 */
        const val MAX_MEDIA = 2000

        /** 至多存多久 */
        val KEEP_FOR: Duration = 7.days

        private const val INDEX_NAME = "index.json"

        private val logger = logger<QueryResultStore>()
        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        private fun fileNameOf(key: QueryKey): String = stableDigest(key.toString()) + ".json"

        /**
         * 存着的结果到哪一刻作废: 这部下一集播出的那天零点 (当天播出的算到当天结束), 不晚于 [fetchedAt] + [KEEP_FOR].
         * 播出日期取 [request] 的分集列表; 没有时只按 [KEEP_FOR].
         */
        internal fun expiresAtOf(request: MediaFetchRequest, fetchedAt: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Long {
            val day = 1.days.inWholeMilliseconds
            val nextAir = request.episodes.mapNotNull { episode ->
                episode.airDate.toLocalDateOrNull()?.atStartOfDayIn(timeZone)?.toEpochMilliseconds()
            }.filter { it + day > fetchedAt }.minOfOrNull { if (it > fetchedAt) it else it + day }
            val longest = fetchedAt + KEEP_FOR.inWholeMilliseconds
            return nextAir?.let { minOf(it, longest) } ?: longest
        }

        /** 缓存目录下放结果的子目录 */
        const val DIRECTORY_NAME = "query-results"

        /** 放在目录 [dir] 里 (缓存目录下的 [DIRECTORY_NAME]) */
        fun inDirectory(dir: SystemPath): QueryResultStore = QueryResultStore(DirectoryFiles(dir))
    }
}

private class DirectoryFiles(private val dir: SystemPath) : QueryResultStore.Files {
    override suspend fun read(name: String): String? = withContext(Dispatchers.IO_) {
        val file = dir.resolve(name)
        if (file.exists()) file.readBytes().decodeToString() else null
    }

    override suspend fun write(name: String, text: String) = withContext(Dispatchers.IO_) {
        dir.createDirectories()
        // 先写临时文件再挪过去: 写到一半进程被杀也不会留下半截
        val temp = dir.resolve("$name.tmp")
        temp.writeBytes(text.encodeToByteArray())
        temp.moveTo(dir.resolve(name))
    }

    override suspend fun delete(name: String) = withContext(Dispatchers.IO_) {
        runCatching { dir.resolve(name).delete() }
        Unit
    }

    override suspend fun list(): Map<String, Long> = withContext(Dispatchers.IO_) {
        if (!dir.exists()) return@withContext emptyMap()
        dir.list().map { it.name }.filter { it.endsWith(".json") }.associateWith { dir.resolve(it).length() }
    }
}

/** 一份查成了的结果的资源 (存着的转回来) */
internal fun QueryResultStore.Stored.toResult(): QueryResult.Found = QueryResult.Found(media, episodesDigest, relocated)
