/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.him188.ani.app.data.repository.media.ManualBrowseMemory
import me.him188.ani.app.domain.mediasource.instance.GetMediaSourceInstancesUseCase
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.app.domain.mediasource.web.BlockReason
import me.him188.ani.app.domain.mediasource.web.BlockedException
import me.him188.ani.app.domain.mediasource.web.captcha.WebSessionManager
import me.him188.ani.app.domain.tvremote.TvRemotePageFields
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowseState
import me.him188.ani.datasources.api.source.BrowseChannel
import me.him188.ani.datasources.api.source.BrowseEpisode
import me.him188.ani.datasources.api.source.BrowseSubject
import me.him188.ani.datasources.api.source.MediaSource
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.mp.KoinPlatform
import kotlin.time.Duration.Companion.seconds

/**
 * 手机遥控模式的「手动查找」(手机上同本机的手动查找页, 数据源是这台电视的, 见 docs/contributing/code/tv-remote.md「选择数据源」):
 * 能浏览的源 ([PATH_SOURCES])、在一个源上搜 ([PATH_SEARCH])、打开搜到的条目看线路与剧集 ([PATH_BROWSE])、点一集让电视播 ([PATH_PLAY]),
 * 「记住选择」开关 ([PATH_REMEMBER]). 同电视自己的手动查找页 (`EpisodeViewModel.manualBrowseState`): 默认选哪个源、记不记住、播的时候
 * 照它的规矩. 网页版控制台没有这一项.
 */
internal object RemotePhoneManualBrowse {
    const val PATH_SOURCES = "api/player/manual/sources"
    const val PATH_SEARCH = "api/player/manual/search"
    const val PATH_BROWSE = "api/player/manual/browse"
    const val PATH_PLAY = "api/player/manual/play"
    const val PATH_REMEMBER = "api/player/manual/remember"

    private const val PREFIX = "api/player/manual/"

    private val logger = logger<RemotePhoneManualBrowse>()
    private val json = Json { ignoreUnknownKeys = true }
    private val subjects = ListSerializer(BrowseSubject.serializer())
    private val channels = ListSerializer(BrowseChannel.serializer())

    private val instances: GetMediaSourceInstancesUseCase get() = KoinPlatform.getKoin().get()
    private val webSessionManager: WebSessionManager get() = KoinPlatform.getKoin().get()

    fun handles(path: String): Boolean = path.startsWith(PREFIX)

    /** 处理 [PREFIX] 下的请求; 路径或方法不认识返回 null. */
    fun handle(player: RemotePlayerHandle?, request: LanHttpRequest, scope: CoroutineScope): JsonObject? {
        val get = request.method == "GET" || request.method == "HEAD"
        val post = request.method == "POST"
        return when {
            request.path == PATH_SOURCES && get -> sources(player)
            request.path == PATH_SEARCH && post -> search(request, scope)
            request.path == PATH_BROWSE && post -> browse(request, scope)
            request.path == PATH_PLAY && post -> play(player, request)
            request.path == PATH_REMEMBER && post -> remember(player, request)
            else -> null
        }
    }

    /**
     * 能浏览的源 (`sources`: `id` 实例 id、`sourceId`、`name`), 默认选哪个 (`selected` 实例 id, 同电视手动查找页: 记住的源 / 偏好的在线源 / 第一个),
     * 「记住选择」开没开 (`remember`).
     */
    private fun sources(handle: RemotePlayerHandle?): JsonObject {
        handle ?: return result(false, tr("电视当前不在播放页"))
        return sourcesOf(handle.vm.manualBrowseState)
    }

    /** [state] 的源, 写法见 [sources]; 下载页加下载时也用它 (见 RemotePhoneDownloads), 那里没有「记住选择」 */
    fun sourcesOf(state: ManualBrowseState?): JsonObject {
        val presentation = runBlocking {
            withTimeoutOrNull(LOAD_WAIT) { state?.presentationFlow?.first { !it.isPlaceholder } }
        } ?: return result(false, tr("数据源还在加载，请稍后再试"))
        return buildJsonObject {
            put("ok", true)
            put("message", "")
            putJsonArray("sources") {
                for (source in presentation.sources) addJsonObject {
                    put("id", source.instanceId)
                    put("sourceId", source.mediaSourceId)
                    put("name", source.info.displayName)
                }
            }
            presentation.selectedSourceId?.let { put("selected", it) }
            put("remember", presentation.rememberSelection)
        }
    }

