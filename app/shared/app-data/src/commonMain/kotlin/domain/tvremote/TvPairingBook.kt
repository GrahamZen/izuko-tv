/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 一次配对请求走到哪了; [code] 是控制台回包里 `state` 的值 (见 [TvRemoteDiscoveryProtocol]). */
enum class TvPairingState(val code: String) {
    /** 电视上还没答 */
    Waiting("waiting"),

    /** 电视上允许了: 回包带控制台的 token */
    Allowed("allowed"),

    /** 电视上拒绝了 (含按返回关掉弹窗) */
    Denied("denied"),

    /** 没人答, 到点收起了 */
    Expired("expired"),

    /** 认不出这个请求 (编号不对, 或答过太久已经不留了) */
    Unknown("unknown"),
    ;

    companion object {
        fun ofCode(code: String?): TvPairingState? = entries.firstOrNull { it.code == code }
    }
}

/** [TvPairingBook.ask] 的结果. */
sealed interface TvPairingAsk {
    /** 记下了, 电视上开始问; 手机拿 [id] 来取结果 */
    data class Asked(val id: String) : TvPairingAsk

    /** 电视上正在问另一台设备 */
    data object Busy : TvPairingAsk
}

/**
 * 电视这一头的配对记录: 手机在局域网里找到这台电视、第一次连上时 (设计见 docs/contributing/code/tv-rediscovery.md「第一次连接」),
 * 手机不带 token 发起请求 ([ask]), 电视上问要不要允许 ([answer]), 手机隔一会儿来取结果 ([result]), 允许了控制台才把 token 交给它.
 * 纯逻辑, 钟由调用方给.
 *
 * - 同一时刻只问一台: 有一个没答的时, 别的设备发起回 [TvPairingAsk.Busy]; 同一个 [Request.client] (同一台手机这次打开应用) 再发起算重来, 替掉原来那个.
 * - 没人答 [TIMEOUT_MILLIS] 后算过期 ([expireIfDue], 电视上的弹窗跟着收起).
 * - 答过的结果留 [KEEP_MILLIS] 给手机来取, 过了回 [TvPairingState.Unknown].
 */
class TvPairingBook(private val now: () -> Long) {
    /** 一次请求: [client] 是手机给的发起方编号, [device] 是手机报的名字 (弹窗上写). */
    class Request(val id: String, val client: String, val device: String, val askedAt: Long)

    private val lock = SynchronizedObject()
    private val _pending = MutableStateFlow<Request?>(null)

    /** 电视上正在问的那一个; null = 没有 */
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    /** 答过的 (含过期): 编号 → (结果, 答的时刻) */
    private val answered = LinkedHashMap<String, Pair<TvPairingState, Long>>()

    /** [client] (名字 [device]) 发起一次; [newId] 生成请求编号. */
    fun ask(client: String, device: String, newId: () -> String): TvPairingAsk {
        synchronized(lock) {
            expireLocked()
            val current = _pending.value
            if (current != null && current.client != client) return TvPairingAsk.Busy
            val request = Request(newId(), client, device, now())
            _pending.value = request
            return TvPairingAsk.Asked(request.id)
        }
    }

    /** [client] 撤回它正在问的那一个 (手机上点了取消); 不是它的不动. */
    fun cancel(client: String) {
        synchronized(lock) {
            val current = _pending.value ?: return
            if (current.client != client) return
            _pending.value = null
            record(current.id, TvPairingState.Denied)
        }
    }

    /** 电视上答了 [id] 那一个: [allow] = 允许; 已经不是正在问的那个 (过期了、被替掉了) 时不算数. */
    fun answer(id: String, allow: Boolean) {
        synchronized(lock) {
            val current = _pending.value ?: return
            if (current.id != id) return
            _pending.value = null
            record(id, if (allow) TvPairingState.Allowed else TvPairingState.Denied)
        }
    }

    /** [id] 那一个此刻怎样. */
    fun result(id: String): TvPairingState {
        synchronized(lock) {
            expireLocked()
            if (_pending.value?.id == id) return TvPairingState.Waiting
            return answered[id]?.first ?: TvPairingState.Unknown
        }
    }

    /** 正在问的那个到点了就收起 (算过期); 返回它还剩多久 (毫秒), 没有在问的为 null. */
    fun expireIfDue(): Long? = synchronized(lock) {
        expireLocked()
        _pending.value?.let { TIMEOUT_MILLIS - (now() - it.askedAt) }
    }

    private fun expireLocked() {
        val current = _pending.value
        if (current != null && now() - current.askedAt >= TIMEOUT_MILLIS) {
            _pending.value = null
            record(current.id, TvPairingState.Expired)
        }
        val cutoff = now() - KEEP_MILLIS
        answered.entries.removeAll { it.value.second < cutoff }
    }

    private fun record(id: String, state: TvPairingState) {
        answered[id] = state to now()
    }

    companion object {
        /** 电视上问多久没人答就收起 */
        const val TIMEOUT_MILLIS: Long = 60_000

        /** 答过的结果留多久给手机来取 */
        const val KEEP_MILLIS: Long = 120_000
    }
}
