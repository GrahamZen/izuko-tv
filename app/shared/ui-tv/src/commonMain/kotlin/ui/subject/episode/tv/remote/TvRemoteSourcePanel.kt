/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(UnsafeOriginalMediaAccess::class)

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.domain.media.selector.UnsafeOriginalMediaAccess
import me.him188.ani.app.domain.mediasource.clouddrive.cloudDriveLoginRequired
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.media_selector_summary_change
import me.him188.ani.app.ui.lang.subject_episode_select_media_source
import me.him188.ani.app.ui.lang.touch_phone_remote_captcha_on_tv
import me.him188.ani.app.ui.lang.touch_phone_remote_starting
import me.him188.ani.app.ui.lang.tv_source_excluded_toast
import me.him188.ani.app.ui.lang.tv_source_menu_cache
import me.him188.ani.app.ui.lang.tv_source_menu_exclude
import me.him188.ani.app.ui.mediaselect.common.SourceIcon
import me.him188.ani.app.ui.mediaselect.summary.MediaSelectorSourceSummary
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletOpenMediaLinkItem
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletPanelHeader
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletPlayerState
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletSourcePanelContent
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletSourcePanelModel
import me.him188.ani.app.ui.subject.episode.tv.tablet.webLink
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.seconds
import me.him188.ani.app.ui.subject.episode.tv.isTranscodedOnTv
import me.him188.ani.app.ui.subject.episode.tv.sourceNameWithTranscoded

/**
 * 遥控模式下播放页的「选择数据源」面板: 同本机那个面板 ([TabletSourcePanelContent]), 数据照电视的 —— 电视那边的候选 (含被排除的)、
 * 各数据源查得怎样、正在播的那条 (`api/player/sources`, 见 [TvRemoteSourcesCodec]), 开着期间每秒读一次 (没变电视只回 `same`).
 * 操作都发给电视 (同网页版控制台能做的): 点一条换源、完整搜索、重新搜索、重试一个源、改搜索词、登录电视的网盘、在电视上打开人机验证、
 * 打开电视控制台的数据源设置、给电视加网盘分享、从电视的网盘挑 (见 [TvRemoteDriveSourceActions]);
 * 长按一条: 在电视上缓存它、在手机上打开它的链接、把字幕组加进电视的排除列表.
 * 「手动查找」推进的那一层同本机的, 搜、打开条目、播都在电视上 (见 [TvRemoteManualBrowse]).
 * @return 是遥控模式 (画了这一块, 调用方就不画本机的选源面板了)
 */
@Composable
internal fun tvRemoteSourcePanel(vm: EpisodeViewModel, tablet: TabletPlayerState, onClose: () -> Unit): Boolean {
    val player = vm.player as? TvRemotePlayer ?: return false
    TvRemoteSourcePanel(player, closeOnPick = vm.videoScaffoldConfig.hideSelectorOnSelect, tablet, onClose)
    return true
}

