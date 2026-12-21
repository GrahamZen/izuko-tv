/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.filterNotNull
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

private val logger = logger("TabletRotateToFullScreen")

/** 手机此刻怎么拿着 (只分竖着与横着; 平放、倒扣、倒拿不算, 见 [rememberTabletDeviceTilt])。 */
internal enum class TabletTilt { PORTRAIT, LANDSCAPE }

/**
 * 手机怎么拿着 (物理方向, 不是界面方向); 平台给不出 (平板、iPad) 时 null, 不跟着转。
 * 值为 null = 还不知道 (或此刻平放、倒扣, 那时保持上一个)。
 */
@Composable
internal expect fun rememberTabletDeviceTilt(): State<TabletTilt?>?

/**
 * 手机 (iPhone 与安卓手机) 上转手机进出全屏, 同 YouTube、哔哩哔哩: 在播放页把手机横过来进全屏 (界面转到手机横的那一边, 见 TabletLandscapeLock),
 * 全屏时竖回来退出。只跟「转」的那一下 ([TabletRotationFollower]): 进播放页时手机本来就横着不算; 手机还横着时自己退出了全屏 (点按钮、返回),
 * 要等手机竖回来再横过去才会再进, 不会刚退出又被转回去。控制中心开着竖屏锁定 (安卓是关着自动旋转) 时不跟, 什么也不发生。
 * [enabled] 为 false (系统小窗占着窗口) 时只记方向、不动作。
 */
@Composable
internal fun TabletRotateToFullScreen(tablet: TabletPlayerState, enabled: Boolean) {
    val tilt = rememberTabletDeviceTilt() ?: return
    val follower = remember(tablet) { TabletRotationFollower() }
    val currentEnabled by rememberUpdatedState(enabled)
    LaunchedEffect(tablet, follower) {
        snapshotFlow { tilt.value }.filterNotNull().collect { now ->
            val decision = follower.onTilt(now, tablet.fullScreen)
            if (!currentEnabled) return@collect
            when (decision) {
                TabletRotationFollower.Decision.ENTER -> {
                    logger.info { "Phone turned sideways: entering fullscreen" }
                    tablet.enterFullScreen()
                }

                TabletRotationFollower.Decision.EXIT -> {
                    logger.info { "Phone turned upright: leaving fullscreen" }
                    tablet.exitFullScreen()
                }

                TabletRotationFollower.Decision.NONE -> {}
            }
        }
    }
}

/**
 * [TabletRotateToFullScreen] 的判定: 手机从竖着转到横着、此刻不是全屏 → 进; 从横着转到竖着、此刻是全屏 → 退; 别的 (方向没变、第一次读到的方向) 不动作。
 */
internal class TabletRotationFollower {
    enum class Decision { ENTER, EXIT, NONE }

    private var last: TabletTilt? = null

    fun onTilt(tilt: TabletTilt, fullScreen: Boolean): Decision {
        val previous = last
        last = tilt
        if (previous == null || previous == tilt) return Decision.NONE
        return when (tilt) {
            TabletTilt.LANDSCAPE -> if (!fullScreen) Decision.ENTER else Decision.NONE
            TabletTilt.PORTRAIT -> if (fullScreen) Decision.EXIT else Decision.NONE
        }
    }
}

/**
 * 安卓的方向传感器读数 ([degrees]: 手机顶端从竖直往顺时针转了多少度, 0~359; 平放时为 -1) 换成手机怎么拿着: 竖着与左右横着各留 25° 的余量,
 * 两者之间 (斜着拿)、倒拿、平放给 null (保持上一个, 不来回跳)。
 */
internal fun tabletTiltOfDegrees(degrees: Int): TabletTilt? = when {
    degrees < 0 -> null
    degrees <= 25 || degrees >= 335 -> TabletTilt.PORTRAIT
    degrees in 65..115 || degrees in 245..295 -> TabletTilt.LANDSCAPE
    else -> null
}
