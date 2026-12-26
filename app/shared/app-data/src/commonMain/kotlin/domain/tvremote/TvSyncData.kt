/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/*
 * 手机与电视连上时同步观看数据 (docs/contributing/code/tv-sync.md): 两边共用的数据、身份比对与合并规则。
 * 手机发 [TvSyncRequest] 到电视的 `api/sync` (手机上次之后变过的 + 电视上次给的时间点), 电视合进自己的库、回 [TvSyncResponse]
 * (那个时间点之后电视上变过的 + 新的时间点), 手机再合一次。每台设备自己记每条记录在本机什么时候变的 (见 [changedSince]), 每台电视分开记时间点。
 */

/** 同步接口的路径 */
const val TV_SYNC_PATH = "api/sync"

/** 请求里放数据的表单字段 (值是 [TvSyncRequest] 的 JSON) */
const val TV_SYNC_FIELD = "data"

/**
 * 这边此刻的用户是谁: Bangumi 用户写账号编号 [bangumiId] (没登录时没有这一份, 见 [tvSyncMismatch]);
 * 本地用户写起的名字 [name] (空 = 没起) 与用户编号 [profileId] (两边都没起名字时比它)。
 */
@Serializable
data class TvSyncIdentity(
    val local: Boolean,
    val bangumiId: Int? = null,
    val name: String = "",
    val profileId: Int = 0,
)

/** 电视比对身份对不上的原因, [code] 是回包里的 `reason` */
enum class TvSyncMismatch(val code: String) {
    /** 电视此刻的用户是没登录的 Bangumi 用户 */
    TV_SIGNED_OUT("tv-signed-out"),

    /** 别的账号, 或一边本地用户一边 Bangumi 用户, 或本地用户名字不同 */
    MISMATCH("mismatch"),
    ;

    companion object {
        fun ofCode(code: String?): TvSyncMismatch? = entries.firstOrNull { it.code == code }
    }
}

/**
 * 手机的用户 [phone] 与电视此刻的用户 [tv] (null = 电视上是没登录的 Bangumi 用户) 是不是同一个人; 是的话 null。
 * Bangumi 用户比账号编号; 本地用户比名字 (去掉首尾空白), 两边都没起名字时比用户编号。
 */
fun tvSyncMismatch(phone: TvSyncIdentity, tv: TvSyncIdentity?): TvSyncMismatch? = when {
    tv == null -> if (phone.local) TvSyncMismatch.MISMATCH else TvSyncMismatch.TV_SIGNED_OUT
    phone.local != tv.local -> TvSyncMismatch.MISMATCH
    !phone.local -> if (phone.bangumiId != null && phone.bangumiId == tv.bangumiId) null else TvSyncMismatch.MISMATCH
    else -> {
        val a = phone.name.trim()
        val b = tv.name.trim()
        val same = if (a.isEmpty() && b.isEmpty()) phone.profileId == tv.profileId else a == b
        if (same) null else TvSyncMismatch.MISMATCH
    }
}

/**
 * 本地用户的一部: 收藏类型 [type] (含取消追番后的未收藏)、评分 ([score] 0 = 没评, [comment] 空 = 没写, [tags], [isPrivate])、
 * 不是未看的那些集 [episodes] (集 → 状态), 与这一部的修改时间 [lastUpdated] (按它比新旧, 整部换)。
 */
@Serializable
data class TvSyncCollection(
    val subjectId: Int,
    val type: UnifiedCollectionType,
    val lastUpdated: Long,
    val score: Int = 0,
    val comment: String = "",
    val tags: List<String> = emptyList(),
    val isPrivate: Boolean = false,
    val episodes: Map<Int, UnifiedCollectionType> = emptyMap(),
)

/**
 * 手机发给电视的 (同上游播放记录同步的样子: 这边变过的 + 上次对方给的时间点):
 * - [history]: 手机上次发给这台电视之后变过的播放记录 (含删掉的, 见 [changedSince]); 第一次同步这台电视 (或换了用户) 是全部;
 * - [since]: 上次这台电视回的时间点 (电视的钟, [TvSyncResponse.cursor]); null = 要电视的全部;
 * - [tvProfileId]: [since] 是电视上哪个用户给的; 电视此刻不是这个用户时回 [TV_SYNC_PROFILE_CHANGED], 手机清掉记的时间点全部重来;
 * - [collections]: 本地用户的全部改过的收藏 (只发改过的那几部, 量小, 不按时间点); Bangumi 用户为 null;
 * - [subscriptions]: 手机上这个用户的全部订阅 (量小, 不按时间点, 见 SubscriptionSync); 手机上没勾选订阅、不同步订阅 (旧版本) 或读不出来时为 null;
 * - [withoutHistory]: 手机上没勾选播放记录 ([history]、[collections] 也没有), 电视也不用回。
 */
@Serializable
data class TvSyncRequest(
    val identity: TvSyncIdentity,
    val history: List<EpisodeHistory>,
    val since: Long? = null,
    val tvProfileId: Int? = null,
    val collections: List<TvSyncCollection>? = null,
    val subscriptions: SyncedSubscriptions? = null,
    val withoutHistory: Boolean = false,
)

