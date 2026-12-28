/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.flow.first
import me.him188.ani.app.data.persistent.DataStoreJson
import me.him188.ani.app.data.repository.media.ManualBrowseMemoryRepository
import me.him188.ani.app.data.repository.media.MediaSourceInstanceRepository
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.data.repository.media.PlaybackLineageRepository
import me.him188.ani.app.domain.media.continuation.BorrowedLineages
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.mediasource.GetPreferredWebMediaSourceUseCase
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchArguments
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchMediaSource
import me.him188.ani.app.domain.mediasource.instance.MediaSourceSave
import me.him188.ani.app.domain.tvremote.sync.TvSyncSourceKeys
import me.him188.ani.datasources.api.source.deserializeArgumentsOrNull
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.core.Koin
import kotlin.concurrent.Volatile

/**
 * 手机、平板叫电视播某一集 ([TvRemoteConsole.play]) 时带上的来源: 手机上这部番记住的播放线索 ([PlaybackLineage]), 电视顺着它找这一集。
 * 不看「设备之间的同步」开没开; 不带登录信息, 网盘的只有分享链接与文件夹的位置。
 *
 * - 手机那头: [sourceOf] 把线索写成两边都认得出的样子 (数据源的编号各设备不同, 见 [TvSyncSourceKeys]);
 * - 电视那头: [offer] 收下, 选源时当作借来的线索 ([lineageOf])。电视自己有的一律不换 (很多格式只有电视能放, 手机上选的不见得合适):
 *   先看本机的线索 ([me.him188.ani.app.domain.media.continuation.PlaybackLineageSelection] 在问这里之前看),
 *   再看本机订阅在用的版本 ([subscribed]), 手动找到的那一页与记住的源 ([remembersSource]), 都没有才用带来的。
 *   电视没有那个数据源或把它停用了时当没带, 照常选; 网盘的分享只要电视有同一个网盘的分享搜索源 (见 [openedBy])。播起来以后成为电视自己的线索 (PlaybackLineageExtension, 见 [chosenByUser])。
 */
class TvCastSource(
    private val lineages: PlaybackLineageRepository,
    private val instances: MediaSourceInstanceRepository,
    private val subscriptions: MediaSourceSubscriptionRepository,
    private val subscribed: BorrowedLineages,
    private val remembersSource: suspend (subjectId: Int) -> Boolean,
) : BorrowedLineages {
    private class Offered(val subjectId: Int, val source: String)

    /** 最近一次叫播时带来的; 电视关掉应用就没了 */
    @Volatile
    private var offered: Offered? = null

    /** 叫电视播 [subjectId] 时带上的来源; 没记过、记的是只有本机才有的 (本地文件夹、已经删掉的数据源) 时为 null */
    suspend fun sourceOf(subjectId: Int): String? {
        val lineage = lineages.lineageOf(subjectId) ?: return null
        val keys = TvSyncSourceKeys.read(instances, subscriptions)
        if (keys.saves.values.none { it.mediaSourceId == lineage.mediaSourceId }) return null
        return keys.portable(DataStoreJson.encodeToJsonElement(PlaybackLineage.serializer(), lineage)).toString()
    }

    /** 手机叫这台电视播 [subjectId], 带来 [source] ([sourceOf] 写的; 没带为 null) */
    fun offer(subjectId: Int, source: String?) {
        offered = source?.let { Offered(subjectId, it) }
        logger.info { "Asked to play subject $subjectId ${if (source == null) "without" else "with"} the source remembered on the phone" }
    }

    override suspend fun lineageOf(subjectId: Int): PlaybackLineage? {
        subscribed.lineageOf(subjectId)?.let { return it }
        val brought = chosenByUser(subjectId) ?: return null
        return brought.takeUnless { remembersSource(subjectId) }
    }

    /** 带来的那条在这台设备上对应的线索 */
    override suspend fun chosenByUser(subjectId: Int): PlaybackLineage? =
        offered?.takeIf { it.subjectId == subjectId }?.let { localOf(it.source) }

    override suspend fun onceFor(subjectId: Int, episodeId: Int): PlaybackLineage? = subscribed.onceFor(subjectId, episodeId)

    /** [source] 在这台设备上对应的线索; 认不出、没有那个数据源或把它停用了为 null */
    private suspend fun localOf(source: String): PlaybackLineage? {
        val keys = TvSyncSourceKeys.read(instances, subscriptions)
        val json = runCatching { DataStoreJson.parseToJsonElement(source) }.getOrNull() ?: return null
        val lineage = runCatching { DataStoreJson.decodeFromJsonElement(PlaybackLineage.serializer(), keys.local(json) ?: json) }.getOrNull() ?: return null
        val enabled = keys.saves.values.filter { it.isEnabled }
        return when (lineage) {
            is DriveShareLineage -> lineage.openedBy(enabled)
            else -> lineage.takeIf { enabled.any { save -> save.mediaSourceId == it.mediaSourceId } }
        }
    }

    /**
     * 网盘的分享链接不挑是哪个源找到的: [enabled] 里同一个网盘的分享搜索源都打得开, 手机上用的那个这里没有就换一个.
     * 手机上「我添加的分享」也交给分享搜索源: 添加的分享那个源只开这台设备自己列表里的. 用的是这台设备登录的账号, 没登录时找不到这一集, 照常选.
     */
    private fun DriveShareLineage.openedBy(enabled: List<MediaSourceSave>): DriveShareLineage? {
        val sources = enabled.filter { save ->
            save.factoryId == CloudDriveShareSearchMediaSource.FactoryId &&
                    save.config.deserializeArgumentsOrNull(CloudDriveShareSearchArguments.serializer())?.drive == driveId
        }
        val source = sources.firstOrNull { it.mediaSourceId == mediaSourceId } ?: sources.firstOrNull() ?: return null
        return copy(mediaSourceId = source.mediaSourceId)
    }

    companion object {
        private val logger = logger<TvCastSource>()

        /** @param subscribed 本机订阅在用的版本, 先于带来的 */
        fun create(koin: Koin, subscribed: BorrowedLineages): TvCastSource = TvCastSource(
            koin.get(), koin.get(), koin.get(), subscribed,
            remembersSource = { subjectId ->
                koin.get<ManualBrowseMemoryRepository>().get(subjectId) != null ||
                        koin.get<GetPreferredWebMediaSourceUseCase>()(subjectId).first() != null
            },
        )
    }
}
