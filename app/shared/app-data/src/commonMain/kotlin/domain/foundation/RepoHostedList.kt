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
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.concurrent.Volatile

/**
 * 在仓库里维护的一份清单 (Bangumi 镜像、TMDB 图片入口…). 清单放在一份远程文件 ([RepoHostedListFile]) 里: 本项目的各份清单合在清单分支的
 * [RepoHostedListFile.ENDPOINTS_FILE_NAME] 里, 一份清单一节; 别的仓库的清单 (如对应表仓库的反馈入口) 单独一份文件.
 *
 * 这类地址会死、会搬家, 写死在包里就只能跟着发版; 放在仓库里, 改了 json, 已经装上、开着的包一小时左右就用上.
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

    init {
        registry.update { it + this }
        file.register(this)
    }

    /** 等着清单的地方 (清单还空着时) 用它: 先等文件建出来后的第一次检查, 还没有这份清单就当场再取一次. */
    internal suspend fun refreshIfStale() = file.refreshIfStale()

    /** 不管多久前问过, 现在就问一次文件 (网络体检用: 出了问题的人马上用上仓库里最新的清单). 确认是最新的且里面有这一节返回 `true`. */
    suspend fun refreshNow(): Boolean = file.refreshNow() && state().confirmedAt != null

    /** 现在用的是哪份: 条目数、是不是包里内置的、多久前拿到的、这个进程里最近一次确认它是最新的时刻 (网络体检报告用). */
    suspend fun state(): State {
        val cached = cache.flow.first()
        return State(
            name = spec.name,
            entries = cached.entries.ifEmpty { spec.bundled }.size,
            bundled = cached.entries.isEmpty(),
            updatedAgoMillis = cached.updatedAt.takeIf { cached.entries.isNotEmpty() }?.let { currentTimeMillis() - it },
            confirmedAt = file.confirmed?.takeIf { cached.entries.isNotEmpty() && cached.stamp?.sameContentAs(it.stamp) == true }?.at,
        )
    }

    class State(val name: String, val entries: Int, val bundled: Boolean, val updatedAgoMillis: Long?, val confirmedAt: Long?)

    /** 存下的那份来自文件的哪一版; 没有存下的 (从没拿到过)、不知道是哪一版的为 `null`. */
    internal suspend fun storedStamp(): RepoFileStamp? = cache.flow.first().takeIf { it.entries.isNotEmpty() }?.stamp

    /** 从 [section] 取出条目并归一化; 不是这份清单 (格式不对、一条都认不出) 返回 `null`. */
    internal fun parse(section: JsonObject?): List<String>? {
        val array = section?.get(spec.field) as? JsonArray ?: return null
        return array
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content }
            .mapNotNull(spec.normalize)
            .distinct()
            .takeIf { it.isNotEmpty() }
    }

    /** 文件取到了 ([stamp] 那一版): 存下 [section] 里的条目. 里面没有这份清单就留着原来的. */
    internal suspend fun accept(section: JsonObject?, stamp: RepoFileStamp) {
        val fetched = parse(section)
        if (fetched == null) {
            logger.info { "${spec.name}: not in ${file.fileName}, keeping ${cache.flow.first().entries.ifEmpty { spec.bundled }}" }
            return
        }
        cache.set(RepoHostedListCache(entries = fetched, updatedAt = currentTimeMillis(), stamp = stamp))
        logger.info { "${spec.name} updated: $fetched" }
    }

    /** 文件没变: 存下的来自这一版的, 记录换成 [stamp]. */
    internal suspend fun confirm(stamp: RepoFileStamp) {
        val cached = cache.flow.first()
        if (cached.stamp?.sameContentAs(stamp) == true && cached.stamp != stamp) cache.set(cached.copy(stamp = stamp))
    }

    companion object {
        private val registry = MutableStateFlow<List<RepoHostedList>>(emptyList())

        /** 这个进程里建过的清单 (网络体检报告列出它们). */
        val created: List<RepoHostedList> get() = registry.value
    }
}

