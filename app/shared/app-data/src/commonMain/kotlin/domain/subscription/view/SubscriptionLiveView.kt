/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.view

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.SubscriptionBorrowedLineages
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.SubscriptionsState
import me.him188.ani.app.domain.subscription.airedChoicesOf
import me.him188.ani.app.domain.subscription.coordinator.SubscriptionCoordinator
import me.him188.ani.app.domain.subscription.facts.SubscriptionFacts
import me.him188.ani.app.domain.subscription.rules.airedAfterOn
import me.him188.ani.app.domain.subscription.schedule.LocalRoute
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.app.domain.subscription.schedule.VersionListView
import me.him188.ani.app.domain.subscription.schedule.VersionListing
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import me.him188.ani.app.domain.subscription.schedule.VersionRow
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media

/**
 * 弹窗里还没保存的那一份 (确认弹窗、下载弹窗里改的, 「保存时才生效」): 正在用的那一路 [inUse] 照它标, 改了版本偏好时 [preferences] 给了就让选源服务照它
 * 对同一份结果重分 (不联网). 没有弹窗里改的时不传, 照订阅记录.
 */
data class VersionDraft(val inUse: VersionInUse?, val preferences: SelectionPreferences? = null)

/** 版本列表的一份: 这一次列的情况 [listing] (各源在查、查完、查不成、冷却, 「N 分钟前查的」) 与分好组、带结论的行 [choices] */
data class VersionList(val listing: VersionListView, val choices: VersionChoices)

/**
 * 订阅在做什么的读模型: 界面与控制台读它, 不直接碰协调器、查询中心、选源服务、[VersionListing]、事实. 只读, 不写记录;
 * 订了什么 (版本、计划、设置) 读 [SubscriptionReads], 改走命令.
 *
 * - [status]: 每部每集到哪一步 (协调器算的);
 * - [picking]: 选版本进度, 以「部」为单位 ([pickingViewOf]), 只从协调器的进度来, 别处交给查询中心的查询不算进来;
 * - [versions]: 版本列表 (查询中心的结果经选源服务分的版本) 联上订阅记录, 每行带结论 ([versionChoicesOf]);
 * - [downloadChoices]: 打开下载时选集弹窗里的各集 (O3).
 */
