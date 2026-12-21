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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.episode.preferredDisplayName
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.EpisodeNavigationGuardRegistry
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.platform.PhoneAccessoryMenu
import me.him188.ani.app.platform.PhoneAccessoryMenuItem
import me.him188.ani.app.platform.PlatformPhoneTabBar
import me.him188.ani.app.ui.foundation.playback.BackgroundStart
import me.him188.ani.app.ui.foundation.playback.PlaybackProgress
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionEntry
import me.him188.ani.app.ui.foundation.tv.tvUseOriginalTitle
import me.him188.ani.app.ui.foundation.tv.wall.cardSummary
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_menu_close
import me.him188.ani.app.ui.lang.touch_phone_share
import me.him188.ani.app.ui.lang.touch_phone_menu_play_in_background
import me.him188.ani.app.ui.lang.touch_phone_menu_tv_casting
import me.him188.ani.app.ui.lang.touch_phone_menu_tv_idle
import me.him188.ani.app.ui.lang.touch_phone_menu_tv_none
import me.him188.ani.app.ui.lang.touch_phone_remote_title
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.jetbrains.compose.resources.stringResource
import kotlin.coroutines.cancellation.CancellationException

private val logger = logger("TouchPhoneAccessoryMenu")

/**
 * iPhone 原生常驻条 (iOS 26 起, 见 [PlatformPhoneTabBar]) 按住出的系统菜单 (照 Apple Music) 与常驻条上的投屏开关, 外壳这边的一半:
 * 算菜单里写什么推过去 ([PlatformPhoneTabBar.setAccessoryMenu]), 接菜单与投屏开关的点按。菜单写的是常驻条此刻翻到的那一集 ([TouchPhoneNowPlaying]):
 *
 * - 预览卡: 番名、「第 N 集 · 单集标题」、「状态 · 看到哪 / 总长」, 再往下这一集的简介 (Bangumi 的, 没有不排); 单集标题与简介只读本地库, 读不到时单集标题用
 *   播放记录里存的, 简介不排。看到哪: 有会话时取会话的进度 (菜单要出来那一刻取, [onRequested]), 没有会话时用记录里上次看到的 (没看过不写)。
 *   点了进详情页 (进播放页是直接点常驻条)。没得播时不画预览卡。
 * - 顶上两颗 (只放跟这一集有关的): 分享 (这部在 Bangumi 上的链接, 同详情页 ⋯ 里的分享; 进详情页是点预览卡) · 第二颗有会话时是「关掉」(关掉会话), 没有会话时同一个位置是「后台播放」
 *   (在后台把这一集起起来, 同常驻条那颗键)。播放暂停不放 (常驻条自己有那颗键), 投屏不放 (常驻条上那颗投屏键是开关)。没得播时没有这两颗。
 * - 播放到电视: 副标题「正在投 / 没在投 · 电视名」(没报名字的旧电视写 `IP:端口`), 没连电视另写一句; 点了开电视那一页 ([TouchPhoneTvPage], 选电视、绑电视)。
 * 网络与后台任务在头像面板的「网络」(见 TouchPhoneNetworkPanelContent)。
 *
 * 投屏开关: 连着电视时显示, 点了开 / 关「播放到电视」([TvRemoteLink.setEnabled], 同动作面板「播放到电视」那一行的开关)。
 */
