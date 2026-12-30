/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.facts

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.datetime.TimeZone
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.repository.subject.CollectionFetchedAt
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.app.domain.episode.SubjectTimeHints
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.AiredFacts
import me.him188.ani.datasources.api.source.MediaFetchRequest

/**
 * 订阅要的事实 (main 已有的为主): 条目与分集、刷新一部、当前用户档看过的集、网络先行提前量、设备时区、
 * 订阅能查的源与哪些要起网页内核、查一集用的请求与选源输入、已播出的集、最近有没有源答上来.
 *
 * 订阅自己不发请求: 刷新条目经 bgm 的仓库, 查源经查询中心, 下载经下载监督. 实现见 [SubscriptionFactsImpl]; 单测给假的.
 */
interface SubscriptionFacts {
    /** 此刻 (毫秒) */
    fun now(): Long

    /** 设备时区 (订上那天从几点算) */
    fun timeZone(): TimeZone

    /**
     * [subjectId] 自己的播放线索 (播放时顺着播的那一路; 借订阅版本的不算); 没有为 null. 挑版本时一样好的里优先它 (订阅跟播放走同一路),
     * 只在挑的那一刻看, 之后播放换了线索不改版本
     */
    suspend fun playbackLineage(subjectId: Int): PlaybackLineage? = null

    /** 本地的条目与分集 (带上每周几点播出); 本地没有为 null. 没有分集时补取一次 */
    suspend fun collection(subjectId: Int): SubjectCollectionInfo?

    /** 从 bgm 取一次这一部的条目、分集与进度 (新出的集、改了的放送时间、在别的设备看的进度); 取成了为 true */
    suspend fun refreshCollection(subjectId: Int): Boolean

    /** 这个进程里最近一次从 bgm 取这一部的条目与分集 ([collection] 补取、[refreshCollection]) 没取成 (取成了就不算) */
    fun unread(subjectId: Int): Boolean = false

    /** 从 bgm 只取一次这一部的分集与看过进度 (在别的设备看的集; 条目本身不取); 取成了为 true */
    suspend fun refreshProgress(subjectId: Int): Boolean

    /** 从 bgm 只取一次这一部的条目 (分集不取); 取成了为 true */
    suspend fun refreshSubject(subjectId: Int): Boolean

    /** 本地库里这一部上次从 bgm 取到条目与分集的时刻 (谁取的都算, 不发请求); 本地没有为 null */
    suspend fun fetchedAt(subjectId: Int): CollectionFetchedAt?

    /** 算各集时刻要的两样: 有平台比电视早多久上线 (bangumi-data, 本机没有时取一次; 不知道为 0)、首周连播了两集没有 */
    suspend fun timeHints(subjectId: Int, info: SubjectCollectionInfo): SubjectTimeHints

    /** 这几部当前用户档看过哪几集 (播放进度、标看过、收藏同步来的都算), 变了就发: 部 → 看过的集 */
    fun watchedFlow(subjectIds: Set<Int>): Flow<Map<Int, Set<Int>>>

    /** 启用着的源 (一个 id 一个), 带类别、要不要起网页内核、后台能不能查 (标了不让后台查询的只有用户按的才查) */
    suspend fun sources(): List<QuerySource>

    /** 数据源列表里有、停用着的源的 id (启用着的同 id 不算): 断更时分得出这一路的源是停用了还是删掉了 (J4.4) */
    suspend fun disabledSources(): Set<String> = emptySet()

    /** 数据源列表变了 (启用、停用、新增、删掉、网盘登录或退出): 协调器当场重算一轮 (J4.4 当场判、启用回来那句当场去掉), 不为它多发请求 */
    val sourcesChanged: Flow<Unit> get() = emptyFlow()

    /** 放送时刻换了一版 (每周几点播、各站点几点上线, 见 BroadcastTimesSync), [collection] 与 [timeHints] 已经照新的给: 协调器当场重算一轮 */
    val timesChanged: Flow<Unit> get() = emptyFlow()

    /** 有启用着的网盘登录上了 (没登录的登上了、登录过期的重新登录了): 协调器为还没有版本的作品、正在所有来源里找的集补查一次 (J3a) */
    val signedInToDrive: Flow<Unit> get() = emptyFlow()

    /** [sinceMillis] 以后 [except] 以外的数据源有没有查询答上来过 (查询中心里谁发的都算, 不另发请求): J4.2 / J4.3 照它分这一路打不开还是断网 */
    fun answeredSince(sinceMillis: Long, except: Set<String>): Boolean = false

    /** 查第 [episodeId] 集用的: 选源的输入与给源的请求 (同播放建的那一份); 条目或这一集读不出为 null */
    suspend fun episode(subjectId: Int, episodeId: Int): EpisodeQueryInput?

    /**
     * 此刻已播出的正片 (照集的先后, 带上当前用户档看过没有) 与本机有下好的一份的集 (谁下的都算): 订上、打开下载 (O1、O3、E14) 定已播出那一批、
     * 选集弹窗都照它. 本地还没有分集为 null.
     */
    suspend fun aired(subjectId: Int): AiredFacts?
}

/**
 * 订阅能查的一个源.
 *
 * @property category 类别 (BT / 网盘 / 在线); 本机的 (本机缓存、设备上的文件夹) 为 null
 * @property webView 要起网页内核才拿得到地址 (main 自动选源在用的那份判法: 配置上一定要嗅探的, 加上画像说最近大多要嗅探的)
 * @property background 后台的查询能查它 (源没标 `no-background-query`); 为 false 时只有用户按的 (Interactive) 才查
 * @property siteFeed 有全站最新列表可拉 (见 SiteWideFeedMediaSource)
 * @property signedOut 网盘的源, 而这个网盘没登录或登录过期: 选版本、在所有来源里另找时当作没启用 (不问、不等); 顺着用的那一路看照旧问它
 *   (挡着的写网盘要登录, J4.7)
 */
data class QuerySource(
    val id: String,
    val name: String,
    val category: SourceCategory?,
    val webView: Boolean,
    val background: Boolean = true,
    val siteFeed: Boolean = false,
    val signedOut: Boolean = false,
) {
    /** 本机的 (本机缓存、设备上的文件夹): 总答得上来, 不说明外面的源通不通 (见 answeredOutside) */
    val local: Boolean get() = category == null

    /** 后台在所有来源里找一集时问它 (J3.2) */
    val searchable: Boolean get() = background && !signedOut
}

/** 查一集要的: 选源的输入 [bundle] (条目、这一集、分集列表) 与给源的请求 [request] (带港台名、用户改过的搜索名) */
data class EpisodeQueryInput(val bundle: SubjectEpisodeInfoBundle, val request: MediaFetchRequest)
