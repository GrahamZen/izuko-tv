/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.together

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import me.him188.ani.app.data.models.preference.TogetherRecentRoom
import me.him188.ani.app.domain.together.TogetherConnectionState
import me.him188.ani.app.domain.together.TogetherManager
import me.him188.ani.app.domain.together.TogetherRoomId
import me.him188.ani.app.domain.together.TogetherRoomSnapshot
import me.him188.ani.app.domain.together.TogetherSession
import me.him188.ani.app.domain.together.TogetherState

/** 「一起看」弹窗 ([TvTogetherDialog]) 此刻画什么. */
internal sealed interface TogetherRoomUiState {
    /** 还没读到 (房间在别的设备上时); [failed] = 连不上那台设备 */
    data class Loading(val failed: Boolean = false) : TogetherRoomUiState

    /** 不在房间里; [joiningNumber] 是正在进的房间号 */
    data class Outside(val joiningNumber: String? = null) : TogetherRoomUiState

    /** 房主换了人, 正以新的身份回同一个房间 */
    data object Handoff : TogetherRoomUiState

    data class Inside(
        val roomId: TogetherRoomId,
        val isHost: Boolean,
        /** 房间号是这台设备的: 只有它能换密码 */
        val ownsRoom: Boolean,
        val selfId: String,
        val following: Boolean,
        val reconnecting: Boolean,
        val snapshot: TogetherRoomSnapshot,
    ) : TogetherRoomUiState
}

/** 「一起看」弹窗操作的是哪台设备的房间: 这台的 ([LocalTogetherRoomControl]), 或遥控着的电视的. */
internal interface TogetherRoomControl {
    val state: Flow<TogetherRoomUiState>

    /** 弹窗打开那一刻画的 */
    val initialState: TogetherRoomUiState
    val recentRooms: StateFlow<List<TogetherRecentRoom>>

    /** 房间在遥控着的电视上时, 那台电视的名字 (弹窗标题下面写明用于哪台电视); 这台设备自己的房间是 null */
    val tvName: String?

    /** 房间在别的设备 (电视) 上: 名单里「你」写「此电视」, 不画这台设备控制台的二维码 */
    val onTv: Boolean get() = tvName != null

    /** 它自己的房间号; 还不知道时 null */
    suspend fun ownNumber(): String?

    /** 打开自己的房间, 返回房间号 */
    suspend fun create(): Result<String>

    /** 加入 [room]; 返回自己是不是房主 (填的是自己的房间号与密码时) */
    suspend fun join(room: TogetherRoomId): Result<Boolean>

    /** 再进一个最近的房间, 用记下的密码 */
    suspend fun joinRecent(room: TogetherRecentRoom): Result<Boolean>
    suspend fun changePassword(): Result<Unit>
    suspend fun leave()
    suspend fun transferHost(memberId: String)
    suspend fun setFollowing(following: Boolean)
}

/** 带着写给用户看的原因的失败 (电视给的那句) */
internal class TogetherControlException(message: String) : Exception(message)

/** 这台设备自己的房间 */
internal class LocalTogetherRoomControl(private val manager: TogetherManager) : TogetherRoomControl {
    override val state: Flow<TogetherRoomUiState> = manager.state.flatMapLatest { state ->
        if (state is TogetherState.InRoom) {
            val session = state.session
            combine(session.snapshot, session.connection, session.following) { _, _, _ -> inside(session) }
        } else {
            flowOf(uiState(state))
        }
    }
    override val initialState: TogetherRoomUiState get() = uiState(manager.state.value)
    override val recentRooms: StateFlow<List<TogetherRecentRoom>> get() = manager.recentRooms
    override val tvName: String? get() = null

    override suspend fun ownNumber(): String = manager.ownRoom().number
    override suspend fun create(): Result<String> = manager.createRoom().map { it.number }
    override suspend fun join(room: TogetherRoomId): Result<Boolean> =
        manager.join(room).map { (manager.state.value as? TogetherState.InRoom)?.session?.isHost == true }

    override suspend fun joinRecent(room: TogetherRecentRoom): Result<Boolean> =
        TogetherRoomId.of(room.number, room.password)?.let { join(it) } ?: Result.failure(IllegalArgumentException("Invalid recent room"))

    override suspend fun changePassword(): Result<Unit> = manager.changePassword().map { }
    override suspend fun leave() = manager.leave()
    override suspend fun transferHost(memberId: String) = manager.transferHost(memberId)
    override suspend fun setFollowing(following: Boolean) = manager.setFollowing(following)

    private fun uiState(state: TogetherState): TogetherRoomUiState = when (state) {
        TogetherState.Idle -> TogetherRoomUiState.Outside()
        is TogetherState.Joining -> if (state.handoff) TogetherRoomUiState.Handoff else TogetherRoomUiState.Outside(state.number)
        is TogetherState.InRoom -> inside(state.session)
    }

    private fun inside(session: TogetherSession) = TogetherRoomUiState.Inside(
        roomId = session.roomId,
        isHost = session.isHost,
        ownsRoom = session.ownsRoom,
        selfId = session.selfId,
        following = session.following.value,
        reconnecting = session.connection.value == TogetherConnectionState.RECONNECTING,
        snapshot = session.snapshot.value,
    )
}
