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

    /** 所在的盘没接上、在搬、没权限、刚接回来在恢复; 或者下载列表里一时没有而持久记录还在 (BT 还没恢复). 不算删了 */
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

    /** 进度没动够久 (BT [DownloadProblems.STALLED_AFTER_BT], 其余 [DownloadProblems.STALLED_AFTER_OTHER]) */
    data class Stalled(override val sinceMillis: Long) : DownloadProblem

    /** 缓存层报下载失败 */
    data class Failed(override val sinceMillis: Long) : DownloadProblem
}

/**
 * 下载监督看到的一份下载.
 *
 * @property subjectId 缓存记的条目; 记的不是数字时为 null
 * @property episodeId 缓存记的剧集; 记的不是数字时为 null
 * @property slotKey 名额键: 同一个种子的几集是同一个 (同时下几集按它数), 别的是这一份自己
 * @property createdAtMillis 归属记下的时刻 (监督建的才有)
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

/** [DownloadSupervisor.ensure] 的结果 */
sealed interface EnsureResult {
    /** 建好了 */
    data class Created(val cacheId: String) : EnsureResult

    /** 这一集这一条资源已经有一份 ([owner] 可能是 [DownloadOwner.Other]: 用户自己建的, 不是要的人的) */
    data class Exists(val cacheId: String, val owner: DownloadOwner) : EnsureResult

    /** 设备挡着, 只是先不建, 不算这条资源下不成 */
    data class Held(val hold: DeviceHold) : EnsureResult

    /** 这条资源建不成; [attempts] 是同一个人、同一集、同一条资源连着建不成的次数 */
    data class Failed(val reason: String, val attempts: Int) : EnsureResult
}
