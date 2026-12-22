/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.files.Path
import me.him188.ani.app.data.models.preference.AnitorrentConfig
import me.him188.ani.app.data.models.preference.ProxyConfig
import me.him188.ani.app.domain.foundation.DefaultHttpClientProvider
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.domain.settings.FlowProxyProvider
import me.him188.ani.app.domain.torrent.engines.AnitorrentEngine
import me.him188.ani.app.domain.torrent.peer.PeerFilterSettings
import me.him188.ani.app.domain.torrent.service.proxy.TorrentEngineProxy
import me.him188.ani.app.platform.createMeteredNetworkDetector
import me.him188.ani.app.platform.createNetworkStatus
import me.him188.ani.app.torrent.anitorrent.AnitorrentDownloaderFactory
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.FileSize.Companion.kiloBytes
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.coroutines.sampleWithInitial
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

// 整个服务进程只在 API 27+ 上启动 (AIDL 协议用到 API 27 的 SharedMemory),
// 更低版本走进程内引擎, 见 AndroidModules.supportsTorrentServiceProcess.
@RequiresApi(Build.VERSION_CODES.O_MR1)
sealed class AniTorrentService : LifecycleService() {
    private val scope = CoroutineScope(
        Dispatchers.Default + CoroutineName("AniTorrentService") +
                SupervisorJob(lifecycleScope.coroutineContext[Job]),
    )

    // 第一次拿 logger 会初始化日志, 挂前台通知以前不拿 (见 TorrentServiceLogging)
    private val logger by lazy { logger<AniTorrentService>() }

    // config flow for constructing torrent engine.
    private val saveDirDeferred: CompletableDeferred<String> = CompletableDeferred()
    private val proxyConfig: MutableSharedFlow<ProxyConfig?> = MutableSharedFlow(1)
    private val torrentPeerConfig: MutableSharedFlow<PeerFilterSettings> = MutableSharedFlow(1)
    private val anitorrentConfig: MutableSharedFlow<AnitorrentConfig> = MutableSharedFlow(1)

    // detect metered network state.
    private val meteredNetworkDetector by lazy { createMeteredNetworkDetector(this) }

    private val isClientBound: MutableStateFlow<Boolean> = MutableStateFlow(false)
    private val anitorrent: CompletableDeferred<AnitorrentEngine> = CompletableDeferred()

    private val binder by lazy {
        TorrentEngineProxy(
            saveDirDeferred,
            proxyConfig,
            torrentPeerConfig,
            anitorrentConfig,
            anitorrent,
            isClientBound,
            scope.coroutineContext,
        )
    }

    private val notification = ServiceNotification(this)

    /** 刷新通知内容的协程, 服务销毁时先停掉它, 见 [onDestroy]. */
    private var notificationUpdates: Job? = null
    private val alarmService: AlarmManager by lazy { getSystemService(Context.ALARM_SERVICE) as AlarmManager }

    override fun onCreate() {
        super.onCreate()
        // 先挂前台通知: 系统要服务启动后 10 秒内挂上; 配日志、建网络客户端刚装完包时慢, 都在后台做 (见 TorrentServiceLogging)
        notification.createNotification(this)
        val notifiedAfter = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        TorrentServiceLogging.afterConfigured(scope) { logger.info { "Foreground notification up ${notifiedAfter}ms after the process started" } }

        scope.launch {
            TorrentServiceLogging.awaitConfigured()
            val httpClient = DefaultHttpClientProvider(FlowProxyProvider(proxyConfig), scope).get()
            // try to initialize anitorrent engine.
            anitorrent.complete(
                AnitorrentEngine(
                    anitorrentConfig.combine(meteredNetworkDetector.isMeteredNetworkFlow) { config, isMetered ->
                        if (isMetered) config.copy(uploadRateLimit = 1.kiloBytes) else config
                    },
                    httpClient,
                    torrentPeerConfig,
                    Path(saveDirDeferred.await()).inSystem,
                    coroutineContext,
                    AnitorrentDownloaderFactory(),
                    networkStatus = this@AniTorrentService.createNetworkStatus(),
                ),
            )
            logger.info { "anitorrent is initialized." }
        }

        // 仅 debug 构建: 在 127.0.0.1 上开诊断端口, adb forward 后可随时查看 BT 实时状态 (速度/进度/peers).
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            scope.launch {
                TorrentDiagnosticsServer(anitorrent.await().getDownloader()).start()
            }
        }

