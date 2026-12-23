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
import androidx.compose.runtime.staticCompositionLocalOf
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.layout.LocalPageWindow
import me.him188.ani.app.ui.foundation.layout.currentWindowAdaptiveInfo1
import me.him188.ani.app.ui.foundation.layout.isWidthAtLeastMedium
import me.him188.ani.app.ui.foundation.layout.rememberLayerWindow
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * 手机的排法: 触屏 ([LocalTvTouchInputEnabled]) 且窗口窄于中等宽度 (600dp) —— iPhone、装了电视包的安卓手机.
 * 电视、平板 (横竖都不窄于 600dp) 为 false. 手机上底部标签栏代替侧边栏, 面板弹窗从底下升起 (见 AniCenteredPanelDialog).
 */
@Composable
fun isTouchPhone(): Boolean = LocalTouchPhoneLayout.current ?: isTouchPhone(LocalTvTouchInputEnabled.current)

/** 装配根上算好的 [isTouchPhone] (见 [pageLayoutValues]); 没有算好的地方 (预览、测试) 为 null, 当场算 */
private val LocalTouchPhoneLayout = staticCompositionLocalOf<Boolean?> { null }

/**
 * 装配根上 (界面缩放已经落到 LocalDensity 之后) 按页面那一层的窗口算一次: 是不是手机的排法 ([isTouchPhone]) 与窗口尺寸 (pageWindow),
 * 返回的几个值放进根上那个 CompositionLocalProvider ([touchInput] 同那里给 [LocalTvTouchInputEnabled] 的), 下面所有页面、弹窗与弹层都照这一份 ——
 * iOS 上弹窗那一层自己的窗口尺寸跟页面的对不上 (iPad 分屏时), 在弹窗里重算的话页面是手机的排法、弹窗却按平板排 (从中间出来)。
 * 换了排法 (转屏、分屏) 时记一行, 弹窗排得不对时对照 PageWindow 那一行 (弹窗那一层的尺寸)。
 */
@Composable
fun pageLayoutValues(touchInput: Boolean): Array<ProvidedValue<*>> {
    val window = rememberLayerWindow()
    val phone = isTouchPhone(touchInput)
    LaunchedEffect(phone, window) {
        logger.info { "Page layout: phone=$phone, window ${window.containerSize} px at density ${window.density.density} (${window.width} x ${window.height})" }
    }
    return arrayOf(LocalTouchPhoneLayout provides phone, LocalPageWindow provides window)
}

private val logger = logger("TouchPhone")

/** 装配根上还没放进 [pageLayoutValues] 时用: 按 [touchInput] 与此刻的窗口算是不是手机的排法 (同 [isTouchPhone]). */
@Composable
fun isTouchPhone(touchInput: Boolean): Boolean = touchInput && !currentWindowAdaptiveInfo1().isWidthAtLeastMedium

/**
 * 手机上的界面行为: 有上游手机写法的弹窗照上游 ([AniUiBehavior.panelsAsCenteredDialogs] 用上游的值) —— 详情页与人物页的「查看全部」、评论,
 * 设置里的选择弹窗等开底部弹层; 上游没有的面板 (订阅、通知、选源等) 不看这一项, 仍由 AniCenteredPanelDialog 换成手机的底部面板.
 * 不是手机时原样. 装配根上 [touchInput] 与 [LocalTvTouchInputEnabled] 在同一层提供, 所以由调用方给.
 */
@Composable
fun AniUiBehavior.forTouchPhone(touchInput: Boolean): AniUiBehavior =
    if (isTouchPhone(touchInput)) copy(panelsAsCenteredDialogs = AniUiBehavior.Default.panelsAsCenteredDialogs) else this
