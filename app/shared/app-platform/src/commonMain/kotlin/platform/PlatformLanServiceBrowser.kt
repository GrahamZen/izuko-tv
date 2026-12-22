/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

/**
 * 在局域网里按服务类型找设备 (mDNS / DNS-SD, 同 AirPlay、Chromecast 被发现的方式), 手机找回换了 IP 的电视用
 * (见 app-data 的 TvRemoteRediscovery)。平台各自实现: 安卓是 NsdManager (见 androidMain 的 AndroidLanServiceBrowser, 安卓应用启动时装上),
 * iPhone 是系统的 NWBrowser (Swift 实现, 见 app/ios 的 ContentView.swift, 建界面之前装上)。没装 ([platformLanServiceBrowser] 为 null) 时不找。
 */
interface PlatformLanServiceBrowser {
    /** 找 [type] (如 `_izuko._tcp`) 的服务 [timeoutMillis] 毫秒, 到点 (或出错) 把找到的全交给 [callback], 只交一次。 */
    fun browse(type: String, timeoutMillis: Long, callback: LanServiceBrowseCallback)
}

/** [PlatformLanServiceBrowser.browse] 找完时调 (不叫 lambda: Swift 那边实现接口时好写)。 */
interface LanServiceBrowseCallback {
    fun onFinished(services: List<LanServiceInfo>)

    /** 系统不让这个应用在局域网里找设备 (iPhone、安卓 17 起的「本地网络」权限被拒); 之后照样调 [onFinished] (空列表)。 */
    fun onLocalNetworkDenied() {}
}

/**
 * 找到的一个服务: [txt] 是它的 TXT 记录 (键值都是字符串); [host] / [port] 是解析出来的地址 (平台给得出时才有, 没有是 null / 0,
 * 这时看 TXT 里服务自己写的地址)。
 */
data class LanServiceInfo(
    val host: String?,
    val port: Int,
    val txt: Map<String, String>,
)

/** 当前平台的查找, 没有时 null (见 [PlatformLanServiceBrowser])。 */
var platformLanServiceBrowser: PlatformLanServiceBrowser? = null