    /** 在源 `id` 上搜 `q`, 回 `subjects` */
    private fun search(request: LanHttpRequest, scope: CoroutineScope): JsonObject {
        val fields = request.formFields()
        val instance = instance(fields["id"]) ?: return result(false, tr("无效的数据源"))
        val keyword = fields["q"].orEmpty().trim().ifEmpty { return result(false, tr("请输入关键词")) }
        return browsing(instance, scope) { source ->
            val found = source.searchSubjects(keyword)
            logger.info { "Phone manual search on ${instance.mediaSourceId}: ${found.size} results" }
            ok { put("subjects", json.encodeToJsonElement(subjects, found)) }
        }
    }

    /** 打开源 `id` 上搜到的条目 `subject` (JSON), 回 `channels` */
    private fun browse(request: LanHttpRequest, scope: CoroutineScope): JsonObject {
        val fields = request.formFields()
        val instance = instance(fields["id"]) ?: return result(false, tr("无效的数据源"))
        val subject = decode(fields["subject"], BrowseSubject.serializer()) ?: return result(false, tr("无效的条目"))
        return browsing(instance, scope) { source ->
            ok { put("channels", json.encodeToJsonElement(channels, source.browseSubject(subject))) }
        }
    }

    /**
     * 把源 `id` 上条目 `subject` 线路 `channel` (没有线路时不带) 的一集 `episode` 当作电视此刻这一集播 (同电视手动查找页点一集).
     * `remember` = 1 时照「记住选择」记下 (之后每集按位置自动选), 要带 `channelIndex` 与 `episodeIndex`; 否则只播这一集.
     */
    private fun play(handle: RemotePlayerHandle?, request: LanHttpRequest): JsonObject {
        handle ?: return result(false, tr("电视当前不在播放页"))
        val sort = handle.page?.fetchRequest?.episodeSort ?: return result(false, tr("数据源还在加载，请稍后再试"))
        val fields = request.formFields()
        if (!RemotePhonePage.matches(handle, fields)) return result(false, tr("电视上播的已经不是这一集，没有换成这个资源"))
        val episodeId = handle.currentEpisodeId
        val instance = instance(fields["id"]) ?: return result(false, tr("无效的数据源"))
        val subject = decode(fields["subject"], BrowseSubject.serializer()) ?: return result(false, tr("无效的条目"))
        val episode = decode(fields["episode"], BrowseEpisode.serializer()) ?: return result(false, tr("无效的剧集"))
        val channel = fields["channel"]
        val media = try {
            instance.source.createMedia(subject, channel, episode, sort)
        } catch (e: Exception) {
            logger.warn(e) { "Phone manual browse: createMedia failed for ${instance.mediaSourceId}" }
            return result(false, tr("无法打开这一集，请选择其他资源"))
        }
        val memory = if (fields["remember"] == "1") {
            ManualBrowseMemory(
                mediaSourceId = instance.mediaSourceId,
                subject = subject,
                channelIndex = fields["channelIndex"]?.toIntOrNull() ?: 0,
                channelName = channel,
                episodeIndex = fields["episodeIndex"]?.toIntOrNull() ?: 0,
                playedAsSort = sort,
            )
        } else {
            null
        }
        logger.info { "Phone manual browse: playing ${instance.mediaSourceId} as episode $sort, remember=${memory != null}" }
        // 在播放页的主线程上换, 换完 (或发现电视已经换了集没换) 才回手机
        val switched = CompletableDeferred<Boolean>()
        handle.runOnUi {
            // 排到主线程的这一会儿电视换了集: 不往别的集上记
            if (handle.currentEpisodeId != episodeId) {
                logger.info { "Phone manual browse: the TV moved off episode $episodeId before switching, leaving it" }
                switched.complete(false)
                return@runOnUi
            }
            handle.vm.playBrowsedMedia(media, memory)
            switched.complete(true)
        }
        // 等不到 (播放页正在退出) 照已交给播放页算
        val done = runBlocking { withTimeoutOrNull(SWITCH_WAIT) { switched.await() } }
        if (done == false) return result(false, tr("电视上播的已经不是这一集，没有换成这个资源"))
        return result(true, "")
    }

