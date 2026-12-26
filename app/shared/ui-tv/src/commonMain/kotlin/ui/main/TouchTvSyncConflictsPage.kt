/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */


package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.sync.TvSyncConflict
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.domain.tvremote.sync.TvSyncSide
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.media_selector_manual_remember_selection
import me.him188.ani.app.ui.lang.settings_media_alliance
import me.him188.ani.app.ui.lang.settings_media_auto_enable_last
import me.him188.ani.app.ui.lang.settings_media_excluded_alliance
import me.him188.ani.app.ui.lang.settings_media_excluded_title
import me.him188.ani.app.ui.lang.settings_media_fast_select_web
import me.him188.ani.app.ui.lang.settings_media_hide_no_subtitle
import me.him188.ani.app.ui.lang.settings_media_hide_single_episode
import me.him188.ani.app.ui.lang.settings_media_prefer_seasons
import me.him188.ani.app.ui.lang.settings_media_required_title
import me.him188.ani.app.ui.lang.settings_media_show_disabled
import me.him188.ani.app.ui.lang.settings_media_subtitle_language
import me.him188.ani.app.ui.lang.settings_player_auto_mark_done
import me.him188.ani.app.ui.lang.settings_player_auto_play_next
import me.him188.ani.app.ui.lang.settings_player_auto_skip_op_ed
import me.him188.ani.app.ui.lang.settings_player_auto_switch_media_on_error
import me.him188.ani.app.ui.lang.settings_player_enable_regex_filter
import me.him188.ani.app.ui.lang.settings_player_hls_ad_filter
import me.him188.ani.app.ui.lang.settings_player_long_press_fast_forward_speed
import me.him188.ani.app.ui.lang.settings_player_op_ed_skip_duration
import me.him188.ani.app.ui.lang.settings_player_start_playback_speed
import me.him188.ani.app.ui.lang.settings_player_up_next_tip
import me.him188.ani.app.ui.lang.touch_tv_sync_all_here
import me.him188.ani.app.ui.lang.touch_tv_sync_all_tv
import me.him188.ani.app.ui.lang.touch_tv_sync_here_value
import me.him188.ani.app.ui.lang.touch_tv_sync_save
import me.him188.ani.app.ui.lang.touch_tv_sync_source_order
import me.him188.ani.app.ui.lang.touch_tv_sync_tv_value
import me.him188.ani.app.ui.lang.touch_tv_sync_use_here
import me.him188.ani.app.ui.lang.touch_tv_sync_use_tv
import me.him188.ani.app.ui.lang.tv_settings_form_not_set
import me.him188.ani.app.ui.lang.tv_settings_off
import me.him188.ani.app.ui.lang.tv_settings_on
import me.him188.ani.app.ui.lang.tv_settings_source_kind_order
import me.him188.ani.app.ui.lang.tv_settings_subscription_restore_order
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * 「与其他设备同步」的下一页「与「客厅电视」不一致」: 两边都改过、不知道哪边后改的, 逐处选用这台的还是对方设备的 (也能全用一边的), 点「保存并同步」照选的写到另一边。
 * 没选的先不动, 两边各用各的, 下次还列在这里。
 */
@Composable
internal fun TouchTvSyncConflictsPage(bottomPadding: Dp, onDone: () -> Unit) {
    val sync = remember { GlobalKoin.get<TvRemoteSync>() }
    val state by sync.itemsState.collectAsState()
    // 都一致了 (如在电视上改成了一样的): 没有要选的
    if (state.conflicts.isEmpty()) LaunchedEffect(Unit) { onDone() }
    TouchTvSyncConflictsContent(state.conflicts, bottomPadding) { sides ->
        sync.resolve(sides)
        onDone()
    }
}

@Composable
internal fun TouchTvSyncConflictsContent(conflicts: List<TvSyncConflict>, bottomPadding: Dp, onSave: (Map<TvSyncConflict, TvSyncSide>) -> Unit) {
    // 按哪一处记, 不按内容: 看着这一页时又同步了一次, 选过的还在
    var sides by remember { mutableStateOf(emptyMap<Pair<TvSyncItem, String>, TvSyncSide>()) }
    fun chooseAll(side: TvSyncSide) {
        sides = conflicts.associate { it.place to side }
    }
    Column(Modifier.fillMaxHeight()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (conflicts.size > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton({ chooseAll(TvSyncSide.PHONE) }, Modifier.weight(1f)) { Text(stringResource(Lang.touch_tv_sync_all_here)) }
                FilledTonalButton({ chooseAll(TvSyncSide.TV) }, Modifier.weight(1f)) { Text(stringResource(Lang.touch_tv_sync_all_tv)) }
            }
            for ((item, ofItem) in conflicts.groupBy { it.item }) {
                SectionLabel(stringResource(item.title))
                ofItem.forEach { conflict -> ConflictCard(conflict, sides[conflict.place]) { sides = sides + (conflict.place to it) } }
            }
        }
        val chosen = conflicts.mapNotNull { conflict -> sides[conflict.place]?.let { conflict to it } }.toMap()
        Button(
            onClick = { onSave(chosen) },
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = bottomPadding).heightIn(min = 48.dp),
            enabled = chosen.isNotEmpty(),
        ) { Text(stringResource(Lang.touch_tv_sync_save)) }
    }
}

