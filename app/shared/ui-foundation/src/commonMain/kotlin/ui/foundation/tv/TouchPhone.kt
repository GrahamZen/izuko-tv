/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import me.him188.ani.app.platform.isPhoneDevice
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.layout.LocalPageWindow
import me.him188.ani.app.ui.foundation.layout.rememberLayerWindow
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * 手机的排法 (见 [TouchPhoneLayout.phone]): iPhone 与安卓手机一直是, 播放页全屏横过来也是; 平板分屏成窄窗口 (不到 600dp) 时也照手机排.
 * 电视、平板与电脑为 false. 手机上底部标签栏代替侧边栏.
 */
@Composable
fun isTouchPhone(): Boolean = touchPhoneLayout().phone

/**
 * 手机的排法而且窗口是竖着的 (见 [TouchPhoneLayout.upright]): 面板从底下升起、两栏改上下排这类**靠竖着的窗口**的写法照它.
 * 手机横过来 (播放页全屏) 高只有三四百 dp, 面板照平板的从中间出来.
 */
@Composable
fun isTouchPhoneUpright(): Boolean = touchPhoneLayout().upright

@Composable
private fun touchPhoneLayout(): TouchPhoneLayout = LocalTouchPhoneLayout.current ?: rememberTouchPhoneLayout(LocalTvTouchInputEnabled.current)

/** 装配根上算好的 [TouchPhoneLayout] (见 [pageLayoutValues]); 没有算好的地方 (预览、测试) 为 null, 当场算 */
private val LocalTouchPhoneLayout = staticCompositionLocalOf<TouchPhoneLayout?> { null }

/** 是不是手机的排法 ([phone]), 窗口此刻竖没竖着 ([upright]; 只在手机的排法上为 true) */
internal data class TouchPhoneLayout(val phone: Boolean, val upright: Boolean) {
    companion object {
        /**
         * [phoneDevice] = 这台设备就是手机 (见 [isPhoneDevice]): 不看窗口宽 (横过来宽过 600dp, 界面缩放调小后竖着也会宽过), 不会排成平板.
         * 别的触屏设备窗口窄于中等宽度时照手机排, 窄窗口不论高矮都算竖着的.
         */
        fun of(touchInput: Boolean, phoneDevice: Boolean, window: DpSize): TouchPhoneLayout {
            if (!touchInput) return TouchPhoneLayout(phone = false, upright = false)
            val narrow = window.width < PHONE_LAYOUT_MAX_WIDTH
            val phone = phoneDevice || narrow
            return TouchPhoneLayout(phone, upright = phone && (narrow || window.width < window.height))
        }
    }
}

/** 触屏上窄于这个宽 (Material 的中等宽度) 照手机排 */
private val PHONE_LAYOUT_MAX_WIDTH = 600.dp

/** 按这一层的窗口算; 设备是不是手机随窗口大小重新问 (折叠屏展开、合上时变). */
@Composable
private fun rememberTouchPhoneLayout(touchInput: Boolean): TouchPhoneLayout {
    val window = rememberLayerWindow()
    return remember(touchInput, window) {
        TouchPhoneLayout.of(touchInput, phoneDevice = touchInput && isPhoneDevice(), DpSize(window.width, window.height))
    }
}

/**
 * 装配根上 (界面缩放已经落到 LocalDensity 之后) 按页面那一层的窗口算一次: 是不是手机的排法 ([isTouchPhone]) 与窗口尺寸 (pageWindow),
 * 返回的几个值放进根上那个 CompositionLocalProvider ([touchInput] 同那里给 [LocalTvTouchInputEnabled] 的), 下面所有页面、弹窗与弹层都照这一份 ——
 * iOS 上弹窗那一层自己的窗口尺寸跟页面的对不上 (iPad 分屏时), 在弹窗里重算的话页面是手机的排法、弹窗却按平板排 (从中间出来)。
 * 换了排法 (转屏、分屏) 时记一行, 弹窗排得不对时对照 PageWindow 那一行 (弹窗那一层的尺寸)。
 */
@Composable
fun pageLayoutValues(touchInput: Boolean): Array<ProvidedValue<*>> {
    val window = rememberLayerWindow()
    val layout = rememberTouchPhoneLayout(touchInput)
    LaunchedEffect(layout, window) {
        logger.info { "Page layout: phone=${layout.phone}, upright=${layout.upright}, window ${window.containerSize} px at density ${window.density.density} (${window.width} x ${window.height})" }
    }
    return arrayOf(LocalTouchPhoneLayout provides layout, LocalPageWindow provides window)
}

private val logger = logger("TouchPhone")

/** 装配根上还没放进 [pageLayoutValues] 时用: 按 [touchInput] 与此刻的窗口算是不是手机的排法 (同 [isTouchPhone]). */
@Composable
fun isTouchPhone(touchInput: Boolean): Boolean = rememberTouchPhoneLayout(touchInput).phone

/**
 * 手机上的界面行为: 有上游手机写法的弹窗照上游 ([AniUiBehavior.panelsAsCenteredDialogs] 用上游的值) —— 详情页与人物页的「查看全部」、评论,
 * 设置里的选择弹窗等开底部弹层; 上游没有的面板 (订阅、通知、选源等) 不看这一项, 仍由 AniCenteredPanelDialog 换成手机的底部面板.
 * 不是手机、或手机横着 (见 [isTouchPhoneUpright]) 时原样. 装配根上 [touchInput] 与 [LocalTvTouchInputEnabled] 在同一层提供, 所以由调用方给.
 */
@Composable
fun AniUiBehavior.forTouchPhone(touchInput: Boolean): AniUiBehavior =
    if (rememberTouchPhoneLayout(touchInput).upright) copy(panelsAsCenteredDialogs = AniUiBehavior.Default.panelsAsCenteredDialogs) else this
