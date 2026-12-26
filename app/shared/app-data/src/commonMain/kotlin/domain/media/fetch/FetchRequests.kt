/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import kotlinx.coroutines.flow.first
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.SubjectSearchKeywords
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.app.data.network.TmdbSubjectMapRepository
import me.him188.ani.app.data.repository.media.EpisodePreferencesRepository
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.datasources.api.source.MediaFetchRequest

/**
 * 这一集的查询请求: 按条目与剧集信息建 ([MediaFetchRequest.create]), 加上港台译名 ([withRegionalNames]),
 * 再换上用户为这部改过的搜索名 ([SubjectSearchKeywords]).
 *
 * 播放会话、下载选资源、控制台缓存页与查询中心的调用方 (控制台、订阅) 都按它建: 同一份条目信息建出的请求一样,
 * 查询中心才认得出是同一次查询. 搜索名在这里读一次; 会话里再改的走 `MediaFetchSession.setFetchRequest`.
 *
 * @param map 港台译名对应表, 没有时不加译名
 * @param forAllUsers 替这台设备上的所有用户查 (后台的订阅): 搜索名用几个人改过的合在一起 ([EpisodePreferencesRepository.searchKeywordsOfAllUsers]),
 * 不然是此刻这个用户改的
 */
suspend fun episodeFetchRequest(
    subject: SubjectInfo,
    episode: EpisodeInfo,
    episodes: List<EpisodeInfo>,
    seriesInfo: SubjectSeriesInfo?,
    map: TmdbSubjectMapRepository?,
    preferences: EpisodePreferencesRepository,
    forAllUsers: Boolean = false,
): MediaFetchRequest {
    val request = defaultEpisodeFetchRequest(subject, episode, episodes, seriesInfo, map)
    val keywords = if (forAllUsers) preferences.searchKeywordsOfAllUsers(subject.subjectId) else preferences.searchKeywordsFlow(subject.subjectId).first()
    return keywords?.applyTo(request) ?: request
}

/** 同上, 条目与剧集信息取自 [bundle] */
suspend fun episodeFetchRequest(
    bundle: SubjectEpisodeInfoBundle,
    map: TmdbSubjectMapRepository?,
    preferences: EpisodePreferencesRepository,
    forAllUsers: Boolean = false,
): MediaFetchRequest = episodeFetchRequest(
    bundle.subjectCollectionInfo.subjectInfo,
    bundle.episodeCollectionInfo.episodeInfo,
    bundle.subjectCollectionInfo.episodes.map { it.episodeInfo },
    bundle.seriesInfo,
    map,
    preferences,
    forAllUsers,
)

/** [episodeFetchRequest] 换上用户改过的搜索名之前的那份: 选资源页判断搜索名改没改、「恢复默认」照它 */
suspend fun defaultEpisodeFetchRequest(
    subject: SubjectInfo,
    episode: EpisodeInfo,
    episodes: List<EpisodeInfo>,
    seriesInfo: SubjectSeriesInfo?,
    map: TmdbSubjectMapRepository?,
): MediaFetchRequest = withRegionalNames(map, MediaFetchRequest.create(subject, episode, episodes, seriesInfo), seriesInfo)
