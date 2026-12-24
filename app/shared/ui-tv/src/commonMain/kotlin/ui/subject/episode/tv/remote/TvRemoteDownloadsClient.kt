/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.domain.mediasource.web.captcha.WebSessionManager
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.ui.foundation.AbstractViewModel
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowseTarget
import me.him188.ani.datasources.api.source.BrowseChannel
import me.him188.ani.datasources.api.source.BrowseSubject
import org.koin.mp.KoinPlatform
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds

/**
 * 投屏时下载页的数据与操作: 电视上有一份同它自己的下载页一样的状态机 (见 ui-tv androidMain 的 RemotePhoneDownloads), 这里隔一会儿读一次它的界面状态
 * ([poll]), 操作发给它 ([send]) 后马上再读. 每开一页是新的 [client], 离开时让电视关掉那一份 ([onCleared]).
 */
internal class TvRemoteDownloadsClient(
    val console: TvRemoteConsole,
    private val subjectId: Int,
) : AbstractViewModel() {
    enum class Status {
        LOADING,
        READY,

        /** 连不上电视 (还没读到过, 或接连几次读不到) */
        UNREACHABLE,

        /** 电视上的 Izuko 没有这个接口 */
        OUTDATED,
    }

    private val client = Random.nextLong().toULong().toString(36)

    private val _status = MutableStateFlow(Status.LOADING)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _downloads = MutableStateFlow<TvRemoteDownloads?>(null)
    val downloads: StateFlow<TvRemoteDownloads?> = _downloads.asStateFlow()

    private val _picker = MutableStateFlow<TvRemoteDownloadPicker?>(null)

    /** 挑资源那一步的候选; 不在挑 (或还没读到) 时是 null */
    val picker: StateFlow<TvRemoteDownloadPicker?> = _picker.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** 电视没做成时它给的原因, 界面上提示 */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var version: String? = null
    private var pickerVersion: String? = null
    private var failures = 0
    private val refresh = Channel<Unit>(Channel.CONFLATED)
    private val sending = Mutex()

    /** 这一页看得见时一直跑 */
    suspend fun poll() {
        while (true) {
            load()
            withTimeoutOrNull(POLL_INTERVAL) { refresh.receive() }
        }
    }

    private suspend fun load() {
        val fields = buildList {
            version?.let { add("v" to it) }
            pickerVersion?.let { add("pv" to it) }
        }
        val answer = console.postForStatus(PATH, *identity(), *fields.toTypedArray())
        if (answer?.first == HTTP_NOT_FOUND || answer?.first == HTTP_METHOD_NOT_ALLOWED) {
            _status.value = Status.OUTDATED
            return
        }
        val body = answer?.second?.let { runCatching { withContext(Dispatchers.Default) { Json.parseToJsonElement(it).jsonObject } }.getOrNull() }
        if (body == null || (body["ok"] as? JsonPrimitive)?.booleanOrNull != true) {
            if (_downloads.value == null || ++failures >= UNREACHABLE_AFTER) _status.value = Status.UNREACHABLE
            return
        }
        failures = 0
        (body["state"] as? JsonObject)?.let { o -> _downloads.value = withContext(Dispatchers.Default) { TvRemoteDownloadsCodec.decode(o) } }
        version = body.string("v")
        val picker = body["picker"] as? JsonObject
        if (picker == null) {
            _picker.value = null
            pickerVersion = null
        } else if ((picker["same"] as? JsonPrimitive)?.booleanOrNull != true) {
            _picker.value = withContext(Dispatchers.Default) { TvRemoteDownloadsCodec.decodePicker(picker) }
            pickerVersion = picker.string("v")
        }
        _status.value = Status.READY
    }

    /** 发一个操作 (见 RemotePhoneDownloads.operate), 按点的先后一个个发; 电视没做成时提示它给的原因, [okMessage] 是做成了提示的那句 */
    fun send(action: String, vararg fields: Pair<String, String>, okMessage: String? = null) {
        backgroundScope.launch {
            val result = sending.withLock { console.post("$PATH/$action", *identity(), *fields) }
            when (result) {
                is TvRemoteResult.Ok -> okMessage?.let { _messages.emit(it) }
                is TvRemoteResult.Rejected -> if (result.message.isNotBlank()) _messages.emit(result.message)
                TvRemoteResult.Unreachable -> {}
            }
            refresh.trySend(Unit)
        }
    }

    fun send(action: String, ids: Collection<Any>) = send(action, "ids" to ids.joinToString("\n"))

    /** 接着要播 [episodeId]: 告诉电视是从下载页点的 (这一次播它的缓存, 没下完的 BT 也播, 见 CachePlayRequests). 最多等 [PLAY_MARK_WAIT], 没说成也照常播 */
    suspend fun markPlay(episodeId: Int) {
        withTimeoutOrNull(PLAY_MARK_WAIT) { console.post("$PATH/play", *identity(), "episode" to episodeId.toString()) }
    }

    /** 重试: 连不上时再连一次, 连得上时让电视重新读这部番 */
    fun reload() {
        if (_downloads.value == null) _status.value = Status.LOADING
        send("reload")
    }

    /** 挑资源那一页的「手动查找」, 点一集 = 当作正在加的那一集的资源 */
    fun createManualBrowse(): TvRemoteManualBrowse {
        val koin = KoinPlatform.getKoin()
        val splitSeason = koin.get<SubjectCollectionRepository>().subjectCollectionFlow(subjectId)
            .map { it.relations.splitSeason }.distinctUntilChanged().onStart { emit(null) }
        val target: Flow<ManualBrowseTarget?> = combine(picker.map { it?.request }.filterNotNull(), splitSeason) { request, split ->
            ManualBrowseTarget(
                subjectId = subjectId,
                subjectName = request.subjectNameCN ?: request.subjectNames.firstOrNull().orEmpty(),
                episodeSort = request.episodeSort,
                episodeSortText = request.episodeSort.toString(),
                subjectNames = request.subjectNames,
                episodeEp = request.episodeEp,
                splitSeason = split,
            )
        }.distinctUntilChanged()
        return TvRemoteManualBrowse(console, browseHost(), target, koin.get<WebSessionManager>())
    }

    private fun browseHost() = TvRemoteBrowseHost(
        sources = {
            when (val result = console.post("$PATH/manual/sources", *identity(), timeout = TvRemoteConsole.SLOW_TIMEOUT)) {
                is TvRemoteResult.Ok -> result.body
                is TvRemoteResult.Rejected -> result.body
                TvRemoteResult.Unreachable -> null
            }
        },
        playPath = "$PATH/manual/play",
        playFields = { pick, _ ->
            listOf(
                "subjectJson" to Json.encodeToString(BrowseSubject.serializer(), pick.subject),
                "channelJson" to Json.encodeToString(BrowseChannel.serializer(), pick.channel),
                "episodeIndex" to pick.episodeIndex.toString(),
            )
        },
        page = ::identity,
    )

    private fun identity() = arrayOf("client" to client, "subject" to subjectId.toString())

    override fun onCleared() {
        // 自己的作用域马上就取消, 这一下另外发; 发不到时电视过几分钟自己关
        CoroutineScope(Dispatchers.Default).launch { console.post("$PATH/close", *identity()) }
        super.onCleared()
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private companion object {
        const val PATH = "api/phone/downloads"
        val PLAY_MARK_WAIT = 1.seconds
        const val HTTP_NOT_FOUND = 404
        const val HTTP_METHOD_NOT_ALLOWED = 405

        /** 读到过之后接连几次读不到才算连不上 */
        const val UNREACHABLE_AFTER = 3
        val POLL_INTERVAL = 1.seconds
    }
}
