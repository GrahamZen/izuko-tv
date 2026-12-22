/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import java.lang.ref.WeakReference

/**
 * 安卓 17 起的「本地网络」权限 (ACCESS_LOCAL_NETWORK): 编译目标 37 起系统默认拦着应用连局域网, 手机连电视、在局域网里找电视、
 * 局域网里的媒体库 (Emby / Jellyfin、WebDAV) 都要它。没有它时用 NsdManager 找电视, 系统每找一次就弹一个「选择要连接的设备」的框
 * (只给选中那一台的权限), 所以拿到权限之前不找 (见 AndroidLanServiceBrowser 的门)。安卓 16 及更早没有这项权限, 一律当允许。
 *
 * - [ensureGranted]: 要在局域网里找电视、发往局域网的请求 (见 utils 的 LocalNetworkGate) 之前调: 有权限就 true; 没有就向前台的 Activity
 *   要一次 (系统的权限框), 每个进程最多问一次, 之后直接当被拒 (界面上说去设置里打开); 应用不在前台时不问 (下次在前台再问);
 * - [checkDenied]: 连不上电视时分清是不是被这项权限拦着 (直接看权限, 不用试连), 见 TvRemoteLink.checkLocalNetwork;
 * - [openSettings]: 打开系统设置里这个应用那一页 (权限在里面)。
 *
 * 安卓应用启动时装上 ([install], 见 AniApplication), 同时成为 [platformLocalNetworkAccess]。
 */
object AndroidLocalNetworkAccess : PlatformLocalNetworkAccess {
    private val logger = logger<AndroidLocalNetworkAccess>()

    private const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    /** 安卓 17 起有这项权限 */
    private const val SINCE_SDK = 37

    private var app: Application? = null

    @Volatile
    private var resumed: WeakReference<Activity>? = null

    private val asking = Mutex()

    @Volatile
    private var asked = false

    fun install(application: Application) {
        app = application
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    resumed = WeakReference(activity)
                }

                override fun onActivityPaused(activity: Activity) {
                    if (resumed?.get() === activity) resumed = null
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            },
        )
        platformLocalNetworkAccess = this
    }

    /** 见过有权限: 之后不再问系统 (每个发往局域网的请求都会来问; 权限被收回时系统会结束这个进程) */
    @Volatile
    private var knownGranted = false

    /** 此刻有权限 (安卓 16 及更早一律有) */
    fun granted(): Boolean {
        if (knownGranted || Build.VERSION.SDK_INT < SINCE_SDK) return true
        val context = app ?: return true
        return (context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED).also { if (it) knownGranted = true }
    }

    /** 见类说明; 同时来要的等同一次 */
    suspend fun ensureGranted(): Boolean {
        if (granted()) return true
        return asking.withLock {
            if (granted()) return@withLock true
            if (asked) return@withLock false
            val activity = resumed?.get() as? AniComponentActivity ?: return@withLock false
            asked = true
            // 被拒绝过两次的, 系统不再弹框, 当场回 false
            val result = withContext(Dispatchers.Main) { activity.requestPermission(PERMISSION) }
            logger.info { "Local network permission ${if (result) "granted" else "denied"}" }
            result
        }
    }

    override fun checkDenied(host: String, port: Int, timeoutMillis: Long, callback: LocalNetworkCheckCallback) {
        callback.onResult(!granted())
    }

    override fun openSettings() {
        val context = app ?: return
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
