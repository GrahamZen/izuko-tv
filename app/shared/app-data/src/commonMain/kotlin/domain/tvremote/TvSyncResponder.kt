/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.tvremote.sync.TV_SYNC_ITEMS_PATH
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.domain.tvremote.sync.TvSyncItemsRequest
import me.him188.ani.app.domain.tvremote.sync.TvSyncItemsResponse
import me.him188.ani.app.domain.tvremote.sync.answer
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

/**
 * 被连的那一头答手机的同步 (docs/contributing/code/tv-sync.md「接口」): 电视、安卓手机与平板经 Web 控制台, iPhone 与 iPad 经只能同步的小服务。
 * 手机 POST `api/sync` ([answer]) 与 `api/sync/items` ([answerItems]), 表单字段 `data` 是请求的 JSON。
 *
 * 先比身份 (只跟这台此刻的用户、同一个人才同步, 见 [tvSyncMismatch]); 手机记的时间点是另一个用户给的时回 [TV_SYNC_PROFILE_CHANGED]。
 * 对得上就把手机发来的播放记录 (它上次之后变过的) 合进来, 回手机给的时间点之后这台上变过的播放记录、下一个时间点、此刻的用户与要同步的变到哪 ([historyMarker]),
 * 再加 (本地用户的) 全部改过的收藏 ([TvSyncResponse])。手机带了订阅的, 合进来以后回这台上这个用户的全部订阅 (见 SubscriptionSync; 订上的在后台一部一部办, 不让手机等)。
 * 手机的收藏在回完之后在后台合 (这边没有的那几部要先取公开信息, 不让手机等)。
 *
 * @param picksHere 这台自己也勾选同步哪几项 (手机、平板, 见 [TvSyncItems.chosen]): 没勾选的不合也不回; 电视上没有勾选的地方, 照手机的
 * @param link 绑定过的设备: 手机、平板把来同步的那台也记进去 ([peers])
 * @property login 一方没登录时帮忙登录的那几问 ([TvSyncLogin])
 * @param onSubjectsDeleted 因为合进来的而整部都删了的番, 各删到哪一刻 ([subjectsDeletedBySync])
 */
