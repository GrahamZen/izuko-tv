/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.data.repository.media.ManualBrowseMemory
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.app.domain.mediasource.web.captcha.WebSessionManager
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.ui.foundation.AbstractViewModel
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowsePick
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowseState
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowseTarget
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaProperties
import me.him188.ani.datasources.api.paging.SizedSource
import me.him188.ani.datasources.api.source.BrowseChannel
import me.him188.ani.datasources.api.source.BrowseEpisode
import me.him188.ani.datasources.api.source.BrowseSubject
import me.him188.ani.datasources.api.source.ConnectionStatus
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaMatch
import me.him188.ani.datasources.api.source.MediaSource
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import org.koin.mp.KoinPlatform

internal data class RemoteManualSource(val instanceId: String, val mediaSourceId: String, val name: String)

/** 以实例编号匹配，保留未变化的源及其选择状态。名称变化时也需要刷新展示信息。 */
internal fun remoteManualInstances(
    previous: List<MediaSourceInstance>,
    incoming: List<RemoteManualSource>,
    create: (RemoteManualSource) -> MediaSourceInstance,
): List<MediaSourceInstance> {
    val byId = previous.associateBy { it.instanceId }
    return incoming.map { item ->
        byId[item.instanceId]?.takeIf {
            it.mediaSourceId == item.mediaSourceId && it.source.info.displayName == item.name
        } ?: create(item)
    }
}

/**
 * 遥控模式时手动查找页用的状态 (数据源是电视的, 见 [TvRemoteManualBrowse]); 不是遥控模式时 null, 页面用本机的 (`vm.manualBrowseState`).
 * 每次打开手动查找重读一次电视上能浏览的源; 电视没做成的操作弹电视给的原因.
 */
@Composable
internal fun rememberTvRemoteManualBrowse(vm: EpisodeViewModel): ManualBrowseState? {
    val player = vm.player as? TvRemotePlayer ?: return null
    // 跟着播放页走 (关了手动查找再开还停在原来的源、词与条目); 播放页按「播放到电视」重建时换新的
    val browse = viewModel(key = "tv-remote-manual-browse-${vm.hashCode()}") {
        TvRemoteManualBrowse(
            player.console,
            page = player::pageFields,
            // 当前集 (默认搜索词、预选哪一集) 照手机这一页的, 同本机手动查找页
            target = vm.manualBrowseState.presentationFlow.filterNot { it.isPlaceholder }.map { it.target }.distinctUntilChanged(),
            webSessionManager = KoinPlatform.getKoin().get(),
        )
    }
    val toaster = LocalToaster.current
    LaunchedEffect(browse) { browse.loadSources() }
    LaunchedEffect(browse) { browse.messages.collect { toaster.toast(it) } }
    return browse.state
}

/**
 * 遥控模式的「手动查找」: 同本机的手动查找页 (TabletManualBrowse, 状态是上游的 [ManualBrowseState]), 只是数据源是电视的 ——
 * [ManualBrowseState] 拿到的每个源都是 [RemoteBrowseSource]: 搜、打开条目都问电视 (`api/player/manual/...`, 电视那边见 RemotePhoneManualBrowse),
 * 点一集让电视把那一集当作此刻这一集播 (同电视手动查找页点一集; 「记住选择」开着时电视记下). 默认选哪个源、「记住选择」开没开照电视的.
 * 手机上不生成能播的资源: [RemoteBrowseSource.createMedia] 给的只是占位, 记下点的是哪一项, [play] 照它发给电视.
 */
