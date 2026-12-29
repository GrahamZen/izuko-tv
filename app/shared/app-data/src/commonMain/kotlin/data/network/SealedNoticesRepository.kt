/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network

import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.him188.ani.app.data.persistent.JsonFileCache
import me.him188.ani.app.domain.foundation.GitHubFileSources
import me.him188.ani.app.domain.foundation.RemoteFetch
import me.him188.ani.app.domain.foundation.RemoteRefresh
import me.him188.ani.app.platform.currentAniBuildConfig
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * 加密的应用内通知: 本仓库 release `notices` 的附件 `notices.txt` (密文, 格式见 [SealedText], 用途 [SealedText.Purpose.NOTICES]),
 * 用编进包里的钥匙解开. 只给装了应用的人看, 改了附件不用发版 (`scripts/release-notice.py --sealed`).
 *
 * 明文一行一条 `给哪些版本=那句话` (见 [SealedNotices.select]); 应用只读这一种通知 (ui-tv 的 `TvWhatsNew`).
 * - 启动时先读存下的那份, 再取一次: 上次取到的时刻只记在这个进程里 ([fetchedAt]), 冷启动一定取 (同检查更新). 之后什么时候取见 [RemoteRefresh]:
 *   离上次取到超过 [REFRESH_INTERVAL] 就取 (每 [CHECK_INTERVAL] 看一眼, 回到前台也看) —— 发了通知, 开着的电视一小时左右就收到, 关了重进马上收到;
 * - 取 = 先问 GitHub 接口这个 release 的附件 (见 [SealedNoticesAsset]; 只读信息, 不算附件的下载, 同检查更新): 和存下的那份是同一个附件就不下.
 *   附件换过了、或接口问不了 (连不上、被限流、回应看不懂) 才下附件. 大陆常见接口能通、github.com 的下载不通, 下附件经 [GitHubDownloadMirrors]
 *   (原地址在前, 连不上时走镜像), 每个入口最多等 [SOURCE_TIMEOUT]; 取到能解开的就存下, 都取不到用存下的;
 * - 下附件带上存下的那份的 ETag 问它来自的那个入口 ([RemoteFetch.firstChanged]; 原地址和各镜像都转回 GitHub 的 ETag、认 If-None-Match):
 *   回 304 = 附件内容没变, 不下. 问不了接口的设备也只在通知真改了时才下整份;
 * - release 还没建 (接口或原地址 404)、或里面没有这个附件, 当没有通知. 包里没有钥匙 (没配的构建) 时一直没有.
 * - 问接口时 release 的说明文字跟着回来, 交给 [releaseNotes] (工单的门铃写在里面, 见 FeedbackBells).
 */
