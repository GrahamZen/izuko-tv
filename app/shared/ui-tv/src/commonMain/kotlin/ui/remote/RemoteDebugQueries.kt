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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.data.repository.media.PlaybackLineageRepository
import me.him188.ani.app.domain.episode.GetSubjectEpisodeInfoBundleFlowUseCase
import me.him188.ani.app.domain.episode.GetSubjectEpisodeInfoBundleFlowUseCase.SubjectIdAndEpisodeId
import me.him188.ani.app.domain.media.fetch.episodeFetchRequest
import me.him188.ani.app.domain.media.query.Query
import me.him188.ani.app.domain.media.query.QueryCenter
import me.him188.ani.app.domain.media.query.QueryHolds
import me.him188.ani.app.domain.media.query.QueryKey
import me.him188.ani.app.domain.media.query.QueryResult
import me.him188.ani.app.domain.media.query.QueryState
import me.him188.ani.app.domain.media.query.QueryWhat
import me.him188.ani.app.domain.media.query.SiteBudget
import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.datasources.api.Media
import me.him188.ani.utils.platform.currentTimeMillis
import org.koin.mp.KoinPlatform
import java.net.URLDecoder
import kotlin.time.Duration.Companion.seconds

/**
 * 调试: 直接对查询中心 ([QueryCenter]) 提交查询、看排队与挡, 上机测查询中心用 (设计见 docs/contributing/code/media/query-center.md).
 * 只有 debug 包能用 (经 [RemoteDebugActions]).
 *
 * - `POST api/debug/queries/submit` `source=<数据源 id> what=search|location|latest [subject=<条目 id> episode=<剧集 id>]
 *   [urgency=Interactive|Event|Periodic|Bulk] [fresh=1] [wait=<秒>]`: 提交一个查询. `search` / `location` 要条目与剧集, 请求同播放的建法;
 *   `location` 用这部记住的播放线索 (不给 `source` 时用线索的源). `fresh=1` 要此刻之后取的, 否则存着的都算够新. 档默认 `Interactive`.
 *   给了 `wait` 时等到查完 (至多那么多秒, 不超过 [MAX_WAIT]) 再答, 否则当场给键与此刻的状态.
 * - `GET api/debug/queries`: 各查询的状态 (从早到晚) 与存着的结果占了多少.
 * - `GET api/debug/queries/sites`: 启用着的源所在的各站: 在不在查、排着几个、这一小时真发了几次、冷却到几时.
 * - `GET api/debug/queries/holds`: 全局挡的输入 (网络、播放页、内存)、模拟着的挡、要登录的网盘.
 * - `POST api/debug/queries/hold` / `…/release` `kind=Offline|Playing|LowMemory`: 模拟这种挡 / 放开.
 * - `POST api/debug/queries/forget` `[key=<键>]`: 不要这个键存着的结果 (不给时全不要), 下次真查.
 * - `POST api/debug/queries/budget/reset` `[site=<站>]`: 清掉站点额度记的次数 ([SiteBudget.clear]; 不给时全清), 走查一条接一条重订同几部时用;
 *   冷却不在这里清. 答清了几个站.
 * - `GET api/debug/queries/log[?key=<键>]`: 查询日志 (给了键只看这个键的).
 */
internal object RemoteDebugQueries {
    private const val PREFIX = "api/debug/queries"

    /** `wait` 至多等这么久 */
    private val MAX_WAIT = 120.seconds

    /** 一个结果里至多列几条 */
    private const val MAX_LISTED = 20

    /** 读条目与剧集信息至多等这么久 */
    private val BUNDLE_TIMEOUT = 30.seconds

    private val center: QueryCenter get() = KoinPlatform.getKoin().get()

    fun handles(path: String): Boolean = path == PREFIX || path.startsWith("$PREFIX/")

