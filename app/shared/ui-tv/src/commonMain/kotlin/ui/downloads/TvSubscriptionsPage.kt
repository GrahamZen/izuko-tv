/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.navigation.SubjectDetailPlaceholder
import me.him188.ani.app.ui.foundation.navigation.OnReturnToForeground
import me.him188.ani.app.ui.foundation.tv.TvPosterWallScaled
import me.him188.ani.app.ui.foundation.widgets.aniFocusContainerColor
import me.him188.ani.app.ui.foundation.widgets.aniFocusContentColor
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.collection_tv_tab_order_title
import me.him188.ani.app.ui.lang.tv_subscribe_tab_finished
import me.him188.ani.app.ui.lang.tv_subscribe_tab_airing
import me.him188.ani.app.ui.lang.tv_subscribe_tab_new
import me.him188.ani.app.ui.lang.tv_subscribe_tab_new_works
import me.him188.ani.app.ui.lang.tv_subscribe_tab_upcoming
import me.him188.ani.app.ui.main.LocalTvAdjustWindows
import me.him188.ani.app.ui.main.TvSubscribeTabOrderWindow
import me.him188.ani.app.ui.main.TvPosterWallPreviewPage
import me.him188.ani.app.ui.subject.collection.TvTabWallListItems
import me.him188.ani.app.ui.subject.collection.TvTabWallPage
import me.him188.ani.app.ui.subject.collection.TvTabWallTabOrder
import me.him188.ani.utils.platform.currentTimeMillis
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * 主页「订阅」(侧边栏单独一项, 追番后面; 产品设计「订阅页」): 顶上一条玻璃标签栏三格 (连载中 · 等待开播 · 已完结, 每格写几部,
 * 见 [TvSubscribeTab]), 下面是选中那一格的海报墙 (卡片上按确定进订阅详情, 见 [TvSubscribeWall]). 订阅着的每部作品按播到哪只在一格.
 * 标签栏、换格、落点、返回键与追番页是同一套 ([TvTabWallPage]): 新进本页恒落在第一格的标签上 (三格固定, 空的写 0, 不看哪格有番);
 * 从播放器、详情页返回回到上次那张卡 (订阅详情里回按钮); 订阅详情里标签栏跟着卡片墙淡掉 (海报顶到了它的位置), 退出时同墙一起最后回来.
 * 自动下载整个暂停着时标签行下面一行写为什么, 按确定去能解决它的那一页 ([tvSubscribeFixPause]).
 */
@Composable
fun TvSubscriptionsPage(modifier: Modifier) {
    // 海报墙大小 (动作面板): 卡片按它缩放 (同追番页)
    TvPosterWallScaled { TvSubscriptionsPageContent(modifier) }
}

