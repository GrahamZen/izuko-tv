/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.preference.TvBackdropBlurLevel
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.ui.foundation.session.LocalTvRailEnter
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeIcon
import me.him188.ani.app.ui.foundation.tv.nativeview.toTvNativeTextStyle
import me.him188.ani.app.ui.foundation.tv.tvHeroContentColor
import me.him188.ani.app.ui.foundation.tv.tvPosterWallHeaderStyle
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.aniFocusContainerColor
import me.him188.ani.app.ui.foundation.widgets.aniFocusContentColor
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_settings_title
import me.him188.ani.app.ui.lang.tv_subscribe_dl_button
import me.him188.ani.app.ui.lang.tv_subscribe_basic_line
import me.him188.ani.app.ui.lang.tv_subscribe_details
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe
import me.him188.ani.app.ui.lang.tv_subscribe_version_row
import me.him188.ani.app.ui.notice.TvNotices
import me.him188.ani.app.ui.notice.TvSubscribeAttentionNotice
import me.him188.ani.utils.platform.currentTimeMillis
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

/*
 * 订阅详情 (墙不动的 hero 态里卡右边的信息与一排按钮、下面的统计与每集一行的列表, 以及各按钮的弹窗): 订阅页的 hero 态.
 * 视图是挂在网格页上的扩展 ([TvSubscribePanelExtension], [rememberTvSubscribePanel] 建), 内容按 hero 那一部当场换 ([TvSubscribeHeroContent]).
 */

@Composable
internal actual fun rememberTvSubscribePanel(
    lastButton: () -> TvSubscribeButton,
    onButtonFocused: (TvSubscribeButton) -> Unit,
    onLeaveFromRow: (String) -> Unit,
): TvSubscribePanel {
    val heroBlur = LocalThemeSettings.current.tvWallBackdropBlur != TvBackdropBlurLevel.None
    val panelStyle = rememberTvSubscribePanelStyle(heroBlur)
    val context = LocalContext.current
    val density = LocalDensity.current
    val card = tvSubscribeHeroCardSize()
    val panel = remember(context) { TvSubscribePanelExtension(context, panelStyle).also { it.buttons.lastFocused = lastButton() } }
    val currentOnButtonFocused by rememberUpdatedState(onButtonFocused)
    val currentOnLeaveFromRow by rememberUpdatedState(onLeaveFromRow)
    val railEnter = LocalTvRailEnter.current
    SideEffect {
        panel.style = panelStyle
        panel.buttons.onFocused = { currentOnButtonFocused(it) }
        panel.onLeaveFromRow = { currentOnLeaveFromRow(it) }
        // 「播放」上按左进侧边栏, 同卡片墙最左边一列
        panel.buttons.onExitLeft = { railEnter?.requestFocus() }
        with(density) {
            panel.heroTopPx = TV_SUBSCRIBE_HERO_CARD_TOP.roundToPx()
            panel.cardWidthPx = card.width.roundToPx()
            panel.cardHeightPx = card.height.roundToPx()
            panel.insetPx = TV_SUBSCRIBE_PANEL_ROW_PAD_DP.dp.roundToPx()
        }
    }
    return panel
}

@Composable
internal actual fun TvSubscribeHeroContent(
    extension: TvSubscribePanel,
    card: TvSubscribeCard?,
    snapshot: TvSubscribeSnapshot?,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onUnsubscribed: () -> Unit,
    onOpenDetails: () -> Unit,
) = TvSubscribeHeroPanelContent(extension as TvSubscribePanelExtension, card, snapshot, model, scope, onUnsubscribed, onOpenDetails)

