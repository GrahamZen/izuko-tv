/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.serialization.json.Json
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.subscription.rules.migrated
import me.him188.ani.app.domain.devicemigration.DataFileRule
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

private val logger = logger("SubscriptionStoreMigration")
private val json = Json { ignoreUnknownKeys = true }

/**
 * 订阅的文件换电视时怎么搬 (各功能登记一份, 见 [DeviceMigrationFileRules]):
 * - 订阅记录 ([SubscriptionRecordStore.DEVICE_FILE_NAME]): 并进这台的 ([migratedSubscriptionFile]), [existing] 读这台现在的订阅记录;
 * - 按用户档记的 ([SubscriptionProfileState.FILE_NAME]): 跟着用户.
 */
fun subscriptionDeviceMigrationRules(
    existing: suspend () -> SubscriptionStoreState,
    /** 此刻还在的、各部这一次订阅自己下好的那几集 (作品 → 分集); 下载列表读不出为 null */
    ownFinished: suspend () -> Map<Int, Set<Int>>? = { null },
): DeviceMigrationFileRules = DeviceMigrationFileRules(
    listOf(
        DataFileRule.Merged(
            SubscriptionRecordStore.DEVICE_FILE_NAME,
            merge = { incoming, profileIds -> migratedSubscriptionFile(incoming, existing(), profileIds) },
            export = { content -> exportedSubscriptionFile(content, ownFinished()) },
        ),
        DataFileRule.PerProfile(SubscriptionProfileState.FILE_NAME),
    ),
)

/**
 * 换电视的旧电视一侧 (E15): 交出的订阅文件 [content] 带上此刻还在的、这一次订阅自己下好的那几集 [ownFinished]; 下载列表读不出 (null)、文件读不懂时交出原样
 * (新电视上一集都不重下)
 */
internal fun exportedSubscriptionFile(content: ByteArray, ownFinished: Map<Int, Set<Int>>?): ByteArray? {
    if (ownFinished == null) return null
    val state = try {
        json.decodeFromString(SubscriptionStoreState.serializer(), content.decodeToString())
    } catch (e: IllegalArgumentException) {
        logger.warn { "Device migration: failed to read ${SubscriptionRecordStore.DEVICE_FILE_NAME} for export: ${e::class.simpleName}" }
        return null
    }
    return json.encodeToString(SubscriptionStoreState.serializer(), state.copy(exportedOwnFinished = ownFinished)).encodeToByteArray()
}

/**
 * 换电视的新电视一侧: 旧电视交来的订阅文件 ([SubscriptionRecordStore.DEVICE_FILE_NAME]) 内容 [bytes] 并进这台的 [existing] ([migratedSubscriptions]),
 * 返回要换上的内容. [profileIds] 是搬来的用户在旧电视上的编号 → 这台上的. 读不懂旧电视交来的时为 null (不搬, 这台的照旧).
 */
internal fun migratedSubscriptionFile(bytes: ByteArray, existing: SubscriptionStoreState, profileIds: Map<Int, Int>): ByteArray? {
    val incoming = try {
        json.decodeFromString(SubscriptionStoreState.serializer(), bytes.decodeToString())
    } catch (e: IllegalArgumentException) {
        logger.warn { "Device migration: failed to read ${SubscriptionRecordStore.DEVICE_FILE_NAME}: ${e::class.simpleName}" }
        return null
    }
    return json.encodeToString(SubscriptionStoreState.serializer(), migratedSubscriptions(incoming, existing, profileIds)).encodeToByteArray()
}

/**
 * 换电视: 旧电视交来的订阅 [incoming] 并进这台的 [existing] (这台没用过订阅时为 null).
 *
 * - 订阅着的作品、各部的版本、新作通知 (按系列, 开着的与你关的)、取消过的: 两边的合起来, 两边都有的取旧电视的;
 *   E15 只把旧电视导出那一刻还在的、这一次订阅自己下好的那几集 ([SubscriptionStoreState.exportedOwnFinished]) 记「要」, 在新电视上照 J2 重下
 *   (下好的文件不跟着搬); 交付过而导出时已经不在的、手动缓存或播放时缓存交付的照旧是交付 (新电视上写已删除), 跳过的照旧跳过; 要 (换) 的记「要」;
 *   旧电视没带那份清单的一集都不重下;
 * - 谁订的 ([Subscription.subscribedBy]): 用户在两台上的编号不一样, 照 [profileIds] (旧电视上的 → 这台上的) 换; 没搬来的用户订的当没记过;
 * - 设置与收藏联动的两张清单: 换成旧电视的 (同其余设置).
 *
 * 按用户档记的 ([SubscriptionProfileState]) 在各档自己的文件里, 跟着用户档搬.
 */
fun migratedSubscriptions(incoming: SubscriptionStoreState, existing: SubscriptionStoreState?, profileIds: Map<Int, Int> = emptyMap()): SubscriptionStoreState {
    val own = existing ?: SubscriptionStoreState()
    val movedSeries = incoming.newWorks.mapTo(HashSet()) { it.seriesId } + incoming.newWorksOff.map { it.seriesId }
    return SubscriptionStoreState(
        subjects = own.subjects + incoming.subjects.mapValues { (id, sub) ->
            sub.migrated(incoming.exportedOwnFinished?.get(id).orEmpty()).copy(subscribedBy = profileIds[sub.subscribedBy])
        },
        selections = own.selections + incoming.selections,
        settings = incoming.settings,
        bindings = incoming.bindings,
        newWorks = (incoming.newWorks + own.newWorks.filter { it.seriesId !in movedSeries }).sortedBy { it.sinceMillis },
        newWorksOff = incoming.newWorksOff + own.newWorksOff.filter { it.seriesId !in movedSeries },
        ended = own.ended + incoming.ended.mapValues { (_, it) -> it.copy(subscribedBy = profileIds[it.subscribedBy]) },
    )
}

/** E15 [downloads] 里此刻还在的、各部这一次订阅 (订上的时刻照 [subscribedAt]) 自己下好的那几集: 作品 → 分集 */
internal fun ownFinishedOf(subscribedAt: Map<Int, Long>, downloads: List<SupervisedDownload>): Map<Int, Set<Int>> =
    downloads.mapNotNull { download ->
        val owner = download.owner as? DownloadOwner.Subscription ?: return@mapNotNull null
        val episodeId = download.episodeId ?: return@mapNotNull null
        if (!download.finished || download.presence == Presence.GONE || subscribedAt[owner.subjectId] != owner.subscribedAtMillis) return@mapNotNull null
        owner.subjectId to episodeId
    }.groupBy({ it.first }, { it.second }).mapValues { (_, ids) -> ids.toSet() }
