/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.view.MotionEvent
import android.view.View

/*
 * 订阅详情 (hero 态) 里的按钮与列表行在触屏上的焦点 (同 hero 按钮与卡片, 见 TvNativeHeroButton): 触摸模式下也可聚焦, 按下即聚焦, 抬起照常点击;
 * 焦点样式不画, 只在按住时亮 ([tvSubscribeLit]): 触屏上没有触摸就没有焦点效果 (进详情、关掉弹窗回来时程序送的焦点不显示).
 *
 * 触摸模式下不可聚焦的话, 手指一按下系统进触摸模式, 持焦的按钮当场丢焦点; 根部随即把输入模式请求回键盘 (见 tvTouchKeyboardMode),
 * 系统按默认落点重新送焦, 落到淡没的卡片墙第一张上, 详情跟着换成第一部. 电视不进触摸模式, 不受影响.
 */

/** 设可聚焦, 触摸模式下同样可聚焦. */
internal fun View.setTvSubscribeFocusable(focusable: Boolean) {
    isFocusable = focusable
    isFocusableInTouchMode = focusable
}

/** 这时画不画亮的样子: 触屏 ([touch]) 上照按住没有, 电视上照焦点 */
internal fun View.tvSubscribeLit(touch: Boolean): Boolean = if (touch) isPressed else isFocused

/** 在 [View.onTouchEvent] 开头调用: 按下时先把焦点拿到自己身上, 抬起就是点击 (否则触摸模式下第一下只聚焦不点击). */
internal fun View.focusOnTvSubscribeTouchDown(event: MotionEvent) {
    if (event.actionMasked == MotionEvent.ACTION_DOWN && isFocusable && !isFocused) requestFocus()
}
