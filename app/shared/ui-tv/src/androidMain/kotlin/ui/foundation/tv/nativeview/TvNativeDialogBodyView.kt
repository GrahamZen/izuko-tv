/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.content.Context
import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup

/** 给一项焦点的结果: 给上了 / 有这一项但还没排出来 (排好再给) / 没有这一项 */
internal enum class TvNativeFocusAttempt { FOCUSED, WAITING, MISSING }

/**
 * 原生弹窗内容 (列表框等, 挂在 Compose 弹窗的 AndroidView 里) 的基类: 按键、落点、停放与盖住. 子类管排版与各块怎么走.
 *
 * - **方向键全部在这里判**: 交给子类的 [navigate] (held = 按住的连发, repeatCount > 0), 一律吃掉 —— 不吃的话 Compose 会按屏幕位置找焦点,
 *   跳出原生内容. 焦点停在视图自己身上 (停放) 或不在里面时, 方向键先落到该落的地方 ([focusEntry]).
 * - **确定键抬起才算**: 记下按下时持焦的那一项, 抬起时还是它才点 (打开弹窗的那次确定键的抬起不算); 按住到阈值是长按 ([longPressOf], 判定同
 *   [TvNativeConfirmKey]). 点击走那一项的 performClick (同触屏点), 子类在点击回调里报事件. 返回键不吃 (交给弹窗关掉).
 * - **落点** ([TvNativeLanding], 见 [applyLanding]): 令牌换了才落一次; 要落的那一项还没有时先落后备、挂着等它来, 排出来再给
 *   (子类排版完成时调 [resolveLanding]); 用户新按下方向键或确定键就作废. 触屏上不落 (控件不拿焦点).
 * - **停放** ([park]): 持焦的那一项马上要拿掉、新的还没排好时, 焦点先停在视图自己身上 (不停的话系统会把焦点塞给随便哪个视图), 落好了放开.
 * - **盖住** ([covered]): 窗口被叠在上面的小窗 (长按开的详情) 拿走了焦点时, 焦点还在这里 (小窗关掉接着用), 但聚焦的样子不画
 *   (不然两层都画着焦点); 刚打开、窗口还没拿到焦点的那一两帧不算.
 * - 新排出来的项不往上报「有可聚焦的视图了」, 免得系统抢在落点之前把焦点塞过去.
 */
internal abstract class TvNativeDialogBodyView(context: Context) : ViewGroup(context) {
    var listener: TvNativeDialogListener? = null

    /** 触屏 (平板模式): 控件不拿焦点, 不落焦点 */
    protected abstract val touch: Boolean

    /** 有没有 id 为 [id] 的一项 (列表项、签、控件; 按最新交来的内容算, 不管排没排出来) */
    protected abstract fun hasId(id: String): Boolean

    /** 焦点给 id 为 [id] 的那一项 */
    protected abstract fun focusId(id: String): TvNativeFocusAttempt

    /** 方向键 [code] (焦点在里面的某一项上时): [held] = 按住的连发 */
    protected abstract fun navigate(code: Int, held: Boolean)

    /** 焦点不在里面 (或停在自己身上) 时按了键、又没有要落的: 落到默认的那一项; 落上了返回 true */
    protected abstract fun focusEntry(): Boolean

    /** 确定键在 [view] 上按住到阈值时做什么; null = 这一项不能长按 */
    protected abstract fun longPressOf(view: View): (() -> Unit)?

    /** [covered] 变了: 交给各个控件 */
    protected abstract fun onCoveredChanged(covered: Boolean)

    /** 挂着的落点; [fromContent] = 宿主交来的 (同一个令牌的新内容会更新它), 否则是视图自己要落的 (持焦的那一项没了) */
    private class Pending(val target: String?, val fallback: List<String>, val fromContent: Boolean)

    private var appliedToken: Any? = NO_TOKEN
    private var pending: Pending? = null

    private val confirmKey = TvNativeConfirmKey()
    private var pressed: View? = null

    private var hadWindowFocus = false

    /** 窗口被叠在上面的小窗拿走了焦点, 聚焦的样子不画 (见类注释) */
    protected var covered = false
        private set

    init {
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
    }

    /** 宿主交来的落点: 令牌换了就挂上; 同一个令牌、还挂着时换成新的目标与后备 (列表补全时第一项可能变). 交完内容后调. */
    protected fun applyLanding(landing: TvNativeLanding?) {
        if (landing == null) return
        if (landing.token != appliedToken) {
            appliedToken = landing.token
            pending = Pending(landing.target, landing.fallback, fromContent = true)
        } else if (pending?.fromContent == true) {
            pending = Pending(landing.target, landing.fallback, fromContent = true)
        }
        resolveLanding()
    }

