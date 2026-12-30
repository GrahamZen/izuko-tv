/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.PersistableBundle
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration.Companion.seconds

/**
 * 连着电视的安卓手机与平板刚连上 Wi-Fi (回到家) 时, 让系统马上叫醒 [BackgroundRefreshJobService] 跑一次, 不等每小时那一次: 问得到电视了.
 *
 * 系统的任务只能要求「此刻用的是哪种网络」, 已经在 Wi-Fi 上时排「要 Wi-Fi」的会当场就跑. 所以两个任务轮着排, 同时只有一个在等:
 * 在 Wi-Fi 上时等离开 ([Watch.LEAVE], 跑起来只排下一个), 不在时等连上 ([Watch.ARRIVE]). 都由系统记着, 进程不在、重启后照旧.
 * 只有 Wi-Fi 的设备断开时没有别的网络, 等不到「离开」; 它们靠每小时那一次, 断网时到点的那次连上就补跑.
 */
internal object WifiArrivalJobs {
    enum class Watch(val jobId: Int, val transport: Int, val networkTypeBefore28: Int) {
        ARRIVE(7102, NetworkCapabilities.TRANSPORT_WIFI, JobInfo.NETWORK_TYPE_UNMETERED),
        LEAVE(7103, NetworkCapabilities.TRANSPORT_CELLULAR, JobInfo.NETWORK_TYPE_METERED),
    }

    private const val EXTRA_SCHEDULED_AT = "scheduledAt"

    /** 刚排上就跑: 排的时候已经是那种网络了 (如 VPN 同时走着 Wi-Fi 与移动网络), 接着轮下去会停不下来 */
    private val TOO_SOON = 5.seconds

    private val logger = logger<WifiArrivalJobs>()

    /** 开始 / 不再等; 已经在等着的不动 */
    fun setWatching(context: Context, watching: Boolean) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (!watching) return Watch.entries.forEach { scheduler.cancel(it.jobId) }
        if (scheduler.allPendingJobs.any { job -> watchOf(job.id) != null }) return
        schedule(context, if (isOnWifi(context)) Watch.LEAVE else Watch.ARRIVE)
    }

    fun watchOf(jobId: Int): Watch? = Watch.entries.firstOrNull { it.jobId == jobId }

    /** 系统叫醒来跑 [watch] 了: 排下一个 */
    fun onStarted(context: Context, watch: Watch, params: JobParameters) {
        val next = nextWatch(watch, elapsedMillis = currentTimeMillis() - params.extras.getLong(EXTRA_SCHEDULED_AT))
        logger.info { "Wi-Fi watch: ${watch.name.lowercase()}, next ${next?.name?.lowercase()}" }
        if (next != null) schedule(context, next)
    }

    /** [ran] 排上 [elapsedMillis] 后跑了, 接着等哪个; null = 先不等, 每小时那一次再看 */
    fun nextWatch(ran: Watch, elapsedMillis: Long): Watch? = when {
        elapsedMillis in 0 until TOO_SOON.inWholeMilliseconds -> null
        ran == Watch.ARRIVE -> Watch.LEAVE
        else -> Watch.ARRIVE
    }

    private fun isOnWifi(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    private fun schedule(context: Context, watch: Watch) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        fun job(expedited: Boolean) = JobInfo.Builder(watch.jobId, ComponentName(context, BackgroundRefreshJobService::class.java))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    // 开着 VPN 时也算
                    val request = NetworkRequest.Builder().addTransportType(watch.transport).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    setRequiredNetwork(request.build())
                } else {
                    setRequiredNetworkType(watch.networkTypeBefore28)
                }
                // 普通任务在应用不常用时会攒着一起跑, 最多晚半小时
                if (expedited && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setExpedited(true)
            }
            .setExtras(PersistableBundle().apply { putLong(EXTRA_SCHEDULED_AT, currentTimeMillis()) })
            .setPersisted(true)
            .build()
        runCatching {
            // 加急任务的额度用完了就排普通的
            if (scheduler.schedule(job(expedited = true)) != JobScheduler.RESULT_SUCCESS) scheduler.schedule(job(expedited = false))
        }.onFailure { logger.warn(it) { "Failed to watch for Wi-Fi (${watch.name.lowercase()})" } }
    }
}