    fun handle(request: LanHttpRequest): JsonObject? {
        val post = request.method == "POST"
        return runBlocking {
            when (request.path.removePrefix(PREFIX)) {
                "" -> if (post) null else states()
                "/submit" -> if (post) submit(request.formFields()) else null
                "/sites" -> if (post) null else sites()
                "/holds" -> if (post) null else holds()
                "/hold" -> if (post) simulate(request.formFields()["kind"], on = true) else null
                "/release" -> if (post) simulate(request.formFields()["kind"], on = false) else null
                "/forget" -> if (post) forget(request.formFields()["key"]) else null
                "/budget/reset" -> if (post) resetBudget(request.formFields()["site"]) else null
                "/log" -> if (post) null else log(request.queryParam("key"))
                else -> null
            }
        }
    }

    private suspend fun submit(form: Map<String, String>): JsonObject {
        val urgency = form["urgency"]?.let { name -> Urgency.entries.firstOrNull { it.name == name } ?: return result(false, "urgency: $name") }
            ?: Urgency.Interactive
        val fetchedAfter = if (form["fresh"] == "1") currentTimeMillis() else 0L
        val query = when (val what = form["what"]) {
            "latest" -> Query(form["source"] ?: return result(false, "要 source"), QueryWhat.Latest, fetchedAfter, urgency)

            "search", "location" -> {
                val subjectId = form["subject"]?.toIntOrNull() ?: return result(false, "要 subject")
                val episodeId = form["episode"]?.toIntOrNull() ?: return result(false, "要 episode")
                val koin = KoinPlatform.getKoin()
                val bundle = withTimeoutOrNull(BUNDLE_TIMEOUT) {
                    koin.get<GetSubjectEpisodeInfoBundleFlowUseCase>()(flowOf(SubjectIdAndEpisodeId(subjectId, episodeId))).first()
                } ?: return result(false, "条目 $subjectId 第 $episodeId 集的信息读不出来")
                val request = episodeFetchRequest(bundle, koin.getOrNull(), koin.get())
                if (what == "search") {
                    Query(form["source"] ?: return result(false, "要 source"), QueryWhat.Search(request), fetchedAfter, urgency)
                } else {
                    val lineage = koin.get<PlaybackLineageRepository>().lineageOf(subjectId)
                        ?: return result(false, "条目 $subjectId 没有记住的播放线索")
                    val source = form["source"] ?: lineage.mediaSourceId
                    if (source != lineage.mediaSourceId) return result(false, "记住的线索在 ${lineage.mediaSourceId}, 不在 $source")
                    Query(source, QueryWhat.Location(lineage, request), fetchedAfter, urgency)
                }
            }

            else -> return result(false, "what: search|location|latest")
        }
        val wait = form["wait"]?.toIntOrNull()?.seconds?.coerceAtMost(MAX_WAIT)
        val shown = if (wait == null) {
            center.submit(query).value
        } else {
            withTimeoutOrNull(wait) { center.answer(query) } ?: center.stateOf(query.key)?.value ?: QueryState.Idle
        }
        return buildJsonObject {
            put("ok", true)
            put("key", query.key.toString())
            put("fetchedAfter", fetchedAfter)
            (query.what as? QueryWhat.Location)?.let { put("lineage", it.lineage.toString()) }
            putJsonObject("state") { putState(shown) }
        }
    }

    private suspend fun states(): JsonObject {
        val (keys, bytes) = center.storeUsage()
        return buildJsonObject {
            put("ok", true)
            putJsonObject("store") {
                put("keys", keys)
                put("bytes", bytes)
            }
            putJsonArray("queries") {
                for ((key, state) in center.states()) addJsonObject {
                    put("key", key.toString())
                    putState(state)
                }
            }
        }
    }

    private suspend fun sites(): JsonObject {
        val sites = center.sites()
        return buildJsonObject {
            put("ok", true)
            putJsonArray("sites") {
                for (site in sites) addJsonObject {
                    put("site", site.site)
                    putJsonArray("sources") { site.sources.forEach { add(it) } }
                    put("running", site.running)
                    put("waiting", site.waiting)
                    put("sentLastHour", site.sentLastHour)
                    site.coolingUntil?.let { put("coolingUntil", it) }
                }
            }
        }
    }

