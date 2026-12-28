/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.content.Context
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import me.him188.ani.app.domain.tvremote.TvCastSource
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.subject.episode.tv.remote.KEY_DOWNLOAD
import me.him188.ani.app.ui.subject.episode.tv.remote.encodeShareDownload
import me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteSourcesCodec
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.mp.KoinPlatform
import org.openani.mediamp.MediaStatus
import java.net.URLDecoder
import kotlin.math.abs

/**
 * 手机 App 的遥控模式 (手机扫了这台电视的控制台码, 播放页的播放器接到电视上, 见 docs/contributing/code/tv-remote.md) 用的几样:
 * - [PATH_PLAY]: 播某部番的某一集 (手机上打开了那一集的播放页、在手机上换了集). 同播放记录的 ▶, 电视前台就是这部时就地换集,
 *   本来就在播这一集时什么也不做, 见 [TvRemoteControl.playEpisode];
 * - [putPlayerStatus]: 播放状态里多给几项 (播放器状态、是不是在缓冲、电视在播哪部哪集), 手机上的播放器照这些画;
 * - [PATH_WAIT]: 读播放状态的长轮询, 见 [awaitChange].
 * - [PATH_SOURCES] / [PATH_SOURCE_RESTART]: 遥控模式的「选择数据源」面板 (同本机那个面板), 见 [sources].
 */
internal object RemotePhonePlayback {
    const val PATH_PLAY = "api/player/play"

    /** 遥控模式的「选择数据源」面板读的整份数据, 见 [sources] */
    const val PATH_SOURCES = "api/player/sources"

    /** 重试某个数据源, 见 [restartSource] */
    const val PATH_SOURCE_RESTART = "api/player/sources/restart"

    /** 让电视打开某个数据源的人机验证, 见 [captcha] */
    const val PATH_SOURCE_CAPTCHA = "api/player/sources/captcha"

    /** 同 `api/player`, 只是电视这边跟手机手上的一样时先不回 (见 [awaitChange]). */
    const val PATH_WAIT = "api/player/wait"

    private val logger = logger<RemotePhonePlayback>()

    /** `subject` + `episode`, 可以带 `source` (手机上这部番记住的来源, 见 [TvCastSource]); 回 `how` = 打开了播放页 / 就地换了集 / 本来就在播 (见 [TvRemoteControl.RemotePlayResult]). */
    fun play(request: LanHttpRequest, navigator: AniNavigator?, scope: CoroutineScope): JsonObject {
        val fields = request.formFields()
        val subjectId = fields["subject"]?.toIntOrNull() ?: return result(false, tr("无效的条目"))
        val episodeId = fields["episode"]?.toIntOrNull() ?: return result(false, tr("无效的剧集"))
        val nav = navigator ?: return result(false, tr("电视还没准备好"))
        KoinPlatform.getKoin().getOrNull<TvCastSource>()?.offer(subjectId, fields["source"])
        val how = TvRemoteControl.playEpisode(nav, scope, subjectId, episodeId) {
            logger.warn(it) { "Failed to start playback for the phone remote, subject $subjectId episode $episodeId" }
        }
        logger.info { "Phone remote play: subject $subjectId episode $episodeId -> $how" }
        return buildJsonObject {
            put("ok", true)
            put("message", "")
            put("how", how.name)
        }
    }

    /** 播放状态 (`api/player` 的 `playback`) 里给手机遥控模式的几项. */
    fun JsonObjectBuilder.putPlayerStatus(handle: RemotePlayerHandle) {
        val state = handle.vm.player.state.value
        put(
            "status",
            when (state.mediaStatus) {
                MediaStatus.Idle -> "idle"
                MediaStatus.Opening -> "opening"
                MediaStatus.Ready -> "ready"
                MediaStatus.Ended -> "ended"
                is MediaStatus.Error -> "error"
                else -> "released"
            },
        )
        put("playWhenReady", state.playWhenReady)
        put("buffering", state.isBuffering)
        put("subjectId", handle.vm.subjectId)
        handle.currentEpisodeId?.let { put("episodeId", it) }
    }

    /**
     * 遥控模式的「选择数据源」面板 (手机上与本机同一个面板): 候选 (含被排除的)、各数据源查得怎样、正在播的那条、开没开完整搜索,
     * 写法见 [TvRemoteSourcesCodec]. 带上次回的 `v` 时没变只回 `same`; 电视不在播放页时 `available: false`.
     */
    fun sources(handle: RemotePlayerHandle?, request: LanHttpRequest): JsonObject {
        handle ?: return buildJsonObject { put("available", false) }
        val presentation = handle.presentation
        return handle.sourcesCache.response(
            knownVersion = request.queryMap()["v"],
            candidates = presentation?.filteredCandidates.orEmpty(),
            selected = presentation?.selected ?: handle.vm.loadedMedia.value,
            sources = handle.page?.mediaSourceResultListPresentation?.list.orEmpty(),
            fullSearch = handle.vm.fullMediaSearch.value,
        )
    }

    /** 重试 / 接着查某一个数据源 (`id` = 实例 id), 同电视选源面板上那一下. */
    fun restartSource(handle: RemotePlayerHandle?, request: LanHttpRequest): JsonObject {
        handle ?: return result(false, tr("电视当前不在播放页"))
        val id = request.formFields()["id"].orEmpty().ifEmpty { return result(false, tr("无效的数据源")) }
        handle.runOnUi { handle.vm.restartSource(id) }
        return result(true, "")
    }

