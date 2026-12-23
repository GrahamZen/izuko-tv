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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import me.him188.ani.app.data.models.preference.TogetherRecentRoom
import me.him188.ani.app.domain.together.TogetherManager
import me.him188.ani.app.domain.together.TogetherMember
import me.him188.ani.app.domain.together.TogetherMemberState
import me.him188.ani.app.domain.together.TogetherPlayback
import me.him188.ani.app.domain.together.TogetherRoomId
import me.him188.ani.app.domain.together.TogetherRoomSnapshot
import me.him188.ani.app.domain.together.TogetherRoomStatus
import me.him188.ani.app.domain.together.TogetherState
import me.him188.ani.app.domain.together.TogetherWatchingInfo
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.together.TogetherControlException
import me.him188.ani.app.ui.together.TogetherRoomControl
import me.him188.ani.app.ui.together.TogetherRoomUiState
import me.him188.ani.app.ui.together.TvTogetherEntry
import org.koin.mp.KoinPlatform
import kotlin.time.Duration.Companion.seconds

/** 播放页上的「一起看」: 这一页接着电视时操作电视的房间, 平时是这台设备自己的. 弹窗是同一个. */
internal fun openTogether(vm: EpisodeViewModel) = openTogether((vm.player as? TvRemotePlayer)?.console)

/** 播放页以外的「一起看」(账户面板、详情页的「更多」、动作面板): 开着「播放到电视」时操作电视的房间, 平时是这台设备自己的. */
internal fun openTogether() = openTogether(GlobalKoin.getOrNull<TvRemoteLink>()?.activeConsole())

private fun openTogether(tv: TvRemoteConsole?) {
    TvTogetherEntry.openFor(tv?.let { TvRemoteTogetherControl(it, tvName = GlobalKoin.get<TvRemoteLink>().nameOf(it.root)) })
}

/** 遥控着的电视在一起看的房间里时, 房间里有几个人 (`api/player` 的 `together`); 不在房间里、旧版电视不给时为 null. */
@Composable
internal fun tvRemoteTogetherMembers(player: TvRemotePlayer): Int? {
    val snapshot by player.snapshot.collectAsState()
    return ((snapshot?.content?.get("together") as? JsonObject)?.get("members") as? JsonPrimitive)?.intOrNull
}

/** 播放页写的「一起看 · N 人」: 遥控模式是电视的房间, 平时是这台设备的; 不在房间里时为 null. */
@Composable
internal fun playbackTogetherMembers(vm: EpisodeViewModel): Int? {
    (vm.player as? TvRemotePlayer)?.let { return tvRemoteTogetherMembers(it) }
    val manager = remember { KoinPlatform.getKoin().getOrNull<TogetherManager>() } ?: return null
    val state by manager.state.collectAsState()
    val session = (state as? TogetherState.InRoom)?.session ?: return null
    val snapshot by session.snapshot.collectAsState()
    return snapshot.members.size
}

/**
 * 电视的一起看房间 (`api/together…`, 同网页版控制台): 弹窗开着期间每秒读一次, 操作的回包就是新状态, 当场换上.
 * 失败的原因是电视给的那句 (见 [TogetherControlException]).
 */
internal class TvRemoteTogetherControl(private val console: TvRemoteConsole, override val tvName: String) : TogetherRoomControl {
    private val current = MutableStateFlow<TogetherRoomUiState>(TogetherRoomUiState.Loading())
    private val _recentRooms = MutableStateFlow<List<TogetherRecentRoom>>(emptyList())

    override val initialState: TogetherRoomUiState get() = current.value
    override val state: Flow<TogetherRoomUiState> = channelFlow {
        launch {
            while (true) {
                val answer = console.getJson(PATH)
                when {
                    answer != null -> show(answer)
                    // 一时没读到时留着手上的
                    current.value is TogetherRoomUiState.Loading -> current.value = TogetherRoomUiState.Loading(failed = true)
                }
                delay(POLL_INTERVAL)
            }
        }
        current.collect { send(it) }
    }
    override val recentRooms: StateFlow<List<TogetherRecentRoom>> = _recentRooms.asStateFlow()

    /** 只用来分清转圈画在哪颗按钮上 (在别处发起的进房间), 电视不给自己的房间号 */
    override suspend fun ownNumber(): String? = null

