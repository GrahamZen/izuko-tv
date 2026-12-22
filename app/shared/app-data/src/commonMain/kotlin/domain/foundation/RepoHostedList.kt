/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.him188.ani.app.data.models.preference.RepoHostedListCache
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.app.platform.currentAniBuildConfig
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.hours

/**
 * 在仓库里维护的一份清单 (Bangumi 镜像、TMDB 图片入口…). 清单放在一份远程文件 ([RepoHostedListFile]) 里: 本项目的各份清单合在清单分支的
 * [RepoHostedListFile.ENDPOINTS_FILE_NAME] 里, 一份清单一节; 别的仓库的清单 (如对应表仓库的反馈入口) 单独一份文件.
 *
 * 这类地址会死、会搬家, 写死在包里就只能跟着发版; 放在仓库里, 改了 json, 已经装上的包隔天就用上.
 *
 * - 什么时候取、从哪些入口取由文件管 ([RepoHostedListFile]), 取到后每份清单从里面拿自己那一节;
 * - 拿到的每一条都过 [Spec.normalize], 认不出的丢掉 —— 清单是远程内容, 里面写着什么不由我们决定;
 * - 文件取不到、或里面没有这一节 (一条都认不出也算没有) 就用上次存下的, 从没拿到过用包里内置的 [Spec.bundled].
 *
 * 一节的内容是 `{"<Spec.field>": ["条目", ...]}`.
 */
open class RepoHostedList(
    private val spec: Spec,
    private val cache: Settings<RepoHostedListCache>,
    private val file: RepoHostedListFile,
) {
    class Spec(
        /** 清单名: 合在一份文件里时是它那一节的键; 网络体检报告里也用它. */
        val name: String,
        /** 这一节里放清单的字段. */
        val field: String,
        /** 从没拿到过时用的, 按优先级排. */
        val bundled: List<String>,
        /** 远程来的每一条都过它; 返回 `null` = 认不出, 丢掉. */
        val normalize: (String) -> String?,
    )

    private val logger = logger<RepoHostedList>()

    /** 清单, 按优先级排. 拿到过就用拿到的, 否则用内置那份. */
    val entries: Flow<List<String>> = cache.flow
        .map { cached -> cached.entries.ifEmpty { spec.bundled } }
        .distinctUntilChanged()

    /** 清单名 ([Spec.name]). */
    val name: String get() = spec.name

    /** 文件的作用域 (子类把 [entries] 转成 StateFlow 时用). */
    protected val scope: CoroutineScope get() = file.scope

    /** 这个进程里最近一次从文件里拿到这一节的时刻 (网络体检判断这次拿到没有). */
    @Volatile
    private var acceptedAt: Long? = null

    init {
        registry.update { it + this }
        file.register(this)
    }

    /** 过期了 (或从没拿到过) 才取; 等着清单的地方 (清单还空着时) 用它: 先等文件建出来后的第一次检查, 还是空的再取一次. */
    internal suspend fun refreshIfStale() = file.refreshIfStale()

    /** 不管多久前取过, 现在就取一次文件 (网络体检用: 出了问题的人马上用上仓库里最新的清单). 取到了且里面有这一节返回 `true`. */
    suspend fun refreshNow(): Boolean {
        val before = acceptedAt
        return file.refreshNow() && acceptedAt != before
    }

    /** 现在用的是哪份: 条目数、是不是包里内置的、多久前拿到的、这个进程里最近一次拿到的时刻 (网络体检报告用). */
    suspend fun state(): State {
        val cached = cache.flow.first()
        return State(
            name = spec.name,
            entries = cached.entries.ifEmpty { spec.bundled }.size,
            bundled = cached.entries.isEmpty(),
            updatedAgoMillis = cached.updatedAt.takeIf { cached.entries.isNotEmpty() }?.let { currentTimeMillis() - it },
            acceptedAt = acceptedAt,
        )
    }

    class State(val name: String, val entries: Int, val bundled: Boolean, val updatedAgoMillis: Long?, val acceptedAt: Long?)

    /** 存下的那份是什么时候拿到的; 没有存下的 (从没拿到过) 为 `null`. 文件按它判断过没过期. */
    internal suspend fun updatedAt(): Long? = cache.flow.first().takeIf { it.entries.isNotEmpty() }?.updatedAt

    /** 从 [section] 取出条目并归一化; 不是这份清单 (格式不对、一条都认不出) 返回 `null`. */
    internal fun parse(section: JsonObject?): List<String>? {
        val array = section?.get(spec.field) as? JsonArray ?: return null
        return array
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content }
            .mapNotNull(spec.normalize)
            .distinct()
            .takeIf { it.isNotEmpty() }
    }

    /** 文件取到了: 存下 [section] 里的条目. 里面没有这份清单就留着原来的, 返回 `false`. */
    internal suspend fun accept(section: JsonObject?, source: String): Boolean {
        val fetched = parse(section)
        if (fetched == null) {
            logger.info { "${spec.name}: not in ${file.fileName} from $source, keeping ${cache.flow.first().entries.ifEmpty { spec.bundled }}" }
            return false
        }
        val now = currentTimeMillis()
        cache.set(RepoHostedListCache(entries = fetched, updatedAt = now))
        acceptedAt = now
        logger.info { "${spec.name} updated from $source: $fetched" }
        return true
    }

    companion object {
        private val registry = MutableStateFlow<List<RepoHostedList>>(emptyList())

        /** 这个进程里建过的清单 (网络体检报告列出它们). */
        val created: List<RepoHostedList> get() = registry.value
    }
}