@Composable
private fun TvSubscribeHeroPanelContent(
    extension: TvSubscribePanelExtension,
    card: TvSubscribeCard?,
    snapshot: TvSubscribeSnapshot?,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onUnsubscribed: () -> Unit,
    onOpenDetails: () -> Unit,
) {
    val texts = rememberTvSubscribeHeroTexts()
    val navigator = LocalNavigator.current
    val toaster = LocalToaster.current
    val config by model.config.collectAsState()
    // 几点播、播出多久、还要多久按这一刻算, 隔一阵重算
    val now by produceState(currentTimeMillis()) {
        while (true) {
            delay(TV_SUBSCRIBE_CLOCK_TICK)
            value = currentTimeMillis()
        }
    }
    val zone = remember { TimeZone.currentSystemDefault() }
    val cardId = card?.subjectId
    // 这部番的下载: 各集一行写速度, 看着时收带速度的那一份 (见 TvSubscribeModel.downloadsOf); 它刚开始收、还没出值的那一刻 (换番、刚打开)
    // 先用常开着的不带速度那一份此刻的值 (订着的番一直收着, 见 steadyDownloadsOf), 列表不先空一下; 都读出来之前为 null
    val downloadsFlow = remember(cardId) { cardId?.let { model.downloadsOf(it) } ?: MutableStateFlow(null) }
    val steadyFlow = remember(cardId) { cardId?.let { model.steadyDownloadsOf(it) } ?: MutableStateFlow(null) }
    // 按这部番重新收: collectAsState 底下记着上一次的值, 换了流也不重置, 换番那一帧会拿上一部的下载排出新那部的列表
    val liveDownloads by key(cardId) { downloadsFlow.collectAsState() }
    val steadyDownloads by key(cardId) { steadyFlow.collectAsState() }
    val loadedDownloads = liveDownloads ?: steadyDownloads
    // 这一部的全貌 (见 TvSubscribed): 这个档不下载的不写偏好, 列表只写看没看; 下载由别的用户定的不提醒
    val subscribed = cardId?.let { snapshot?.of(it) }
    val autoDownload = tvSubscribeHeroDownloads(subscribed)
    // 订阅着 (单独一页的订阅详情刚取消了订阅时为 false: 开关、取消订阅不出)
    val follow = subscribed?.follow == true
    // 本机那一路 (本机已有这部的剧集时): 版本那一行用的是它时写「已下载」
    val cardInput = subscribed?.let { TvSubscribeHeroInput(it, loadedDownloads.orEmpty(), now, zone) }
    // 「版本偏好」那一行写这一部照的那一套 (已完结的照已完结那套; 开关了下载跟着换): 换番那一帧照手上的写, 不先空一下
    val prefsFlow = remember(cardId) { cardId?.let(model::mediaPrefsFor) ?: model.mediaPrefs }
    val prefs by key(cardId) { prefsFlow.collectAsState(remember { cardId?.let(model::mediaPrefsNow) ?: model.mediaPrefs.value }) }
    // 基础订阅 (产品设计 4a): 不列「已查到版本」, 版本那一行写「每集播出后提醒」, 按钮只留播放、作品详情、取消订阅
    val basic = model.rememberBasicSubscription()
    val basicLine = stringResource(Lang.tv_subscribe_basic_line)
    // 版本整机一份, 下不下载都有: 照是哪一种写用的那一路
    val versionLine = when {
        cardInput == null -> TvSubscribeLine("")
        basic -> TvSubscribeLine(basicLine)
        autoDownload || follow -> tvSubscribeVersionLine(cardInput, texts)
        else -> TvSubscribeLine("")
    }
    // 更新状态: 在等更新、断更的那一集; 基础订阅不等版本, 不写
    val updateLine = if (cardInput == null || basic) TvSubscribeLine("") else tvSubscribeUpdateLine(cardInput, texts)
    // 没有更新状态时那一行写版本偏好. 这个档不下载的不写版本偏好: 没有要照它挑的 (挂载位置 2, 见 TvSubscribeDownloadHero.kt)
    val preference = tvSubscribeDownloadPreferenceLine(autoDownload, prefs, texts)
    // 打头写这部在哪一格 (订阅详情里标签栏藏着, 跨标签翻过去也看得出到了哪一格), 照此刻的订阅与本机的下载算 (同它的卡, 见 tvSubscribeCardOf);
    // 订阅还没读出来时先照卡所在的那一格
    val locals by model.locals.collectAsState()
    val placed = remember(subscribed, now, locals, card) {
        when {
            subscribed == null -> card
            !follow -> null
            else -> tvSubscribeCardOf(
                subscribed, snapshot?.subjects?.get(subscribed.subjectId), locals?.get(subscribed.subjectId), Instant.fromEpochMilliseconds(now), zone,
            )
        }
    }
    val tabLabel = placed?.stateLabel?.let { stringResource(it) }
    val airing = tvSubscribeAiringWithTab(tabLabel, cardInput?.let { tvSubscribeAiringLine(it, texts) }.orEmpty())
    val play = cardInput?.let { tvSubscribePlayTarget(it) }
    val playNote = cardInput?.let { tvSubscribePlayNote(it, play, texts) }.orEmpty()

    // 统计与列表要这部番的下载: 还没读出来时列表转圈 (订了的番都常开着, 一般换番时已经有了)
    val listInput = cardInput?.takeIf { loadedDownloads != null }
    val stats = cardInput?.let { tvSubscribeDownloadStats(it, autoDownload, listInput != null, texts) ?: tvSubscribeFollowStats(it, texts) }
    // 同系列作品先取上 (订阅设置一打开「同系列」那一行就是定好的样子): 停在这一部一会儿再取 (左右翻过去的不发请求), 取到的记进 TvSubscribeSeriesSeen
    LaunchedEffect(cardId) {
        if (cardId != null) TvSubscribeSeriesSeen.process.flowOf(cardId, TV_SUBSCRIBE_SERIES_DELAY_MILLIS) { id -> model.seriesWorksOf(id) }.collect {}
    }
    // 列表最上面的提醒行 (要提醒什么见 TvSubscribeStatus.kt): 这一部要处理的, 与自动下载整个暂停着而这一部被它挡着的
    val attention = subscribed?.let { tvSubscribeAttention(it) }
    val attentionRow = rememberTvSubscribeAttentionRow(attention)
    // 这一部在「已查到版本」里还没看过: 按确定开逐部查看
    val reviewRow = rememberTvSubscribeReviewRow(!basic && cardId != null && snapshot?.news?.containsKey(cardId) == true)
    val pause by model.pause.collectAsState()
    val pauseRow = rememberTvSubscribePauseRow(pause?.takeIf { subscribed != null && tvSubscribeHeldBy(it, subscribed) })
    val rows = when {
        cardInput == null -> null
        // 只有一行说明时它也能落焦点: 焦点进得来, 左右照样换番
        listInput == null -> listOf(TvSubscribePanelRow.Message("loading", "", loading = true, focusable = true))
        else -> listOfNotNull(pauseRow, attentionRow, reviewRow) + tvSubscribeEpisodeRows(listInput, texts).ifEmpty {
            if (attentionRow != null || reviewRow != null) return@ifEmpty emptyList()
            listOf(TvSubscribePanelRow.Message("empty", texts.stages[EpisodeStage.WAITING].orEmpty(), loading = false, focusable = true))
        }
    }

    var dialog by remember(cardId) { mutableStateOf<TvSubscribeHeroDialog?>(null) }
    val downloadLabel = stringResource(Lang.tv_subscribe_dl_button)
    val versionLabel = stringResource(Lang.tv_subscribe_version_row)
    val settingsLabel = stringResource(Lang.tv_subscribe_settings_title)
    val unsubscribeLabel = stringResource(Lang.tv_subscribe_unsubscribe)
    val detailsLabel = stringResource(Lang.tv_subscribe_details)
    val playIcon = rememberTvNativeIcon(Icons.Rounded.PlayArrow, TV_SUBSCRIBE_PLAY_ICON)
    val detailsIcon = rememberTvNativeIcon(Icons.Outlined.Info, TV_SUBSCRIBE_ICON)
    val downloadIcon = rememberTvNativeIcon(Icons.Rounded.Download, TV_SUBSCRIBE_ICON)
    val versionIcon = rememberTvNativeIcon(Icons.Rounded.Layers, TV_SUBSCRIBE_ICON)
    val unsubscribeIcon = rememberTvNativeIcon(Icons.Rounded.NotificationsOff, TV_SUBSCRIBE_ICON)
    val settingsIcon = rememberTvNativeIcon(Icons.Rounded.Tune, TV_SUBSCRIBE_ICON)
    val subscribeFlow = LocalTvSubscribeFlow.current
    // 控制台要开这一部的下载弹窗 (见 TvSubscribeFlow.openDownloads)
    TvSubscribeDownloadsRequestEffect(cardId, subscribeFlow) { dialog = TvSubscribeHeroDialog.Downloads() }
    val rowIcons = mapOf(
        TvPanelIcon.WAITING to rememberTvNativeIcon(Icons.Rounded.Schedule, TV_SUBSCRIBE_ROW_ICON),
        TvPanelIcon.QUEUED to rememberTvNativeIcon(Icons.Rounded.HourglassTop, TV_SUBSCRIBE_ROW_ICON),
        TvPanelIcon.FINDING to rememberTvNativeIcon(Icons.Rounded.Search, TV_SUBSCRIBE_ROW_ICON),
        TvPanelIcon.DOWNLOADING to rememberTvNativeIcon(Icons.Rounded.Downloading, TV_SUBSCRIBE_ROW_ICON),
        TvPanelIcon.DONE to rememberTvNativeIcon(Icons.Rounded.DownloadDone, TV_SUBSCRIBE_ROW_ICON),
        TvPanelIcon.PROBLEM to rememberTvNativeIcon(Icons.Rounded.ErrorOutline, TV_SUBSCRIBE_ROW_ICON),
        TvPanelIcon.LATE to rememberTvNativeIcon(Icons.Rounded.Update, TV_SUBSCRIBE_ROW_ICON),
        TvPanelIcon.REMOVED to rememberTvNativeIcon(Icons.Rounded.DeleteOutline, TV_SUBSCRIBE_ROW_ICON),
        TvPanelIcon.WATCHED to rememberTvNativeIcon(Icons.Rounded.Visibility, TV_SUBSCRIBE_ROW_ICON),
        TvPanelIcon.EARLIER to rememberTvNativeIcon(Icons.AutoMirrored.Rounded.PlaylistAdd, TV_SUBSCRIBE_ROW_ICON),
        TvPanelIcon.UNWATCHED to rememberTvNativeIcon(Icons.Rounded.PlayCircleOutline, TV_SUBSCRIBE_ROW_ICON),
    )
    // 上一次给列表的是哪部 (判断换番, 换番滚回顶)
    val pushed = remember { TvSubscribePanelPushed() }

    SideEffect {
        val buttons = extension.buttons
        extension.setInfo(card?.title.orEmpty(), airing, versionLine, detail = if (updateLine.isEmpty) preference else updateLine)
        buttons.setIcon(TvSubscribeButton.PLAY, playIcon)
        buttons.setIcon(TvSubscribeButton.DETAILS, detailsIcon)
        buttons.setIcon(TvSubscribeButton.VERSION, versionIcon)
        buttons.setLabel(TvSubscribeButton.VERSION, versionLabel)
        buttons.setShown(TvSubscribeButton.VERSION, follow && !basic)
        buttons.setIcon(TvSubscribeButton.DOWNLOAD, downloadIcon)
        buttons.setLabel(TvSubscribeButton.DOWNLOAD, downloadLabel)
        // 挂载位置 1: 「下载管理」(见 TvSubscribeDownloadHero.kt)
        buttons.setShown(TvSubscribeButton.DOWNLOAD, tvSubscribeDownloadButtonShown(follow) && !basic)
        buttons.setIcon(TvSubscribeButton.SETTINGS, settingsIcon)
        buttons.setLabel(TvSubscribeButton.SETTINGS, settingsLabel)
        buttons.setShown(TvSubscribeButton.SETTINGS, follow && !basic)
        buttons.setIcon(TvSubscribeButton.UNSUBSCRIBE, unsubscribeIcon)
        buttons.setLabel(TvSubscribeButton.UNSUBSCRIBE, unsubscribeLabel)
        buttons.setShown(TvSubscribeButton.UNSUBSCRIBE, follow)
        buttons.setLabel(TvSubscribeButton.PLAY, tvSubscribePlayLabel(cardInput, play, texts))
        buttons.setEnabled(TvSubscribeButton.PLAY, play != null)
        buttons.setNote(playNote)
        buttons.setLabel(TvSubscribeButton.DETAILS, detailsLabel)
        // 新作通知的详情 (同一个扩展, 见 TvSubscribeNewWorksHeroContent) 藏过它
        buttons.setShown(TvSubscribeButton.DETAILS, true)
        // 断更时「订阅版本」那颗上一个点
        buttons.setDot(TvSubscribeButton.VERSION, updateLine.warn.isNotEmpty())
        buttons.onClick = { button ->
            when (button) {
                TvSubscribeButton.PLAY -> if (cardId != null && play != null) navigator.navigateEpisodeDetails(cardId, play.episodeId)
                TvSubscribeButton.DETAILS -> onOpenDetails()
                // 版本列表 (不下载的订阅也是: 新剧集通知、进应用快看照它看)
                TvSubscribeButton.VERSION -> if (cardId != null) dialog = TvSubscribeHeroDialog.Versions()
                // 新剧集与已播出的各集: 下载弹窗 (本机的下载还没读出来时等它读出来再开)
                TvSubscribeButton.DOWNLOAD -> if (cardId != null) dialog = TvSubscribeHeroDialog.Downloads()
                // 同系列与新作通知
                TvSubscribeButton.SETTINGS -> if (cardId != null) subscribeFlow?.openSettings(cardId, card.title)
                TvSubscribeButton.UNSUBSCRIBE -> if (cardId != null) subscribeFlow?.unsubscribe(cardId, card.title, toaster, after = onUnsubscribed)
            }
        }
        extension.panel.icons = rowIcons
        if (stats != null && rows != null) {
            extension.setHeader(texts.episodesHeader, stats)
            val reset = pushed.subjectId != cardId
            pushed.subjectId = cardId
            extension.panel.setContent(rows, reset = reset)
            extension.landPendingRow()
        }
        extension.panel.onAction = { action ->
            val id = cardId
            when (action) {
                is TvSubscribePanelAction.Play -> if (id != null) {
                    extension.leaveFromRow(tvSubscribeEpisodeRowKey(action.episodeId))
                    navigator.navigateEpisodeDetails(id, action.episodeId)
                }
                // 直接要这一集 (O5, 照订阅取; 同「自动选择」)
                is TvSubscribePanelAction.Download -> if (id != null && listInput != null) {
                    tvSubscribeDownloadEpisodeNow(id, action.episodeId, tvSubscribeEpisodeSort(listInput, action.episodeId), pick = null, model, scope, toaster)
                }

                is TvSubscribePanelAction.ShowDetails -> dialog = TvSubscribeHeroDialog.EpisodeDetails(action.episodeId)
                is TvSubscribePanelAction.ShowIntro -> dialog = TvSubscribeHeroDialog.EpisodeIntro(action.episodeId)
                // 打开通知中心里这一部那一条, 焦点在第一个操作上
                is TvSubscribePanelAction.Attend -> if (cardId != null) TvNotices.handle(TvSubscribeAttentionNotice.keyOf(cardId))
                // 逐部查看停在这一部 (「已查到版本」里的几部都在)
                TvSubscribePanelAction.Review -> if (cardId != null) TvSubscribeReview.open(startSubjectId = cardId)
                // 去能解决它的那一页; 从这一行离开, 返回时回到它
                is TvSubscribePanelAction.FixPause -> {
                    extension.leaveFromRow(TV_SUBSCRIBE_PAUSE_ROW_KEY)
                    tvSubscribeFixPause(navigator, action.pause)
                }

                is TvSubscribePanelAction.OpenWork, TvSubscribePanelAction.None -> Unit
            }
        }
    }

    val subscription = cardInput?.subscription
    if (cardId != null && subscription != null) {
        TvSubscribeHeroDialogs(
            dialog,
            { next ->
                // 在列表那一行开的一串弹窗整个关掉 (办成了、按返回退到底): 焦点回到办的那一集那一行
                if (next == null) tvSubscribeDialogReturnEpisode(dialog)?.let { extension.returnToRow(tvSubscribeEpisodeRowKey(it)) }
                dialog = next
            },
            cardId, card.title, subscription, model, scope,
            downloads = autoDownload,
            episodes = listInput,
            episodeOrder = rows.orEmpty().mapNotNull { ((it as? TvSubscribePanelRow.Line)?.longAction as? TvSubscribePanelAction.ShowDetails)?.episodeId },
            onPlay = { episodeId -> navigator.navigateEpisodeDetails(cardId, episodeId) },
        )
    }
}

