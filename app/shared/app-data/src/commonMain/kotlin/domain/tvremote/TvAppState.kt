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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * 电视上的 Izuko 此刻的样子: 网页控制台轮询的 `api/notice` 里那几项 (各版电视都有), 手机照它画「不在前台」那一条与二维码横幅.
 *
 * @property away 电视上没在显示 Izuko (屏保 / 别的应用 / 电视休眠)
 * @property frontOn 电视上开了「从手机打开 Izuko」
 * @property frontGranted 电视上 Izuko 有「显示在其他应用的上层」的授权 (安卓 10 以前不用授权, 恒为 true)
 * @property launchDialog 电视上启动时弹的控制台二维码弹窗还开着
 * @property cachePending 不在前台时有没下完的 BT 缓存停着 (BT 服务只在 Izuko 前台时起)
 * @property bgRestricted 电视系统限制了 Izuko 后台运行 (离开 Izuko 约 1 分钟后缓存就停)
 */
data class TvAppState(
    val away: Boolean,
    val frontOn: Boolean,
    val frontGranted: Boolean,
    val launchDialog: Boolean,
    val cachePending: Boolean,
    val bgRestricted: Boolean,
    /** 电视播放记录变到哪 (电视的钟, 见 TvSyncData 的 historyMarker); 旧版电视不给时 0 */
    val historyAt: Long = 0,
    /** 电视上观看数据以外的同步内容变到哪 (电视的钟, 见 TvSyncItems.changedAt); 旧版电视没有这些内容, 不给, 为 null */
    val itemsAt: Long? = null,
    /** 电视通知列表的标记: 变了 = 列表 (含看没看过) 变了, 见 [TvRemoteNotices]; 电视不给通知时 null */
    val noticesMarker: String? = null,
    /** 电视此刻是哪个用户 (电视上用户档的编号): 通知是按人的, 换了人就是另一份 */
    val user: String? = null,
    /** 对面是手机或平板: 它认不认得这台 (见 [TvPeers]); 电视与旧版本不说, 为 null */
    val peer: TvPeerState? = null,
) {
    /** 「打开 Izuko」那颗按钮此刻做什么 (同网页控制台「不在前台」那一条的三态). */
    val frontAction: TvFrontAction
        get() = when {
            frontOn && frontGranted -> TvFrontAction.Open
            frontOn -> TvFrontAction.HowToGrant
            else -> TvFrontAction.Enable
        }

    companion object {
        fun parse(json: JsonObject): TvAppState {
            fun flag(key: String) = (json[key] as? JsonPrimitive)?.booleanOrNull == true
            return TvAppState(
                away = flag("away"),
                frontOn = flag("frontOn"),
                frontGranted = flag("frontGranted"),
                launchDialog = flag("launchDialog"),
                cachePending = flag("cachePending"),
                bgRestricted = flag("bgRestricted"),
                historyAt = (json["historyAt"] as? JsonPrimitive)?.longOrNull ?: 0L,
                itemsAt = (json["itemsAt"] as? JsonPrimitive)?.longOrNull,
                // 旧版电视没有标记: 拿这一段本身 (没看过的条数与最新几条) 当标记
                noticesMarker = (json["notices"] as? JsonObject)?.let { notices ->
                    (notices["rev"] as? JsonPrimitive)?.contentOrNull ?: notices.toString()
                },
                user = (json["user"] as? JsonPrimitive)?.contentOrNull,
                peer = TvPeerState.ofCode((json[TvPeers.KEY_PEER] as? JsonPrimitive)?.contentOrNull),
            )
        }
    }
}

/** 「打开 Izuko」的三态, 见 [TvAppState.frontAction]. */
enum class TvFrontAction {
    /** 开了也授了权: 直接切过去 (`api/tv/front`) */
    Open,

    /** 开了没授权: 说怎么在电视上授权 */
    HowToGrant,

    /** 没开: 先问要不要开, 开了能切就切, 不能就说下一步 */
    Enable,
}

/**
 * 电视上启动时的二维码弹窗还开着时, 这台手机怎么办 (同网页控制台那条里的「以后」, 记在手机上):
 * [Ask] 底栏上方浮一条横幅问 (默认); [Auto] 自动替电视关掉; [Keep] 不提醒, 留给遥控器关.
 */
@Serializable
enum class TvLaunchQrMode { Ask, Auto, Keep }