internal class TvRemoteManualBrowse(
    private val console: TvRemoteConsole,
    /** 手机这一页是哪部番的哪一集 ([TvRemotePlayer.pageFields]): 点一集、改「记住选择」时一起发给电视, 电视此刻不在这一集就不动 */
    private val page: () -> Array<Pair<String, String>>,
    target: Flow<ManualBrowseTarget?>,
    webSessionManager: WebSessionManager,
) : AbstractViewModel() {
    /** 电视上能浏览的源; 还没读到是 null (页面还在占位) */
    private val sources = MutableStateFlow<List<MediaSourceInstance>?>(null)

    /** 电视默认选的源 (mediaSourceId) */
    private val preferred = MutableStateFlow<String?>(null)
    private val rememberSelection = MutableStateFlow(true)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** 电视没做成时它给的原因, 界面上提示 */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    /** 点一集时 [RemoteBrowseSource.createMedia] 记下的那一项 ([ManualBrowseState.play] 一次只播一个, 留最近一次就够) */
    private class Picked(val mediaId: String, val instanceId: String, val subject: BrowseSubject, val channel: String?, val episode: BrowseEpisode)

    private var picked: Picked? = null

    val state = ManualBrowseState(
        browsableSources = sources.filterNotNull(),
        webSessionManager = webSessionManager,
        target = target,
        preferredSourceId = preferred,
        rememberSelection = rememberSelection,
        onRememberSelectionChange = { remember ->
            rememberSelection.value = remember
            request(PATH_REMEMBER, "remember" to flag(remember), *page())
        },
        onPlay = { pick, memory -> play(pick, memory) },
        backgroundScope = backgroundScope,
    )

    /** 读电视上能浏览的源与默认选哪个; 读不到 (连不上、电视不在播放页、旧版电视) 当作没有源, 下次打开手动查找再读 */
    fun loadSources() {
        backgroundScope.launch {
            val o = console.getJson(PATH_SOURCES)
            if (o == null || (o["ok"] as? JsonPrimitive)?.booleanOrNull != true) {
                (o?.get("message") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { _messages.tryEmit(it) }
                if (sources.value == null) sources.value = emptyList()
                return@launch
            }
            val incoming = (o["sources"] as? JsonArray).orEmpty().mapNotNull { e ->
                val s = e as? JsonObject ?: return@mapNotNull null
                val instanceId = s.string("id") ?: return@mapNotNull null
                val mediaSourceId = s.string("sourceId") ?: return@mapNotNull null
                RemoteManualSource(instanceId, mediaSourceId, s.string("name") ?: mediaSourceId)
            }
            val list = remoteManualInstances(sources.value.orEmpty(), incoming) { (instanceId, mediaSourceId, name) ->
                MediaSourceInstance(
                    instanceId,
                    FactoryId(mediaSourceId),
                    isEnabled = true,
                    config = MediaSourceConfig.Default,
                    source = RemoteBrowseSource(instanceId, mediaSourceId, name),
                )
            }
            val selected = o.string("selected")
            preferred.value = list.firstOrNull { it.instanceId == selected }?.mediaSourceId
            (o["remember"] as? JsonPrimitive)?.booleanOrNull?.let { rememberSelection.value = it }
            sources.value = list
        }
    }

    private suspend fun play(pick: ManualBrowsePick, memory: ManualBrowseMemory?) {
        val p = picked?.takeIf { it.mediaId == pick.media.mediaId } ?: error("Picked episode not recorded")
        val fields = buildList {
            add("id" to p.instanceId)
            add("subject" to json.encodeToString(BrowseSubject.serializer(), p.subject))
            add("episode" to json.encodeToString(BrowseEpisode.serializer(), p.episode))
            p.channel?.let { add("channel" to it) }
            add("remember" to flag(memory != null))
            memory?.let {
                add("channelIndex" to it.channelIndex.toString())
                add("episodeIndex" to it.episodeIndex.toString())
            }
        }
        request(PATH_PLAY, *fields.toTypedArray(), *page())
    }

    /** 发给电视; 电视没做成时弹它给的原因并抛出 (手动查找页据此写「加载失败」, 播放时提示播不了) */
    private suspend fun request(path: String, vararg fields: Pair<String, String>): JsonObject =
        when (val result = console.post(path, *fields, timeout = TvRemoteConsole.SLOW_TIMEOUT)) {
            is TvRemoteResult.Ok -> result.body
            is TvRemoteResult.Rejected -> {
                if (result.message.isNotBlank()) _messages.tryEmit(result.message)
                throw IllegalStateException("TV refused $path: ${result.message}")
            }

            TvRemoteResult.Unreachable -> throw IllegalStateException("TV unreachable for $path")
        }

    private fun <T> JsonObject.list(key: String, serializer: KSerializer<T>): List<T> =
        (this[key] as? JsonArray)?.let { json.decodeFromJsonElement(ListSerializer(serializer), it) }.orEmpty()

    /** 电视上的一个能浏览的源: 搜、打开条目问电视; [createMedia] 只记下点的是哪一项, 给一个占位资源 (见 [play]) */
    private inner class RemoteBrowseSource(
        private val instanceId: String,
        override val mediaSourceId: String,
        name: String,
    ) : MediaSource {
        override val location: MediaSourceLocation get() = MediaSourceLocation.Online
        override val kind: MediaSourceKind get() = MediaSourceKind.WEB
        override val info: MediaSourceInfo = MediaSourceInfo(displayName = name, iconUrl = console.sourceIconUrl(mediaSourceId))
        override val supportsBrowsing: Boolean get() = true

        override suspend fun checkConnection(): ConnectionStatus = ConnectionStatus.SUCCESS

        override suspend fun fetch(query: MediaFetchRequest): SizedSource<MediaMatch> =
            throw UnsupportedOperationException("Sources of the TV are fetched on the TV")

        override suspend fun searchSubjects(keyword: String): List<BrowseSubject> =
            request(PATH_SEARCH, "id" to instanceId, "q" to keyword).list("subjects", BrowseSubject.serializer())

        override suspend fun browseSubject(subject: BrowseSubject): List<BrowseChannel> =
            request(PATH_BROWSE, "id" to instanceId, "subject" to json.encodeToString(BrowseSubject.serializer(), subject))
                .list("channels", BrowseChannel.serializer())

        override fun createMedia(subject: BrowseSubject, channelName: String?, episode: BrowseEpisode, episodeSort: EpisodeSort?): Media {
            val mediaId = "$instanceId:${episode.url}"
            picked = Picked(mediaId, instanceId, subject, channelName, episode)
            return DefaultMedia(
                mediaId = mediaId,
                mediaSourceId = mediaSourceId,
                originalUrl = episode.url,
                download = ResourceLocation.WebVideo(PLACEHOLDER_URL),
                originalTitle = episode.name,
                publishedTime = 0,
                properties = MediaProperties(
                    subjectName = subject.name,
                    episodeName = episode.name,
                    subtitleLanguageIds = emptyList(),
                    resolution = "",
                    alliance = channelName.orEmpty(),
                    size = 0.bytes,
                    subtitleKind = null,
                ),
                episodeRange = episodeSort?.let { EpisodeRange.single(it) },
                location = MediaSourceLocation.Online,
                kind = MediaSourceKind.WEB,
            )
        }
    }

    private companion object {
        const val PATH_SOURCES = "api/player/manual/sources"
        const val PATH_SEARCH = "api/player/manual/search"
        const val PATH_BROWSE = "api/player/manual/browse"
        const val PATH_PLAY = "api/player/manual/play"
        const val PATH_REMEMBER = "api/player/manual/remember"

        /** 占位资源的地址: 这份资源不在手机上播 */
        const val PLACEHOLDER_URL = "http://localhost/"

        val json = Json { ignoreUnknownKeys = true }

        fun flag(value: Boolean) = if (value) "1" else "0"

        fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    }
}
