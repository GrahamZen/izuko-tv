/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.clouddrive

import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.client.plugins.contentnegotiation.exclude
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.him188.ani.app.domain.media.fetch.SelfLimitedMediaSource
import me.him188.ani.app.domain.media.fetch.batchedSizedSource
import me.him188.ani.app.domain.mediasource.TextTemplate
import me.him188.ani.app.domain.mediasource.codec.DefaultMediaSourceCodec
import me.him188.ani.app.domain.mediasource.codec.DontForgetToRegisterCodec
import me.him188.ani.app.domain.mediasource.codec.MediaSourceArguments
import me.him188.ani.app.domain.mediasource.directapi.ResponseFormat
import me.him188.ani.app.domain.mediasource.directapi.parseResponse
import me.him188.ani.app.domain.mediasource.directapi.selectByPath
import me.him188.ani.app.domain.mediasource.directapi.stringByPath
import me.him188.ani.app.domain.mediasource.search.KeywordKind
import me.him188.ani.app.domain.mediasource.search.KeywordStyle
import me.him188.ani.app.domain.mediasource.search.SearchKeyword
import me.him188.ani.app.domain.mediasource.search.SubjectSearchPlan
import me.him188.ani.app.domain.foundation.overrideUserAgent
import me.him188.ani.app.domain.foundation.sourceRequestUserAgent
import me.him188.ani.app.domain.mediasource.search.TitleForms
import me.him188.ani.app.domain.mediasource.search.TitleIdentities
import me.him188.ani.app.domain.mediasource.search.TitleIdentity
import me.him188.ani.app.domain.player.diagnostics.PlayTimeline
import me.him188.ani.app.platform.DevSwitches
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.paging.SinglePagePagedSource
import me.him188.ani.datasources.api.paging.SizedSource
import me.him188.ani.datasources.api.source.ConnectionStatus
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MatchKind
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaMatch
import me.him188.ani.datasources.api.source.MediaSource
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.source.MediaSourceFactory
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.source.MediaSourceTier
import me.him188.ani.datasources.api.source.deserializeArgumentsOrNull
import me.him188.ani.utils.xml.QueryParser
import me.him188.ani.utils.xml.Html
import me.him188.ani.utils.xml.parseSelectorOrNull
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.ktor.withoutCookies
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 「分享搜索」的配置: 去哪里找网盘分享. 两种来源可以单用, 也可以一起用 (先查固定的分享, 当前这一集找到了就不再搜站点):
 * - 固定的分享 ([shares]): 一组整理好的分享 (常是按番分好文件夹的合集), 按番名对文件夹名;
 * - 站点搜索 ([searchUrl]): 用条目名调站点的搜索接口, 从结果里取出分享链接.
 *
 * 只描述「去哪找」, 分享里的文件怎么对到剧集与自己网盘的数据源相同 (见 [DriveSubjectMatcher]).
 */
@Serializable
data class DriveShareSearchConfig(
    /**
     * 固定的分享, 每项是一段含分享链接的文字 (可以带「提取码：xxxx」). 列出每个分享前 [shareIndexDepth] 层的文件夹名 (缓存几个小时),
     * 名字对得上番名的文件夹里找剧集.
     */
    val shares: List<String> = emptyList(),
    /** [shares] 往下列几层文件夹来对番名. */
    val shareIndexDepth: Int = 2,
    /**
     * 搜索地址. `{keyword}` 换成条目名 (会做 URL 编码). 空表示不搜站点.
     */
    val searchUrl: String = "",
    val format: ResponseFormat = ResponseFormat.Json,
    /** 结果列表所在的路径, 为空表示响应本身就是列表. 路径语法同直链 API 数据源. */
    val itemsPath: String = "",
    /** 结果条目里剧名的路径, 用来核对是不是要找的番 (分享本身的标题常被打乱). */
    val titlePath: String = "",
    /** 结果条目里放分享链接的字段, 可以有几个; 每个字段里按网盘的分享链接格式找出全部链接. */
    val linkPaths: List<String> = emptyList(),
    /**
     * 搜索结果是网页时填: 结果里指向详情页的链接 (CSS 选择器; 地址取 `href`, 剧名取 `title` 属性, 没有就取文字),
     * 打开剧名对得上的详情页, 取出页面里全部分享链接. 这时 [format]、[itemsPath]、[titlePath]、[linkPaths] 不用.
     */
    val detailLinkSelector: String = "",
    /** 最多用前几个条目名去搜 (名字原样搜不到时去掉装饰符号、空格再搜的那几次不算). */
    val maxKeywords: Int = 3,
    /** 每次查询最多打开几个分享. */
    val maxShares: Int = 4,
    /** 请求站点时用的 User-Agent, 留空用本机浏览器的. */
    val userAgent: String = "",
)

/**
 * @property drive 分享在哪个网盘 (网盘 id, 见 [CloudDriveProtocol.id]); 播放时转存到这个网盘
 */
@OptIn(DontForgetToRegisterCodec::class)
@Serializable
data class CloudDriveShareSearchArguments(
    override val name: String,
    val drive: String,
    val description: String = "",
    val iconUrl: String = "",
    val config: DriveShareSearchConfig = DriveShareSearchConfig(),
    override val tier: MediaSourceTier = MediaSourceTier.Fallback,
) : MediaSourceArguments {
    companion object {
        /**
         * 配置示例, 也是添加数据源时给出的模板. 网盘 id 与地址都要照着换: 网盘 id 是已配置的网盘 (见 [CloudDriveProtocol.id]),
         * 例子是苹果 CMS 的公开接口 (`?ac=detail&wd=`), 网盘资源站常开着它, 分享链接在 `vod_down_url` 或 `vod_content` 里.
         */
        val Example = CloudDriveShareSearchArguments(
            name = "网盘分享搜索",
            drive = "",
            description = "示例配置, 填上网盘 id, 把地址换成目标站点的",
            config = DriveShareSearchConfig(
                searchUrl = "https://api.example.com/api.php/provide/vod?ac=detail&wd={keyword}",
                itemsPath = "list",
                titlePath = "vod_name",
                linkPaths = listOf("vod_down_url", "vod_play_url", "vod_content"),
            ),
        )
    }
}

