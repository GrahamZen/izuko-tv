/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.foundation.widgets.aniVerticalScrollFade
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_episode_close
import me.him188.ani.app.ui.lang.subject_episode_fast_forward_seconds
import me.him188.ani.app.ui.lang.tablet_player_fullscreen
import me.him188.ani.app.ui.lang.tablet_player_stats
import me.him188.ani.app.ui.lang.touch_shortcut_back
import me.him188.ani.app.ui.lang.touch_shortcut_danmaku
import me.him188.ani.app.ui.lang.touch_shortcut_episodes
import me.him188.ani.app.ui.lang.touch_shortcut_help
import me.him188.ani.app.ui.lang.touch_shortcut_hold
import me.him188.ani.app.ui.lang.touch_shortcut_hold_action
import me.him188.ani.app.ui.lang.touch_shortcut_jump
import me.him188.ani.app.ui.lang.touch_shortcut_play_pause
import me.him188.ani.app.ui.lang.touch_shortcut_seek
import me.him188.ani.app.ui.lang.touch_shortcut_space
import me.him188.ani.app.ui.lang.touch_shortcut_speed
import me.him188.ani.app.ui.lang.touch_shortcut_speed_reset
import me.him188.ani.app.ui.lang.touch_shortcut_speed_set
import me.him188.ani.app.ui.lang.touch_shortcut_title
import me.him188.ani.app.ui.lang.touch_shortcut_volume
import me.him188.ani.app.ui.lang.video_player_mute
import me.him188.ani.app.ui.lang.video_player_screenshot
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subject.episode.tv.TvPlayerOverlayState
import me.him188.ani.app.utils.formatSpeedValue
import me.him188.ani.app.videoplayer.ui.BindPlayerKeys
import me.him188.ani.app.videoplayer.ui.nextPlaybackSpeed
import org.jetbrains.compose.resources.stringResource
import org.openani.mediamp.togglePlayWhenReady

/** 快捷键里要用到播放页手势那一套记账的几样 (由 TvEpisodeScreen 接上): 跳转同双击两侧, 按住 → 同按住画面倍速. */
internal class TabletKeyboardPlayback(
    val seek: (deltaMillis: Long) -> Unit,
    val beginHold: () -> Unit,
    /** 返回这一次按住有没有真的倍速放过. */
    val endHold: () -> Boolean,
    val pictureFocused: () -> Boolean,
)

/**
 * 平板 (与接了键盘的手机) 播放页的键盘快捷键: 登记给播放页外层的 `PlayerKeyboardScope`, 打字时不生效. 键位见 [TabletShortcut],
 * 返回键与 Esc 另走 [TabletPlayerBackKeys]. 画面上的锁屏只锁触摸, 不锁键盘.
 *
 * 做的事都与画面上的按钮、手势相同, 调音量与倍速时出同样的指示. [TabletPlayerState.shortcutsShown] 为真时列出全部快捷键.
 */