    /**
     * 让电视打开某个数据源的人机验证 (`id` = 实例 id): 验证页开在电视上 (同电视选源面板上的「完成验证」, 要在电视上做), 做完这个源重查.
     */
    fun captcha(handle: RemotePlayerHandle?, request: LanHttpRequest): JsonObject {
        val page = handle?.page ?: return result(false, tr("电视当前不在播放页"))
        val id = request.formFields()["id"].orEmpty().ifEmpty { return result(false, tr("无效的数据源")) }
        handle.runOnUi { if (page.mediaSelectorState.resolveCaptcha(id)) handle.vm.restartSource(id) }
        return result(true, "")
    }

    /**
     * 这台电视叫什么 (完整的播放状态里带 `device`, 不参与版本号): 手机上「电视」页按它写绑定过的电视, 系统设置里的设备名,
     * 没有就是型号.
     */
    fun deviceName(context: Context?): String =
        context?.let { Settings.Global.getString(it.contentResolver, Settings.Global.DEVICE_NAME) }?.takeIf { it.isNotBlank() } ?: Build.MODEL

    /** 播放状态再带上 [keyOf] (`pk`): 手机下一次长轮询带回来, 据此看电视这边变没变. */
    fun withKey(playback: JsonObject): JsonObject = JsonObject(playback + ("pk" to JsonPrimitive(keyOf(playback))))

    /**
     * 长轮询 ([PATH_WAIT]) 回之前先等: 等到电视这边跟手机手上的不一样了, 最多 [MAX_WAIT_MILLIS]. 「不一样」是:
     * - 整份状态的版本 (`v`, 选集、数据源、候选等) 变了 —— 每 [CONTENT_CHECK_MILLIS] 看一次, 算它要把整份状态拼一遍;
     * - 播放状态那几项 (`pk`, 见 [keyOf]: 播放暂停、缓冲、哪一集、倍速、音量…) 变了;
     * - 进度跟手机推算的对不上 (`pos` = 请求发出那一刻手机算的位置, 之后按电视此刻的倍速往前推, 差出 [JUMP_TOLERANCE_MILLIS]): 电视上拖了进度.
     * 于是手机那边状态一变就知道, 什么都没变时十几秒才一个请求 (退到后台时省电). 在服务的处理线程上等 (每个连着的手机占一个线程).
     * 请求里没有 `v` (还没读过) 时不等.
     */
    fun awaitChange(request: LanHttpRequest, contentVersion: () -> String, playback: () -> JsonObject?) {
        val query = request.queryMap()
        val version = query["v"] ?: return
        val key = query["pk"]
        val position = query["pos"]?.toLongOrNull()
        val start = System.nanoTime()
        var lastContentCheck = start - CONTENT_CHECK_MILLIS * 1_000_000 // 头一回当场比
        while (true) {
            val now = System.nanoTime()
            val elapsedMillis = (now - start) / 1_000_000
            if (elapsedMillis >= MAX_WAIT_MILLIS) return
            val current = playback()
            if (keyOf(current) != key) return
            if (position != null && current != null && jumped(current, position, elapsedMillis)) return
            if ((now - lastContentCheck) / 1_000_000 >= CONTENT_CHECK_MILLIS) {
                lastContentCheck = now
                if (contentVersion() != version) return
            }
            Thread.sleep(TICK_MILLIS)
        }
    }

    /** 播放状态里除了进度以外会变的那几项; 没在播放页时是 `none`. */
    private fun keyOf(playback: JsonObject?): String {
        playback ?: return "none"
        return KEY_FIELDS.joinToString("|") { playback[it]?.toString().orEmpty() }.hashCode().toString()
    }

    private fun jumped(playback: JsonObject, phonePosition: Long, elapsedMillis: Long): Boolean {
        val actual = (playback["position"] as? JsonPrimitive)?.longOrNull ?: return false
        val playing = (playback["playing"] as? JsonPrimitive)?.booleanOrNull == true
        val speed = (playback["speed"] as? JsonPrimitive)?.floatOrNull ?: 1f
        val expected = phonePosition + if (playing) (elapsedMillis * speed).toLong() else 0L
        return abs(actual - expected) > JUMP_TOLERANCE_MILLIS
    }

    private fun LanHttpRequest.queryMap(): Map<String, String> =
        query.split('&').filter { it.isNotEmpty() }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
        }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }

    private val KEY_FIELDS = listOf(
        "status", "playWhenReady", "buffering", "subjectId", "episodeId", "playing", "duration", "mediaKey", "volume", "muted", "speed",
    )

    /** 最多等这么久就回 (看门狗把它当长连接, 不算卡住, 见 TvRemoteControl 建服务时的 isStreaming) */
    private const val MAX_WAIT_MILLIS = 15_000L
    private const val TICK_MILLIS = 250L
    private const val CONTENT_CHECK_MILLIS = 1_000L

    /** 手机推算的进度与电视的差出这么多算电视上拖了进度 (手机自己推的本来就有几百毫秒的误差) */
    private const val JUMP_TOLERANCE_MILLIS = 2_500L
}

/** 播放状态 (`api/player`) 里的 `download`: 正在播的那条的播放地址, 手机投屏时「外部链接」菜单要用 (见 tvShareDataOf); 没有能给的时不带这一项 */
internal fun RemotePlayerHandle.playingDownload(): Map<String, JsonElement> =
    encodeShareDownload(page?.shareData?.download)?.let { mapOf(KEY_DOWNLOAD to it) }.orEmpty()
