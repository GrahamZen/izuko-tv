/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.app.domain.subscription.schedule.SelectionBatch
import me.him188.ani.app.domain.subscription.schedule.SelectionItem
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.schedule.SelectionProgress
import me.him188.ani.app.domain.subscription.coordinator.SubscriptionCoordinator
import me.him188.ani.app.ui.downloads.TvSubscribeDebugStage
import me.him188.ani.app.ui.downloads.TvSubscribeNoticeSources
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.mp.KoinPlatform

/**
 * 给订阅界面摆假状态的调试入口 (`api/debug/subscribe/stage`): 要真等才出得来的状态直接叠到界面读到的调度状态上 ([TvSubscribeDebugStage]),
 * 调度自己的状态与下载不动, 进程重启后清空.
 *
 * - `GET api/debug/subscribe/stage`: 现在叠着的 (`pause`、`miss`: 条目 id → 找到过的、`episodes`、`selection`: 正在查的与排着的条目 id), 与调度状态里每部番有哪些集、
 *   真的到了哪一步 (`subjects`: 条目 id → 分集的 `id` / `sort` / `stage` / `wanted`), 摆之前查分集 id 用.
 * - `POST api/debug/subscribe/stage`, 没给的不变, 哪一项认不出就回 `ok:false`、什么都不改:
 *   - `clear=1`: 叠着的全清掉 (先清, 再照同一次给的别的参数摆).
 *   - `pause=<原因>|none`: 「自动下载已暂停」的原因 ([DevicePause] 的名字, 不分大小写: storage_missing / storage_unusable /
 *     low_space / bt_service / drive_login / drive_space / unreachable); `none` 照这台电视的实况.
 *   - `selectionChecking=<条目 id,…>` 与 / 或 `selectionQueued=<条目 id,…>` (照轮到的先后): 摆查版本的进度 (卡上、订阅详情版本那一行写「正在查找版本」
 *     「排队查找版本 · 第 N/M」, 动作面板顶上出「正在为订阅查找版本」; 只对没有版本的作品写, 有版本的先摆 `miss=1`); 都算新订阅的、这一批一部都没查好;
 *     给空的 (`selectionQueued=`) 摆成一部都没在查 (引擎真在排队时别的几句才看得到); `selection=none` 照引擎的.
 *   - `subject=<条目 id>` 加下面的:
 *     - `miss=0|1` 加 `found=<分辨率或版本名,…>` (可不给): 算查完了也没有符合版本偏好的版本 (卡上、版本那一行、已查到版本里写「暂无符合
 *       版本偏好的版本」, 找到过的接「找到 N 个（…）」).
 *     - `episode=<分集 id>` 或 `sort=<第几集>` 指一集 (调度状态里要有这一集), 加 `stage=<阶段>|none` ([EpisodeStage] 的名字,
 *       不分大小写; `none` 照领域层的; `problem` 时再给 `why=no_info|stuck|failed` 是下载失败, 不给是断更) 与 / 或 `hold=<分钟>` (数据源这会儿不让查,
 *       从现在起多少分钟后继续; `0` 照领域层的) 和 `blocked=0|1` (不让查是站被拦 ([LookHold.Cooling]) 还是这一小时的次数用完了 ([LookHold.SiteBudget]),
 *       默认后者), 与 / 或 `wanted=0|1|none` (这一集算不算要下, `none` 照领域层的: 下载管理里的下载中只算要下的集;
 *       已播的集没要下、领域层不真的下时, 摆在已播的集上就给 `wanted=1`).
 */
internal object RemoteDebugSubscribeStage {
    private val logger = logger<RemoteDebugSubscribeStage>()
    private val coordinator: SubscriptionCoordinator get() = KoinPlatform.getKoin().get()

    fun handle(request: LanHttpRequest): JsonObject? = when (request.method) {
        "GET", "HEAD" -> state()
        "POST" -> try {
            set(request.formFields())
        } catch (e: IllegalArgumentException) {
            buildJsonObject {
                put("ok", false)
                put("message", e.message.orEmpty())
            }
        }

        else -> null
    }