@Stable
internal class TouchPhoneAccessoryMenu internal constructor(
    private val tvPage: MutableState<Boolean>,
    private val request: () -> Unit,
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
    val shareLabel = stringResource(Lang.touch_phone_share)
    val share = rememberTouchPhoneShareText()
    val close = stringResource(Lang.touch_phone_menu_close)
    val background = stringResource(Lang.touch_phone_menu_play_in_background)

    val topRow = buildList {
        if (nowPlaying != null) {
            add(PhoneAccessoryMenuItem(MENU_SHARE, shareLabel, null, "square.and.arrow.up"))
            when {
                nowPlaying.hasSession -> add(PhoneAccessoryMenuItem(MENU_CLOSE, close, null, "xmark", destructive = true))
                // 设置里关了「保留播放会话」时起不了后台会话 (空实现), 不给这一项
                playback !== PlaybackSessionEntry.None -> add(PhoneAccessoryMenuItem(MENU_BACKGROUND, background, null, "play.fill"))
            }
        }
    }
    val episode = rememberTouchPhoneOfflineEpisode(nowPlaying)
    val useOriginalTitle = tvUseOriginalTitle()
    val episodeName = episode?.preferredDisplayName(useOriginalTitle)?.takeIf { it.isNotBlank() } ?: nowPlaying?.episodeName.orEmpty()
    val episodeLine = listOfNotNull(nowPlaying?.episodeLabel, episodeName).filter { it.isNotBlank() }.joinToString(" · ")
    // 没有会话时看到哪是记录里存的, 不会每秒变, 直接进 [model]
    val savedProgress = nowPlaying?.takeIf { !it.hasSession && it.positionMillis > 0 }?.let { PlaybackProgress(it.positionMillis, it.durationMillis) }
    val model = PhoneAccessoryMenu(
        title = nowPlaying?.title.orEmpty(),
        lines = touchPhoneAccessoryPreviewLines(episodeLine, nowPlaying?.status.orEmpty(), savedProgress),
        topRow = topRow,
        sections = listOf(listOf(PhoneAccessoryMenuItem(MENU_TV, tvTitle, tvSubtitle, "tv"))),
        summary = cardSummary(episode?.desc.orEmpty()),
    )

    val currentNowPlaying by rememberUpdatedState(nowPlaying)
    val currentPlayback by rememberUpdatedState(playback)
    val currentModel by rememberUpdatedState(model)
    val currentEpisodeLine by rememberUpdatedState(episodeLine)
    val currentContext by rememberUpdatedState(context)
    val currentNavigator by rememberUpdatedState(navigator)
    val currentShare by rememberUpdatedState(share)

    // 会话的进度每秒变一次, 不进 [model] (否则菜单每秒推一次): 推的时候现取
    fun withProgress(menu: PhoneAccessoryMenu): PhoneAccessoryMenu {
        val item = currentNowPlaying
        if (item?.hasSession != true) return menu
        val p = currentPlayback.progress ?: return menu
        return menu.copy(lines = touchPhoneAccessoryPreviewLines(currentEpisodeLine, item.status, p))
    }

    val tvPage = remember { mutableStateOf(false) }
    val menu = remember(bar) {
        TouchPhoneAccessoryMenu(
            tvPage = tvPage,
            request = { bar.setAccessoryMenu(withProgress(currentModel)) },
            action = { key ->
                val item = currentNowPlaying
                logger.info { "Accessory menu: $key (subject ${item?.subjectId} episode ${item?.episodeId}, session=${item?.hasSession})" }
                when {
                    key == MENU_SHARE -> item?.let { currentShare("${it.title} https://bgm.tv/subject/${it.subjectId}") }
                    key == MENU_CLOSE -> currentPlayback.close()
                    // 一起看跟随房主时起这一集同进播放页一样被挡 (同长按海报卡的后台播放, 见 TouchCardMenuSync)
                    key == MENU_BACKGROUND -> item?.takeIf { EpisodeNavigationGuardRegistry.checkOrNotifyDenied(it.subjectId, it.episodeId) }?.let {
                        currentPlayback.startInBackground(it.subjectId, it.episodeId, currentContext, BackgroundStart.Play)
                    }
                    key == MENU_TV -> tvPage.value = true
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

/**
 * 预览卡番名下面那几行: 「第 N 集 · 单集标题」[episodeLine]、「状态 · 12:34 / 23:40」([status] 与看到哪 [progress]; [progress] 为 null 只写状态)。
 * 空的那行不写。
 */
internal fun touchPhoneAccessoryPreviewLines(episodeLine: String, status: String, progress: PlaybackProgress?): List<String> {
    val time = progress?.let { p ->
        buildString {
            append(renderPlaybackTime(p.positionMillis))
            if (p.durationMillis > 0) {
                append(" / ")
                append(renderPlaybackTime(p.durationMillis))
            }
        }
    }
    val statusLine = listOfNotNull(status.takeIf { it.isNotBlank() }, time).joinToString(" · ")
    return listOf(episodeLine, statusLine).filter { it.isNotBlank() }
}

/**
 * [item] 那一集的分集信息 (单集标题、简介), 只读本地库 ([SubjectCollectionRepository.subjectCollectionOffline], 不发请求); 本地没有这部或这一集时为 null。
 * 头一回看的番, 会话刚建起来时这部可能还没进本地库: 番名补上 ([TouchPhoneNowPlaying.title] 变了, 条目信息到了) 时再读一次。
 */
@Composable
private fun rememberTouchPhoneOfflineEpisode(item: TouchPhoneNowPlaying?): EpisodeInfo? {
    val subjects = remember { GlobalKoin.get<SubjectCollectionRepository>() }
    val subjectId = item?.subjectId
    val episodeId = item?.episodeId
    val episode by produceState<EpisodeInfo?>(null, subjectId, episodeId, item?.title) {
        // 换了一集先空着, 不留上一集的
        if (value?.episodeId != episodeId) value = null
        if (subjectId == null || episodeId == null) return@produceState
        value = try {
            subjects.subjectCollectionOffline(subjectId)?.episodes?.firstOrNull { it.episodeId == episodeId }?.episodeInfo
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Accessory menu: failed to read episode $episodeId of subject $subjectId from the local database" }
            null
        }
    }
    return episode
}

private const val MENU_SHARE = "share"
private const val MENU_CLOSE = "close"
private const val MENU_BACKGROUND = "background"
private const val MENU_TV = "tv"
