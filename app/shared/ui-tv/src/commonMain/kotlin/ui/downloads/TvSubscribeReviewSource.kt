/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Immutable
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/*
 * 逐部查看弹窗 ([TvSubscribeReviewDialog]) 读写的数据只经 [TvSubscribeReviewSource]: 「已查到版本」里有哪几部 ([works]), 一部的名字、播到哪、
 * 「下载」一行要的与一打开的下载、此刻的版本 ([TvSubscribeReviewSource.detailsOf]), 存一部 ([TvSubscribeReviewSource.save]).
 * 弹窗与它的测试只认这个接口; 订阅那边的数据怎么存由实现 ([TvSubscribeModelReviewSource]) 接.
 */

/** 「已查到版本」里的一部 (有了用的那一路、还没看过, 产品设计 R7) */
@Immutable
internal data class TvSubscribeReviewWork(val subjectId: Int)

/**
 * 一部此刻的版本 (订阅的版本行, 整机一份): 哪一种 [mode]、自动挑的 [auto]、指定的 [pinned]、自动的定不下时 [miss]
 */
@Immutable
internal data class TvSubscribeReviewVersions(
    val mode: VersionMode,
    val auto: PickedVersion? = null,
    val pinned: PickedVersion? = null,
    val miss: VersionMiss? = null,
)

/** 订阅的版本行 [version] 在逐部查看弹窗里要的那几样 */
internal fun tvSubscribeReviewVersionsOf(version: SubscribedVersion): TvSubscribeReviewVersions =
    TvSubscribeReviewVersions(version.mode, version.auto, version.pinned, version.miss)


/**
 * 逐部查看弹窗里一部作品要写的: 名字 [title] 与它的几种叫法 [titles] (版本名里去掉番名用)、标题下那一行 [headline]、「下载」一行能挑什么 [options]、
 * 一打开的下载 [initialDownload] (这部现在的下载开关与已播出要下的几集)、整机「下载已看剧集」此刻开没开 [downloadWatched] (勾选弹窗一打开照它勾:
 * 没开时只勾没看过的)、此刻的版本 [versions]、本地的条目 [info] (作品列表里长按开的简介、选集里长按开的本集介绍读它; 读不出来为 null)、
 * 它此刻用的那一套版本偏好 [kind] (弹窗里选的下载换了一套时「版本」一行照那一套预览, 见 [tvSubscribeReviewPreviewKind]; 不知道为 null, 不预览),
 * 整机「当前版本断更时」选了「只通知」没有 [lateNotifyOnly] (版本的说明照它写).
 */
@Immutable
internal data class TvSubscribeReviewDetails(
    val title: String,
    val headline: TvSubscribeHeadline,
    val options: TvSubscribeOptions,
    val initialDownload: TvDownloadPick,
    val versions: TvSubscribeReviewVersions,
    val titles: List<String> = listOf(title),
    val info: SubjectCollectionInfo? = null,
    val downloadWatched: Boolean = false,
    val kind: VersionPreferenceKind? = null,
    val lateNotifyOnly: Boolean = false,
)

/** 逐部查看弹窗的数据 (见文件头) */
internal interface TvSubscribeReviewSource {
    /** 「已查到版本」里的各部, 照订上的先后; 还没读出来为 null. 存了的、别处看过的、取消了订阅的跟着去掉 */
    val works: Flow<List<TvSubscribeReviewWork>?>

    /**
     * 订阅着的各部此刻的版本, 弹窗里读好的照它原地换上. 单独观察: 存过的那部已经离开 [works], 而存成自动的要等引擎重挑完才写上新的那一路
     */
    val versions: Flow<Map<Int, TvSubscribeReviewVersions>> get() = emptyFlow()

    /** J1.7 有正片已下载的作品 → 本机下好了几集 ([LocalRoute.downloadedEpisodes])。单独观察，已保存而离开通知的作品在本次查看中仍会显示。 */
    val downloaded: Flow<Map<Int, Int>> get() = emptyFlow()

    /** [subjectId] 在弹窗里要写的 (读不出来的几样照能读出来的写, 不抛错) */
    suspend fun detailsOf(subjectId: Int): TvSubscribeReviewDetails

    /**
     * [subjectId] 换成 [kind] 那一套时自动会挑的 (照列版本存着的结果重分, 不联网; 要几秒): 算好了才发, 结果变了再发; 列完了也没有这一集的结果发 null
     */
    fun versionPreview(subjectId: Int, kind: VersionPreferenceKind): Flow<VersionPreviewState> = emptyFlow()

    /** [kind] 那一套偏好此刻的内容, 变了再发 (弹窗里改了偏好时作废照旧的那一套算好的预览, 见 [TvSubscribeReviewPreviewJobs.invalidate]) */
    fun preferences(kind: VersionPreferenceKind): Flow<Any> = emptyFlow()

