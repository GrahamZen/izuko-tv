/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.tvremote.TvRemoteDiscoveryProtocol
import me.him188.ani.app.domain.tvremote.TvSyncLoginResponder
import me.him188.ani.app.domain.tvremote.TvSyncResponder
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.resolve
import org.koin.mp.KoinPlatform
import platform.Foundation.NSNetService
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNotificationName
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIDevice
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.darwin.inet_ntop
import platform.posix.AF_INET
import platform.posix.INET_ADDRSTRLEN
import platform.posix.sockaddr_in
import kotlin.concurrent.Volatile

/** 起给别的设备同步用的小服务 (见 [SyncOnlyServer]) */
fun startIosSyncOnlyServer(dataDir: SystemPath, scope: CoroutineScope) {
    val koin = KoinPlatform.getKoin()
    IosForeground.follow()
    val advertiser = IosServiceAdvertiser()
    SyncOnlyServer(
        SyncOnlyServerConfig(
            stateFile = dataDir.resolve("sync-only-server.json"),
            deviceName = { UIDevice.currentDevice.name },
            lanAddress = ::wifiAddress,
            inForeground = { IosForeground.current },
            advertise = { withContext(Dispatchers.Main) { advertiser.publish(it) } },
        ),
        TvSyncResponder(
            store = { koin.get() },
            items = { koin.get() },
            scope = scope,
            picksHere = { true },
            link = { koin.get() },
            login = TvSyncLoginResponder(account = { koin.get() }),
        ),
        scope,
    ).start()
}

/** 在局域网里登记 (Bonjour); 都在主线程上调 (NSNetService 挂在主线程的 run loop 上). */
private class IosServiceAdvertiser {
    private var service: NSNetService? = null

    /** 应用被挂起过的登记可能已经没了: 每次都重新登记 */
    fun publish(advertisement: SyncOnlyAdvertisement?) {
        service?.stop()
        service = advertisement?.let {
            NSNetService(domain = "", type = TvRemoteDiscoveryProtocol.SERVICE_TYPE + ".", name = it.name, port = it.port).apply {
                setTXTRecordData(NSNetService.dataFromTXTRecordDictionary(it.txt.mapNotNull { (key, value) -> value.utf8()?.let { data -> key to data } }.toMap()))
                publish()
            }
        }
    }

    @OptIn(BetaInteropApi::class)
    private fun String.utf8() = NSString.create(string = this).dataUsingEncoding(NSUTF8StringEncoding)
}

/** 应用在不在前台; 哪个线程都能读 (UIApplication 的只能在主线程上读) */
private object IosForeground {
    @Volatile
    var current = true
        private set

    fun follow() {
        on(UIApplicationDidEnterBackgroundNotification) { current = false }
        on(UIApplicationWillEnterForegroundNotification) { current = true }
    }

    private fun on(name: NSNotificationName, action: () -> Unit) {
        NSNotificationCenter.defaultCenter.addObserverForName(name, null, NSOperationQueue.mainQueue) { _ -> action() }
    }
}

/** Wi-Fi (`en0`; iPad 接了网线的是别的 `en`) 的 IPv4 地址: 不看出站网卡, 开着 VPN 时那是 VPN 的. 没连为 null. */
@OptIn(ExperimentalForeignApi::class)
private fun wifiAddress(): String? = memScoped {
    val list = allocPointerTo<ifaddrs>()
    if (getifaddrs(list.ptr) != 0) return null
    val found = HashMap<String, String>()
    try {
        var next = list.value
        while (next != null) {
            val entry = next.pointed
            val name = entry.ifa_name?.toKString().orEmpty()
            val address = entry.ifa_addr
            if (name.startsWith("en") && address != null && address.pointed.sa_family.toInt() == AF_INET) {
                val text = allocArray<ByteVar>(INET_ADDRSTRLEN)
                val ip = inet_ntop(AF_INET, address.reinterpret<sockaddr_in>().pointed.sin_addr.ptr, text, INET_ADDRSTRLEN.toUInt())?.toKString()
                if (ip != null && !ip.startsWith("169.254.")) found[name] = ip
            }
            next = entry.ifa_next
        }
    } finally {
        freeifaddrs(list.value)
    }
    found["en0"] ?: found.entries.minByOrNull { it.key }?.value
}
