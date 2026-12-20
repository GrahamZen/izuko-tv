/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.ktor

import io.ktor.client.HttpClientConfig

/**
 * 让 [getPlatformKtorEngine] 引擎只用 HTTP/1.1: 同时发出的请求各占一条连接, 不在一条 HTTP/2 连接上多路复用.
 * 服务器按连接限速时 (网盘的下载节点) 要这样, 同时下几段才真的快几倍; 多路复用的话几段挤在一条连接里, 总共还是一条的速度.
 * 使用其他引擎时不做任何设置.
 */
expect fun HttpClientConfig<*>.engineHttp1Only()

/**
 * [engineHttp1Only] 在这个平台上管不管用. 不管用时 (iOS 的 NSURLSession 自己协商协议, 没有只用 HTTP/1.1 的开关)
 * 一个 client 同时发出的请求照样会被挤进一条 HTTP/2 连接; 要各占一条连接只能每路用一个独立的 client (各自一个会话).
 */
expect val engineHttp1OnlyTakesEffect: Boolean