@Composable
internal fun TabletPlayerKeyboard(
    vm: EpisodeViewModel,
    page: EpisodePageState,
    overlay: TvPlayerOverlayState,
    tablet: TabletPlayerState,
    playback: TabletKeyboardPlayback,
    levels: TabletLevelGestures?,
    takeScreenshot: (() -> Unit)?,
    openJump: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val speed = rememberTabletSpeedController(vm)
    fun setSpeed(value: Float) {
        speed ?: return
        val inRange = value.coerceIn(speed.speedRange)
        speed.commitSpeed(inRange)
        levels?.indicator?.let { scope.launch { it.showPlaybackSpeed(inRange) } }
    }

    val actions = rememberUpdatedState(object : TabletShortcutActions {
        override fun seek(deltaMillis: Long) = playback.seek(deltaMillis)
        override fun beginHold() = playback.beginHold()
        override fun endHold() = playback.endHold()
        override fun pictureFocused() = playback.pictureFocused()
        override fun changeVolume(up: Boolean, fine: Boolean) {
            levels?.stepVolume(up, fine)
        }

        override fun perform(shortcut: TabletShortcut) {
            when (shortcut) {
                TabletShortcut.PLAY_PAUSE -> {
                    val pausing = vm.player.state.value.playWhenReady
                    vm.player.togglePlayWhenReady()
                    // 同双击画面: 暂停时唤出控件, 恢复播放不唤出
                    if (pausing) overlay.showControls(focusProgress = false)
                }

                TabletShortcut.MUTE -> levels?.toggleMute()
                TabletShortcut.FULL_SCREEN -> tablet.toggleFullScreen()
                TabletShortcut.DANMAKU -> vm.setDanmakuEnabled(!page.danmakuEnabled)
                TabletShortcut.SCREENSHOT -> takeScreenshot?.invoke()
                TabletShortcut.PREVIOUS_EPISODE -> vm.episodeSelectorState.run { if (hasPrevEpisode) selectPrev() }
                TabletShortcut.NEXT_EPISODE -> vm.episodeSelectorState.run { if (hasNextEpisode) selectNext() }
                TabletShortcut.JUMP_TO_TIME -> openJump()
                TabletShortcut.SLOWER -> speed?.let { setSpeed(nextPlaybackSpeed(it.currentSpeed, it.speedRange, -1)) }
                TabletShortcut.FASTER -> speed?.let { setSpeed(nextPlaybackSpeed(it.currentSpeed, it.speedRange, 1)) }
                TabletShortcut.ORIGINAL_SPEED, TabletShortcut.SPEED_1 -> setSpeed(1f)
                TabletShortcut.SPEED_2 -> setSpeed(2f)
                TabletShortcut.SPEED_3 -> setSpeed(3f)
                TabletShortcut.STATS -> overlay.showPlayerStats = !overlay.showPlayerStats
                TabletShortcut.HELP -> tablet.shortcutsShown = true
                TabletShortcut.SKIP_OP_ED -> vm.onClickSkipOpEd(vm.player.currentPositionMillis.value)
            }
        }
    })
    val shortcuts = remember { TabletPlayerShortcuts(DelegatingShortcutActions { actions.value }) }
    BindPlayerKeys(vm.playerControllerState, shortcuts::onKey, shortcuts::cancel)

    if (tablet.shortcutsShown) {
        TabletShortcutsDialog(
            skipSeconds = vm.videoScaffoldConfig.opEdSkipDuration.inWholeSeconds,
            holdSpeed = vm.videoScaffoldConfig.fastForwardSpeed,
            screenshot = takeScreenshot != null,
            onDismiss = { tablet.shortcutsShown = false },
        )
    }
}

/** 每次都转给此刻那一份: [TabletPlayerShortcuts] 记着按住的键, 不能随重组换掉. */
private class DelegatingShortcutActions(private val current: () -> TabletShortcutActions) : TabletShortcutActions {
    override fun perform(shortcut: TabletShortcut) = current().perform(shortcut)
    override fun seek(deltaMillis: Long) = current().seek(deltaMillis)
    override fun beginHold() = current().beginHold()
    override fun endHold() = current().endHold()
    override fun changeVolume(up: Boolean, fine: Boolean) = current().changeVolume(up, fine)
    override fun pictureFocused() = current().pictureFocused()
}

