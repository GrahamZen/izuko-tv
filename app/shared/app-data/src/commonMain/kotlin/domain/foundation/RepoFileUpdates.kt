/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import me.him188.ani.app.data.network.SEQUEL_SEASONS_REPOSITORY
import me.him188.ani.app.data.network.TMDB_SUBJECT_MAP_REPOSITORY
import me.him188.ani.app.data.network.schedule.BANGUMI_DATA_REPOSITORY
import me.him188.ani.app.platform.currentAniBuildConfig
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/*
 * 仓库里的文件 (数据表、推荐目录、地址清单、加密配置) 先问版本号, 变了才下, 见 docs/contributing/code/remote-files.md:
 * - [RepoFileUpdates]: 问 GitHub 接口一份文件变了没有. 应用里一份, 几份文件共用同一次问到的结果;
 * - [RepoFileSync]: 管一份文件 —— 什么时候问、按哪个版本下、问不了时怎么办. 使用方只给出是哪份文件、怎么校验、存到哪.
 */

/** GitHub 仓库里的一份文件 (只问版本号时也可以是一个文件夹: 里面哪一份改了都算). */
class RepoFile(
    val repository: String,
    val path: String,
    val branch: String = "main",
    /**
     * 直连问不了时, 认不认下载镜像报的提交号. 镜像是别人的站, 而别人 fork 里的提交号拿到 jsDelivr 上照样下得到内容:
     * 里面有登录要经过的地址的 (各份地址清单) 不认, 只认直连问到的.
     */
    val viaMirrors: Boolean = true,
)

/**
 * 本机那一份文件是哪一版, 和内容存在一起 (分开存的话, 写完一样进程就没了, 会把旧内容当成新的).
 *
 * 按版本号下的记 [commit]; 接口问不了、从分支地址直接下的没有版本号, 记来自哪个入口与它给的 ETag.
 */
@Serializable
data class RepoFileStamp(
    /** 这份文件最后一次改动的提交号. */
    val commit: String? = null,
    /** 问到 [commit] 之前看到的仓库最后推送时间; 仓库之后没有新推送, 文件就没变. */
    val pushedAt: String? = null,
    val etag: String? = null,
    /** 从哪个地址直接下的 (ETag 只对同一个入口有效). */
    val source: String? = null,
    /** 上次确认它是最新的时刻: 问了接口这份文件的版本, 或直接问过下载地址. */
    val checkedAt: Long = 0,
) {
    /** 是不是同一份内容 (几份清单合在一份文件里时, 看它们是不是同一次的). */
    fun sameContentAs(other: RepoFileStamp): Boolean = when {
        commit != null || other.commit != null -> commit == other.commit
        etag != null || other.etag != null -> etag == other.etag && source == other.source
        else -> source == other.source && checkedAt == other.checkedAt
    }

    companion object {
        val Empty = RepoFileStamp()
    }
}

/**
 * 问 GitHub 接口仓库文件变了没有. 分两步, 平时只走第一步:
 * 1. 一个请求问全部 [repositories] 最后推送的时间 (仓库搜索接口). 和 [RepoFileStamp.pushedAt] 一样 = 仓库没有新推送, 文件没变.
 *    结果在进程里留 [KEEP], 差不多同时检查的几份文件共用一次;
 * 2. 仓库有推送 (或这份文件满 [CONFIRM_EVERY] 没单独问过), 再问这份文件在它那个分支上最后一次改动的提交号. 别的分支、别的文件的推送在这一步分开.
 *
 * 接口先直连, 不行 (连不上、被限流) 再按下载镜像的清单一个个试 (见 [query]); 都不行时 [KEEP] 内不再问 (见 [resting]).
 * 直连的限额按 IP 算: 第一步每分钟 10 次, 第二步每小时 60 次 (与加密通知、检查更新共用).
 */
