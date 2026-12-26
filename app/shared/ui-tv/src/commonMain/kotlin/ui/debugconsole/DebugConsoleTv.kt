/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.debugconsole

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.domain.tvremote.KnownTv
import me.him188.ani.app.domain.tvremote.TvLaunchQrMode
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteNoticeAction
import me.him188.ani.app.domain.tvremote.TvRemoteNotices
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.domain.tvremote.sync.TvSyncSide
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.main.TouchTvPanel
import me.him188.ani.app.ui.remote.socket.LanSocketRequest

/**
 * 调试接口里的「电视」(手机遥控电视, 见 docs/contributing/code/tv-remote.md). 回的地址只有 `IP:端口`, 不带控制台口令:
 * - `api/tv`: 连着哪台、「播放到电视」开没开、绑定过的、同步状态、电视的通知 (数字、要弹的、整份列表与每条的操作)、面板开没开
 * - `api/tv/connect` (`root` 控制台地址, `name`, `cast` = 0 时连上后关掉「播放到电视」); `api/tv/switch` (`host` = 绑定过的那台的 `IP:端口`);
 *   `api/tv/cast` (`on` = 1 / 0); `api/tv/disconnect`; `api/tv/forget` (`host`); `api/tv/sync` 马上同步
 * - `api/tv/sync-items` (`items` = 逗号隔开的 `TvSyncItem.code`): 同「与其他设备同步」那一页勾选后点「保存并同步」; `api/tv/sync-resolve` (`item`, `side` = PHONE / TV): 两边不一样的用哪边的
 * - `api/tv/panel` (`key` 直接翻到那一条通知; `close` = 1 关掉): 开顶上「电视」按钮的那个面板
 * - `api/tv/qr-mode` (`mode` = Ask / Auto / Keep): 电视启动时的二维码还开着时怎么办
 */
internal object DebugConsoleTv {
    private val link get() = GlobalKoin.get<TvRemoteLink>()
    private val notices get() = GlobalKoin.get<TvRemoteNotices>()

    fun state(): JsonObject = buildJsonObject {
        link.target.value?.let { target ->
            putJsonObject("target") {
                put("host", SettingsBackupFromDevice.hostOf(target.root))
                put("name", link.nameOf(target.root))
                put("cast", target.enabled)
            }
        }
        putJsonArray("known") {
            for (tv in link.known.value) addJsonObject {
                put("host", tv.host)
                put("name", tv.name)
                if (tv.syncOnly) put("syncOnly", true)
            }
        }
        put("sync", GlobalKoin.get<TvRemoteSync>().status.value.toString())
        val syncItems = GlobalKoin.get<TvSyncItems>()
        syncItems.chosen.value?.let { chosen -> put("syncItems", chosen.joinToString(",") { it.code }) }
        syncItems.account.value?.let { account ->
            put("syncAccountItems", account.chosen.joinToString(","))
            put("syncSince", account.since)
        }
        put("syncAnswered", syncItems.answeredAt.value)
        putJsonObject("syncDevices") {
            for ((root, status) in GlobalKoin.get<TvRemoteSync>().devices.value) put(SettingsBackupFromDevice.hostOf(root), status.toString())
        }
        val itemsState = GlobalKoin.get<TvRemoteSync>().itemsState.value
        put("syncOthers", itemsState.others.joinToString(",") { it.code })
        put("syncDeclined", itemsState.declined.joinToString(",") { it.code })
        putJsonArray("syncConflicts") {
            for (c in itemsState.conflicts) addJsonObject {
                put("item", c.item.code)
                put("key", c.key)
                put("phone", c.phone)
                put("tv", c.tv)
            }
        }
        put("qrMode", link.launchQrMode.value.name)
        put("panel", TouchTvPanel.request != null)
        put("unseen", notices.unseenCount.value)
        putJsonArray("arrivals") { notices.arrivals.value.forEach { addJsonObject { put("key", it.key) } } }
        notices.items.value?.let { items ->
            putJsonArray("notices") {
                for (n in items) addJsonObject {
                    put("key", n.key)
                    put("title", n.title)
                    n.subject?.let { put("subject", it) }
                    put("tvOnly", n.tvOnly)
                    put("seen", n.seen)
                    put("read", n.read)
                    n.consoleHref?.let { put("console", it) }
                    putJsonArray("actions") {
                        for (a in n.actions) addJsonObject {
                            put("label", a.label)
                            put("how", a.how.describe())
                        }
                    }
                }
            }
        }
    }

    private fun TvRemoteNoticeAction.How?.describe(): String = this?.toString() ?: "OnTv"

    private fun known(request: LanSocketRequest): KnownTv? = link.known.value.firstOrNull { it.host == request.params["host"] }

    /** [path] 是 `api/tv/` 后面那一段; 做不成时回原因 */
    suspend fun handle(path: String, request: LanSocketRequest): String? {
        when (path) {
            "connect" -> {
                val root = request.params["root"].orEmpty()
                if (!root.startsWith("http://") || !root.endsWith("/")) return "needs root (http://ip:port/token/)"
                link.connect(root, request.params["name"].orEmpty())
                if (request.params["cast"] == "0") link.setEnabled(false)
            }

            "switch" -> link.switchTo((known(request) ?: return "unknown host").root)
            "forget" -> link.forget((known(request) ?: return "unknown host").root)
            "disconnect" -> link.disconnect()
            "cast" -> link.setEnabled(request.params["on"] == "1")
            "sync" -> GlobalKoin.get<TvRemoteSync>().syncNow()
            "sync-items" -> GlobalKoin.get<TvRemoteSync>().choose(TvSyncItem.ofCodes(request.params["items"].orEmpty().split(',')))
            "sync-resolve" -> {
                val side = TvSyncSide.entries.firstOrNull { it.name == request.params["side"] } ?: return "needs side (PHONE / TV)"
                val sync = GlobalKoin.get<TvRemoteSync>()
                sync.resolve(sync.itemsState.value.conflicts.filter { it.item.code == request.params["item"] }.associateWith { side })
            }

            "panel" -> if (request.params["close"] == "1") TouchTvPanel.close() else TouchTvPanel.open(request.params["key"]?.ifBlank { null })
            "qr-mode" -> link.setLaunchQrMode(TvLaunchQrMode.entries.firstOrNull { it.name == request.params["mode"] } ?: return "needs mode")
            else -> return "unknown path"
        }
        return null
    }
}