/**
 * 电视回的: [since][TvSyncRequest.since] 之后电视上变过的播放记录 (没给时是全部) [history]、下次带上的时间点 [cursor] (电视的钟)、
 * 电视此刻的用户 [tvProfileId]、电视上要同步的 (播放记录、订阅) 最后一次变的时刻 [marker] (电视的钟, 同 `api/notice` 的 `historyAt`, 手机比它看电视有没有新的;
 * 电视启动后没变过是 0)、本地用户的全部改过的收藏 [collections]、合进手机的以后电视上这个用户的全部订阅 [subscriptions] (手机没带、合不进时为 null); 对不上时 `ok` 为 false、[reason] 是 [TvSyncMismatch.code] 或 [TV_SYNC_PROFILE_CHANGED], 不带数据。
 * [received] = 电视这次合进去了几条播放记录, 记日志用。[declined] = 手机发来了、但对面 (手机或平板) 没勾选、没合进去的 (`TvSyncItem.code`)。
 */
@Serializable
data class TvSyncResponse(
    val ok: Boolean,
    val reason: String? = null,
    val history: List<EpisodeHistory> = emptyList(),
    val cursor: Long = 0,
    val tvProfileId: Int = 0,
    val marker: Long = 0,
    val collections: List<TvSyncCollection>? = null,
    val subscriptions: SyncedSubscriptions? = null,
    val received: Int = 0,
    val declined: List<String> = emptyList(),
)

/** 手机记的时间点是电视上另一个用户给的 (电视换了人): 手机清掉这台电视的时间点, 当场全部重来一次 */
const val TV_SYNC_PROFILE_CHANGED = "profile-changed"

/**
 * 给对方的下一个时间点比此刻早这么久: 恰好在这一刻存下的那条下次照样发 (重复发的合不进去, 不碍事)。
 * 手机记「上次发到哪」也往前留这么多。
 */
const val TV_SYNC_CURSOR_OVERLAP_MILLIS = 2_000L

/**
 * [records] 里在本机 [since] 之后变过的 (本机的钟): 本机自己存的看它的更新 / 删除时间, 从对方合进来的看合进来的时刻 ([mergedAt], 集 → 本机的钟) ——
 * 合进来的那条带的是对方的钟, 可能比 [since] 还早, 不另记的话转给第三台设备时会漏掉。
 */
fun changedSince(records: Collection<EpisodeHistory>, mergedAt: Map<Int, Long>, since: Long): List<EpisodeHistory> =
    records.filter { maxOf(it.versionMillis, mergedAt[it.episodeId] ?: 0L) > since }


/** 同步用的 JSON: 认不出的字段跳过 (以后加字段时旧版本照样读), 默认值不写 */
val TvSyncJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}

/**
 * 播放记录按集合并: [incoming] 里本机没有的、或 `versionMillis` (更新与删除时间里晚的那个) 比本机大的; 一样大时不动本机的。
 * 返回要写进本机的那些 (整条换)。
 */
fun newerHistory(local: Collection<EpisodeHistory>, incoming: Collection<EpisodeHistory>): List<EpisodeHistory> {
    val mine = local.associateBy { it.episodeId }
    return incoming
        .groupBy { it.episodeId }.values.map { same -> same.maxBy { it.versionMillis } }
        .filter { theirs -> mine[theirs.episodeId]?.let { theirs.versionMillis > it.versionMillis } ?: true }
}

/** 本地用户的收藏按部合并: [incoming] 里本机没有的、或修改时间比本机晚的 (整部换); 一样晚时不动本机的。 */
fun newerCollections(local: Collection<TvSyncCollection>, incoming: Collection<TvSyncCollection>): List<TvSyncCollection> {
    val mine = local.associateBy { it.subjectId }
    return incoming
        .groupBy { it.subjectId }.values.map { same -> same.maxBy { it.lastUpdated } }
        .filter { theirs -> mine[theirs.subjectId]?.let { theirs.lastUpdated > it.lastUpdated } ?: true }
}

/**
 * 因为合进来的墓碑而变成「整部都删了」的番 (电视用: 同网页控制台删一部, 记「删到哪一刻」, 见 RemoteHistory):
 * [applied] 是这次写进本机的那些, [after] 是合完后本机的全部; 返回 番 → 那部记录里最晚的时间。
 * 合进来的只是看完了 / 看到一半的 (不是墓碑), 或这部还有没删的集时不算。
 */
fun subjectsDeletedBySync(applied: Collection<EpisodeHistory>, after: Collection<EpisodeHistory>): Map<Int, Long> {
    val touched = applied.filter { it.isDeleted }.mapNotNull { it.subjectId }.toSet()
    if (touched.isEmpty()) return emptyMap()
    return after.filter { it.subjectId in touched }
        .groupBy { it.subjectId!! }
        .filterValues { records -> records.all { it.isDeleted } }
        .mapValues { (_, records) -> records.maxOf { it.versionMillis } }
}
