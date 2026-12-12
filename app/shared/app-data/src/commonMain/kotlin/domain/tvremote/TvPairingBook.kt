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
import kotlin.random.Random

/** 一次配对请求走到哪了; [code] 是控制台回包里 `state` 的值 (见 [TvRemoteDiscoveryProtocol]). */
enum class TvPairingState(val code: String) {
    /** 电视上在显示配对码, 等手机输 */
    Waiting("waiting"),

    /** 手机输对了配对码: 回包带控制台的 token */
    Allowed("allowed"),

    /** 取消了 (电视上按了取消或返回, 或手机撤回了) */
    Denied("denied"),

    /** 到点没配上, 收起了 */
    Expired("expired"),

    /** 认不出这个请求 (编号不对, 或结局留得太久已经不留了) */
    Unknown("unknown"),
    ;

    companion object {
        fun ofCode(code: String?): TvPairingState? = entries.firstOrNull { it.code == code }
    }
}

/** [TvPairingBook.ask] 的结果. */
sealed interface TvPairingAsk {
    /** 记下了, 电视上开始显示配对码; 手机拿 [id] 来交码、问结果 */
    data class Asked(val id: String) : TvPairingAsk

    /** 电视上正在跟另一台设备配对 */
    data object Busy : TvPairingAsk
}

/** [TvPairingBook.submit] 的结果. */
sealed interface TvPairingSubmit {
    /** 码对了, 配上了 */
    data object Allowed : TvPairingSubmit

    /** 码不对 (之后 [TvPairingBook.WRONG_COOLDOWN_MILLIS] 内不收) */
    data object Wrong : TvPairingSubmit

    /** 刚输错过, [millis] 毫秒后再交 */
    data class Wait(val millis: Long) : TvPairingSubmit

    /** 这个请求已经没了 (取消了、过期了、认不出), [state] 是它的结局 */
    data class Ended(val state: TvPairingState) : TvPairingSubmit
}

/**
 * 电视这一头的配对记录: 手机在局域网里找到这台电视、第一次连上时 (设计见 docs/contributing/code/tv-rediscovery.md「第一次连接」),
 * 手机不带 token 发起请求 ([ask]), 电视上显示一个 4 位配对码, 手机上输进来 ([submit]), 码对了控制台才把 token 交给它.
 * 纯逻辑, 钟与出码由调用方给.
 *
 * - 同一时刻只配一台: 有一个在配的时, 别的设备发起回 [TvPairingAsk.Busy]; 同一个 [Request.client] (同一台手机这次打开应用) 再发起算重来, 替掉原来那个.
 * - 码每 [CODE_MILLIS] 换一个 ([tick]); 输错不限次数, 但错一次之后 [WRONG_COOLDOWN_MILLIS] 内谁交都不收 (重新发起也一样), 一分钟最多试三十个.
 * - 发起后 [TIMEOUT_MILLIS] 还没配上就收起 (算过期); 电视上按取消 ([cancelOnTv]) 或手机撤回 ([cancel]) 算取消.
 * - 结局留 [KEEP_MILLIS] 给手机来问, 过了回 [TvPairingState.Unknown].
 */