    /** 视图自己要落的 (持焦的那一项没了): 落 [target], 还没有时落 [fallback]; 同宿主的落点一样等排版、按键作废. */
    protected fun landLater(target: String?, fallback: List<String>) {
        pending = Pending(target, fallback, fromContent = false)
    }

    /** 落点没给要落哪一项时落这一项 (列表里第一个能聚焦的); 还没有为 null */
    protected abstract fun defaultTarget(): String?

    /** 试着落挂着的落点 (内容换了、排版完成、挂上窗口时调) */
    protected fun resolveLanding() {
        val p = pending ?: return
        if (touch) {
            pending = null
            unpark()
            return
        }
        if (!isAttachedToWindow) return
        val pick = tvNativeLandingPick(p.target ?: defaultTarget(), p.fallback, ::hasId)
        val id = pick.id
        if (id != null && !pick.waiting) {
            when (focusId(id)) {
                TvNativeFocusAttempt.FOCUSED -> {
                    pending = null
                    unpark()
                }

                // 排出来再给 (排版完成时再调这里)
                TvNativeFocusAttempt.WAITING -> {}
                TvNativeFocusAttempt.MISSING -> pending = null
            }
            return
        }
        // 要落的还没有: 焦点没处放 (还没进来、停在自己身上) 时先落后备, 挂着等它来
        if (id != null && (!hasFocus() || isFocused)) focusId(id)
        if (hasFocus() && !isFocused) unpark()
    }

    /** 焦点暂停在视图自己身上 (焦点所在的那一项马上要拿掉, 新的还没排好) */
    protected fun park() {
        if (touch || isFocused) return
        descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        isFocusable = true
        // 窗口在触摸模式里 (仪器测试、点过触屏的电视) 也停得住
        isFocusableInTouchMode = true
        requestFocus()
    }

    /** 放开停放: 焦点已经落到里面的一项上时调 (还停在自己身上时先落到默认那一项) */
    protected fun unpark() {
        if (!isFocusable) return
        if (isFocused && !focusEntry()) return
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        isFocusable = false
        isFocusableInTouchMode = false
    }

    /** 焦点停在视图自己身上 */
    protected val parked: Boolean get() = isFocused

    override fun focusableViewAvailable(v: View?) = Unit

    /**
     * 窗口要给这里焦点 (打开弹窗时、叠在上面的小窗关掉窗口拿回焦点时): 里面已经有焦点的不动; 没有的落挂着的落点 (没有就落默认那一项),
     * 还落不了时先停在自己身上.
     */
    override fun onRequestFocusInDescendants(direction: Int, previouslyFocusedRect: Rect?): Boolean {
        if (hasFocus() && !isFocused) return true
        if (touch) return false
        resolveLanding()
        if (hasFocus() && !isFocused) return true
        if (pending == null && focusEntry()) return true
        park()
        return isFocused
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // 这时子视图还没挂上 (先挂父视图): 给它们焦点窗口不知道 (不发全局焦点变化), Compose 随后会按位置把焦点挪走. 挂完这一轮再落
        post(resolveAfterAttach)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(resolveAfterAttach)
        super.onDetachedFromWindow()
    }

    private val resolveAfterAttach = Runnable { resolveLanding() }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) hadWindowFocus = true
        val value = !hasWindowFocus && hadWindowFocus
        if (value != covered) {
            covered = value
            onCoveredChanged(value)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (event.action == KeyEvent.ACTION_DOWN) onDirection(event.keyCode, held = event.repeatCount > 0)
                return true
            }

            else -> if (tvNativeIsConfirmKey(event.keyCode)) {
                handleConfirm(event)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun onDirection(code: Int, held: Boolean) {
        // 用户自己走了: 挂着的落点作废
        if (!held) pending = null
        if (isFocused || !hasFocus()) {
            resolveLanding()
            if ((isFocused || !hasFocus()) && focusEntry()) unpark()
            return
        }
        navigate(code, held)
    }

    private fun handleConfirm(event: KeyEvent) {
        val focused = findFocus()
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    pending = null
                    confirmKey.reset()
                    pressed = focused?.takeIf { it !== this }
                }
                val p = pressed ?: return
                if (p !== focused) return
                confirmKey.onKey(p, event, longPressOf(p))
            }

            KeyEvent.ACTION_UP -> {
                val p = pressed
                pressed = null
                // 按下不是在这里 (打开弹窗的那次确定键)、按着时焦点走了: 不算
                if (p == null || p !== focused) {
                    confirmKey.reset()
                    p?.isPressed = false
                    return
                }
                confirmKey.onKey(p, event, null)
            }
        }
    }

    private companion object {
        val NO_TOKEN = Any()
    }
}
