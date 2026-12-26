/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/**
 * 平板 (与接了键盘的手机) 播放页的快捷键, 键位同电脑版; 方向键、音量与回车另有判断 (见 [TabletPlayerShortcuts]).
 * [caps] 是快捷键列表里写的键名, 换界面语言也不变.
 */
internal enum class TabletShortcut(val caps: String, val keys: List<Key> = emptyList()) {
    PLAY_PAUSE("K", listOf(Key.Spacebar, Key.K)),
    MUTE("M", listOf(Key.M)),
    FULL_SCREEN("F", listOf(Key.F)),
    DANMAKU("D", listOf(Key.D)),
    SCREENSHOT("S", listOf(Key.S)),
    PREVIOUS_EPISODE("P", listOf(Key.P, Key.PageUp, Key.NumPadPageUp)),
    NEXT_EPISODE("N", listOf(Key.N, Key.PageDown, Key.NumPadPageDown)),
    JUMP_TO_TIME("G", listOf(Key.G)),
    SLOWER("[", listOf(Key.LeftBracket, Key.X)),
    FASTER("]", listOf(Key.RightBracket, Key.C)),
    ORIGINAL_SPEED("\\", listOf(Key.Backslash, Key.Z)),
    SPEED_1("1", listOf(Key.One, Key.NumPad1)),
    SPEED_2("2", listOf(Key.Two, Key.NumPad2)),
    SPEED_3("3", listOf(Key.Three, Key.NumPad3)),
    STATS("I", listOf(Key.I)),
    HELP("?", listOf(Key.Slash)),

    /** 快进 N 秒 (跳过片头片尾那一段, 同底下那一排的按钮). 只由 Shift + → 触发. */
    SKIP_OP_ED("Shift + →"),
    ;

    companion object {
        private val byKey = entries.flatMap { shortcut -> shortcut.keys.map { it to shortcut } }.toMap()

        fun of(key: Key): TabletShortcut? = byKey[key]
    }
}

/** 快捷键要做的事, 由播放页接上 (见 [TabletPlayerKeyboard]). */
internal interface TabletShortcutActions {
    fun perform(shortcut: TabletShortcut)

    /** 跳 [deltaMillis] (负数是后退). */
    fun seek(deltaMillis: Long)

    /** 按住 → 开始 / 松开. [endHold] 返回这一次按住有没有真的倍速放过; 没有就是短按. */
    fun beginHold()
    fun endHold(): Boolean

    fun changeVolume(up: Boolean, fine: Boolean)

    /** 焦点在画面上, 不在哪颗按钮上: 这时回车切换全屏, 否则留给那颗按钮. */
    fun pictureFocused(): Boolean
}

/**
 * 按键怎么变成 [TabletShortcutActions]:
 * - ← 与 J / L 按下就跳, 按住不连着跳 (iPad 的键盘没有连发, 安卓有, 两边一致);
 * - → 短按松开时跳, 按住倍速放到松开; Shift + → 是快进 N 秒;
 * - ↑ / ↓ 按下就调一档, 按住时跟着连发走, Shift 是微调;
 * - 其余的松开时才做: 打开输入框的那几个不会把这个键打进去.
 */
internal class TabletPlayerShortcuts(private val actions: TabletShortcutActions) {
    private val held = mutableSetOf<Key>()
    private var holding = false
    private var skipping = false

    fun onKey(event: KeyEvent): Boolean = when (event.type) {
        KeyEventType.KeyDown -> onDown(event, first = event.key !in held).also { if (it) held += event.key }
        KeyEventType.KeyUp -> held.remove(event.key).also { if (it) onUp(event.key) }
        else -> false
    }

    fun cancel() {
        held.clear()
        skipping = false
        if (holding) {
            holding = false
            actions.endHold()
        }
    }

    private fun onDown(event: KeyEvent, first: Boolean): Boolean {
        when (event.key) {
            Key.DirectionLeft -> if (first) actions.seek(-ARROW_SEEK_MILLIS)
            Key.J -> if (first) actions.seek(-LETTER_SEEK_MILLIS)
            Key.L -> if (first) actions.seek(LETTER_SEEK_MILLIS)
            Key.DirectionRight -> if (first) {
                if (event.isShiftPressed) {
                    skipping = true
                } else {
                    holding = true
                    actions.beginHold()
                }
            }

            Key.DirectionUp -> actions.changeVolume(up = true, fine = event.isShiftPressed)
            Key.DirectionDown -> actions.changeVolume(up = false, fine = event.isShiftPressed)
            Key.Enter, Key.NumPadEnter -> return actions.pictureFocused()
            else -> return TabletShortcut.of(event.key) != null
        }
        return true
    }

    private fun onUp(key: Key) {
        when (key) {
            Key.DirectionRight -> when {
                skipping -> {
                    skipping = false
                    actions.perform(TabletShortcut.SKIP_OP_ED)
                }

                holding -> {
                    holding = false
                    if (!actions.endHold()) actions.seek(ARROW_SEEK_MILLIS)
                }
            }

            Key.Enter, Key.NumPadEnter -> actions.perform(TabletShortcut.FULL_SCREEN)
            else -> TabletShortcut.of(key)?.let(actions::perform)
        }
    }

    companion object {
        /** ← / → 与 J / L 一下跳多少 (同电脑版). */
        const val ARROW_SEEK_MILLIS = 5_000L
        const val LETTER_SEEK_MILLIS = 10_000L
    }
}