class TvSyncResponder(
    private val store: () -> TvSyncStore,
    private val items: () -> TvSyncItems,
    private val scope: CoroutineScope,
    private val picksHere: () -> Boolean,
    link: () -> TvRemoteLink,
    val login: TvSyncLoginResponder,
    private val onSubjectsDeleted: (Map<Int, Long>) -> Unit = {},
) {
    /** 认不认得来的那台、记下它、跟着删掉它 */
    val peers = TvPeerResponder(link, remembers = picksHere)

    private val logger = logger<TvSyncResponder>()

    private val marker: StateFlow<Long> by lazy { store().changeMarkerFlow().stateIn(scope, SharingStarted.Eagerly, 0L) }

    /**
     * 本机要同步的 (播放记录、订阅) 最后一次变的时刻 (本机的钟, 见 [TvSyncStore.changeMarkerFlow]); 第一次用到时开始跟, 之前与开始后没变过时是 0。
     * 在 `api/notice` 里给手机 (`historyAt`), 变了它就来同步一次
     */
    fun historyMarker(): Long = marker.value

    /** `api/notice` 里的 `itemsAt`: 观看数据以外的同步内容最后一次变的时刻 */
    fun itemsMarker(): Long = items().changedAt.value

    /** `api/sync/items` (观看数据以外的内容, 见 [TvSyncItemsRequest]): 读手机要的那几项, 或照手机合并的结果写; [data] 读不懂时回 `bad-request` */
    suspend fun answerItems(data: String?): JsonObject {
        val sync = data.parsed(TvSyncItemsRequest.serializer())
        val response = if (sync == null) TvSyncItemsResponse(ok = false, reason = "bad-request") else inTime {
            val identity = store().identity()
            val mismatch = tvSyncMismatch(sync.identity, identity)
            if (mismatch != null || identity == null) return@inTime TvSyncItemsResponse(ok = false, reason = mismatch?.code)
            items().answer(identity, sync, picksHere())
        } ?: TvSyncItemsResponse(ok = false, reason = "timeout")
        if (response.ok) items().markAnswered(store().now()) else logger.warn { "Items sync from phone refused: ${response.reason}" }
        return TvSyncJson.encodeToJsonElement(TvSyncItemsResponse.serializer(), response).jsonObject
    }

    /** `api/sync` */
    suspend fun answer(data: String?): JsonObject {
        val sync = data.parsed(TvSyncRequest.serializer())
        val response = if (sync == null) TvSyncResponse(ok = false, reason = "bad-request") else inTime { watching(sync) } ?: run {
            logger.warn { "Sync from phone timed out" }
            TvSyncResponse(ok = false, reason = "timeout")
        }
        if (response.ok) items().markAnswered(store().now())
        val collections = sync?.collections
        if (response.ok && !collections.isNullOrEmpty() && TvSyncItem.HISTORY.code !in response.declined) {
            scope.launch(Dispatchers.IO_) {
                try {
                    val merged = store().mergeCollections(collections)
                    logger.info { "Sync from phone: merged $merged collections" }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "Sync from phone: merging collections failed" }
                }
            }
        }
        return TvSyncJson.encodeToJsonElement(TvSyncResponse.serializer(), response).jsonObject
    }

    private suspend fun watching(sync: TvSyncRequest): TvSyncResponse {
        val store = store()
        val profileId = UserProfiles.currentId
        val identity = store.identity()
        val mismatch = tvSyncMismatch(sync.identity, identity)
        if (mismatch != null || identity == null) {
            logger.info { "Sync from phone refused: ${mismatch?.code}" }
            return TvSyncResponse(ok = false, reason = mismatch?.code)
        }
        if (!store.claim(identity)) return TvSyncResponse(ok = false, reason = "claim-failed")
        if (sync.tvProfileId != null && sync.tvProfileId != profileId) {
            logger.info { "Sync from phone: its cursor belongs to user ${sync.tvProfileId}, now $profileId" }
            return TvSyncResponse(ok = false, reason = TV_SYNC_PROFILE_CHANGED, tvProfileId = profileId)
        }
        val declined = if (picksHere()) TvSyncItem.watching - items().choice() else emptySet()
        val withHistory = !sync.withoutHistory && TvSyncItem.HISTORY !in declined
        // 回给手机的时间点取在合之前: 这会儿 (含合进来的) 之后变的下次照样回 (手机自己发来的会回去一次, 合不进去, 不碍事)
        val cursor = store.now() - TV_SYNC_CURSOR_OVERLAP_MILLIS
        val applied = if (withHistory) store.mergeHistory(sync.history) else emptyList()
        if (applied.any { it.isDeleted }) onSubjectsDeleted(subjectsDeletedBySync(applied, store.readHistory()))
        // 「最后一次变」取在读要回的记录之前: 读的这一会儿这台又记了进度 (正在播) 时标记比回的旧, 手机下次看到新的标记再同步一次;
        // 反过来 (标记比回的新) 手机就以为都拿到了, 漏掉那一条
        val changedAt = historyMarker()
        val changed = if (withHistory) store.changedHistory(sync.since) else emptyList()
        val collections = if (withHistory) store.readCollections() else null
        val subscriptions = sync.subscriptions?.takeIf { TvSyncItem.SUBSCRIPTIONS !in declined }?.let { theirs ->
            store.subscriptions.merge(theirs)?.let { first -> store.subscriptions.read()?.copy(first = first) }
        }
        logger.info {
            "Sync from phone (${if (sync.since == null) "full" else "incremental"}): got ${sync.history.size} records + " +
                    "${sync.collections?.size ?: 0} collections + ${sync.subscriptions?.subjects?.size ?: 0} subscriptions, merged ${applied.size} records, " +
                    "answering ${changed.size} records + ${collections?.size ?: 0} collections + ${subscriptions?.subjects?.size ?: 0} subscriptions" +
                    if (declined.isEmpty()) "" else ", not synced here: ${declined.map { it.code }}"
        }
        return TvSyncResponse(
            ok = true,
            history = changed,
            cursor = cursor,
            tvProfileId = profileId,
            // 合进来的那几条让这台的「最后一次变」稍后才更新, 手机看到后会多同步一次 (那一次没有新的就停了)
            marker = changedAt,
            collections = collections,
            subscriptions = subscriptions,
            received = applied.size,
            declined = declined.map { it.code },
        )
    }

    private fun <T> String?.parsed(serializer: KSerializer<T>): T? = this?.let { runCatching { TvSyncJson.decodeFromString(serializer, it) }.getOrNull() }

    private suspend fun <T : Any> inTime(block: suspend CoroutineScope.() -> T): T? = withContext(Dispatchers.IO_) { withTimeoutOrNull(MERGE_TIMEOUT, block) }

    companion object {
        /** 第一次 (全部) 时几千条播放记录按表单编码也就一两 MB; 只给这两个接口放宽请求体上限 */
        const val MAX_BODY_BYTES = 16 * 1024 * 1024

        val PATHS = setOf(TV_SYNC_PATH, TV_SYNC_ITEMS_PATH)

        /** 互相记住 ([TvPeerResponder.answer]) */
        const val PEER_PATH = TvPeers.PATH

        /** `api/notice` 里来的那台的设备编号与回给它的 ([TvPeerResponder.stateOf]) */
        const val PEER_FIELD = TvPeers.KEY_PEER

        private val MERGE_TIMEOUT = 45.seconds
    }
}