/** [TvSubscribeHeroContent] 上一次推给列表的番 (只在 SideEffect 里读写) */
private class TvSubscribePanelPushed {
    var subjectId: Int? = null
}

/** hero 里几块的样子: 字号走主题排版 (跟着界面缩放), 铺着模糊背景时字用 hero 的颜色. */
@Composable
private fun rememberTvSubscribePanelStyle(heroBlur: Boolean): TvSubscribePanelStyle {
    val density = LocalDensity.current
    val content = if (heroBlur) tvHeroContentColor() else LocalContentColor.current
    val typography = MaterialTheme.typography
    val focusContainer = aniFocusContainerColor()
    val focusContent = aniFocusContentColor()
    val error = MaterialTheme.colorScheme.error
    val onError = MaterialTheme.colorScheme.onError
    val header = tvPosterWallHeaderStyle()
    val touch = LocalTvTouchInputEnabled.current
    return remember(density, content, typography, focusContainer, focusContent, error, onError, header, touch) {
        TvSubscribePanelStyle(
            density = density.density,
            title = typography.headlineSmall.copy(fontWeight = FontWeight.Bold).toTvNativeTextStyle(density, content),
            body = typography.bodyLarge.toTvNativeTextStyle(density, content),
            small = typography.bodyMedium.toTvNativeTextStyle(density, content),
            button = typography.labelLarge.toTvNativeTextStyle(density, content),
            header = header.toTvNativeTextStyle(density, content),
            content = content.toArgb(),
            muted = content.copy(alpha = TV_SUBSCRIBE_MUTED_ALPHA).toArgb(),
            faint = content.copy(alpha = TV_SUBSCRIBE_FAINT_ALPHA).toArgb(),
            warn = error.toArgb(),
            onWarn = onError.toArgb(),
            focusContainer = focusContainer.toArgb(),
            focusContent = focusContent.toArgb(),
            buttonIdle = content.copy(alpha = 0.12f).toArgb(),
            touch = touch,
        )
    }
}

/** 按钮上的图标 (同按钮视图里图标的大小) */
internal val TV_SUBSCRIBE_ICON = 22.dp
internal val TV_SUBSCRIBE_PLAY_ICON = 20.dp

/** 每集一行打头的状态图标 (同列表视图里图标的大小) */
private val TV_SUBSCRIBE_ROW_ICON = 22.dp

/** 第三级的字 (删了、没找到这类不用管的那一格) 的不透明度: tvOS 的第三级是次要的六成 */
private const val TV_SUBSCRIBE_FAINT_ALPHA = 0.45f

/** 几点播、还要多久这类字隔这么久重算 */
private const val TV_SUBSCRIBE_CLOCK_TICK = 60_000L

/** 订阅详情里停在一部多久再取它的「同系列作品」(左右翻过去的不发请求) */
private const val TV_SUBSCRIBE_SERIES_DELAY_MILLIS = 800L