class SealedNoticesRepository(
    /** 存最近一次取到的密文. */
    file: SystemPath,
    private val mirrors: GitHubDownloadMirrors,
    /** 惰性取, 构造期不碰 HttpClientProvider (同 [SeriesGraphTableRepository]). */
    private val client: () -> ScopedHttpClient,
    scope: CoroutineScope,
    private val key: String = currentAniBuildConfig.appConfigKey,
    private val repository: String = currentAniBuildConfig.projectRepository,
) {
    private val logger = logger<SealedNoticesRepository>()
    private val cache = JsonFileCache(file, SavedSealedNotices.serializer())

    /** 这个进程里上次取到的时刻; 冷启动时没有 (一启动就取). 存下的那份只在取不到时用 */
    @Volatile
    private var fetchedAt: Long? = null

    /** 存下的那份是哪一个附件 (见 [SealedNoticesAsset.Published.version]); 没有存下的、存下的解不开、或下的时候附件刚换 (见 [SealedNoticesAsset.remember]) 为 null. */
    @Volatile
    private var savedAsset: String? = null

    /** 存下的那份从哪个入口下的、那个入口给的 ETag; 下附件时带上问 (见 [SealedNoticesAsset.download]). 没有存下的为 null. */
    @Volatile
    private var savedRevision: RemoteFetch.Revision? = null

    /** 解开的明文; 还没读到存下的、也还没取到时为 null; 没有通知是空串. */
    private val plain = MutableStateFlow<String?>(null)

    private val notes = MutableSharedFlow<String>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** 这个 release 的说明文字, 每问到一次接口给一份 (没变也给; release 还没建是空串). 问不了接口时不给. */
    val releaseNotes: Flow<String> get() = notes
    private val refresh = CompletableDeferred<RemoteRefresh?>()

    init {
        if (key.isEmpty()) {
            plain.value = ""
            refresh.complete(null)
        } else {
            scope.launch {
                // 先读存下的, 再开始取: 反过来的话新取到的可能被后读的旧的盖掉
                cache.read()?.let { saved ->
                    open(saved.token)?.let {
                        plain.value = it
                        savedAsset = saved.asset
                        savedRevision = RemoteFetch.Revision(saved.source, saved.etag)
                    }
                }
                refresh.complete(
                    RemoteRefresh(
                        name = ASSET,
                        scope = scope,
                        staleAfter = REFRESH_INTERVAL,
                        checkEvery = CHECK_INTERVAL,
                        foregroundAfter = REFRESH_INTERVAL,
                        lastFetchedAt = { fetchedAt },
                        fetch = { fetch() },
                    ),
                )
            }
        }
    }

    /** 离上次取超过 [age] 就现在取一份 (没到什么都不做). */
    suspend fun refreshIfOlderThan(age: Duration) {
        refresh.await()?.refreshIfOlderThan(age)
    }

    /** 现在就取一份 (通知中心的「刷新」); 取到了 (或这个构建没有钥匙、不用取) 为 true. */
    suspend fun refreshNow(): Boolean = refresh.await()?.refreshNow() ?: true

    /** 给版本 [version] 的通知, 每句一行 (「标题：说明」); 有了就给, 之后取到新的再给. */
    fun noticesFor(version: String): Flow<List<String>> =
        plain.filterNotNull().map { SealedNotices.select(it, version) }.distinctUntilChanged()

    /** 冷启动用: 等建出来后的第一次检查做完 (取了或不用取), 最多 [wait], 再给现在的那份. */
    suspend fun currentFor(version: String, wait: Duration): List<String> {
        withTimeoutOrNull(wait) { refresh.await()?.awaitFirstCheck() }
        return SealedNotices.select(plain.value.orEmpty(), version)
    }

    private fun open(token: String): String? = if (token.isEmpty()) "" else SealedText.open(token, key, SealedText.Purpose.NOTICES)

    /** 取一份: 先问附件换没换, 换了 (或问不了) 才带 ETag 下; 存下并交出去. 取到了 (含没换、没有通知) 为 true. */
    private suspend fun fetch(): Boolean {
        val asset = asset()
        when (SealedNoticesAsset.step(asset, savedAsset)) {
            SealedNoticesAsset.Step.Keep -> {
                fetchedAt = currentTimeMillis()
                logger.info { "sealed notices: unchanged ($savedAsset), not downloaded" }
                return true
            }

            SealedNoticesAsset.Step.Clear -> {
                save("", asset = null, revision = null)
                logger.info { "sealed notices: no release yet" }
                return true
            }

            SealedNoticesAsset.Step.Download -> {}
        }
        val url = GitHubFileSources.releaseAsset(repository, TAG, ASSET)
        val fetched = SealedNoticesAsset.download(url, mirrors.sourcesOf(url), client, savedRevision, SOURCE_TIMEOUT) { open(it) != null }
            ?: return false
        when (fetched) {
            // 附件刚换时下载地址可能还指着旧的 (见 [SealedNoticesAsset.RESOLVE_LAG]), 不记新附件: 下次照样带 ETag 问
            is RemoteFetch.Conditional.NotModified -> {
                fetchedAt = currentTimeMillis()
                logger.info { "sealed notices: not modified at ${fetched.source} (${asset ?: "release info unavailable"}), not downloaded" }
            }

            is RemoteFetch.Conditional.Changed -> {
                save(
                    fetched.value,
                    SealedNoticesAsset.remember(asset, currentTimeMillis()),
                    RemoteFetch.Revision(fetched.source, fetched.etag),
                )
                logger.info {
                    if (fetched.value.isEmpty()) "sealed notices: no release yet"
                    else "sealed notices updated from ${fetched.source} (${asset ?: "release info unavailable"})"
                }
            }
        }
        return true
    }

    /** 接口说的这个附件 (说明文字交给 [releaseNotes]); 问不了 (连不上、被限流、回应看不懂) 为 null. */
    private suspend fun asset(): SealedNoticesAsset? {
        val url = GitHubFileSources.releaseInfo(repository, TAG)
        val (asset, releaseNotes) = RemoteFetch.first("$ASSET release info", listOf(url), client, SOURCE_TIMEOUT) { _, status, body ->
            when {
                status.isSuccess() -> SealedNoticesAsset.parse(body, ASSET) to SealedNoticesAsset.notes(body)
                status == HttpStatusCode.NotFound -> SealedNoticesAsset.NotPublished to ""
                else -> null
            }
        }?.value ?: return null
        notes.emit(releaseNotes)
        return asset
    }

    private suspend fun save(token: String, asset: String?, revision: RemoteFetch.Revision?) {
        val now = currentTimeMillis()
        cache.write(SavedSealedNotices(token, now, asset, revision?.source, revision?.etag))
        savedAsset = asset
        savedRevision = revision
        fetchedAt = now
        plain.value = open(token)
    }

    private companion object {
        const val TAG = "notices"
        const val ASSET = "notices.txt"
        val REFRESH_INTERVAL = 1.hours

        /** 多久看一眼过没过期: 只读本地存的那份的时间, 不发请求. */
        val CHECK_INTERVAL = 10.minutes
        val SOURCE_TIMEOUT = 8.seconds
    }
}