        notificationUpdates = scope.launch {
            val anitorrentDownloader = anitorrent.await().getDownloader()

            // 用来更新通知的状态, 有 BT 任务时显示下载数量. 没任务时显示 BT 服务运行中.
            combine(
                anitorrentDownloader.openSessions.flatMapLatest { sessionMap ->
                    val sessionStats = sessionMap.values.map { it.sessionStats }
                    if (sessionStats.isEmpty()) {
                        flowOf(0)
                    } else {
                        combine(sessionMap.values.map { it.sessionStats }) { sessions ->
                            sessions.count { it?.isDownloadFinished != true }
                        }
                    }

                },
                anitorrentDownloader.totalStats.sampleWithInitial(2000),
            ) { downloadingSessionCount, stats ->
                notification.updateNotification(
                    if (downloadingSessionCount > 0) {
                        NotificationDisplayStrategy.Working(
                            stats.downloadSpeed.bytes,
                            stats.uploadSpeed.bytes,
                            downloadingSessionCount,
                        )
                    } else {
                        NotificationDisplayStrategy.Idle(stats.downloadSpeed.bytes, stats.uploadSpeed.bytes)
                    },
                )
            }.collect()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val stopping = intent?.getBooleanExtra(INTENT_STOP_EXTRA, false) == true
        TorrentServiceLogging.afterConfigured(scope) { logger.info { "onStartCommand: startId=$startId, flags=$flags, stop=$stopping" } }
        if (intent != null && stopping) {
            if (intent.getBooleanExtra(INTENT_STOP_BY_USER_EXTRA, false)) TorrentServiceUserStop(this).mark()
            // 冷启动的那几秒里可能还排着一次 startForegroundService (系统等它调 startForeground, 有死线): 先满足它再停,
            // 不然停的那一刻系统以「没等到 startForeground」把服务进程杀掉 (RemoteServiceException)
            notification.createNotification(this)
            stopSelf()
            return super.onStartCommand(intent, flags, startId)
        }

        notification.parseNotificationStrategyFromIntent(intent)
        val notificationResult = notification.createNotification(this)

        // 启动完成的广播
        sendBroadcast(
            Intent(INTENT_STARTUP).apply {
                setPackage(packageName)
                putExtra(INTENT_STARTUP_EXTRA, notificationResult)
            },
        )

        return if (notificationResult) START_STICKY else START_NOT_STICKY
    }


    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        TorrentServiceLogging.afterConfigured(scope) { logger.info { "client bind anitorrent." } }
        isClientBound.value = true
        return binder
    }

    override fun onRebind(intent: Intent?) {
        super.onRebind(intent)
        logger.info { "client rebind anitorrent." }
        isClientBound.value = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        super.onUnbind(intent)
        logger.info { "client unbind anitorrent." }
        isClientBound.value = false
        return true
    }

    /**
     * 在 app 被从最近任务界面划掉时重启服务
     *
     * 一些系统, 比如 MIUI, 会在划掉任务的时候杀死整个 app.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val restartServicePendingIntent = PendingIntent.getService(
            this, 1,
            Intent(this, this::class.java).apply {
                setPackage(packageName)
                putExtra("notification_appearance", notification.notificationAppearance)
            },
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE,
        )
        logger.info { "Task of Ani app is removed, scheduling restart service." }
        alarmService.set(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + 1000,
            restartServicePendingIntent,
        )

        super.onTaskRemoved(rootIntent)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        // 发送后台执行超时广播
        sendBroadcast(Intent(INTENT_BACKGROUND_TIMEOUT).apply { setPackage(packageName) })
        stopSelf()
    }

    override fun onDestroy() {
        logger.info { "AniTorrentService is stopping." }
        // 先停掉通知刷新再撤掉通知: 服务被停时系统已撤掉前台通知, 这之后再刷新会补发一条普通通知一直留着 (见 ServiceNotification.createNotification)
        runBlocking { withTimeoutOrNull(1000L) { notificationUpdates?.cancelAndJoin() } }
        notification.cancelNotification()
        meteredNetworkDetector.dispose()
        val engine = kotlin.runCatching { anitorrent.getCompleted() }.getOrNull() ?: return
        runBlocking(Dispatchers.IO_) {
            val downloader = engine.getDownloader()
            val sessions = downloader.openSessions.value

            // 关之前先把进度写盘: 会话平时只在下完或上传量有变化时才写续传数据, 只下不传的不在这里写一次,
            // 上次写入之后下的下次启动都要重下 —— 换包迁移缓存时停掉旧包的 BT 引擎也走这里
            withTimeoutOrNull(2000L) {
                sessions.values.map { async { it.saveResumeData() } }.awaitAll()
            }
            withTimeoutOrNull(3000L) {
                sessions.forEach { (_, session) -> session.close() }
            }
            downloader.close()
        }
        // cancel background scope
        scope.cancel()
        super.onDestroy()
        // force kill process
        Process.killProcess(Process.myPid())
    }

    companion object {
        /**
         * 启动服务后的广播 Intent 动作, 通知启动结果. 服务必须在 `onStartCommand` 报告每一次启动结果.
         * Intent 必须传递 [INTENT_STARTUP_EXTRA] boolean 值作为启动结果, 如果没传 app 会认为启动失败.
         */
        const val INTENT_STARTUP = "me.him188.ani.android.ANI_TORRENT_SERVICE_STARTUP"
        const val INTENT_STARTUP_EXTRA = "success"

        const val INTENT_STOP_EXTRA = "stopService"

        /** 同 [INTENT_STOP_EXTRA], 是用户在通知里按的停止 (见 [TorrentServiceUserStop]) */
        const val INTENT_STOP_BY_USER_EXTRA = "stopServiceByUser"

        const val INTENT_BACKGROUND_TIMEOUT = "me.him188.ani.android.ANI_TORRENT_SERVICE_BACKGROUND_TIMEOUT"

        val actualServiceClass = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            AniTorrentServiceApi34::class.java
        } else {
            AniTorrentServiceApiDefault::class.java
        }
    }
}

/**
 * Android 34 或以上使用
 *
 * 在 manifest 的 fgsType 是 mediaPlayback, 没被限制运行
 */
@RequiresApi(34)
class AniTorrentServiceApi34 : AniTorrentService()

/**
 * Android 34 以下使用
 *
 * 在 manifest 的 fgsType 是 dataSync
 */
@RequiresApi(Build.VERSION_CODES.O_MR1)
class AniTorrentServiceApiDefault : AniTorrentService()