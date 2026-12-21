/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * 认出「应用退到后台时被系统停下的播放」: 认出时叫 [onChange] (true), 宿主记账, 回到前台接着播; 还在后台就又播起来了
 * (进系统小窗的途中停了一下、在锁屏上按了播放) 时叫 [onChange] (false), 账作废 —— 之后再停的是用户自己停的.
 *
 * iOS 上应用退到后台而系统小窗没起来 (拉下通知中心、锁屏) 时, 系统把有画面的播放器停下, 回到前台也不会自己接着播.
 * 登记着「回桌面自动进小窗」([EpisodeViewModel.autoPictureInPictureArmed]) 的会话退到后台时宿主不按暂停、也就不记账
 * (进没进小窗要过一会儿才知道), 这一下由这里补记.
 *
 * 只认退到后台前后那一小段里的 ([BEFORE_LEAVING] ~ [AFTER_LEAVING]; 系统停播放器与应用收到「退到后台」谁先谁后不一定),
 * 系统小窗开着时的不认: 那是用户在小窗上按的. 之后在锁屏或控制中心上按的暂停也不认.
 *
 * @param playWhenReady 播放器此刻要不要播
 * @param pictureInPictureShowing 系统小窗开着几个
 */
internal suspend fun watchPausesByGoingToBackground(
    appForeground: StateFlow<Boolean>,
    playWhenReady: Flow<Boolean>,
    pictureInPictureShowing: StateFlow<Int>,
    timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    onChange: (pausedBySystem: Boolean) -> Unit,
) {
    var playing = false
    var pausedAt: ComparableTimeMark? = null
    var leftAt: ComparableTimeMark? = null
    var counted = false
    combine(appForeground, playWhenReady, ::Pair).collect { (foreground, plays) ->
        if (plays) pausedAt = null else if (playing) pausedAt = timeSource.markNow()
        playing = plays
        if (foreground) {
            leftAt = null
            counted = false
            return@collect
        }
        if (counted && plays) {
            counted = false
            onChange(false)
        }
        val left = leftAt ?: timeSource.markNow().also { leftAt = it }
        val paused = pausedAt ?: return@collect
        pausedAt = null
        if (paused - left in -BEFORE_LEAVING..AFTER_LEAVING && pictureInPictureShowing.value == 0) {
            counted = true
            onChange(true)
        }
    }
}

private val BEFORE_LEAVING = 500.milliseconds
private val AFTER_LEAVING = 3.seconds
