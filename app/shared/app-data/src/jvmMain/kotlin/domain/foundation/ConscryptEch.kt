/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * 加密直连 ([ConscryptEchTransport]) 里用到 Conscrypt 的几处. 安卓用 conscrypt-android, 电脑版用 conscrypt-openjdk:
 * 接口一样, 但是两个包, 各平台一份.
 */
internal expect object ConscryptEch {
    /** 包里带了这个平台的 Conscrypt 原生库 (只看带没带, 不加载). */
    val bundled: Boolean

    /**
     * 加载原生库, 建一个**要求** ECH 的 TLS 套接字工厂, 证书交给 [trustManager] 按真实域名校验. 加载不了时抛出.
     *
     * 要求而不是「能用就用」: 配置被拒时握手失败 (换配置再试, 见 [ConscryptEchTransport.recover]), 不会退回明文的域名.
     */
    fun socketFactory(trustManager: X509TrustManager): SSLSocketFactory

    /** 给这条连接设上 ECH 配置. */
    fun setEchConfigList(socket: SSLSocket, config: ByteArray)

    /**
     * 给这条连接设上 ALPN (握手时谈 [protocols] 里的协议), OkHttp 自己设不上的平台才要.
     * 不设时 Cloudflare 只回 HTTP/1.1, 同一站的请求合不到一条 HTTP/2 连接上.
     */
    fun setApplicationProtocols(socket: SSLSocket, protocols: Array<String>)
}
