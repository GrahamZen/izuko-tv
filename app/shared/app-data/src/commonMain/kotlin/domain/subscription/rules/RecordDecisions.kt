/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.AiredBy
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.Ended
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeRequest
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubjectSelection
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionStoreState
import me.him188.ani.app.domain.subscription.SubscriptionsState
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.VersionNews

/*
 * 订阅记录怎么改, 都是纯函数 (产品设计 §7.3 操作表、§9 事件表): 命令在锁外读好事实 (属于哪一类、已播出的集、本机的各份), 在
 * [me.him188.ani.app.domain.subscription.SubscriptionRecordStore.write] 里照它们改. 每个改法注明操作表 / 事件表的行号.
 */

// ---------------------------------------------------------------- 改在哪

/** 整机那一份照 [change] 改 */
internal inline fun SubscriptionsState.withDevice(change: (SubscriptionStoreState) -> SubscriptionStoreState): SubscriptionsState {
    val next = change(device)
    return if (next == device) this else copy(device = next)
}

/** [subjectId] 照 [change] 改 (没订阅着的不动) */
internal fun SubscriptionsState.withSubject(subjectId: Int, change: (Subscription) -> Subscription): SubscriptionsState {
    val current = device.subjects[subjectId] ?: return this
    val next = change(current)
    if (next == current) return this
    return copy(device = device.copy(subjects = device.subjects + (subjectId to next)))
}

/** [subjectId] 版本那一份照 [change] 改 (没订阅着的不动) */
internal fun SubscriptionsState.withSelection(subjectId: Int, change: (SubjectSelection) -> SubjectSelection): SubscriptionsState {
    if (subjectId !in device.subjects) return this
    val next = change(selectionOf(subjectId))
    if (next == device.selections[subjectId]) return this
    return copy(device = device.copy(selections = device.selections + (subjectId to next)))
}

/** 第 [episodeIds] 这几集各照 [change] 改 (什么都没记的由 [SubscriptionsState.normalized] 去掉) */
internal inline fun Subscription.withEpisodes(episodeIds: Collection<Int>, change: (EpisodeRecord) -> EpisodeRecord): Subscription =
    withEachEpisode(episodeIds) { _, record -> change(record) }

/** 第 [episodeIds] 这几集各照 [change] (集号, 原来的记录) 改 */
internal inline fun Subscription.withEachEpisode(episodeIds: Collection<Int>, change: (Int, EpisodeRecord) -> EpisodeRecord): Subscription {
    if (episodeIds.isEmpty()) return this
    val next = episodes.toMutableMap()
    for (id in episodeIds) next[id] = change(id, episode(id))
    return if (next == episodes) this else copy(episodes = next)
}

// ---------------------------------------------------------------- O1 订阅、O2 取消订阅

/**
 * 订上一部时锁外读好的: [finished] 是已完结的 (R2); [aired] 是订上那一刻已播出、当前用户档没看过的正片 (「下载已看剧集」勾上时看过的也算),
 * 分集表读不出来为 null
 */
data class SubscribeRead(val finished: Boolean, val aired: Set<Int>?)

/**
 * O1 订上 [subjectIds] 里还没订阅着的: R1 [now] (排队订的是排进来的那一刻)、R1b [actedAtMillis]、R2 照 [read] (没读到的当连载中)、R5 照这一类的默认设置 [defaults] (T9; 排队订的照排队时的)、
 * 版本自动; 下载开着时订上那一刻已播出、没看过的集记「要」, 分集表读不出来时记 R5a. 版本还没定下的记下 R9 (这一次是谁、什么时候要的).
 */
