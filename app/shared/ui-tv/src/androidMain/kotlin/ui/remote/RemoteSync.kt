/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.tvremote.TV_SYNC_CURSOR_OVERLAP_MILLIS
import me.him188.ani.app.domain.tvremote.TV_SYNC_FIELD
import me.him188.ani.app.domain.tvremote.TV_SYNC_PATH
import me.him188.ani.app.domain.tvremote.TV_SYNC_PROFILE_CHANGED
import me.him188.ani.app.domain.tvremote.TvSyncJson
import me.him188.ani.app.domain.tvremote.TvSyncRequest
import me.him188.ani.app.domain.tvremote.TvSyncResponse
import me.him188.ani.app.domain.tvremote.TvSyncStore
import me.him188.ani.app.domain.tvremote.subjectsDeletedBySync
import me.him188.ani.app.domain.tvremote.tvSyncMismatch
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.mp.KoinPlatform
import kotlin.time.Duration.Companion.seconds

/**
 * 电视这一头的「手机与电视同步观看数据」(docs/contributing/code/tv-sync.md): 手机 POST `api/sync` (表单字段 `data` 是 [TvSyncRequest] 的 JSON),
 * 先比身份 (只跟电视此刻的用户、同一个人才同步, 见 [tvSyncMismatch]); 手机记的时间点是电视上另一个用户给的时回 [TV_SYNC_PROFILE_CHANGED]。
 * 对得上就把手机发来的播放记录 (它上次之后变过的) 合进来, 因此整部都删了的番同网页控制台删一部那样记「删到哪一刻」([RemoteHistory.hideDeletedBySync]),
 * 回手机给的时间点之后电视上变过的播放记录、下一个时间点、电视此刻的用户与要同步的变到哪 ([changeMarker]), 再加 (本地用户的) 全部改过的收藏 ([TvSyncResponse])。
 * 手机带了订阅的, 合进来以后回电视上这个用户的全部订阅 (见 SubscriptionSync; 订上的在后台一部一部办, 不让手机等)。
 * 手机的收藏在回完之后在后台合 (这边没有的那几部要先取公开信息, 不让手机等)。
 */
internal object RemoteSync {
    private val logger = logger<RemoteSync>()

    /** 第一次 (全部) 时几千条播放记录按表单编码也就一两 MB; 只给这一个接口放宽请求体上限 */
    private const val MAX_BODY_BYTES = 16L * 1024 * 1024

    private val MERGE_TIMEOUT = 45.seconds

    private val store: TvSyncStore get() = KoinPlatform.getKoin().get()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 本机要同步的 (播放记录、订阅) 最后一次变的时刻 (电视的钟, 见 [TvSyncStore.changeMarkerFlow]); 第一次用到时开始跟, 之前与开始后没变过时是 0 */
    private val marker: StateFlow<Long> by lazy { store.changeMarkerFlow().stateIn(scope, SharingStarted.Eagerly, 0L) }

    fun maxBodyBytes(path: String): Long? = if (path == TV_SYNC_PATH) MAX_BODY_BYTES else null

    /** `api/notice` 里给手机的 `historyAt`: 手机比它看电视有没有新的播放记录、订阅变了没有, 变了就同步一次 */
    fun changeMarker(): Long = marker.value

    /** `api/sync`; 方法不对时 null */
    fun handle(request: LanHttpRequest, scope: CoroutineScope): JsonObject? {
        if (request.method != "POST") return null
        val sync = request.formFields()[TV_SYNC_FIELD]
            ?.let { runCatching { TvSyncJson.decodeFromString(TvSyncRequest.serializer(), it) }.getOrNull() }
            ?: return respond(TvSyncResponse(ok = false, reason = "bad-request"))
        val store = store
        val profileId = UserProfiles.currentId
        val response = runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(MERGE_TIMEOUT) {
                val mismatch = tvSyncMismatch(sync.identity, store.identity())
                if (mismatch != null) {
                    logger.info { "Sync from phone refused: ${mismatch.code}" }
                    return@withTimeoutOrNull TvSyncResponse(ok = false, reason = mismatch.code)
                }
                if (sync.tvProfileId != null && sync.tvProfileId != profileId) {
                    logger.info { "Sync from phone: its cursor belongs to user ${sync.tvProfileId}, now $profileId" }
                    return@withTimeoutOrNull TvSyncResponse(ok = false, reason = TV_SYNC_PROFILE_CHANGED, tvProfileId = profileId)
                }
                // 回给手机的时间点取在合之前: 这会儿 (含合进来的) 之后变的下次照样回 (手机自己发来的会回去一次, 合不进去, 不碍事)
                val cursor = store.now() - TV_SYNC_CURSOR_OVERLAP_MILLIS
                val applied = store.mergeHistory(sync.history)
                if (applied.any { it.isDeleted }) RemoteHistory.hideDeletedBySync(subjectsDeletedBySync(applied, store.readHistory()))
                // 「最后一次变」取在读要回的记录之前: 读的这一会儿电视又记了进度 (正在播) 时标记比回的旧, 手机下次看到新的标记再同步一次;
                // 反过来 (标记比回的新) 手机就以为都拿到了, 漏掉那一条
                val changedAt = changeMarker()
                val changed = store.changedHistory(sync.since)
                val collections = store.readCollections()
                val subscriptions = sync.subscriptions?.let { theirs ->
                    store.subscriptions.merge(theirs)?.let { first -> store.subscriptions.read()?.copy(first = first) }
                }
                logger.info {
                    "Sync from phone (${if (sync.since == null) "full" else "incremental"}): got ${sync.history.size} records + " +
                            "${sync.collections?.size ?: 0} collections + ${sync.subscriptions?.subjects?.size ?: 0} subscriptions, merged ${applied.size} records, " +
                            "answering ${changed.size} records + ${collections?.size ?: 0} collections + ${subscriptions?.subjects?.size ?: 0} subscriptions"
                }
                TvSyncResponse(
                    ok = true,
                    history = changed,
                    cursor = cursor,
                    tvProfileId = profileId,
                    // 合进来的那几条让电视的「最后一次变」稍后才更新, 手机看到后会多同步一次 (那一次没有新的就停了)
                    marker = changedAt,
                    collections = collections,
                    subscriptions = subscriptions,
                    received = applied.size,
                )
            }
        } ?: run {
            logger.warn { "Sync from phone timed out" }
            TvSyncResponse(ok = false, reason = "timeout")
        }
        val incoming = sync.collections
        if (response.ok && !incoming.isNullOrEmpty()) {
            scope.launch(Dispatchers.IO) {
                runCatching { store.mergeCollections(incoming) }
                    .onSuccess { logger.info { "Sync from phone: merged $it collections" } }
                    .onFailure { logger.warn(it) { "Sync from phone: merging collections failed" } }
            }
        }
        return respond(response)
    }

    private fun respond(response: TvSyncResponse): JsonObject =
        TvSyncJson.encodeToJsonElement(TvSyncResponse.serializer(), response).jsonObject
}