class TvPairingBook(
    private val now: () -> Long,
    private val newCode: () -> String = ::randomPairingCode,
) {
    /**
     * 一次请求: [client] 是手机给的发起方编号, [device] 是手机报的名字 (配对码上面写), [accountId] / [accountName] 是手机报的 Bangumi 账号
     * (没登录的不报; 只拿来在电视上提示是不是同一个账号, 不作为放行的依据); [code] 是此刻显示的配对码, [codeIssuedAt] 是它出来的时刻.
     */
    data class Request(
        val id: String,
        val client: String,
        val device: String,
        val accountId: Int?,
        val accountName: String?,
        val askedAt: Long,
        val code: String,
        val codeIssuedAt: Long,
    )

    private val lock = SynchronizedObject()
    private val _pending = MutableStateFlow<Request?>(null)

    /** 电视上正在显示配对码的那一个; null = 没有 */
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    /** 上一次输错后, 到这个时刻之前不收. 不跟着请求走: 换一个请求 (同一台手机重新发起、撤回后换个编号再发起) 也照样要等, 不然重新发起一次就绕过了 */
    private var wrongUntil = 0L

    /** 有结局的 (含过期): 编号 → (结局, 那一刻) */
    private val ended = LinkedHashMap<String, Pair<TvPairingState, Long>>()

    /** [client] (名字 [device], 报的账号 [accountId] / [accountName]) 发起一次; [newId] 生成请求编号. */
    fun ask(client: String, device: String, accountId: Int?, accountName: String?, newId: () -> String): TvPairingAsk {
        synchronized(lock) {
            tickLocked()
            val current = _pending.value
            if (current != null && current.client != client) return TvPairingAsk.Busy
            val at = now()
            val request = Request(newId(), client, device, accountId, accountName, askedAt = at, code = newCode(), codeIssuedAt = at)
            _pending.value = request
            return TvPairingAsk.Asked(request.id)
        }
    }

    /** [client] 撤回它正在配的那一个 (手机上点了取消); 不是它的不动. */
    fun cancel(client: String) {
        synchronized(lock) {
            val current = _pending.value ?: return
            if (current.client != client) return
            endLocked(current, TvPairingState.Denied)
        }
    }

    /** 电视上取消了 [id] 那一个 (按了取消或返回); 已经不是正在配的那个时不算数. */
    fun cancelOnTv(id: String) {
        synchronized(lock) {
            val current = _pending.value ?: return
            if (current.id != id) return
            endLocked(current, TvPairingState.Denied)
        }
    }

    /** 手机为 [id] 那一个交了配对码 [code]. */
    fun submit(id: String, code: String): TvPairingSubmit {
        synchronized(lock) {
            tickLocked()
            val current = _pending.value?.takeIf { it.id == id }
                ?: return TvPairingSubmit.Ended(ended[id]?.first ?: TvPairingState.Unknown)
            val wait = wrongUntil - now()
            if (wait > 0) return TvPairingSubmit.Wait(wait)
            if (code.trim() != current.code) {
                wrongUntil = now() + WRONG_COOLDOWN_MILLIS
                return TvPairingSubmit.Wrong
            }
            endLocked(current, TvPairingState.Allowed)
            return TvPairingSubmit.Allowed
        }
    }

    /** [id] 那一个此刻怎样. */
    fun result(id: String): TvPairingState {
        synchronized(lock) {
            tickLocked()
            if (_pending.value?.id == id) return TvPairingState.Waiting
            return ended[id]?.first ?: TvPairingState.Unknown
        }
    }

    /**
     * 到点的事做掉: 发起后满 [TIMEOUT_MILLIS] 收起 (算过期), 码满 [CODE_MILLIS] 换一个.
     * 返回离下一件要做的事还有多久 (毫秒), 没有在配的为 null (电视上的配对码弹窗据此定时).
     */
    fun tick(): Long? = synchronized(lock) {
        tickLocked()
        _pending.value?.let { minOf(TIMEOUT_MILLIS - (now() - it.askedAt), CODE_MILLIS - (now() - it.codeIssuedAt)) }
    }

    private fun tickLocked() {
        val current = _pending.value
        if (current != null) {
            if (now() - current.askedAt >= TIMEOUT_MILLIS) {
                endLocked(current, TvPairingState.Expired)
            } else if (now() - current.codeIssuedAt >= CODE_MILLIS) {
                var code = newCode()
                // 换出来的跟原来一样就再出一个, 不然电视上看着没换
                while (code == current.code) code = newCode()
                _pending.value = current.copy(code = code, codeIssuedAt = now())
            }
        }
        val cutoff = now() - KEEP_MILLIS
        ended.entries.removeAll { it.value.second < cutoff }
    }

    private fun endLocked(request: Request, state: TvPairingState) {
        _pending.value = null
        ended[request.id] = state to now()
    }

    companion object {
        /** 发起后多久还没配上就收起 */
        const val TIMEOUT_MILLIS: Long = 5 * 60_000

        /** 配对码多久换一个 */
        const val CODE_MILLIS: Long = 60_000

        /** 输错一次之后多久内不收 */
        const val WRONG_COOLDOWN_MILLIS: Long = 2_000

        /** 结局留多久给手机来问 */
        const val KEEP_MILLIS: Long = 120_000
    }
}

/** 4 位数字的配对码 (前面补 0) */
fun randomPairingCode(): String = Random.nextInt(10_000).toString().padStart(4, '0')
