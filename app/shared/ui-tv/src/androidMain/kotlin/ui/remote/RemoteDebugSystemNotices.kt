/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.BackgroundRefresh
import me.him188.ani.app.platform.SystemNotification
import me.him188.ani.app.platform.SystemNotifier
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.notice.TvSystemNotices
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration.Companion.minutes

/**
 * 调试: 平板模式的系统通知与后台刷新 (见 TvSystemNotices、AndroidSystemNotifier、AndroidBackgroundRefresh; iPad 的调试接口有同样的几条).
 * 只有 debug 包能用 (经 [RemoteDebugActions]). 电视模式不接系统通知, `supported` 为 false.
 *
 * - `GET api/debug/system-notices`: 权限、设置、前后台、发过的、记着的、后台刷新登记的活、间隔、上次排的闹钟、最近几次跑的记录
 * - `POST api/debug/system-notices/test` `[title=…] [body=…] [key=<通知的键>]`: 发一条测试通知; 给了 `key` 时点开它等于打开通知弹窗停在那一条
 * - `POST api/debug/system-notices/authorize`: 向系统要权限 (平板上弹系统的权限框, 不等用户选, 结果看 `GET`)
 * - `POST api/debug/system-notices/refresh`: 现在把后台刷新的活跑一遍 (原因记成 debug)
 * - `POST api/debug/system-notices/schedule` `[minutes=…]`: 改「跑完之后过多久再叫」并马上排一次闹钟
 */
internal object RemoteDebugSystemNotices {
    private fun notifier(): SystemNotifier? = runCatching { GlobalKoin.get<SystemNotifier>() }.getOrNull()

    fun handle(request: LanHttpRequest, scope: CoroutineScope): JsonObject? {
        val post = request.method == "POST"
        return when (request.path) {
            "api/debug/system-notices" -> runBlocking { state() }
            "api/debug/system-notices/test" -> if (post) test(request.formFields()) else null
            "api/debug/system-notices/authorize" -> if (post) authorize(scope) else null
            "api/debug/system-notices/refresh" -> if (post) runBlocking { refresh() } else null
            "api/debug/system-notices/schedule" -> if (post) schedule(request.formFields()) else null
            else -> null
        }
    }

    private suspend fun state(): JsonObject {
        val n = notifier()
        return buildJsonObject {
            put("ok", true)
            put("supported", n != null)
            put("started", TvSystemNotices.isStarted)
            put("enabled", TvSystemNotices.enabled.first())
            if (n != null) {
                put("authorization", n.authorization().name)
                put("appActive", n.appActive.value)
            }
            putJsonArray("sent") {
                for (s in TvSystemNotices.sent.value) addJsonObject {
                    put("at", s.atMillis)
                    put("id", s.id)
                    put("title", s.title)
                }
            }
            putJsonArray("records") {
                for (r in TvSystemNotices.recordsSnapshot.takeLast(30)) add((if (r.delivered) "delivered " else "") + r.id)
            }
            putJsonArray("jobs") { BackgroundRefresh.jobNames.forEach { add(it) } }
            BackgroundRefresh.scheduler?.let { s ->
                put("intervalMinutes", s.interval.inWholeMinutes)
                put("lastSubmit", s.lastSubmitText)
            }
            putJsonArray("runs") {
                for (run in BackgroundRefresh.runs.value.take(30)) addJsonObject {
                    put("at", run.atMillis)
                    put("reason", run.reason)
                    put("durationMillis", run.durationMillis)
                    putJsonArray("results") { run.results.forEach { add(it) } }
                }
            }
        }
    }

    private fun test(form: Map<String, String>): JsonObject {
        val n = notifier() ?: return result(false, "no system notifier (TV mode)")
        val now = currentTimeMillis()
        n.post(
            SystemNotification(
                id = "debug-$now",
                title = form["title"]?.takeIf { it.isNotBlank() } ?: "Izuko test notification",
                body = form["body"]?.takeIf { it.isNotBlank() },
                group = "debug",
                payload = form["key"].orEmpty(),
            ),
        )
        return result(true, "posted debug-$now")
    }

    private fun authorize(scope: CoroutineScope): JsonObject {
        val n = notifier() ?: return result(false, "no system notifier (TV mode)")
        scope.launch { n.requestAuthorization() }
        return result(true, "requested")
    }

    private suspend fun refresh(): JsonObject {
        val run = BackgroundRefresh.runAll("debug")
        return buildJsonObject {
            put("ok", true)
            put("durationMillis", run.durationMillis)
            putJsonArray("results") { run.results.forEach { add(it) } }
        }
    }

    private fun schedule(form: Map<String, String>): JsonObject {
        val s = BackgroundRefresh.scheduler ?: return result(false, "no background refresh (TV mode)")
        val minutes = form["minutes"]?.toLongOrNull()
        val accepted = if (minutes != null) {
            s.setInterval(minutes.coerceIn(1, 24 * 60).minutes)
            s.lastSubmitText?.contains("accepted true") == true
        } else {
            s.schedule()
        }
        return buildJsonObject {
            put("ok", accepted)
            put("intervalMinutes", s.interval.inWholeMinutes)
            put("lastSubmit", s.lastSubmitText)
        }
    }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }
}
