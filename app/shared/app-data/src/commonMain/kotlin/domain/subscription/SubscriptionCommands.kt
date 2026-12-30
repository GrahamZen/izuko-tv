/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.TvPlayNextAction
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.continuation.encodedKey
import me.him188.ani.app.domain.media.download.EpisodeFileChain
import me.him188.ani.app.domain.media.download.EpisodeFileChainOutcome
import me.him188.ani.app.domain.media.download.EpisodeFileChainResult
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequest
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.rules.AiredChoices
import me.him188.ani.app.domain.subscription.rules.SubscribeRead
import me.him188.ani.app.domain.subscription.rules.airedAfterOn
import me.him188.ani.app.domain.subscription.rules.assignedHere
import me.him188.ani.app.domain.subscription.rules.autoPicked
import me.him188.ani.app.domain.subscription.rules.cancelled
import me.him188.ani.app.domain.subscription.rules.chosenAtOf
import me.him188.ani.app.domain.subscription.rules.deleted
import me.him188.ani.app.domain.subscription.rules.downloadSet
import me.him188.ani.app.domain.subscription.rules.otherVersionOnly
import me.him188.ani.app.domain.subscription.rules.preferredListed
import me.him188.ani.app.domain.subscription.rules.replaced
import me.him188.ani.app.domain.subscription.rules.requested
import me.him188.ani.app.domain.subscription.rules.seen
import me.him188.ani.app.domain.subscription.rules.stuck
import me.him188.ani.app.domain.subscription.rules.subscribed
import me.him188.ani.app.domain.subscription.rules.versionChosen
import me.him188.ani.app.domain.subscription.rules.withDevice
import me.him188.ani.app.domain.subscription.rules.withDownload
import me.him188.ani.app.domain.subscription.rules.withSubject
import me.him188.ani.app.domain.subscription.rules.without
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration.Companion.seconds

/** [SubscriptionCommands.repickAuto] 的结果 */
sealed interface RepickResult {
    /** 照此刻那一套挑定了 [version] (可能跟原来同一路) */
    data class Picked(val version: PickedVersion) : RepickResult

    /** 存着的版本里没有满足此刻那一套偏好的 ([miss] 记着差在哪; 没记为 null) */
    data class Missing(val miss: VersionMiss?) : RepickResult

    /** 等了一阵还没挑定 (协调器忙、记录写得慢): 挑定以后版本照常变 */
    data object Picking : RepickResult
}

/**
 * [SubscriptionCommands.subscribe] 的结果.
 *
 * @property subscribed 这回订上了; false = 已经订阅着, 什么都没动
 * @property finished 订的是已完结的作品 (提示怎么写)
 * @property downloading 订上时照这一类的默认设置打开了下载 (提示怎么写)
 */
data class SubscribeResult(
    val subscribed: Boolean,
    val finished: Boolean = false,
    val downloading: Boolean = false,
)

/**
 * 订阅弹窗上的下载预告 ([SubscriptionCommands.subscribeDownloadPreview]): 这一部属于已完结那一类 [finished], 照这一类的默认设置自动下载 [auto];
 * 自动下载时订上会下哪几集 [episodes] (已播出的读不出来为 null; 不自动下载为 null)
 */
data class SubscribeDownloadPreview(val finished: Boolean, val auto: Boolean, val episodes: Set<Int>? = null)

/**
 * 锁外读的一部作品的分集 (命令照它定已播出那一批): 已播出的正片照集的先后 ([aired]: 集 → 当前用户档看过没有), 本机有下好的一份的 [local] (谁下的都算).
 * 分集表读不出来时没有这一份.
 */
data class AiredFacts(val aired: List<Pair<Int, Boolean>>, val local: Set<Int>, val airedAt: Map<Int, Long> = emptyMap())

/**
 * 订阅的命令 (产品设计 subscription-design.md §7.3 操作表). 订阅着的作品整台电视一份 (规则 13, 见 [SubscriptionsState]); 读的那一半见 [SubscriptionReads].
 *
 * 每一个命令: 锁外读事实 (属于哪一类、已播出的集、本机的各份) → 在 [SubscriptionRecordStore.write] 里照规则 (`rules/RecordDecisions.kt`) 改、一次写完,
 * 带上是谁做的 (`origin`). 你按下去的当场记下 (规则 14), 回话只有记下了没有、记下了哪几集; 写完记录在锁外发变更, 协调器跟着重算、对齐交给下载那边的请求
 * (D1). 要停的 (D2、D4: 撤回请求, 没下完的那一份由下载那边停下删掉, 下好的留着) 写进以后当场交给下载监督 ([supervisor]). 写不进时什么都不交.
 * 删下好的只有用户当场按的「删除下载」([deleteEpisodes]、[deleteCopies]), 同缓存页删, 当场删, 删不成当场说; 应用自己不删.
 * 同一个命令做两次与做一次一样. 设置只有人改 (设置页、控制台), 记成 `User`.
 *
 * @param airedFacts 一部番此刻的已播出正片与本机已有的; 分集表读不出来为 null
 * @param profileId 这个进程的用户档 (R5a 记下是谁打开的下载)
 */