    override suspend fun create(): Result<String> = ask("/create").map { it.string("number") }

    override suspend fun join(room: TogetherRoomId): Result<Boolean> =
        ask("/join", "number" to room.number, "password" to room.password).map { it.bool("host") }

    override suspend fun joinRecent(room: TogetherRecentRoom): Result<Boolean> =
        ask("/recent/join", "number" to room.number).map { it.bool("host") }

    override suspend fun changePassword(): Result<Unit> = ask("/password").map { }

    override suspend fun leave() {
        ask("/leave")
    }

    override suspend fun transferHost(memberId: String) {
        ask("/transfer", "member" to memberId)
    }

    override suspend fun setFollowing(following: Boolean) {
        ask("/follow", "value" to if (following) "1" else "0")
    }

    private suspend fun ask(path: String, vararg fields: Pair<String, String>): Result<JsonObject> =
        when (val result = console.post(PATH + path, *fields, timeout = TvRemoteConsole.SLOW_TIMEOUT)) {
            is TvRemoteResult.Ok -> {
                show(result.body)
                Result.success(result.body)
            }

            is TvRemoteResult.Rejected -> Result.failure(TogetherControlException(result.message))
            TvRemoteResult.Unreachable -> Result.failure(TogetherControlException(""))
        }

    private fun show(answer: JsonObject) {
        current.value = parseTvTogether(answer)
        _recentRooms.value = (answer["recent"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map {
            TogetherRecentRoom(number = it.string("number"), password = "", hostName = it.string("nickname"), hostMemberId = it.string("hostId"))
        }
    }

    private companion object {
        const val PATH = "api/together"
        val POLL_INTERVAL = 1.seconds
    }
}

/** 电视的房间状态 (`api/together`) 换成弹窗画的. */
internal fun parseTvTogether(answer: JsonObject): TogetherRoomUiState {
    when (answer.string("state")) {
        "joining" -> return if (answer.bool("handoff")) TogetherRoomUiState.Handoff else TogetherRoomUiState.Outside(answer.string("number"))
        "in_room" -> {}
        else -> return TogetherRoomUiState.Outside()
    }
    val roomId = TogetherRoomId.of(answer.string("number"), answer.string("password")) ?: return TogetherRoomUiState.Outside()
    val members = (answer["members"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { member ->
        TogetherMember(
            memberId = member.string("id"),
            nickname = member.string("nickname"),
            isHost = member.bool("host"),
            following = member.bool("following"),
            state = TogetherMemberState.entries.find { it.name.equals(member.string("state"), ignoreCase = true) } ?: TogetherMemberState.IDLE,
            lastSeenAt = 0,
            watching = (member["watching"] as? JsonObject)?.let(::parseWatching),
        )
    }
    return TogetherRoomUiState.Inside(
        roomId = roomId,
        isHost = answer.bool("host"),
        ownsRoom = answer.bool("owner"),
        selfId = answer.string("self"),
        following = answer.bool("following"),
        reconnecting = answer.string("connection") == "reconnecting",
        snapshot = TogetherRoomSnapshot(
            version = answer.long("version"),
            status = TogetherRoomStatus.OPEN,
            hostId = members.find { it.isHost }?.memberId.orEmpty(),
            roomTime = 0,
            members = members,
            playback = (answer["playback"] as? JsonObject)?.let { TogetherPlayback(parseWatching(it)) },
        ),
    )
}

/** 电视给的 `positionNow` 已经是此刻的位置, 弹窗不画进度, 不再往前推. */
private fun parseWatching(o: JsonObject) = TogetherWatchingInfo(
    subjectId = o.long("subjectId").toInt(),
    episodeId = o.long("episodeId").toInt(),
    subjectName = o.string("subject"),
    episodeSort = o.string("sort"),
    episodeName = "",
    positionMillis = o.long("positionNow"),
    positionAtMillis = 0,
    durationMillis = o.long("duration"),
    paused = o.bool("paused"),
    buffering = o.bool("buffering"),
    loading = o.bool("loading"),
    playbackRate = (o["speed"] as? JsonPrimitive)?.floatOrNull ?: 1f,
)

private fun JsonObject.long(key: String): Long = (this[key] as? JsonPrimitive)?.longOrNull ?: 0L