class SubscriptionLiveView internal constructor(
    private val coordinator: SubscriptionCoordinator,
    private val listing: VersionListing,
    private val reads: SubscriptionReads,
    private val facts: SubscriptionFacts,
    private val borrowed: SubscriptionBorrowedLineages,
) {
    /** 每部每集到哪一步、整机为什么停着 */
    val status: StateFlow<SubscriptionStatus> get() = coordinator.status

    /**
     * 各部本机那一路 (J1, 见 [LocalRoute]: 本机已有的剧集来自的那一路, 照本机的各份现算, 不存进订阅记录), 当场读 `.value`;
     * 本机没有这部的剧集时不在里面. 界面照「用的那一路的键 == 本机那一路的键」标「已下载」
     */
    val localRoutes: StateFlow<Map<Int, LocalRoute>> get() = listing.localRoutes

    /** 选版本进度 (见 [PickingView]) */
    val picking: Flow<PickingView> get() = coordinator.selection.map(::pickingViewOf).distinctUntilChanged()

    /**
     * [subjectId] 的版本列表 ([episodeId] = 那一集的, null = 整部的: 最近播出那集), 跟着这一次列的结果与订阅记录变. 正在用的那一路照订阅记录,
     * 给了 [draft] 时照它; 整部的列表里正在用的那一路这次没列到时照记录补一行, 单集的不补.
     * 上次使用照取消前记的. 不联网; 要不要重列见 [refreshVersions]. 列着的先发手上的行, 重分的分好了再发 (见 [VersionListing.versions]).
     */
    fun versions(subjectId: Int, episodeId: Int? = null, draft: VersionDraft? = null): Flow<VersionList> {
        val recorded = reads.stateFlow.map { state -> RecordedVersions.of(state, subjectId) }.distinctUntilChanged()
        return combine(listing.versions(subjectId, episodeId, draft?.preferences), recorded) { view, record -> versionListOf(view, record, draft, episodeId) }
    }

    /**
     * 同 [versions], 当场答 (不列、不等、不读文件): 这一部这一集这个进程里列过、订阅记录已经读进来时照手上的给 (行是上次分的, 偏好变了要重分的也先给它);
     * 不然为 null. 界面打开列表的第一帧用它, 之后照 [versions] 的
     */
    fun versionsNow(subjectId: Int, episodeId: Int? = null, draft: VersionDraft? = null): VersionList? {
        val view = listing.viewNow(subjectId, episodeId) ?: return null
        val state = reads.stateNow() ?: return null
        return versionListOf(view, RecordedVersions.of(state, subjectId), draft, episodeId)
    }

    private fun versionListOf(view: VersionListView, record: RecordedVersions, draft: VersionDraft?, episodeId: Int?): VersionList {
        val inUse = if (draft != null) draft.inUse else record.inUse
        return VersionList(view, versionChoicesOf(view.rows, inUse, record.formerKey, addMissing = episodeId == null, local = view.local))
    }

    /** 订阅记录里这一部正在用的那一路 [inUse] 与上次订阅用的那一路的键 [formerKey] */
    private data class RecordedVersions(val inUse: VersionInUse?, val formerKey: String?) {
        companion object {
            fun of(state: SubscriptionsState, subjectId: Int): RecordedVersions = RecordedVersions(
                inUse = state.subjects[subjectId]?.version?.let { version -> version.inUse?.let { VersionInUse(it, version.mode) } },
                formerKey = state.device.ended[subjectId]?.version?.key,
            )
        }
    }

    /**
     * [subjectId] 换成 [preferences] 这一套时自动会挑的那一路 (J1.2: 逐部查看里切下载 / 不下载时「版本」一行照它写; 弹窗读好一部时就在后台算).
     * 照列版本存着的结果重分, 不联网 (还没列过就在后台列); 还在算、算好了、这一集没有能挑的分开发 (见 [VersionListing.preview]).
     */
    fun versionPreview(subjectId: Int, preferences: SelectionPreferences): Flow<VersionPreviewState> = listing.preview(subjectId, preferences)

    /** 同 [versionPreview], 当场答 (不算、不等): 这一部此刻那一集、这一套上一次挑好的; 没挑过为 null. 界面打开时第一帧用它, 之后照 [versionPreview] 的 */
    fun versionPreviewNow(subjectId: Int, preferences: SelectionPreferences): VersionPreviewState? =
        listing.previewNow(subjectId, preferences)?.let { VersionPreviewState.Ready(it) }

    /** J1.4 指定前核对整部列表的判断。未列过或找不到这个版本时为 null。 */
    fun pinnable(subjectId: Int, versionKey: String): Boolean? = listing.pinnable(subjectId, versionKey)

    /** 打开版本列表时调: 存着的过期了或没列过就在后台列; [force] (版本列表里按刷新, 用户按的) 照样重列. 不等列完, 不写记录 */
    fun refreshVersions(subjectId: Int, episodeId: Int? = null, force: Boolean = false) {
        listing.refresh(subjectId, episodeId, force)
    }

    /** 网盘版本 [lineage] 那个文件夹里这一部的集 (现场列); 不是网盘版本、打不开、本地没分集为 null */
    suspend fun episodesInVersion(subjectId: Int, lineage: PlaybackLineage): List<EpisodeSort>? = listing.episodesInVersion(subjectId, lineage)

    /**
     * J0 / O10 单集「更换资源…」保存前再核对一次 (见 [VersionListing.coversEpisode]): 选的 [media] 不覆盖第 [episodeId] 集为 false (不记, 提示重开列表);
     * 读不出这一集、选源器没准备好为 null (照常记)
     */
    suspend fun coversEpisode(subjectId: Int, episodeId: Int, media: Media): Boolean? = listing.coversEpisode(subjectId, episodeId, media)

    /** 单集「更换资源…」列表里始终有本机那一份: 这一集本机的每一份各成一行 (见 [VersionListing.localCopyVersions]); 读不出为空 */
    suspend fun localCopyVersions(subjectId: Int, episodeId: Int): List<VersionRow> = listing.localCopyVersions(subjectId, episodeId)

    /** 同 [localCopyVersions], 先当场照「不满足偏好」发本机各份, 照偏好分好了再发 (见 [VersionListing.localCopyVersionsFlow]) */
    fun localCopyVersionsFlow(subjectId: Int, episodeId: Int): Flow<List<VersionRow>> = listing.localCopyVersionsFlow(subjectId, episodeId)

    /**
     * J5.2「播放第 N 集」: [subjectId] 第 [episodeId] 集下一次开播从 [other] 那一路播 (只这一次, 订阅的版本不变); 调完再进这一集的播放页
     */
    fun playOnceFrom(subjectId: Int, episodeId: Int, other: OtherVersion) = borrowed.playOnce(subjectId, episodeId, other.lineage)

    /**
     * 选集弹窗里 [subjectId] 的已播出各集 (O3), 照集的先后: 已经记了要的、本机已有的勾着, 跳过的、交付过而本机没有了的不勾; 别的下载开着时照此刻会不会下
     * (打开以后播出的勾着, 看没看过都一样; 打开以前播出、没记要的不勾), 下载关着时 (打开下载的预览) 勾着当前用户档没看过的 (「下载已看剧集」勾上时看过的也勾).
     * 本地还没有分集为 null.
     */
    suspend fun downloadChoices(subjectId: Int): List<EpisodeChoice>? {
        val aired = facts.aired(subjectId) ?: return null
        val sub = reads.subscriptions()[subjectId]?.subscription
        val choices = airedChoicesOf(aired, sub, reads.settings().downloadWatched)
        val watched = aired.aired.toMap()
        return choices.aired.map { id ->
            val state = sub?.episode(id)?.state
            EpisodeChoice(
                episodeId = id,
                ticked = id in choices.ticked,
                local = id in choices.local,
                skipped = state == EpisodeState.SKIP,
                watched = watched[id] == true,
                deleted = state == EpisodeState.DELIVERED && id !in choices.local,
                afterOn = sub?.download?.airedAfterOn(aired.airedAt[id]) == true,
                replacing = state == EpisodeState.REPLACE,
            )
        }
    }
}

/**
 * 选集弹窗里的一集 (O3): [ticked] 一打开勾着; [local] 本机已有 (勾着、压淡, 改不了); [skipped] 跳过的 (写「不下载」);
 * [watched] 当前用户档看过 (看过而不勾的写「看过」); [deleted] 交付过而本机已经没有了 (一打开不勾, 写「已删除」, 看过的也写它; 勾上的记「要」, 重下, O3);
 * [afterOn] 下载开着而这一集在打开以后播出 (J2.5 照下: 看过的也勾着、能去掉勾, 去掉勾记「跳过」);
 * [replacing] 本机已有下好的一份而要了再下一份 (要 (换)), 新的还没下好.
 */
data class EpisodeChoice(
    val episodeId: Int,
    val ticked: Boolean,
    val local: Boolean,
    val skipped: Boolean,
    val watched: Boolean,
    val deleted: Boolean,
    val afterOn: Boolean = false,
    val replacing: Boolean = false,
)