@Composable
private fun TvRemoteSourcePanel(player: TvRemotePlayer, closeOnPick: Boolean, tablet: TabletPlayerState, onClose: () -> Unit) {
    val console = player.console
    val snapshot by player.snapshot.collectAsState()
    var sources by remember(console) { mutableStateOf<TvRemoteSources?>(null) }
    var editingKeywords by remember { mutableStateOf(false) }
    var driveLogin by remember { mutableStateOf<String?>(null) }
    val uriHandler = LocalUriHandler.current
    // 发了操作就马上再读一次, 不等下一轮
    var reload by remember { mutableIntStateOf(0) }
    val version = remember(console) { arrayOfNulls<String>(1) }
    LaunchedEffect(console, reload) {
        while (true) {
            val params = version[0]?.let { arrayOf("v" to it) } ?: emptyArray()
            val o = console.getJson(TvRemoteConsole.PATH_SOURCES, *params)
            if (o != null && (o["same"] as? JsonPrimitive)?.booleanOrNull != true) {
                version[0] = (o["v"] as? JsonPrimitive)?.contentOrNull
                sources = withContext(Dispatchers.Default) { TvRemoteSourcesCodec.decode(o) }
            }
            delay(POLL_INTERVAL)
        }
    }
    val toaster = LocalToaster.current
    val captchaOnTv = stringResource(Lang.touch_phone_remote_captcha_on_tv)

    /** 发一个操作; 电视没做成时弹电视给的原因; 做成了弹 [okToast], 没给时 [showOk] 弹电视的那句. 在播放器的作用域里发 (选完就关面板时也发得出去) */
    fun send(path: String, vararg fields: Pair<String, String>, showOk: Boolean = false, okToast: String? = null) {
        player.launchRequest {
            when (val result = console.post(path, *fields)) {
                is TvRemoteResult.Ok -> {
                    val message = okToast ?: (result.body["message"] as? JsonPrimitive)?.contentOrNull?.takeIf { showOk }
                    if (!message.isNullOrBlank()) toaster.toast(message)
                }

                is TvRemoteResult.Rejected -> if (result.message.isNotBlank()) toaster.toast(result.message)
                TvRemoteResult.Unreachable -> {}
            }
            reload++
        }
    }

    if (editingKeywords) {
        TvRemoteKeywordsDialog(
            content = snapshot?.content,
            send = { path, fields -> send(path, *fields, showOk = true) },
            onDismiss = { editingKeywords = false },
        )
    }
    driveLogin?.let { driveId ->
        TvRemoteDriveLoginDialog(
            console,
            driveId,
            onLoggedIn = {
                // 登录一个网盘, 它的网盘源与分享搜索源都能查了
                sources?.results?.list?.filter { it.state.cloudDriveLoginRequired?.driveId == driveId }
                    ?.forEach { send(TvRemoteConsole.PATH_SOURCE_RESTART, "id" to it.instanceId) }
            },
            onDismiss = { driveLogin = null },
        )
    }

    val s = sources
    if (s == null) {
        Column(Modifier.fillMaxSize()) {
            TabletPanelHeader(stringResource(Lang.subject_episode_select_media_source), onClose)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        return
    }
    val displayOnly = remember(s) { s.displayOnlyMediaId() }
    TabletSourcePanelContent(
        TabletSourcePanelModel(
            candidates = s.candidates,
            selected = s.selected,
            results = s.results,
            // 电视上数据源的实例 id 与这台手机的对不上: 没有候选的源按资源类型与要不要登录网盘归类
            sourceTypes = emptyMap(),
            fullSearch = s.fullSearch,
            onPick = {
                // 只展示的在播项没有对应候选, 电视按编号找不到它
                if (it.original.mediaId != displayOnly) send(TvRemoteConsole.PATH_SELECT, "id" to it.original.mediaId)
                if (closeOnPick) onClose()
            },
            // 电视那边只能打开完整搜索 (同网页版控制台)
            onFullSearch = { if (s.fullSearch != true) send(TvRemoteConsole.PATH_FULL_SEARCH) },
            onRefresh = { send(TvRemoteConsole.PATH_REFETCH) },
            // 电视还没给查询条件 (还在加载) 时不放
            onEditKeywords = { editingKeywords = true }.takeIf { snapshot?.content?.get("request") is JsonObject },
            // 手动查找页同本机的, 数据源是电视的 (见 TvRemoteManualBrowse)
            onManualSearch = { tablet.openManualSearch() },
            onRetrySource = { send(TvRemoteConsole.PATH_SOURCE_RESTART, "id" to it) },
            onCaptcha = { send(TvRemoteConsole.PATH_SOURCE_CAPTCHA, "id" to it, okToast = captchaOnTv) },
            onDriveLogin = { driveLogin = it },
            onOpenSettings = {
                onClose()
                uriHandler.openUri(console.root + CONSOLE_SOURCES_PAGE)
            },
            extraActions = { TvRemoteDriveSourceActions(console, player::pageFields, snapshot?.content, onChanged = { reload++ }) },
            itemMenu = { media, expanded, onDismiss ->
                TvRemoteSourceItemMenu(
                    console,
                    media,
                    expanded,
                    onDismiss,
                    canCache = media.kind != MediaSourceKind.LocalCache && media.mediaId != displayOnly,
                    onCache = { send(TvRemoteConsole.PATH_CACHE, "id" to media.mediaId, showOk = true) },
                )
            },
            transcodedOnTv = isTranscodedOnTv(snapshot?.content),
        ),
        tablet,
        onClose,
    )
}

/** 仅用于展示的在播项没有对应候选，电视不能按候选编号换源或缓存。 */
internal fun TvRemoteSources.displayOnlyMediaId(): String? =
    selected?.mediaId?.takeUnless { id -> candidates.any { it.original.mediaId == id } }

/**
 * 长按一条: 在电视上缓存它 (同网页版控制台的「缓存」, 本地缓存那一组不给)、在手机上打开它在数据源上的链接 (只认 http(s))、
 * BT 资源把字幕组加进电视设置里的排除列表 (同本机长按菜单, 改的是电视的设置, 见 [excludeAllianceOnTv]).
 */
@Composable
private fun TvRemoteSourceItemMenu(
    console: TvRemoteConsole,
    media: Media,
    expanded: Boolean,
    onDismiss: () -> Unit,
    canCache: Boolean,
    onCache: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val alliance = media.properties.alliance.trim().takeIf { media.kind == MediaSourceKind.BitTorrent && it.isNotEmpty() }
    if (!canCache && media.webLink == null && alliance == null) {
        if (expanded) LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val excludedToast = stringResource(Lang.tv_source_excluded_toast, alliance.orEmpty())
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (canCache) {
            DropdownMenuItem(
                text = { Text(stringResource(Lang.tv_source_menu_cache)) },
                leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onCache()
                },
            )
        }
        TabletOpenMediaLinkItem(media, onDismiss)
        if (alliance != null) {
            DropdownMenuItem(
                text = { Text(stringResource(Lang.tv_source_menu_exclude, alliance)) },
                leadingIcon = { Icon(Icons.Rounded.Block, contentDescription = null) },
                onClick = {
                    onDismiss()
                    scope.launch {
                        when (val error = excludeAllianceOnTv(console, alliance)) {
                            null -> toaster.toast(excludedToast)
                            else -> if (error.isNotBlank()) toaster.toast(error)
                        }
                    }
                },
            )
        }
    }
}

