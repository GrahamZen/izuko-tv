/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */


package me.him188.ani.app.domain.media.download.supervisor

import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * 建下载时报的挡, 按受影响的那一类记 (键见 [scopeOf]): BT 服务连不上只挡 BT, 网盘没登录、空间满只挡那一个网盘,
 * 缓存位置用不了、空间不够挡全部. 挡着的那一类先不建, 别的照常建; 每 [RETRY] 放一条过去再试, 建成了那一类就不挡了.
 * BT 服务连上时 BT 那一类当场不挡 ([serviceConnected]), 不等到点再试.
 */
internal object CreateHolds {
    val RETRY: Duration = 10.minutes

    private const val ALL = "all"
    private const val TORRENT = "bt"

    /** [hold] 挡的是哪一类 (建 [media] 时报的) */
    fun scopeOf(hold: DeviceHold, media: Media): String = when (hold) {
        DeviceHold.BT_SERVICE -> TORRENT
        DeviceHold.DRIVE_LOGIN, DeviceHold.DRIVE_SPACE -> "source:${media.mediaSourceId}"
        DeviceHold.STORAGE, DeviceHold.LOW_SPACE -> ALL
    }

    /** [media] 属于的几类 */
    private fun scopesOf(media: Media): List<String> = scopesOf(media.mediaSourceId, media.kind == MediaSourceKind.BitTorrent)

    /** 源 [mediaSourceId] ([bt] = BT 的) 上的下载属于的几类 */
    private fun scopesOf(mediaSourceId: String, bt: Boolean): List<String> = listOfNotNull(ALL, TORRENT.takeIf { bt }, "source:$mediaSourceId")

    /** 此刻挡着源 [mediaSourceId] ([bt] = BT 的) 上新下载的那几样 (还没到再试的时刻); 别的源、别的类的挡不算 */
    fun heldForSource(holds: Map<String, CreateHold>, mediaSourceId: String, bt: Boolean, now: Long): List<CreateHold> =
        scopesOf(mediaSourceId, bt).mapNotNull { scope -> holds[scope]?.takeIf { now < it.retryAtMillis } }

    /** 建时报的 [holds] 加上整机此刻挡着的 [device] (挡全部, 一直挡到它不挡) */
    fun withDevice(holds: Map<String, CreateHold>, device: DeviceHold?, now: Long): Map<String, CreateHold> =
        if (device == null) holds else holds + (ALL to CreateHold(device, holds[ALL]?.sinceMillis ?: now, Long.MAX_VALUE))

    /** 此刻挡着 [media] 的那一个 (还没到再试的时刻); 不挡为 null */
    fun heldFor(holds: Map<String, CreateHold>, media: Media, now: Long): CreateHold? =
        scopesOf(media).firstNotNullOfOrNull { scope -> holds[scope]?.takeIf { now < it.retryAtMillis } }

    /** 建 [media] 时被 [hold] 挡了: 记下, [RETRY] 后再试; 同一个挡接着挡着的 (上一次到点再试又挡了) 起点不变 */
    fun held(holds: Map<String, CreateHold>, media: Media, hold: DeviceHold, now: Long): Map<String, CreateHold> {
        val scope = scopeOf(hold, media)
        val retry = RETRY.inWholeMilliseconds
        val since = holds[scope]?.takeIf { it.hold == hold && now <= it.retryAtMillis + retry }?.sinceMillis ?: now
        return holds + (scope to CreateHold(hold, since, now + retry))
    }

    /** BT 服务连上了: 因 BT 服务连不上挡着的 BT 那一类不挡了 */
    fun serviceConnected(holds: Map<String, CreateHold>): Map<String, CreateHold> =
        if (holds[TORRENT]?.hold == DeviceHold.BT_SERVICE) holds - TORRENT else holds

    /** 建成了 [media]: 它属于的那几类都不挡了 */
    fun created(holds: Map<String, CreateHold>, media: Media): Map<String, CreateHold> = holds - scopesOf(media).toSet()

    /** 还挡着的里最早挡上的那一个 (给界面); 没有为 null */
    fun shown(holds: Map<String, CreateHold>, now: Long): CreateHold? =
        holds.values.filter { now < it.retryAtMillis }.minByOrNull { it.sinceMillis }

    /** 下一次放一条过去再试的时刻; 没有挡着的为 null */
    fun nextRetryAt(holds: Map<String, CreateHold>, now: Long): Long? = holds.values.map { it.retryAtMillis }.filter { it > now }.minOrNull()
}
