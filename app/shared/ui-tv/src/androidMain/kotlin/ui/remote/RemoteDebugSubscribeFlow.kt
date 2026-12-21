/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.domain.subscription.CollectionBindings
import me.him188.ani.app.domain.subscription.CollectionStatus
import me.him188.ani.app.domain.subscription.SubscriptionEventLog
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionOnboarding
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.platform.AppRestarter
import me.him188.ani.app.ui.downloads.TvSubscribeFlow
import me.him188.ani.app.ui.downloads.TvSubscribeOnboardingEntry
import me.him188.ani.app.ui.downloads.TvSubscribeOnboardingRequest
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.whatsnew.TvWhatsNew
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.mp.KoinPlatform

/**
 * 订阅流程的调试入口 (`api/debug/subscribe...`): 引导与设置里能设的直接设好, 再直接打开某一支流程; 测各个分支不用每次走设置和整个引导.
 *
 * - `GET api/debug/subscribe`: 现在的 (整机一份; 当前用户档看到的): 走过引导没有、看过「要用订阅吗」没有、「操作前确认」各类开没开 (`confirm.unsubscribe` / `delete`)、
 *   默认设置 (`defaults.unfinished` / `defaults.finished`: off / auto)、
 *   两张联动清单、订阅着的作品 (`subjects`: 下载开关 `autoDownload`、订上时定的类 `finished`、每集记录 `episodes` (集 → WANT / REPLACE / SKIP / DELIVERED)、
 *   订上的时刻、当前档留着的新剧集通知 `newEpisodeMark` (它包含的那几集 `episodes`、头一回的时刻 `at`)、还在「已查到版本」里 (还没看过) 的有了版本的时刻 `newsAt`;
 *   当前档收藏通知里取消那一侧的 `leaving`: 时刻 `at`、收藏状态 `state`、`action`)、
 *   当前档的收藏通知 (`asks`, 两侧, 先记的在前: `subjectId`、名字 `name`、收藏状态 `type`、`action` SUBSCRIBE / UNSUBSCRIBE、记下的时刻 `atMillis`)、
 *   要告诉用户的事 (`events`, 最近的在前, 见 [SubscriptionEventLog]),
 *   以及订阅设置里的几项 (看过的集也下载、别处有缓存时).
 * - `POST api/debug/subscribe/set`: 改上面这些, 没给的不变; 哪一项的值认不出就回 `ok:false`, 什么都不改 (开关也认 true / false):
 *   `onboarded=0|1`、`introduced=0|1`; 订阅方式 `advanced=0|1|unset` (0 播出提醒、1 跟踪版本、unset 当成没切过; 直接写, 不关下载、不接引导);
 *   「操作前确认」`confirm=0|1` (几类一起)、`confirm.unsubscribe` / `confirm.delete=0|1`
 *   (各管一类, 盖过 `confirm`, 见 [remoteConfirmsChange]); 默认设置 `unfinished.mode=off|auto`、`finished.mode` 同样 (见 [remoteDefaultsChange]);
 *   `subscribeOn=WISH,DOING` / `unsubscribeOn=ON_HOLD,DROPPED` (逗号分隔, 空 = 都不勾);
 *   `downloadWatched=0|1` (看过的集也下载)、`maxActiveDownloads=<至少 1>` (同时下几集);
 *   `whatsNew=reset` (看过的版本改回 0.9.0: 下次冷启动出「本版新功能」, 关掉时接「要用订阅吗」).
 * - `POST api/debug/subscribe/clear`: 订阅着的都去掉 (整机的订阅与下载计划; 本机的下载留着).
 * - `POST api/debug/subscribe/events/clear`: 清空 `events`.
 * - `POST api/debug/subscribe/synced subject=<条目 id> type=<WISH|DOING|DONE|ON_HOLD|DROPPED> [time=<毫秒>]`: 当成在别的设备上把收藏改成了 `type`
 *   (时刻 `time`, 不给为此刻), 同步进来照收藏联动办 (清单里的状态记进当前档的收藏通知 `asks`, 不订阅、不取消;
 *   第一次同步只记下). 回这之后的 `events`.
 * - `POST api/debug/subscribe/open what=<…> [subject=<条目 id>]`: 直接打开一支流程, 同在电视上按了那个入口 (主界面要开着):
 *   `subscribe` (收藏菜单的「订阅」: 弹订阅弹窗)、`detail` (收藏菜单的「订阅详情」: 订阅详情那一页)、
 *   `unsubscribe` (收藏菜单里打着勾的「订阅」)、`downloads` (订阅详情的「下载管理」)、`settings` (订阅详情的「订阅设置」)、`onboarding` (订阅页空页的「开始使用」)、
 *   `default` (不弹窗、不提示, 直接订上, 同系统主屏上的添加). 订上的都记进「已查到版本」.
 *   同菜单: 订阅着的不开「订阅」、没订阅的不开「订阅详情」与取消订阅; what 认不出的也回 `ok:false` (见 [remoteSubscribeOpenOf]).
 *   `review [subjects=<id,…>]` 开逐部查看弹窗 (见 [remoteSubscribeReviewOf]).
 * - `POST api/debug/subscribe/restart`: 重启应用 (测冷启动的流程; 应用要在前台).
 */