    /**
     * `selection=none` / `selectionChecking` / `selectionQueued` 要摆的查版本进度 (外面包一层: 里面的 null = 照引擎的); 都没给为 null (不变).
     * 番名照订阅界面读到的条目.
     */
    private fun selectionChange(form: Map<String, String>): Lazy<SelectionProgress?>? {
        val none = form["selection"]?.trim()?.lowercase()?.let { value ->
            if (value != NONE) throw IllegalArgumentException("selection 只认 none: $value")
            true
        } == true
        fun ids(key: String): List<Int>? = form[key]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.map {
            it.toIntOrNull() ?: throw IllegalArgumentException("$key 要是条目 id: $it")
        }
        val checking = ids("selectionChecking")
        val queued = ids("selectionQueued")
        if (none && (checking != null || queued != null)) throw IllegalArgumentException("selection=none 不能同 selectionChecking / selectionQueued 一起给")
        if (none) return lazyOf(null)
        if (checking == null && queued == null) return null
        val titles = TvSubscribeNoticeSources.model.subjects.value.orEmpty()
        fun item(id: Int) = SelectionItem(id, titles[id]?.title.orEmpty(), SelectionKind.NEW)
        val current = checking.orEmpty().map(::item)
        val waiting = queued.orEmpty().map(::item)
        return lazyOf(
            SelectionProgress(
                current = current,
                queued = waiting,
                batches = mapOf(SelectionKind.NEW to SelectionBatch(total = current.size + waiting.size, done = 0)),
            ),
        )
    }

    private fun state(): JsonObject = buildJsonObject {
        put("ok", true)
        TvSubscribeDebugStage.pause.value?.let { put("pause", it.name.lowercase()) }
        TvSubscribeDebugStage.selection.value?.let { selection ->
            putJsonObject("selection") {
                putJsonArray("checking") { selection.current.forEach { add(it.subjectId) } }
                putJsonArray("queued") { selection.queued.forEach { add(it.subjectId) } }
            }
        }
        putJsonObject("miss") {
            for ((subjectId, miss) in TvSubscribeDebugStage.miss.value) putJsonArray(subjectId.toString()) { miss.found.forEach { add(it) } }
        }
        putJsonObject("episodes") {
            for ((subjectId, episodes) in TvSubscribeDebugStage.episodes.value) {
                putJsonObject(subjectId.toString()) {
                    for ((episodeId, fake) in episodes) {
                        putJsonObject(episodeId.toString()) {
                            fake.stage?.let { put("stage", it.name) }
                            fake.why?.let { put("why", it.name.lowercase()) }
                            fake.wanted?.let { put("wanted", it) }
                            when (val hold = fake.lookHold) {
                                is LookHold.Cooling -> {
                                    put("holdUntilMillis", hold.untilMillis)
                                    put("blocked", true)
                                }

                                is LookHold.SiteBudget -> {
                                    put("holdUntilMillis", hold.untilMillis)
                                    put("blocked", false)
                                }

                                is LookHold.Busy, null -> Unit
                            }
                        }
                    }
                }
            }
        }
        putJsonObject("subjects") {
            for ((subjectId, subject) in coordinator.status.value.subjects) {
                putJsonArray(subjectId.toString()) {
                    for (episode in subject.episodes) {
                        addJsonObject {
                            put("id", episode.episodeId)
                            put("sort", episode.sort)
                            put("stage", episode.stage.name)
                            put("wanted", episode.wanted)
                        }
                    }
                }
            }
        }
    }

