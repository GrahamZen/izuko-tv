/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.download.CopyFileState
import me.him188.ani.app.domain.media.download.copyFileStateOf
import me.him188.ani.app.domain.media.download.isSameResource
import me.him188.ani.app.domain.media.selection.torrentHashOf

/** 一份下载是谁要的 (见 [DownloadSupervisor]) */
@Serializable
sealed interface DownloadOwner {
    /**
     * 订阅为作品 [subjectId] 建的. [subscribedAtMillis] 是那一次订阅订上的时刻: 取消再订是新的一次, 旧的那几份不算它的.
     */
    @Serializable
    @SerialName("subscription")
    data class Subscription(val subjectId: Int, val subscribedAtMillis: Long) : DownloadOwner

    /** 没记归属的: 用户自己建的、播放时自动缓存的 */
    @Serializable
    @SerialName("other")
    data object Other : DownloadOwner
}

/** 一份下载在不在: 「没了」「一时读不到」「刚建还没落盘」分开 */
enum class Presence {
    /** 在下载列表里, 读得到 */
    PRESENT,

    /** 所在的盘没接上、在搬、没权限、刚接回来在恢复; 或者下载列表里一时没有而持久记录还在 (BT 还没恢复、片库还在扫; 谁建的都算). 不算删了 */
    UNREADABLE,

    /** 刚建 ([DownloadProblems.SETTLE] 内), 记录还在异步写, 下载列表里还没有 */
    PENDING,

    /** 下载列表里没有, 持久记录也没了 (在下载管理里删的、看过后删缓存的) */
    GONE,
}

/** 一份下载出的问题; [sinceMillis] 是那个情形从几点开始的 (等种子信息从哪一刻等起、进度从哪一刻没动、从哪一刻看到报失败) */
sealed interface DownloadProblem {
    val sinceMillis: Long

    /** BT 等了 [DownloadProblems.NO_TORRENT_INFO_AFTER] 还拿不到种子信息 */
    data class NoTorrentInfo(override val sinceMillis: Long) : DownloadProblem

    /**
     * 应用开着时进度连着没动够久 (见 [DownloadProblems.problemOf]). [settingHours] = 订阅建的 BT 照订阅设置判的门槛 (小时; 见
     * [DownloadRequestPolicy.btStalledAfter]); 别的 (手动下载、播放时缓存的 BT 照 [DownloadProblems.STALLED_AFTER_BT], 网盘与在线照
     * [DownloadProblems.STALLED_AFTER_OTHER]) 为 null
     */
    data class Stalled(override val sinceMillis: Long, val settingHours: Int? = null) : DownloadProblem

    /** 缓存层报下载失败; [episodeMissing] = 因为 BT 种子里没有这一集的文件 (见 DownloadSnapshot.episodeMissing) */
    data class Failed(override val sinceMillis: Long, val episodeMissing: Boolean = false) : DownloadProblem
}

/**
 * 下载监督看到的一份下载.
 *
 * @property subjectId 缓存记的条目; 记的不是数字时为 null
 * @property episodeId 缓存记的剧集; 记的不是数字时为 null
 * @property slotKey 名额键: 同一个种子的几集是同一个 (同时下几集按它数), 别的是这一份自己
 * @property createdAtMillis 归属记下的时刻 (监督建的才有)
 * @property generation 哪一回请求建的 (见 [RequestStatus.generation]); 不是监督建的为 null
 * @property finished 下好了. 读不到的那一份 (盘没接上) 照知道的: 监督建的看记着的下好时刻, 别的看这个进程里见过它下完; 都不知道为 false
 * @property finishedAtMillis 下好的时刻: 监督建的那份记着的 (存着, 重启后还在), 或这个进程里看着它下完的时刻; 没下完、
 *   下完的时刻不知道 (别处下好的、这个进程起来时就已经下好而没记过的) 为 null
 * @property restoring 下载列表里还没有、所在的存储启动时还在从记录里恢复 (BT 要等服务连上; [presence] 照旧是 [Presence.UNREADABLE]):
 *   不是读不到 (盘拔着), 照旧占名额
 * @property picked 建它的那条请求是用户亲手挑的 (见 [DownloadRequest.picked]); 不是监督建的为 false
 * @property pausedByUser 用户暂停着 (缓存页里按的暂停; 因空间停着的是 [pausedForSpace], 给播放让路的不算暂停): 不占名额
 * @property uncertain 此刻说不准它有没有问题 ([problem] 为 null 只是看不出来, 见 [DownloadProblems.uncertain]): BT 服务没连上、读不到统计、
 *   进度还没读到可信的 (重启后、BT 刚连上)、BT 在重新拿种子信息, 或没在下 (暂停着、因空间停着). 要的人此刻什么都不判, 读到了再照 [problem]
 * @property lineageKey 建它的那条请求从哪一路下的 (见 [DownloadRequest.lineageKey]); 不是监督建的、不知道的为 null
 * @property borrowedSlot 建它时名额满着、借了它接替的那一份的名额 (那一份的名额键, 见 [DownloadQueue.Admission]); 没借的、不是监督建的为 null
 * @property key 那一份的完整身份 (展示用的 [cacheId] 撞了的两份各是各的; 删照它认); 不知道为 null
 * @property torrentHash 那一份的种子 ([torrentHashOf] 认那条资源): 别的站列出的同一个种子编号不同, 照它认是不是同一条资源 (见 [isSameResource]);
 *   认不出种子的 (在线、网盘) 为 null
 * @property file 这一份此刻取的种子里的文件与它下完没有 (见 [copyFileStateOf]): 只给这一集有钉了文件的请求 ([DownloadRequest.fileInTorrent]) 的那几份填
 *   (谁的都算, 含手动缓存), 别的与认不出的为 null. 订阅照它判钉了文件的请求到手没有
 */
data class SupervisedDownload(
    val cacheId: String,
    val owner: DownloadOwner,
    val subjectId: Int?,
    val episodeId: Int?,
    val mediaId: String,
    val slotKey: String,
    val presence: Presence,
    val progress: Float,
    val totalBytes: Long,
    val finished: Boolean,
    val awaitingTorrentInfo: Boolean,
    val pausedForSpace: Boolean,
    val problem: DownloadProblem?,
    val createdAtMillis: Long?,
    val generation: Long? = null,
    val finishedAtMillis: Long? = null,
    val uncertain: Boolean = false,
    val lineageKey: String? = null,
    val pausedByUser: Boolean = false,
    val restoring: Boolean = false,
    val picked: Boolean = false,
    val borrowedSlot: String? = null,
    val key: MediaCacheKey? = null,
    val torrentHash: String? = null,
    val file: CopyFileState? = null,
)

/** 整机挡着新下载的原因 */
enum class DeviceHold {
    /** 设置里选的缓存位置用不了 (外接盘没接上、只读、FAT32) */
    STORAGE,

    /** 新缓存要放的位置空间不够 (见 DownloadSpaceGuard.LOW_SPACE_BYTES) */
    LOW_SPACE,

    /** 要建 BT 下载, BT 服务连不上 */
    BT_SERVICE,

    /** 要建网盘下载, 网盘没登录或登录过期 */
    DRIVE_LOGIN,

    /** 要建网盘下载, 网盘空间满了 */
    DRIVE_SPACE,
}