class SubscriptionCommands internal constructor(
    private val store: SubscriptionRecordStore,
    private val airing: SubscriptionAiring,
    private val airedFacts: suspend (subjectId: Int) -> AiredFacts?,
    private val supervisor: DownloadSupervisor,
    private val profileId: () -> Int = { UserProfiles.currentId },
    /** O10b 换文件连同认集一次办 (见 [DownloadSupervisor.changeEpisodeFiles]) */
    private val changeEpisodeFiles: suspend (EpisodeFileChain) -> EpisodeFileChainResult = { supervisor.changeEpisodeFiles(it) },
    /**
     * J1.4 第 subjectId 部那一路 (版本的键) 能不能指定 (版本列表列着的, 见 VersionListing.pinnable): 因「不是这部」「别的季」「开播前很早就发了」被排除的不能;
     * 没列过为 null (照指定的记)
     */
    private val pinnable: (subjectId: Int, versionKey: String) -> Boolean? = { _, _ -> null },
) {
    /** O1 订阅的排队 (见 [SubscriptionImports]) */
    private val imports = SubscriptionImports(store, airing, airedFacts, profileId)

    /** 应用起来时调一次: 排进来的订阅在 [scope] 里办 (调用的那一头被取消照样办完), 上一次没办完的接着办 */
    fun startImports(scope: CoroutineScope) = imports.start(scope)

    // ---- O1 订阅、O2 取消订阅

    /**
     * O1 订阅 [subjectId] (规则 2: 亲手点「订阅」、同系列、系统主屏上添加、导入收藏都经它): R1–R5 写上, 下载开关照这一类的默认设置, 版本自动;
     * 下载开着时订上那一刻已播出、当前用户档没看过的集记「要」(分集表读不出来时记 R5a). 已经订阅着的不动 ([SubscribeResult.subscribed] 为 false).
     */
    suspend fun subscribe(subjectId: Int, origin: SubscriptionOrigin): SubscribeResult = subscribeAll(listOf(subjectId), origin).getValue(subjectId)

    /**
     * 订阅 [subjectIds] 里的作品 (同 [subscribe]): 先把这一批排进队 (一次写, 记下操作的时刻与此刻的默认设置), 一部一部办 (见 [SubscriptionImports]),
     * 这一批都办完才返回; 这里被取消, 队里的照样在后台办完. 一次订几部 (订阅弹窗里本部连同勾的同系列) 照这一个交, 入队只写一次
     */
    suspend fun subscribeAll(subjectIds: Collection<Int>, origin: SubscriptionOrigin): Map<Int, SubscribeResult> {
        if (subjectIds.isEmpty()) return emptyMap()
        val before = store.state()
        val due = subjectIds.filterTo(HashSet()) { it !in before.subjects }
        if (due.isNotEmpty() && imports.enqueue(due, origin, profileId())) {
            store.changes.onStart { emit(SubscriptionRecordChange(emptySet(), origin)) }
                .first { store.state().device.imports.none { it.subjectId in due } }
        }
        // 写不进 (排不上、订不上) 的不算订上了
        val after = store.state()
        return subjectIds.associateWith { id ->
            val subscription = after.subjects[id]?.takeIf { id in due }
            SubscribeResult(subscribed = subscription != null, finished = subscription?.subscription?.finished == true, downloading = subscription?.autoDownload == true)
        }
    }

    /**
     * 别的设备上订的 [actedAt] (作品 → 在那边按下订阅的那一刻) 在这台也订上 ([SubscriptionSync]): 同 [subscribeAll] 排进队里办
     * (下载开关照这台的默认设置, 订上的时刻是此刻), 不等办完. 返回排上了没有
     */
    internal suspend fun subscribeSynced(actedAt: Map<Int, Long>): Boolean =
        actedAt.isEmpty() || imports.enqueue(actedAt.keys, SubscriptionOrigin.UserElsewhere, profileId()) { actedAt.getValue(it) }

    /**
     * 订阅弹窗上的下载预告 (O1 的预览, 见 [SubscribeDownloadPreview]): [subjectId] 此刻订上的话属于哪一类 (同订上时, 照 [SubscriptionAiring])、
     * 照这一类的默认设置会不会自动下载, 会的话下哪几集 —— 已播出、当前用户档没看过的 (勾了「下载已看剧集」时看过的也算; 同 [SubscriptionImports] 订上时记的「要」),
     * 本机已有的不另下, 不算. 已经订阅着为 null
     */
    suspend fun subscribeDownloadPreview(subjectId: Int): SubscribeDownloadPreview? {
        val state = store.state()
        if (subjectId in state.subjects) return null
        val settings = state.device.settings.applied()
        val finished = subjectId in airing.finishedAmong(listOf(subjectId))
        val auto = settings.defaults.of(finished) == DownloadMode.AUTO
        val episodes = if (!auto) null else airedOf(subjectId)?.let { facts -> facts.toWant(settings.downloadWatched) - facts.local }
        return SubscribeDownloadPreview(finished, auto, episodes)
    }

    /**
     * O2 取消订阅 [subjectId] (§14): 删掉这部的记录, 记下结束的时刻与用的那一路 ([Ended]). 写进以后 D4: 这一次订阅交给下载那边的请求都撤回
     * (没下完的停下删掉, 下好的留着; 协调器下一轮也照记录对一遍). 「同时删除已下载的 N 集」勾了时界面接着调 [deleteCopies].
     * 写不进 (还订阅着) 时什么都不撤. 返回取消了没有.
     * [atMillis] 是在别的设备上取消的时刻 ([SubscriptionSync]): 记成它, 这台在那以后又订上了的不取消; 在这台上取消的为 null (此刻).
     */
    suspend fun unsubscribe(subjectId: Int, origin: SubscriptionOrigin, atMillis: Long? = null): Boolean = withContext(NonCancellable) {
        val written = store.write(origin) { state, now ->
            val current = state.subjects[subjectId]
            if (current == null || atMillis != null && atMillis <= current.actedAt) state else state.without(subjectId, atMillis ?: now)
        }
        if (subjectId in written.after.subjects) {
            logger.warn { "Subscriptions: unsubscribing $subjectId ($origin) was not written" }
            return@withContext false
        }
        val before = written.before.subjects[subjectId] ?: return@withContext false
        logger.info { "Subscriptions: unsubscribed $subjectId ($origin)" }
        supervisor.withdraw(DownloadOwner.Subscription(subjectId, before.subscribedAtMillis))
        true
    }

    /**
     * 当场删这几份 [keys] (完整身份; 确认时列着的那几份, 谁的都删): 删缓存的捷径, 同缓存页删, 不另记什么 (订阅下好的那几集照旧是交付, 写「已删除」).
     * 返回没删成的那几份 (下载列表读不出来、下载那边删不成), 界面照缓存页那样说没删成.
     */
    suspend fun deleteCopies(keys: Collection<MediaCacheKey>): Set<MediaCacheKey> = withContext(NonCancellable) {
        if (keys.isEmpty()) return@withContext emptySet()
        val listed = loadedDownloads() ?: return@withContext keys.toSet()
        val undeleted = keys.filterTo(HashSet()) { key ->
            !listed.filter { it.key == key && it.presence != Presence.GONE }.all { supervisor.deleteNow(it.cacheId, key) }
        }
        logger.info { "Subscriptions: deleted ${keys - undeleted}" + if (undeleted.isEmpty()) "" else ", not deleted $undeleted" }
        undeleted
    }

    /** [subjectId] 那一次订阅 (订上的时刻 [subscribedAtMillis]) 不订了 (D4): 交给下载那边的请求都撤回 (没下完的停下删掉, 下好的留着) */
    internal suspend fun withdrawSubscription(subjectId: Int, subscribedAtMillis: Long) {
        supervisor.withdraw(DownloadOwner.Subscription(subjectId, subscribedAtMillis))
    }

    // ---- O11 看过、逐部查看的保存

    /** O11 [subjectIds] 在「已查到版本」里看过 (「看过」「全部看过」): R7 去掉, 下不下照各自的开关. 返回写进了没有 */
    suspend fun markSeen(subjectIds: Set<Int>, origin: SubscriptionOrigin): Boolean {
        if (subjectIds.isEmpty()) return true
        val written = store.write(origin) { state, _ -> subjectIds.fold(state) { next, id -> next.withSubject(id) { it.seen() } } }
        return written.written
    }

    /**
     * 逐部查看里「保存」[subjectId]: 版本 [version] (null 不动, O7)、下载 [download] (O3 / O4, 带选集; null 下载开关与勾都不动) 与看过 (O11) 一次写完.
     * 返回写进了没有.
     */
    suspend fun save(subjectId: Int, version: VersionChoice?, download: DownloadChoice?, origin: SubscriptionOrigin): Boolean {
        if (version != null && !pinAllowed(subjectId, version)) return false
        val aired = if (download is DownloadChoice.Auto) airedChoicesOf(subjectId) else null
        val written = store.write(origin) { state, now ->
            if (subjectId !in state.subjects) return@write state
            val switched = when {
                download == null -> (version?.let { state.versionChosen(subjectId, it, origin, now) } ?: state).withSubject(subjectId) { it.seen() }
                // 自己指定了版本的不用重挑 (J1.2 只对自动的)
                version is VersionChoice.Pinned -> state.versionChosen(subjectId, version, origin, now).let { chosen ->
                    val by = AiredBy(profileId(), state.device.settings.downloadWatched)
                    chosen.withSubject(subjectId) { it.withDownload(download, aired, now, by, chosen.chosenAtOf(subjectId)) }
                }
                else -> state.downloadSet(subjectId, download, aired, origin, now, profileId()).let { next -> version?.let { next.versionChosen(subjectId, it, origin, now) } ?: next }
            }
            switched
        }
        val ok = written.written && subjectId in written.after.subjects
        if (ok) afterDownloadChange(subjectId, written)
        return ok
    }

    // ---- O3 / O4 开关下载、O7 换版本

    /**
     * O3 / O4 [subjectId] 的下载开关照 [choice] 改 (「已查到版本」的「下载」、下载管理的开关): 打开时选集弹窗里勾着的已播出集记「要」, 去掉勾的、原来有「要」的清掉;
     * 关掉时还没交付的「要」清掉, 没下完的交给下载那边停下 (D2), 下好的留着. 改下载也算看过 (O11). 返回写进了没有.
     */
    suspend fun setDownload(subjectId: Int, choice: DownloadChoice, origin: SubscriptionOrigin): Boolean {
        val aired = if (choice is DownloadChoice.Auto) airedChoicesOf(subjectId) else null
        val written = store.write(origin) { state, now -> state.downloadSet(subjectId, choice, aired, origin, now, profileId()) }
        val ok = written.written && subjectId in written.after.subjects
        if (ok) afterDownloadChange(subjectId, written)
        return ok
    }

    /**
     * O7 [subjectId] 换版本 ([choice]: 版本列表里选一个 / 改回自动; 通知里「更改版本」也是整部换): 只改版本 (见 [versionChosen]), 各集照 7.1a 从这一刻重新判
     * (正常在下、下好的不动; 你挑的判过下不成的不再用; 以前记的替你挑的、断更不再算). 改版本也算看过. 返回写进了没有.
     */
    suspend fun setVersion(subjectId: Int, choice: VersionChoice, origin: SubscriptionOrigin): Boolean {
        if (!pinAllowed(subjectId, choice)) return false
        val written = store.write(origin) { state, now -> state.versionChosen(subjectId, choice, origin, now) }
        val ok = written.written && subjectId in written.after.subjects
        if (ok) logger.info { "Subscriptions: version of $subjectId set to ${(choice as? VersionChoice.Pinned)?.label ?: "automatic"} ($origin)" }
        return ok
    }

    /**
     * J1.1 / J1.2 已经是自动时再选「自动」(订阅详情、下载管理的版本列表与「暂时没有版本」通知同用这一个): 记 R9, 协调器照此刻那一套偏好重挑一次
     * (有版本的在存着的版本里挑, 不联网; 还没有版本、查完没有的先照存着的, 一个源都没存着时联网查; 见 [versionChosen]); 至多等 [REPICK_WAIT] 挑定.
     * 挑定了给挑到的那一个 (可能跟原来同一路), 挑不出满足偏好的给 [RepickResult.Missing], 还没挑定给 [RepickResult.Picking] (挑定以后版本照常变);
     * 写不进、没订着、不是自动的 (指定的照 [setVersion] 改回自动) 为 null.
     */
    suspend fun repickAuto(subjectId: Int, origin: SubscriptionOrigin): RepickResult? {
        val before = store.state().subjects[subjectId] ?: return null
        if (before.selection.version.mode != VersionMode.AUTO) return null
        val written = store.write(origin) { state, now -> state.versionChosen(subjectId, VersionChoice.Auto, origin, now) }
        val requested = written.after.subjects[subjectId]?.selection?.request ?: return null
        if (!written.written) return null
        logger.info { "Subscriptions: picking the version of $subjectId again with the preference in use ($origin)" }
        // 等协调器办完这一次 (R9 清掉或换了一次)
        val done = withTimeoutOrNull(REPICK_WAIT) {
            store.changes.onStart { emit(SubscriptionRecordChange(emptySet(), origin)) }.first { store.state().subjects[subjectId]?.selection?.request != requested }
        } != null
        val version = store.state().subjects[subjectId]?.selection?.version ?: return null
        return when {
            !done -> RepickResult.Picking
            version.auto != null -> RepickResult.Picked(version.auto)
            else -> RepickResult.Missing(version.miss)
        }
    }

    /** J1.4 [choice] 能不能记: 指定的那一路在版本列表里因「不是这部」「别的季」「开播前很早就发了」被排除的不收 (记一行日志); 别的照记 */
    private fun pinAllowed(subjectId: Int, choice: VersionChoice): Boolean {
        val pinned = choice as? VersionChoice.Pinned ?: return true
        if (pinnable(subjectId, pinned.lineage.encodedKey()) != false) return true
        logger.info { "Subscriptions: version ${pinned.label} of $subjectId is not of this work or season, not pinned" }
        return false
    }

    /**
     * A61 打开整部的版本列表时重查, 列到了满足偏好的版本 ([VersionListing] 列完时调): 自动、查完没有的这一部让协调器照查到的重挑 (见 [preferredListed]).
     * 写不进只记日志 (下一次补查照旧).
     */
    suspend fun preferredListed(subjectId: Int) {
        val written = store.write(SubscriptionOrigin.User) { state, now -> state.preferredListed(subjectId, SubscriptionOrigin.User, now) }
        if (written.after.subjects[subjectId]?.selection?.request != written.before.subjects[subjectId]?.selection?.request) {
            logger.info { "Subscriptions: the version list of $subjectId found a version meeting the preference, picking again" }
        }
    }

    // ---- O5 要、O6 取消、O10 换资源、O12 删除

    /**
     * O5 要下 [subjectId] 的这几集 (不下载的作品里、下载管理里勾上): 记「要」(跳过的撤掉). 其中交付过而本机下好的各份都是别的版本的 (O5a, 见 [otherVersionOnly])
     * 记「要 (换)」照当前版本再下一份, 下好了交付, 原来那份留着. 返回记下了的那几集
     */
    suspend fun requestEpisodes(subjectId: Int, episodeIds: Set<Int>, origin: SubscriptionOrigin): Set<Int> {
        if (episodeIds.isEmpty()) return emptySet()
        val newCopies = otherVersionOnlyOf(subjectId, episodeIds)
        val written = store.write(origin) { state, now ->
            state.withSubject(subjectId) { it.requested(episodeIds, newCopies, now, state.chosenAtOf(subjectId)) }
        }
        val after = written.after.subjects[subjectId] ?: return emptySet()
        val recorded = episodeIds.filterTo(HashSet()) { after.subscription.episode(it).state.let { s -> s == EpisodeState.WANT || s == EpisodeState.REPLACE } }
        val again = recorded intersect newCopies
        logger.info { "Subscriptions: requested episodes ${recorded.sorted()} of $subjectId ($origin)" + if (again.isEmpty()) "" else ", a new copy of the version in use for ${again.sorted()}" }
        return recorded
    }

    /** O5a [episodeIds] 里交付过、本机下好的各份都不是此刻用的那一路的那几集; 下载列表读不出来时为空 (照 [requestEpisodes] 原来的记「要」) */
    private suspend fun otherVersionOnlyOf(subjectId: Int, episodeIds: Set<Int>): Set<Int> {
        val state = store.state()
        val subscription = state.subjects[subjectId]?.subscription ?: return emptySet()
        val inUse = state.selectionOf(subjectId).version.inUse ?: return emptySet()
        val downloads = loadedDownloads() ?: return emptySet()
        return episodeIds.filterTo(HashSet()) { id ->
            val record = subscription.episode(id)
            val current = record.request?.found?.takeIf { it.lineageKey == inUse.key }?.mediaId
            record.state == EpisodeState.DELIVERED && otherVersionOnly(subjectId, id, downloads, inUse, current)
        }
    }

    /** O10a 第 [episodeId] 集「自动选择」: 记「要」, 开新请求照订阅的版本与偏好取 (之前你挑的不再用, 见 [autoPicked], 7.1b). 返回记下了没有 */
    suspend fun autoPickEpisode(subjectId: Int, episodeId: Int, origin: SubscriptionOrigin): Boolean {
        val written = store.write(origin) { state, now ->
            state.withSubject(subjectId) { it.autoPicked(episodeId, now, state.chosenAtOf(subjectId)) }
        }
        val after = written.after.subjects[subjectId] ?: return false
        val record = after.subscription.episode(episodeId)
        val recorded = record.request?.let { it.id > 0 && it.pick == null } == true && (record.state == EpisodeState.WANT || record.state == EpisodeState.REPLACE)
        logger.info { "Subscriptions: automatic selection of episode $episodeId of $subjectId ($origin), recorded $recorded" }
        return recorded
    }

    /** O6 取消 [subjectId] 的这几集 (订阅详情、下载管理): 记「跳过」; 写进以后 D2: 没下完的交给下载那边停下删掉, 下好的留着. 返回记下了的那几集 */
    suspend fun cancelEpisodes(subjectId: Int, episodeIds: Set<Int>, origin: SubscriptionOrigin): Set<Int> {
        if (episodeIds.isEmpty()) return emptySet()
        val written = store.write(origin) { state, _ -> state.withSubject(subjectId) { it.cancelled(episodeIds) } }
        val after = written.after.subjects[subjectId] ?: return emptySet()
        val skipped = episodeIds.filterTo(HashSet()) { after.subscription.episode(it).state == EpisodeState.SKIP }
        if (skipped.isEmpty()) return skipped
        supervisor.withdraw(DownloadOwner.Subscription(subjectId, after.subscribedAtMillis), skipped)
        logger.info { "Subscriptions: the user cancelled ${skipped.sorted()} of $subjectId ($origin)" }
        return skipped
    }

    /**
     * O12 删除 [subjectId] 的这几集 (订阅详情、下载管理, 「删除下载」): 删这几集本机已有的各份的捷径, 谁下的都删 (订阅下的、你自己缓存的、播放时缓存的;
     * 下好的、没下完的), 同缓存页删, 当场删.
     * 同一次写改记录 (见 [deleted]): 本机有下好的一份的记交付 (本来就是交付的不变), 没下完的、要了还没建出那一份的 (在排队) 记「跳过」,
     * 交付过而本机那份已经没了的 (「已删除」) 照旧是交付. 写进以后撤回这几集的请求, 当场删那几份. 返回删成了的那几集 (本机的各份都删掉了);
     * 写不进、下载列表读不出来时一份都不删, 返回空的.
     */
    suspend fun deleteEpisodes(subjectId: Int, episodeIds: Set<Int>, origin: SubscriptionOrigin): Set<Int> = withContext(NonCancellable) {
        if (episodeIds.isEmpty()) return@withContext emptySet()
        val subscribed = store.state().subjects[subjectId] ?: return@withContext emptySet()
        val owner = DownloadOwner.Subscription(subjectId, subscribed.subscribedAtMillis)
        val all = loadedDownloads() ?: return@withContext emptySet()
        val here = all.filter { it.subjectId == subjectId && it.episodeId in episodeIds && it.presence != Presence.GONE }
        val finished = here.filter { it.finished }.mapNotNullTo(HashSet()) { it.episodeId }
        val written = store.write(origin) { state, _ ->
            if (state.subjects[subjectId]?.subscribedAtMillis != owner.subscribedAtMillis) state
            else state.withSubject(subjectId) { it.deleted(episodeIds, finished) }
        }
        if (!written.written || written.after.subjects[subjectId]?.subscribedAtMillis != owner.subscribedAtMillis) return@withContext emptySet()
        supervisor.withdraw(owner, episodeIds)
        val failed = here.filterNot { copy -> supervisor.deleteNow(copy.cacheId, copy.key) }.mapNotNullTo(HashSet()) { it.episodeId }
        logger.info { "Subscriptions: the user deleted ${episodeIds.sorted()} of $subjectId ($origin): ${here.map { it.cacheId }}" + if (failed.isEmpty()) "" else ", not deleted ${failed.sorted()}" }
        episodeIds - failed
    }

    /**
     * O10 [subjectId] 的第 [episodeId] 集换资源 (单集「更换资源…」挑了 [media], 长按指定了种子里的文件 [fileInTorrent] 时照它取): 记「要」,
     * 本机已经有下好的一份时记「要 (换)」: 再下一份 [media], 下好了交付; 本机已有的各份不动 (要删在缓存页或「删除下载」里删). R6.4 记你挑的. 返回记下了没有.
     * 挑的那一行是别的站列出的、这一集本机已有一份的同一个种子 (T12a): 记本机那一份的资源 (下载那边照它认, 不为那一行另建一份)
     */
    suspend fun replaceEpisode(subjectId: Int, episodeId: Int, media: Media, origin: SubscriptionOrigin, fileInTorrent: String? = null): Boolean =
        replaced(subjectId, episodeId, mediaHere(subjectId, episodeId, media), origin, fileInTorrent, notFinished = emptySet())

    /** T12a 第 [episodeId] 集本机有 [media] 这条资源的一份 (编号一样或同一个种子) 时是那一份当初那条资源, 没有时是 [media] 自己 */
    private suspend fun mediaHere(subjectId: Int, episodeId: Int, media: Media): Media = supervisor.localMediaOf(media, subjectId, episodeId) ?: media

    /**
     * O10b 换文件 (单集「更换资源…」长按 [media], 在列出的种子文件里挑了 [fileInTorrent]), 连同换下来的那几份认给哪几集 ([handovers],
     * 用户在界面上一环一环挑的; [deleteLast] = 最后换下来的那一份用户选了「不属于任何一集」, 红字确认过; [lastToStart] = 最后换下来的那一份是片库里的、
     * 认出就是这一集挑的文件, 用户把它认回给这一集). 一集一条资源只能有一份:
     * - 先照这一串办本机的文件 ([DownloadSupervisor.changeEpisodeFiles]): 这一集改用 [fileInTorrent], 换下来的依次配给 [handovers];
     *   办成了再在同一次写里记: 这一集照 [replaceEpisode] 记你挑的这条与这个文件, 被认上的那几集 (现在有这条资源下好的一份) 记交付
     *   (认上就算有了, 不再为它们另下). 先办再记: 记了文件而那一份还取着原来的, 下载那边会把它认作这一回的、不另建;
     * - 片库里的文件认回给这一集 ([lastToStart]) 或在同一个种子目录里接到挑的成片: 同被认上的几集一样记交付, 不开新请求、不另下;
     * - 这一集那一份不认就要删 (在网盘、在片库而没认给哪一集): 什么都不记, 返回 [EpisodeFileChange.NEEDS_DELETE]; 红字确认以后再带 [deleteCopy] 调:
     *   当场删掉那一份 (同「删除下载」), 删成了 (或已经不在) 再记, 删不成什么都不记、不建;
     * - 问完以后本机变了、这一串里有文件在播、片库在搬、办到一半出错: 什么都不记 (本机照原样).
     */
    suspend fun changeEpisodeFile(
        subjectId: Int,
        episodeId: Int,
        media: Media,
        fileInTorrent: String,
        origin: SubscriptionOrigin,
        handovers: List<EpisodeInfo> = emptyList(),
        deleteLast: Boolean = false,
        deleteCopy: Boolean = false,
        lastToStart: Boolean = false,
    ): EpisodeFileChange = withContext(NonCancellable) {
        // T12a 在别的站列出的同一个种子那一行上换文件: 办的、记的都是本机那一份 (它自己的资源)
        val here = mediaHere(subjectId, episodeId, media)
        val key = MediaCacheKey(here.mediaId, subjectId.toString(), episodeId.toString())
        val assigned = if (deleteCopy) {
            if (deleteCopies(listOf(key)).isNotEmpty()) {
                logger.info { "Subscriptions: episode $episodeId of $subjectId keeps ${here.mediaId}: its copy was not deleted, file $fileInTorrent not picked ($origin)" }
                return@withContext EpisodeFileChange.NOT_DELETED
            }
            emptySet()
        } else {
            val result = changeEpisodeFiles(EpisodeFileChain(key, fileInTorrent, handovers, deleteLast, lastToStart))
            when (result.outcome) {
                EpisodeFileChainOutcome.DONE -> Unit
                EpisodeFileChainOutcome.NEEDS_DELETE -> return@withContext EpisodeFileChange.NEEDS_DELETE
                EpisodeFileChainOutcome.STALE -> return@withContext EpisodeFileChange.STALE
                EpisodeFileChainOutcome.PLAYING -> return@withContext EpisodeFileChange.PLAYING
                EpisodeFileChainOutcome.LIBRARY_MOVING -> return@withContext EpisodeFileChange.LIBRARY_MOVING
                EpisodeFileChainOutcome.FAILED -> return@withContext EpisodeFileChange.NOT_SAVED
            }
            // 被认上的那几集照作品与链里的集认 (那一份自己的站点编号照旧是它的: 同一个种子别的站编号的也算, T12a)
            val chain = handovers.mapTo(hashSetOf(episodeId)) { it.episodeId }
            val assignedHere = result.assigned.filter { it.subjectId == key.subjectId }.mapNotNullTo(HashSet()) { it.episodeId.toIntOrNull()?.takeIf { id -> id in chain } }
            // 认回给这一集: 这一集已经有挑的那个文件下好的一份, 跟被认上的几集一起记交付, 不记你挑的、不开新请求
            if (episodeId in assignedHere) return@withContext assignedDelivered(subjectId, assignedHere, origin)
            assignedHere
        }
        // 这一集那一份改用了新文件 (回到没下完)、删掉了、认给了别的集, 都不算本机已有下好的
        if (replaced(subjectId, episodeId, here, origin, fileInTorrent, notFinished = setOf(key), assigned = assigned)) EpisodeFileChange.CHANGED
        else EpisodeFileChange.NOT_SAVED
    }

    /** O10b 被认上的那几集 [episodeIds] 记交付 (认上就算有了); 写不进为 [EpisodeFileChange.NOT_SAVED] */
    private suspend fun assignedDelivered(subjectId: Int, episodeIds: Set<Int>, origin: SubscriptionOrigin): EpisodeFileChange {
        val written = store.write(origin) { state, _ -> state.withSubject(subjectId) { it.assignedHere(episodeIds) } }
        val after = written.after.subjects[subjectId]
        if (!written.written || after == null || episodeIds.any { after.subscription.episode(it).state != EpisodeState.DELIVERED }) return EpisodeFileChange.NOT_SAVED
        logger.info { "Subscriptions: the copies handed over delivered ${episodeIds.sorted()} of $subjectId, the last one back to the episode it started from ($origin)" }
        return EpisodeFileChange.DELIVERED
    }

    /**
     * [replaceEpisode] 照办; [notFinished] 是这一次刚换了文件、刚删掉的那几份 (下载列表可能还列着下好的样子, 不算本机已有下好的);
     * [assigned] 是同一次换文件里被认上这条资源下好的一份的那几集, 同一次写里记交付
     */
    private suspend fun replaced(
        subjectId: Int,
        episodeId: Int,
        media: Media,
        origin: SubscriptionOrigin,
        fileInTorrent: String?,
        notFinished: Set<MediaCacheKey>,
        assigned: Set<Int> = emptySet(),
    ): Boolean {
        val finished = loadedDownloads().orEmpty().any {
            it.subjectId == subjectId && it.episodeId == episodeId && it.finished && it.presence != Presence.GONE && it.key !in notFinished
        }
        val written = store.write(origin) { state, now ->
            state.withSubject(subjectId) {
                it.replaced(episodeId, EpisodeMedia(media.mediaId, media.mediaSourceId, now, fileInTorrent), finished, chosenAt = state.chosenAtOf(subjectId))
                    .assignedHere(assigned)
            }
        }
        val after = written.after.subjects[subjectId]
        val request = after?.subscription?.episode(episodeId)?.request
        if (after == null || !written.written || request?.pick?.mediaId != media.mediaId) return false
        logger.info {
            "Subscriptions: episode $episodeId of $subjectId uses the picked ${media.mediaId}" + (fileInTorrent?.let { ", file $it" } ?: "") +
                (if (assigned.isEmpty()) "" else ", the copies handed over delivered ${assigned.sorted()}") + " ($origin)"
        }
        // 你挑的这条资源 (连同指定的文件) 当场交给下载那边: 它手里就有能建的那条资源, 不靠下一轮再查到 (原站不再列出、只在本机列着的也建得了);
        // 跟下一轮照这条记录交的是同一条 (同一个人、这条资源、这条记录当前请求的编号), 下一轮再交只是照旧. 交不进去不算记下了
        if (media.kind != MediaSourceKind.BitTorrent) return true
        val owner = DownloadOwner.Subscription(subjectId, after.subscribedAtMillis)
        // 订阅这一集手上那一份卡着 (停滞、拿不到种子信息) 而换成了别的资源: 先接替再撤回 (D1), 新的建起来以后才停下删它, 同下一轮照记录交的
        val stuck = loadedDownloads().orEmpty().firstOrNull {
            it.owner == owner && it.episodeId == episodeId && it.presence == Presence.PRESENT && !it.finished && it.stuck &&
                it.mediaId != media.mediaId && (it.torrentHash == null || it.torrentHash != torrentHashOf(media))
        }
        val handed = supervisor.submit(
            DownloadRequest(
                owner = owner,
                subjectId = subjectId,
                episodeId = episodeId,
                media = media,
                fileInTorrent = fileInTorrent,
                handsOver = setOfNotNull(stuck?.cacheId),
                picked = true,
                requestId = request.id,
            ),
        )
        if (!handed) logger.warn { "Subscriptions: the picked ${media.mediaId} of episode $episodeId of $subjectId was recorded but the download side did not take it ($origin)" }
        return handed
    }

    // ---- 新剧集通知

    /**
     * 当前用户档记下或清掉各部作品留着的新剧集通知 ([marks]: 作品 → 新的那一条, null = 清掉). 只记订阅着的 (记下是哪一次订阅);
     * 顺带清掉这个档记着的已经不算数的 (不再订阅、取消后又订的). 是应用自己记下发过哪一条, 记成 [SubscriptionOrigin.Automatic].
     */
    suspend fun setNewEpisodeMarks(marks: Map<Int, NewEpisodeMark?>) {
        if (marks.isEmpty()) return
        logger.info { "Subscriptions: new-episode notices " + marks.entries.joinToString { (id, mark) -> "$id: " + (mark?.let { "episodes ${it.episodeIds} since ${it.atMillis}" } ?: "cleared") } }
        store.write(SubscriptionOrigin.Automatic) { state, _ ->
            val subjects = state.subjects
            val next = state.profile.newEpisodes.filter { (subjectId, standing) -> subjects[subjectId]?.subscribedAtMillis == standing.subscribedAtMillis }.toMutableMap()
            for ((subjectId, mark) in marks) {
                val sub = subjects[subjectId]
                if (mark == null || sub == null) next.remove(subjectId) else next[subjectId] = StandingNewEpisodes(sub.subscribedAtMillis, mark)
            }
            if (next == state.profile.newEpisodes) state else state.copy(profile = state.profile.copy(newEpisodes = next))
        }
    }

    // ---- 设置 (只有人改, 记成 User)

    /**
     * 改订阅的设置: 读和写在同一把锁里 (设置页与控制台同时各改一项时, 后写的不把先写的那项盖回旧值). 返回改了没有 (没变、写不进都为 false).
     * 默认设置 (O13) 只影响之后订上的作品.
     */
    suspend fun updateSettings(transform: (SubscriptionSettings) -> SubscriptionSettings): Boolean {
        val written = store.write(SubscriptionOrigin.User) { state, _ -> state.withDevice { it.copy(settings = transform(it.settings)) } }
        return written.written && written.after.device.settings != written.before.device.settings
    }

    /** 打开了自动下载的订阅有几部, 排着队、订上就会自动下载的也算 (从高级订阅切到基础订阅前的确认里写, 产品设计 4a) */
    suspend fun autoDownloadingCount(): Int {
        val state = store.state()
        val queued = state.device.imports.filter { it.subjectId !in state.subjects }
        val finished = airing.finishedAmong(queued.map { it.subjectId })
        return state.subjects.values.count { it.autoDownload } + queued.count { it.defaults.of(it.subjectId in finished) == DownloadMode.AUTO }
    }

    /**
     * 切换基础 / 高级订阅 (产品设计 4a): 切到基础 ([on] = false) 时打开了自动下载的订阅照 O4 关掉下载 (还没交付的「要」清掉、没下完的停下, 本机已有的不动),
     * 排着队还没订上的 ([PendingImport]) 改成订上也不下载, 与开关写在同一次里; 界面先照 [autoDownloadingCount] 确认. 切到高级只改开关, 订阅都不动. 返回改了没有
     */
    suspend fun setAdvanced(on: Boolean): Boolean {
        val written = store.write(SubscriptionOrigin.User) { state, now ->
            val downloading = if (on) emptyList() else state.subjects.filterValues { it.autoDownload }.keys.toList()
            val off = downloading.fold(state) { next, id -> next.downloadSet(id, DownloadChoice.Off, null, SubscriptionOrigin.User, now, profileId()) }
            off.withDevice { device ->
                device.copy(
                    settings = device.settings.copy(advanced = on),
                    imports = if (on) device.imports else device.imports.map { it.copy(defaults = SubscribeDefaults()) },
                )
            }
        }
        if (!written.written) return false
        for (subjectId in written.before.subjects.keys) afterDownloadChange(subjectId, written)
        return written.after.device.settings != written.before.device.settings
    }

    /** O13 改默认设置 (只影响之后订上的作品). 返回改了没有 */
    suspend fun updateDefaults(transform: (SubscribeDefaults) -> SubscribeDefaults): Boolean =
        updateSettings { it.copy(defaults = transform(it.defaults)) }

    /** [kind] 这一类操作要不要先弹确认, 别的类不动 */
    suspend fun setConfirm(kind: SubscribeConfirmKind, on: Boolean) = updateSettings { it.copy(confirms = it.confirms.with(kind, on)) }

    /** 「主屏操作」 */
    suspend fun setPlayNextAction(action: TvPlayNextAction) = updateSettings { it.copy(playNextAction = action) }

    /** 订阅弹窗里各档的详细说明显不显示 */
    suspend fun setOptionHelp(shown: Boolean) = updateSettings { it.copy(optionHelp = shown) }

    // ---- 调试

    /** 调试用 (控制台 `api/debug/subscribe/clear`): 订阅着的 (给了 [subjectIds] 时只这几部) 都去掉. 本机的下载不动 */
    suspend fun debugClear(subjectIds: Set<Int>? = null) {
        store.write(SubscriptionOrigin.User) { state, now -> (subjectIds ?: state.subjects.keys).fold(state) { next, id -> next.without(id, now) } }
    }

    // ----

    /**
     * 选集弹窗里 [subjectId] 的已播出各集 (O3): 一打开勾着当前用户档没看过的 (「下载已看剧集」勾上时看过的也勾), 跳过的、交付过而本机没有了的不勾;
     * 本机已有的勾着. 分集表读不出来为 null.
     */
    internal suspend fun airedChoicesOf(subjectId: Int): AiredChoices? {
        val facts = airedOf(subjectId) ?: return null
        val state = store.state()
        val sub = state.subjects[subjectId]?.subscription
        return airedChoicesOf(facts, sub, state.device.settings.downloadWatched)
    }

    /** O3 / O4 写进以后: 不再要的集 (关了下载、去掉勾的) 交给下载那边的请求撤回 (D2: 没下完的停下删掉, 下好的留着); 协调器下一轮照规则还会对一遍 */
    private suspend fun afterDownloadChange(subjectId: Int, written: SubscriptionRecordStore.Written) {
        val before = written.before.subjects[subjectId] ?: return
        val after = written.after.subjects[subjectId] ?: return
        val dropped = before.episodes.filter { (id, record) ->
            val was = record.state == EpisodeState.WANT || record.state == EpisodeState.REPLACE
            was && after.subscription.episode(id).state.let { it != EpisodeState.WANT && it != EpisodeState.REPLACE }
        }.keys + after.subscription.episodes.filter { (id, record) ->
            // 去掉勾记了跳过的 (打开下载以后播出的, 原来没有记录也照 J2.5 在下)
            record.state == EpisodeState.SKIP && before.subscription.episode(id).state != EpisodeState.SKIP
        }.keys
        if (dropped.isNotEmpty() || before.autoDownload && !after.autoDownload) {
            val owner = DownloadOwner.Subscription(subjectId, after.subscribedAtMillis)
            // 关掉下载: 订阅的那几份里没下完的都停下 (D2); 去掉勾的那几集撤回
            if (before.autoDownload && !after.autoDownload) supervisor.withdraw(owner) else supervisor.withdraw(owner, dropped)
        }
    }

    /** 已播出的正片与本机已有的 ([airedFacts]); 读不出来为 null */
    private suspend fun airedOf(subjectId: Int): AiredFacts? = try {
        airedFacts(subjectId) ?: null.also { logger.warn { "Subscriptions: aired episodes of $subjectId unknown, the aired ones are read later" } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.warn(e) { "Subscriptions: reading aired episodes of $subjectId failed, the aired ones are read later" }
        null
    }

    /** 下载监督列的各份; [DOWNLOADS_LOAD_TIMEOUT] 内还没读出来为 null */
    private suspend fun loadedDownloads(): List<SupervisedDownload>? =
        withTimeoutOrNull(DOWNLOADS_LOAD_TIMEOUT) { supervisor.downloads.filterNotNull().first() }

    private companion object {
        val logger = logger<SubscriptionCommands>()

        /** 已经是自动时再选「自动」等协调器挑定至多多久 (照存着的重挑, 平常几秒) */
        val REPICK_WAIT = 30.seconds

        /** 删下载时等下载列表读出来至多多久 */
        val DOWNLOADS_LOAD_TIMEOUT = 15.seconds
    }
}

/**
 * 订上 (O1)、R5a 读到分集表时 (E14) 要记「要」的已播出集: 当前用户档没看过的, [includeWatched] (「下载已看剧集」) 时看过的也算;
 * 给了 [airedBefore] 的只算那一刻以前播出的 (不知道播出时刻的也算; 以后播出的照 J2.5)
 */
internal fun AiredFacts.toWant(includeWatched: Boolean, airedBefore: Long? = null): Set<Int> =
    aired.filter { (id, watched) -> (includeWatched || !watched) && (airedBefore == null || (airedAt[id] ?: 0) < airedBefore) }.mapTo(LinkedHashSet()) { it.first }

/**
 * 选集弹窗的各集 (O3): [facts] 的已播出集 ([sub] 是这部此刻的记录, 还没订为 null). 已经记了要的、本机已有的勾着, 跳过的、交付过而本机没有了的不勾;
 * 别的: 下载开着时照 J2 此刻会不会下 —— 打开以后播出的勾着 (J2.5, 看没看过都一样), 打开以前播出、没记要的不勾 (J2.6);
 * 下载关着时 (打开下载的预览) 当前用户档没看过的勾着 ([includeWatched] 时看过的也算).
 */
internal fun airedChoicesOf(facts: AiredFacts, sub: Subscription?, includeWatched: Boolean): AiredChoices {
    val ticked = facts.aired.filter { (id, watched) ->
        val state = sub?.episode(id)?.state
        when {
            id in facts.local -> true
            state == EpisodeState.WANT || state == EpisodeState.REPLACE -> true
            state == EpisodeState.SKIP || state == EpisodeState.DELIVERED -> false
            sub != null && sub.download.on -> sub.download.airedAfterOn(facts.airedAt[id])
            else -> includeWatched || !watched
        }
    }.mapTo(HashSet()) { it.first }
    return AiredChoices(facts.aired.map { it.first }, ticked, facts.local, facts.airedAt)
}
