/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.platform.PhoneAccessoryMenu
import me.him188.ani.app.platform.PhoneAccessoryMenuItem
import me.him188.ani.app.platform.PlatformPhoneTabBar
import me.him188.ani.app.ui.foundation.playback.BackgroundStart
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionEntry
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_menu_close
import me.him188.ani.app.ui.lang.touch_phone_menu_details
import me.him188.ani.app.ui.lang.touch_phone_menu_list_separator
import me.him188.ani.app.ui.lang.touch_phone_menu_network
import me.him188.ani.app.ui.lang.touch_phone_menu_network_check
import me.him188.ani.app.ui.lang.touch_phone_menu_network_checking
import me.him188.ani.app.ui.lang.touch_phone_menu_network_failed
import me.him188.ani.app.ui.lang.touch_phone_menu_network_ok
import me.him188.ani.app.ui.lang.touch_phone_menu_play_in_background
import me.him188.ani.app.ui.lang.touch_phone_menu_tv_casting
import me.him188.ani.app.ui.lang.touch_phone_menu_tv_idle
import me.him188.ani.app.ui.lang.touch_phone_menu_tv_none
import me.him188.ani.app.ui.lang.touch_phone_remote_title
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

private val logger = logger("TouchPhoneAccessoryMenu")

/**
 * iPhone 原生常驻条 (iOS 26 起, 见 [PlatformPhoneTabBar]) 按住出的系统菜单 (照 Apple Music) 与常驻条上的投屏开关, 外壳这边的一半:
 * 算菜单里写什么推过去 ([PlatformPhoneTabBar.setAccessoryMenu]), 接菜单与投屏开关的点按。菜单写的是常驻条此刻翻到的那一集 ([TouchPhoneNowPlaying]):
 *
 * - 预览卡: 番名、「第 N 集 · 状态」, 有会话时再一行进度 (菜单要出来那一刻取, [onRequested]); 点了进详情页 (进播放页是直接点常驻条)。没得播时不画预览卡。
 * - 顶上三颗: 详情页 · 网络检测 (不收菜单, 结果写在下面「网络」那一项) · 第三颗有会话时是「关掉」(关掉会话), 没有会话时同一个位置是「后台播放」
 *   (在后台把这一集起起来, 同常驻条那颗键)。播放暂停不放 (常驻条自己有那颗键), 投屏不放 (常驻条上那颗投屏键是开关)。没得播时只有网络检测。
 * - 播放到电视: 副标题「正在投 / 没在投 · 电视名」(没报名字的旧电视写 `IP:端口`), 没连电视另写一句; 点了开电视那一页 ([TouchPhoneTvPage], 选电视、绑电视)。
 * - 网络: 副标题只写结论 (检测中 / 全部正常 / 哪几项连不上, 项名同动作面板那一行); 点了进设置 · 代理 (同电视上长按网络那一行)。
 *   菜单每次出来按 [TvServiceConnectivityState.maybeAutoRun] 的规矩决定测不测。
 * - 后台任务 (有才有, 同动作面板顶上那一格): 名字与进度; 点了打开它, 打不开的让它接着跑。
 *
 * 投屏开关: 连着电视时显示, 点了开 / 关「播放到电视」([TvRemoteLink.setEnabled], 同动作面板「播放到电视」那一行的开关)。
 */
@Stable
internal class TouchPhoneAccessoryMenu internal constructor(
    private val tvPage: MutableState<Boolean>,
    private val request: () -> Unit,
    private val shown: () -> Unit,
    private val action: (String) -> Unit,
    private val preview: () -> Unit,
    private val cast: () -> Unit,
) {
    /** 「播放到电视」那一页开着 (菜单里点了「播放到电视」) */
    var tvPageOpen: Boolean
        get() = tvPage.value
        set(value) {
            tvPage.value = value
        }

    fun onRequested() = request()
    fun onShown() = shown()
    fun onAction(key: String) = action(key)
    fun onPreviewTapped() = preview()
    fun onCast() = cast()
}

