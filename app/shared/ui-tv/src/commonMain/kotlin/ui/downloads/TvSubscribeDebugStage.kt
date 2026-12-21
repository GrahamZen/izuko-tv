/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.schedule.EpisodeProblem
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.app.domain.subscription.schedule.SelectionProgress
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.app.domain.subscription.view.PickingView
import me.him188.ani.app.domain.subscription.view.pickingViewOf

/**
 * 调试用的假状态: 叠在订阅界面读到的调度状态、订阅与「自动下载已暂停」的原因上, 只有控制台的调试接口 (`api/debug/subscribe/stage`) 写它.
 * 摆的是要真等才出得来的状态 —— 一集出了问题 (下载失败的各种原因、断更)、查完了也没有符合版本偏好的版本、数据源限流,
 * 盘没接上、空间不够 —— 给走查与截图用.
 *
 * 只改界面看到的: 调度自己的状态、判断、订阅记录与下载都不动; 什么都没叠时界面读到的就是原样. 进程重启后清空.
 */
internal object TvSubscribeDebugStage {
    /**
     * 一集的假状态: [stage] 换掉这一集到哪一步 (摆出了问题时 [why] 是下载失败的原因, 不给是断更; 不给照领域层的), [lookHold] 换掉「数据源这会儿不让查」,
     * [wanted] 换掉这一集算不算要下 (要下的集才进下载管理的下载中: 已播的集没要下、领域层不真的下时, 摆在已播的集上要它);
     * 为 null 的那一项照领域层的
     */
    data class Episode(
        val stage: EpisodeStage? = null,
        val why: FailWhy? = null,
        val lookHold: LookHold? = null,
        val wanted: Boolean? = null,
    )

    /** 条目 id → (分集 id → 假状态) */
    val episodes = MutableStateFlow<Map<Int, Map<Int, Episode>>>(emptyMap())

    /** 算查完了也没有符合版本偏好的版本的条目 → 找到过的 (分辨率或版本名) */
    val miss = MutableStateFlow<Map<Int, VersionMiss>>(emptyMap())

    /** 假的暂停原因; null = 照这台电视的实况算 */
    val pause = MutableStateFlow<DevicePause?>(null)

    /** 假的选版本进度 (协调器那样的: 正在查的、排着的、停着的原因); null = 照实况的 */
    val selection = MutableStateFlow<SelectionProgress?>(null)

    /** 界面读到的选版本进度 ([live] 是读模型的): 摆了假的就照假的进度换成读模型的样子 ([pickingViewOf]) */
    fun pickingOf(live: Flow<PickingView>): Flow<PickingView> = combine(live, selection) { real, fake -> fake?.let(::pickingViewOf) ?: real }

    /** 把假状态叠到调度状态上的那一步, [TvSubscribeModel.status] 读调度状态时过一遍 */
    val statusLayer: Flow<(SubscriptionStatus) -> SubscriptionStatus> =
        episodes.map { episodes -> { status: SubscriptionStatus -> overlay(status, episodes) } }

    /** 把假状态叠到订阅上的那一步, [TvSubscribeModel.subscriptions] 读订阅时过一遍 */
    val subscriptionLayer: Flow<(Map<Int, SubscribedSubject>) -> Map<Int, SubscribedSubject>> =
        miss.map { miss -> { subscriptions: Map<Int, SubscribedSubject> -> overlaySubscriptions(subscriptions, miss) } }

    /** 此刻叠好的调度状态 (不在流里、当场读的, 如通知右栏的正文) */
    fun shown(status: SubscriptionStatus?): SubscriptionStatus? = status?.let { overlay(it, episodes.value) }

    fun clear() {
        episodes.value = emptyMap()
        miss.value = emptyMap()
        pause.value = null
        selection.value = null
    }

    /**
     * [status] 里 [episodes] 点到的那几部换成假的: 每集的阶段 (摆出了问题的带上问题: 给了原因的是下不成, 没给的是断更)、数据源不让查、算不算要下照摆的换;
     * 摆了已下载以外的阶段的那一集算不能看 (watchableAtMillis 为 null: 新剧集通知照它), 领域层状态里没有的条目、分集不凭空造
     */
    fun overlay(status: SubscriptionStatus, episodes: Map<Int, Map<Int, Episode>>): SubscriptionStatus {
        if (episodes.isEmpty()) return status
        val subjects = status.subjects.mapValues { (subjectId, subject) ->
            val fakes = episodes[subjectId].orEmpty()
            if (fakes.isEmpty()) return@mapValues subject
            subject.copy(
                episodes = subject.episodes.map { episode ->
                    val fake = fakes[episode.episodeId] ?: return@map episode
                    val stage = fake.stage ?: episode.stage
                    episode.copy(
                        stage = stage,
                        problem = if (fake.stage == EpisodeStage.PROBLEM) {
                            EpisodeProblem(if (fake.why == null) TroubleKind.LATE else TroubleKind.FAILED, sinceMillis = 0, failWhy = fake.why)
                        } else if (fake.stage != null) {
                            null
                        } else {
                            episode.problem
                        },
                        lookHold = fake.lookHold ?: episode.lookHold,
                        wanted = fake.wanted ?: episode.wanted,
                        watchableAtMillis = if (fake.stage != null && fake.stage != EpisodeStage.DOWNLOADED) null else episode.watchableAtMillis,
                    )
                },
            )
        }
        return status.copy(subjects = subjects)
    }

    /** [subscriptions] 里 [miss] 点到的那几部换成查完了也定不下: 自动, 没有用的那一路 (自动选的也没有), 记着找到过的 */
    fun overlaySubscriptions(subscriptions: Map<Int, SubscribedSubject>, miss: Map<Int, VersionMiss>): Map<Int, SubscribedSubject> {
        if (miss.isEmpty()) return subscriptions
        return subscriptions.mapValues { (subjectId, subject) ->
            miss[subjectId]?.let {
                val version = subject.version.copy(mode = VersionMode.AUTO, auto = null, pinned = null, miss = it)
                subject.copy(selection = subject.selection.copy(version = version))
            } ?: subject
        }
    }
}
