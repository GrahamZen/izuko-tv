/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.preference.TvPlayNextAction
import me.him188.ani.app.domain.subscription.schedule.SelectionProgress

/**
 * 订阅记录的读法 (界面与控制台读的那一半里记录的部分; 写见 [SubscriptionCommands]). 订阅着的作品整机一份 (确认了的与待确认的, 所有用户档看到的一样,
 * 见 [SubscriptionsState]), 每一部带上整机那一份版本 ([SubscribedSubject]). 按用户档的 (新剧集通知、收藏通知) 照当前用户档读; 看到哪也照当前用户档读 (协调器那边).
 *
 * @param clock 此刻 (新作通知列多久)
 * @param selection 协调器的选版本进度 (导入的这一批有没有首轮结论要看它, 见 [importsUnsettledOf])
 */
class SubscriptionReads internal constructor(
    private val store: SubscriptionRecordStore,
    private val clock: () -> Long,
    private val selection: Flow<SelectionProgress> = flowOf(SelectionProgress()),
) {
    /** N1 导入 (批量订阅) 的这一批里还没有首轮结论的作品 (见 [importsUnsettledOf]): 不是空的时候「已查到版本」的通知先不更新时刻 */
    val importsUnsettledFlow: Flow<Set<Int>>
        get() = combine(stateFlow, selection) { state, progress -> importsUnsettledOf(state, progress) }.distinctUntilChanged()

    /** [importsUnsettledFlow] 此刻的一份 */
    suspend fun importsUnsettled(): Set<Int> = importsUnsettledFlow.first()

    /**
     * R11 当前用户档本机记的看过 (作品 → 集; Bangumi 上没收藏的作品, 见 [SubscriptionWatchedHere]). 订阅里看「看过」的地方 (卡片、订阅详情、新剧集通知)
     * 读收藏里的进度并上它 ([withWatchedHere])
     */
    val watchedHereFlow: Flow<Map<Int, Set<Int>>>
        get() = stateFlow.map { it.profile.watchedHere }.distinctUntilChanged()

    /** 两层 ([SubscriptionsState]), 任一份变了就发 */
    internal val stateFlow: Flow<SubscriptionsState> get() = store.flow.distinctUntilChanged()

    /** 订阅着的作品 (确认了的与待确认的), 订阅、版本、下载计划、要告诉用户的事一变就发 */
    val subscriptionsFlow: Flow<Map<Int, SubscribedSubject>>
        get() = stateFlow.map { it.subjects }.distinctUntilChanged()

    /** [subscriptionsFlow] 此刻的值 */
    suspend fun subscriptions(): Map<Int, SubscribedSubject> = store.state().subjects

    /** [subjectId] 订没订阅 (待确认的也算), 跟着变. 收藏菜单里「订阅」打不打勾读它 */
    fun subscribedFlow(subjectId: Int): Flow<Boolean> = stateFlow.map { subjectId in it.subjects }.distinctUntilChanged()

    /** [subjectId] 此刻订没订阅 */
    suspend fun isSubscribed(subjectId: Int): Boolean = subjectId in store.state().subjects

    /** [subjectId] 订没订阅, 当场答 (不读文件、不等): 还没读进来时为 null. 收藏菜单打开的那一帧用它 */
    fun subscribedNow(subjectId: Int): Boolean? = store.peek()?.let { subjectId in it.subjects }

    /** 两层 ([SubscriptionsState]) 此刻的, 当场答 (不读文件、不等): 还没读进来时为 null. 界面打开的第一帧用它 */
    internal fun stateNow(): SubscriptionsState? = store.peek()

    /** 上一次订阅用的那一路; 没有为 null (再订时版本列表里标「上次使用」) */
    suspend fun formerVersionOf(subjectId: Int): PickedVersion? = store.state().device.ended[subjectId]?.version

    /**
     * R7 还在「已查到版本」里、没看过的作品 (作品 → 有了版本的时刻, E3): N1 列它们; 看过 (O11) 时拿掉. 所有用户档看到的一样.
     */
    val newsFlow: Flow<Map<Int, Long>>
        get() = subscriptionsFlow.map { subjects -> subjects.mapNotNull { (id, sub) -> sub.news?.let { id to it.atMillis } }.toMap() }
            .distinctUntilChanged()

    /** [newsFlow] 此刻的值 */
    suspend fun news(): Map<Int, Long> = newsFlow.first()

    /**
     * 告诉过没有版本的作品 (查完了也没有满足版本偏好的, 或首播过了还没有能查的集; 作品 → 告诉的时刻 [VersionMiss.toldAtMillis]): N2「暂时没有版本」
     * 那一条弹横幅照它; 首播后两天内还在等的 ([VersionMiss.waiting]) 不在这里 (界面照版本此刻的样子另列). 有了用的那一路时拿掉.
     */
    val missingFlow: Flow<Map<Int, Long>>
        get() = subscriptionsFlow.map { subjects ->
            subjects.mapNotNull { (id, sub) ->
                val version = sub.version
                version.miss?.toldAtMillis?.takeIf { version.inUse == null && it > 0 }?.let { id to it }
            }.toMap()
        }.distinctUntilChanged()

    /**
     * 当前用户档留着的新剧集通知 (作品 → [NewEpisodeMark], 产品设计「新剧集通知」: 照这个档的进度发、照这个档的进度清): 只列订阅着、
     * 而且是这一次订阅时记下的 ([SubscriptionProfileState.newEpisodesOf]).
     */
    val newEpisodeMarksFlow: Flow<Map<Int, NewEpisodeMark>>
        get() = stateFlow.map { it.profile.newEpisodesOf(it.subjects) }.distinctUntilChanged()

    // ---- 收藏联动

    /** 两张清单 (整机一份), 改的时候跟着变 */
    val bindingsFlow: Flow<SubscriptionBindings>
        get() = stateFlow.map { it.device.bindings }.distinctUntilChanged()

    /**
     * 当前用户档的收藏通知 (作品 → [CollectionAsk], 两侧: 要订阅的、要取消订阅的): 照此刻的订阅已经不用问的不列 (订阅那一侧订上了的,
     * 取消那一侧不再是记下时那一次订阅的).
     */
    val collectionAsksFlow: Flow<Map<Int, CollectionAsk>>
        get() = stateFlow.map { state -> state.profile.asks.filter { (id, ask) -> ask.stillAsked(state.subjects[id]) } }.distinctUntilChanged()

    // ---- 新作通知

    /** 开着的新作通知 (一个系列一份, 按开的先后; 见 [NewWorksWatch]) */
    val newWorksFlow: Flow<List<NewWorksWatch>>
        get() = stateFlow.map { it.device.newWorks }.distinctUntilChanged()

    /**
     * 你关掉的系列的新作通知 ([NewWorksOff], 新作通知三态里的「你关的」; 认系列照 [NewWorksOff.seriesId] 与 [NewWorksOff.known], 同 [newWorksFlow]).
     * 一部所在的系列既不在 [newWorksFlow] 也不在这里是「没定过」
     */
    val newWorksOffFlow: Flow<List<NewWorksOff>>
        get() = stateFlow.map { it.device.newWorksOff }.distinctUntilChanged()

    /**
     * 通知里还要列的新作 (整机一份): 每份开着的新作通知与它要列的几部 ([NewWorksWatch.toTell]: 发现以后不到 [NewWork.NOTICE_KEPT_FOR]、
     * 此刻没订阅着的), 一部都不剩的系列不列. 记录没变时也每 [NEW_WORKS_RECHECK] 照此刻对一遍 (过了时候的拿掉).
     */
    val newWorksToTellFlow: Flow<List<Pair<NewWorksWatch, List<NewWork>>>>
        get() = stateFlow.combine(recheckTicks()) { state, _ -> state }
            .map { state ->
                val now = clock()
                state.device.newWorks.mapNotNull { watch -> watch.toTell(now) { it in state.subjects }.takeIf { it.isNotEmpty() }?.let { watch to it } }
            }
            .distinctUntilChanged()

    // ---- 设置

    /** 订阅的设置 ([SubscriptionSettings]) */
    val settingsFlow: Flow<SubscriptionSettings>
        get() = stateFlow.map { it.device.settings }.distinctUntilChanged()

    /** [settingsFlow] 此刻的值 */
    suspend fun settings(): SubscriptionSettings = store.state().device.settings

    /** 订阅的默认设置 ([SubscriptionSettings.defaults]) */
    val defaultsFlow: Flow<SubscribeDefaults>
        get() = settingsFlow.map { it.defaults }.distinctUntilChanged()

    /** 「操作前确认」: 各类操作要不要先弹确认 (见 [SubscriptionSettings.confirms]) */
    val confirmsFlow: Flow<SubscribeConfirms>
        get() = settingsFlow.map { it.confirms }.distinctUntilChanged()

    /** 「主屏操作」([SubscriptionSettings.playNextAction]): 系统主屏上添加、移除一张卡时读它 (「订阅」关着时由调用方照收藏办) */
    val playNextActionFlow: Flow<TvPlayNextAction>
        get() = settingsFlow.map { it.playNextAction }.distinctUntilChanged()

    /** [playNextActionFlow] 此刻的值 */
    suspend fun playNextAction(): TvPlayNextAction = settings().playNextAction

    /** 订阅弹窗里各档的详细说明显不显示 ([SubscriptionSettings.optionHelp]) */
    val optionHelpFlow: Flow<Boolean>
        get() = settingsFlow.map { it.optionHelp }.distinctUntilChanged()

    /** 走过订阅的引导没有 */
    val onboardedFlow: Flow<Boolean>
        get() = settingsFlow.map { it.onboarded }.distinctUntilChanged()

    /** 看过「要用订阅吗」那一页没有 ([SubscriptionSettings.introduced]) */
    val introducedFlow: Flow<Boolean>
        get() = settingsFlow.map { it.introduced }.distinctUntilChanged()

    /** 当场发一次, 之后每 [NEW_WORKS_RECHECK] 发一次 */
    private fun recheckTicks(): Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(NEW_WORKS_RECHECK)
        }
    }

    private companion object {
        /** 新作通知的记录没变时隔多久照此刻对一遍过没过时候 */
        val NEW_WORKS_RECHECK: Duration = 1.hours
    }
}
