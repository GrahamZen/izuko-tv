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
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import android.view.Surface
import kotlin.math.min

/** 这台设备是不是手机, 规则见 [PhoneFormFactor]. */
actual fun isPhoneDevice(): Boolean {
    // 本机单元测试里没有系统资源
    if (Build.VERSION.SDK_INT == 0) return false
    val config = Resources.getSystem().configuration
    return PhoneFormFactor.isPhone(
        touchscreen = config.touchscreen != Configuration.TOUCHSCREEN_NOTOUCH,
        television = config.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION,
        smallestWidthDp = config.smallestScreenWidthDp,
        screenShortestDp = PhoneDeviceScreen.shortestDp(),
        foldable = PhoneDeviceScreen.foldable,
        naturallyPortrait = PhoneDeviceScreen.naturallyPortrait,
    )
}

actual fun isFoldableDevice(): Boolean = PhoneDeviceScreen.foldable

/** 这块屏幕 (折叠屏是此刻用着的那块) 整个有多大, 不看应用的窗口. */
object PhoneDeviceScreen {
    private var displays: DisplayManager? = null

    /** 有铰链 (系统从 Android 11 起报) */
    internal var foldable = false
        private set

    /** 屏幕转回自然方向时高不小于宽. 折叠屏展开与合上不是同一块屏, 这里只有进程起来时的那块. */
    internal var naturallyPortrait = true
        private set

    /** 进程起来时调一次. */
    fun install(base: Context) {
        displays = base.getSystemService(DisplayManager::class.java)
        naturallyPortrait = displays?.getDisplay(Display.DEFAULT_DISPLAY)?.isNaturallyPortrait() ?: true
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

@Suppress("DEPRECATION")
private fun Display.isNaturallyPortrait(): Boolean {
    val size = Point()
    getRealSize(size)
    val rotated = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
    return if (rotated) size.x >= size.y else size.y >= size.x
}
