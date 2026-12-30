/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import kotlin.math.min

/**
 * 有触摸屏、不是电视、屏幕最短边窄于 600dp (电视的最短边也有不到 600dp 的).
 * 分屏时进程级的配置跟着应用的窗口走 (平板的窄分屏里最短边也不到 600dp), 所以还要问屏幕本身有多大 (见 [PhoneDeviceScreen]).
 */
actual fun isPhoneDevice(): Boolean {
    // 本机单元测试里没有系统资源
    if (Build.VERSION.SDK_INT == 0) return false
    val config = Resources.getSystem().configuration
    return config.touchscreen != Configuration.TOUCHSCREEN_NOTOUCH &&
        config.uiMode and Configuration.UI_MODE_TYPE_MASK != Configuration.UI_MODE_TYPE_TELEVISION &&
        config.smallestScreenWidthDp in 1 until 600 && (PhoneDeviceScreen.shortestDp() ?: 0f) < 600
}

actual fun isFoldableDevice(): Boolean = PhoneDeviceScreen.foldable

/** 这块屏幕 (折叠屏是此刻用着的那块) 整个有多大, 不看应用的窗口. */
object PhoneDeviceScreen {
    private var displays: DisplayManager? = null

    /** 有铰链 (系统从 Android 11 起报) */
    internal var foldable = false
        private set

    /** 进程起来时调一次. */
    fun install(base: Context) {
        displays = base.getSystemService(DisplayManager::class.java)
        foldable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && base.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
    }

    /** 最短边 (dp); 没接上或问不到时为 null. */
    internal fun shortestDp(): Float? {
        val display = displays?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        return min(metrics.widthPixels, metrics.heightPixels) / metrics.density
    }
}
