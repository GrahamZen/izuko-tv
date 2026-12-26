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
import me.him188.ani.app.data.repository.episode.EpisodeCollectionRepository
import me.him188.ani.app.data.repository.episode.setEpisodeWatched
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.schedule.debugSubscriptionCleanSlate
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.app.domain.subscription.schedule.SelectionItem
import me.him188.ani.app.domain.subscription.schedule.SourceListing
import me.him188.ani.app.domain.media.query.QueryCenter
import me.him188.ani.app.domain.subscription.coordinator.CoordinatorSnapshot
import me.him188.ani.app.domain.subscription.coordinator.SubscriptionCoordinator
import me.him188.ani.app.domain.subscription.schedule.SubscriptionVersionPreferences
import me.him188.ani.app.domain.subscription.schedule.VersionListView
import me.him188.ani.app.domain.subscription.schedule.VersionListing
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceSet
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import org.koin.mp.KoinPlatform
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * 订阅协调器的调试入口 (`api/debug/prep...`): 测试用, 正式的入口在电视上与控制台「设置 → 订阅」. 查询中心的清缓存与挡在 `api/debug/queries`,
 * 下载监督的各份与问题在 `api/debug/downloads`.
 *
 * - `GET api/debug/prep`: 协调器现在的样子: 选版本被什么挡着 (`busy`, 查询中心的挡)、整机挡着 (`deviceHold`)、下次醒、算了几轮、选版本的进度 (`selection`),
 *   各部的版本 (`mode`、`auto`、`pinned`、`miss`)、下载计划, 与每一集现算的阶段 (`stage`、该看的时刻 `due`、不让查 `hold`、订阅下的那一份 `download`、卡住了另找的 `elsewhere`…).
 *   `decisions` 是最近的决定 (时刻、作品、动作、原因、照哪一次查询定的 `query`, 能对到查询中心的日志), 最近的在前;
 *   `coordinator` 是规则给的需要 (`needs`: 源、要晚于、档、为什么)、要下的、后台选版本开始的时刻、协调器为各部记的.
 * - `POST api/debug/prep/run`: 马上重算一遍, 不等下一次醒.
 * - `POST api/debug/prep/versions subject=<条目 id> [episode=<分集 id>] [force=1]`: 列这一部 (那一集) 的版本, 存着的清单没过期就用它, `force=1` 照样重列;
 *   结果用 `GET api/debug/prep/versions?subject=<条目 id>[&episode=<分集 id>]` 取 (边查边多, 带各源的情况); 偏好内的版本带在偏好里的档
 *   (`rank`: 分辨率.字幕语言.字幕组, 见 PreferenceRank).
 * - `POST api/debug/prep/request subject=<条目 id> episodes=<分集 id,…> [pick=<序号>]`: 要下这几集; 只给一集时 `pick` 是那一集版本列表里第几行 (先列), 不给就照版本找.
 * - `POST api/debug/prep/delete subject=<条目 id> episodes=<分集 id,…>`: 删掉 (或取消) 这几集订阅下的那一份, 记进跳过的集.
 * - `POST api/debug/prep/watched subject=<条目 id> episode=<分集 id> [watched=0]`: 把这一集标成看过 (`watched=0` 标回没看过).
 * - `POST api/debug/prep/unlook subject=<条目 id> episode=<分集 id>`: 这一集各个需要在查询中心存着的结果不要了 (下一次真查).
 * - `POST api/debug/prep/late subject=<条目 id> episode=<分集 id>`: 把这一集在用的那一路上当场算成断更 (只拨给规则的时刻, 放在内存里, 重启后不再拨着),
 *   下一次重算照常办 (只为这一集在全部来源里另找, 整部的版本不换).
 *   不行的 (没播出、不下也不盯、订阅已经建了那一份…) 回 `ok=false` 与原因.
 * - `GET api/debug/prep/cost`: 下次醒的时刻, 各站这一小时真发的请求数、冷却到几点 (查询中心记的).
 *
 * 测引擎时用的 (读写层的正式调试接口另有):
 * - `POST api/debug/prep/clean subjects=<条目 id,…>`: 从干净状态开始 —— 订阅全清、协调器记的与查询中心存着的结果全清, 本机缓存只删这几部与同系列的
 *   (照缓存记录定删哪几份, 刚启动还没恢复出来的等它出来再删, 至多 45 秒); 限时内有没删成的回 `ok=false` 与 `notDeleted`, 再来一次.
 * - `POST api/debug/prep/subscribe subject=<条目 id> [download=1]`: 订上 (照默认设置); `download=1` 当场打开下载.
 * - `POST api/debug/prep/unsubscribe subject=<条目 id>`、`POST api/debug/prep/switch subject=<条目 id> on=0|1 [chosen=<分集 id,…>] [unchosen=<分集 id,…>]`
 *   (开关下载; `chosen` / `unchosen` 是选集弹窗里勾上的、去掉勾的已播出集, 没给的不动).
 * - `POST api/debug/prep/version subject=<条目 id> (pick=<版本列表第几行> | auto=1)`: 换版本 (没下完的改从新的下, 下好的留着).
 * - `POST api/debug/prep/pref [set=download] [reset=1] [kindOrder=BT,WEB,DRIVE] [excludeTitle=<a|b>] [requireTitle=<a|b>] [resolutions=<2160P,1080P>]`:
 *   改版本偏好; 不给 `set` 改播放那套 (main 的选源偏好, 播放与不下载的订阅照它), `set=download` 改下载那套 (改了就存下, 不再跟着播放那套),
 *   `reset=1` 把下载那套恢复默认; 给空值清掉那一项. 回两套此刻的值 (同 `GET api/debug/prep` 的 `preferences`: `playback` / `download`).
 */
