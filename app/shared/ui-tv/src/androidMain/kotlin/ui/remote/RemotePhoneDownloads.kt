/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(UnsafeOriginalMediaAccess::class)

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.app.domain.media.cache.CachePlayRequests
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.fetch.MediaSourceResultsFilterer
import me.him188.ani.app.domain.media.fetch.restartSources
import me.him188.ani.app.domain.media.selector.UnsafeOriginalMediaAccess
import me.him188.ani.app.domain.mediasource.web.captcha.SolveOutcome
import me.him188.ani.app.domain.mediasource.web.captcha.WebSessionManager
import me.him188.ani.app.ui.download.subject.DownloadMediaPickerState
import me.him188.ani.app.ui.download.subject.selectBrowsed
import me.him188.ani.app.ui.download.subjectDownloadsPresenterFactory
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.mediafetch.MediaSourceResultListPresenter
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowsePick
import me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteDownloads
import me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteDownloadsCodec
import me.him188.ani.datasources.api.source.BrowseChannel
import me.him188.ani.datasources.api.source.BrowseSubject
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.utils.coroutines.childScope
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.mp.KoinPlatform
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 手机投屏时的下载页 (手机那边见 ui-tv commonMain 的 TvRemoteDownloadsPage, 设计见 docs/contributing/code/tv-remote.md「电视上的下载」):
 * 手机每开一页 ([FIELD_CLIENT] 区分), 这里就有一份同电视下载页一样的状态机 ([Session], 即 SubjectDownloadsPresenter),
 * 手机读它的界面状态 ([PREFIX]), 操作也交给它, 所以加下载、挑资源、选集、暂停、删除的规矩与电视上那一页相同.
 *
 * - 不依赖电视的播放页与前台界面; 只有人机验证 ([PATH_CAPTCHA]) 要在电视上做, 先把 Izuko 叫回前台.
 * - 手机离开那一页 ([PATH_CLOSE]) 或 [SESSION_IDLE] 没来读就关: 等着挑的那次请求取消, 已经选定的照常建完.
 * - 挑资源时搜、打开条目走 [RemotePhoneManualBrowse] 的接口 (与播放页无关), 这里只给能浏览的源与点一集.
 */
internal object RemotePhoneDownloads {
    private const val PREFIX = "api/phone/downloads"
    const val PATH_CAPTCHA = "$PREFIX/captcha"
    private const val PATH_CLOSE = "$PREFIX/close"
    private const val PATH_MANUAL_SOURCES = "$PREFIX/manual/sources"
    private const val PATH_MANUAL_PLAY = "$PREFIX/manual/play"

    /** 手机那一页的编号 (随机), 同一台手机重开一页是新的 */
    private const val FIELD_CLIENT = "client"
    private const val FIELD_SUBJECT = "subject"

