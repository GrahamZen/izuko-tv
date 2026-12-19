/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.him188.ani.app.domain.subscription.SeriesWorkFormat
import me.him188.ani.app.domain.subscription.SeriesWorkKind
import me.him188.ani.app.domain.subscription.SubscriptionAutomation
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionNewWorks
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.seriesOf
import me.him188.ani.app.ui.downloads.TvSubscribeModel
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.datasources.api.toLocalDateOrNull
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.mp.KoinPlatform
import kotlin.time.Duration.Companion.seconds

/**
 * 新作通知与同系列作品的调试入口, 路径挂在订阅调度的调试区下 (`api/debug/prep/series…`、`newworks…`, 别的见
 * [RemoteDebugSubscriptionSchedule]; 分流见 RemoteDebugActions); 回归清单用:
 *
 * - `POST api/debug/prep/series/run`: 马上对一遍开着新作通知的系列 ([SubscriptionAutomation.checkSeries]; 不等开机后两分钟、
 *   每天一次的那一轮), 返回这次发现的 (`found`: 每个系列 `series`、`name` 与新作 `works` 的 `id`、`name`).
 * - `GET api/debug/prep/newworks`: 开着的新作通知 (整机一份; `watches`: `series`、`name`、`since`、见过的主线作品 `known`
 *   (null = 还没对过)、发现过的 `found` (`id`、`name`、`at`)、此刻通知里列的 `toTell`)、订阅着的每部作品
 *   (`subjects`: `id`、`autoDownload`、`subscribedAt`) 与要告诉用户的事 (`events`, 最近的在前).
 * - `POST api/debug/prep/newworks/on subject=<id> [name=]`: 开这部作品所在系列的新作通知 ([SubscriptionNewWorks.turnOn]), 回同上.
 * - `POST api/debug/prep/newworks/off series=<id>`: 关那一份, 回同上.
 * - `POST api/debug/prep/newworks/forget series=<id> [works=<id,…>]`: 那一份见过的主线作品里去掉这几部 (没给 = 只留认系列的那一部),
 *   下一次对的时候它们算新作 ([SubscriptionNewWorks.debugForget]; 测新作通知), 回同上.
 * - `POST api/debug/prep/series/follow subject=<id> on=0|1`: 订阅 (`on=1`, 不下载) 或取消订阅 (`on=0`) 这部作品, 回同上.
 * - `GET api/debug/prep/series?subject=<id>`: 这部作品的同系列作品 (等关联取完的那一份, 至多等一分钟): 每部 id、名字、
 *   分类 (`category`: tv / movie / ova / other / same_setting)、主线还是番外 (`kind`)、首播、集数、能不能当一季 (`season`);
 *   这个系列开着的新作通知 (`newWorks`: 认系列的那一部, 没开为 null).
 */
internal object RemoteDebugSubscribeSeries {
    private val logger = logger<RemoteDebugSubscribeSeries>()
    private val reads: SubscriptionReads get() = KoinPlatform.getKoin().get()
    private val commands: SubscriptionCommands get() = KoinPlatform.getKoin().get()
    private val newWorks: SubscriptionNewWorks get() = KoinPlatform.getKoin().get()
    private val automation: SubscriptionAutomation get() = KoinPlatform.getKoin().get()

    fun handle(request: LanHttpRequest, model: () -> TvSubscribeModel): JsonObject? {
        val post = request.method == "POST"
        return when (request.path) {
            "api/debug/prep/series/run" -> if (post) runSeries() else null
            "api/debug/prep/series/follow" -> if (post) follow(request.formFields()) else null
            "api/debug/prep/series" -> series(request.query, model())
            "api/debug/prep/newworks" -> newWorksState()
            "api/debug/prep/newworks/on" -> if (post) turnOn(request.formFields()) else null
            "api/debug/prep/newworks/off" -> if (post) turnOff(request.formFields()) else null
            "api/debug/prep/newworks/forget" -> if (post) forget(request.formFields()) else null
            else -> null
        }
    }