internal object RemoteDebugSubscriptionSchedule {
    private val koin get() = KoinPlatform.getKoin()
    private val coordinator: SubscriptionCoordinator get() = koin.get()
    private val reads: SubscriptionReads get() = koin.get()
    private val commands: SubscriptionCommands get() = koin.get()
    private val listing: VersionListing get() = koin.get()

    /** `api/debug/prep` 里带最近几条决定 */
    private const val DECISIONS_SHOWN = 60

    fun handle(request: LanHttpRequest): JsonObject? {
        val post = request.method == "POST"
        return when (request.path) {
            "api/debug/prep" -> status()
            "api/debug/prep/run" -> if (post) run(request.formFields()) else null
            "api/debug/prep/versions" -> if (post) listVersions(request.formFields()) else versions(request.query)
            "api/debug/prep/request" -> if (post) requestDownload(request.formFields()) else null
            "api/debug/prep/delete" -> if (post) delete(request.formFields()) else null
            "api/debug/prep/watched" -> if (post) setWatched(request.formFields()) else null
            "api/debug/prep/unlook" -> if (post) unlook(request.formFields()) else null
            "api/debug/prep/late" -> if (post) markLate(request.formFields()) else null
            "api/debug/prep/cost" -> cost()
            "api/debug/prep/clean" -> if (post) clean(request.formFields()) else null
            "api/debug/prep/subscribe" -> if (post) subscribe(request.formFields()) else null
            "api/debug/prep/unsubscribe" -> if (post) unsubscribe(request.formFields()) else null
            "api/debug/prep/switch" -> if (post) switchDownload(request.formFields()) else null
            "api/debug/prep/version" -> if (post) setVersion(request.formFields()) else null
            "api/debug/prep/pref" -> if (post) setPreference(request.formFields()) else null
            else -> null
        }
    }

    private fun failed(message: String) = buildJsonObject {
        put("ok", false)
        put("message", message)
    }

    private fun flag(value: String?): Boolean? = when (value?.trim()?.lowercase()) {
        "1", "true" -> true
        "0", "false" -> false
        else -> null
    }