@Composable
internal fun rememberTouchPhoneAccessoryMenu(
    bar: PlatformPhoneTabBar,
    nowPlaying: TouchPhoneNowPlaying?,
    playback: PlaybackSessionEntry,
    navigator: AniNavigator,
): TouchPhoneAccessoryMenu {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    val known by link.known.collectAsState()
    val connectivity = viewModel { TvServiceConnectivityState() }
    // 「继续」(搬缓存等停播时) 关的就是这里的会话, 同动作面板
    val tasks = rememberTvBackgroundTasks(closePlayer = if (playback.session != null) ({ playback.close() }) else null)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val tvTitle = stringResource(Lang.touch_phone_remote_title)
    val currentTarget = target
    val tvSubtitle = if (currentTarget == null) {
        stringResource(Lang.touch_phone_menu_tv_none)
    } else {
        val name = known.firstOrNull { it.root == currentTarget.root }?.name?.takeIf { it.isNotBlank() }
            ?: SettingsBackupFromDevice.hostOf(currentTarget.root)
        stringResource(if (currentTarget.enabled) Lang.touch_phone_menu_tv_casting else Lang.touch_phone_menu_tv_idle, name)
    }
    val probes = connectivity.probes
    val failed = probes.filter { it.result == TvServiceProbeResult.Failed }
    val networkSubtitle = when {
        connectivity.running || probes.any { it.result == TvServiceProbeResult.Pending } -> stringResource(Lang.touch_phone_menu_network_checking)
        failed.isEmpty() -> stringResource(Lang.touch_phone_menu_network_ok)
        else -> {
            val separator = stringResource(Lang.touch_phone_menu_list_separator)
            stringResource(Lang.touch_phone_menu_network_failed, failed.map { probeLabel(it.probe.id) }.joinToString(separator))
        }
    }
    val details = stringResource(Lang.touch_phone_menu_details)
    val networkCheck = stringResource(Lang.touch_phone_menu_network_check)
    val close = stringResource(Lang.touch_phone_menu_close)
    val background = stringResource(Lang.touch_phone_menu_play_in_background)
    val network = stringResource(Lang.touch_phone_menu_network)

    val topRow = buildList {
        if (nowPlaying != null) add(PhoneAccessoryMenuItem(MENU_DETAILS, details, null, "info.circle"))
        add(PhoneAccessoryMenuItem(MENU_NETWORK_CHECK, networkCheck, null, "arrow.clockwise", keepsOpen = true))
        if (nowPlaying != null) {
            add(
                if (nowPlaying.hasSession) {
                    PhoneAccessoryMenuItem(MENU_CLOSE, close, null, "xmark", destructive = true)
                } else {
                    PhoneAccessoryMenuItem(MENU_BACKGROUND, background, null, "play.fill")
                },
            )
        }
    }
    val status = buildList {
        add(PhoneAccessoryMenuItem(MENU_NETWORK, network, networkSubtitle, "network"))
        for (task in tasks) {
            val progress = task.progress?.let { "${(it * 100).roundToInt()}%" }
            add(PhoneAccessoryMenuItem(MENU_TASK_PREFIX + task.key, task.title, progress ?: task.detail, "hourglass"))
        }
    }
    val model = PhoneAccessoryMenu(
        title = nowPlaying?.title.orEmpty(),
        lines = listOfNotNull(nowPlaying?.subtitle?.takeIf { it.isNotBlank() }),
        topRow = topRow,
        sections = listOf(listOf(PhoneAccessoryMenuItem(MENU_TV, tvTitle, tvSubtitle, "tv")), status),
    )

    val currentNowPlaying by rememberUpdatedState(nowPlaying)
    val currentPlayback by rememberUpdatedState(playback)
    val currentModel by rememberUpdatedState(model)
    val currentTasks by rememberUpdatedState(tasks)
    val currentContext by rememberUpdatedState(context)
    val currentNavigator by rememberUpdatedState(navigator)

    // 进度每秒变一次, 不进 [model] (否则菜单每秒推一次): 推的时候现取, 只给有会话的那一页
    fun withProgress(menu: PhoneAccessoryMenu): PhoneAccessoryMenu {
        if (currentNowPlaying?.hasSession != true) return menu
        val p = currentPlayback.progress ?: return menu
        val line = buildString {
            append(renderPlaybackTime(p.positionMillis))
            if (p.durationMillis > 0) {
                append(" / ")
                append(renderPlaybackTime(p.durationMillis))
            }
        }
        return menu.copy(lines = menu.lines + line)
    }

    val tvPage = remember { mutableStateOf(false) }
    val menu = remember(bar) {
        TouchPhoneAccessoryMenu(
            tvPage = tvPage,
            request = { bar.setAccessoryMenu(withProgress(currentModel)) },
            shown = { connectivity.maybeAutoRun() },
            action = { key ->
                val item = currentNowPlaying
                logger.info { "Accessory menu: $key (subject ${item?.subjectId} episode ${item?.episodeId}, session=${item?.hasSession})" }
                when {
                    key == MENU_DETAILS -> item?.let { currentNavigator.navigateSubjectDetails(it.subjectId, placeholder = null) }
                    key == MENU_NETWORK_CHECK -> connectivity.refresh()
                    key == MENU_CLOSE -> currentPlayback.close()
                    key == MENU_BACKGROUND -> item?.let {
                        currentPlayback.startInBackground(it.subjectId, it.episodeId, currentContext, BackgroundStart.Play)
                    }
                    key == MENU_TV -> tvPage.value = true
                    key == MENU_NETWORK -> currentNavigator.navigateSettings(SettingsTab.PROXY)
                    key.startsWith(MENU_TASK_PREFIX) -> currentTasks.firstOrNull { MENU_TASK_PREFIX + it.key == key }?.let { task ->
                        (task.open ?: task.resume)?.invoke()
                    }
                }
            },
            preview = {
                logger.info { "Accessory menu: preview card tapped (subject ${currentNowPlaying?.subjectId})" }
                currentNowPlaying?.let { currentNavigator.navigateSubjectDetails(it.subjectId, placeholder = null) }
            },
            cast = {
                val t = link.target.value
                logger.info { "Accessory cast button: play-on-TV ${if (t == null) "has no TV, ignored" else if (t.enabled) "on -> off" else "off -> on"}" }
                if (t != null) scope.launch { link.setEnabled(!t.enabled) }
            },
        )
    }
    LaunchedEffect(bar, model) { bar.setAccessoryMenu(withProgress(model)) }
    LaunchedEffect(bar, target) { bar.setCast(available = target != null, casting = target?.enabled == true) }
    return menu
}

private const val MENU_DETAILS = "details"
private const val MENU_NETWORK_CHECK = "network-check"
private const val MENU_CLOSE = "close"
private const val MENU_BACKGROUND = "background"
private const val MENU_TV = "tv"
private const val MENU_NETWORK = "network"
private const val MENU_TASK_PREFIX = "task:"