internal object RemoteDebugSubscribeFlow {
    private val logger = logger<RemoteDebugSubscribeFlow>()
    private val reads: SubscriptionReads get() = KoinPlatform.getKoin().get()
    private val commands: SubscriptionCommands get() = KoinPlatform.getKoin().get()
    private val onboarding: SubscriptionOnboarding get() = KoinPlatform.getKoin().get()
    private val bindings: CollectionBindings get() = KoinPlatform.getKoin().get()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun handle(request: LanHttpRequest): JsonObject? {
        val post = request.method == "POST"
        return when (request.path) {
            "api/debug/subscribe" -> state()
            "api/debug/subscribe/set" -> if (post) set(request.formFields()) else null
            "api/debug/subscribe/clear" -> if (post) clear() else null
            "api/debug/subscribe/events/clear" -> if (post) clearEvents() else null
            "api/debug/subscribe/synced" -> if (post) synced(request.formFields()) else null
            "api/debug/subscribe/open" -> if (post) open(request.formFields()) else null
            "api/debug/subscribe/restart" -> if (post) restart() else null
            else -> null
        }
    }

    private fun state(): JsonObject = runBlocking {
        val config = reads.settings()
        val bound = reads.bindingsFlow.first()
        val defaults = reads.defaultsFlow.first()
        val subjects = reads.subscriptionsFlow.first()
        val confirms = config.confirms
        val news = reads.news()
        val marks = reads.newEpisodeMarksFlow.first()
        val asks = reads.collectionAsksFlow.first()
        buildJsonObject {
            put("ok", true)
            put("onboarded", config.onboarded)
            put("introduced", config.introduced)
            // 订阅方式: 存着的 (null = 没切过) 与此刻照哪一档
            put("advanced", config.advanced)
            put("advancedOn", config.advancedOn)
            putJsonObject("confirm") {
                put("unsubscribe", confirms.unsubscribe)
                put("delete", confirms.delete)
            }
            putJsonObject("defaults") {
                for (finished in listOf(false, true)) put(if (finished) "finished" else "unfinished", defaults.of(finished).name.lowercase())
            }
            putJsonArray("subscribeOn") { bound.subscribeOn.keys.forEach { add(it.name) } }
            putJsonArray("unsubscribeOn") { bound.unsubscribeOn.keys.forEach { add(it.name) } }
            put("downloadWatched", config.downloadWatched)
            put("maxActiveDownloads", config.maxActiveDownloads)
            // 当前档的收藏通知 (两侧): 收藏改成清单里的状态, 等用户在通知里定
            putJsonArray("asks") {
                for ((subjectId, ask) in asks.entries.sortedBy { it.value.atMillis }) {
                    addJsonObject {
                        put("subjectId", subjectId)
                        put("name", ask.name)
                        put("type", ask.type.name)
                        put("action", ask.action.name)
                        put("atMillis", ask.atMillis)
                    }
                }
            }
            putJsonObject("subjects") {
                for ((subjectId, subscription) in subjects) {
                    putJsonObject(subjectId.toString()) {
                        put("autoDownload", subscription.autoDownload)
                        put("finished", subscription.subscription.finished)
                        // 每集记录 (R6): 要 / 要 (换) / 跳过 / 交付
                        putJsonObject("episodes") {
                            for ((episodeId, record) in subscription.episodes.entries.sortedBy { it.key }) {
                                record.state?.let { put(episodeId.toString(), it.name) }
                            }
                        }
                        put("subscribedAtMillis", subscription.subscribedAtMillis)
                        // 留着的新剧集通知: 它包含的那几集、头一回的时刻
                        marks[subjectId]?.let { mark ->
                            putJsonObject("newEpisodeMark") {
                                putJsonArray("episodes") { mark.episodeIds.forEach { add(it) } }
                                put("at", mark.atMillis)
                            }
                        }
                        // 还在「已查到版本」里 (还没看过): 有了版本的时刻
                        news[subjectId]?.let { put("newsAt", it) }
                        // 收藏通知里取消那一侧的 (收藏改成了提示取消订阅的状态), 等用户在通知里定
                        asks[subjectId]?.let { leaving ->
                            putJsonObject("leaving") {
                                put("at", leaving.atMillis)
                                put("state", leaving.type.name)
                                put("action", leaving.action.name)
                            }
                        }
                    }
                }
            }
            put("events", remoteSubscriptionEvents())
            put("flowReady", TvSubscribeFlow.active != null)
        }
    }