@Composable
private fun TvSubscriptionsPageContent(modifier: Modifier) {
    val model = viewModel { TvSubscribePageViewModel() }.model
    val scope = rememberCoroutineScope()
    val navigator = LocalNavigator.current
    val cards = rememberTvSubscribeCards(model)
    // 标签行: 用户排的先后 (长按标签 / 动作面板「自定义标签顺序」, 同追番页); 选中项按名字存, 重排不把内容切走
    val tabs = rememberTvSubscribeTabOrder()
    // 网格显示的那一格 (按名字存, 跨导航保存); 新进本页由 TvTabWallPage 换回第一格
    var tabName by rememberSaveable { mutableStateOf(tabs.first().name) }
    val tab = tvSubscribeTabOf(tabName)
    val state = rememberTvSubscribePageState()
    val tabCards = remember(cards, tab) { cards?.filter { it.tab == tab } }
    // 订阅详情里卡片墙停在进去那一刻的数据 (见 TvSubscribeWall). 从详情页、播放器返回 (本页重新组合) 时冻住的那份还没换上,
    // 先照跨导航存的拼回来: 骨架照位置恢复 hero 与焦点, 头一帧用的就得是离开前的先后
    val wallCards = state.frozenCards(tab) ?: cards?.let { state.savedFrozen(tab, it) } ?: tabCards
    val currentWallCards by rememberUpdatedState(wallCards)
    val items = remember { TvTabWallListItems { currentWallCards } }
    val counts = remember(cards) { cards?.groupingBy { it.tab }?.eachCount() }
    val currentCounts by rememberUpdatedState(counts)
    // 新作通知的卡上的编号不是作品 (见 tvNewWorksCardId), 进的是封面那一部 (系列里最新的), 卡上写的是系列名不拿来占位
    val openDetails: (TvSubscribeCard) -> Unit = { card ->
        val id = card.heroSubjectId
        val name = if (card.newWorks == null) card.title else ""
        navigator.navigateSubjectDetails(id, SubjectDetailPlaceholder(id, name = name, coverUrl = card.imageUrl.orEmpty()))
    }
    // 看完一集回来: 当场重读本地条目 (有新集的角标、换格), 不等下一分钟. 从播放器返回时本页是重新组合起来的, 而回到前台只算
    // 组合活过一次导航的 (见 OnReturnToForeground), 所以组合起来的这一刻也读一次 (模型跟着页面条目活, 刚进页还没读出订阅时什么都不做)
    LaunchedEffect(model) { model.reloadSubjects() }
    OnReturnToForeground("subscriptions-data") { model.reloadSubjects() }
    // 自动下载整个暂停着 (这台电视或网络的事): 标签行下面写一行为什么, 能去解决的按确定去
    val pause by model.pause.collectAsState()
    val noticeFocus = remember { FocusRequester() }
    val fixable = pause?.let { tvSubscribePauseHint(it) != null } == true
    // 标签顺序: 长按一个标签或动作面板里的「自定义标签顺序」, 开盖在本页上的排序窗口 (同追番页)
    val adjustWindows = LocalTvAdjustWindows.current
    val tabOrderTitle = stringResource(Lang.collection_tv_tab_order_title)
    val tabOrder = remember(adjustWindows, tabOrderTitle) {
        adjustWindows?.let { windows ->
            TvTabWallTabOrder<TvSubscribeTab>(
                title = tabOrderTitle,
                openFromTab = { tab, onClosed -> windows.open(TvSubscribeTabOrderWindow(tab, onClosed)) },
                openFromPanel = { onClosed -> windows.open(TvSubscribeTabOrderWindow(null, onClosed = onClosed)) },
            )
        }
    }

    TvTabWallPage(
        nativeState = state.grid,
        tabs = tabs,
        gridTab = { tvSubscribeTabOf(tabName) },
        showGridTab = { tabName = it.name },
        gridKeyOf = { it.ordinal },
        // 还没读出来时不写数
        counts = { t -> currentCounts?.let { it[t] ?: 0 } },
        label = { stringResource(it.label) },
        items = items,
        subjectIdOf = { it.subjectId },
        onOpen = openDetails,
        // 播放键同订阅详情里的「播放」(见 tvSubscribePlayTarget); 还没有能播的集进详情页
        onPlay = { card ->
            val id = card.subjectId
            val target = model.snapshot.value?.of(id)?.let { subscribed ->
                tvSubscribePlayTarget(
                    TvSubscribeHeroInput(subscribed, model.steadyDownloadsOf(id).value.orEmpty(), currentTimeMillis(), TimeZone.currentSystemDefault()),
                )
            }
            if (target != null) navigator.navigateEpisodeDetails(id, target.episodeId) else openDetails(card)
        },
        onRefresh = { scope.launch { model.reloadSubjects() } },
        page = "subscriptions",
        wallScalePage = TvPosterWallPreviewPage.COLLECTION,
        modifier = modifier,
        // 订阅详情里焦点在按钮上 (海报不落焦点)
        // 从列表那一行开播离开的回到那一行 (行键用掉就清, 返回时这里会被叫好几次)
        heroLanding = {
            val row = state.heroRow
            state.heroRow = null
            state.panel?.focusLanding(row)
        },
        hideTabsInHero = true,
        // 卡片上按确定恒进订阅详情
        confirmPlays = false,
        notice = pause?.let { paused -> { TvSubscribePauseNotice(paused, noticeFocus.takeIf { fixable }) { tvSubscribeFixPause(navigator, paused) } } },
        noticeFocus = noticeFocus.takeIf { fixable },
        tabOrder = tabOrder,
    ) {
        TvSubscribeWall(this, tab, state, model, cards, tabCards, wallCards, empty = cards?.isEmpty() == true)
    }
}

