/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.mp.KoinPlatform
import java.lang.ref.WeakReference
import kotlin.concurrent.Volatile

/**
 * 安卓平板模式的系统通知 (通知栏、锁屏): 本地通知, 一个渠道「通知」, 高优先级、不出声 —— 弹横幅不响, 同 iOS 那边不带声音的横幅.
 * 电视模式不用它: 电视的系统通知面板不收第三方应用的通知 (见 docs/contributing/code/notices.md 7.1).
 *
 * - 前后台按 Activity 数: 有 Activity 在 RESUMED 算在前台; 小窗播放时 Activity 是 PAUSED, 算不在前台 (同 iOS 的画中画).
 *   最后一个 Activity 暂停后等 [INACTIVE_DELAY] 再算到后台, 应用里换 Activity 的那一下不算.
 * - 点开一条: 拉起应用的启动页, Intent 里带着 [EXTRA_PAYLOAD], 启动页交给 [handleIntent] (冷启动与已在运行都走它).
 * - 权限: 安卓 13 起要运行时权限 POST_NOTIFICATIONS, 经 [PermissionManager] 向在前台的 Activity 要; 更早的系统装好就允许,
 *   用户在系统设置里关了算拒绝 (这时只能去系统设置里开).
 */
object AndroidSystemNotifier : SystemNotifier {
    private const val CHANNEL_ID = "notices"

    /** 一条通知在系统里是 (tag = [SystemNotification.id], id = 这个数) */
    internal const val NOTIFICATION_ID = 1

    private const val EXTRA_PAYLOAD = "izuko.notice.payload"
    private const val EXTRA_TOKEN = "izuko.notice.token"

    private const val PREFS = "system_notices"
    private const val KEY_ASKED = "permission_asked"
    private const val KEY_HANDLED = "handled_tokens"
    private const val KEY_CHANNEL_NAME = "channel_name"
    private const val MAX_HANDLED = 20

    private const val INACTIVE_DELAY = 700L
    private const val STARTUP_GRACE = 5_000L

    private val logger = logger<AndroidSystemNotifier>()

    @Volatile
    private var app: Application? = null

    /** 在前台的那个 Activity (要权限时用) */
    @Volatile
    private var resumedActivity: WeakReference<Activity>? = null

    /** 在 RESUMED 的 Activity 有几个; 只在主线程上动 */
    private var resumedCount = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private val goInactive = Runnable { if (resumedCount == 0) _appActive.value = false }

    private val _appActive = MutableStateFlow(false)
    override val appActive: StateFlow<Boolean> = _appActive.asStateFlow()