    private fun set(form: Map<String, String>): JsonObject {
        // 先都读一遍: 哪一项不对 (抛错, 回 ok:false) 就什么都不改
        val clear = remoteFlag(form["clear"]) == true
        val pause = form["pause"]?.trim()?.lowercase()?.let { name ->
            if (name == NONE) null else DevicePause.entries.firstOrNull { it.name.lowercase() == name }
                ?: throw IllegalArgumentException("pause 只认 ${DevicePause.entries.joinToString(" / ") { it.name.lowercase() }} / none: $name")
        }
        val subjectId = form["subject"]?.let { it.trim().toIntOrNull() ?: throw IllegalArgumentException("subject 要是条目 id: $it") }
        val miss = remoteFlag(form["miss"])
        if (miss == null && "found" in form) throw IllegalArgumentException("found 要跟着 miss=1")
        val found = form["found"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val episode = episodeChange(form, subjectId)
        val selection = selectionChange(form)
        if (subjectId == null && (miss != null || episode != null)) throw IllegalArgumentException("改一部番的状态要给 subject")

        if (clear) TvSubscribeDebugStage.clear()
        if ("pause" in form) TvSubscribeDebugStage.pause.value = pause
        selection?.let { TvSubscribeDebugStage.selection.value = it.value }
        if (subjectId != null && miss != null) {
            TvSubscribeDebugStage.miss.value = TvSubscribeDebugStage.miss.value.let {
                if (miss) it + (subjectId to VersionMiss(atMillis = System.currentTimeMillis(), found = found)) else it - subjectId
            }
        }
        if (subjectId != null && episode != null) {
            val (episodeId, change) = episode
            val current = TvSubscribeDebugStage.episodes.value
            val changed = change(current[subjectId]?.get(episodeId) ?: TvSubscribeDebugStage.Episode())
            val ofSubject = current[subjectId].orEmpty().let { if (changed == TvSubscribeDebugStage.Episode()) it - episodeId else it + (episodeId to changed) }
            TvSubscribeDebugStage.episodes.value = if (ofSubject.isEmpty()) current - subjectId else current + (subjectId to ofSubject)
        }
        logger.info { "Remote debug: subscription stage overlay $form" }
        return state()
    }

    /** 表单里指的那一集 (分集 id) 与怎么改它的假状态; 没指哪一集为 null */
    private fun episodeChange(form: Map<String, String>, subjectId: Int?): Pair<Int, (TvSubscribeDebugStage.Episode) -> TvSubscribeDebugStage.Episode>? {
        val byId = form["episode"]?.let { it.trim().toIntOrNull() ?: throw IllegalArgumentException("episode 要是分集 id: $it") }
        val bySort = form["sort"]?.trim()
        if (byId == null && bySort == null) {
            if (listOf("stage", "why", "hold", "blocked", "wanted").any { it in form }) throw IllegalArgumentException("改一集的状态要给 episode 或 sort")
            return null
        }
        subjectId ?: throw IllegalArgumentException("改一集的状态要给 subject")
        val known = coordinator.status.value.subjects[subjectId]?.episodes.orEmpty().associateBy { it.episodeId }
        val episodeId = byId ?: known.entries.firstOrNull { it.value.sort.toFloatOrNull() == bySort?.toFloatOrNull() }?.key
        if (episodeId == null || episodeId !in known) {
            throw IllegalArgumentException("调度状态里 $subjectId 没有这一集; 有的: ${known.entries.joinToString { "${it.key} (第 ${it.value.sort} 集)" }}")
        }
        val stage = form["stage"]?.trim()?.uppercase()
        val newStage = stage?.takeIf { it != NONE.uppercase() }?.let { name ->
            EpisodeStage.entries.firstOrNull { it.name == name } ?: throw IllegalArgumentException("stage 只认 ${EpisodeStage.entries.joinToString(" / ")} / none: $name")
        }
        val why = form["why"]?.trim()?.lowercase()?.let { name ->
            FailWhy.entries.firstOrNull { it.name.lowercase() == name }
                ?: throw IllegalArgumentException("why 只认 ${FailWhy.entries.joinToString(" / ") { it.name.lowercase() }}: $name")
        }
        val holdMinutes = form["hold"]?.let { it.trim().toLongOrNull()?.takeIf { minutes -> minutes >= 0 } ?: throw IllegalArgumentException("hold 要是分钟数: $it") }
        val blocked = remoteFlag(form["blocked"]) == true
        val wanted = form["wanted"]?.trim()?.lowercase()?.let { value ->
            if (value == NONE) null else remoteFlag(value) ?: throw IllegalArgumentException("wanted 只认 0 / 1 / none: $value")
        }
        return episodeId to { current ->
            current.copy(
                stage = if (stage == null) current.stage else newStage,
                why = if (stage == null && why == null) current.why else why,
                lookHold = when (holdMinutes) {
                    null -> current.lookHold
                    0L -> null
                    else -> (System.currentTimeMillis() + holdMinutes * 60_000).let { until -> if (blocked) LookHold.Cooling(until) else LookHold.SiteBudget(until) }
                },
                wanted = if ("wanted" in form) wanted else current.wanted,
            )
        }
    }

    private const val NONE = "none"
}