    private val logger = logger<RemotePhoneDownloads>()
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineName("RemotePhoneDownloads"))
    private val sourceManager: MediaSourceManager get() = KoinPlatform.getKoin().get()
    private val webSessionManager: WebSessionManager get() = KoinPlatform.getKoin().get()

    private val sessions = LinkedHashMap<String, Session>()
    private val sweeping = AtomicBoolean(false)

    /** 等着挑资源的那一集: 候选、各数据源查得怎样、此刻的查询条件. 与状态机给的 [state] 同寿命. */
    private class Picker(val state: DownloadMediaPickerState, session: Session) {
        private val scope = session.scope.childScope()
        private val results = MediaSourceResultListPresenter(
            MediaSourceResultsFilterer(flowOf(state.fetchSession.mediaSourceResults), session.presenter.selectorSettings, scope)
                .filteredSourceResults,
            includedMediaFlow = state.selector.filteredCandidatesMedia,
        ).presentationFlow.stateIn(scope, SharingStarted.Eagerly, emptyList())
        val candidates = state.selector.filteredCandidates.stateIn(scope, SharingStarted.Eagerly, emptyList())
        val request: StateFlow<MediaFetchRequest?> = state.fetchSession.latestRequest.stateIn(scope, SharingStarted.Eagerly, null)
        private val cache = RemoteSourcesResponseCache()

        /** 同选源面板 (RemotePhonePlayback.sources): 手机手上的 [knownVersion] 没变时只回 `same` */
        fun response(knownVersion: String?): JsonObject {
            val sources = cache.response(null, candidates.value, selected = null, sources = results.value, fullSearch = null)
            val request = request.value
            val version = "${(sources["v"] as? JsonPrimitive)?.content}-${request.hashCode()}"
            if (version == knownVersion) return buildJsonObject {
                put("v", version)
                put("same", true)
            }
            return JsonObject(TvRemoteDownloadsCodec.encodePicker(sources, request) + ("v" to JsonPrimitive(version)))
        }

        fun close() = scope.cancel()
    }

    private class Session(val subjectId: Int) {
        val scope = CoroutineScope(SupervisorJob(RemotePhoneDownloads.scope.coroutineContext[Job]) + Dispatchers.Default)
        val presenter = subjectDownloadsPresenterFactory(KoinPlatform.getKoin()).create(subjectId, scope)

        @Volatile
        var lastAccess = System.currentTimeMillis()
        private var picker: Picker? = null

        init {
            // 状态有人看才更新; 手机是隔一会儿来读一次
            presenter.uiState.launchIn(scope)
            presenter.requestDialogs.launchIn(scope)
        }

        @Synchronized
        fun picker(): Picker? {
            val state = presenter.requestDialogs.value?.selection
            if (picker?.state !== state) {
                picker?.close()
                picker = state?.let { Picker(it, this) }
            }
            return picker
        }

        fun close() {
            presenter.close()
            scope.cancel()
        }
    }

    fun handles(path: String): Boolean = path == PREFIX || path.startsWith("$PREFIX/")

    /** 处理 [PREFIX] 下的请求; 路径或方法不认识返回 null. */
    fun handle(request: LanHttpRequest): JsonObject? {
        if (request.method != "POST") return null
        val fields = request.formFields()
        val client = fields[FIELD_CLIENT].orEmpty()
        if (request.path == PATH_CLOSE) {
            close(client)
            return result(true, "")
        }
        val subjectId = fields[FIELD_SUBJECT]?.toIntOrNull() ?: return result(false, tr("无效的条目"))
        return runCatching {
            val session = session(client, subjectId)
            when (request.path) {
                PREFIX -> state(session, fields)
                PATH_CAPTCHA -> captcha(session, fields["id"])
                PATH_MANUAL_SOURCES -> session.picker()?.let { RemotePhoneManualBrowse.sourcesOf(it.state.manualBrowse) } ?: notPicking()
                PATH_MANUAL_PLAY -> playBrowsed(session, fields)
                else -> operate(session, request.path.removePrefix("$PREFIX/"), fields)
            }
        }.getOrElse {
            logger.warn(it) { "Phone downloads request failed: ${request.path}" }
            result(false, tr("操作失败：{0}", it.message ?: it::class.simpleName))
        }
    }

    // region 读

    private fun state(session: Session, fields: Map<String, String>): JsonObject {
        val state = session.presenter.uiState.value
        val dialog = session.presenter.requestDialogs.value
        val picker = session.picker()
        val body = TvRemoteDownloadsCodec.encode(
            TvRemoteDownloads(
                state = state,
                sourceNames = state.downloads.mapNotNullTo(LinkedHashSet()) { it.mediaSourceId }.associateWith(::sourceName),
                failedOperations = session.presenter.operationFailures.value,
                dialog = dialog?.let {
                    val episodes = it.episodePicker
                    val selection = it.selection
                    when {
                        it.failed -> TvRemoteDownloads.Dialog.Failed(it.rejection, it.unsupported)
                        episodes != null -> TvRemoteDownloads.Dialog.Episodes(episodes.episodeId, episodes.chosen, episodes.options)
                        selection != null -> TvRemoteDownloads.Dialog.Picking(selection.episodeId)
                        else -> null
                    }
                },
            ),
        )
        val version = body.toString().hashCode().toString()
        return buildJsonObject {
            put("ok", true)
            put("message", "")
            put("v", version)
            if (fields["v"] != version) put("state", body)
            picker?.let { put("picker", it.response(fields["pv"])) }
        }
    }

    private fun sourceName(mediaSourceId: String): String =
        runBlocking { withTimeoutOrNull(NAME_TIMEOUT) { sourceManager.infoFlowByMediaSourceId(mediaSourceId).first()?.displayName } } ?: mediaSourceId

    // endregion

    // region 操作

    private fun operate(session: Session, action: String, fields: Map<String, String>): JsonObject? {
        val presenter = session.presenter
        val ids = fields["ids"].orEmpty().lines().filterTo(HashSet()) { it.isNotEmpty() }
        when (action) {
            "request" -> {
                val episodeId = fields["episode"]?.toIntOrNull() ?: return result(false, tr("无效的剧集"))
                synchronized(session) { presenter.requestDownload(episodeId) }
            }

            "cancel" -> presenter.cancelRequest()
            "select" -> {
                val picker = session.picker() ?: return notPicking()
                val media = picker.candidates.value.firstOrNull { it.original.mediaId == fields["id"] }?.original
                    ?: return result(false, tr("列表中未找到此数据源，请刷新后重试"))
                presenter.selectMedia(picker.state.episodeId, media)
            }

            "confirm" -> presenter.confirmEpisodes(ids.mapNotNullTo(HashSet()) { it.toIntOrNull() })
            "back" -> presenter.backToMediaSelection()
            "pause" -> presenter.pauseDownloads(ids)
            "resume" -> presenter.resumeDownloads(ids)
            "delete" -> presenter.deleteDownloads(ids)
            "pause-all" -> presenter.pauseAll()
            "resume-all" -> presenter.resumeAll()
            // 手机接着让电视播这一集 (同电视自己的下载页点播放)
            "play" -> CachePlayRequests.mark(session.subjectId, fields["episode"]?.toIntOrNull() ?: return result(false, tr("无效的剧集")))
            "reload" -> presenter.reload()
            "dismiss" -> presenter.dismissOperationFailures()
            "refresh" -> (session.picker() ?: return notPicking()).state.fetchSession.restartSources(includeDisabled = false)
            "restart" -> {
                val picker = session.picker() ?: return notPicking()
                picker.state.fetchSession.mediaSourceResults.firstOrNull { it.instanceId == fields["id"] }?.restart()
                    ?: return result(false, tr("无效的数据源"))
            }

            "keywords" -> {
                val picker = session.picker() ?: return notPicking()
                val names = fields["names"].orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                val request = picker.request.value ?: return result(false, tr("数据源还在加载，请稍后再试"))
                if (names.isEmpty()) return result(false, tr("请输入关键词"))
                picker.state.fetchSession.setFetchRequest(request.copy(subjectNames = names))
            }

            else -> return null
        }
        logger.info { "Phone downloads: $action for subject ${session.subjectId}" }
        return result(true, "")
    }

    /** 让电视打开某个数据源的人机验证 (验证页开在电视上), 做完这个源重查 */
    private fun captcha(session: Session, instanceId: String?): JsonObject {
        val picker = session.picker() ?: return notPicking()
        val source = picker.state.fetchSession.mediaSourceResults.firstOrNull { it.instanceId == instanceId }
            ?: return result(false, tr("无效的数据源"))
        val request = (source.state.value as? MediaSourceFetchState.CaptchaRequired)?.request ?: return result(true, "")
        session.scope.launch {
            if (webSessionManager.solve(request, interactive = true) == SolveOutcome.Solved) source.restart()
        }
        return result(true, "")
    }

    /** 手动查找点了一集: 源 `id` 上条目 `subject` 线路 `channelJson` 的第 `episodeIndex` 项当作正在加的那一集 */
    private fun playBrowsed(session: Session, fields: Map<String, String>): JsonObject {
        val picker = session.picker() ?: return notPicking()
        val sort = picker.request.value?.episodeSort ?: return result(false, tr("数据源还在加载，请稍后再试"))
        val instance = RemotePhoneManualBrowse.instance(fields["id"]) ?: return result(false, tr("无效的数据源"))
        val subject = decode(fields["subjectJson"], BrowseSubject.serializer()) ?: return result(false, tr("无效的条目"))
        val channel = decode(fields["channelJson"], BrowseChannel.serializer()) ?: return result(false, tr("无效的剧集"))
        val index = fields["episodeIndex"]?.toIntOrNull() ?: return result(false, tr("无效的剧集"))
        val episode = channel.episodes.getOrNull(index) ?: return result(false, tr("无效的剧集"))
        val media = try {
            instance.source.createMedia(subject, channel.name, episode, sort)
        } catch (e: Exception) {
            logger.warn(e) { "Phone downloads: createMedia failed for ${instance.mediaSourceId}" }
            return result(false, tr("无法打开这一集，请选择其他资源"))
        }
        val pick = ManualBrowsePick(media, instance.source, subject, channel, index, sort)
        runBlocking { session.presenter.selectBrowsed(picker.state.episodeId, picker.state.fetchSession, pick) }
        return result(true, "")
    }

    // endregion

    // region 会话

    private fun session(client: String, subjectId: Int): Session {
        // 手机开着这一页 = 多半要加下载: 先把 BT 服务热起来
        RemoteCache.keepServiceWarm()
        val session = synchronized(sessions) {
            val existing = sessions[client]
            if (existing != null && existing.subjectId == subjectId) {
                existing
            } else {
                existing?.close()
                logger.info { "Phone opened the downloads of subject $subjectId" }
                Session(subjectId).also { sessions[client] = it }
            }
        }
        session.lastAccess = System.currentTimeMillis()
        sweepWhileOpen()
        return session
    }

    private fun close(client: String) {
        synchronized(sessions) { sessions.remove(client) }?.close()
    }

    private fun sweepWhileOpen() {
        if (!sweeping.compareAndSet(false, true)) return
        scope.launch {
            while (true) {
                delay(SWEEP_INTERVAL)
                val idleBefore = System.currentTimeMillis() - SESSION_IDLE.inWholeMilliseconds
                synchronized(sessions) {
                    sessions.values.removeAll { session ->
                        (session.lastAccess < idleBefore).also { if (it) session.close() }
                    }
                    if (sessions.isEmpty()) {
                        sweeping.set(false)
                        return@launch
                    }
                }
            }
        }
    }

    // endregion

    private fun notPicking() = result(false, tr("这一集的资源选择已结束，请重新点「下载」"))

    private fun <T> decode(text: String?, serializer: KSerializer<T>): T? =
        text?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }

    private val SESSION_IDLE = 3.minutes
    private val SWEEP_INTERVAL = 15.seconds
    private val NAME_TIMEOUT = 2.seconds
}