internal fun SubscriptionsState.subscribed(
    subjectIds: Collection<Int>,
    read: Map<Int, SubscribeRead>,
    origin: SubscriptionOrigin,
    now: Long,
    profileId: Int,
    defaults: SubscribeDefaults = device.settings.applied().defaults,
    downloadWatched: Boolean = device.settings.downloadWatched,
    actedAtMillis: Long? = null,
): SubscriptionsState = subjectIds.filter { it !in device.subjects }.fold(this) { next, id ->
    val facts = read[id] ?: SubscribeRead(finished = false, aired = null)
    val on = defaults.of(facts.finished) == DownloadMode.AUTO
    val subscription = Subscription(
        subscribedAtMillis = now,
        subscribedBy = profileId,
        finished = facts.finished,
        download = DownloadSwitch(
            on = on, onAtMillis = if (on) now else 0, airedUnread = on && facts.aired == null,
            airedBy = AiredBy(profileId, downloadWatched).takeIf { on && facts.aired == null },
        ),
        actedAtMillis = actedAtMillis,
    ).let { if (on) it.withEpisodes(facts.aired.orEmpty()) { r -> r.copy(state = EpisodeState.WANT) } else it }
    next.copy(device = next.device.copy(subjects = next.device.subjects + (id to subscription)))
        .withSelection(id) { SubjectSelection(SubscribedVersion(createdAtMillis = now), SelectionRequest(origin, now)) }
}

/**
 * O2 不再订阅 [subjectId] (整机): 去掉这部的记录, 记下结束的时刻与那时用的那一路 ([Ended]). 没订阅着的不动.
 * 结束的时刻总比按下订阅的那一刻 ([Subscription.actedAt]) 晚: 从别的设备同步来的是那边的钟, 比这台快时照这台的钟记会显得先取消后订, 下次同步又订回来
 */
internal fun SubscriptionsState.without(subjectId: Int, now: Long): SubscriptionsState {
    val current = subjects[subjectId] ?: return this
    val version = current.version
    return copy(
        device = device.copy(
            subjects = device.subjects - subjectId,
            ended = device.ended +
                (subjectId to Ended(maxOf(now, current.actedAt + 1), version.pinned ?: version.auto, current.subscription.subscribedBy)),
        ),
    )
}

// ---------------------------------------------------------------- O3 / O4 开关下载

/**
 * 打开下载时选集弹窗里列的已播出各集 (锁外读的): [aired] 照集的先后, 一打开勾着的 [ticked] (当前用户档没看过的, 「下载已看剧集」勾上时看过的也算;
 * 跳过的、交付过而本机没有了的不勾), 本机有下好的一份的 [local] (勾着、压淡, 改不了), 各集的播出时刻 [airedAt] (不知道的没有)
 */
data class AiredChoices(val aired: List<Int>, val ticked: Set<Int>, val local: Set<Int>, val airedAt: Map<Int, Long> = emptyMap())

/**
 * 下载开关照 [choice] 改 ([aired] 是锁外读的选集弹窗那几集; 分集表读不出来为 null):
 * - O4 关掉: 只在真的从开到关时办 —— R5 关, 还没交付的「要」(含要 (换)) 清掉, 各集的当前请求结束 ([ended]: 还在盯的查到的与断更留着), 别的不动;
 *   原来就关着的不动 (手动要的集照旧);
 * - O3 打开: R5 开 (原来关着的从此刻算); 一打开勾着的加上你勾上的、去掉你去掉勾的, 记「要」(交付过而本机还有的照旧是交付);
 *   你去掉勾的: 打开下载以后播出的记「跳过」(不然照 J2.5 照下), 以前播出的、原来有「要」的清掉; 没交上来的集不动.
 *   分集表读不出来时记 R5a (E14 读到了再定), 你勾上、去掉勾的当场照记录记下 ([withChosenUnread]), E14 不补它们. 已经开着的只照你改过的勾改.
 *   勾上的里本机下好的都是别的版本的 ([DownloadChoice.Auto.newCopies]) 照 O5a 再下一份 ([newCopyChosen]; [chosenAt] 是用的那一路这一次选定的时刻).
 */
