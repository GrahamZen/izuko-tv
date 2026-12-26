/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.debugconsole

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.remote.socket.LanSocketServer
import me.him188.ani.app.ui.settings.tv.TvDebugConsoleEntry
import me.him188.ani.app.ui.settings.tv.TvSettingsPlatform
import me.him188.ani.app.ui.subject.episode.RetainedPlaybackSessionHolder
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.readText
import me.him188.ani.utils.io.writeText
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** 调试接口要的平台能力 (见 [DebugConsole.start]). */
class DebugConsoleConfig(
    /** 端口与口令存在这里 (一行 `端口 口令`), 重启后地址不变. */
    val stateFile: SystemPath,
    /** 日志目录 (`app.<日期>.log`). */
    val logsDir: SystemPath,
    /** 把还在缓冲里的日志写进文件. */
    val flushLogs: () -> Unit,
    /** 当前画面的 PNG, 在主线程上调; 取不到为 null. */
    val screenshotPng: suspend () -> ByteArray?,
    /** 放进系统剪贴板. */
    val copyText: (String) -> Unit,
    /**
     * 原生视图层级的文字版 (一行一个视图: 类名、图层、位置大小、底色、透明度…, 见 `api/views`), 在主线程上调; [coloredOnly] 时只列有底色的.
     * 平台没有时 null.
     */
    val viewTree: ((coloredOnly: Boolean) -> String)? = null,
    /** 屏上的元素 (见 `api/ui`); 平台没有时 null. */
    val ui: DebugConsoleUi? = null,
)

/**
 * debug 包的调试接口: 开发机经局域网连进来读状态、驱动播放器与导航、取日志与截图. 给没有 Web 控制台的端 (iOS) 用,
 * 接口的样子照 Web 控制台 (同名接口返回同样的字段), 开发机上的控制台脚本两边都能用. 接口列表见 [handleDebugConsoleRequest].
 *
 * 地址 `http://<本机 IP>:<端口>/<口令>/`; 口令之外的路径一律 404. 设置 → 调试里列出地址 (点一下复制, 见 [withDebugConsole]).
 * 请求逐个在主线程上处理 (播放器与导航都只能在主线程上碰).
 */
object DebugConsole {
    private val logger = logger("DebugConsole")

    private val _url = MutableStateFlow<String?>(null)

    /** 完整地址; 没在监听或没拿到本机地址时为 null. */
    val url: StateFlow<String?> = _url.asStateFlow()

    @Volatile
    internal var config: DebugConsoleConfig? = null
        private set

    /** 界面根部登记的导航 (见 [DebugConsoleTargets]). */
    @Volatile
    internal var navigator: AniNavigator? = null

    /** 界面根部登记的保留会话: 播放器接口经它拿当前的 EpisodeViewModel (保留会话关着时没有). */
    @Volatile
    internal var playback: RetainedPlaybackSessionHolder? = null

    /** 起服务 (只起一次). 由 debug 包的启动流程调用. */
    fun start(config: DebugConsoleConfig) {
        if (this.config != null) return
        this.config = config
        CoroutineScope(SupervisorJob() + Dispatchers.IO_ + CoroutineName("DebugConsole")).launch {
            try {
                serve(config)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.warn(e) { "Debug console stopped" }
            }
        }
    }

    private suspend fun serve(config: DebugConsoleConfig) {
        val saved = runCatching { config.stateFile.readText() }.getOrNull()?.trim()?.split(' ')
        val savedPort = saved?.getOrNull(0)?.toIntOrNull()
        val savedToken = saved?.getOrNull(1)
        val token = savedToken?.takeIf { it.length >= TOKEN_LENGTH } ?: newToken()
        LanSocketServer(
            "Debug console",
            maxBodyBytes = MAX_BODY,
            onReachable = { host, port -> _url.value = host?.let { "http://$it:$port/$token/" } },
            respond = { request ->
                request.under(token)?.let { inside -> withContext(Dispatchers.Main) { handleDebugConsoleRequest(inside, config) } }
            },
        ).serve(savedPort ?: DEFAULT_PORT) { port ->
            if (savedPort != port || savedToken != token) {
                runCatching { config.stateFile.writeText("$port $token") }
                    .onFailure { logger.warn(it) { "Failed to save debug console address" } }
            }
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun newToken(): String = Uuid.random().toHexString().take(TOKEN_LENGTH)

    fun copy(text: String) {
        config?.copyText?.invoke(text)
    }

    private const val DEFAULT_PORT = 8790
    private const val TOKEN_LENGTH = 16
    private const val MAX_BODY = 1024 * 1024
}

/** 界面根部 (触屏) 把导航与保留会话登记给调试接口; 调试接口没起时什么都不做. */
@Composable
fun DebugConsoleTargets(navigator: AniNavigator, playback: RetainedPlaybackSessionHolder) {
    if (DebugConsole.config == null) return
    DisposableEffect(navigator, playback) {
        DebugConsole.navigator = navigator
        DebugConsole.playback = playback
        onDispose {
            if (DebugConsole.navigator === navigator) DebugConsole.navigator = null
            if (DebugConsole.playback === playback) DebugConsole.playback = null
        }
    }
}

/** 设置页用的平台: 调试接口起了就在「调试」里列出它的地址 (见 [TvSettingsPlatform.debugConsole]). */
fun TvSettingsPlatform.withDebugConsole(): TvSettingsPlatform {
    if (DebugConsole.config == null) return this
    return object : TvSettingsPlatform by this {
        override val debugConsole: TvDebugConsoleEntry = object : TvDebugConsoleEntry {
            override val url: Flow<String?> get() = DebugConsole.url
            override fun copy(url: String) = DebugConsole.copy(url)
        }
    }
}
