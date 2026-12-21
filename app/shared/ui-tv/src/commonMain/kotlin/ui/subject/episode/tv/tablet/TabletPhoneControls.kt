/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.ui.danmaku.DanmakuEditorState
import me.him188.ani.app.ui.foundation.icons.AniIcons
import me.him188.ani.app.ui.foundation.icons.SubtitleGear
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.episode_danmaku
import me.him188.ani.app.ui.lang.subject_episode_fast_forward_seconds
import me.him188.ani.app.ui.lang.video_player_enter_picture_in_picture
import me.him188.ani.app.ui.lang.video_player_tv_restart
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subject.episode.tv.TvPlayerOverlayState
import me.him188.ani.app.ui.subject.episode.tv.remote.TvRemoteCastButton
import org.jetbrains.compose.resources.stringResource

/**
 * 手机竖着拿、非全屏 (视频整屏宽、只有两百来 dp 高) 的排法: 画面上只有上下各一排, 不写标题 (视频下面就是), 弹幕在画面外面.
 *
 * - 顶上 [TabletPhoneTopRow]: 返回; 靠右是从头开始 · 快进 N 秒 · 倍速 · (在一起看的房间里时) 人数 · 隔空播放 · 投屏 · 字幕 / 音轨 · 小窗 · 画质增强 · ⋮.
 * - 底下 [TabletPhoneBottomRow]: 播放 / 暂停 · 进度条 · 全屏.
 * - 视频下沿 [TabletPhoneDanmakuRow]: 发弹幕 · 弹幕开关 · 弹幕面板, 不跟着下面的内容滚.
 *
 * 下一集不放: 选集就在视频下面. 全屏 (横竖都算) 与平板照 [TabletPlayerControls] 的排法.
 */
@Composable
internal fun tabletPhoneLayout(tablet: TabletPlayerState): Boolean = isTouchPhone() && !tablet.fullScreen

/** 顶上那一排里放不下时能收进 ⋮ 的几颗. */
internal enum class TabletPhoneTopAction { RESTART, SKIP, PICTURE_IN_PICTURE }

/** 放不下时收的先后: 从头开始用得最少; 快进 N 秒每集都用, 最后才收. */
private val PHONE_TOP_DROP_ORDER =
    listOf(TabletPhoneTopAction.RESTART, TabletPhoneTopAction.PICTURE_IN_PICTURE, TabletPhoneTopAction.SKIP)

/** 写字的按钮 (倍速、字幕、音轨) 左右各收窄多少: 它们自带的左右留白比一排图标之间的间隔宽. */
private val PHONE_TEXT_BUTTON_TRIM = 8.dp

@Composable
internal fun TabletPhoneTopRow(
    vm: EpisodeViewModel,
    page: EpisodePageState,
    overlay: TvPlayerOverlayState,
    tablet: TabletPlayerState,
    pictureInPicture: TabletPictureInPicture?,
    sizes: TabletControlSizes,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 遥控模式只留接得到电视上的 (同 TabletTopBar)
    val remote = vm.player is TvRemotePlayer
    var dropped by remember { mutableStateOf(emptySet<TabletPhoneTopAction>()) }
    val trimmed = Modifier.trimSides(PHONE_TEXT_BUTTON_TRIM)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Row(
            modifier.padding(start = sizes.edge - 4.dp, end = sizes.edge - 8.dp, top = sizes.edge / 2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TabletBackButton(sizes, onBack)
            TabletOverflowRow(PHONE_TOP_DROP_ORDER, onDropped = { dropped = it }, Modifier.weight(1f)) {
                Box(Modifier.layoutId(TabletPhoneTopAction.RESTART)) { TabletRestartButton(vm, sizes) }
                Box(Modifier.layoutId(TabletPhoneTopAction.SKIP)) { TabletSkipOpEdButton(vm, sizes) }
                TabletSpeedSwitcher(vm, overlay, trimmed)
                if (!remote) {
                    TabletTogetherStatus(sizes, Modifier.padding(horizontal = 4.dp), countOnly = true)
                    TabletAirPlayButton(sizes)
                }
                TvRemoteCastButton(overlay, sizes)
                TabletTrackSwitchers(vm, overlay, trimmed)
                if (pictureInPicture?.isSupported == true) {
                    Box(Modifier.layoutId(TabletPhoneTopAction.PICTURE_IN_PICTURE)) {
                        TabletPictureInPictureButton(pictureInPicture, sizes)
                    }
                }
                TabletVideoEnhancementButton(vm.videoEnhancement, overlay, sizes)
                if (!remote) {
                    TabletMoreMenu(
                        vm, page, overlay, tablet, sizes,
                        overflow = TabletPhoneTopAction.entries.filter { it in dropped }.map { action ->
                            when (action) {
                                TabletPhoneTopAction.RESTART ->
                                    TabletMenuAction(Icons.Rounded.Replay, stringResource(Lang.video_player_tv_restart)) { vm.player.seekTo(0) }

                                TabletPhoneTopAction.SKIP -> {
                                    val seconds = vm.videoScaffoldConfig.opEdSkipDuration.inWholeSeconds
                                    TabletMenuAction(tabletSkipIcon(seconds), stringResource(Lang.subject_episode_fast_forward_seconds, seconds)) {
                                        vm.onClickSkipOpEd(vm.player.currentPositionMillis.value)
                                    }
                                }

                                TabletPhoneTopAction.PICTURE_IN_PICTURE ->
                                    TabletMenuAction(
                                        Icons.Rounded.PictureInPictureAlt, stringResource(Lang.video_player_enter_picture_in_picture),
                                    ) { pictureInPicture?.enter() }
                            }
                        },
                    )
                }
            }
        }
    }
}

