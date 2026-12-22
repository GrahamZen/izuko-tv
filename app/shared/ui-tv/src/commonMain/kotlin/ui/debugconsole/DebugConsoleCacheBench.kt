/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.debugconsole

import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.app.domain.media.selector.UnsafeOriginalMediaAccess
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.PlaybackRequestHints
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.httpdownloader.DownloadId
import me.him188.ani.utils.httpdownloader.DownloadOptions
import me.him188.ani.utils.httpdownloader.DownloadStatus
import me.him188.ani.utils.httpdownloader.DownloadTestKnobs
import me.him188.ani.utils.httpdownloader.HttpDownloader
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.openani.mediamp.source.UriMediaData
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * 测试包: 用应用真正的缓存下载器 (写盘、记进度、存库都一样) 下几份文件, 每秒记一行速度与主线程 / 共用 IO 池 / 数据库各要排队多久,
 * 跑完删掉下的东西. 几个条件见 [DownloadTestKnobs].
 *
 * - `api/debug/bench/files`: 能拿来测的文件: 已有的网盘缓存 (`cache:<序号>`) 与播放页的候选 (`player:<序号>`);
 * - `api/debug/bench/start?files=cache:0,cache:1&n=3&fixed=32&max=96&start=&threads=4&seconds=60`: `n` 份 (文件不够时循环用);
 * - `api/debug/bench`: 进行到哪、结果; `api/debug/bench/stop`;
 * - `api/debug/bench/knobs?max=&threads=&fixed=&start=`: 只改条件, 给平常的缓存用; `reset=1` 恢复.
 */
@OptIn(ExperimentalAtomicApi::class, UnsafeOriginalMediaAccess::class)
internal object DebugConsoleCacheBench {
    var platformStats: () -> Map<String, String> = { emptyMap() }
    var keepAwake: (Boolean) -> Unit = {}

