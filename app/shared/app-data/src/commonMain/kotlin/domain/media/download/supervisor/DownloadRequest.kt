/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.Serializable
import me.him188.ani.datasources.api.Media
import me.him188.ani.utils.httpdownloader.DownloadRejection
import kotlin.time.Duration

/**
 * 一条下载请求: [owner] 要作品 [subjectId] 的第 [episodeId] 集照 [media] 下 (见 [DownloadSupervisor.submit]). 一个人一集至多一条, 新交的顶替旧的.
 *
 * @property fileInTorrent 指定的文件: 种子里的完整路径 (含文件夹, 同 TorrentFileEntry.pathInTorrent), 建缓存时照它取种子里的那个文件
 *   (不在这个种子里时照引擎平常的挑法); 不指定为 null
 * @property handsOver 接替 (产品设计 J6.1 / J6.2 / J6.5: 照版本取的、替你挑的停滞了, 记了失效, 找到了这一条): 停滞的那几份 (cacheId) 在这一条的
 *   那一份建起来以前接着下 (照占名额), 建起来以后停下删掉; 这一条建不成、被撤回时都留着 (下好了照常交付)
 * @property picked 用户亲手挑的那一条 (回执与日志照它说; 建的那一份记着它, 见 [SupervisedDownload.picked])
 * @property webView 建的时候要起网页内核 (开页要过网页内核才拿得到地址): 同一时刻至多建一份, 播放页在眼前时先不建
 * @property lineageKey 这一条是从哪一路下的 (版本的键; 订阅用的那一路上查到的那一条, 或你挑的、替你挑的那一条认出的那一路): 建的那一份记着它
 *   ([SupervisedDownload.lineageKey]), 换了版本、重启以后照它说那一份是哪一路的. 认不出的、不是订阅的为 null
 * @property requestId 要的人那一头这一次请求的编号 (订阅的当前请求, 产品设计 7.1b): 编号变了, 同一条资源也算新的一回 (建不成的次数从头数); 不分的为 0
 */
@Serializable
data class DownloadRequest(
    val owner: DownloadOwner,
    val subjectId: Int,
    val episodeId: Int,
    val media: Media,
    val fileInTorrent: String? = null,
    val handsOver: Set<String> = emptySet(),
    val picked: Boolean = false,
    val webView: Boolean = false,
    val lineageKey: String? = null,
    val requestId: Long = 0,
)

/**
 * 一条请求此刻的样子 (见 [DownloadSupervisor.requests]).
 *
 * @property generation 这一条是第几回交的 (换了资源、用户重挑是新的一回): 它建的那一份记着同一个数
 * @property cacheId 这一回建的那一份; 还没建为 null
 * @property attempts 这一回连着建不成的次数 (够了 [DownloadProblems.CREATE_ATTEMPTS] 次不再建, 等要的人换一条)
 * @property lastFailure 最近一次建不成的原因
 * @property hold 此刻挡着它的设备、账号的事; 不挡为 null
 * @property copyGone 这一回建的那一份没了 (删掉的、不在了的都算; 盘拔了、读不到的不算): 不再建, 删的人不要它了
 * @property rejection 最近一次建不成时视频地址那边明确拒绝的原因 (地区、权限、链接失效、证书, 见 [DownloadRejection]); 别的为 null.
 *   被拒的先马上换新地址再建一次, 新地址还被拒就算建不成 ([createFailed])
 * @property submittedAtMillis 这一回交来的时刻
 */
data class RequestStatus(
    val request: DownloadRequest,
    val generation: Long,
    val cacheId: String?,
    val attempts: Int,
    val lastFailure: String?,
    val hold: DeviceHold?,
    val copyGone: Boolean,
    val rejection: DownloadRejection? = null,
    val submittedAtMillis: Long = 0,
) {
    val owner: DownloadOwner get() = request.owner
    val episodeId: Int get() = request.episodeId
    val mediaId: String get() = request.media.mediaId

    /** 建不成够了次数 */
    val createFailed: Boolean get() = attempts >= DownloadProblems.CREATE_ATTEMPTS
}

/** 停或删一份 (下载那边办 [DownloadSupervisor.cancel]、[DownloadSupervisor.delete] 时) 怎样了 */
internal enum class CancelOutcome {
    /** 停下、删掉了 */
    CANCELLED,

    /** 已经下完了: 留着, 没取消 */
    FINISHED_KEPT,

    /** 已经不在了 */
    GONE,

    /** 删不成 (BT 服务没连上、记录还没恢复) */
    FAILED,

    /** 认不清是哪一份 (展示用的 id 撞了, 又没有记着的完整键): 没删, 不再办 */
    AMBIGUOUS,
}

/** 建下载时报的一个挡 ([hold]): 从 [sinceMillis] 起挡着, 到 [retryAtMillis] 放一条过去再试 */
data class CreateHold(val hold: DeviceHold, val sinceMillis: Long, val retryAtMillis: Long)

/**
 * 要下载的人给的排队规矩 (订阅给): [Subscription][DownloadOwner.Subscription] 的请求里网盘与在线同时至多下几集 ([maxActiveOthers]), 此刻暂不暂停 ([paused]: 订阅关着),
 * 它建的 BT 多久没进度算卡住 ([btStalledAfter]; null = 不限, 一直等; 见 [DownloadProblems.problemOf]). BT 照种子数, 至多 [DownloadQueue.MAX_ACTIVE_TORRENTS] 个.
 */
class DownloadRequestPolicy(
    val maxActiveOthers: Flow<Int> = flowOf(DEFAULT_MAX_ACTIVE_OTHERS),
    val paused: Flow<Boolean> = flowOf(false),
    val btStalledAfter: Flow<Duration?> = flowOf(DownloadProblems.STALLED_AFTER_BT),
) {
    companion object {
        const val DEFAULT_MAX_ACTIVE_OTHERS = 2
    }
}