    private fun queryValue(query: String, name: String): String? =
        query.split('&').firstNotNullOfOrNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 && it[0] == name }?.get(1) }

    private fun ids(value: String?): Set<Int> = value.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()

    // ---------------------------------------------------------------- 状态

    private fun status(): JsonObject = runBlocking {
        val snapshot = coordinator.snapshot()
        val status = coordinator.status.value
        val selection = coordinator.selection.value
        val subs = reads.subscriptions()
        buildJsonObject {
            put("ok", true)
            selection.pausedBy?.let { put("busy", it.toString()) }
            status.deviceHold?.let { put("deviceHold", it.name); put("deviceHoldSince", status.deviceHoldSinceMillis) }
            status.nextWakeMillis?.let { put("nextWake", it) }
            put("roundsRun", status.roundsRun)
            status.lastRoundAtMillis?.let { put("lastRoundAt", it) }
            if (status.unreachableSinceMillis > 0) put("unreachableSince", status.unreachableSinceMillis)
            put("background", coordinator.backgroundAllowed())
            putJsonObject("preferences") { preferences() }
            putJsonObject("selection") {
                putJsonArray("current") { selection.current.forEach { addJsonObject { item(it) } } }
                putJsonArray("queued") { selection.queued.forEach { addJsonObject { item(it) } } }
                selection.nextStartAtMillis?.let { put("nextStartAt", it) }
                put("paused", selection.paused)
                putJsonObject("batches") {
                    for ((kind, batch) in selection.batches) putJsonObject(kind.name) { put("total", batch.total); put("done", batch.done) }
                }
            }
            // 最近的决定 (最近的在前): 选版本、断更、找到、建下载、换资源、记跳过各为什么
            putJsonArray("decisions") {
                for (d in coordinator.decisions.value.take(DECISIONS_SHOWN)) addJsonObject {
                    put("at", d.atMillis)
                    put("subject", d.subjectId)
                    put("action", d.action)
                    put("reason", d.reason)
                    d.queryKey?.let { put("query", it) }
                }
            }
            putJsonObject("coordinator") { coordinatorState(snapshot) }
            putJsonArray("subjects") {
                for ((subjectId, sub) in subs) addJsonObject {
                    put("subject", subjectId)
                    put("mode", sub.version.mode.name)
                    sub.version.auto?.let { putJsonObject("auto") { version(it) } }
                    sub.version.pinned?.let { putJsonObject("pinned") { version(it) } }
                    sub.version.miss?.let { miss ->
                        putJsonObject("miss") {
                            put("at", miss.atMillis); put("waiting", miss.waiting); put("reason", miss.reason.name)
                            putJsonArray("found") { miss.found.forEach { add(it) } }
                            if (miss.others > 0) put("others", miss.others)
                            if (miss.mismatches.isNotEmpty()) putJsonArray("mismatches") { miss.mismatches.forEach { add(it.name) } }
                            if (miss.excluded > 0) put("excluded", miss.excluded)
                            if (miss.excludedBy.isNotEmpty()) putJsonArray("excludedBy") { miss.excludedBy.forEach { add(it.name) } }
                        }
                    }
                    putJsonObject("download") {
                        put("on", sub.download.on)
                        put("onAt", sub.download.onAtMillis)
                        if (sub.download.airedUnread) put("airedUnread", true)
                        sub.download.airedBy?.let { by ->
                            put("airedProfile", by.profileId)
                            put("airedWithWatched", by.includeWatched)
                        }
                    }
                    // 每集记录 (R6): 状态、资源是谁挑的
                    putJsonObject("records") {
                        for ((id, record) in sub.episodes.entries.sortedBy { it.key }) putJsonObject(id.toString()) {
                            record.state?.let { put("state", it.name) }
                            if (record.dead.isNotEmpty()) putJsonArray("dead") { record.dead.forEach { add(it) } }
                        }
                    }
                    val subject = status.subjects[subjectId]
                    if (subject != null) {
                        subject.nextLookMillis?.let { put("nextLook", it) }
                        putJsonArray("episodes") { subject.episodes.forEach { addJsonObject { episode(it) } } }
                    }
                }
            }
        }
    }

    /** 协调器的快照: 规则给的需要、要下的、后台选版本开始的时刻、为各部记的 */
    private fun JsonObjectBuilder.coordinatorState(snapshot: CoordinatorSnapshot) {
        snapshot.nextWakeAtMillis?.let { put("nextWake", it) }
        putJsonArray("needs") {
            for (need in snapshot.needs) addJsonObject {
                put("key", need.key.toString())
                put("source", need.sourceId)
                put("episode", need.episodeId)
                put("fetchedAfter", need.fetchedAfter)
                put("urgency", need.urgency.name)
                put("reason", need.reason)
            }
        }
        putJsonArray("downloads") { snapshot.downloads.forEach { add(it) } }
        putJsonObject("memory") {
            for ((subjectId, memory) in snapshot.memory) putJsonObject(subjectId.toString()) {
                putJsonObject("wantedSince") { for ((id, at) in memory.wantedSince) put(id.toString(), at) }
                putJsonObject("replacing") {
                    for ((id, r) in memory.replacing) putJsonObject(id.toString()) {
                        put("since", r.sinceMillis); put("media", r.mediaId); put("why", r.why.name)
                    }
                }
                memory.selection?.let { run ->
                    putJsonObject("selection") {
                        put("kind", run.kind.name)
                        put("startedAt", run.startedAtMillis)
                        put("episode", run.episodeId)
                        put("fetchedAfter", run.fetchedAfter)
                        put("userAsked", run.userAsked)
                        putJsonArray("sources") { run.sources.forEach { add(it) } }
                    }
                }
                if (memory.selectionRetryAt > 0) put("selectionRetryAt", memory.selectionRetryAt)
                // R10 用的那一路上看得出已经有的集 (只用来算阶段)
                memory.onRoute?.let { route ->
                    putJsonObject("onRoute") {
                        put("key", route.key)
                        putJsonArray("episodes") { route.episodes.sorted().forEach { add(it) } }
                    }
                }
            }
        }
    }

    private fun JsonObjectBuilder.item(item: SelectionItem) {
        put("subject", item.subjectId)
        put("title", item.title)
        put("kind", item.kind.name)
        if (item.userAsked) put("userAsked", true)
        if (item.startedAtMillis > 0) put("startedAt", item.startedAtMillis)
        if (item.retryAtMillis > 0) put("retryAt", item.retryAtMillis)
    }

    private fun JsonObjectBuilder.version(version: PickedVersion) {
        put("key", version.key)
        put("label", version.label)
        put("kind", version.kind.name)
        put("lagMillis", version.lagMillis)
    }

    private fun JsonObjectBuilder.episode(episode: EpisodeStatus) {
        put("episode", episode.episodeId)
        put("sort", episode.sort)
        put("stage", episode.stage.name)
        episode.dueMillis?.let { put("due", it) }
        episode.expectedAtMillis?.let { put("expected", it) }
        episode.lateAtMillis?.let { put("lateAt", it) }
        if (episode.searchedWhenLate) put("searchedWhenLate", true)
        when (val hold = episode.lookHold) {
            is LookHold.Cooling -> putJsonObject("hold") { put("kind", "cooling"); put("until", hold.untilMillis) }
            is LookHold.SiteBudget -> putJsonObject("hold") { put("kind", "budget"); put("until", hold.untilMillis) }
            is LookHold.Busy -> putJsonObject("hold") { put("kind", "busy"); put("reason", hold.reason) }
            null -> {}
        }
        put("wanted", episode.wanted)
        if (episode.tracked) put("tracked", true)
        episode.availableAtMillis?.let { put("availableAt", it) }
        if (episode.userPicked) put("userPicked", true)
        if (episode.unplugged) put("unplugged", true)
        episode.hold?.let { put("deviceHold", it.name) }
        if (episode.deadMediaIds.isNotEmpty()) putJsonArray("dead") { episode.deadMediaIds.forEach { add(it) } }
        if (episode.deadHashes.isNotEmpty()) putJsonArray("deadHashes") { episode.deadHashes.forEach { add(it) } }
        episode.problem?.let { p ->
            putJsonObject("problem") {
                put("kind", p.kind.name)
                put("since", p.sinceMillis)
                p.failWhy?.let { put("why", it.name) }
                p.stalledAfterHours?.let { put("stalledAfterHours", it) }
                if (p.userPicked) put("userPicked", true)
                if (p.keptCopy) put("keptCopy", true)
                if (p.leftDownloading) put("leftDownloading", true)
                p.lateSource?.let { put("lateSource", it.name) }
                put("search", p.search.name)
                p.elsewhere?.let { put("elsewhere", it.label) }
            }
        }
        if (episode.copies.isNotEmpty()) {
            putJsonArray("copies") {
                for (c in episode.copies) addJsonObject {
                    put("cacheId", c.cacheId); put("owner", c.owner.name); put("media", c.mediaId); put("finished", c.finished)
                }
            }
        }
        episode.download?.let { d ->
            putJsonObject("download") {
                put("media", d.mediaId)
                put("progress", d.progress)
                put("bytes", d.totalBytes)
                put("finished", d.finished)
                put("bt", d.bt)
                d.lineageKey?.let { put("lineage", it) }
                if (d.awaitingInfo) put("awaitingInfo", true)
                if (d.pausedForSpace) put("pausedForSpace", true)
                if (d.pausedByUser) put("pausedByUser", true)
            }
        }
    }

    // ---------------------------------------------------------------- 动作

    private fun run(form: Map<String, String>): JsonObject {
        coordinator.recomputeNow(form["subject"]?.toIntOrNull())
        return buildJsonObject { put("ok", true) }
    }

    private fun listVersions(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return failed("subject is required")
        listing.refresh(subjectId, form["episode"]?.toIntOrNull(), force = flag(form["force"]) == true)
        return buildJsonObject { put("ok", true) }
    }

    private fun versions(query: String): JsonObject {
        val subjectId = queryValue(query, "subject")?.toIntOrNull() ?: return failed("subject is required")
        val view = currentVersions(subjectId, queryValue(query, "episode")?.toIntOrNull()) ?: return failed("not listed yet")
        return buildJsonObject {
            put("ok", true)
            view.episodeId?.let { put("episode", it) }
            put("listing", view.listing)
            view.listedAtMillis?.let { put("listedAt", it) }
            view.refreshedAtMillis?.let { put("refreshedAt", it) }
            put("fetching", view.fetchingCount)
            put("fetched", view.fetchedCount)
            if (view.expired) put("expired", true)
            if (view.notAired) put("notAired", true)
            putJsonArray("sources") {
                for (source in view.sources) addJsonObject {
                    put("source", source.mediaSourceId)
                    put("name", source.name)
                    source.category?.let { put("category", it.name) }
                    when (source) {
                        is SourceListing.Searching -> put("state", "searching")
                        is SourceListing.Done -> {
                            put("state", "done")
                            source.storedAtMillis?.let { put("storedAt", it) }
                        }
                        is SourceListing.Failed -> { put("state", "failed"); put("reason", source.reason) }
                        is SourceListing.NeedsLogin -> put("state", "needs-login")
                        is SourceListing.Cooling -> { put("state", "cooling"); put("until", source.untilMillis) }
                    }
                }
            }
            putJsonArray("versions") {
                for (row in view.rows) addJsonObject {
                    val version = row.version
                    put("key", version.key)
                    put("label", version.name)
                    put("category", version.category.name)
                    put("source", version.mediaSourceId)
                    put("standing", version.standing.name)
                    version.preferenceRank?.let { put("rank", "${it.resolution}.${it.language}.${it.alliance}") }
                    version.excludedBy?.let { put("excludedBy", it::class.simpleName) }
                    put("resolution", version.best.properties.resolution)
                    putJsonArray("languages") { version.best.properties.subtitleLanguageIds.forEach { add(it) } }
                    version.episodeSizeBytes?.let { put("episodeSize", it) }
                    put("batch", version.batch)
                    version.latestEpisode?.let { put("latest", it.toString()) }
                    if (version.behind) put("behind", true)
                    put("count", version.occurrences)
                    row.delayMillis?.let { put("delayHours", it.toDouble() / 1.hours.inWholeMilliseconds) }
                    if (row.faster) put("faster", true)
                    put("title", version.best.originalTitle)
                }
            }
        }
    }

    /** 列着的版本 (先 `POST versions` 列): 手上列到的那一份; 还没列过的至多等它出第一份 */
    private fun currentVersions(subjectId: Int, episodeId: Int?): VersionListView? =
        listing.viewNow(subjectId, episodeId) ?: runBlocking {
            withTimeoutOrNull(2.seconds) { listing.versions(subjectId, episodeId).first() }
        }

    private fun requestDownload(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return failed("subject is required")
        val episodeIds = ids(form["episodes"]).ifEmpty { return failed("episodes is required") }
        val media = form["pick"]?.toIntOrNull()?.let { index ->
            val episodeId = episodeIds.singleOrNull() ?: return failed("pick needs exactly one episode")
            val view = currentVersions(subjectId, episodeId) ?: return failed("list the versions of that episode first")
            view.rows.getOrNull(index)?.version?.best ?: return failed("there is no version $index")
        }
        // 控制台上按的: 挑了一条的换资源 (O10), 别的记成要 (O5), 算用户按的
        runBlocking {
            val episodeId = episodeIds.singleOrNull()
            if (media != null && episodeId != null) {
                commands.replaceEpisode(subjectId, episodeId, media, SubscriptionOrigin.User)
            } else {
                commands.requestEpisodes(subjectId, episodeIds, SubscriptionOrigin.User)
            }
        }
        return buildJsonObject {
            put("ok", true)
            put("requested", episodeIds.size)
            media?.let { put("media", it.originalTitle) }
        }
    }

    private fun delete(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return failed("subject is required")
        val episodeIds = ids(form["episodes"] ?: form["episode"]).ifEmpty { return failed("episodes is required") }
        // 同订阅详情的「删除下载」(O12): 删订阅下的那几份, 没下完的记跳过
        val deleted = runBlocking { commands.deleteEpisodes(subjectId, episodeIds, SubscriptionOrigin.User).size }
        return buildJsonObject { put("ok", true); put("deleted", deleted) }
    }

    private fun setWatched(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return failed("subject is required")
        val episodeId = form["episode"]?.toIntOrNull() ?: return failed("episode is required")
        runBlocking { koin.get<EpisodeCollectionRepository>().setEpisodeWatched(subjectId, episodeId, flag(form["watched"]) != false) }
        return buildJsonObject { put("ok", true) }
    }

    private fun unlook(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return failed("subject is required")
        val episodeId = form["episode"]?.toIntOrNull() ?: return failed("episode is required")
        return buildJsonObject { put("ok", runBlocking { coordinator.debugForgetQueries(subjectId, episodeId) }) }
    }

    private fun markLate(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return failed("subject is required")
        val episodeId = form["episode"]?.toIntOrNull() ?: return failed("episode is required")
        val refused = runBlocking { coordinator.debugMarkLate(subjectId, episodeId) }
            ?: return buildJsonObject { put("ok", true) }
        return failed(refused)
    }

    private fun clean(form: Map<String, String>): JsonObject {
        val ids = ids(form["subjects"])
        val result = runBlocking { debugSubscriptionCleanSlate(koin, ids) }
        return buildJsonObject {
            // 有缓存记录限时内没在下载列表里恢复出来 (刚启动、BT 服务还没连上) 或删不掉: 这一次不算干净
            put("ok", result.notDeleted == 0)
            if (result.notDeleted > 0) {
                put("message", "${result.notDeleted} caches of these subjects were not restored in time or could not be deleted; try again")
            }
            putJsonArray("series") { result.series.sorted().forEach { add(it) } }
            put("deletedCaches", result.deleted)
            put("notDeleted", result.notDeleted)
        }
    }

    private fun subscribe(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return failed("subject is required")
        // 控制台上按的订阅算用户按的: 命令记下按的时刻, 协调器当场选版本、不排后台的总量
        runBlocking {
            commands.subscribe(subjectId, SubscriptionOrigin.User)
            if (flag(form["download"]) == true) commands.setDownload(subjectId, DownloadChoice.Auto(), SubscriptionOrigin.User)
        }
        return buildJsonObject { put("ok", true) }
    }

    private fun unsubscribe(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return failed("subject is required")
        return buildJsonObject { put("ok", runBlocking { commands.unsubscribe(subjectId, SubscriptionOrigin.User) }) }
    }

    private fun switchDownload(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return failed("subject is required")
        val on = flag(form["on"]) ?: return failed("on is required")
        // 选集弹窗里改过的勾 (O3): 勾上的、去掉勾的已播出集; 没给的不动
        val chosen = form["chosen"]?.let { ids(it) }
        val unchosen = form["unchosen"]?.let { ids(it) }.orEmpty()
        // 没存上 (写不进、没订阅着) 照实回
        val saved = runBlocking { commands.setDownload(subjectId, if (on) DownloadChoice.Auto(chosen, unchosen) else DownloadChoice.Off, SubscriptionOrigin.User) }
        return buildJsonObject { put("ok", saved) }
    }

    private fun setVersion(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return failed("subject is required")
        val choice = if (flag(form["auto"]) == true) VersionChoice.Auto else {
            val index = form["pick"]?.toIntOrNull() ?: return failed("pick or auto is required")
            val view = currentVersions(subjectId, null) ?: return failed("list the versions first")
            val row = view.rows.getOrNull(index) ?: return failed("there is no version $index")
            VersionChoice.Pinned(row.version.lineage, row.version.name, row.delayMillis ?: 0)
        }
        val saved = runBlocking { commands.setVersion(subjectId, choice, SubscriptionOrigin.User) }
        return buildJsonObject { put("ok", saved) }
    }

    private fun setPreference(form: Map<String, String>): JsonObject {
        val settings = koin.get<SettingsRepository>()
        val versionPreferences = koin.get<SubscriptionVersionPreferences>()
        fun patterns(value: String?): List<String>? = value?.split('|')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
        fun list(value: String?): List<String>? = value?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
        val kindOrder = form["kindOrder"]?.let { value ->
            value.split(',').mapNotNull { name -> SourceCategory.entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) } }.ifEmpty { null }
        }
        fun MediaSelectorSettings.edited(): MediaSelectorSettings = if ("kindOrder" in form) withKindOrder(kindOrder.orEmpty()) else this
        fun MediaPreference.edited(): MediaPreference = copy(
            excludedTitlePatterns = if ("excludeTitle" in form) patterns(form["excludeTitle"]) else excludedTitlePatterns,
            requiredTitlePatterns = if ("requireTitle" in form) patterns(form["requireTitle"]) else requiredTitlePatterns,
            fallbackResolutions = if ("resolutions" in form) list(form["resolutions"]) else fallbackResolutions,
        )
        val edits = listOf("kindOrder", "excludeTitle", "requireTitle", "resolutions").any { it in form }
        runBlocking {
            when {
                flag(form["reset"]) == true -> versionPreferences.resetDownload()
                form["set"] == "download" -> if (edits) versionPreferences.updateDownload(preference = { it.edited() }, settings = { it.edited() })
                else -> {
                    if ("kindOrder" in form) settings.mediaSelectorSettings.update { edited() }
                    if (edits) settings.defaultMediaPreference.update { edited() }
                }
            }
        }
        return buildJsonObject {
            put("ok", true)
            putJsonObject("preferences") { preferences() }
        }
    }

    /** 两套版本偏好此刻的值: 播放那套 (设置里的数据源偏好) 与下载那套 (`custom`: 存了自己的值; false = 跟着播放那套、BT、网盘在前) */
    private fun JsonObjectBuilder.preferences() {
        val versionPreferences = koin.get<SubscriptionVersionPreferences>()
        val (playback, download) = runBlocking { versionPreferences.playback.first() to versionPreferences.download.first() }
        putJsonObject("playback") { preferenceSet(playback) }
        putJsonObject("download") {
            preferenceSet(download)
            put("custom", download.custom)
        }
    }

    private fun JsonObjectBuilder.preferenceSet(set: VersionPreferenceSet) {
        set.settings.effectiveKindOrder.takeIf { it.isNotEmpty() }?.let { order -> putJsonArray("kindOrder") { order.forEach { add(it.name) } } }
        set.preference.fallbackResolutions?.let { putJsonArray("resolutions") { it.forEach { id -> add(id) } } }
        set.preference.fallbackSubtitleLanguageIds?.let { putJsonArray("subtitles") { it.forEach { id -> add(id) } } }
        set.preference.excludedTitlePatterns?.let { putJsonArray("excludeTitle") { it.forEach { p -> add(p) } } }
        set.preference.requiredTitlePatterns?.let { putJsonArray("requireTitle") { it.forEach { p -> add(p) } } }
    }

    private fun cost(): JsonObject = runBlocking {
        val snapshot = coordinator.snapshot()
        val sites = koin.get<QueryCenter>().sites()
        buildJsonObject {
            put("ok", true)
            snapshot.nextWakeAtMillis?.let { put("nextWake", it) }
            // 各站这一小时真发了几次、冷却到几时 (查询中心记的)
            putJsonArray("sites") {
                for (site in sites) addJsonObject {
                    put("site", site.site)
                    put("sentLastHour", site.sentLastHour)
                    site.coolingUntil?.let { put("coolingUntil", it) }
                }
            }
        }
    }
}