    private fun holds(): JsonObject {
        val holds = center.holds
        val inputs = holds.inputs()
        return buildJsonObject {
            put("ok", true)
            put("networkAvailable", inputs.networkAvailable)
            put("playingOnScreen", inputs.playingOnScreen)
            put("lowMemory", inputs.lowMemory)
            putJsonArray("simulating") { holds.simulating.value.forEach { add(it.name) } }
            putJsonArray("drivesNeedingLogin") { holds.drivesNeedingLogin.value.forEach { add(it) } }
        }
    }

    private fun simulate(kind: String?, on: Boolean): JsonObject {
        val simulated = QueryHolds.Simulated.entries.firstOrNull { it.name == kind }
            ?: return result(false, "kind: ${QueryHolds.Simulated.entries.joinToString("|")}")
        center.holds.simulate(simulated, on)
        return holds()
    }

    private suspend fun forget(key: String?): JsonObject {
        center.forget(key?.let(::keyOf))
        return result(true, if (key == null) "forgot all" else "forgot $key")
    }

    private suspend fun resetBudget(site: String?): JsonObject = buildJsonObject {
        put("ok", true)
        put("cleared", KoinPlatform.getKoin().get<SiteBudget>().clear(site))
    }

    private fun log(key: String?): JsonObject = buildJsonObject {
        put("ok", true)
        val entries = key?.let { center.log.entriesOf(keyOf(it)) } ?: center.log.entries()
        putJsonArray("entries") {
            for (entry in entries) addJsonObject {
                put("at", entry.atMillis)
                put("key", entry.key.toString())
                put("urgency", entry.urgency.name)
                put("event", entry.event.name)
                put("detail", entry.detail)
            }
        }
    }

    private fun JsonObjectBuilder.putState(state: QueryState) {
        put("state", state::class.simpleName)
        when (state) {
            QueryState.Idle, QueryState.Submitted, QueryState.NeedsCaptcha -> Unit
            is QueryState.Queued -> put("position", state.position)
            is QueryState.Running -> putMedia(state.results)
            is QueryState.Cooling -> put("until", state.untilMillis)
            is QueryState.Held -> put("hold", state.hold.toString())
            is QueryState.Failed -> {
                put("kind", state.kind.name)
                put("reason", state.reason)
            }

            is QueryState.NotAllowed -> put("reason", state.reason)

            is QueryState.Done -> {
                put("fetchedAt", state.fetchedAt)
                put("sent", state.sent)
                when (val result = state.result) {
                    is QueryResult.Found -> {
                        put("relocated", result.relocated)
                        putMedia(result.media)
                    }

                    is QueryResult.Feed -> {
                        put("newTitles", result.newTitles.size)
                        result.coverage?.let { put("coverageMinutes", it.inWholeMinutes) }
                        putJsonArray("titles") { result.newTitles.take(MAX_LISTED).forEach { add(it.title) } }
                    }
                }
            }
        }
    }

    private fun JsonObjectBuilder.putMedia(media: List<Media>) {
        put("media", media.size)
        putJsonArray("sample") {
            for (m in media.take(MAX_LISTED)) addJsonObject {
                put("title", m.originalTitle)
                m.episodeRange?.let { put("episodes", it.toString()) }
            }
        }
    }

    /** 键的写法同 [QueryKey.toString]: `源/其余` */
    private fun keyOf(text: String): QueryKey = QueryKey(text.substringBefore('/'), text.substringAfter('/'))

    private fun LanHttpRequest.queryParam(name: String): String? =
        query.split('&').firstOrNull { it.substringBefore('=') == name }
            ?.substringAfter('=', "")
            ?.let { URLDecoder.decode(it, "UTF-8") }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }
}
