/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

/**
 * 安卓设备是不是手机: 有触摸屏、不是电视、最短边窄于 600dp, 屏幕的自然方向还是竖的.
 *
 * 不报电视模式又声明触摸屏的国产电视与盒子很多, 1080P 时最短边常是 540dp, 前三条都符合; 它们的屏幕天生是横的, 手机天生是竖的.
 * 折叠屏合上时用的外屏可能接近正方形, 不看自然方向 (电视不会折叠).
 */
internal object PhoneFormFactor {
    private const val TABLET_SMALLEST_WIDTH_DP = 600

    /**
     * @param smallestWidthDp 进程级配置里的最短边. 分屏时它跟着应用的窗口走 (平板的窄分屏里也不到 600dp), 所以还要看 [screenShortestDp]
     * @param screenShortestDp 整块屏幕的最短边; 问不到时为 null
     */
    fun isPhone(
        touchscreen: Boolean,
        television: Boolean,
        smallestWidthDp: Int,
        screenShortestDp: Float?,
        foldable: Boolean,
        naturallyPortrait: Boolean,
    ): Boolean = touchscreen && !television &&
        smallestWidthDp in 1 until TABLET_SMALLEST_WIDTH_DP &&
        (screenShortestDp ?: 0f) < TABLET_SMALLEST_WIDTH_DP &&
        (foldable || naturallyPortrait)
}
