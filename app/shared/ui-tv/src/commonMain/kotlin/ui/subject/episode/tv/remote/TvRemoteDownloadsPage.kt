/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.adaptive.AniTopAppBar
import me.him188.ani.app.ui.download.components.rememberDownloadSelectionState
import me.him188.ani.app.ui.download.subject.DownloadCreateFailedDialog
import me.him188.ani.app.ui.download.subject.DownloadEpisodePickerState
import me.him188.ani.app.ui.download.subject.DownloadOperationsFailedDialog
import me.him188.ani.app.ui.download.subject.SubjectDownloadActions
import me.him188.ani.app.ui.download.subject.SubjectDownloadsPage
import me.him188.ani.app.ui.download.subject.SubjectDownloadsUiState
import me.him188.ani.app.ui.download.subject.TvDownloadEpisodeStep
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_remote_captcha_on_tv
import me.him188.ani.app.ui.lang.touch_phone_remote_download_episode
import me.him188.ani.app.ui.lang.touch_phone_remote_downloads
import me.him188.ani.app.ui.lang.touch_phone_remote_not_connected
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_outdated
import me.him188.ani.app.ui.mediafetch.MediaSourceInfoProvider
import me.him188.ani.app.ui.mediafetch.MediaSourceResultListPresentation
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletDownloadEpisodePage
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletDownloadSourceContent
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletDownloadSourceModel
import me.him188.ani.datasources.api.source.MediaSourceInfo
import org.jetbrains.compose.resources.stringResource

/**
 * 投屏时的下载页 (页面导航里的 `NavRoutes.TvSubjectCaches`, 播放页视频下面那排的「下载」进来): 同手机自己的下载页 ([SubjectDownloadsPage]) 与
 * 挑资源那两步 ([TabletDownloadSourceContent] / [TabletDownloadEpisodePage]), 数据与操作都是电视的 (见 [TvRemoteDownloadsClient]):
 * 看电视上这部番下好了哪几集、进度, 暂停 / 继续 / 删除, 从电视的数据源里挑资源下到电视上. 点下好的一集就播它 (投屏时在电视上播).
 * 没有「缓存详情」(那一页是本机文件的信息). 标题写明是电视上的.
 */