internal fun Subscription.withDownload(choice: DownloadChoice, aired: AiredChoices?, now: Long, by: AiredBy, chosenAt: Long = 0): Subscription = when (choice) {
    // O4: 还没交付的「要」清掉; 各集的当前请求同 O6 结束 (7.1b: 下不成、另找、你挑的、替你挑的不再算), 还在盯的查到的与断更留着 (不下载的作品也提醒断更)
    DownloadChoice.Off -> if (!download.on) this else copy(download = download.copy(on = false, airedUnread = false, airedBy = null, airedTouched = emptySet()))
        .withEpisodes(episodes.keys) { record ->
            record.copy(state = record.state.takeUnless { it == EpisodeState.WANT || it == EpisodeState.REPLACE }).ended()
        }

    // O3
    is DownloadChoice.Auto -> {
        val wasOn = download.on
        val switched = if (wasOn) this else copy(download = DownloadSwitch(on = true, onAtMillis = now, airedUnread = aired == null, airedBy = by.takeIf { aired == null }))
        val newCopy = { id: Int, record: EpisodeRecord -> if (id in choice.newCopies) record.newCopyChosen(now, chosenAt) else null }
        if (aired == null) switched.withChosenUnread(choice.chosen.orEmpty(), choice.unchosen, wasOn, newCopy)
        else switched.withChosen(aired, (if (wasOn) emptySet() else aired.ticked) + choice.chosen.orEmpty() - choice.unchosen, choice.unchosen, newCopy)
    }
}

/**
 * O3 保存时分集表读不出来 (不知道各集什么时候播出、本机有没有): 你勾上的 [checked]、去掉勾的 [unchecked] 当场照记录记下 ——
 * 勾上的记「要」(交付过的也记: 本机还有的照 J2.3 不重下、照 E7 记回交付, 没有了的重下); 去掉勾的: 交付过的不动, 刚打开下载的 (都是以前播出的)
 * 清掉「要」, 下载原来就开着的记「跳过」(分不清打开以前还是以后播出, 一律不下). 还在等分集表 (R5a) 的记进 [DownloadSwitch.airedTouched], E14 只补别的集.
 * [newCopy] 给出勾上的集要另下一份时的记录 (不是为 null).
 */
private fun Subscription.withChosenUnread(checked: Set<Int>, unchecked: Set<Int>, wasOn: Boolean, newCopy: (Int, EpisodeRecord) -> EpisodeRecord?): Subscription {
    val touched = checked + unchecked
    if (touched.isEmpty()) return this
    val marked = withEachEpisode(touched) { id, record ->
        val state = record.state
        when {
            id in checked -> newCopy(id, record) ?: record.wantedAgain()
            state == EpisodeState.DELIVERED -> record
            // 去掉勾的: 当前请求同 O6 结束 (7.1b)
            wasOn -> record.copy(state = EpisodeState.SKIP).ended()
            state == EpisodeState.WANT || state == EpisodeState.REPLACE -> record.copy(state = null).ended()
            else -> record.ended()
        }
    }
    return if (!marked.download.airedUnread) marked else marked.copy(download = marked.download.copy(airedTouched = marked.download.airedTouched + touched))
}

/**
 * J2.5 播出时刻为 [airedAt] 的一集在开着的下载打开以后播出 (播出时刻同 J2.5 判的那一个; 不知道的 J2.5 也不下): 选集弹窗里勾着, 去掉勾记「跳过」
 */
internal fun DownloadSwitch.airedAfterOn(airedAt: Long?): Boolean = on && airedAt != null && airedAt != 0L && airedAt >= onAtMillis