    private fun set(form: Map<String, String>): JsonObject {
        // 先把表单都读一遍: 哪一项不对 (抛错, 回 ok:false) 就什么都不改
        val flags = SET_FLAGS.associateWith { remoteFlag(form[it]) }
        val flag = { name: String -> flags.getValue(name) }
        val subscribeOn = form["subscribeOn"]?.let(::bindingTypesOf)
        val unsubscribeOn = form["unsubscribeOn"]?.let(::bindingTypesOf)
        val defaults = remoteDefaultsChange(form)
        val confirms = remoteConfirmsChange(flag("confirm"), flag("confirm.unsubscribe"), flag("confirm.delete"))
        val maxActive = form["maxActiveDownloads"]?.let { value ->
            value.trim().toIntOrNull()?.takeIf { it >= 1 } ?: return result(false, "maxActiveDownloads 要是不小于 1 的整数: $value")
        }
        // 订阅方式: unset = 没切过 (照看没看过引导算); 没给的不变
        val advancedForm = form["advanced"]?.trim()
        val advanced = if (advancedForm == null || advancedForm == "unset") null else remoteFlag(advancedForm)
        runBlocking {
            onboarding.setOnboardingState(onboarded = flag("onboarded"), introduced = flag("introduced"))
            defaults?.let { commands.updateDefaults(it) }
            // 先订阅那一张再取消订阅那一张 (两张互斥, 勾上一边时从另一边去掉)
            subscribeOn?.let { setBindingList(it, subscribe = true) }
            unsubscribeOn?.let { setBindingList(it, subscribe = false) }
            commands.updateSettings {
                it.copy(
                    confirms = confirms?.invoke(it.confirms) ?: it.confirms,
                    downloadWatched = flag("downloadWatched") ?: it.downloadWatched,
                    maxActiveDownloads = maxActive ?: it.maxActiveDownloads,
                    advanced = if (advancedForm == null) it.advanced else advanced,
                )
            }
        }
        if (form["whatsNew"] == "reset") TvWhatsNew.forgetSeenVersion(KoinPlatform.getKoin().get<Context>())
        logger.info { "Remote debug: subscription settings set: ${form.keys}" }
        return state()
    }

