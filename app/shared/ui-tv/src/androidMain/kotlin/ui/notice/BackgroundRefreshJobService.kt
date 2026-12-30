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
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.AndroidSystemNotifier
import me.him188.ani.app.platform.AppLocales
import me.him188.ani.app.platform.BackgroundRefresh
import me.him188.ani.app.ui.foundation.tv.TvInterfaceModeGate
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * 手机与平板 (平板模式) 上由系统定时跑的后台刷新 ([BackgroundRefresh]): 进程不在也会被拉起来, 重启后照旧.
 * 退出 Izuko、没开「后台运行」时靠它知道反馈的回复、应用的新版本 (见 [TvUpdateSystemNotice]) 与连着的电视下好了的新剧集 (见 [TvReadyNotices]);
 * 进程活着时另有每 30 分钟的闹钟 (见 AndroidBackgroundRefresh). 每天一次, 连着电视时每小时一次 (系统按用户平时用得多不多往后推, 见 [follow]),
 * 另外刚连上 Wi-Fi 时马上一次 (见 [WifiArrivalJobs]).
 * 设置「系统通知」开着才排; 用户强行停止应用后系统不再跑, 下次打开应用时重新排上.
 */
class BackgroundRefreshJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 在跑的: 任务编号 → 那一次 (定时的与刚连上 Wi-Fi 的可能同时跑). 只在主线程上动 */
    private val running = HashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        if (!TvInterfaceModeGate.isTabletMode(this)) {
            // 改成了电视界面: 电视不发系统通知
            setScheduled(this, null)
            return false
        }
        val watch = WifiArrivalJobs.watchOf(params.jobId)
        if (watch != null) WifiArrivalJobs.onStarted(this, watch, params) else if (isHourly(this)) WifiArrivalJobs.setWatching(this, true)
        if (watch == WifiArrivalJobs.Watch.LEAVE) return false
        // 没有界面的进程里也按应用内语言取文案 (12L 及以下)
        AppLocales.wrap(applicationContext)
        attachTabletSystemNotices(applicationContext)
        running[params.jobId] = scope.launch {
            awaitTabletSystemNotices()
            if (!AndroidSystemNotifier.appActive.value) BackgroundRefresh.runAll(if (watch == null) "job" else "wifi", BUDGET)
            jobFinished(params, false)
        }
        return true
    }

    /** 系统提前收回 (如断网): 定时的这一次跑不完就换个时候再跑; 刚连上 Wi-Fi 的不用, 下次连上再来 */
    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return params.jobId == JOB_ID
    }

    /** 跑着时换了网络 (Wi-Fi 刚连上那几秒常有): 接着跑. 不写的话系统每次记一条警告 */
    override fun onNetworkChanged(params: JobParameters) {}

    companion object {
        private const val JOB_ID = 7101
        private val DAILY = 24.hours
        private val HOURLY = 1.hours

        /** 系统给一次约 10 分钟; GitHub 连不上时要一个个试镜像 */
        private val BUDGET = 90.seconds

        private val logger = logger<BackgroundRefreshJobService>()

        /** 跟着设置「系统通知」([enabled]) 与连没连着电视排 */
        internal suspend fun follow(context: Context, enabled: Flow<Boolean>) {
            val link = GlobalKoin.getOrNull<TvRemoteLink>()
            // 连着哪台还没读出来时先不排, 免得每次启动都从每天一次改过来
            link?.loaded?.first { it }
            combine(enabled, link?.target ?: flowOf(null)) { on, tv -> if (!on) null else if (tv != null) HOURLY else DAILY }
                .distinctUntilChanged()
                .collect { setScheduled(context, it) }
        }

        private fun isHourly(context: Context): Boolean =
            context.getSystemService(JobScheduler::class.java).getPendingJob(JOB_ID)?.intervalMillis == HOURLY.inWholeMilliseconds

        /** 每隔 [period] 跑一次, null = 不跑; 已经照它排着的不动 (重新排会从头计时). 每小时的 (连着电视) 另外等连上 Wi-Fi. */
        private fun setScheduled(context: Context, period: Duration?) {
            WifiArrivalJobs.setWatching(context, period == HOURLY)
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val pending = scheduler.allPendingJobs.firstOrNull { it.id == JOB_ID }
            if (pending?.intervalMillis == period?.inWholeMilliseconds) return
            if (period == null) return scheduler.cancel(JOB_ID)
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, BackgroundRefreshJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(period.inWholeMilliseconds)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(job) }
                .onSuccess { logger.info { "Background refresh every $period scheduled: $it" } }
                .onFailure { logger.warn(it) { "Failed to schedule background refresh every $period" } }
        }
    }
}
