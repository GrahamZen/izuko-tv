/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.LocalWindowDensity
import me.him188.ani.app.ui.foundation.layout.pageWindow
import me.him188.ani.app.ui.foundation.tv.isTouchPhoneUpright

object AniBottomSheetDefaults {
    /**
     * [ModalBottomSheet][androidx.compose.material3.ModalBottomSheet] 的最大宽度.
     *
     * 默认用 M3 的 640.dp; 声明了 [AniUiBehavior.sheetMaxWidthFraction][me.him188.ani.app.ui.foundation.AniUiBehavior.sheetMaxWidthFraction]
     * 的设备按窗口宽度的比例算, 让自适应内容 (如详情页) 按宽布局渲染; 竖着的手机上不限 (满宽).
     *
     * 这个宽在页面里算好、交给弹层那一层去排: 按窗口的像素乘比例, 再按弹层那一层的 density 折成 dp —— 弹层按窗口本身的 density 排
     * ([LocalWindowDensity]; iOS 上页面乘了界面缩放、弹层没乘), 按页面的 density 折的话弹层只铺到两者之比那么宽.
     */
    @Composable
    fun sheetMaxWidth(): Dp {
        // 竖着的手机 (含 iPad 分屏后的窄窗口) 满宽, 同手机上的其他面板 (见 AniPhoneBottomPanel)
        if (isTouchPhoneUpright()) return Dp.Unspecified
        val fraction = LocalAniUiBehavior.current.sheetMaxWidthFraction
            ?: return BottomSheetDefaults.SheetMaxWidth
        val widthPx = pageWindow().containerSize.width
        return with(LocalWindowDensity.current) { (widthPx * fraction).toDp() }
    }
}