/**
 * 订阅页的卡 ([TvSubscribeModel.cards]: 在后台排好, 下载进度一跳不在主线程上重排整墙); 都读出来之前为 null.
 */
@Composable
internal fun rememberTvSubscribeCards(model: TvSubscribeModel): List<TvSubscribeCard>? = model.cards.collectAsState().value

/**
 * 标签行下面那一行: 自动下载为什么整个暂停着 ([pause], 见 [tvSubscribePause]), 提醒色. 有能去解决它的那一页时 ([focus] 不为 null) 能落焦点,
 * 聚焦时铺底、后面接按确定去哪, 按确定 [onFix].
 */
@Composable
private fun TvSubscribePauseNotice(pause: DevicePause, focus: FocusRequester?, onFix: () -> Unit) {
    val text = stringResource(tvSubscribePauseText(pause))
    val hint = tvSubscribePauseHint(pause)?.let { stringResource(it) }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(TV_SUBSCRIBE_NOTICE_RADIUS)
    Text(
        if (focused && hint != null) "$text · $hint" else text,
        if (focus == null) Modifier else Modifier
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) aniFocusContainerColor() else Color.Transparent, shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onFix)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = if (focused) aniFocusContentColor() else MaterialTheme.colorScheme.error,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 去能解决下载被挡着 ([pause]) 的那一页: 缓存位置去设置的「存储」, 空间不够去下载页, 数据源查不成、网盘的事去设置的数据源; BT 服务连不上没有能去的地方.
 * 订阅页标签行下面那一行、订阅详情列表最上面那一行共用.
 */
internal fun tvSubscribeFixPause(navigator: AniNavigator, pause: DevicePause) {
    when (pause) {
        DevicePause.STORAGE_MISSING, DevicePause.STORAGE_UNUSABLE -> navigator.navigateSettings(SettingsTab.STORAGE)
        DevicePause.LOW_SPACE -> navigator.navigateCaches()
        // 网盘的登录与空间在数据源那一页里
        DevicePause.UNREACHABLE, DevicePause.DRIVE_LOGIN, DevicePause.DRIVE_SPACE -> navigator.navigateSettings(SettingsTab.MEDIA_SOURCE)
        DevicePause.BT_SERVICE -> Unit
    }
}

private fun tvSubscribeTabOf(name: String): TvSubscribeTab = TvSubscribeTab.entries.firstOrNull { it.name == name } ?: TvSubscribeTab.entries.first()

/** 标签上的字 */
internal val TvSubscribeTab.label: StringResource
    get() = when (this) {
        TvSubscribeTab.Airing -> Lang.tv_subscribe_tab_airing
        TvSubscribeTab.Upcoming -> Lang.tv_subscribe_tab_upcoming
        TvSubscribeTab.Finished -> Lang.tv_subscribe_tab_finished
        TvSubscribeTab.NewWorks -> Lang.tv_subscribe_tab_new_works
    }

/**
 * 订阅详情放送那一行打头写的 (标签栏在订阅详情里藏着, 跨标签翻过去也看得出到了哪一格): 连载中那一格有能看而没看的写「有新集」, 看完的不写
 * (放送那一行本来就写连载中); 别的格写格名.
 */
internal val TvSubscribeCard.stateLabel: StringResource?
    get() = when (tab) {
        TvSubscribeTab.Airing -> Lang.tv_subscribe_tab_new.takeIf { newCount > 0 }
        else -> tab.label
    }

/** 隔这么久按此刻重分一次 (同追番页「追更」) */
internal const val TV_SUBSCRIBE_REGROUP_MILLIS = 60_000L

/** 暂停那一行聚焦时铺底的圆角 */
private val TV_SUBSCRIBE_NOTICE_RADIUS = 8.dp
