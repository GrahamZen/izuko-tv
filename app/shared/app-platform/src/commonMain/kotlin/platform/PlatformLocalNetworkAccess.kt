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
 * 系统有没有拦着这个应用连局域网里的设备: iOS 与安卓 17 起的「本地网络」权限 (没有它时连电视的请求一律失败, 看起来与电视关着一样)。
 * 手机连不上电视时用它分清这两种, 被拦着时界面上说去设置里打开 (见 app-data 的 TvRemoteLink.localNetworkDenied)。
 * iPhone / iPad 是 Swift 实现 (见 app/ios 的 ContentView.swift, 建界面之前装上), 安卓是 application 的 AndroidLocalNetworkAccess
 * (安卓应用启动时装上; 安卓 16 及更早没有这项权限, 一律算没拦); 电脑版不装 ([platformLocalNetworkAccess] 为 null)。
 */
interface PlatformLocalNetworkAccess {
    /**
     * 试连 [host]:[port] 一次, 看系统是不是因为「本地网络」权限拦着: 拦着交 true; 连上了、被对方拒绝、到 [timeoutMillis] 毫秒还说不准都交 false。
     * 结果交给 [callback], 只交一次。
     */
    fun checkDenied(host: String, port: Int, timeoutMillis: Long, callback: LocalNetworkCheckCallback)

    /** 打开系统设置里这个应用的那一页 (「本地网络」开关在那里)。 */
    fun openSettings()
}

/** [PlatformLocalNetworkAccess.checkDenied] 有结果时调 (不叫 lambda: Swift 那边实现接口时好写)。 */
interface LocalNetworkCheckCallback {
    fun onResult(denied: Boolean)
}

/** 当前平台的「本地网络」权限查询, 没有这一项权限的平台为 null (见 [PlatformLocalNetworkAccess])。 */
var platformLocalNetworkAccess: PlatformLocalNetworkAccess? = null