private val TvSyncConflict.place: Pair<TvSyncItem, String> get() = item to key

/** 一处: 叫什么, 这台的与对方设备的各一行单选 */
@Composable
private fun ConflictCard(conflict: TvSyncConflict, side: TvSyncSide?, onChoose: (TvSyncSide) -> Unit) = Group {
    val separator = stringResource(Lang.list_separator)
    val values = remember(conflict, separator) { tvSyncConflictValues(conflict, separator) }
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(tvSyncConflictName(conflict), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyLarge)
        SideRow(
            values?.first?.let { stringResource(Lang.touch_tv_sync_here_value, it.text()) } ?: stringResource(Lang.touch_tv_sync_use_here),
            selected = side == TvSyncSide.PHONE,
        ) { onChoose(TvSyncSide.PHONE) }
        SideRow(
            values?.second?.let { stringResource(Lang.touch_tv_sync_tv_value, it.text()) } ?: stringResource(Lang.touch_tv_sync_use_tv),
            selected = side == TvSyncSide.TV,
        ) { onChoose(TvSyncSide.TV) }
    }
}

@Composable
private fun SideRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

/** 不一样的那一处叫什么: 设置项写设置里的名字, 弹幕规则写规则, 数据源写它的名字 */
@Composable
private fun tvSyncConflictName(conflict: TvSyncConflict): String =
    FIELD_NAMES[conflict.key]?.let { stringResource(it) } ?: tvSyncConflictDetail(conflict)

@Composable
private fun TvSyncValueText.text(): String = when (this) {
    is TvSyncValueText.Switch -> stringResource(if (on) Lang.tv_settings_on else Lang.tv_settings_off)
    is TvSyncValueText.Plain -> text.ifEmpty { stringResource(Lang.tv_settings_form_not_set) }
}

/** 设置项的键 (见 TvSyncSettingsParts.kt 等) → 设置里的名字 */
private val FIELD_NAMES: Map<String, StringResource> = mapOf(
    "filter" to Lang.settings_player_enable_regex_filter,
    "order" to Lang.touch_tv_sync_source_order,
    "restoreOrder" to Lang.tv_settings_subscription_restore_order,
    "alliance" to Lang.settings_media_alliance,
    "excludedAlliance" to Lang.settings_media_excluded_alliance,
    "requiredTitle" to Lang.settings_media_required_title,
    "excludedTitle" to Lang.settings_media_excluded_title,
    "subtitleLanguage" to Lang.settings_media_subtitle_language,
    "withoutSubtitle" to Lang.settings_media_hide_no_subtitle,
    "kindOrder" to Lang.tv_settings_source_kind_order,
    "preferSeasons" to Lang.settings_media_prefer_seasons,
    "lastSelected" to Lang.settings_media_auto_enable_last,
    "rememberSelection" to Lang.media_selector_manual_remember_selection,
    "fastSelect" to Lang.settings_media_fast_select_web,
    "singleEpisode" to Lang.settings_media_hide_single_episode,
    "showDisabled" to Lang.settings_media_show_disabled,
    "autoPlayNext" to Lang.settings_player_auto_play_next,
    "skipOpEd" to Lang.settings_player_auto_skip_op_ed,
    "opEdSkipDuration" to Lang.settings_player_op_ed_skip_duration,
    "upNextTip" to Lang.settings_player_up_next_tip,
    "autoMarkDone" to Lang.settings_player_auto_mark_done,
    "switchOnError" to Lang.settings_player_auto_switch_media_on_error,
    "hlsAdFilter" to Lang.settings_player_hls_ad_filter,
    "playbackSpeed" to Lang.settings_player_start_playback_speed,
    "fastForwardSpeed" to Lang.settings_player_long_press_fast_forward_speed,
)