/** 底下一排: 播放 / 暂停 · 进度条 ([progress], 带两端的时间) · 全屏. */
@Composable
internal fun TabletPhoneBottomRow(
    vm: EpisodeViewModel,
    tablet: TabletPlayerState,
    sizes: TabletControlSizes,
    progress: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Row(
            modifier.padding(start = sizes.edge - 8.dp, end = sizes.edge - 8.dp, bottom = sizes.edge / 2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TabletPlayPauseButton(vm, sizes)
            progress(Modifier.weight(1f))
            TabletFullScreenButton(tablet, sizes)
        }
    }
}

/**
 * 视频下沿那一行弹幕: 发弹幕的输入框 · 弹幕开关 · 弹幕面板 (列表与设置). 遥控模式不放面板: 列表、设置、导入都是这台设备的;
 * 发弹幕与开关作用在电视上. 打开盖住视频下面的面板时收起输入框.
 */
@Composable
internal fun TabletPhoneDanmakuRow(
    vm: EpisodeViewModel,
    page: EpisodePageState,
    overlay: TvPlayerOverlayState,
    tablet: TabletPlayerState,
    danmakuEditorState: DanmakuEditorState,
    modifier: Modifier = Modifier,
) {
    val sizes = TabletControlSizes.Phone
    LaunchedEffect(tablet, overlay) {
        snapshotFlow { tablet.shownPanel != null }.collect { covered -> if (covered) overlay.danmakuInputExpanded = false }
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TabletDanmakuInput(
            vm, overlay, danmakuEditorState, TabletDanmakuInputColors.onPage(), height = 36.dp,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        TabletDanmakuToggleButton(vm, page, sizes)
        if (vm.player !is TvRemotePlayer) {
            TabletBarButton(AniIcons.SubtitleGear, stringResource(Lang.episode_danmaku), sizes) {
                tablet.toggle(TabletSidePanel.DANMAKU)
            }
        }
    }
}

/**
 * 靠右的一排, 放不下时按 [dropOrder] 一颗颗收掉 (按 `Modifier.layoutId` 认), 收掉了哪几颗报给 [onDropped] (在测量时报, 只在点开菜单时读).
 * 别的都收完还放不下时从左边排起, 右边的超出去.
 */
@Composable
internal fun <K : Any> TabletOverflowRow(
    dropOrder: List<K>,
    onDropped: (Set<K>) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val items = measurables.map { it.layoutId to it.measure(Constraints(maxHeight = constraints.maxHeight)) }
        val dropped = tabletOverflowDropped(items.map { (id, placeable) -> id to placeable.width }, constraints.maxWidth, dropOrder)
        onDropped(dropped)
        val kept = items.filter { (id, _) -> id !in dropped }.map { it.second }
        val height = (kept.maxOfOrNull { it.height } ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, height) {
            var x = (constraints.maxWidth - kept.sumOf { it.width }).coerceAtLeast(0)
            for (placeable in kept) {
                placeable.placeRelative(x, (height - placeable.height) / 2)
                x += placeable.width
            }
        }
    }
}

/** 一排里各颗的宽 [widths] (键, 宽) 放进 [available] 要收掉哪几颗: 按 [dropOrder] 收到放得下为止, 不在这一排里的不算. */
internal fun <K : Any> tabletOverflowDropped(widths: List<Pair<Any?, Int>>, available: Int, dropOrder: List<K>): Set<K> {
    var total = widths.sumOf { it.second }
    return buildSet {
        for (key in dropOrder) {
            if (total <= available) break
            val width = widths.firstOrNull { it.first == key }?.second ?: continue
            total -= width
            add(key)
        }
    }
}

/** 占的宽左右各收掉 [by], 内容照原样画 (超出的部分压在两边的空处上), 能点的范围也还是原来那么大. */
private fun Modifier.trimSides(by: Dp): Modifier = layout { measurable, constraints ->
    val cut = by.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = cut * 2))
    layout((placeable.width - cut * 2).coerceAtLeast(0), placeable.height) { placeable.placeRelative(-cut, 0) }
}