object CloudDriveShareSearchMediaSourceCodec : DefaultMediaSourceCodec<CloudDriveShareSearchArguments>(
    CloudDriveShareSearchMediaSource.FactoryId,
    CloudDriveShareSearchArguments::class,
    currentVersion = 1,
    CloudDriveShareSearchArguments.serializer(),
)

/** 分享站点本身出错 (5xx、连不上、连接被重置、超时), 不是这个词搜不到. 见 [DriveShareSearchEngine.searchSites]. */
internal class ShareSiteUnavailableException(url: String, cause: Throwable) : Exception("Share site unavailable: $url", cause)

/**
 * 按 [DriveShareSearchConfig] 查固定的分享、搜站点、打开分享、对出剧集. 不含任何站点或网盘特有的逻辑.
 */
internal class DriveShareSearchEngine(
    private val config: DriveShareSearchConfig,
    private val shares: DriveShareBrowser,
    internal val links: DriveShareLinks,
    numbering: TmdbEpisodeNumbering = TmdbEpisodeNumbering.None,
    /** 搜到的分享、合集里的文件夹、播放线索里的分享文件夹与分享里的文件按名字认部 (见 [TitleIdentity]) */
    private val identities: TitleIdentities = TitleIdentities.None,
    /** 列播放线索里的分享文件夹 ([matchFolder]): 每次现列, 分享取消了、新集上传了马上就知道. 搜索用 [shares]. */
    folderShares: DriveShareBrowser = shares,
    /** 列出的分享文件夹另存一份在这里, 应用重启后不用重列 (见 [indexOf]). */
    private val indexStore: DriveShareIndexStore = DriveShareIndexStore.None,
    /** 墙上时间 (毫秒): 存下来的索引跨重启比新旧. */
    private val now: () -> Long = { currentTimeMillis() },
    /** 在后台重列过期的固定分享索引 (见 [refreshIndexLater]): 不随某一次搜索被暂停、取消. */
    private val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    /** 结果页链出去的站挂了时的退避 (见 [DriveShareHostBackoff]) */
    private val hostBackoff: DriveShareHostBackoff = DriveShareHostBackoff.Default,
    /** 请求站点搜索接口; 失败返回 null, 站点本身出错 (5xx、连不上) 时抛 [ShareSiteUnavailableException]. */
    private val fetch: suspend (url: String) -> ByteArray?,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val reader = DriveShareReader(shares, numbering)
    private val folderReader = DriveShareReader(folderShares, numbering)

    private val fixedShares: List<DriveShareLink> = config.shares.flatMap { links.parse(it) }.distinctBy { it.shareId }

    /** 是否配置了要查的地方. */
    val isConfigured: Boolean get() = fixedShares.isNotEmpty() || config.searchUrl.isNotBlank()

    /** 全部搜完再一起给, 见 [searchInBatches]. */
    suspend fun search(request: MediaFetchRequest): List<DriveShareMatch> = searchInBatches(request).toList().flatten()

    /**
     * 先查固定的分享, 当前这一集在里面找到了就不再搜站点. 每查完一个分享 (固定分享里的一个文件夹) 就交出它认出的剧集,
     * 选源面板不用等最慢的那个分享. 不同分享里的同一个文件不去重.
     * 搜索站整次都没回过 (见 [searchSites]) 而固定的分享也一集都没给时, 抛 [ShareSiteUnavailableException]: 这个源查不成, 不是没有.
     */
    fun searchInBatches(request: MediaFetchRequest): Flow<List<DriveShareMatch>> = channelFlow {
        if (fixedShares.isNotEmpty()) PlayTimeline.mark("fixed_start")
        val identity = identities.of(request)
        if (fixedShares.isNotEmpty()) PlayTimeline.mark("fixed_identity", "${fixedShares.size} shares")
        val fixed = if (fixedShares.isEmpty()) emptyList() else searchFixedShares(request, identity) { send(it) }
        if (fixed.any { it.isEpisodeOf(request) } || config.searchUrl.isBlank()) return@channelFlow
        try {
            searchSites(request, identity) { send(it) }
        } catch (e: ShareSiteUnavailableException) {
            if (fixed.isEmpty()) throw e
            logger.info { "Share search: the site did not answer, keeping ${fixed.size} episodes from the fixed shares" }
        }
    }

    // region 固定的分享

    private val indexLock = Mutex()
    private val indexes = HashMap<String, DriveShareIndex>()

    /**
     * 固定分享里对得上的文件夹; 每读完一个文件夹就交给 [deliver].
     *
     * 各个分享分开找: 哪个分享先有索引就先在里面找、先读对上的文件夹, 不等别的分享列完 —— 合集有十几个分享、同时只列 [SHARE_CONCURRENCY] 个,
     * 要的那个常常早就列好了. 索引过了 [SHARE_INDEX_TTL] 时先拿旧索引找: 合集的目录很少变, 旧索引里对上的文件夹读出了这一部的剧集就用,
     * 不重列这个分享; 旧索引里没有、或对上的文件夹读不出这一部 (分享者挪走、取消共享了)、或根本没有索引时, 在分享里按番名搜文件夹
     * ([searchedIndexOf], 十几个分享同时搜, 一两秒) —— 搜不到就是这个分享里没有, 不重列; 网盘不支持搜索或搜索出错才重列再找.
     * 没重列的过期索引搜完在后台重列 ([refreshIndexLater]).
     * 同名优先与外层盖里层 ([hitsIn]) 在一个分享里判; 一共最多读 [MAX_FIXED_FOLDERS] 个文件夹.
     */
    private suspend fun searchFixedShares(
        request: MediaFetchRequest,
        identity: TitleIdentity?,
        deliver: suspend (List<DriveShareMatch>) -> Unit,
    ): List<DriveShareMatch> {
        val names = SubjectSearchPlan.of(request).keywords(KeywordStyle.literal(DriveSubjectMatcher.NAME_KEYWORDS)).primary
            .map { it.keyword }
        val keywords = names.map { TitleForms.compact(it) }
        if (keywords.isEmpty()) return emptyList()
        val depth = config.shareIndexDepth.coerceIn(1, MAX_INDEX_DEPTH)
        val skipFolders = reader.subjectSeason(request, identity).otherSeasonFolders()
        PlayTimeline.mark("fixed_season")
        // 列分享与读文件夹各用各的名额: 对上的文件夹不排在别的分享的列表后面
        val listing = Semaphore(SHARE_CONCURRENCY)
        val reading = Semaphore(SHARE_CONCURRENCY)
        val readLock = Mutex()
        val readFolders = LinkedHashMap<Pair<String, String>, String>()

        suspend fun readHits(link: DriveShareLink, index: DriveShareIndex): List<DriveShareMatch> = coroutineScope {
            val folders = readLock.withLock {
                hitsIn(index, keywords, identity).filter { folder ->
                    val key = link.shareId to folder.fid
                    key in readFolders || readFolders.size < MAX_FIXED_FOLDERS && readFolders.put(key, folder.path.joinToString("/")) == null
                }
            }
            folders.map { folder ->
                async {
                    reading.withPermit {
                        PlayTimeline.mark("fixed_read_start", "${link.shareId} ${folder.path.last()}")
                        try {
                            val videos = reader.readFolder(link.shareId, link.passcode, folder.fid, folder.path.drop(1), skipFolders)
                            reader.match(request, FoundShare(link.shareId, link.passcode, folder.path.last()), videos, identity)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            logger.warn { "Failed to read folder ${folder.path} of share ${link.shareId}: $e" }
                            emptyList()
                        }
                    }.also {
                        PlayTimeline.mark("fixed_read", "${link.shareId} ${it.size}")
                        deliver(it)
                    }
                }
            }.awaitAll().flatten()
        }

        val searchNames = names.distinct().take(MAX_FOLDER_SEARCH_NAMES)
        val searching = Semaphore(FOLDER_SEARCH_CONCURRENCY)

        val found = coroutineScope {
            fixedShares.map { link ->
                async {
                    PlayTimeline.mark("fixed_share", link.shareId)
                    val cached = cachedIndexOf(link, depth)
                    PlayTimeline.mark("fixed_index", "${link.shareId} ${if (cached == null) "none" else if (cached.isFresh()) "fresh" else "stale"}")
                    if (cached != null && cached.isFresh()) return@async readHits(link, cached)
                    if (cached != null) {
                        val matches = readHits(link, cached)
                        if (matches.isNotEmpty()) {
                            logger.info { "Fixed share ${link.shareId}: the folders of its index from ${(now() - cached.indexedAtMillis).milliseconds.inWholeHours}h ago still hold this subject, not listing it again" }
                            refreshIndexLater(link, depth)
                            return@async matches
                        }
                    }
                    if (DevSwitches.driveShareFolderSearch.value) {
                        searchedIndexOf(link, searchNames, keywords, identity, depth, searching)?.let { index ->
                            PlayTimeline.mark("fixed_searched", "${link.shareId} ${index.folders.size}")
                            refreshIndexLater(link, depth)
                            return@async readHits(link, index)
                        }
                    }
                    val index = listing.withPermit { listIndex(link, depth) } ?: return@async emptyList()
                    PlayTimeline.mark("fixed_listed", link.shareId)
                    readHits(link, index)
                }
            }.awaitAll().flatten()
        }
        logger.info { "Fixed shares: ${readFolders.size} folders for ${keywords.first()}: ${readFolders.values.toList()}" }
        return found
    }

    /**
     * 索引 [index] 里对得上 [keywords] 的文件夹. 有和番名完全相同的文件夹就只要它: 合集里同系列的作品挨着放 (「偶像大师」与「偶像大师 灰姑娘女孩」);
     * 外层文件夹对上了, 里层就不用再单独列.
     */
    private fun hitsIn(index: DriveShareIndex, keywords: List<String>, identity: TitleIdentity?): List<DriveShareIndexedFolder> {
        val hits = keywords.flatMap { keyword ->
            val matched = index.folders.filter { folder ->
                folderMatches(folder.path.last(), keyword) && identity?.namesOtherWork(folder.path) != true
            }
            matched.filter { folder -> folderTitle(folder.path.last()) == keyword }.ifEmpty { matched }
        }.distinctBy { it.fid }
        return hits.filterNot { folder ->
            hits.any { outer -> outer !== folder && folder.path.size > outer.path.size && folder.path.take(outer.path.size) == outer.path }
        }
    }

    private fun DriveShareIndex.isFresh(): Boolean = now() - indexedAtMillis in 0 until SHARE_INDEX_TTL.inWholeMilliseconds

    /** 分享 [link] 列到 [depth] 层的索引, 不管多旧: 先看内存, 再看 [indexStore] (应用重启后); 都没有时为 null. */
    private suspend fun cachedIndexOf(link: DriveShareLink, depth: Int): DriveShareIndex? {
        indexLock.withLock { indexes[link.shareId] }?.takeIf { it.depth == depth }?.let { return it }
        val saved = indexStore.get(link.shareId)?.takeIf { it.depth == depth } ?: return null
        indexLock.withLock { indexes.getOrPut(link.shareId) { saved } }
        return saved
    }

    /**
     * 在分享 [link] 里按番名 [names] 搜文件夹 (依次试, 搜回的文件夹里有按 [keywords] 认得出的就停), 搜回的当作这个分享的一份临时索引, 不存.
     * 服务端按相关度模糊匹配, 搜回的文件夹照样过 [hitsIn]; 认出的文件夹套着的、也认得出的里层去掉 (读外层时一起读到).
     * 网盘不支持、或搜索出错时为 null (由调用方重列).
     */
    private suspend fun searchedIndexOf(
        link: DriveShareLink,
        names: List<String>,
        keywords: List<String>,
        identity: TitleIdentity?,
        depth: Int,
        searching: Semaphore,
    ): DriveShareIndex? {
        val found = LinkedHashMap<String, DriveFile>()
        try {
            val title = shares.open(link.shareId, link.passcode)
            fun indexOf(folders: Collection<DriveFile>) =
                DriveShareIndex(depth, now(), folders.map { DriveShareIndexedFolder(it.fid, listOf(title, it.fileName)) })
            for (name in names) {
                val folders = searching.withPermit { shares.searchFolders(link.shareId, link.passcode, name) } ?: return null
                folders.forEach { found.getOrPut(it.fid) { it } }
                val accepted = hitsIn(indexOf(found.values), keywords, identity).mapTo(HashSet()) { it.fid }
                if (accepted.isNotEmpty()) return indexOf(found.values.filterNot { it.parentFid in accepted && it.fid in accepted })
            }
            return indexOf(found.values)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warn { "Failed to search folders of share ${link.shareId}, listing it instead: $e" }
            return null
        }
    }

    private val refreshingIndexes = HashSet<String>()
    private val refreshPermit = Semaphore(1)

    /**
     * 过一会儿在后台重列分享 [link] 的索引 (这一次搜索用了旧索引或按名字搜, 没有重列): 一次一个分享, 同一个分享同时只排一次,
     * 列完存起来, 之后的搜索直接用新的.
     */
    private fun refreshIndexLater(link: DriveShareLink, depth: Int) {
        backgroundScope.launch {
            if (!indexLock.withLock { refreshingIndexes.add(link.shareId) }) return@launch
            try {
                delay(INDEX_REFRESH_DELAY)
                refreshPermit.withPermit {
                    if (cachedIndexOf(link, depth)?.isFresh() != true) listIndex(link, depth)
                }
            } finally {
                withContext(NonCancellable) { indexLock.withLock { refreshingIndexes.remove(link.shareId) } }
            }
        }
    }

    /** 现列分享 [link] 前 [depth] 层的文件夹, 记进内存与 [indexStore]. 打不开时为 null (下次再试). */
    private suspend fun listIndex(link: DriveShareLink, depth: Int): DriveShareIndex? {
        val folders = try {
            val title = shares.open(link.shareId, link.passcode)
            val result = ArrayList<DriveShareIndexedFolder>()
            suspend fun walk(folderId: String, path: List<String>, level: Int) {
                for (child in shares.listFolder(link.shareId, link.passcode, folderId)) {
                    if (!child.dir || result.size >= MAX_INDEXED_FOLDERS) continue
                    val childPath = path + child.fileName
                    result += DriveShareIndexedFolder(child.fid, childPath)
                    if (level + 1 < depth) walk(child.fid, childPath, level + 1)
                }
            }
            walk(shares.rootFolderId, listOf(title), 0)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warn { "Failed to index share ${link.shareId}: $e" }
            return null
        }
        logger.info { "Indexed share ${link.shareId}: ${folders.size} folders" }
        return DriveShareIndex(depth, now(), folders).also { index ->
            indexLock.withLock { indexes[link.shareId] = index }
            indexStore.put(link.shareId, index)
        }
    }

    // endregion

    // region 站点搜索

    /**
     * 站点搜到的分享; 每读完一个分享就把认出的剧集交给 [deliver]. 关键词来自搜索计划 ([SubjectSearchPlan.keywords], 按标题原样找的排法
     * [KeywordStyle.literal]), 这样走:
     * 1. 条目名的主标题 (最多 [DriveShareSearchConfig.maxKeywords] 个): 认出的剧集覆盖了条目的每一集就不再换名字搜, 这类站连着搜几次就会回 5xx;
     *    搜到了分享却一集都没认出 (都是别的作品、别的季), 或认出的只是其中几集 (一个分享只收了一段) 时换下一个名字.
     *    一个名字原样搜不到、或搜到的一集都没认出时, 先换它的写法 ([KeywordKind.WRITING]: 去掉装饰符号、中日文之间的空格) 再搜, 然后才轮到
     *    下一个名字: 带「【】」搜「【我推的孩子】」只有真人版的站, 去掉括号就搜得到动画.
     * 2. 认出的剧集没覆盖条目的每一集时, 依次再搜副标题、系列名与别的叫法 (共 [MAX_WIDER_SEARCHES] 次, 覆盖了就停): 只写副标题
     *    (「辉夜大小姐想让我告白：究极浪漫」) 或系列名加季 (「物理魔法使马修第二季」) 的分享按条目名搜不到, 也常更全 (「京都动乱第二季 更46」).
     *    这样搜到的多是整个系列的合集, 里面的文件照样按路径认部 ([DrivePathAttribution]), 认不出是这一部的不要.
     * 每个词搜到的分享按站点剧名写的季排先后 ([bySeason]), 打开前 [DriveShareSearchConfig.maxShares] 个; 打开过的分享不再打开.
     * 站点本身连着 [MAX_SITE_FAILURES] 次出错 ([ShareSiteUnavailableException]: 5xx、连不上、连接被重置) 就不再换词搜: 换了词也连不上,
     * 每次还要白等搜索间隔与超时. 中间回过一次 (哪怕什么都没搜到) 就重新数. 整次一次都没回过时把最后那个错抛出来 (查不成, 不是没有:
     * 选源显示查不成).
     */
    private suspend fun searchSites(
        request: MediaFetchRequest,
        identity: TitleIdentity?,
        deliver: suspend (List<DriveShareMatch>) -> Unit,
    ) {
        val keywords = SubjectSearchPlan.of(request).keywords(
            KeywordStyle.literal(config.maxKeywords.coerceAtLeast(1)),
            subtitles = identity?.parts?.keywords.orEmpty(),
        )
        if (keywords.primary.isEmpty() || config.searchUrl.isBlank()) return
        val subjectSeason = reader.subjectSeason(request, identity)
        val season = subjectSeason.matchingNumber
        val skipFolders = subjectSeason.otherSeasonFolders()
        val opened = HashSet<String>()
        val matches = ArrayList<DriveShareMatch>()
        var searches = 0
        var siteFailures = 0
        // 搜索站回过没有 (哪怕没搜到), 与最后一次站点出错
        var answered = false
        var lastFailure: ShareSiteUnavailableException? = null

        fun siteDown(): Boolean = (siteFailures >= MAX_SITE_FAILURES).also { down ->
            if (down) logger.info { "Share search: site failed $siteFailures times in a row, not trying the other keywords" }
        }

        /** 搜 [keyword], 打开剧名对得上的分享, 返回认出的剧集; 没搜到没打开过的分享 (或站点出错) 时为 null. */
        suspend fun searchAndRead(keyword: SearchKeyword): List<DriveShareMatch>? {
            // 网页站 (苹果 CMS 模板) 默认要求两次搜索隔 3 秒, 挨着搜只会拿到「系统提示」页
            if (searches++ > 0 && config.detailLinkSelector.isNotBlank()) delay(PAGE_SEARCH_INTERVAL)
            val found = try {
                searchSite(keyword, identity)
            } catch (e: ShareSiteUnavailableException) {
                siteFailures++
                lastFailure = e
                return null
            }.filter { it.shareId !in opened }
            siteFailures = 0
            answered = true
            if (found.isEmpty()) return null
            val selected = bySeason(found, season).take(config.maxShares.coerceAtLeast(1))
            opened += selected.map { it.shareId }
            logger.info { "Share search 「${keyword.keyword}」: opening ${selected.size} of ${found.size} shares" }
            val semaphore = Semaphore(SHARE_CONCURRENCY)
            val read = coroutineScope {
                selected.map { share ->
                    async { semaphore.withPermit { matchShare(request, share, skipFolders, identity) }.also { deliver(it) } }
                }.awaitAll().flatten()
            }
            matches += read
            return read
        }

        names@ for (name in keywords.primary) {
            for (keyword in listOf(name) + keywords.writingsOf(name)) {
                if (siteDown()) break@names
                val read = searchAndRead(keyword)
                if (read.isNullOrEmpty()) continue
                // 认出的还没覆盖每一集时换下一个名字; 这个名字的别的写法多半搜到同一批分享, 不再试
                if (coversAllEpisodes(matches, request)) break@names else continue@names
            }
        }
        for (keyword in keywords.wider.take(MAX_WIDER_SEARCHES)) {
            if (coversAllEpisodes(matches, request) || siteDown()) break
            searchAndRead(keyword)
        }
        if (!answered) lastFailure?.let { throw it }
    }

    private fun coversAllEpisodes(matches: List<DriveShareMatch>, request: MediaFetchRequest): Boolean =
        request.coversAiredEpisodes(matches.mapTo(HashSet()) { it.episode })

    /**
     * 播放线索里的分享文件夹 [location] 对得上的剧集 (认季的规则与名字同搜到时). 分享失效 (取消、违规)、
     * 或文件夹是同系列别的作品 (自动选错过一次被记下) 时返回 null, 线索就此作废; 别的错误 (网络) 当这次没有.
     */
    suspend fun matchFolder(request: MediaFetchRequest, location: DriveShareLocation): List<DriveShareMatch>? {
        val path = listOf(location.siteTitle) + location.path
        val identity = identities.of(request)
        if (identity?.namesOtherWork(path) == true) {
            logger.info { "Lineage share ${location.shareId} (${path.joinToString("/")}) is another work" }
            return null
        }
        val share = FoundShare(location.shareId, location.passcode, location.siteTitle)
        val videos = try {
            folderReader.readFolder(
                location.shareId, location.passcode, location.folderId, location.path, reader.subjectSeason(request, identity).otherSeasonFolders(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudDriveShareUnavailableException) {
            logger.info { "Lineage share ${location.shareId} unavailable: ${e.message}" }
            return null
        } catch (e: Throwable) {
            logger.warn(e) { "Failed to read lineage share ${location.shareId}" }
            return emptyList()
        }
        return reader.match(request, share, videos, identity)
    }

    /**
     * 搜一个关键词, 返回剧名对得上的结果里的全部分享链接: 按副标题搜的要同时有系列名与这一部的副标题 ([DriveSeriesParts.acceptsTitle]),
     * 别的要含着这个词 ([titleMatches]); 给了 [identity] 时剧名点名了别的作品的不要 (「机动战士高达SEED」不是「机动战士高达」,
     * 见 [TitleIdentity.rejectsTitle]).
     */
    internal suspend fun searchSite(keyword: SearchKeyword, identity: TitleIdentity? = null): List<FoundShare> {
        val url = TextTemplate.expand(config.searchUrl, mapOf("keyword" to keyword.keyword)) { true }
        val bytes = fetch(url) ?: return emptyList()
        val parts = identity?.parts
        val normalizedKeyword = TitleForms.compact(keyword.keyword)
        val rejected = mutableListOf<String>()
        fun acceptsTitle(title: String): Boolean {
            val matches = if (keyword.kind == KeywordKind.SUBTITLE && parts != null) parts.acceptsTitle(title) else titleMatches(title, normalizedKeyword)
            if (!matches) return false
            if (identity?.rejectsTitle(title, keyword.keyword) == true) {
                rejected += title
                return false
            }
            return true
        }
        val found = if (config.detailLinkSelector.isNotBlank()) {
            searchPages(url, bytes, ::acceptsTitle)
        } else {
            searchApi(bytes, ::acceptsTitle)
        }
        if (rejected.isNotEmpty()) {
            logger.info { "Share search: ${rejected.size} titles of other works dropped for ${keyword.keyword}, e.g. ${rejected.take(LOGGED_REJECTED)}" }
        }
        return found
    }

    private fun searchApi(bytes: ByteArray, accepts: (String) -> Boolean): List<FoundShare> {
        val root = parseResponse(bytes, config.format, json) ?: return emptyList()
        return root.selectByPath(config.itemsPath).flatMap { item ->
            val title = item.stringByPath(config.titlePath).orEmpty()
            if (!accepts(title)) return@flatMap emptyList()
            config.linkPaths
                .flatMap { path -> item.selectByPath(path).mapNotNull { it.asStringOrNull() } }
                .flatMap { text -> links.extract(text) }
                .map { link -> FoundShare(link.shareId, link.passcode, title) }
        }.distinctBy { it.shareId }
    }

    /** 搜索结果是网页: 打开剧名对得上的详情页, 取出页面里的分享链接. */
    private suspend fun searchPages(url: String, bytes: ByteArray, accepts: (String) -> Boolean): List<FoundShare> {
        val selector = QueryParser.parseSelectorOrNull(config.detailLinkSelector) ?: return emptyList()
        val html = bytes.decodeToString()
        val pageLinks = Html.parse(html, url).select(selector)
            .map { link -> link.attr("abs:href") to link.attr("title").ifBlank { link.text() }.trim() }
        val pages = pageLinks
            .filter { (href, title) -> href.startsWith("http") && accepts(title) }
            .distinctBy { (href, _) -> href }
            .take(MAX_DETAIL_PAGES)
        logger.info {
            val title = TITLE_TAG.find(html)?.groupValues?.get(1)?.trim()?.take(40)
            "Share search page 「$title」: ${pageLinks.size} links ${pageLinks.take(3)}, opening ${pages.size}"
        }
        val searchHost = DriveShareHostBackoff.hostOf(url)
        return pages.flatMap { (href, title) ->
            // 详情页出错只跳过这一页 (搜索页回了, 站点在). 详情页在别的站上、那个站挂了的退避 (见 [DriveShareHostBackoff]): 冷着的不打;
            // 打不通的记一次 (搜索页回了 = 网没断); 回了清零. 同一个站上的详情页偶尔出错不记
            val host = DriveShareHostBackoff.hostOf(href)?.takeIf { it != searchHost }
            if (host != null && hostBackoff.cooling(host)) {
                logger.info { "Share search: skipping $href, its site is cooling down" }
                return@flatMap emptyList()
            }
            val page = try {
                fetch(href).also { if (host != null) hostBackoff.answered(host) }
            } catch (e: ShareSiteUnavailableException) {
                if (host != null) hostBackoff.failed(host)
                null
            } ?: return@flatMap emptyList()
            links.extract(page.decodeToString()).map { link -> FoundShare(link.shareId, link.passcode, title) }
        }.distinctBy { it.shareId }
    }

    private suspend fun matchShare(
        request: MediaFetchRequest,
        share: FoundShare,
        skipFolders: (List<String>) -> Set<String>,
        identity: TitleIdentity?,
    ): List<DriveShareMatch> {
        val videos = try {
            reader.read(share.shareId, share.passcode, skipFolders).videos
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudDriveShareUnavailableException) {
            logger.info { "Share ${share.shareId} unavailable: ${e.message}" }
            return emptyList()
        } catch (e: Throwable) {
            logger.warn(e) { "Failed to read share ${share.shareId}" }
            return emptyList()
        }
        return reader.match(request, share, videos, identity)
    }

    // endregion

    internal companion object {
        private val logger = logger<DriveShareSearchEngine>()

        private const val SHARE_CONCURRENCY = 2

        /** 日志里列几个被当成别的作品去掉的标题 */
        private const val LOGGED_REJECTED = 3

        /** 条目名搜完还没覆盖每一集时, 最多再按副标题、系列名、别的叫法搜几次 */
        private const val MAX_WIDER_SEARCHES = 3

        /** 搜索结果是网页时, 最多打开几个详情页. */
        private const val MAX_DETAIL_PAGES = 3

        /** 站点本身连着出错几次就不再换词搜 (见 [searchSites]) */
        private const val MAX_SITE_FAILURES = 2

        private val PAGE_SEARCH_INTERVAL = 3.5.seconds

        /**
         * 固定分享的文件夹列表多久内直接用: 合集更新不频繁, 每次查询都重列几十个文件夹太慢. 过了这么久, 旧列表只在对上的文件夹
         * 还读得出这一部时用 (见 [searchFixedShares]), 否则重列. 默认 6 小时, 调试开关 [DevSwitches.driveShareIndexTtlHours] 可调.
         */
        private val SHARE_INDEX_TTL get() = DevSwitches.driveShareIndexTtlHours.value.toDouble().hours

        /** 一个固定分享最多记多少个文件夹, 往下最多列几层. */
        private const val MAX_INDEXED_FOLDERS = 3000
        private const val MAX_INDEX_DEPTH = 4

        /** 固定分享里一次最多打开几个对上的文件夹. */
        private const val MAX_FIXED_FOLDERS = 6

        /** 固定分享按名字搜文件夹: 每个分享最多试几个名字, 各分享一起最多同时发几个搜索请求. */
        private const val MAX_FOLDER_SEARCH_NAMES = 3
        private const val FOLDER_SEARCH_CONCURRENCY = 16

        /** 过期的固定分享索引搜完多久才在后台重列: 不和开播抢网络. */
        private val INDEX_REFRESH_DELAY = 1.minutes

        private val TITLE_TAG = Regex("""<title>([\s\S]*?)</title>""")

        /** 合集文件夹名前面的序号与画质标记 (`A 4k 番名`). */
        private val FOLDER_LEADING_TAGS = Regex("""^(?:\s*(?:[A-Za-z0-9]|[248]k|\d{3,4}p)\s+)+""", RegexOption.IGNORE_CASE)

        private val WORD_SEPARATOR = Regex("""[\s\[\]【】()（）\-_.·・/!！:：,，]+""")

        /** 合集里的文件夹名去掉前面的序号与画质标记后归一化, 用来认「完全同名」. */
        fun folderTitle(folderName: String): String = TitleForms.compact(FOLDER_LEADING_TAGS.replace(folderName, ""))

        /**
         * 合集里的文件夹是不是这个番: 番名不短时同 [titleMatches]; 短的 (不到 4 个字, 如「日常」「Air」) 只认整个词,
         * 免得对上「男子高中生的日常」「Fairy Tail」.
         */
        fun folderMatches(folderName: String, normalizedKeyword: String): Boolean {
            if (normalizedKeyword.length >= 4) return titleMatches(folderName, normalizedKeyword)
            return folderTitle(folderName) == normalizedKeyword ||
                    WORD_SEPARATOR.split(folderName).any { TitleForms.compact(it) == normalizedKeyword }
        }

        /**
         * 站点上的剧名 (或分享里的文件夹名) 是不是这个关键词对应的番: 归一化后互相包含即可
         * (剧名常带「第二季」「4k」之类, 关键词是主标题).
         */
        fun titleMatches(title: String, normalizedKeyword: String): Boolean {
            if (normalizedKeyword.length < 2) return false
            val normalizedTitle = TitleForms.compact(title)
            if (normalizedTitle.contains(normalizedKeyword)) return true
            val base = TitleForms.compact(TitleForms.mainTitle(title))
            return base.length >= 2 && normalizedKeyword.contains(base)
        }

        /**
         * 站点搜到的分享按站点剧名写的季排先后 (同一档保持站点的顺序): 写了 [season] 的在前, 没写季的居中, 只写了别的季的最后.
         * 按系列名搜时前几季的分享常排在前面, 只打开前几个的话本季的分享轮不到. 只排序不去掉: 写着「第二季」的分享里常连第一季一起放.
         */
        fun bySeason(shares: Collection<FoundShare>, season: Int): List<FoundShare> =
            shares.sortedBy { share ->
                val declared = DriveNameParser.declaredSeasons(share.siteTitle)
                when {
                    season in declared -> 0
                    declared.isEmpty() -> 1
                    else -> 2
                }
            }
    }
}

/**
 * 找别人分享的网盘链接: 去哪找由配置给出 (见 [DriveShareSearchConfig]), 一个配置就是一个数据源.
 *
 * 查询时只读地打开分享、列出文件 (不需要登录); 播放时把那一集转存到用户自己的网盘再取地址, 所以没登录这个网盘时什么也不给 (不算失败).
 */
class CloudDriveShareSearchMediaSource(
    override val mediaSourceId: String,
    private val arguments: CloudDriveShareSearchArguments,
    private val client: ScopedHttpClient,
    private val registry: CloudDriveRegistry,
) : MediaSource, SelfLimitedMediaSource {
    internal val driveId: String get() = arguments.drive

    companion object {
        val FactoryId = FactoryId("cloud-drive-share-search")

        val INFO = MediaSourceInfo(
            displayName = "网盘分享搜索",
            description = "从整理好的网盘分享合集或站点的搜索接口里找别人分享的网盘链接, 播放时转存到自己的网盘",
        )

        private val logger = logger<CloudDriveShareSearchMediaSource>()
    }

    private val engineLock = Mutex()
    private var engine: Pair<CloudDriveService, DriveShareSearchEngine>? = null

    /** 网盘没有配置时为 null. 网盘的协议更新后 (分享链接的格式可能变了) 重建. */
    private suspend fun engine(): Pair<CloudDriveService, DriveShareSearchEngine>? {
        val drive = registry.awaitService(arguments.drive) ?: return null
        return engineLock.withLock {
            engine?.takeIf { it.first === drive && it.second.links === drive.shareLinks }
                ?: Pair(
                    drive,
                    DriveShareSearchEngine(
                        arguments.config, drive.shareSearchBrowser, drive.shareLinks, drive.episodeNumbering,
                        identities = drive.identities,
                        folderShares = drive.shareBrowser,
                        indexStore = registry.shareIndexStore,
                        fetch = ::fetchBytes,
                    ),
                ).also { engine = it }
        }
    }

    override val kind: MediaSourceKind get() = MediaSourceKind.WEB
    override val location: MediaSourceLocation get() = MediaSourceLocation.Online

    override val info: MediaSourceInfo = MediaSourceInfo(
        displayName = arguments.name,
        description = arguments.description.takeIf { it.isNotBlank() },
        iconUrl = arguments.iconUrl.takeIf { it.isNotBlank() },
    )

    override suspend fun checkConnection(): ConnectionStatus {
        val (drive, engine) = engine() ?: return ConnectionStatus.FAILED
        if (!drive.account.first().isLoggedIn || !engine.isConfigured) return ConnectionStatus.FAILED
        val url = TextTemplate.expand(arguments.config.searchUrl, mapOf("keyword" to "test")) { true }
        if (url.isBlank()) return ConnectionStatus.SUCCESS
        return try {
            if (fetchBytes(url) != null) ConnectionStatus.SUCCESS else ConnectionStatus.FAILED
        } catch (e: ShareSiteUnavailableException) {
            ConnectionStatus.FAILED
        }
    }

    /**
     * 条目的播放线索是这个源给出的分享文件夹时 (见 [me.him188.ani.app.domain.media.continuation.DriveShareLineage]) 先只列它,
     * 有要的这一集就不再去查别处 (追番时第二集起只列一个文件夹); 没有 (新的一集还没更新、线索失效) 时照常查.
     */
    override suspend fun fetch(query: MediaFetchRequest): SizedSource<MediaMatch> {
        PlayTimeline.mark("share_fetch", arguments.name)
        val (drive, engine) = engine() ?: run {
            logger.warn { "${arguments.name}: cloud drive ${arguments.drive} is not configured" }
            return SinglePagePagedSource { emptyList<MediaMatch>().asFlow() }
        }
        // 订阅下发后每个用户都有这个源; 没登录网盘就播不了 (要转存): 报「未登录」, 选源面板据此给扫码登录 (见 CloudDriveLoginRequired)
        if (!drive.account.first().isLoggedIn) throw CloudDriveAuthException(driveId = drive.driveId)
        val subjectName = CloudDriveMediaSource.subjectNameOf(query)
        val subjectId = query.subjectId.toIntOrNull()
        // 每认出一个分享的剧集就交给选源 (见 DriveShareSearchEngine.searchInBatches), 一个分享一批 (见 BatchedSizedSource);
        // 自动选源等这个源查完才从里面挑. 不用 SinglePagePagedSource: 它把整个 flow 收完才给第一页
        val finishedState = MutableStateFlow(false)
        val totalSizeState = MutableStateFlow<Int?>(null)
        return batchedSizedSource(
            channelFlow {
                PlayTimeline.mark("share_collect", arguments.name)
                val seen = HashSet<String>()
                suspend fun deliver(matches: List<DriveShareMatch>) {
                    val fresh = matches.filter { seen.add("${it.share.shareId}/${it.file.fid}") }
                    if (fresh.isEmpty()) return
                    drive.noteShareMatches(fresh)
                    send(fresh.map { MediaMatch(it.toShareMedia(drive.placeholders, mediaSourceId, arguments.name, subjectName), MatchKind.FUZZY) })
                }
                val onLineage = subjectId?.let { drive.lineageShareOf(it, mediaSourceId) }?.let { engine.matchFolder(query, it) }.orEmpty()
                deliver(onLineage)
                if (onLineage.any { it.isEpisodeOf(query) }) {
                    logger.info { "${arguments.name}: episode ${query.episodeSort} of subject ${query.subjectId} is in the lineage share, skipping search" }
                } else {
                    try {
                        engine.searchInBatches(query).collect { deliver(it) }
                    } catch (e: ShareSiteUnavailableException) {
                        // 搜索站整次都没回过: 什么都没交出时这个源查不成 (选源显示查不成, 不是没有); 播放线索里的分享给了的照用
                        if (seen.isEmpty()) throw e
                        logger.info { "${arguments.name}: the site did not answer, keeping ${seen.size} episodes from the lineage share" }
                    }
                }
                totalSizeState.value = seen.size
                finishedState.value = true
            },
            finishedState,
            totalSizeState,
        )
    }

    /**
     * 播放线索里的分享文件夹 [location] 对得上的剧集做成资源 (切集时候选里没有、直接去取, 见 [DriveEpisodeContinuation]).
     * 线索作废时为 null (见 [DriveShareSearchEngine.matchFolder]); 网盘没配置或没登录时为空.
     */
    internal suspend fun lineageMatches(request: MediaFetchRequest, location: DriveShareLocation): List<Media>? {
        val (drive, engine) = engine() ?: return emptyList()
        if (!drive.account.first().isLoggedIn) return emptyList()
        val matches = engine.matchFolder(request, location) ?: return null
        drive.noteShareMatches(matches)
        val subjectName = CloudDriveMediaSource.subjectNameOf(request)
        return matches.map { it.toShareMedia(drive.placeholders, mediaSourceId, arguments.name, subjectName) }
    }

    private suspend fun fetchBytes(url: String): ByteArray? = try {
        val userAgent = sourceRequestUserAgent(arguments.config.userAgent)
        client.use {
            get(url) {
                overrideUserAgent(userAgent)
                // 请求头 Accept 里有 json 时苹果 CMS (ThinkPHP) 按 JSON 请求渲染网页, 搜索结果页是坏的
                if (arguments.config.detailLinkSelector.isNotBlank()) exclude(ContentType.Application.Json)
                // 苹果 CMS 按会话 Cookie 限制两次搜索的间隔 (常见 3~6 秒, 被挡时回「系统提示」页), 换词、连通测试紧接着搜索都会撞上;
                // 找分享只读公开页面与接口, 不需要会话
                withoutCookies()
            }.readRawBytes()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: ResponseException) {
        // 异常消息里带着整个出错页面, 只记状态码
        logger.warn { "Request failed: $url: HTTP ${e.response.status.value}" }
        if (e.response.status.value >= 500) throw ShareSiteUnavailableException(url, e) else null
    } catch (e: IOException) {
        // 连不上、连接被重置、超时
        logger.warn { "Request failed: $url: $e" }
        throw ShareSiteUnavailableException(url, e)
    } catch (e: Exception) {
        logger.warn { "Request failed: $url: $e" }
        null
    }

    class Factory(
        private val registry: CloudDriveRegistry,
    ) : MediaSourceFactory {
        override val factoryId: FactoryId get() = FactoryId
        override val allowMultipleInstances: Boolean get() = true
        override val info: MediaSourceInfo get() = INFO

        override fun create(
            mediaSourceId: String,
            config: MediaSourceConfig,
            client: ScopedHttpClient,
        ): MediaSource {
            val arguments = runCatching { config.deserializeArgumentsOrNull(CloudDriveShareSearchArguments.serializer()) }.getOrNull()
                ?: CloudDriveShareSearchArguments(name = INFO.displayName, drive = "")
            return CloudDriveShareSearchMediaSource(mediaSourceId, arguments, client, registry)
        }
    }
}