    /** 联动清单: 收藏状态名逗号分隔, 空 = 都不勾 */
    private fun bindingTypesOf(value: String): Set<UnifiedCollectionType> = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }.mapTo(HashSet()) { name ->
        UnifiedCollectionType.entries.firstOrNull { it.name == name } ?: throw IllegalArgumentException("不认得收藏状态 $name")
    }

    private suspend fun setBindingList(types: Set<UnifiedCollectionType>, subscribe: Boolean) {
        for (type in UnifiedCollectionType.entries) {
            val bound = reads.bindingsFlow.first()
            val checked = type in (if (subscribe) bound.subscribeOn else bound.unsubscribeOn)
            if (checked != (type in types)) bindings.setBinding(type, subscribe, checked = type in types)
        }
    }

    private fun clear(): JsonObject {
        val subjects = runBlocking { reads.subscriptionsFlow.first().keys }
        runBlocking { commands.debugClear() }
        logger.info { "Remote debug: cleared ${subjects.size} subscription entries" }
        return state()
    }

    private fun clearEvents(): JsonObject {
        KoinPlatform.getKoin().getOrNull<SubscriptionEventLog>()?.clear()
        return state()
    }

    private fun synced(form: Map<String, String>): JsonObject {
        val subjectId = form["subject"]?.toIntOrNull() ?: return result(false, "要给 subject")
        val type = form["type"]?.trim()?.let { name -> UnifiedCollectionType.entries.firstOrNull { it.name == name } }
            ?: return result(false, "type 只认 WISH / DOING / DONE / ON_HOLD / DROPPED: ${form["type"]}")
        val time = form["time"]?.let { it.trim().toLongOrNull() ?: return result(false, "time 要是毫秒: $it") } ?: System.currentTimeMillis()
        runBlocking { bindings.debugSynced(listOf(CollectionStatus(subjectId, type, time))) }
        logger.info { "Remote debug: synced collection change of $subjectId to $type" }
        return buildJsonObject {
            put("ok", true)
            put("events", remoteSubscriptionEvents())
        }
    }

    private fun open(form: Map<String, String>): JsonObject {
        if (form["what"] == "review") return RemoteDebugSubscribeReview.open(form)
        val (flow, toaster) = TvSubscribeFlow.active ?: return result(false, "主界面没开着")
        val subjectId = form["subject"]?.toIntOrNull()
        val subscribed = subjectId != null && runBlocking { reads.isSubscribed(subjectId) }
        val opened = remoteSubscribeOpenOf(form, subscribed)
        if (opened is RemoteSubscribeOpen.Rejected) return result(false, opened.message)
        scope.launch(Dispatchers.Main) {
            when (opened) {
                is RemoteSubscribeOpen.Subscribe -> flow.subscribe(opened.subjectId, "", toaster)
                is RemoteSubscribeOpen.Unsubscribe -> flow.unsubscribe(opened.subjectId, "", toaster)
                is RemoteSubscribeOpen.Detail -> flow.openDetail(opened.subjectId)
                is RemoteSubscribeOpen.Downloads -> flow.openDownloads(opened.subjectId)
                is RemoteSubscribeOpen.Settings -> flow.openSettings(opened.subjectId, "")
                is RemoteSubscribeOpen.ByDefault -> commands.subscribe(opened.subjectId, SubscriptionOrigin.User)
                is RemoteSubscribeOpen.Onboarding -> flow.onboarding = TvSubscribeOnboardingRequest(TvSubscribeOnboardingEntry.PAGE)

                is RemoteSubscribeOpen.Rejected -> Unit
            }
        }
        logger.info { "Remote debug: opened subscription flow ${form["what"]} for ${subjectId ?: "-"}" }
        return result(true, "ok")
    }

    private fun restart(): JsonObject {
        val restarter = KoinPlatform.getKoin().getOrNull<AppRestarter>()
        if (restarter == null || !restarter.isSupported) return result(false, "这一端不能自己重启")
        scope.launch {
            delay(RESTART_DELAY_MILLIS)
            restarter.restart()
        }
        return result(true, "ok")
    }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }

    /** `api/debug/subscribe/set` 里的开关 */
    private val SET_FLAGS = listOf(
        "onboarded", "introduced", "confirm", "confirm.unsubscribe", "confirm.delete",
        "downloadWatched",
    )

    /** 先让网页读到回答再重启 */
    private const val RESTART_DELAY_MILLIS = 300L
}

/** 订阅这边要告诉用户的事, 最近的在前 (见 [SubscriptionEventLog]): 每条 时刻、类、作品、另一部 (新作的系列或出了续作的那一部)、细节 */
internal fun remoteSubscriptionEvents(): JsonArray = buildJsonArray {
    for (record in KoinPlatform.getKoin().getOrNull<SubscriptionEventLog>()?.records?.value.orEmpty()) {
        addJsonObject {
            put("at", record.atMillis)
            put("kind", record.kind)
            put("subject", record.subjectId)
            record.otherId?.let { put("other", it) }
            put("detail", record.detail)
        }
    }
}
