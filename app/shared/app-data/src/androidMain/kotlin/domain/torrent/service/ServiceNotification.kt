/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.Service.NOTIFICATION_SERVICE
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Parcelable
import androidx.annotation.RequiresApi
import kotlinx.parcelize.Parcelize
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/**
 * @param notificationId must differ per service: notification ids are scoped to the package, not to
 * the process, so two services sharing one id would overwrite each other's notification.
 * @param buildStopServiceIntent a factory rather than a ready [PendingIntent] because a [Service]
 * creates this helper in a field initializer, before its base context is attached.
 */
// 只在 :torrent_service 进程里使用, 而该进程只在 API 27+ 上启动 (见 AndroidModules.supportsTorrentServiceProcess).
@RequiresApi(Build.VERSION_CODES.O)
class ServiceNotification(
    private val context: Context,
    private val notificationId: Int = TORRENT_NOTIFICATION_ID,
    private val channelId: String = TORRENT_NOTIFICATION_CHANNEL_ID,
    private val buildStopServiceIntent: (Context) -> Intent = { ctx ->
        Intent(ctx, AniTorrentService.actualServiceClass)
            .apply {
                putExtra(AniTorrentService.INTENT_STOP_EXTRA, true)
                // 应用自己不用服务时发的停止不带它, 见 TorrentServiceUserStop
                putExtra(AniTorrentService.INTENT_STOP_BY_USER_EXTRA, true)
            }
    },
) {
    private val notificationService by lazy { context.getSystemService(NOTIFICATION_SERVICE) as NotificationManager }

    var notificationAppearance = defaultNotificationAppearance
        private set
    private var notificationOpenActivityIntent: Intent? = null
    private val stopServiceIntent by lazy {
        PendingIntent.getService(
            context, notificationId,
            buildStopServiceIntent(context),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private val notificationChannel by lazy {
        notificationService.getNotificationChannel(channelId)
            ?: NotificationChannel(
                channelId,
                notificationAppearance.name,
                NotificationManager.IMPORTANCE_LOW,
            )
                .apply { lockscreenVisibility = Notification.VISIBILITY_PUBLIC }
                .also { notificationService.createNotificationChannel(it) }
    }

    /**
     * For services that know their own appearance and therefore do not carry it through an [Intent].
     */
    fun setAppearance(appearance: NotificationAppearance, openActivityIntent: Intent?) {
        notificationAppearance = appearance
        notificationOpenActivityIntent = openActivityIntent
    }

    fun parseNotificationStrategyFromIntent(intent: Intent?) {
        // parse notification appearance first if present
        val appearance = intent?.getParcelable<NotificationAppearance>("notification_appearance")
        if (appearance != null) {
            notificationAppearance = appearance
            return
        }

        val name = intent.getStringOrDefault("app_name") {
            defaultNotificationAppearance.name
        }
        // TODO
        val titleIdle = "BT 下载服务正在运行"/*intent.getStringOrDefault("app_service_title_text_idle") {
            defaultNotificationAppearance.titleIdle
        }*/
        val titleWorking = intent.getStringOrDefault("app_service_title_text_working") {
            defaultNotificationAppearance.titleWorking
        }
        val content = intent.getStringOrDefault("app_service_content_text") {
            defaultNotificationAppearance.content
        }
        val stopActionText = intent.getStringOrDefault("app_service_stop_text") {
            defaultNotificationAppearance.stopActionText
        }
        val icon = (intent?.getIntExtra("app_icon", -1) ?: -1)
            .let { if (it == -1) defaultNotificationAppearance.icon else Icon.createWithResource(context, it) }
        notificationOpenActivityIntent = intent?.getParcelable<Intent>("open_activity_intent")

        notificationAppearance = NotificationAppearance(
            name = name,
            titleIdle = titleIdle,
            titleWorking = titleWorking,
            content = content,
            stopActionText = stopActionText,
            icon = icon,
        )
    }

    /**
     * create notification with initial state idle.
     *
     * 同 id 的通知已经在了也照样 [Service.startForeground] (沿用它现在的内容): 它可能是上一个服务实例停掉时
     * [updateNotification] 补发的普通通知 —— 系统撤掉前台通知以后再更新同 id, 新通知不带前台标记, 进程退了也一直在.
     * 见到它就跳过的话, 服务只是普通后台服务, 应用进后台约 1 分钟就被系统停掉 (`Stopping service due to app idle`).
     */
    fun createNotification(service: Service): Boolean {
        val notification = notificationService.activeNotifications.find { it.id == notificationId }?.notification
            ?: buildNotification(
                notificationAppearance,
                NotificationDisplayStrategy.Idle(0.bytes, 0.bytes),
            )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                service.startForeground(notificationId, notification)
                return true
            } catch (e: ForegroundServiceStartNotAllowedException) {
                // Android 15 limitation: https://developer.android.com/about/versions/15/behavior-changes-15#datasync-timeout
                logger.warn { "Foreground service start not allowed (possibly due to system limitations): $e" } // we intend to only log exception messages without stacktrace
                return false
            }
        } else {
            service.startForeground(notificationId, notification)
            return true
        }
    }

    /**
     * update notification to current state.
     */
    fun updateNotification(displayStrategy: NotificationDisplayStrategy) {
        notificationService.activeNotifications.find { it.id == notificationId } ?: return

        val notification = buildNotification(notificationAppearance, displayStrategy)
        notificationService.notify(notificationId, notification)
    }

    /** 撤掉这条通知. 服务销毁时用: 停掉之后补发的那种普通通知不会自己消失, 见 [createNotification]. */
    fun cancelNotification() {
        notificationService.cancel(notificationId)
    }

    /**
     * build notification and show it initially
     */
    private fun buildNotification(
        appearance: NotificationAppearance,
        displayStrategy: NotificationDisplayStrategy
    ): Notification {
        val openActivityAction = if (notificationOpenActivityIntent == null) null else
            PendingIntent.getActivity(
                context,
                0,
                notificationOpenActivityIntent,
                PendingIntent.FLAG_IMMUTABLE,
            )

        return Notification.Builder(context, notificationChannel.id).apply {
            setContentTitle(
                when (displayStrategy) {
                    is NotificationDisplayStrategy.Idle -> appearance.titleIdle
                    is NotificationDisplayStrategy.Working ->
                        String.format(appearance.titleWorking, displayStrategy.taskCount)
                },
            )
            setContentText(
                String.format(
                    notificationAppearance.content,
                    "${displayStrategy.downloadSpeed}/s",
                    "${displayStrategy.uploadSpeed}/s",
                ),
            )
            setSmallIcon(notificationAppearance.icon)
            setContentIntent(openActivityAction)
            setActions(
                Notification.Action.Builder(
                    notificationAppearance.icon,
                    notificationAppearance.stopActionText,
                    stopServiceIntent,
                ).build(),
            )
            setTicker(notificationAppearance.name)
            setOngoing(displayStrategy is NotificationDisplayStrategy.Working)
            setVisibility(Notification.VISIBILITY_PUBLIC)
        }.build()
    }

    private fun Intent?.getStringOrDefault(extraName: String, default: () -> String): String {
        val result = this?.getIntExtra(extraName, -1) ?: -1
        return if (result == -1) default() else context.getString(result)
    }

    @Suppress("RemoveExplicitTypeArguments", "Deprecation")
    private inline fun <reified T : Parcelable> Intent.getParcelable(extraName: String): T? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(extraName, T::class.java)
        } else {
            getParcelableExtra<T>(extraName)
        }
    }

    companion object {
        private const val TORRENT_NOTIFICATION_ID = 114
        private const val TORRENT_NOTIFICATION_CHANNEL_ID =
            "me.him188.ani.app.domain.torrent.service.AniTorrentService"
        // 建通知 (挂前台通知) 时不拿 logger: 第一次拿会初始化日志 (见 TorrentServiceLogging)
        private val logger by lazy { logger<ServiceNotification>() }

        private val defaultNotificationAppearance = NotificationAppearance(
            name = "Izuko TV BT 引擎服务",
            titleIdle = "BT 下载服务正在运行",
            titleWorking = "正在下载 %1\$d 个资源",
            content = "下载：%1\$s，上传：%2\$s",
            stopActionText = "停止",
            icon = Icon.createWithBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)),
        )
    }
}

@Parcelize
class NotificationAppearance(
    val name: String,
    val titleIdle: String,
    val titleWorking: String,
    val content: String,
    val stopActionText: String,
    val icon: Icon,
) : Parcelable

sealed class NotificationDisplayStrategy(val downloadSpeed: FileSize, val uploadSpeed: FileSize) {
    class Idle(
        downloadSpeed: FileSize,
        uploadSpeed: FileSize
    ) : NotificationDisplayStrategy(downloadSpeed, uploadSpeed)

    class Working(
        downloadSpeed: FileSize,
        uploadSpeed: FileSize,
        val taskCount: Int,
    ) : NotificationDisplayStrategy(downloadSpeed, uploadSpeed)
}