/** O3 选集弹窗里 [checked] 勾着、[unchecked] 去掉了勾 ([aired] 里别的不动); [newCopy] 给出勾上的集要另下一份时的记录 (不是为 null) */
private fun Subscription.withChosen(
    aired: AiredChoices,
    checked: Set<Int>,
    unchecked: Set<Int>,
    newCopy: (Int, EpisodeRecord) -> EpisodeRecord?,
): Subscription = withEachEpisode(aired.aired) { id, record ->
    val state = record.state
    when {
        id in checked -> when {
            // 本机已有的: 勾上的只有别的版本的照 O5a 再下一份, 别的 (勾着、压淡) 照旧是交付
            id in aired.local -> newCopy(id, record) ?: if (state == EpisodeState.DELIVERED) record else record.wantedAgain()
            else -> record.wantedAgain()
        }

        // 去掉勾的: 当前请求同 O6 结束 (7.1b: 你挑的、替你挑的、另找、下不成都不再算; 还在盯的照旧提醒断更)
        id in unchecked -> when {
            state == EpisodeState.DELIVERED -> record
            // 打开下载以后播出的照 J2.5 会下: 去掉勾记「跳过」(在下的停下删掉)
            download.airedAfterOn(aired.airedAt[id]) -> record.copy(state = EpisodeState.SKIP).ended()
            // 「要」与「要 (换)」都清掉 (要 (换) 的本机有下好的旧份, 之后照 E7 记交付)
            state == EpisodeState.WANT || state == EpisodeState.REPLACE -> record.copy(state = null).ended()
            else -> record.ended()
        }

        else -> record
    }
}

/**
 * J1.2 开关下载时, 自动的版本照新那一套重挑 (先照存着的, 一个源都没存着结果时联网查): 版本是自动的 ([version]; 挑定了的、上次没挑到的都算)、
 * 下载开关真变了 ([downloadBefore] → [downloadAfter]); 看没看过 (R7, 只管「已查到版本」那条通知列不列) 不管. 指定的不动.
 * 开关下载、逐部查看的保存 ([downloadSet]) 都照它判.
 */
fun regroupsOnDownloadSwitch(version: SubscribedVersion, downloadBefore: Boolean, downloadAfter: Boolean): Boolean =
    version.mode == VersionMode.AUTO && downloadAfter != downloadBefore

/**
 * O3 / O4 [subjectId] 的下载开关照 [choice] 改 ([withDownload]), 改下载也算看过 (O11); 照 [regroupsOnDownloadSwitch] 要重挑的
 * 记下 R9 让协调器照新那一套在存着的版本里重挑 (J1.2). 没订着的不动.
 */
internal fun SubscriptionsState.downloadSet(subjectId: Int, choice: DownloadChoice, aired: AiredChoices?, origin: SubscriptionOrigin, now: Long, profileId: Int): SubscriptionsState {
    val before = device.subjects[subjectId] ?: return this
    val after = before.withDownload(choice, aired, now, AiredBy(profileId, device.settings.downloadWatched), chosenAtOf(subjectId))
    val regroup = regroupsOnDownloadSwitch(selectionOf(subjectId).version, before.download.on, after.download.on)
    return withSubject(subjectId) { after.seen() }
        .let { if (regroup) it.withSelection(subjectId) { sel -> sel.copy(request = SelectionRequest(origin, now)) } else it }
}

/**
 * A61 打开整部的版本列表时重查, 查到了满足偏好的版本: [subjectId] 是自动的、查完没有满足偏好的 (R4 记着没有, [MissReason.NO_MATCH]) 时
 * 记下 R9, 让协调器照查到的 (查询中心存着的结果) 重挑 (J1.1). 指定的、已经有版本的、没订着的不动.
 */
internal fun SubscriptionsState.preferredListed(subjectId: Int, origin: SubscriptionOrigin, now: Long): SubscriptionsState {
    if (subjectId !in device.subjects) return this
    val version = selectionOf(subjectId).version
    if (version.mode != VersionMode.AUTO || version.auto != null || version.miss?.reason != MissReason.NO_MATCH) return this
    return withSelection(subjectId) { it.copy(request = SelectionRequest(origin, now)) }
}

// ---------------------------------------------------------------- O5 要、O6 取消、O10 换资源、O12 删除

/**
 * O5 要下 [episodeIds] (不下载的作品里、下载管理里勾上): 记「要」([wantedAgain]: 跳过的撤掉、开新请求); 已经是要的不动.
 * [otherVersionOnly] 是其中交付过而本机下好的各份都不是此刻用的那一路的 (见 [otherVersionOnly]): 照 [wantedNewCopy] 再下一份当前版本的.
 */