/** 全部快捷键: 左边键名, 右边做什么. 在播放页按 ? 或 ⋮ 里点「键盘快捷键」打开 (接了键盘时才有那一行). */
@Composable
internal fun TabletShortcutsDialog(skipSeconds: Long, holdSpeed: Float, screenshot: Boolean, onDismiss: () -> Unit) {
    val rows = buildList {
        add(listOf(stringResource(Lang.touch_shortcut_space), TabletShortcut.PLAY_PAUSE.caps) to stringResource(Lang.touch_shortcut_play_pause))
        add(listOf("←", "→") to stringResource(Lang.touch_shortcut_seek, TabletPlayerShortcuts.ARROW_SEEK_MILLIS / 1000))
        add(listOf("J", "L") to stringResource(Lang.touch_shortcut_seek, TabletPlayerShortcuts.LETTER_SEEK_MILLIS / 1000))
        add(listOf(stringResource(Lang.touch_shortcut_hold, "→")) to stringResource(Lang.touch_shortcut_hold_action, holdSpeed.formatSpeedValue()))
        add(listOf(TabletShortcut.SKIP_OP_ED.caps) to stringResource(Lang.subject_episode_fast_forward_seconds, skipSeconds))
        add(listOf("↑", "↓") to stringResource(Lang.touch_shortcut_volume))
        add(listOf(TabletShortcut.MUTE.caps) to stringResource(Lang.video_player_mute))
        add(listOf(TabletShortcut.FULL_SCREEN.caps) to stringResource(Lang.tablet_player_fullscreen))
        add(listOf(TabletShortcut.DANMAKU.caps) to stringResource(Lang.touch_shortcut_danmaku))
        if (screenshot) add(listOf(TabletShortcut.SCREENSHOT.caps) to stringResource(Lang.video_player_screenshot))
        add(listOf(TabletShortcut.PREVIOUS_EPISODE.caps, TabletShortcut.NEXT_EPISODE.caps) to stringResource(Lang.touch_shortcut_episodes))
        add(listOf(TabletShortcut.JUMP_TO_TIME.caps) to stringResource(Lang.touch_shortcut_jump))
        add(listOf(TabletShortcut.SLOWER.caps, TabletShortcut.FASTER.caps) to stringResource(Lang.touch_shortcut_speed))
        add(listOf(TabletShortcut.ORIGINAL_SPEED.caps) to stringResource(Lang.touch_shortcut_speed_reset))
        add(
            listOf(TabletShortcut.SPEED_1.caps, TabletShortcut.SPEED_2.caps, TabletShortcut.SPEED_3.caps) to
                stringResource(Lang.touch_shortcut_speed_set),
        )
        add(listOf(TabletShortcut.STATS.caps) to stringResource(Lang.tablet_player_stats))
        add(listOf("Esc") to stringResource(Lang.touch_shortcut_back))
        add(listOf(TabletShortcut.HELP.caps) to stringResource(Lang.touch_shortcut_help))
    }
    val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }
    // 横着的平板上一列比屏幕还高: 分成两列, 左边排完排右边
    val columns = if (window.width > window.height && window.width >= SHORTCUT_TWO_COLUMNS_WIDTH) 2 else 1
    AniAlertDialog(
        onDismissRequest = onDismiss,
        modifier = if (columns == 2) Modifier.width(SHORTCUT_TWO_COLUMNS_WIDTH) else Modifier,
        title = { Text(stringResource(Lang.touch_shortcut_title)) },
        text = {
            val scroll = rememberScrollState()
            Row(
                Modifier.fillMaxWidth().heightIn(max = window.height * SHORTCUT_LIST_MAX_HEIGHT_FRACTION)
                    .aniVerticalScrollFade(scroll).verticalScroll(scroll),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                for (column in rows.chunked((rows.size + columns - 1) / columns)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        for ((caps, action) in column) ShortcutRow(caps, action)
                    }
                }
            }
        },
        confirmButton = { AniTextButton(onClick = onDismiss) { Text(stringResource(Lang.subject_episode_close)) } },
        properties = DialogProperties(usePlatformDefaultWidth = columns == 1),
    )
}

@Composable
private fun ShortcutRow(caps: List<String>, action: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(SHORTCUT_KEYS_WIDTH), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (cap in caps) ShortcutKeyCap(cap)
        }
        Text(action, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ShortcutKeyCap(text: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = LocalContentColor.current.copy(alpha = 0.08f),
        contentColor = LocalContentColor.current,
        border = BorderStroke(0.5.dp, LocalContentColor.current.copy(alpha = 0.24f)),
    ) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

private val SHORTCUT_KEYS_WIDTH = 124.dp

/** 分两列时弹窗的宽度. */
private val SHORTCUT_TWO_COLUMNS_WIDTH = 720.dp

/** 列表最多占窗口高度的这么多, 再多就滚动: 弹窗上下留出边. */
private const val SHORTCUT_LIST_MAX_HEIGHT_FRACTION = 0.6f

/** 这台设备此刻接着键盘 (带字母键的那种): 决定 ⋮ 里列不列「键盘快捷键」. */
@Composable
internal expect fun hardwareKeyboardAttached(): Boolean