/**
 * 放清单的一份远程文件: 问它变了没有、变了就取 ([RepoFileSync]), 取到后把各份清单 ([RepoHostedList]) 的那一节交给它们各自存下.
 *
 * 两种排法:
 * - [sectioned]: 一份文件放好几份清单, 一份一节 —— `{"<清单名>": {"<字段>": ["条目", …]}, …}`. 本项目的清单都合在清单分支的
 *   [ENDPOINTS_FILE_NAME] 里 ([endpoints]): 一次请求取完, 改一处就行;
 * - 不分节: 整份文件就是一份清单 (`{"<字段>": [...]}`), 给放在别的仓库、由那边自己写的清单用 (如对应表仓库的反馈入口).
 *
 * 各份清单是用到时才建的, 建出来时登记; 登记的清单里有一份没存下 (或存下的不是同一版), 文件没变也下一次.
 * 这个进程里取到的那份留在内存里, 之后才建出来的清单一登记就拿到自己那一节. 还没有清单登记时不问.
 * 拿到的不是这份文件 (错误页、格式不对、没有一份清单认得出) 就试下一个入口.
 */
class RepoHostedListFile(
    /** 文件名 (在仓库根目录). */
    val fileName: String,
    private val sectioned: Boolean,
    updates: RepoFileUpdates,
    val scope: CoroutineScope,
    repository: () -> String = { currentAniBuildConfig.projectRepository },
    /** 文件在哪个分支; 别的仓库的放在 main. */
    branch: String = GitHubFileSources.LISTS_BRANCH,
) {
    private class Held(val root: JsonObject, val stamp: RepoFileStamp)

    private val lists = MutableStateFlow<List<RepoHostedList>>(emptyList())

    /** 这个进程里最近一次取到的文件; 已经交给登记着的每一份清单 (里面没有那一节的也看过了). */
    @Volatile
    private var latest: Held? = null

    private val sync = RepoFileSync<JsonObject>(
        name = fileName,
        file = { RepoFile(repository(), fileName, branch, viaMirrors = false) },
        updates = updates,
        scope = scope,
        enabled = { lists.value.isNotEmpty() },
        held = ::heldStamp,
        accept = { candidate ->
            val root = try {
                Json.parseToJsonElement(candidate.bytes.decodeToString()) as? JsonObject
            } catch (_: Exception) {
                null
            }
            root?.takeIf { lists.value.any { list -> list.parse(sectionOf(it, list)) != null } } ?: RemoteFetch.reject("holds none of the lists")
        },
        store = { root, stamp ->
            if (root != null) {
                latest = Held(root, stamp)
                lists.value.forEach { it.accept(sectionOf(root, it), stamp) }
            } else {
                latest = latest?.let { Held(it.root, stamp) }
                lists.value.forEach { it.confirm(stamp) }
            }
        },
    )

    /** 这个进程里最近一次确认是最新的那一版. */
    internal val confirmed: RepoFileSync.Confirmed? get() = sync.confirmed

    /** 清单建出来时登记: 这个进程里已经取到过文件就马上交给它, 没有就看要不要取. */
    internal fun register(list: RepoHostedList) {
        lists.update { it + list }
        scope.launch {
            val held = latest
            if (held != null) list.accept(sectionOf(held.root, list), held.stamp) else sync.refreshIfStale()
        }
    }

    /** 到了时候才问; 有清单从没拿到过就当场取, 不管刚才成没成. 先等建出来后的第一次检查. */
    internal suspend fun refreshIfStale() {
        sync.awaitFirstCheck()
        if (heldStamp() == null) sync.refreshNow() else sync.refreshIfStale()
    }

    /** 不管多久前问过, 现在就问一次. 确认是最新的 (没变、或取到新的) 返回 `true`. */
    internal suspend fun refreshNow(): Boolean = sync.refreshNow()

    /** 登记着的清单存下的都来自文件的哪一版; 有一份没存下、或不是同一版为 `null`. */
    private suspend fun heldStamp(): RepoFileStamp? {
        latest?.let { return it.stamp }
        val stamps = lists.value.map { it.storedStamp() ?: return null }
        return stamps.firstOrNull()?.takeIf { first -> stamps.all { it.sameContentAs(first) } }
    }

    private fun sectionOf(root: JsonObject, list: RepoHostedList): JsonObject? =
        if (sectioned) root[list.name] as? JsonObject else root

    companion object {
        /** 本项目各份清单合在一起的那份文件, 在清单分支 [GitHubFileSources.LISTS_BRANCH] 的根目录. */
        const val ENDPOINTS_FILE_NAME = "endpoints.json"

        /** 本项目的清单文件 (清单分支的 [ENDPOINTS_FILE_NAME]). 应用里只建一份. */
        fun endpoints(updates: RepoFileUpdates, scope: CoroutineScope, repository: () -> String = { currentAniBuildConfig.projectRepository }) =
            RepoHostedListFile(ENDPOINTS_FILE_NAME, sectioned = true, updates = updates, scope = scope, repository = repository)
    }
}