    private fun runSeries(): JsonObject {
        val results = runBlocking { automation.checkSeries() }
        logger.info { "Remote debug: checked series: ${results.associate { it.seriesId to it.works.map { work -> work.subjectId } }}" }
        return buildJsonObject {
            put("ok", true)
            put("events", remoteSubscriptionEvents())
            putJsonArray("found") {
                for (result in results) {
                    addJsonObject {
                        put("series", result.seriesId)
                        put("name", result.seriesName)
                        putJsonArray("works") {
                            for (work in result.works) {
                                addJsonObject {
                                    put("id", work.subjectId)
                                    put("name", work.name)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun newWorksState(): JsonObject {
        val (watches, toTell, subjects) = runBlocking {
            Triple(reads.newWorksFlow.first(), reads.newWorksToTellFlow.first(), reads.subscriptionsFlow.first())
        }
        val told = toTell.associate { (watch, works) -> watch.seriesId to works.map { it.subjectId } }
        return buildJsonObject {
            put("ok", true)
            putJsonArray("watches") {
                for (watch in watches) {
                    addJsonObject {
                        put("series", watch.seriesId)
                        put("name", watch.name)
                        put("since", watch.sinceMillis)
                        val known = watch.known
                        if (known == null) put("known", JsonNull) else putJsonArray("known") { known.sorted().forEach { add(it) } }
                        putJsonArray("found") {
                            for (work in watch.found) {
                                addJsonObject {
                                    put("id", work.subjectId)
                                    put("name", work.name)
                                    put("at", work.atMillis)
                                }
                            }
                        }
                        putJsonArray("toTell") { told[watch.seriesId].orEmpty().forEach { add(it) } }
                    }
                }
            }
            putJsonArray("subjects") {
                for ((id, entry) in subjects.entries.sortedBy { it.value.subscribedAtMillis }) {
                    addJsonObject {
                        put("id", id)
                        put("autoDownload", entry.autoDownload)
                        put("subscribedAt", entry.subscribedAtMillis)
                    }
                }
            }
            put("events", remoteSubscriptionEvents())
        }
    }

    /** 表单不对 ([IllegalArgumentException]) 时回 `ok:false` 与哪一项不对, 什么都不改 */
    private inline fun withForm(block: () -> JsonObject): JsonObject = try {
        block()
    } catch (e: IllegalArgumentException) {
        buildJsonObject {
            put("ok", false)
            put("message", e.message.orEmpty())
        }
    }

    private fun turnOn(form: Map<String, String>): JsonObject = withForm {
        val subjectId = form["subject"]?.toIntOrNull() ?: throw IllegalArgumentException("要给 subject")
        val watch = runBlocking { newWorks.turnOn(subjectId, form["name"].orEmpty(), SubscriptionOrigin.User) }
        logger.info { "Remote debug: turned on new works of $subjectId: ${watch != null}" }
        newWorksState()
    }

    private fun turnOff(form: Map<String, String>): JsonObject = withForm {
        val seriesId = form["series"]?.toIntOrNull() ?: throw IllegalArgumentException("要给 series")
        runBlocking { newWorks.turnOff(seriesId, SubscriptionOrigin.User) }
        newWorksState()
    }

    private fun forget(form: Map<String, String>): JsonObject = withForm {
        val seriesId = form["series"]?.toIntOrNull() ?: throw IllegalArgumentException("要给 series")
        val works = form["works"]?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.toSet()
        runBlocking { newWorks.debugForget(seriesId, works) }
        logger.info { "Remote debug: forgot the known works ${works ?: "all"} of new works $seriesId" }
        newWorksState()
    }

    private fun follow(form: Map<String, String>): JsonObject = withForm {
        val subjectId = form["subject"]?.toIntOrNull() ?: throw IllegalArgumentException("要给 subject")
        val on = remoteFlag(form["on"]) ?: throw IllegalArgumentException("要给 on=0|1")
        runBlocking {
            if (on) commands.subscribe(subjectId, SubscriptionOrigin.User) else commands.unsubscribe(subjectId, SubscriptionOrigin.User)
        }
        logger.info { "Remote debug: subject $subjectId subscribed: $on" }
        newWorksState()
    }

    private fun series(query: String, model: TvSubscribeModel): JsonObject {
        val params = query.split("&").mapNotNull { part -> part.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        val subjectId = params["subject"]?.toIntOrNull() ?: return buildJsonObject { put("ok", false); put("message", "要给 subject") }
        return runBlocking {
            val series = withTimeoutOrNull(SERIES_WAIT) { model.seriesWorksOf(subjectId).lastOrNull() }
            val main = series?.works.orEmpty().filter { it.kind == SeriesWorkKind.MAIN }.map { it.node.id }
            val watch = reads.newWorksFlow.first().seriesOf(main + subjectId)
            buildJsonObject {
                put("ok", series != null)
                put("subject", subjectId)
                put("complete", series?.complete == true)
                put("newWorks", watch?.seriesId)
                putJsonArray("works") {
                    for (work in series?.works.orEmpty()) {
                        addJsonObject {
                            put("id", work.node.id)
                            put("name", work.node.nameCn.ifBlank { work.node.name })
                            put(
                                "category",
                                when {
                                    work.kind == SeriesWorkKind.SAME_SETTING -> "same_setting"
                                    work.format == SeriesWorkFormat.TV -> "tv"
                                    work.format == SeriesWorkFormat.MOVIE -> "movie"
                                    work.format == SeriesWorkFormat.OVA -> "ova"
                                    else -> "other"
                                },
                            )
                            put("kind", work.kind.name.lowercase())
                            work.node.airDate.toLocalDateOrNull()?.let { put("airDate", it.toString()) }
                            work.node.episodes?.let { put("episodes", it) }
                            put("season", work.isSeason)
                        }
                    }
                }
            }
        }
    }

    /** 同系列作品至多等这么久 (主线各部的关联一部一个请求) */
    private val SERIES_WAIT = 60.seconds
}

/** 新作通知与同系列那几个调试接口的路径 (见 [RemoteDebugSubscribeSeries]); 别的 `api/debug/prep…` 归调度的调试入口 */
internal fun remoteDebugSubscribeSeriesPath(path: String): Boolean =
    listOf("api/debug/prep/series", "api/debug/prep/newworks").any { path == it || path.startsWith("$it/") }