    /**
     * 存 [subjectId] 这一部 (同时算看过, 离开「已查到版本」): 版本 [version] (null = 版本不动: 弹窗里没动「版本」一行)、下载 [download]
     * (null = 下载不动: 跟上一次存下的一样; 开着的只带改了的勾, 见 [TvSubscribeOptions.choiceOf]). 存不成抛错
     */
    suspend fun save(subjectId: Int, version: VersionChoice?, download: DownloadChoice?)

    /** 「取消订阅」要不要先确认 (设置「操作前确认 · 取消订阅」, 同订阅详情; 产品设计 §14); 读不出来照要确认 */
    fun confirmsUnsubscribe(): Boolean = true

    /** 不确认时直接取消 [subjectId] 的订阅 (没下完的停下, 下好的保留); 取消成了为 true */
    suspend fun unsubscribe(subjectId: Int): Boolean = false
}

/** 一部一打开的下载: 照这部现在的下载开关, 勾照一打开的 (领域层的选集表, 见 [TvSubscribeOptions.planned]); 什么都不动按保存不变 */
internal fun tvSubscribeReviewInitialDownload(subscription: SubscribedSubject): TvDownloadPick = TvDownloadPick(on = subscription.autoDownload)

/**
 * 照订阅的数据 ([TvSubscribeModel]) 接的逐部查看数据: 「已查到版本」读 [TvSubscribeModel.news] (有了版本的时刻早的在前, 一样的按作品 id),
 * 版本读订阅 ([TvSubscribeModel.snapshot]), 存一部经 [TvSubscribeModel.save] (同时算看过; 存过的再存一次照常改版本与下载).
 * 播到哪、本机有哪几集读不出来时 (没网、等太久) 照读得出来的那一份 ([unreadSubscribeOptions]).
 */
internal class TvSubscribeModelReviewSource(private val model: TvSubscribeModel) : TvSubscribeReviewSource {
    override val downloaded: Flow<Map<Int, Int>> = model.localRoutes.map { routes -> routes.mapValues { it.value.downloadedEpisodes } }.distinctUntilChanged()

    override val works: Flow<List<TvSubscribeReviewWork>?> = model.snapshot.map { snapshot ->
        snapshot ?: return@map null
        snapshot.news.entries
            .sortedWith(compareBy({ it.value }, { it.key }))
            .map { (subjectId, _) -> TvSubscribeReviewWork(subjectId) }
    }.distinctUntilChanged()

    override val versions: Flow<Map<Int, TvSubscribeReviewVersions>> = model.snapshot.filterNotNull()
        .map { snapshot -> snapshot.subscriptions.mapValues { (_, subscription) -> tvSubscribeReviewVersionsOf(subscription.version) } }
        .distinctUntilChanged()

    override suspend fun detailsOf(subjectId: Int): TvSubscribeReviewDetails {
        val facts = model.subscribeFacts(subjectId)
        val options = try {
            withTimeoutOrNull(OPTIONS_WAIT) { model.subscribeOptions(subjectId, facts) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Review: options of $subjectId unreadable" }
            null
        } ?: unreadSubscribeOptions(facts)
        val subscription = model.snapshot.value?.of(subjectId)?.subscription ?: tvSubscribeUnsubscribed(subjectId)
        val info = facts.info?.subjectInfo
        val title = facts.title.ifBlank { model.titleOf(subjectId) }
        return TvSubscribeReviewDetails(
            title = title,
            headline = tvSubscribeHeadlineOf(facts.airing, facts.airDate),
            options = options,
            initialDownload = tvSubscribeReviewInitialDownload(subscription),
            versions = tvSubscribeReviewVersionsOf(subscription.version),
            titles = listOfNotNull(title, info?.nameCn, info?.name).filter { it.isNotBlank() }.distinct(),
            info = facts.info,
            downloadWatched = model.config.value?.downloadWatched == true,
            kind = model.prefsTabOf(subjectId).kind,
            lateNotifyOnly = model.config.value?.lateAction == LateAction.NOTIFY,
        )
    }

    override fun versionPreview(subjectId: Int, kind: VersionPreferenceKind): Flow<VersionPreviewState> = model.versionPreview(subjectId, kind)

    override suspend fun save(subjectId: Int, version: VersionChoice?, download: DownloadChoice?) {
        // 记录没写进算没存上, 弹窗留在这一部
        check(model.save(subjectId, version, download)) { "Review of $subjectId was not written" }
    }

    override fun preferences(kind: VersionPreferenceKind): Flow<Any> = model.selectionPreferencesFlow(kind)

    override fun confirmsUnsubscribe(): Boolean = model.confirms.value?.unsubscribe != false

    override suspend fun unsubscribe(subjectId: Int): Boolean = model.unsubscribe(subjectId)

    private companion object {
        val logger = logger<TvSubscribeModelReviewSource>()

        /** 读本机有哪几集至多等这么久 (本机的下载还没读出来时) */
        val OPTIONS_WAIT = 10.seconds
    }
}
