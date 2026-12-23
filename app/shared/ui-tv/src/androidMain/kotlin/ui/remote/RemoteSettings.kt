/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.mp.KoinPlatform

/**
 * Web 控制台的「设置」标签: 只收**要打字**的设置 —— 设置清单里的表单 ([RemoteSettingsForms]: 代理、镜像与图片地址、字幕组、
 * BT 的 tracker 与 Peer 规则、PikPak 账号等, 卡片照表单画) —— 和要存取文件的设置备份 ([RemoteSettingsBackup]), 开关类设置留在电视上改:
 * 改完要当场看效果的东西, 放到手机上反而得来回抬头. 例外是在手机上就要当场改的: Bangumi 的各条线路 ([RemoteBangumiRoutes], 登录时才发现连不上)、代理方式 (跟着代理那张表单)、
 * 弹幕屏蔽词的启停与删除 ([RemoteDanmakuRules]). 另有控制台自己的两个开关 (从手机打开、后台保持连接, 见 [TvRemoteControl]);
 * debug 包另有「调试」组, 放开发时临时要调的开关 (见 [RemoteDebugSettings]).
 */
internal object RemoteSettings {
    private val logger = logger<RemoteSettings>()

    private val settingsRepository: SettingsRepository get() = KoinPlatform.getKoin().get()

    /** 处理 `api/settings` 下的请求; 路径或方法不认识返回 null. */
    fun handle(request: LanHttpRequest): JsonObject? {
        val get = request.method == "GET" || request.method == "HEAD"
        val post = request.method == "POST"
        return runCatching {
            when {
                request.path == "api/settings" && get -> state()
                // 「调试」组的只读卡片: 播放链路探针 (debug 包才给, 见 RemoteDebugProbes)
                request.path == "api/settings/debug/probes" && get -> RemoteDebugProbes.probes()
                // 「维护」里的设置备份 (导出成文件 / 从文件导入), 见 RemoteSettingsBackup
                request.path.startsWith("api/settings/backup/") -> RemoteSettingsBackup.handle(request)
                // 「网络」组的 Bangumi 线路开关 (GET 读、POST 改)
                request.path == RemoteBangumiRoutes.PATH -> RemoteBangumiRoutes.handle(request)
                // 「播放与弹幕」组的弹幕屏蔽词: 总开关、逐条启停与删除 (GET 读、POST 改)
                request.path == RemoteDanmakuRules.PATH -> RemoteDanmakuRules.handle(request)
                !post -> null
                // 清单里的表单: 存、按卡片上的按钮
                request.path.startsWith("api/settings/form/") -> RemoteSettingsForms.handle(request)
                request.path == "api/settings/bangumi/cred" -> setMirrorCredentials(request)
                // 「调试」组 (debug 包才收, 见 RemoteDebugSettings)
                request.path == "api/settings/debug/set" -> request.formFields().let { form ->
                    RemoteDebugSettings.set(settingsRepository, form["key"].orEmpty(), form["value"].orEmpty())
                }
                // 「切到电视前台」开关, 状态与授权都在 TvRemoteControl
                request.path == "api/settings/front" -> TvRemoteControl.setBringToFront(request.formFields()["on"] == "1")
                // 「退出 Ani 后保留 Web 控制台」开关, 同样在 TvRemoteControl
                request.path == "api/settings/keep" -> TvRemoteControl.setKeepAlive(request.formFields()["on"] == "1")
                else -> null
            }
        }.getOrElse {
            logger.warn(it) { "Remote settings request failed: ${request.method} ${request.path}" }
            result(false, tr("操作失败：{0}", it.message ?: it::class.simpleName))
        }
    }

    private fun state(): JsonObject = runBlocking {
        // 挂起调用都放在 buildJsonObject 外面 (它的构建块不是协程)
        val forms = RemoteSettingsForms.describe()
        val debug = if (RemoteDebugSettings.enabled) RemoteDebugSettings.describe(settingsRepository) else null
        buildJsonObject {
            put("forms", forms)
            debug?.let { put("debug", it) }
            put("front", TvRemoteControl.frontState())
            put("keep", TvRemoteControl.keepState())
        }
    }

    /**
     * 只改「登录与收藏同步也经过镜像」, 连接方式不动: 账号卡片上经镜像时那颗按钮用 (网页那边先弹风险确认).
     * 经第三方镜像时不打开它就登录不了 —— 带凭证的请求会被留在官方, 而官方连不上.
     */
    private fun setMirrorCredentials(request: LanHttpRequest): JsonObject {
        val on = request.formFields()["on"] == "1"
        runBlocking { settingsRepository.bangumiEndpointSettings.update { copy(allowCredentialsViaMirror = on) } }
        logger.info { "Remote control set allowCredentialsViaMirror=$on" }
        return result(true, if (on) tr("已打开：登录与收藏同步也经过镜像") else tr("已关闭：登录与收藏同步不经过镜像"))
    }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }
}