@Composable
fun TvRemoteDownloadsPage(
    subjectId: Int,
    navigator: AniNavigator,
    windowInsets: WindowInsets,
    navigationIcon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    val root = target?.root
    val title = stringResource(Lang.touch_phone_remote_downloads)
    if (root == null) {
        TvRemoteDownloadsHint(title, stringResource(Lang.touch_phone_remote_not_connected), windowInsets, navigationIcon, modifier)
        return
    }
    val console = remember(root) { link.console(root) }
    val outdated by console.outdated.collectAsStateWithLifecycle()
    if (outdated) {
        TvRemoteDownloadsHint(title, stringResource(Lang.touch_phone_remote_tv_outdated), windowInsets, navigationIcon, modifier)
        return
    }
    val client = viewModel(key = "tv-remote-downloads-$subjectId-$root") { TvRemoteDownloadsClient(console, subjectId) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(client, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { client.poll() } }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    LaunchedEffect(client) { client.messages.collect { toaster.toast(it) } }

    val status by client.status.collectAsStateWithLifecycle()
    val downloads by client.downloads.collectAsStateWithLifecycle()
    var pickerVisible by remember(client) { mutableStateOf(true) }
    val actions = remember(client) {
        SubjectDownloadActions(
            download = { episodeId ->
                pickerVisible = true
                client.send("request", "episode" to episodeId.toString())
            },
            cancelRequest = { client.send("cancel") },
            pause = { client.send("pause", it) },
            resume = { client.send("resume", it) },
            delete = { client.send("delete", it) },
            pauseAll = { client.send("pause-all") },
            resumeAll = { client.send("resume-all") },
            reload = client::reload,
        )
    }
    val sourceInfo = remember(client) {
        MediaSourceInfoProvider { id ->
            client.downloads.map { d -> d?.sourceNames?.get(id)?.let { MediaSourceInfo(displayName = it, iconUrl = client.console.sourceIconUrl(id)) } }
        }
    }

    TvRemoteDownloadRequest(client, downloads?.dialog, pickerVisible, onHide = { pickerVisible = false })
    downloads?.failedOperations?.takeIf { it > 0 }?.let { DownloadOperationsFailedDialog(it) { client.send("dismiss") } }

    SubjectDownloadsPage(
        state = tvDownloadsUiState(downloads?.state, status, title),
        selection = rememberDownloadSelectionState(),
        actions = actions,
        sourceInfoProvider = sourceInfo,
        onPlay = {
            scope.launch {
                client.markPlay(it.episodeId)
                navigator.navigateEpisodeDetails(it.subjectId, it.episodeId)
            }
        },
        onViewDetail = null,
        modifier = modifier,
        windowInsets = windowInsets,
        navigationIcon = navigationIcon,
    )
}

/** 电视的下载页状态 [state] 在手机上显示成什么: 标题前面写明是电视上的 ([prefix]); 连不上时照「加载失败」画 (可以重试), 手上有的照样列着 */
internal fun tvDownloadsUiState(state: SubjectDownloadsUiState?, status: TvRemoteDownloadsClient.Status, prefix: String): SubjectDownloadsUiState {
    val unreachable = status == TvRemoteDownloadsClient.Status.UNREACHABLE
    if (state == null) return SubjectDownloadsUiState(
        title = prefix,
        episodesLoading = !unreachable,
        downloadsLoading = !unreachable,
        episodesFailed = unreachable,
        downloadsFailed = unreachable,
    )
    return state.copy(
        title = listOfNotNull(prefix, state.title).joinToString(" · "),
        episodesFailed = state.episodesFailed || unreachable,
    )
}

/** 正在加的那一个下载此刻的那一步: 挑资源、选集 (画在挑资源的同一个窗口里), 或没建成的原因 */
@Composable
private fun TvRemoteDownloadRequest(client: TvRemoteDownloadsClient, dialog: TvRemoteDownloads.Dialog?, visible: Boolean, onHide: () -> Unit) {
    val episodeId = when (dialog) {
        null -> return
        is TvRemoteDownloads.Dialog.Failed -> {
            DownloadCreateFailedDialog(dialog.rejection, dialog.unsupported) { client.send("cancel") }
            return
        }

        is TvRemoteDownloads.Dialog.Picking -> dialog.episodeId
        is TvRemoteDownloads.Dialog.Episodes -> dialog.episodeId
    }
    if (!visible) return
    val picker by client.picker.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val captchaOnTv = stringResource(Lang.touch_phone_remote_captcha_on_tv)
    val browse = viewModel(key = "tv-remote-download-browse-${client.hashCode()}-$episodeId") { client.createManualBrowse() }
    val toaster = LocalToaster.current
    LaunchedEffect(browse) { browse.loadSources() }
    LaunchedEffect(browse) { browse.messages.collect { toaster.toast(it) } }
    TabletDownloadSourceContent(
        TabletDownloadSourceModel(
            candidates = picker?.sources?.candidates.orEmpty(),
            results = picker?.sources?.results ?: MediaSourceResultListPresentation.Empty,
            // 电视上数据源的实例 id 与这台手机的对不上: 没有候选的源按资源类型与要不要登录网盘归类 (同播放页的选源面板)
            sourceTypes = emptyMap(),
            request = picker?.request,
            title = { stringResource(Lang.touch_phone_remote_download_episode, it) },
            onPick = { client.send("select", "id" to it.mediaId) },
            onRefresh = { client.send("refresh") },
            onKeywords = { client.send("keywords", "names" to it.subjectNames.joinToString("\n")) },
            onRetrySource = { client.send("restart", "id" to it) },
            onCaptcha = { client.send("captcha", "id" to it, okMessage = captchaOnTv) },
            onOpenSettings = {
                onHide()
                uriHandler.openUri(client.console.root + CONSOLE_SOURCES_PAGE)
            },
            manualBrowse = browse.state,
            episodeStep = (dialog as? TvRemoteDownloads.Dialog.Episodes)?.let { episodes ->
                // 每秒读一次, 内容没变时留着已经勾的
                val state = remember(episodes.episodeId, episodes.chosen, episodes.options) {
                    DownloadEpisodePickerState(episodes.episodeId, episodes.chosen, episodes.options)
                }
                val back = { client.send("back") }
                TvDownloadEpisodeStep(back) { TabletDownloadEpisodePage(state, back) { client.send("confirm", it) } }
            },
            onDismiss = onHide,
        ),
        driveLogin = { driveId, onLoggedIn, onDismiss -> TvRemoteDriveLoginDialog(client.console, driveId, onLoggedIn, onDismiss) },
    )
}

@Composable
private fun TvRemoteDownloadsHint(
    title: String,
    text: String,
    windowInsets: WindowInsets,
    navigationIcon: @Composable () -> Unit,
    modifier: Modifier,
) {
    Scaffold(
        modifier,
        contentWindowInsets = windowInsets,
        topBar = { AniTopAppBar(title = { Text(title) }, navigationIcon = navigationIcon) },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
