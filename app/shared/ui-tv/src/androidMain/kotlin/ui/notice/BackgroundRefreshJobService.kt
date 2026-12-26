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
import kotlinx.coroutines.launch
import me.him188.ani.app.platform.AndroidSystemNotifier
import me.him188.ani.app.platform.AppLocales
import me.him188.ani.app.platform.BackgroundRefresh
import me.him188.ani.app.ui.foundation.tv.TvInterfaceModeGate
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * 手机与平板 (平板模式) 上由系统每天跑一次的后台刷新 ([BackgroundRefresh]): 进程不在也会被拉起来, 重启后照旧.
 * 退出 Izuko、没开「后台运行」时靠它知道反馈的回复与应用的新版本 (见 [TvUpdateSystemNotice]); 进程活着时另有每 30 分钟的闹钟
 * (见 AndroidBackgroundRefresh). 设置「系统通知」开着才排 ([setScheduled]); 用户强行停止应用后系统不再跑, 下次打开应用时重新排上.
 */
class BackgroundRefreshJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!TvInterfaceModeGate.isTabletMode(this)) {
            // 改成了电视界面: 电视不发系统通知
            setScheduled(this, false)
            return false
        }
        // 没有界面的进程里也按应用内语言取文案 (12L 及以下)
        AppLocales.wrap(applicationContext)
        attachTabletSystemNotices(applicationContext)
        running = scope.launch {
            awaitTabletSystemNotices()
            if (!AndroidSystemNotifier.appActive.value) BackgroundRefresh.runAll("job", BUDGET)
            jobFinished(params, false)
        }
        return true
    }

    /** 系统提前收回 (如断网): 这一次跑不完就换个时候再跑 */
    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }

    companion object {
        private const val JOB_ID = 7101
        private val PERIOD = 24.hours

        /** 系统给一次约 10 分钟; GitHub 连不上时要一个个试镜像 */
        private val BUDGET = 90.seconds

        private val logger = logger<BackgroundRefreshJobService>()

        /** 排上或取消每天那一次; 已经排着的不动 (重新排会从头计时). */
        internal fun setScheduled(context: Context, scheduled: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val pending = scheduler.allPendingJobs.any { it.id == JOB_ID }
            if (pending == scheduled) return
            if (!scheduled) return scheduler.cancel(JOB_ID)
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, BackgroundRefreshJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(PERIOD.inWholeMilliseconds)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(job) }
                .onSuccess { logger.info { "Daily background refresh scheduled: $it" } }
                .onFailure { logger.warn(it) { "Failed to schedule daily background refresh" } }
        }
    }
}