/**
 * 放清单的一份远程文件: 取它、定时检查 ([RemoteRefresh]), 取到后把各份清单 ([RepoHostedList]) 的那一节交给它们各自存下.
 *
 * 两种排法:
 * - [sectioned]: 一份文件放好几份清单, 一份一节 —— `{"<清单名>": {"<字段>": ["条目", …]}, …}`. 本项目的清单都合在清单分支的
 *   [ENDPOINTS_FILE_NAME] 里 ([endpoints]): 一次请求取完, 改一处就行;
 * - 不分节: 整份文件就是一份清单 (`{"<字段>": [...]}`), 给放在别的仓库、由那边自己写的清单用 (如对应表仓库的反馈入口).
 *
 * 什么时候取: 每 [CHECK_INTERVAL] 看一眼, 文件里的清单有一份存下的超过 [REFRESH_INTERVAL] (或有一份从没拿到过) 就取; 网络体检时不管多久都取.
 * 入口按 [GitHubFileSources] 的顺序试 ([RemoteFetch]); 拿到的不是这份文件 (错误页、格式不对、没有一份清单认得出) 就试下一个.
 * 这个进程里取到的那份留在内存里, 之后才建出来的清单 (各份清单是用到时才建的) 一登记就拿到自己那一节.
 */
class RepoHostedListFile(
    /** 文件名 (在仓库根目录). */
    val fileName: String,
    private val sectioned: Boolean,
    /**
     * **惰性取, 不能在构造期就要**: 清单会被装在 HttpClient 上的特性用到 (镜像改写、入口回落), 那些特性要在
     * `HttpClientProvider` 建好之前就位 —— 构造期取 client 会在 Koin 里绕成环, 真机上是启动即 StackOverflowError.
     * 只在取文件时用, 那时依赖图早就建完了.
     */
    private val client: () -> ScopedHttpClient,
    val scope: CoroutineScope,
    private val repository: () -> String = { currentAniBuildConfig.projectRepository },
    /** 文件在哪个分支; 别的仓库的放在 main. */
    private val branch: String = GitHubFileSources.LISTS_BRANCH,
) {
    private val logger = logger<RepoHostedListFile>()

    private val lists = MutableStateFlow<List<RepoHostedList>>(emptyList())

    /** 这个进程里最近一次取到的文件与它来自的入口. */
    @Volatile
    private var latest: RemoteFetch.Fetched<JsonObject>? = null

    private val refresh = RemoteRefresh(
        name = fileName,
        scope = scope,
        staleAfter = REFRESH_INTERVAL,
        checkEvery = CHECK_INTERVAL,
        lastFetchedAt = ::oldestUpdate,
        fetch = ::fetch,
    )

    /** 清单建出来时登记; 这个进程里已经取到过文件就马上交给它. */
    internal fun register(list: RepoHostedList) {
        lists.update { it + list }
        latest?.let { fetched -> scope.launch { list.accept(sectionOf(fetched.value, list), fetched.source) } }
    }

    /** 过期了 (或有清单从没拿到过) 才取: 先等建出来后的第一次检查, 还过期再取一次. */
    internal suspend fun refreshIfStale() {
        refresh.awaitFirstCheck()
        refresh.refreshIfStale()
    }

    /** 不管多久前取过, 现在就取一次. 取到了返回 `true`. */
    internal suspend fun refreshNow(): Boolean = refresh.refreshNow()

    /** 文件里各份清单存下的那份中最旧的拿到时刻; 有一份从没拿到过 (或还没有清单登记) 为 `null`, 即马上取. */
    private suspend fun oldestUpdate(): Long? {
        val times = lists.value.map { it.updatedAt() }
        if (times.isEmpty() || times.any { it == null }) return null
        return times.minOf { it ?: 0L }
    }

    private suspend fun fetch(): Boolean {
        val fetched = RemoteFetch.firstSuccessful(fileName, GitHubFileSources.urls(repository(), fileName, branch), client) { text ->
            val root = try {
                Json.parseToJsonElement(text) as? JsonObject
            } catch (_: Exception) {
                null
            }
            // 还没有清单登记时认不出内容, 是 json 对象就收下
            root?.takeIf { lists.value.isEmpty() || lists.value.any { list -> list.parse(sectionOf(it, list)) != null } }
        }
        if (fetched == null) {
            logger.info { "$fileName: keeping what is stored" }
            return false
        }
        latest = fetched
        lists.value.forEach { it.accept(sectionOf(fetched.value, it), fetched.source) }
        return true
    }

    private fun sectionOf(root: JsonObject, list: RepoHostedList): JsonObject? =
        if (sectioned) root[list.name] as? JsonObject else root

    companion object {
        /** 本项目各份清单合在一起的那份文件, 在清单分支 [GitHubFileSources.LISTS_BRANCH] 的根目录. */
        const val ENDPOINTS_FILE_NAME = "endpoints.json"

        /** 本项目的清单文件 (清单分支的 [ENDPOINTS_FILE_NAME]). 应用里只建一份. */
        fun endpoints(client: () -> ScopedHttpClient, scope: CoroutineScope, repository: () -> String = { currentAniBuildConfig.projectRepository }) =
            RepoHostedListFile(ENDPOINTS_FILE_NAME, sectioned = true, client = client, scope = scope, repository = repository)

        /** 多久取一次. 这些地址死得快, 但也没必要每次启动都取. */
        private val REFRESH_INTERVAL = 24.hours

        /** 隔多久看一眼过期没有 (只读本地存下的时间, 过期了才去取). */
        private val CHECK_INTERVAL = 1.hours
    }
}

