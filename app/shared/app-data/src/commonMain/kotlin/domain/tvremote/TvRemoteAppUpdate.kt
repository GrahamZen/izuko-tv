/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * 电视「应用更新」此刻的样子 (`api/update`, 见 ui-tv 的 RemoteAppUpdate; 网页控制台「设置 → 维护」读的是同一份).
 *
 * @property latest 电视检查到的新版本, null = 没检查过或没有
 * @property phase 下载并安装走到哪一步 (电视那边 Phase 的小写); [text] 是电视写好的那句话, 没装上时是原因
 * @property lastText 电视上的 Izuko 装自己之后重新打开时报的结果 ([lastOk] = 装上了)
 */
internal data class TvAppUpdateState(
    val canInstall: Boolean = true,
    val checking: Boolean = false,
    val checkText: String? = null,
    val checked: Boolean = false,
    val checkError: String? = null,
    val latest: String? = null,
    val phase: String = "idle",
    val busy: Boolean = false,
    val progress: Float? = null,
    val text: String? = null,
    val lastOk: Boolean = false,
    val lastText: String? = null,
) {
    /** 正在下载、安装, 或等着在电视上确认 */
    val running: Boolean get() = busy || phase == "confirm" || phase == "waiting_front"

    /** 接下来电视上的 Izuko 会被系统关掉完成更新: 这时连不上不是出错 */
    val closing: Boolean get() = phase == "confirm" || phase == "preparing"

    companion object {
        fun parse(json: JsonObject): TvAppUpdateState {
            val job = json["job"] as? JsonObject
            val last = json["last"] as? JsonObject
            return TvAppUpdateState(
                canInstall = json.flag("canInstall") != false,
                checking = json.flag("checking") == true,
                checkText = json.text("checkText"),
                checked = json.flag("checked") == true,
                checkError = json.text("checkError"),
                latest = (json["latest"] as? JsonObject)?.text("name"),
                phase = job?.text("phase") ?: "idle",
                busy = job?.flag("busy") == true,
                progress = (job?.get("progress") as? JsonPrimitive)?.floatOrNull,
                text = job?.text("text"),
                lastOk = last?.flag("ok") == true,
                lastText = last?.text("text"),
            )
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.ifBlank { null }
        private fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}

/** 电视应用更新的几个请求 (测试里换成假的) */
internal interface TvRemoteAppUpdateApi {
    /** 连不上时 null */
    suspend fun state(): TvAppUpdateState?

    suspend fun check(): TvRemoteResult

    /** 在电视上打开「安装未知应用」的授权页; 电视打不开时拒绝 */
    suspend fun openPermission(): TvRemoteResult

    /** 下载并安装检查到的新版本; [anyway] = 没有授权也装 (打不开授权页的电视, 由系统询问) */
    suspend fun install(anyway: Boolean): TvRemoteResult
}

private class ConsoleAppUpdateApi(private val console: TvRemoteConsole) : TvRemoteAppUpdateApi {
    override suspend fun state(): TvAppUpdateState? = console.getJson(PATH_UPDATE)?.let(TvAppUpdateState::parse)
    override suspend fun check(): TvRemoteResult = console.post("$PATH_UPDATE/check")
    override suspend fun openPermission(): TvRemoteResult = console.post("$PATH_UPDATE/permission")
    override suspend fun install(anyway: Boolean): TvRemoteResult =
        if (anyway) console.post("$PATH_UPDATE/install", "anyway" to "1") else console.post("$PATH_UPDATE/install")

    private companion object {
        /** 同 ui-tv 的 RemoteAppUpdate */
        const val PATH_UPDATE = "api/update"
    }
}

/**
 * 「更新电视上的 Izuko」这一块此刻画什么.
 *
 * @property text 写的那句话, null = 没什么可说
 * @property progress 下载或写入安装包的进度, null = 这一步没有进度
 * @property failed 没成, [text] 是原因
 * @property working 正在做, 按钮按不了
 */
data class TvAppUpdateProgress(
    val text: Text? = null,
    val progress: Float? = null,
    val failed: Boolean = false,
    val working: Boolean = false,
) {
    sealed interface Text {
        /** 电视写好的一句 (照电视的界面语言) */
        data class FromTv(val text: String) : Text

        data object Checking : Text

        /** 电视没检查到新版本 */
        data object UpToDate : Text

        /** 电视上的 Izuko 被系统关掉了 (装自己, 或安卓 11 起刚允许安装): 要用户在电视上重新打开, 打开后接着来 */
        data object TvClosed : Text

        data object Unreachable : Text
    }
}

/**
 * 在手机上让一台电视更新自己 (docs/contributing/code/notices.md「配对的手机与平板」): 走网页控制台「应用更新」那套接口, 下载、核对、安装都在电视上做,
 * 这里按顺序叫它检查、(没授权过时) 打开授权页、安装, 再跟着它的进度. 说明那一页开着时 [run], 按钮按下时 [update].
 *
 * 安装在电视上进行: 手机翻走不影响, 再翻回来接着显示.
 *
 * @param version 通知说的那一版; 电视之前检查到的是别的版本时重新检查一次
 */
class TvRemoteAppUpdate internal constructor(
    private val api: TvRemoteAppUpdateApi,
    private val version: String?,
) {
    constructor(console: TvRemoteConsole, version: String?) : this(ConsoleAppUpdateApi(console), version)

    private val _progress = MutableStateFlow(TvAppUpdateProgress())
    val progress: StateFlow<TvAppUpdateProgress> = _progress.asStateFlow()

    private val pressed = Channel<Unit>(Channel.CONFLATED)

    /** 按了「更新电视上的 Izuko」 */
    fun update() {
        pressed.trySend(Unit)
    }

    suspend fun run() {
        if (api.state()?.running == true) follow()
        for (press in pressed) {
            if (start()) follow()
            pressed.tryReceive() // 等授权那会儿多按的
        }
    }

    /** 叫电视开始下载安装, 返回开始了没有 (没开始时原因已写在 [progress]) */
    private suspend fun start(): Boolean {
        show(TvAppUpdateProgress.Text.Checking)
        var checkedNow = false
        var askedPermission = false
        var permissionText: TvAppUpdateProgress.Text? = null
        var withoutPermission = false
        var misses = 0
        while (true) {
            val state = api.state()
            if (state == null) {
                misses++
                // 安卓 11 起, 在电视上允许安装时系统会关掉 Izuko: 请用户重新打开, 等它回来接着做
                if (askedPermission) {
                    if (misses > 1) show(TvAppUpdateProgress.Text.TvClosed)
                } else if (misses >= MAX_MISSES) {
                    return fail(TvAppUpdateProgress.Text.Unreachable)
                }
                delay(RETRY_INTERVAL)
                continue
            }
            misses = 0
            when {
                state.running -> return true

                state.checking -> {
                    show(state.checkText?.let(TvAppUpdateProgress.Text::FromTv) ?: TvAppUpdateProgress.Text.Checking)
                    delay(POLL_INTERVAL)
                }

                state.latest == null && checkedNow && state.checked ->
                    return fail(state.checkError?.let(TvAppUpdateProgress.Text::FromTv) ?: TvAppUpdateProgress.Text.UpToDate)

                state.latest == null || (state.latest != version && !checkedNow) -> {
                    if (!accepted(api.check())) return false
                    checkedNow = true
                }

                !state.canInstall && !withoutPermission -> if (!askedPermission) {
                    when (val opened = api.openPermission()) {
                        is TvRemoteResult.Ok -> {
                            askedPermission = true
                            permissionText = opened.message()?.let(TvAppUpdateProgress.Text::FromTv)
                        }
                        // 这台电视打不开授权页: 直接装, 由系统询问
                        is TvRemoteResult.Rejected -> withoutPermission = true
                        TvRemoteResult.Unreachable -> return fail(TvAppUpdateProgress.Text.Unreachable)
                    }
                } else {
                    show(permissionText, working = false)
                    // 等着授权时又按了一次: 授权页可能已经被关掉, 再打开一次
                    if (withTimeoutOrNull(POLL_INTERVAL) { pressed.receive() } != null) askedPermission = false
                }

                else -> return accepted(api.install(withoutPermission))
            }
        }
    }

    /** 跟着电视的进度, 直到装完、没装上或被取消. 装自己时 Izuko 会被系统关掉: 等它重新打开, 报它给的结果 */
    private suspend fun follow() {
        var closing = false
        var misses = 0
        var closed = false
        var waitingResult = 0
        while (true) {
            val state = api.state()
            if (state == null) {
                misses++
                if (closing) {
                    closed = true
                    show(TvAppUpdateProgress.Text.TvClosed)
                } else if (misses >= MAX_MISSES) {
                    show(TvAppUpdateProgress.Text.Unreachable)
                }
                delay(RETRY_INTERVAL)
                continue
            }
            misses = 0
            when {
                state.running -> {
                    closing = state.closing
                    show(state.text?.let(TvAppUpdateProgress.Text::FromTv), state.progress)
                }

                state.phase == "failed" -> {
                    fail(state.text?.let(TvAppUpdateProgress.Text::FromTv))
                    return
                }

                closed && state.lastText != null -> {
                    _progress.value = TvAppUpdateProgress(TvAppUpdateProgress.Text.FromTv(state.lastText), failed = !state.lastOk)
                    return
                }

                // 刚重新打开, 结果还没核对出来
                closed && ++waitingResult <= MAX_MISSES -> Unit

                else -> {
                    _progress.value = TvAppUpdateProgress(state.text?.let(TvAppUpdateProgress.Text::FromTv))
                    return
                }
            }
            delay(POLL_INTERVAL)
        }
    }

    private fun show(text: TvAppUpdateProgress.Text?, progress: Float? = null, working: Boolean = true) {
        _progress.value = TvAppUpdateProgress(text, progress, working = working)
    }

    private fun fail(reason: TvAppUpdateProgress.Text?): Boolean {
        _progress.value = TvAppUpdateProgress(reason, failed = true)
        return false
    }

    private fun accepted(result: TvRemoteResult): Boolean = when (result) {
        is TvRemoteResult.Ok -> true
        is TvRemoteResult.Rejected -> fail(result.message.ifBlank { null }?.let(TvAppUpdateProgress.Text::FromTv))
        TvRemoteResult.Unreachable -> fail(TvAppUpdateProgress.Text.Unreachable)
    }

    private fun TvRemoteResult.Ok.message(): String? = (body["message"] as? JsonPrimitive)?.contentOrNull?.ifBlank { null }

    private companion object {
        val POLL_INTERVAL = 1.seconds
        val RETRY_INTERVAL = 2.seconds

        /** 连着几次读不到才算连不上 */
        const val MAX_MISSES = 3
    }
}