/**
 * 遥控模式下的「当前数据源」卡片 (竖屏在视频下面, 横屏在右栏顶上): 电视选中的源与规格; 还没选好时写电视此刻在做什么.
 * 「更换」开 [tvRemoteSourcePanel]. 连不上电视或电视上的 Izuko 太旧、又没有选好的源可写时不画 (原因写在画面上, 见 [tvRemoteVideoStatus]).
 * @return 是遥控模式 (调用方不画本机的卡片)
 */
@Composable
internal fun tvRemoteSourceSummary(vm: EpisodeViewModel, onClick: () -> Unit, modifier: Modifier = Modifier): Boolean {
    val player = vm.player as? TvRemotePlayer ?: return false
    val snapshot by player.snapshot.collectAsState()
    val content = snapshot?.content
    val source = (content?.get("selectedSource") as? JsonPrimitive)?.contentOrNull
    val reachable by player.reachable.collectAsState()
    val outdated by player.console.outdated.collectAsState()
    if (source == null && (reachable == false || outdated)) return true
    val meta = (content?.get("selectedMeta") as? JsonPrimitive)?.contentOrNull
    val tvLine = snapshot?.let { s -> listOfNotNull(s.sessionLabel, s.sessionText).filter { it.isNotBlank() }.joinToString(" · ") }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.clip(CardDefaults.shape).background(glassContainerColor()).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 电视选好了源: 那个源自己的图标 (同本机卡片); 还没选好: 电视图标
        val sourceId = (content?.get("selectedSourceId") as? JsonPrimitive)?.contentOrNull
        if (source != null && sourceId != null) {
            SourceIcon(player.console.sourceIconUrl(sourceId), source, Modifier.size(24.dp))
        } else {
            Icon(Icons.Rounded.Tv, contentDescription = null, tint = colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                source?.let { sourceNameWithTranscoded(it, isTranscodedOnTv(content)) } ?: tvLine?.takeIf { it.isNotEmpty() } ?: stringResource(Lang.touch_phone_remote_starting),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (source != null && !meta.isNullOrBlank()) {
                Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        FilledTonalButton(onClick = onClick, colors = ButtonDefaults.filledTonalButtonColors(containerColor = glassContainerColor())) {
            Text(stringResource(Lang.media_selector_summary_change))
        }
    }
    return true
}

/** 面板开着时多久读一次电视的选源数据 */
private val POLL_INTERVAL = 1.seconds

/** 遥控模式下电视选中的数据源 (全屏时右上那颗数据源按钮照它写名字、画图标); 不是遥控模式、电视还没选好时 null. */
@Composable
internal fun tvRemoteSelectedSource(vm: EpisodeViewModel): MediaSelectorSourceSummary? {
    val player = vm.player as? TvRemotePlayer ?: return null
    val snapshot by player.snapshot.collectAsState()
    val content = snapshot?.content
    val name = (content?.get("selectedSource") as? JsonPrimitive)?.contentOrNull ?: return null
    val id = (content["selectedSourceId"] as? JsonPrimitive)?.contentOrNull
    return MediaSelectorSourceSummary(name, id?.let { player.console.sourceIconUrl(it) }.orEmpty())
}
