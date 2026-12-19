/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.datasources.api.toLocalDateOrNull
import me.him188.ani.datasources.api.PackedDate
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.data.network.SeriesEdges
import me.him188.ani.app.data.network.SeriesGraphTable
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Instant

/** 此刻已经读进来的本地系列关系图 (不等下载、不切线程) */
internal interface SeriesLookup {
    /** 一个条目的前传与续集邻居; 答不了为 null */
    fun edgesOf(subjectId: Int): SeriesEdges?

    /** 一个条目的节点 (首播日期、集数、类型); 表里没有为 null */
    fun nodeOf(subjectId: Int): SeriesNode?
}

/** 本地系列关系表当 [SeriesLookup] 用 */
internal fun SeriesGraphTable.asLookup(): SeriesLookup = object : SeriesLookup {
    override fun edgesOf(subjectId: Int) = this@asLookup.edgesOf(subjectId)
    override fun nodeOf(subjectId: Int) = this@asLookup.nodeOf(subjectId)
}

/**
 * 一部作品播到哪, 订阅里只有这一个判法: 本地的条目与分集读得出来的照它 ([local], 见 [SubjectCollectionInfo.airing]);
 * 读不出来的照系列关系图里的首播日期与集数推算 ([SeriesNode.estimateAiring]); 都没有的算未开播.
 * 订上时属于哪一类、「已查到版本」分两类、全部确认、导入收藏算会开始下几部、新作已订阅、协调器与版本偏好用哪一套都照它.
 *
 * @param local 这几部番本地读得出来的播到哪 (读不出来的不在里面)
 * @param series 此刻已经读进来的本地系列关系图; 还没有为 null
 * @param timeZone 本机时区: 推算播到哪时的「今天」
 */
class SubscriptionAiring internal constructor(
    private val local: suspend (subjectIds: Collection<Int>) -> Map<Int, AiringState>,
    private val series: () -> SeriesLookup?,
    private val clock: () -> Long,
    private val timeZone: () -> TimeZone = { TimeZone.currentSystemDefault() },
) {
    /** [subjectId] 播到哪 */
    suspend fun airingOf(subjectId: Int): AiringState = airingAmong(listOf(subjectId)).getValue(subjectId)

    /** [subjectIds] 各播到哪 (每一部都有) */
    suspend fun airingAmong(subjectIds: Collection<Int>): Map<Int, AiringState> {
        if (subjectIds.isEmpty()) return emptyMap()
        val read = localAmong(subjectIds)
        val today = today()
        return subjectIds.associateWith { read[it] ?: series()?.nodeOf(it)?.estimateAiring(today) ?: AiringState.NOT_AIRED }
    }

    /** 系列关系图 (每周更新, 每天对一次) 上 [subjectId] 的首播日期; 表里没有、没写为 null. 还没首播的订阅照它发现首播日期变了 */
    fun seriesAirDateOf(subjectId: Int): PackedDate? = series()?.nodeOf(subjectId)?.airDate?.takeIf { it.toLocalDateOrNull() != null }

    /** [subjectIds] 里已完结的 */
    suspend fun finishedAmong(subjectIds: Collection<Int>): Set<Int> =
        airingAmong(subjectIds).filterValues { it == AiringState.FINISHED }.keys

    /** 本地读得出来的; 读出错当都读不出来 */
    private suspend fun localAmong(subjectIds: Collection<Int>): Map<Int, AiringState> = try {
        local(subjectIds)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.warn(e) { "Subscriptions: airing state of ${subjectIds.size} subjects unknown" }
        emptyMap()
    }

    private fun today(): LocalDate = Instant.fromEpochMilliseconds(clock()).toLocalDateTime(timeZone()).date

    private companion object {
        val logger = logger<SubscriptionAiring>()
    }
}