internal fun Subscription.requested(episodeIds: Set<Int>, otherVersionOnly: Set<Int> = emptySet(), now: Long = 0, chosenAt: Long = 0): Subscription {
    val newCopies = episodeIds intersect otherVersionOnly
    return withEpisodes(episodeIds - newCopies) { it.wantedAgain() }
        .withEpisodes(newCopies) { it.wantedNewCopy(now, chosenAt) }
}

/**
 * O5a 交付过的这一集在 [now] 勾上要下, 而本机下好的各份都是别的版本的: 记「要 (换)」, 开新请求照此刻用的那一路取 ([chosenAt] 是那一路这一次选定的时刻).
 * 同单集换资源 (R6.1a): 再下一份, 下好了才交付 (E7 只认这一回请求的那一份), 本机已有的各份不动. 不是交付过的照 [wantedAgain].
 */
internal fun EpisodeRecord.wantedNewCopy(now: Long, chosenAt: Long): EpisodeRecord =
    if (state != EpisodeState.DELIVERED) wantedAgain() else copy(state = EpisodeState.REPLACE, request = EpisodeRequest(id = now, chosenAt = chosenAt))

/**
 * O3 选集弹窗里勾上的这一集本机下好的都是别的版本的: 同 [wantedNewCopy] 照当前版本再下一份. 刚订上、E7 还没记交付的也记「要 (换)」
 * (记「要」会被本机那一份当场交付); 已经在换的不动
 */
private fun EpisodeRecord.newCopyChosen(now: Long, chosenAt: Long): EpisodeRecord =
    if (state == EpisodeState.REPLACE) this else copy(state = EpisodeState.REPLACE, request = EpisodeRequest(id = now, chosenAt = chosenAt))

/** [subjectId] 用的那一路这一次选定的时刻 (开「照版本取」的新请求时记它, 7.1b); 还没有为 0 */
internal fun SubscriptionsState.chosenAtOf(subjectId: Int): Long = selectionOf(subjectId).version.inUse?.pickedAtMillis ?: 0L

/**
 * 这一集记「要」: 已经是要、要 (换) 的不动; 跳过的撤掉, 开新请求照订阅的版本取 (7.1b: 取消以后再要从头来); 别的 (没记、交付过而本机没有了的) 照旧用当前请求
 * (在盯的查到的、断更照旧用)
 */
internal fun EpisodeRecord.wantedAgain(): EpisodeRecord = when (state) {
    EpisodeState.WANT, EpisodeState.REPLACE -> this
    EpisodeState.SKIP -> copy(state = EpisodeState.WANT, request = null)
    else -> copy(state = EpisodeState.WANT)
}

/** 7.1b 当前请求结束 (O6 取消、O4 关掉下载、O3 去勾): 还在盯的集的查到的与断更留着, 别的不再算 (见 [EpisodeRequest.ended]) */
internal fun EpisodeRecord.ended(): EpisodeRecord = withRequest(request?.ended())

/** O6 取消 [episodeIds] (订阅详情、下载管理): 记「跳过」; 当前请求结束 (问题、替你挑的进度、你挑的不再算, 再要时开新请求从头来) */
internal fun Subscription.cancelled(episodeIds: Set<Int>): Subscription =
    withEpisodes(episodeIds) { it.copy(state = EpisodeState.SKIP, request = null) }

/**
 * O10 第 [episodeId] 集换资源 (单集「更换资源…」挑了 [media], 你挑的): 照 [replacedWith] 改这一集. 只动这一集, 别的集与订阅的版本不变.
 * [chosenAt] 是此刻用的那一路这一次选定的时刻 (还没有版本为 0)
 */
internal fun Subscription.replaced(episodeId: Int, media: EpisodeMedia, hasFinishedCopy: Boolean, chosenAt: Long = 0): Subscription =
    withEpisodes(listOf(episodeId)) { it.replacedWith(media, hasFinishedCopy, chosenAt) }