    // 冷启动时点开的那条在 TvSystemNotices 接上之前就到了: 留一条给后来的收集者
    private val _opened = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 8)
    override val opened: Flow<String> = _opened.asSharedFlow()

    /** 这个进程里点开过系统通知. 冷启动时为 true = 用户这次打开应用是来看那一条的, 进应用时的弹窗不盖在它上面. */
    val hasOpened: Boolean get() = _opened.replayCache.isNotEmpty()

    /**
     * 开始数前后台. 进程起来时在主线程上调一次 (界面的 Activity 创建时、或常驻服务被系统重启时), 要在 Activity 走到 onResume 之前.
     * [context] 是正在创建的 Activity 时先算在前台 (界面马上就出来; 不然这几百毫秒里算出来的通知会被当成后台新来的发出去),
     * [STARTUP_GRACE] 内没有走到 onResume 再算回后台. 渠道另外建 ([createChannel]): 渠道名要从文案里取.
     */
    fun install(context: Context) {
        if (app != null) return
        val application = context.applicationContext as Application
        app = application
        if (context is Activity) {
            _appActive.value = true
            mainHandler.postDelayed(goInactive, STARTUP_GRACE)
        }
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    resumedCount++
                    resumedActivity = WeakReference(activity)
                    mainHandler.removeCallbacks(goInactive)
                    _appActive.value = true
                }

                override fun onActivityPaused(activity: Activity) {
                    resumedCount = (resumedCount - 1).coerceAtLeast(0)
                    if (resumedActivity?.get() === activity) resumedActivity = null
                    if (resumedCount == 0) mainHandler.postDelayed(goInactive, INACTIVE_DELAY)
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            },
        )
    }

    /** 建 (或改名) 通知渠道: 每次进程起来都建一次, 名字跟着应用语言; 名字记下来, 闹钟拉起的进程里渠道没了时照它补建 (见 [ensureChannel]). */
    fun createChannel(name: String) {
        val context = app ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CHANNEL_NAME, name).apply()
    }

    override suspend fun authorization(): SystemNotificationAuthorization {
        val context = app ?: return SystemNotificationAuthorization.Denied
        val enabled = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPostPermission(context)) {
            val asked = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ASKED, false)
            return if (asked) SystemNotificationAuthorization.Denied else SystemNotificationAuthorization.NotDetermined
        }
        return if (enabled) SystemNotificationAuthorization.Granted else SystemNotificationAuthorization.Denied
    }

    override suspend fun requestAuthorization(): Boolean {
        val context = app ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || hasPostPermission(context)) {
            return authorization() == SystemNotificationAuthorization.Granted
        }
        val activity = resumedActivity?.get() ?: return false
        val permissions = runCatching { KoinPlatform.getKoin().get<PermissionManager>() }.getOrNull() ?: return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ASKED, true).apply()
        // 被拒绝过两次的, 系统不再弹框, 当场回 false
        val granted = withContext(Dispatchers.Main) { permissions.requestNotificationPermission(activity) }
        return granted && authorization() == SystemNotificationAuthorization.Granted
    }

    private fun hasPostPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    override fun post(notification: SystemNotification) {
        post(app ?: return, notification, tag = notification.id)
    }

    /** 渠道还没建 (闹钟拉起的进程没走过界面的启动): 照上次建时的名字补建. */
    internal fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CHANNEL_NAME, null) ?: context.applicationInfo.loadLabel(context.packageManager).toString()
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    /**
     * 发一条, 在系统里是 ([tag], [NOTIFICATION_ID]): 同一个 [tag] 的替换旧的. [extras] 放进通知本身 (系统通知列表里读得回来, 见 AndroidSystemNotificationSchedule).
     * 点开拉起启动页, 带着 [SystemNotification.payload] (见 [handleIntent]).
     */
    internal fun post(context: Context, notification: SystemNotification, tag: String, extras: Bundle? = null) {
        val packages = context.packageManager
        val launch = (packages.getLaunchIntentForPackage(context.packageName) ?: packages.getLeanbackLaunchIntentForPackage(context.packageName))
            ?: return logger.warn { "No launch intent to open system notification ${notification.id}" }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_PAYLOAD, notification.payload)
            .putExtra(EXTRA_TOKEN, notification.id)
        val open = PendingIntent.getActivity(
            context, notification.id.hashCode(), launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context).setPriority(Notification.PRIORITY_HIGH)
        }
        builder.setSmallIcon(R.drawable.ic_system_notification)
            .setContentTitle(notification.title)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
        notification.body?.let { body -> builder.setContentText(body).setStyle(Notification.BigTextStyle().bigText(body)) }
        notification.group?.let { builder.setGroup(it) }
        extras?.let { builder.addExtras(it) }
        runCatching { context.getSystemService(NotificationManager::class.java).notify(tag, NOTIFICATION_ID, builder.build()) }
            .onFailure { logger.warn(it) { "Failed to post system notification ${notification.id}" } }
    }

    override fun remove(ids: Collection<String>) {
        val context = app ?: return
        val manager = context.getSystemService(NotificationManager::class.java)
        ids.forEach { manager.cancel(it, NOTIFICATION_ID) }
    }

    /**
     * 启动页收到的 Intent ([intent]): 是点开系统通知来的就交给 [opened]. Activity 重建时拿到的还是那一个 Intent,
     * 处理过的 (按那条通知的 id) 记在 [context] 的本地记录里, 不再打开第二次.
     */
    fun handleIntent(context: Context, intent: Intent?) {
        val payload = intent?.getStringExtra(EXTRA_PAYLOAD) ?: return
        val token = intent.getStringExtra(EXTRA_TOKEN) ?: payload
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        synchronized(this) {
            val handled = prefs.getString(KEY_HANDLED, null)?.split('\n').orEmpty()
            if (token in handled) return
            prefs.edit().putString(KEY_HANDLED, (handled + token).takeLast(MAX_HANDLED).joinToString("\n")).apply()
        }
        logger.info { "Opened from system notification $token" }
        _opened.tryEmit(payload)
    }
}