class RepoFileUpdates(
    private val repositories: List<String>,
    /**
     * **惰性取, 不能在构造期就要**: 清单会被装在 HttpClient 上的特性用到 (镜像改写、入口回落), 那些特性要在
     * `HttpClientProvider` 建好之前就位 —— 构造期取 client 会在 Koin 里绕成环, 真机上是启动即 StackOverflowError.
     */
    internal val client: () -> ScopedHttpClient,
    /** 一个 GitHub 地址经各个下载镜像的地址, 按清单的顺序. 镜像清单本身也是问这里变了没有的, 同样惰性取. */
    private val mirrorsOf: suspend (url: String) -> List<String> = { emptyList() },
    internal val clock: () -> Long = { currentTimeMillis() },
    private val foregroundVisits: () -> Int = { AppForeground.visits },
) {
    /** 一次尝试是什么时候、应用第几次到前台时开始的. */
    internal class Attempt(val at: Long, val visit: Int)

    internal fun attempt() = Attempt(clock(), foregroundVisits())

    /**
     * [failed] 那次没成以后要不要还歇着. 满 [period] 或应用又回到前台就不歇了: 电视休眠时被系统拉起来的进程没有网,
     * 那时没成的不该拖住用户打开应用以后的这一次.
     */
    internal fun resting(failed: Attempt?, period: Duration): Boolean =
        failed != null && failed.visit == foregroundVisits() && clock() - failed.at < period.inWholeMilliseconds

    sealed interface Answer {
        /** 没变; [stamp] 是更新了时刻的记录 (只看了推送时间时就是原来那份). */
        class Unchanged(val stamp: RepoFileStamp) : Answer

        /** 有新的一版, 按 [stamp] 的提交号下. */
        class Newer(val stamp: RepoFileStamp) : Answer

        /** 接口问不了. */
        data object Unknown : Answer
    }

    private class Pushes(val times: Map<String, String>, val askedAt: Long)

    private val asking = Mutex()
    private var pushes: Pushes? = null

    /** 直连、全部镜像各自最近一次都没成的尝试; 成了就清掉. */
    @Volatile
    private var directFailed: Attempt? = null

    @Volatile
    private var mirrorsFailed: Attempt? = null

    /** 上次成的是第几个镜像, 下次从它试起. */
    @Volatile
    private var lastMirror = 0

    /**
     * [file] 变了没有. [held] 是本机那一份的记录, 本机没有内容时为 null: 直接问版本号, 刚安装时少等一个请求.
     * [forced] (用户点了刷新、网络体检): 不看推送时间, 刚问失败过也再问.
     */
    suspend fun ask(file: RepoFile, held: RepoFileStamp?, forced: Boolean = false): Answer {
        if (held == null || forced) return askVersion(file, held, held?.pushedAt, forced)
        // 推送时间要在问版本号之前拿到: 两步之间又有推送的话, 记下的是早的那个, 下次还会再问
        val pushedAt = (pushTimes() ?: return Answer.Unknown)[file.repository.lowercase()]
        // 比记下的还早 = 镜像给的是它缓存的旧回应, 也当没有推送 (时间都是同一种 UTC 写法, 按字面比就是先后)
        val quiet = pushedAt != null && held.pushedAt != null && pushedAt <= held.pushedAt
        if (held.commit != null && quiet && clock() - held.checkedAt < CONFIRM_EVERY.inWholeMilliseconds) return Answer.Unchanged(held)
        return askVersion(file, held, pushedAt)
    }

    /** 各仓库 (小写) 最后推送的时间, 原文照存; 问不了为 null. 搜索接口没给的仓库不在里面, 由调用处直接问文件. */
    private suspend fun pushTimes(): Map<String, String>? = asking.withLock {
        pushes?.takeIf { clock() - it.askedAt < KEEP.inWholeMilliseconds }?.let { return@withLock it.times }
        query("repository pushes", GitHubFileSources.repositoryPushes(repositories)) { _, status, body ->
            if (status.isSuccess()) json.decodeFromString(RepositorySearch.serializer(), body).items.associate { it.fullName.lowercase() to it.pushedAt } else null
        }?.also { pushes = Pushes(it, clock()) }
    }

    /** 接口给的提交号; null = 答了, 没有这份文件. */
    private class Version(val commit: String?)

    private suspend fun askVersion(file: RepoFile, held: RepoFileStamp?, pushedAt: String?, forced: Boolean = false): Answer {
        val version = query(
            what = "${file.path} version",
            url = GitHubFileSources.lastCommit(file.repository, file.path, file.branch),
            // 本机没有内容时有人等着用: 直连短时间内答不了就去直接下
            viaMirrors = file.viaMirrors && held != null,
            timeout = if (held == null) FIRST_API_TIMEOUT else API_TIMEOUT,
            forced = forced,
        ) { direct, status, body ->
            when {
                status.isSuccess() -> json.decodeFromString(ListSerializer(Commit.serializer()), body).firstOrNull()?.sha?.takeIf(::isCommit)
                    ?.let(::Version) ?: Version(null).takeIf { direct }
                // 接口答了、只是没有这份文件 (分支或文件删了) 不算接口问不了; 镜像回的 404 多半是它不代问接口
                direct && status == HttpStatusCode.NotFound -> Version(null)
                else -> null
            }
        }
        val commit = version?.commit ?: return Answer.Unknown
        val stamp = RepoFileStamp(commit = commit, pushedAt = pushedAt, checkedAt = clock())
        return if (commit == held?.commit) Answer.Unchanged(stamp) else Answer.Newer(stamp)
    }

    /** 提交号要拼进下载地址, 不是十六进制的不要. */
    private fun isCommit(text: String) = text.isNotEmpty() && text.all { it in '0'..'9' || it in 'a'..'f' }

    /**
     * 问一个接口: 先直连, 不行再按清单试各个下载镜像 ([viaMirrors]). 直连与镜像各自没成以后歇一阵, 歇着的跳过 ([forced] 时不管).
     * [read] 读回应, 返回 null = 这个入口不算数; `direct` = 是直连的回应.
     */
    private suspend fun <T : Any> query(
        what: String,
        url: String,
        viaMirrors: Boolean = true,
        timeout: Duration = API_TIMEOUT,
        forced: Boolean = false,
        read: (direct: Boolean, status: HttpStatusCode, body: String) -> T?,
    ): T? {
        if (forced || !resting(directFailed, KEEP)) {
            val attempt = attempt()
            val answer = RemoteFetch.first(what, listOf(url), client, timeout) { _, status, body -> read(true, status, body) }
            directFailed = if (answer == null) attempt else null
            if (answer != null) return answer.value
        }
        if (!viaMirrors || !forced && resting(mirrorsFailed, KEEP)) return null
        val attempt = attempt()
        val mirrors = mirrorsOf(url)
        val answer = RemoteFetch.first("$what via mirrors", mirrors.drop(lastMirror) + mirrors.take(lastMirror), client, timeout) { _, status, body ->
            read(false, status, body)
        }
        mirrorsFailed = if (answer == null) attempt else null
        if (answer != null) lastMirror = mirrors.indexOf(answer.source)
        return answer?.value
    }

    companion object {
        /** 应用用到的几个仓库. 应用里只建一份. */
        fun forApp(client: () -> ScopedHttpClient, mirrorsOf: suspend (url: String) -> List<String>) =
            RepoFileUpdates(
                listOf(currentAniBuildConfig.projectRepository, TMDB_SUBJECT_MAP_REPOSITORY, SEQUEL_SEASONS_REPOSITORY, BANGUMI_DATA_REPOSITORY),
                client, mirrorsOf,
            )

        /** 推送时间没变时, 隔多久也单独问一次文件的版本 (推送时间来自搜索接口的索引, 不全靠它). */
        internal val CONFIRM_EVERY = 24.hours

        /** 问到的推送时间 (或问不了) 在进程里管多久. */
        internal val KEEP = 15.minutes

        private val API_TIMEOUT = 8.seconds

        /** 本机还没有内容时直连最多等多久. */
        private val FIRST_API_TIMEOUT = 3.seconds
        private val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
private class RepositorySearch(val items: List<RepositoryPush>)

@Serializable
private class RepositoryPush(
    @SerialName("full_name") val fullName: String,
    @SerialName("pushed_at") val pushedAt: String,
)

@Serializable
private class Commit(val sha: String)

/**
 * 管仓库里的一份文件: 冷启动问一次, 之后离上次问成超过 [ASK_EVERY] 就问 (每 [CHECK_EVERY] 看一眼, 回到前台也看); 没变什么都不做,
 * 变了按提交号下 ([GitHubFileSources.urls], 提交号的地址不受边缘缓存影响).
 *
 * 接口问不了时从分支地址带 ETag 直接下, 但离上次确认要满 [directEvery]; 有提交号的那份要满 [RepoFileUpdates.CONFIRM_EVERY] ——
 * 分支地址的边缘缓存最长 12 小时, 刚按提交号下到的新的一份会被它换回旧的. 没成 (问不了又不到直接下的时候、下不到、写盘出错) 隔 [RETRY_AFTER] 再试,
 * 应用回到前台时不用等满.
 *
 * @param T 校验通过后的内容
 */
class RepoFileSync<T : Any>(
    /** 日志与网络体检里用的名字. */
    private val name: String,
    /** 惰性取: 本项目的仓库名来自构建配置. */
    file: () -> RepoFile,
    private val updates: RepoFileUpdates,
    scope: CoroutineScope,
    /** 见 [RemoteRefresh.refreshOnNetworkCheck]. */
    refreshOnNetworkCheck: Boolean = true,
    /** 现在要不要这份文件; 不要时什么都不问. */
    private val enabled: suspend () -> Boolean = { true },
    /** 接口一直问不了时, 隔多久从分支地址直接问一次. */
    private val directEvery: Duration = RepoFileUpdates.CONFIRM_EVERY,
    /** 这份文件哪个入口都取不到时退到同一个仓库的这一份; 版本号仍看 [file] 的. */
    private val fallbackPath: String? = null,
    /** 本机那一份的记录; 本机没有内容 (或读不了) 时返回 null, 就会不管版本下整份. */
    private val held: suspend () -> RepoFileStamp?,
    /** 校验并解析; 不能用就 [RemoteFetch.reject]. */
    private val accept: suspend (Candidate) -> T,
    /** 存下新的内容与它的记录; 内容为 null = 没变, 只更新记录. */
    private val store: suspend (value: T?, stamp: RepoFileStamp) -> Unit,
) {
    /** 下到的一份, 还没校验. [ref] 是它的提交号或分支名: 文件里还引用同一个仓库的别的文件时, 按同一个 [ref] 下. */
    class Candidate(val source: String, val ref: String, val bytes: ByteArray)

    /** 这个进程里最近一次确认本机的是最新的: 是哪一版、什么时候. */
    class Confirmed(val stamp: RepoFileStamp, val at: Long)

    private val logger = logger<RepoFileSync<*>>()
    private val file by lazy(file)

    @Volatile
    var confirmed: Confirmed? = null
        private set

    // 下面两个只在 fetch 里用, 同一时间只有一个 fetch (见 RemoteRefresh)
    private var failed: RepoFileUpdates.Attempt? = null

    /** 这个提交的内容校验不过 (或只有 [fallbackPath] 能用), 不再下它; 有新的提交再下. */
    private var rejected: String? = null

    private val refresh = RemoteRefresh(
        name = name,
        scope = scope,
        staleAfter = ASK_EVERY,
        checkEvery = CHECK_EVERY,
        foregroundAfter = ASK_EVERY,
        refreshOnNetworkCheck = refreshOnNetworkCheck,
        lastFetchedAt = { confirmed?.at?.takeIf { held() != null } },
        clock = updates.clock,
        fetch = ::fetch,
    )

    /** 见 [RemoteRefresh.awaitFirstCheck]. */
    suspend fun awaitFirstCheck() = refresh.awaitFirstCheck()

    /** 到了该问的时候 (或本机没有内容) 才问. */
    suspend fun refreshIfStale(): Boolean = refresh.refreshIfStale()

    /** 不管多久前问过, 现在就问一次. 确认是最新的 (没变、或下到新的) 返回 true. */
    suspend fun refreshNow(): Boolean = refresh.refreshNow()

    private suspend fun fetch(forced: Boolean): Boolean {
        if (!enabled()) return false
        if (!forced && updates.resting(failed, RETRY_AFTER)) return false
        failed = updates.attempt() // 成了再清掉, 中途抛异常也算没成
        val held = held()
        val stamp = when (val answer = updates.ask(file, held, forced)) {
            is RepoFileUpdates.Answer.Unchanged -> answer.stamp.also { if (it != held) store(null, it) }
            is RepoFileUpdates.Answer.Newer -> download(answer.stamp, forced)
            RepoFileUpdates.Answer.Unknown -> askDirectly(held, forced)
        } ?: return false
        failed = null
        confirmed = Confirmed(stamp, updates.clock())
        return true
    }

    /** 按 [stamp] 的提交号下; 没下成返回 null. */
    private suspend fun download(stamp: RepoFileStamp, forced: Boolean): RepoFileStamp? {
        val commit = stamp.commit ?: return null
        if (commit == rejected && !forced) return null
        logger.info { "$name: new version ${commit.take(7)}" }
        var unusable = false
        val fetched = fetchFrom(commit, previous = null) { candidate ->
            try {
                accept(candidate)
            } catch (e: RemoteFetch.Rejected) {
                unusable = true
                throw e
            }
        }
        if (fetched !is RemoteFetch.Conditional.Changed) {
            if (unusable) rejected = commit
            return null
        }
        // 只取到退路那一份: 不记提交号, 有新的提交 (或下次启动) 再试原来那份
        val fallback = isFallback(fetched.source, commit)
        if (fallback) rejected = commit
        val kept = if (fallback) RepoFileStamp(source = fetched.source, etag = fetched.etag, checkedAt = stamp.checkedAt) else stamp
        store(fetched.value, kept)
        return kept
    }

    /** 接口问不了: 到了时候才从分支地址带 ETag 问; 没到时候、没问成返回 null. */
    private suspend fun askDirectly(held: RepoFileStamp?, forced: Boolean): RepoFileStamp? {
        val now = updates.clock()
        val due = when {
            held == null -> true
            held.commit != null -> now - held.checkedAt >= RepoFileUpdates.CONFIRM_EVERY.inWholeMilliseconds
            else -> forced || now - held.checkedAt >= directEvery.inWholeMilliseconds
        }
        if (!due) return null
        return when (val fetched = fetchFrom(file.branch, held?.let { RemoteFetch.Revision(it.source, it.etag) }, accept)) {
            null -> null
            is RemoteFetch.Conditional.NotModified -> held?.copy(checkedAt = now)?.also { store(null, it) }
            is RemoteFetch.Conditional.Changed ->
                RepoFileStamp(source = fetched.source, etag = fetched.etag, checkedAt = now).also { store(fetched.value, it) }
        }
    }

    private suspend fun fetchFrom(ref: String, previous: RemoteFetch.Revision?, accept: suspend (Candidate) -> T): RemoteFetch.Conditional<T>? {
        val sources = GitHubFileSources.urls(file.repository, file.path, ref) +
            fallbackPath?.let { GitHubFileSources.urls(file.repository, it, ref) }.orEmpty()
        return RemoteFetch.firstChanged(name, sources, updates.client, previous) { source, bytes -> accept(Candidate(source, ref, bytes)) }
    }

    private fun isFallback(source: String, ref: String): Boolean =
        fallbackPath != null && source in GitHubFileSources.urls(file.repository, fallbackPath, ref)

    companion object {
        /** 离上次问成多久再问. */
        internal val ASK_EVERY = 1.hours

        /** 多久看一眼到没到时候 (只看进程里记的时刻, 不发请求). */
        internal val CHECK_EVERY = 10.minutes

        /** 没成的隔多久再试. */
        internal val RETRY_AFTER = 20.minutes
    }
}