/**
 * O10 这一集换成你挑的 [media] (在 [EpisodeMedia.atMillis] 挑的): 记「要」, 本机已经有下好的一份 ([hasFinishedCopy]) 时记「要 (换)」(R6.1a: 再下一份,
 * 本机已有的各份不动); 开新请求, 目标是这一条 (7.1b; 再挑同一条也是新请求, 编号是挑的那一刻). 原来那个请求结束, 它那一份照
 * 「留着的、不是这次要的」办 (没下完的停下删掉、下好的留着), 不当成应用取的再判.
 */
internal fun EpisodeRecord.replacedWith(media: EpisodeMedia, hasFinishedCopy: Boolean, chosenAt: Long = 0): EpisodeRecord = copy(
    state = if (hasFinishedCopy) EpisodeState.REPLACE else EpisodeState.WANT,
    request = EpisodeRequest(id = media.atMillis, chosenAt = chosenAt, pick = media),
)

/**
 * O10a 第 [episodeId] 集「自动选择」(单集版本列表最前面那一项, 本机还没有一份时才有): 照 [withAutoPick] 改这一集.
 */
internal fun Subscription.autoPicked(episodeId: Int, now: Long, chosenAt: Long = 0): Subscription =
    withEpisodes(listOf(episodeId)) { it.withAutoPick(now, chosenAt) }

/**
 * O10a 这一集在 [now] 改成自动选择: 记「要」(要 (换) 的照旧), 开新请求照订阅的版本与偏好取 (J2.4, 7.1b; [chosenAt] 是此刻用的那一路这一次选定的时刻):
 * 之前你挑的不再用 (它那一份照「留着的、不是这次要的」办)
 */
internal fun EpisodeRecord.withAutoPick(now: Long, chosenAt: Long = 0): EpisodeRecord = copy(
    state = if (state == EpisodeState.REPLACE) state else EpisodeState.WANT,
    request = EpisodeRequest(id = now, chosenAt = chosenAt),
)

/**
 * O10b 换文件时这几集 [episodeIds] 被认上了这条资源下好的一份 (认上就算有了): 记交付 (R6.3), 当前请求结束 (另有在下的别的资源由下载那边撤回)
 */
internal fun Subscription.assignedHere(episodeIds: Set<Int>): Subscription =
    if (episodeIds.isEmpty()) this else withEpisodes(episodeIds) { it.copy(state = EpisodeState.DELIVERED, request = null) }

/**
 * O12 删除 [episodeIds]: 本机有下好的一份的 ([finished]) 记交付 (本来就是的不变, 之后写「已删除」、不自动再下); 别的会下的 (要、要 (换)、下载开着的) 记「跳过」.
 * 下载关着、订阅没要过的 (本机那一份是你自己缓存的、没下完) 记录不动.
 */
internal fun Subscription.deleted(episodeIds: Set<Int>, finished: Set<Int>): Subscription {
    val skipped = episodeIds.filterTo(HashSet()) { id ->
        val state = episode(id).state
        id !in finished && state != EpisodeState.DELIVERED && (download.on || state == EpisodeState.WANT || state == EpisodeState.REPLACE)
    }
    return cancelled(skipped)
        .withEpisodes((episodeIds intersect finished).filter { episode(it).state != EpisodeState.DELIVERED }) { it.copy(state = EpisodeState.DELIVERED, request = null) }
}

// ---------------------------------------------------------------- O7 换版本、O11 看过

/**
 * [current] 改成你选的 [choice] 之后的版本 ([now] = 此刻): 指定时记下指定的那一路, 不备自动的 ([SubscribedVersion.auto]、`miss` 清掉);
 * 从指定改回自动时两样都清掉, 由协调器照偏好重新挑 (J1.1, R9 要一次). 已经是自动的选自动不动. 照现在的再写一遍返回 [current] 本身.
 */