/**
 * GitHub 上的文件从哪些入口取, 应用里只有这一份 (检查更新、本版说明、清单、数据表都按它).
 *
 * 仓库文件 ([urls]): jsDelivr 在前 —— 在中国大陆连得上, `raw.githubusercontent.com` 常常连不上, 放最后兜底.
 * jsDelivr 的三个节点 ([JSDELIVR_HOSTS]): 大陆真机上 testingcf 与 gcore 一样快, cdn 时好时坏 (国内有时 301 到 raw, 白等 20 秒), 放最后;
 * 推送后主动刷新缓存 (purge) 只有 cdn 认, testingcf 与 gcore 的边缘缓存最长 12 小时才过期 —— 要马上生效的不放仓库文件, 放 release 附件.
 * release 附件 ([releaseAsset]) 没有 jsDelivr 入口, 走原地址与下载镜像 (`GitHubDownloadMirrors.sourcesOf`).
 */
object GitHubFileSources {
    val JSDELIVR_HOSTS = listOf("testingcf.jsdelivr.net", "gcore.jsdelivr.net", "cdn.jsdelivr.net")

    /** 本项目仓库里放清单类文件的分支 (只有清单、加密配置这些, 与代码的 main 分开: 改清单只推它). */
    const val LISTS_BRANCH = "lists"

    fun urls(repository: String, path: String, branch: String = "main"): List<String> =
        JSDELIVR_HOSTS.map { "https://$it/gh/$repository@$branch/$path" } +
            "https://raw.githubusercontent.com/$repository/$branch/$path"

    /** release [tag] 的信息 (附件列表、各附件的编号与上传时刻) 的接口地址. 只读信息不算附件的下载. */
    fun releaseInfo(repository: String, tag: String): String =
        "https://api.github.com/repos/$repository/releases/tags/$tag"

    /** release [tag] 的附件 [name] 的原地址 (镜像地址由 `GitHubDownloadMirrors.sourcesOf` 接在后面). */
    fun releaseAsset(repository: String, tag: String, name: String): String =
        "https://github.com/$repository/releases/download/$tag/$name"
}