/**
 * GitHub 上的文件从哪些入口取, 应用里只有这一份 (检查更新、本版说明、清单、数据表都按它).
 *
 * 仓库文件 ([urls]): jsDelivr 在前 —— 在中国大陆连得上, `raw.githubusercontent.com` 常常连不上, 放最后兜底.
 * jsDelivr 的三个节点 ([JSDELIVR_HOSTS]): 大陆真机上 testingcf 与 gcore 一样快, cdn 时好时坏 (国内有时 301 到 raw, 白等 20 秒), 放最后;
 * 推送后主动刷新缓存 (purge) 只有 cdn 认, testingcf 与 gcore 上分支地址的边缘缓存最长 12 小时才过期; 按提交号的地址 ([urls] 的分支传提交号) 不受影响,
 * 先问版本号的文件 ([RepoFileSync]) 都这么下.
 * release 附件 ([releaseAsset]) 没有 jsDelivr 入口, 走原地址与下载镜像 (`GitHubDownloadMirrors.sourcesOf`).
 */
object GitHubFileSources {
    val JSDELIVR_HOSTS = listOf("testingcf.jsdelivr.net", "gcore.jsdelivr.net", "cdn.jsdelivr.net")

    /** 本项目仓库里放清单类文件的分支 (只有清单、加密配置这些, 与代码的 main 分开: 改清单只推它). */
    const val LISTS_BRANCH = "lists"

    fun urls(repository: String, path: String, branch: String = "main"): List<String> =
        JSDELIVR_HOSTS.map { "https://$it/gh/$repository@$branch/$path" } +
            "https://raw.githubusercontent.com/$repository/$branch/$path"

    /** 一次问几个仓库最后推送时间的接口地址. `fork:true` 不能少: 不带它, 搜索结果里没有 fork 出来的仓库 (本项目就是). */
    fun repositoryPushes(repositories: List<String>): String =
        "https://api.github.com/search/repositories?q=" + repositories.joinToString("+") { "repo:$it" } + "+fork:true"

    /** [repository] 的 [branch] 分支上 [path] 最后一次改动的提交的接口地址. */
    fun lastCommit(repository: String, path: String, branch: String): String =
        "https://api.github.com/repos/$repository/commits?sha=$branch&path=$path&per_page=1"

    /** release [tag] 的信息 (附件列表、各附件的编号与上传时刻) 的接口地址. 只读信息不算附件的下载. */
    fun releaseInfo(repository: String, tag: String): String =
        "https://api.github.com/repos/$repository/releases/tags/$tag"

    /** release [tag] 的附件 [name] 的原地址 (镜像地址由 `GitHubDownloadMirrors.sourcesOf` 接在后面). */
    fun releaseAsset(repository: String, tag: String, name: String): String =
        "https://github.com/$repository/releases/download/$tag/$name"
}
