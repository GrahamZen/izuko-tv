/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.io.IOException
import me.him188.ani.app.domain.media.fetch.SelfLimitedMediaSource
import me.him188.ani.app.domain.media.selector.LanSourceWait
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.datasources.api.paging.SinglePagePagedSource
import me.him188.ani.datasources.api.paging.SizedSource
import me.him188.ani.datasources.api.source.ConnectionStatus
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MatchKind
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaMatch
import me.him188.ani.datasources.api.source.MediaSource
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import kotlin.time.Duration.Companion.seconds

/**
 * 配对的设备 [tv] 当数据源: 那台上这一部下好的视频 ([TvDownloads]), 每一集都给。手机、平板连着的电视是它们的数据源,
 * 连过这台电视的安卓手机、平板也是电视的 ([TvRemoteLink.sharers])。
 *
 * 位置是局域网 ([MediaSourceLocation.Lan]), 自动选源排在在线源前面 (见 LocalFileAutoSelect), 所以不能拖住开播:
 * 知道此刻不在的 (关着、没开 Izuko、人在外面) 选源时不等它 ([LanSourceWait.setAway], 平时的来往都算数, 见 [TvRemoteLink.console]);
 * 有一阵没来往的先问一句在不在, 最多等 [KNOCK_TIMEOUT]; 刚试过连不上的 ([JUST_FAILED], 应用在前台时一直在问连着的那台) 直接算查失败。
 *
 * 它不是用户加的数据源, 只在播放时查 ([me.him188.ani.app.domain.media.fetch.MediaSourceManager.playbackInstances]):
 * 不出现在数据源设置里, 不参与下载、订阅与导出。
 */
class TvDownloadsMediaSource(
    private val tv: String,
    name: String,
    /** 不是电视, 是手机或平板 (只差图标) */
    touch: Boolean = false,
    /** 那台不认手上的地址了 */
    private val onRefused: suspend () -> Unit = {},
    private val console: () -> TvRemoteConsole?,
) : MediaSource, SelfLimitedMediaSource {
    override val mediaSourceId: String = TvDownloadedMedia.sourceIdOf(tv)
    override val location: MediaSourceLocation get() = MediaSourceLocation.Lan
    override val kind: MediaSourceKind get() = MediaSourceKind.WEB
    override val info: MediaSourceInfo = MediaSourceInfo(displayName = name, iconResourceId = if (touch) TOUCH_ICON_RESOURCE_ID else ICON_RESOURCE_ID)

    override suspend fun checkConnection(): ConnectionStatus =
        if (console()?.verifyToken() == true) ConnectionStatus.SUCCESS else ConnectionStatus.FAILED

    override suspend fun fetch(query: MediaFetchRequest): SizedSource<MediaMatch> = SinglePagePagedSource {
        val console = console() ?: throw IOException("The device is no longer paired")
        if (console.recentlyUnreachable(JUST_FAILED)) throw IOException("${console.host} was unreachable a moment ago")
        // 选源不等的那些慢一点没关系: 刚从睡眠里醒来的设备回得慢
        val knock = if (LanSourceWait.isAway(mediaSourceId)) FETCH_TIMEOUT else KNOCK_TIMEOUT
        if (!console.isAround(within = JUST_FAILED, timeout = knock)) throw IOException("${console.host} is not around")
        val downloads = console.downloadsOf(query.subjectId, FETCH_TIMEOUT) ?: run {
            onRefused()
            null
        }
        downloads?.files.orEmpty()
            .map { MediaMatch(TvDownloadedMedia.create(tv, it, query), MatchKind.EXACT) }
            .asFlow()
    }

    companion object {
        val FactoryId = FactoryId("izuko-tv")

        /** 界面上画电视图标 (不是图片资源, 也没有网上的图标) */
        const val ICON_RESOURCE_ID = "izuko-tv"

        /** 同上, 画平板图标 */
        const val TOUCH_ICON_RESOURCE_ID = "izuko-touch"

        private val FETCH_TIMEOUT = 3.seconds

        /** 问一句在不在: 在的设备零点几秒就回, 关着的让开播最多晚这么久 (只有这一次, 之后知道它不在) */
        private val KNOCK_TIMEOUT = 1.seconds

        /** 连不上时前台每 3 秒试一次、一次最多 4 秒 (见 [TvRemoteLink.appState]), 比这一轮长一点 */
        internal val JUST_FAILED = 10.seconds
    }
}

/** 占位地址与数据源编号里认这台电视用的: 设备编号, 还没问来时用地址 */
internal val KnownTv.downloadsKey: String get() = tvId.ifEmpty { host }

/** 这台此刻在不在 (不在 = [away]), 选源时等不等它跟着变 */
internal fun KnownTv.notePresence(away: Boolean) = LanSourceWait.setAway(TvDownloadedMedia.sourceIdOf(downloadsKey), away)

/** 能当数据源的设备: 这台连着用的电视与平板 (绑定过的, 只同步的 [KnownTv.syncOnly] 不算), 与把下好的视频给这台的 [TvRemoteLink.sharers] */
private fun downloadDevices(known: List<KnownTv>, sharers: List<KnownTv>): List<KnownTv> =
    (known.filterNot { it.syncOnly } + sharers).distinctBy { it.downloadsKey }

/** 编号是 [key] 的设备此刻的控制台; 已经删掉的为 null */
internal fun TvRemoteLink.downloadsConsole(key: String): TvRemoteConsole? =
    downloadDevices(known.value, sharers.value).firstOrNull { it.downloadsKey == key }?.let { console(it.root) }

/**
 * 能当数据源的设备各一个 [TvDownloadsMediaSource]。启动时等 [TvRemoteLink] 读完存着的设备才有第一个值;
 * 设备多了少了、改了名字才变, 换着用哪台 (排序变)、换了地址不变。
 */
fun TvRemoteLink.downloadSources(): Flow<List<MediaSourceInstance>> =
    combine(loaded, known, sharers) { ready, known, sharers -> if (ready) downloadDevices(known, sharers) else null }
        .filterNotNull()
        .map { devices -> devices.map { DownloadDevice(it.downloadsKey, it.name.ifBlank { it.host }, touch = it.syncOnly) }.sortedBy { it.key } }
        .distinctUntilChanged()
        .map { devices -> devices.map(::instanceOf) }

private data class DownloadDevice(val key: String, val name: String, val touch: Boolean)

private fun TvRemoteLink.instanceOf(device: DownloadDevice): MediaSourceInstance {
    val source = TvDownloadsMediaSource(device.key, device.name, device.touch, onRefused = { forgetSharer(device.key) }) { downloadsConsole(device.key) }
    return MediaSourceInstance(
        instanceId = source.mediaSourceId,
        factoryId = TvDownloadsMediaSource.FactoryId,
        isEnabled = true,
        config = MediaSourceConfig.Default,
        source = source,
    )
}
