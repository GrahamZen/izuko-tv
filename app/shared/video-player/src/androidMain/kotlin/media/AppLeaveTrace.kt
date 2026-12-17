/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.videoplayer.media

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import androidx.core.content.ContextCompat
import me.him188.ani.app.platform.PlaybackTrace
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 应用是怎么离开画面、又怎么回来的, 记进 [PlaybackTrace]: 界面切走与切回、按了主页键或最近任务键、息屏亮屏、系统屏保、显示模式与 HDMI 变化.
 *
 * 播放器只看得到输出面没了 (见 [PlayerTrace]), 分不清是用户按了主页键、电视进了屏保还是关了屏, 而这几种在同一台电视上的表现可能不一样.
 * 有的屏保是普通的界面, 不发系统屏保的广播: 那时只有界面切走, 没有主页键.
 *
 * 第一个播放器建好时装上, 之后一直在. 回调都在主线程上.
 */
internal object AppLeaveTrace {
    private val installed = AtomicBoolean(false)
    private var powerManager: PowerManager? = null
    private var display: Display? = null
    private var displayState = ""

    /** 最近一件与离开画面有关的事 (开机以来的毫秒数与说法); 输出面没了时带上 ([describeNow]). */
    private var lastEvent: Pair<Long, String>? = null

    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val app = context.applicationContext
        powerManager = app.getSystemService(PowerManager::class.java)
        (app as? Application)?.registerActivityLifecycleCallbacks(activityCallbacks)
        // 不同机型对这些广播的限制不一, 收不到就少一条记录
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_DREAMING_STARTED)
                addAction(Intent.ACTION_DREAMING_STOPPED)
                addAction(Intent.ACTION_SHUTDOWN)
                @Suppress("DEPRECATION") // 安卓 12 起应用不能发, 系统照样发
                addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
                addAction(AudioManager.ACTION_HDMI_AUDIO_PLUG)
            }
            ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.onFailure { PlaybackTrace.warn("cannot listen for screen events: $it") }
        runCatching {
            val displays = app.getSystemService(DisplayManager::class.java) ?: return@runCatching
            display = displays.getDisplay(Display.DEFAULT_DISPLAY)
            displayState = describeDisplay()
            displays.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        }
    }

    /** 此刻屏幕亮不亮、显示状态, 与刚发生的那件事. */
    fun describeNow(): String {
        val interactive = runCatching { powerManager?.isInteractive }.getOrNull()
        val last = lastEvent?.let { (at, text) -> ", last event: $text ${SystemClock.elapsedRealtime() - at} ms ago" }.orEmpty()
        return "device ${if (interactive == false) "not interactive" else "interactive"}, display ${describeDisplay()}$last"
    }

    private fun note(text: String) {
        lastEvent = SystemClock.elapsedRealtime() to text
        PlaybackTrace.note("[app] $text")
    }

    private fun describeDisplay(): String {
        val display = display ?: return "unknown"
        val state = when (display.state) {
            Display.STATE_ON -> "on"
            Display.STATE_OFF -> "off"
            Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> "dozing"
            else -> "state ${display.state}"
        }
        val mode = runCatching { display.mode }.getOrNull() ?: return state
        return "$state ${mode.physicalWidth}x${mode.physicalHeight}@${mode.refreshRate}"
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (isInitialStickyBroadcast) return
            @Suppress("DEPRECATION")
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> note("screen off")
                Intent.ACTION_SCREEN_ON -> note("screen on")
                Intent.ACTION_DREAMING_STARTED -> note("screensaver started")
                Intent.ACTION_DREAMING_STOPPED -> note("screensaver stopped")
                Intent.ACTION_SHUTDOWN -> note("device shutting down")
                // homekey (主页键) / recentapps (最近任务) / dream (屏保) / lock 等
                Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> note("system key or dialog: ${intent.getStringExtra("reason") ?: "no reason"}")
                AudioManager.ACTION_HDMI_AUDIO_PLUG ->
                    note("HDMI audio ${if (intent.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 0) == 1) "connected" else "disconnected"}")
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            val now = describeDisplay()
            if (now == displayState) return
            note("display $displayState -> $now")
            displayState = now
        }
    }

    private val activityCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) = note("${name(activity)} started")
        override fun onActivityResumed(activity: Activity) = note("${name(activity)} resumed")
        override fun onActivityPaused(activity: Activity) = note("${name(activity)} paused" + if (activity.isFinishing) " (finishing)" else "")
        override fun onActivityStopped(activity: Activity) = note("${name(activity)} stopped" + if (activity.isFinishing) " (finishing)" else "")
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}

        private fun name(activity: Activity) = activity.javaClass.simpleName
    }
}
