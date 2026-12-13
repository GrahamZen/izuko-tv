/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * 安卓的 [PlatformLanServiceBrowser]: NsdManager 找服务, 找到的逐个解析 (旧系统上同一时刻只能解析一个) 拿 TXT 与地址, 到点停下交出去。
 * 安卓应用启动时装上 (AniApplication)。
 */
class AndroidLanServiceBrowser(context: android.content.Context) : PlatformLanServiceBrowser {
    private val nsd = context.applicationContext.getSystemService(android.content.Context.NSD_SERVICE) as NsdManager
    private val main = Handler(Looper.getMainLooper())

    override fun browse(type: String, timeoutMillis: Long, callback: LanServiceBrowseCallback) {
        main.post { Session(type, timeoutMillis, callback).start() }
    }

    /** 一次查找 (只在主线程上动它的状态)。 */
    private inner class Session(
        private val type: String,
        private val timeoutMillis: Long,
        private val callback: LanServiceBrowseCallback,
    ) {
        private val found = mutableListOf<LanServiceInfo>()
        private val pending = ArrayDeque<NsdServiceInfo>()
        private var resolving = false
        private var discovering = false
        private var done = false

        private val discovery = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {
                main.post {
                    discovering = true
                    // 已经到点交出去了 (开始得比到点还晚): 当场停掉
                    if (done) runCatching { nsd.stopServiceDiscovery(this) }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {}

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                main.post {
                    logger.info { "LAN browse for $type failed to start: $errorCode" }
                    finish()
                }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                main.post {
                    if (done) return@post
                    pending.addLast(serviceInfo)
                    resolveNext()
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
        }

        fun start() {
            try {
                nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, discovery)
            } catch (e: Exception) {
                logger.info { "LAN browse for $type failed: ${e::class.simpleName}: ${e.message}" }
                finish()
                return
            }
            main.postDelayed({ finish() }, timeoutMillis)
        }

        private fun resolveNext() {
            if (done || resolving) return
            val next = pending.removeFirstOrNull() ?: return
            resolving = true
            @Suppress("DEPRECATION") // 新接口 (registerServiceInfoCallback) 要 API 34; 旧接口逐个解析够用
            nsd.resolveService(
                next,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        main.post {
                            resolving = false
                            resolveNext()
                        }
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val txt = serviceInfo.attributes.mapValues { (_, v) -> v?.decodeToString().orEmpty() }
                        @Suppress("DEPRECATION")
                        val info = LanServiceInfo(serviceInfo.host?.hostAddress, serviceInfo.port, txt)
                        main.post {
                            resolving = false
                            if (!done) found += info
                            resolveNext()
                        }
                    }
                },
            )
        }

        private fun finish() {
            if (done) return
            done = true
            if (discovering) runCatching { nsd.stopServiceDiscovery(discovery) }
            logger.info { "LAN browse for $type found ${found.size} service(s)" }
            callback.onFinished(found.toList())
        }
    }

    private companion object {
        private val logger = logger<AndroidLanServiceBrowser>()
    }
}