fun versionAfter(current: SubscribedVersion, choice: VersionChoice, now: Long): SubscribedVersion {
    val next = when (choice) {
        VersionChoice.Auto -> if (current.mode == VersionMode.AUTO) current else current.copy(mode = VersionMode.AUTO, pinned = null, auto = null, miss = null)
        is VersionChoice.Pinned -> {
            val same = current.mode == VersionMode.PINNED && current.pinned?.let {
                it.lineage == choice.lineage && it.label == choice.label && it.lagMillis == choice.lagMillis
            } == true
            if (same) current else current.copy(
                mode = VersionMode.PINNED,
                pinned = PickedVersion(choice.lineage, choice.label, choice.lagMillis, now, chosenAtMillis = now).keptSince(current.inUse).withSamplesOf(current.inUse),
                auto = null,
                miss = null,
            )
        }
    }
    return if (next == current) current else next.copy(updatedAtMillis = now)
}

/**
 * O7 [subjectId] 换版本 (版本列表里选一个 / 改回自动; 通知里「更改版本」也是整部换): R3、R4 改 (用的那一路换了时记下这一次选定的时刻,
 * [PickedVersion.pickedAtMillis]). 你挑的那条判过下不成的集, 当场开新请求照新的一路 (要换掉的带过来, 7.1b); 照版本取的请求每一轮照它那一份在不在动由
 * 规则重开 (见 [requestNow]), 换回原来那一路也开新请求. 改回自动的记 R9 (J1.1 照此刻那一套重挑); 已经是自动的再选「自动」也记 R9: 照此刻那一套
 * 在存着的版本里重挑一次 (同 J1.2). 改版本也算看过 (O11).
 */
internal fun SubscriptionsState.versionChosen(subjectId: Int, choice: VersionChoice, origin: SubscriptionOrigin, now: Long): SubscriptionsState {
    val before = selectionOf(subjectId).version
    val after = versionAfter(before, choice, now)
    // 已经是自动的再选「自动」(挑定了的、上次没挑到的都算): 照此刻那一套重挑 (J1.2)
    val repick = choice is VersionChoice.Auto && before.mode == VersionMode.AUTO
    val chosenAt = after.inUse?.pickedAtMillis ?: 0L
    return withSelection(subjectId) {
        val request = when {
            repick -> SelectionRequest(origin, now)
            after.mode == VersionMode.AUTO && after.auto == null -> it.request ?: SelectionRequest(origin, now)
            else -> it.request
        }
        it.copy(version = after, request = request)
    }.withSubject(subjectId) { subscription ->
        if (after == before && !repick) return@withSubject subscription.seen()
        subscription.seen().copy(episodes = subscription.episodes.failedPicksReopened(chosenAt, now))
    }
}

/**
 * O7 换了版本: 你挑的那条判过下不成的集, 换的那一刻 ([now]) 开新请求照新的一路 ([chosenAt] 是新的一路这一次选定的时刻, 7.1b).
 * 别的集不动
 */
internal fun Map<Int, EpisodeRecord>.failedPicksReopened(chosenAt: Long, now: Long): Map<Int, EpisodeRecord> = mapValues { (_, record) ->
    val request = record.request
    val failed = request?.pick != null && request.trouble?.let { it.kind == TroubleKind.FAILED && it.mediaId == request.pick.mediaId } == true
    if (!failed) record else record.withRequest(EpisodeRequest(id = now, chosenAt = chosenAt))
}

/** O11 在「已查到版本」里看过 (「看过」「全部看过」、在逐部查看里保存、在订阅详情里改了版本或下载): R7 去掉 */
internal fun Subscription.seen(): Subscription = if (news == null) this else copy(news = null)

// ---------------------------------------------------------------- 引擎写的: E3、E4、E14、E15

/**
 * E3 / J1.2 / J1.3 [subjectId] 自动挑定了 [version]: R4 写上; 原来没有用的那一路的 (第一次有了版本、查完没有之后又查到) R7 记没看过 (E3).
 * 只在版本还是自动时写.
 */