@Serializable
private class SavedSealedNotices(
    val token: String,
    val fetchedAt: Long,
    /** 是哪一个附件 (见 [SealedNoticesRepository.savedAsset]); 没有记下时为 null, 下次照样下. */
    val asset: String? = null,
    /** 从哪个入口下的; 没有通知 (release 还没建) 时为 null. */
    val source: String? = null,
    /** [source] 给的 ETag; 没有时下次要整份. */
    val etag: String? = null,
)

/** GitHub 接口说的 release `notices` 里那个附件 (只读信息, 不下附件). */
internal sealed interface SealedNoticesAsset {
    /** release 还没建, 或里面没有这个附件: 没有通知 */
    data object NotPublished : SealedNoticesAsset

    /** 有这个附件. [version] = 附件编号与上传时刻, 重新上传就变; [uploadedAt] 上传时刻 (毫秒). */
    data class Published(val version: String, val uploadedAt: Long) : SealedNoticesAsset

    /** 取的时候做什么, 见 [step]. */
    enum class Step { Keep, Download, Clear }

    companion object {
        /**
         * 附件刚换的这一阵不记它是哪一个附件: 上传后 GitHub 的下载地址要几十秒才指向新附件 (实测 25~50 秒), 这时下到的可能还是旧的,
         * 记下了就会一直当成「没换」.
         */
        val RESOLVE_LAG = 2.minutes

        private val json = Json { ignoreUnknownKeys = true }

        /** 接口回应 (release 的信息) 里的说明文字; 没写为空串. */
        fun notes(body: String): String = json.decodeFromString(ReleaseInfo.serializer(), body).body.orEmpty()

        /** 接口回应 (release 的信息) 里叫 [name] 的附件; 解析不了抛出 (当问不了). */
        fun parse(body: String, name: String): SealedNoticesAsset {
            val asset = json.decodeFromString(ReleaseInfo.serializer(), body).assets.firstOrNull { it.name == name } ?: return NotPublished
            return Published("${asset.id}@${asset.updatedAt}", Instant.parse(asset.updatedAt).toEpochMilliseconds())
        }

        /** 接口说的 [asset] (问不了为 null) 对比存下的那份是哪个附件 [saved]: 一样就不下, 没有通知就清掉, 别的 (换了、问不了) 都下. */
        fun step(asset: SealedNoticesAsset?, saved: String?): Step = when (asset) {
            NotPublished -> Step.Clear
            is Published -> if (saved != null && asset.version == saved) Step.Keep else Step.Download
            null -> Step.Download
        }

        /** 下完以后记下是哪个附件: 附件刚换 ([RESOLVE_LAG] 内) 或问不了接口时不记, 下次照样下. */
        fun remember(asset: SealedNoticesAsset?, nowMillis: Long): String? =
            (asset as? Published)?.takeIf { nowMillis - it.uploadedAt >= RESOLVE_LAG.inWholeMilliseconds }?.version

        /**
         * 从 [sources] (原地址 [url] 在前) 下附件, 对 [previous] 来自的入口带上它的 ETag: 304 = 和存下的那份一样.
         * 正文去掉首尾空白, [opens] 不认 (解不开) 的试下一个入口. 只信原地址的 404 (= 还没有通知, 空串): 镜像出错时也可能回 404.
         */
        suspend fun download(
            url: String,
            sources: List<String>,
            client: () -> ScopedHttpClient,
            previous: RemoteFetch.Revision?,
            timeout: Duration,
            opens: (token: String) -> Boolean,
        ): RemoteFetch.Conditional<String>? = RemoteFetch.firstChanged(
            url.substringAfterLast('/'),
            sources,
            client,
            previous,
            timeout,
            unsuccessful = { source, status -> "".takeIf { status == HttpStatusCode.NotFound && source == url } },
        ) { _, bytes ->
            bytes.decodeToString().trim().also { if (!opens(it)) RemoteFetch.reject("cannot open") }
        }
    }
}

@Serializable
private class ReleaseInfo(val assets: List<ReleaseAssetInfo> = emptyList(), val body: String? = null)

@Serializable
private class ReleaseAssetInfo(
    val id: Long,
    val name: String,
    @SerialName("updated_at") val updatedAt: String,
)

internal object SealedNotices {
    /**
     * 明文里给 [version] 的几句, 照原文顺序. 每行 `给哪些版本=那句话`:
     * `*` 给所有版本; `1.0.9` 只给这一版; 以 `*` 结尾的是前缀, 如 `1.0.9*` 给 1.0.9 和它的各个测试版 (1.0.9-alpha01…).
     */
    fun select(plain: String, version: String): List<String> = SealedText.lines(plain)
        .filter { (target, text) -> text.isNotEmpty() && matches(target, version) }
        .map { it.second }
        .distinct()

    private fun matches(target: String, version: String): Boolean = when {
        target == "*" -> true
        target.endsWith("*") -> version.startsWith(target.dropLast(1))
        else -> target == version
    }
}
