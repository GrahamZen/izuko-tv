/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.ui.episode.danmaku.DanmakuSourceChips
import me.him188.ani.app.ui.episode.danmaku.DanmakuSourceItem
import me.him188.ani.app.ui.episode.danmaku.DanmakuTimeShiftDialog
import me.him188.ani.app.ui.episode.danmaku.MatchingDanmakuDialog
import me.him188.ani.app.ui.episode.danmaku.MatchingDanmakuPresenter
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.episode_danmaku
import me.him188.ani.app.ui.lang.subject_episode_danmaku_list_empty
import me.him188.ani.app.ui.lang.tablet_danmaku_import
import me.him188.ani.app.ui.lang.touch_phone_remote_unreachable_short
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subject.episode.tv.TvPlayerOverlayState
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletDanmakuImportDialog
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletHairline
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletPanelHeader
import me.him188.ani.danmaku.api.DanmakuServiceId
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.seconds

/**
 * 遥控模式下的弹幕面板: 样子同本机那个, 弹幕来源是电视这一集的 (`api/player` 的 `danmaku`), 开关、时间偏移、重新匹配与栏顶的「导入」
 * 都作用在电视上.
 * @return 是遥控模式 (画了这一块, 调用方就不画本机的弹幕面板了)
 */
@Composable
internal fun tvRemoteDanmakuPanel(vm: EpisodeViewModel, page: EpisodePageState, overlay: TvPlayerOverlayState, onClose: () -> Unit): Boolean {
    val player = vm.player as? TvRemotePlayer ?: return false
    TvRemoteDanmakuPanel(player, initialQuery = page.subjectPresentation.title, overlay, onClose)
    return true
}

@Composable
private fun TvRemoteDanmakuPanel(player: TvRemotePlayer, initialQuery: String, overlay: TvPlayerOverlayState, onClose: () -> Unit) {
    val console = player.console
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val unreachable = stringResource(Lang.touch_phone_remote_unreachable_short, console.host)
    val snapshot by player.snapshot.collectAsState()
    val content = snapshot?.content
    val state = remember(content) { TvDanmakuState.parse(content) }

    // 刚改的先照改完的样子画 (电视下一次回的状态最多晚一秒), 电视回的对上了、拒绝了或过了 [EDIT_TIMEOUT] 就照电视的
    val edits = remember(console) { mutableStateMapOf<DanmakuServiceId, DanmakuSourceItem>() }
    val sources = state?.sources.orEmpty()
    LaunchedEffect(sources) {
        for (source in sources) if (edits[source.item.serviceId]?.sameSettings(source.item) == true) edits.remove(source.item.serviceId)
    }
    fun edit(item: DanmakuSourceItem, path: String, vararg fields: Pair<String, String>) {
        edits[item.serviceId] = item
        player.launchRequest {
            when (val result = console.post(path, "service" to item.serviceId.value, *fields)) {
                is TvRemoteResult.Ok -> delay(EDIT_TIMEOUT)
                is TvRemoteResult.Rejected -> if (result.message.isNotBlank()) toaster.toast(result.message)
                TvRemoteResult.Unreachable -> toaster.toast(unreachable)
            }
            if (edits[item.serviceId] === item) edits.remove(item.serviceId)
        }
    }
    val items = sources.map { edits[it.item.serviceId]?.copy(count = it.item.count, matchMethod = it.item.matchMethod) ?: it.item }

    var importing by remember { mutableStateOf(false) }
    var shifting by remember { mutableStateOf<DanmakuServiceId?>(null) }
    var matching by remember { mutableStateOf<MatchingDanmakuPresenter?>(null) }
    Column(Modifier.fillMaxSize()) {
        TabletPanelHeader(
            stringResource(Lang.episode_danmaku),
            onClose,
            trailing = { TextButton(onClick = { importing = true }) { Text(stringResource(Lang.tablet_danmaku_import)) } },
        )
        if (items.isNotEmpty()) {
            DanmakuSourceChips(
                sourceItems = items,
                onToggleSource = { service, enabled ->
                    items.find { it.serviceId == service }?.let {
                        edit(it.copy(enabled = enabled), TvRemoteConsole.PATH_DANMAKU_SOURCE, "on" to if (enabled) "1" else "0")
                    }
                },
                onManualMatch = { service ->
                    sources.find { it.item.serviceId == service }?.let {
                        matching = MatchingDanmakuPresenter(TvRemoteDanmakuMatcher(console, it.provider, service, unreachable, toaster::toast), scope)
                    }
                },
                onAdjustShift = { service -> shifting = service },
                onMenuExpandedChanged = overlay::onPopupExpandedChanged,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
            TabletHairline()
        } else {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                if (state?.loading == true) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                } else {
                    Text(
                        stringResource(Lang.subject_episode_danmaku_list_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (importing) {
        val target = remember(console) { TvRemoteDanmakuImportTarget(console, unreachable) }
        TabletDanmakuImportDialog(target, onDismissRequest = { importing = false })
    }
    sources.find { it.item.serviceId == shifting }?.let { source ->
        DanmakuTimeShiftDialog(
            serviceName = source.name,
            currentShiftMillis = items.first { it.serviceId == source.item.serviceId }.shiftMillis,
            onDismissRequest = { shifting = null },
            onConfirm = { shift ->
                shifting = null
                items.find { it.serviceId == source.item.serviceId }?.let {
                    edit(it.copy(shiftMillis = shift), TvRemoteConsole.PATH_DANMAKU_SHIFT, "ms" to shift.toString())
                }
            },
        )
    }
    matching?.let { presenter ->
        val matchState by presenter.uiState.collectAsState()
        MatchingDanmakuDialog(
            onDismissRequest = { matching = null },
            initialQuery = initialQuery,
            uiState = matchState,
            onSubmitQuery = presenter::submitQuery,
            onSelectSubject = presenter::selectSubject,
            onSelectEpisode = presenter::selectEpisode,
            onComplete = { matching = null },
        )
    }
}

private fun DanmakuSourceItem.sameSettings(other: DanmakuSourceItem): Boolean = enabled == other.enabled && shiftMillis == other.shiftMillis

/** 发出去的改动最多照改完的样子画这么久, 电视一直没对上就照电视的 */
private val EDIT_TIMEOUT = 5.seconds