internal fun SubscriptionsState.versionPicked(subjectId: Int, version: PickedVersion, now: Long): SubscriptionsState {
    val before = selectionOf(subjectId).version
    if (before.mode != VersionMode.AUTO) return this
    val first = before.inUse == null
    val picked = version.keptSince(before.inUse)
    return withSelection(subjectId) { it.copy(version = before.copy(auto = picked, miss = null, updatedAtMillis = now)) }
        .let { if (first) it.withSubject(subjectId) { sub -> sub.copy(news = VersionNews(now)) } else it }
}

/**
 * 重挑 (J1.2 / J1.3 / J3.2) 挑回此刻用的同一路 ([before]) 时, 这一路成了用的那一路的时刻照原来的 ([PickedVersion.pickedAtMillis]): 断更 (J4)
 * 照旧判重挑以前播出的集, 不当成刚换上的一路去替你挑 (J2.4). 挑定的时刻 ([PickedVersion.chosenAtMillis]) 照这一次.
 */
internal fun PickedVersion.keptSince(before: PickedVersion?): PickedVersion =
    if (before != null && before.key == key && before.pickedAtMillis in 1..<pickedAtMillis) copy(pickedAtMillis = before.pickedAtMillis) else this

/**
 * E4 / J1.5 [subjectId] 查完了也没有满足偏好的 ([miss]): 只在自动时写; [dropAuto] = 重挑时存着的里没有满足的, 用着的自动版本作废 (J1.5,
 * 进「暂时没有版本」, 也就不再在「已查到版本」里). 一直没有时 [VersionMiss.sinceMillis] 照上一次的留着.
 */
internal fun SubscriptionsState.versionMissed(subjectId: Int, miss: VersionMiss, dropAuto: Boolean, now: Long): SubscriptionsState {
    val before = selectionOf(subjectId).version
    if (before.mode != VersionMode.AUTO || before.auto != null && !dropAuto) return this
    val previous = before.miss?.takeIf { before.auto == null }
    val since = previous?.sinceMillis ?: miss.sinceMillis
    // 告诉的时刻: 第一次不再在等的那一刻, 之后补查照旧
    val toldAt = if (miss.waiting) 0 else previous?.toldAtMillis?.takeIf { it > 0 } ?: now
    return withSelection(subjectId) {
        it.copy(version = before.copy(auto = null, miss = miss.copy(sinceMillis = since, toldAtMillis = toldAt), updatedAtMillis = now))
    }
        .let { if (dropAuto) it.withSubject(subjectId) { sub -> sub.seen() } else it }
}

/** R9 [subjectId] 那一次选版本 ([requestedAtMillis] 要的) 办完了: 清掉 (之后又要的一次不动) */
internal fun SubscriptionsState.requestHandled(subjectId: Int, requestedAtMillis: Long): SubscriptionsState =
    withSelection(subjectId) { if (it.request?.requestedAtMillis == requestedAtMillis) it.copy(request = null) else it }

/**
 * E14 打开下载时读不出来的分集表读到了: 那一刻已播出、当时用户档没看过的 [aired] 记「要」(已有记录状态的、你在选集弹窗里勾过去过的不动), R5a 清掉
 */
internal fun Subscription.airedRead(aired: Set<Int>): Subscription {
    if (!download.airedUnread) return this
    val touched = download.airedTouched
    return copy(download = download.copy(airedUnread = false, airedBy = null, airedTouched = emptySet()))
        .withEpisodes(aired.filter { episode(it).state == null && it !in touched }) { it.copy(state = EpisodeState.WANT) }
}

/**
 * E15 换电视: 从旧电视搬过来的订阅, 旧电视导出那一刻还在的、这一次订阅自己下好的那几集 ([ownFinished]) 里交付的记「要」(在新电视上照 J2 重下),
 * 要 (换) 的记「要」(新电视上没有旧电视那一份); 别的交付的照旧是交付, 其余每集记录照搬
 */
internal fun Subscription.migrated(ownFinished: Set<Int>): Subscription =
    withEpisodes(episodes.filter { (id, record) -> record.state == EpisodeState.DELIVERED && id in ownFinished || record.state == EpisodeState.REPLACE }.keys) {
        it.copy(state = EpisodeState.WANT)
    }

