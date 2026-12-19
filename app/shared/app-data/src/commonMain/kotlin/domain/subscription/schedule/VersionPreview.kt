/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.selection.SelectionInput
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SelectionScope
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.facts.EpisodeQueryInput
import me.him188.ani.app.domain.subscription.rules.VersionRules
import me.him188.ani.app.domain.subscription.rules.missOf
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media

/**
 * 换一套版本偏好时自动会挑的那一路 (确认弹窗里切下载 / 不下载, 还没存时「版本」一行照它写): 挑得出为 [picked]; 没有满足偏好的为 null,
 * [miss] 写找到的差在哪 (同查完没有时记的). 照列版本存着的结果重分, 不联网; 存了以后由协调器照同一份结果重挑.
 */
data class VersionPreview(val picked: PickedVersion?, val miss: VersionMiss?)

/**
 * 换一套版本偏好时「版本」一行有没有着落 (见 [VersionListing.preview]):
 * - [Pending]: 还在算 —— 在列、还没有这一集的结果、选源器还没准备好、上次没列成 (界面写「正在选择版本」, 不写记着的);
 * - [Ready]: 算好了, 照 [Ready.preview] 写 (挑得出写挑的, 挑不出写差在哪);
 * - [NoEpisode]: 这一集没有能挑的 —— 还没播出、读不到这一集 (界面照记着的写).
 */
sealed interface VersionPreviewState {
    data object Pending : VersionPreviewState

    data class Ready(val preview: VersionPreview) : VersionPreviewState

    data object NoEpisode : VersionPreviewState

    /**
     * 这一次查不到: 列完了, 外站一个都没答上来 (失败、冷却、没去问, 见 J3a), 也没有这一集以前列到的结果, 说不了有没有版本.
     * 不自己重查 (下次打开、按刷新再列); 不是挑不出 (不写「暂无符合偏好的版本」)
     */
    data object Unanswered : VersionPreviewState

    /**
     * 这一集 (或连载中照上一集认版本时上一集) 的查询资料一时读不出 (J3a 没准备好; 不当成挑不出), [retryAtMillis] 再读 (1 分钟起翻倍, 至多 30 分钟). 预览的 flow 不在这里结束:
     * 读得出了接着发 [Pending]、[Ready] 或 [NoEpisode], 不用重开
     */
    data class NotReady(val retryAtMillis: Long) : VersionPreviewState
}

/**
 * 交来的 [results] 照 [prefs] 分成版本 (给了上一集 [previous] 时连同还没发这一集的), 照协调器的挑法 (选源服务只按偏好挑, 再照附加规则
 * [VersionRules.pick] 定下: 一样好的里有这部作品在看的那一路 [followed] 就是它; 连载中 [airing] 时比出得快, 一路平常晚多久照 [lagOf]) 挑一个.
 * 选的是整部 (J0): 完结照订阅的播出状态 [airing] (正片都播完), 这一季各路都比. 分组交选源服务 ([purpose] 写进日志), 同一份输入分过的直接拿.
 * 选源器还没准备好为 null.
 */
internal suspend fun versionPreviewOf(
    selection: SourceSelectionService,
    input: EpisodeQueryInput,
    results: List<Media>,
    previous: EpisodeQueryInput?,
    prefs: SelectionPreferences,
    airing: AiringState,
    now: Long,
    followed: PlaybackLineage?,
    purpose: String,
    lagOf: (Version) -> Long?,
): VersionPreview? {
    val current = SelectionInput(input.bundle, results, input.request, SelectionScope.WholeSubject(airing == AiringState.FINISHED))
    val previousSelection = previous?.let { SelectionInput(it.bundle, results, it.request) }
    // 版本与挑中的那一个照同一份快照出 (选源器只跑一遍)
    val (versions, preferred) = selection.versionsAndPreferred(current, prefs, previousSelection, purpose) ?: return null
    val chosen = preferred ?: return VersionPreview(null, missOf(now, waiting = false, versions))
    val candidates = versions.filter { it.standing == VersionStanding.PREFERRED }.ifEmpty { listOf(chosen) }
    val mainEpisodes = input.bundle.subjectCollectionInfo.episodes.count { it.episodeInfo.type == EpisodeType.MainStory }
    val picked = VersionRules.pick(chosen, candidates, airing == AiringState.AIRING, mainEpisodes, followed?.let { selection.versionOn(candidates, it) }, lagOf)
    return VersionPreview(PickedVersion(picked.lineage, picked.name, lagMillis = lagOf(picked) ?: 0L), null)
}