    /** 「记住选择」(`remember` = 1 / 0), 同电视手动查找页上那个开关 (关掉也忘了这部番已有的记忆) */
    private fun remember(handle: RemotePlayerHandle?, request: LanHttpRequest): JsonObject {
        handle ?: return result(false, tr("电视当前不在播放页"))
        val fields = request.formFields()
        if (!RemotePhonePage.matches(handle, fields)) return result(false, tr("电视上播的已经不是这一集，没有改「记住选择」"))
        handle.vm.manualBrowseState.setRememberSelection(fields["remember"] == "1")
        return result(true, "")
    }

    /**
     * 在源上发一个请求 (最多等 [REQUEST_TIMEOUT], 手机那边等得更久). 要人机验证时在电视上打开验证页 (同电视手动查找页),
     * 回一句让用户在电视上做完再试.
     */
    private fun browsing(instance: MediaSourceInstance, scope: CoroutineScope, block: suspend (MediaSource) -> JsonObject): JsonObject =
        runBlocking(Dispatchers.IO) {
            try {
                withTimeout(REQUEST_TIMEOUT) { block(instance.source) }
            } catch (e: TimeoutCancellationException) {
                result(false, tr("数据源没有响应，请稍后重试"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: BlockedException) {
                if (e.reason is BlockReason.Captcha && webSessionManager.isInteractiveSupported) {
                    scope.launch { webSessionManager.solve(e.request, interactive = true) }
                    result(false, tr("已在电视上打开验证页，请在电视上完成后重试"))
                } else {
                    result(false, tr("请求被数据源拦截，请稍后重试"))
                }
            } catch (e: Exception) {
                logger.warn(e) { "Phone manual browse request failed on ${instance.mediaSourceId}" }
                result(false, tr("查找失败，请稍后重试"))
            }
        }

    fun instance(id: String?): MediaSourceInstance? {
        id ?: return null
        return runBlocking { instances().first() }
            .firstOrNull { it.instanceId == id && it.isEnabled && it.source.supportsBrowsing }
    }

    private fun <T> decode(text: String?, serializer: KSerializer<T>): T? =
        text?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }

    private inline fun ok(block: JsonObjectBuilder.() -> Unit): JsonObject = buildJsonObject {
        put("ok", true)
        put("message", "")
        block()
    }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }

    /** 等电视的手动查找页算出默认的源 (要读这部番记住的源与偏好的源) */
    private val LOAD_WAIT = 5.seconds

    /** 一次搜索 / 打开条目最多等多久; 手机那边等 60 秒 (TvRemoteConsole.SLOW_TIMEOUT) */
    private val REQUEST_TIMEOUT = 45.seconds

    /** 点一集后等播放页在主线程上换好多久再回手机 */
    private val SWITCH_WAIT = 5.seconds
}

/**
 * 手机遥控时发来的「手机播放页是哪部番的哪一集」(`pageSubject` / `pageEpisode`, 手机那边见 app-data 的 TvRemotePlayer.pageFields),
 * 跟着会让电视记下东西的操作一起来: 手动查找点一集与「记住选择」(RemotePhoneManualBrowse)、从网盘挑 (RemoteCloudDrivePicks)、网盘分享 (RemoteCloudDriveShares)。
 *
 * 两边一时对不上时 (手机叫电视换了番、电视还没换过去; 打开面板后电视换了集) 手机上点的是给手机那一集的, 不往电视此刻这一部上记。
 * 按真实的番与剧集编号比 (搜索用的集号能在控制台上改, 不拿它比)。没带这两项的 (网页控制台、还不知道是哪一集的手机) 不核对。
 */
internal object RemotePhonePage {
    private val logger = logger<RemotePhonePage>()

    fun episodeId(fields: Map<String, String>): Int? = fields[TvRemotePageFields.EPISODE]?.toIntOrNull()

    /** 电视的播放页 [handle] 是不是手机那一页 ([fields] 是请求的表单); 不是时记一行 */
    fun matches(handle: RemotePlayerHandle?, fields: Map<String, String>): Boolean {
        handle ?: return true
        val subject = fields[TvRemotePageFields.SUBJECT]?.toIntOrNull() ?: return true
        val episode = episodeId(fields)
        val ok = handle.vm.subjectId == subject && (episode == null || handle.currentEpisodeId == episode)
        if (!ok) {
            logger.info { "The phone is on subject $subject episode $episode, the TV on ${handle.vm.subjectId} episode ${handle.currentEpisodeId}: refusing" }
        }
        return ok
    }
}