    private val logger = logger("CacheBench")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineName("CacheBench"))

    @Volatile
    private var job: Job? = null

    @Volatile
    private var phase = "idle"

    @Volatile
    private var conditions: JsonObject = buildJsonObject {}

    @Volatile
    private var samples: List<Sample> = emptyList()

    @Volatile
    private var error: String? = null

    private class Sample(
        val second: Int, val bytes: Long, val active: Int, val segments: Int, val crawls: Int, val failures: Int,
        val mainMs: Long, val ioMs: Long, val dbMs: Long, val stats: String,
    )

    private class Source(val key: String, val title: String, val media: Media, val episode: EpisodeMetadata)

    suspend fun files(): JsonObject {
        val list = sources()
        return buildJsonObject {
            put("ok", true)
            putJsonArray("files") {
                for (s in list) add(buildJsonObject { put("key", s.key); put("title", s.title.takeLast(80)) })
            }
            putJsonObject("device") { platformStats().forEach { (k, v) -> put(k, v) } }
        }
    }

    private suspend fun sources(): List<Source> = buildList {
        GlobalKoin.get<MediaDownloadManager>().downloads.value.forEachIndexed { i, d ->
            add(Source("cache:$i", d.origin.originalTitle, d.origin, EpisodeMetadata(d.metadata.episodeName, null, d.metadata.episodeSort)))
        }
        val vm = DebugConsolePlayer.vm
        val page = vm?.let { DebugConsolePlayer.page(it) }
        if (page != null) {
            val ep = EpisodeMetadata(page.episodePresentation.title, null, EpisodeSort(page.episodePresentation.sort))
            DebugConsolePlayer.presentation(page).filteredCandidates.forEachIndexed { i, c ->
                add(Source("player:$i", c.original.originalTitle, c.original, ep))
            }
        }
    }

    fun knobs(request: DebugConsoleRequest): JsonObject {
        if (request.params["reset"] == "1") resetKnobs() else applyKnobs(request)
        return knobState()
    }

    private fun applyKnobs(request: DebugConsoleRequest) {
        request.int("max")?.let { DownloadTestKnobs.useMax(it.coerceIn(1, 96)) }
        request.int("threads")?.let { DownloadTestKnobs.useThreads(it.coerceIn(0, 32)) }
        if ("fixed" in request.params) DownloadTestKnobs.fixed = request.int("fixed")?.coerceIn(1, 96)
        if ("start" in request.params) DownloadTestKnobs.start = request.int("start")?.coerceIn(1, 96)
    }

    private fun resetKnobs() {
        DownloadTestKnobs.useMax(DownloadTestKnobs.DEFAULT_MAX)
        DownloadTestKnobs.useThreads(DownloadTestKnobs.DEFAULT_THREADS)
        DownloadTestKnobs.fixed = null
        DownloadTestKnobs.start = null
    }

    private fun knobState(): JsonObject = buildJsonObject {
        put("ok", true)
        put("max", DownloadTestKnobs.max)
        put("threads", DownloadTestKnobs.threads)
        put("fixed", DownloadTestKnobs.fixed)
        put("start", DownloadTestKnobs.start)
    }

    fun stop(): JsonObject {
        job?.cancel()
        return buildJsonObject { put("ok", true) }
    }

    suspend fun start(request: DebugConsoleRequest): JsonObject {
        if (job?.isActive == true) return failure("already running")
        val keys = request.params["files"].orEmpty().split(',').filter { it.isNotBlank() }
        val all = sources()
        val chosen = keys.map { key -> all.firstOrNull { it.key == key } ?: return failure("no file $key") }
        if (chosen.isEmpty()) return failure("give files")
        val count = (request.int("n") ?: chosen.size).coerceIn(1, 8)
        val seconds = (request.int("seconds") ?: 60).coerceIn(10, 900)
        applyKnobs(request)
        samples = emptyList()
        error = null
        phase = "resolving"
        conditions = buildJsonObject {
            put("files", count)
            put("max", DownloadTestKnobs.max)
            put("threads", DownloadTestKnobs.threads)
            put("fixed", DownloadTestKnobs.fixed)
            put("start", DownloadTestKnobs.start)
            put("seconds", seconds)
        }
        keepAwake(true)
        job = scope.launch {
            try {
                run(List(count) { chosen[it % chosen.size] }, seconds)
                phase = "done"
            } catch (e: Throwable) {
                phase = "stopped"
                error = e.toString().take(300)
                logger.warn(e) { "Cache bench stopped" }
            } finally {
                withContext(NonCancellable + Dispatchers.Main) { keepAwake(false) }
                resetKnobs()
            }
        }
        return status(0)
    }

    private suspend fun run(files: List<Source>, seconds: Int) = coroutineScope {
        val downloader = GlobalKoin.get<HttpDownloader>()
        downloader.getAllStates().filter { it.downloadId.value.startsWith(ID_PREFIX) }.forEach { downloader.remove(it.downloadId) }
        // 真的缓存先停着, 不然测出来的速度里混着它们; 测完接着下
        val paused = downloader.pauseAll()
        val resolver = GlobalKoin.get<MediaResolver>()
        val opened = SupervisorJob()
        val ids = files.indices.map { DownloadId("$ID_PREFIX$it") }
        val probes = listOf(
            LagProbe { withContext(Dispatchers.Main) {} },
            LagProbe { withContext(Dispatchers.IO_) {} },
            LagProbe { GlobalKoin.get<AniDatabase>().subjectCollection().countSelfCollected() },
        )
        val helpers = SupervisorJob()
        val helperScope = CoroutineScope(Dispatchers.Default + helpers)
        try {
            val links = files.distinctBy { it.key }.associate { source ->
                source.key to withTimeout(60.seconds) {
                    resolver.resolve(source.media, source.episode).open(CoroutineScope(Dispatchers.Default + opened)) as? UriMediaData
                        ?: error("${source.key} is not a direct link")
                }
            }
            conditions = JsonObject(
                conditions + buildJsonObject {
                    putJsonArray("hints") {
                        links.values.forEach {
                            add(it.headers[PlaybackRequestHints.PARALLEL_RANGE_HEADER] ?: it.headers[PlaybackRequestHints.PARALLEL_DOWNLOAD_HEADER]?.let { h -> "download $h" } ?: "none")
                        }
                    }
                },
            )
            probes.forEach { p -> helperScope.launch { p.run() } }
            phase = "baseline"
            DownloadTestKnobs.crawls.store(0)
            DownloadTestKnobs.failures.store(0)
            DownloadTestKnobs.segmentsDone.store(0)
            var lastBytes = DownloadTestKnobs.receivedBytes.load()
            var tick = -BASELINE_SECONDS
            var next = TimeSource.Monotonic.markNow() + 1.seconds
            while (tick < seconds) {
                if (tick == 0) {
                    phase = "downloading"
                    files.forEachIndexed { i, source ->
                        val link = links.getValue(source.key)
                        helperScope.launch { downloader.downloadWithId(ids[i], link.uri, DownloadOptions(headers = link.headers)) }
                    }
                }
                delay((-next.elapsedNow()).coerceAtLeast(Duration.ZERO))
                next += 1.seconds
                tick++
                val bytes = DownloadTestKnobs.receivedBytes.load()
                samples = samples + Sample(
                    tick, bytes - lastBytes, DownloadTestKnobs.active.load(), DownloadTestKnobs.segmentsDone.load(),
                    DownloadTestKnobs.crawls.load(), DownloadTestKnobs.failures.load(),
                    probes[0].take(), probes[1].take(), probes[2].take(), platformStats().values.joinToString("/"),
                )
                lastBytes = bytes
                if (tick > 5 && ids.all { id -> downloader.getState(id)?.status.let { it == DownloadStatus.COMPLETED || it == DownloadStatus.MERGING || it == DownloadStatus.FAILED } }) break
            }
        } finally {
            phase = "cleaning"
            withContext(NonCancellable) {
                helpers.cancelAndJoin()
                ids.forEach { id -> runCatching { downloader.cancel(id); downloader.remove(id) } }
                opened.cancel()
                paused.forEach { id -> runCatching { downloader.resume(id) } }
            }
            logger.info { "Cache bench ${conditions}: ${status(0)}" }
        }
    }

    /** @param tail 带上最近几秒的明细 (0 = 不带, -1 = 全部) */
    fun status(tail: Int): JsonObject {
        val list = samples
        return buildJsonObject {
            put("ok", true)
            put("phase", phase)
            error?.let { put("error", it) }
            put("conditions", conditions)
            val run = list.filter { it.second > 0 }
            val steady = run.filter { it.second > WARMUP_SECONDS }.ifEmpty { run }
            put("elapsed", run.lastOrNull()?.second ?: 0)
            if (steady.isNotEmpty()) {
                put("averageMiBps", mib(steady.sumOf { it.bytes }.toDouble() / steady.size))
                put("best10sMiBps", mib(run.windowed(10.coerceAtMost(run.size)).maxOf { w -> w.sumOf { it.bytes }.toDouble() / w.size }))
                put("last10sMiBps", mib(run.takeLast(10).let { w -> w.sumOf { it.bytes }.toDouble() / w.size }))
                put("zeroSeconds", run.count { it.second > 5 && it.bytes == 0L })
                put("activeAverage", steady.map { it.active }.average().roundToLong())
                put("segments", run.last().segments)
                put("crawls", run.last().crawls)
                put("failures", run.last().failures)
                put("deviceStart", list.first().stats)
                put("deviceEnd", list.last().stats)
            }
            for ((name, part) in listOf("baselineLagMs" to list.filter { it.second <= 0 }, "lagMs" to run)) {
                if (part.isEmpty()) continue
                putJsonObject(name) {
                    put("main", lag(part.map { it.mainMs }))
                    put("io", lag(part.map { it.ioMs }))
                    put("db", lag(part.map { it.dbMs }))
                }
            }
            val shown = if (tail < 0) list else list.takeLast(tail)
            if (shown.isNotEmpty()) putJsonArray("samples") {
                for (s in shown) addJsonArray {
                    add(s.second); add(mib(s.bytes.toDouble())); add(s.active); add(s.segments); add(s.crawls); add(s.failures)
                    add(s.mainMs); add(s.ioMs); add(s.dbMs); add(s.stats)
                }
            }
        }
    }

    /** 每秒里最久的一次: 中位 / 95 分位 / 最大. */
    private fun lag(values: List<Long>): String {
        val sorted = values.sorted()
        return "p50=${sorted[sorted.size / 2]} p95=${sorted[(sorted.size * 95 / 100).coerceAtMost(sorted.lastIndex)]} max=${sorted.last()}"
    }

    private fun mib(bytes: Double): Double = (bytes / (1024 * 1024) * 10).roundToLong() / 10.0

    private fun failure(message: String): JsonObject = buildJsonObject {
        put("ok", false)
        put("message", message)
    }

    /** 反复做一件小事, 记每次用多久; 正卡着的那次也算 (不然卡死时反而什么都看不到). */
    private class LagProbe(private val probe: suspend () -> Any?) {
        private val origin = TimeSource.Monotonic.markNow()
        private val longest = AtomicLong(0L)
        private val pendingSince = AtomicLong(-1L)

        private fun now() = origin.elapsedNow().inWholeMilliseconds

        suspend fun run() {
            while (true) {
                val begin = now()
                pendingSince.store(begin)
                probe()
                pendingSince.store(-1L)
                val took = now() - begin
                if (took > longest.load()) longest.store(took)
                delay(200)
            }
        }

        fun take(): Long {
            val finished = longest.exchange(0L)
            val since = pendingSince.load()
            return if (since >= 0) maxOf(finished, now() - since) else finished
        }
    }

    private const val ID_PREFIX = "bench-"
    private const val BASELINE_SECONDS = 5
    private const val WARMUP_SECONDS = 10
}
