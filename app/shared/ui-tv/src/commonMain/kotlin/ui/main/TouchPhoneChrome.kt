/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.repository.person.PersonDetailsRepository
import me.him188.ani.app.data.repository.subject.SetSubjectCollectionTypeOrDeleteUseCase
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.EpisodeNavigationGuardRegistry
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.platform.PhoneCardMenuSource
import me.him188.ani.app.platform.platformPhoneTabBar
import me.him188.ani.app.ui.adaptive.LocalAniTopAppBarExpandedHeight
import me.him188.ani.app.ui.downloads.LocalTvSubscribeFlow
import me.him188.ani.app.ui.foundation.LocalWindowDensity
import me.him188.ani.app.ui.foundation.playback.BackgroundStart
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionEntry
import me.him188.ani.app.ui.foundation.theme.AniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.LocalAniSurfacePalette
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarArea
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarInset
import me.him188.ani.app.ui.foundation.tv.TouchPhoneBarArea
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBar
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.isTouchPhoneUpright
import me.him188.ani.app.ui.foundation.tv.showsTouchPhoneBar
import me.him188.ani.app.ui.foundation.tv.tvPosterWallColorScheme
import me.him188.ani.app.ui.foundation.tv.wall.TvWallCardSystemMenu
import me.him188.ani.app.ui.foundation.tv.wall.cardMenuSurface
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_collection_delete
import me.him188.ani.app.ui.lang.subject_collection_doing
import me.him188.ani.app.ui.lang.subject_collection_done
import me.him188.ani.app.ui.lang.subject_collection_dropped
import me.him188.ani.app.ui.lang.subject_collection_on_hold
import me.him188.ani.app.ui.lang.subject_collection_wish
import me.him188.ani.app.ui.lang.subject_details_rating_summary
import me.him188.ani.app.ui.lang.subject_details_ratings_count
import me.him188.ani.app.ui.lang.touch_phone_accessory_drop_hint
import me.him188.ani.app.ui.lang.touch_phone_card_download
import me.him188.ani.app.ui.lang.touch_phone_card_image_copy
import me.him188.ani.app.ui.lang.touch_phone_card_image_denied
import me.him188.ani.app.ui.lang.touch_phone_card_image_failed
import me.him188.ani.app.ui.lang.touch_phone_card_image_save
import me.him188.ani.app.ui.lang.touch_phone_card_image_saved
import me.him188.ani.app.ui.lang.touch_phone_card_image_share
import me.him188.ani.app.ui.lang.touch_phone_card_no_episode
import me.him188.ani.app.ui.lang.touch_phone_card_open_in_safari
import me.him188.ani.app.ui.lang.touch_phone_card_play
import me.him188.ani.app.ui.lang.touch_phone_card_play_failed
import me.him188.ani.app.ui.lang.touch_phone_card_remove_confirm
import me.him188.ani.app.ui.lang.touch_phone_card_remove_note
import me.him188.ani.app.ui.lang.touch_phone_card_share
import me.him188.ani.app.ui.lang.tv_subscribe_subscribe
import me.him188.ani.app.ui.subject.collection.playKeyEpisodeId
import me.him188.ani.app.ui.subject.person.PeoplePreviewTarget
import me.him188.ani.app.ui.subject.rememberSubjectStatusStrings
import me.him188.ani.app.ui.subscription.touch.TouchSubscriptions
import me.him188.ani.app.ui.subscription.touch.touchBasicSubscriptionsAvailable
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

/**
 * 手机的底栏 (标签栏 + 常驻条) 与从常驻条长出来的动作面板, 画在整个应用 ([content], 导航在里面) 外面一层: 推进来的页 (详情、时间表、设置…)
 * 上照样在, 同 iOS 的标签栏; 播放页这类整屏的页没有 (见 showsTouchPhoneBar)。iPhone (iOS 26 起) 交给系统画 (见 PlatformPhoneTabBar、
 * [TouchPhoneNativeBarSync]), 别处画 Compose 仿的 ([TouchPhoneBottomBar])。
 *
 * - 点标签交给 [TouchPhoneTabStacks] (每个标签各记一叠页面); 换完几帧后清掉它的「不放转场」;
 * - 应用那一层挂上 hazeSource (Compose 底栏的玻璃糊它) 与滚动收起 ([touchPhoneBarScroll]), 给页面 [LocalTouchPhoneBarInset];
 * - 底栏此刻占的地方写进 [TouchPhoneBarArea], 要盖住底栏的 (应用内小窗) 画在它后面;
 * - 换了一页或换了标签, 底栏展开。
 *
 * 不是手机时只画 [content]: 套的几层结构不变, 平板分屏的窗口变宽时应用不重建。
 */
@Composable
fun TouchPhoneChromeHost(navigator: AniNavigator, playback: PlaybackSessionEntry, content: @Composable () -> Unit) {
    val phone = isTouchPhone()
    SideEffect { TouchPhoneTabStacks.enabled = phone }
    val hazeState = rememberHazeState()
    val barState = remember { TouchPhoneBottomBarState() }
    val pager = remember { TouchPhoneNowPlayingPager() }
    // 这一层比导航栈建得早 (栈由 AniAppContent 建好后才交给 navigator): 等栈有了再读, 之后读的是栈本身, 换页跟着重组
    val backStack by produceState<List<NavRoutes>?>(null, navigator) { value = navigator.awaitBackStack() }
    val stack = backStack.orEmpty()
    val top = stack.lastOrNull()
    val barShown = phone && top != null && top.showsTouchPhoneBar()
    val tab = TouchPhoneTabStacks.current

    val instant = TouchPhoneTabStacks.instantSwitch
    LaunchedEffect(instant) {
        if (instant) {
            // 导航那一帧按它定了转场之后再清
            repeat(2) { withFrameNanos { } }
            TouchPhoneTabStacks.settleSwitch()
        }
    }
    // 换了一页 / 换了标签: 展开; 推进来的新页在顶上, 退回去或换过去的那一页不知道滚在哪
    var lastDepth by remember { mutableIntStateOf(stack.size) }
    LaunchedEffect(tab, top) {
        barState.collapsed = false
        barState.atTop = stack.size > lastDepth
        lastDepth = stack.size
    }
    // 再点一下已选中的标签或点了状态栏, 页面滚回顶上: 底栏也展开
    LaunchedEffect(barState) {
        merge(TouchPhoneTabStacks.scrollToTop, TouchPhoneStatusBar.tapped).collect {
            barState.collapsed = false
            barState.atTop = true
        }
    }

    val barArea = remember { TouchPhoneBarArea() }
    TouchPhoneBarAreaSync(barArea, barShown, barState, native = platformPhoneTabBar != null)

    Box(Modifier.fillMaxSize()) {
        // 手机横着只有播放页全屏 (没有底栏): 不挂, 视频与弹幕不用再多录一层
        val barSource = if (isTouchPhoneUpright()) Modifier.hazeSource(hazeState).touchPhoneBarScroll(barState) else Modifier
        Box(Modifier.fillMaxSize().then(barSource)) {
            CompositionLocalProvider(
                LocalTouchPhoneBarInset provides if (barShown) touchPhoneBottomBarHeight() else 0.dp,
                LocalTouchPhoneBarArea provides barArea,
            ) {
                content()
            }
        }
        if (phone) {
            val onSelect: (TouchPhoneTab) -> Unit = remember(navigator) { { TouchPhoneTabStacks.select(it, navigator) } }
            val nativeBar = platformPhoneTabBar
            if (nativeBar != null) {
                TouchPhoneNativeBarSync(nativeBar, barShown, tab, onSelect, barState, pager, navigator, playback)
                // 长按海报卡出系统的菜单 (见 TvWallCardSystemMenu)
                TouchCardMenuSync(nativeBar, nativeBar::setCardMenuSource, navigator, playback)
            } else if (barShown) {
                TouchPhoneBottomBar(
                    tab, onSelect, barState, hazeState, navigator,
                    playback = playback,
                    pager = pager,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    badges = rememberTouchPhoneTabBadges(),
                )
            }
        }
        // 盖在底栏上面的应用内小窗 (见 AboveTouchPhoneBar); 不是手机时也从这里画, 平板分屏的窗口变宽时视频不重建
        barArea.above?.invoke()
        // 从 Compose 常驻条长出来的动作面板 (压在底栏上面, 同常驻条一样糊应用那一层; 系统画的常驻条按住是系统菜单), 见 TouchPhoneMorphPanel
        if (phone) TouchPhoneMorphHostSlot(hazeState)
    }
}

/**
 * 把底栏此刻占的地方写进 [area]: 没有底栏的页为 0; Compose 画的照收没收起算; 系统画的 ([native]) 照它报的 ([TouchPhoneBottomBarState.nativeHeight]),
 * 刚出来还没报时按展开算 (底栏每次出来都是展开的)。
 */
@Composable
private fun TouchPhoneBarAreaSync(area: TouchPhoneBarArea, shown: Boolean, state: TouchPhoneBottomBarState, native: Boolean) {
    val expanded = touchPhoneBottomBarHeight()
    val collapsed = touchPhoneCollapsedBarHeight()
    val bottom = touchPhoneBarBottom()
    val density = LocalDensity.current
    // 系统报的是点: 按窗口本身的 density 换, 不乘界面缩放
    val pointScale = LocalWindowDensity.current.density
    val nativeHeight = state.nativeHeight
    val top = when {
        !shown -> 0
        native && nativeHeight != null -> (nativeHeight * pointScale).roundToInt()
        else -> with(density) { (if (state.collapsed && !native) collapsed else expanded).roundToPx() }
    }
    val bottomPx = if (shown) with(density) { bottom.roundToPx() } else 0
    LaunchedEffect(shown) { if (!shown) state.nativeHeight = null }
    // 就在组合里写: 读它的 (小窗) 都在这后面组合, 离开播放页的那一帧小窗与底栏同时出来, 位置当场就对
    area.top = top
    area.bottom = bottomPx
}

/**
 * 手机上的配色层: 整个应用 (页面、底栏、根上挂的弹窗 —— 一起看、更新提示、反馈等) 换成手机那几档 ([AniSurfacePalette.Phone], iOS 系统色:
 * 浅色卡片墙页白底、小块 systemGray6; 深色页面底跟外壳、小块 #1C1C1E), 里面再用到这几档的地方 ([LocalAniSurfacePalette]: 海报墙、详情页、外壳、
 * 面板) 都跟着取手机那套; 分组列表那一类页面与面板再套 [TouchPhoneGroupedTheme]。不是手机时照原样。
 * 窗口在手机与平板宽度之间变时只换配色, 不换组合的结构 (里面的状态不丢)。
 */
@Composable
fun TouchPhoneTheme(content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val phone = isTouchPhone()
    val palette = if (phone) AniSurfacePalette.Phone else LocalAniSurfacePalette.current
    // 配色对象按底色方案记住: 配色是静态的 CompositionLocal, 每次重组换新实例会让整个应用重组
    val scheme = remember(base, phone) { if (phone) tvPosterWallColorScheme(base, palette) else base }
    // 点按照 iOS (不画水波纹, 列表行按下垫灰, 见 TouchPhonePressStyle); 上游页面顶栏 (AniTopAppBar) 的高同首页顶上那一行,
    // 标题与系统画的顶栏按钮、玻璃圆钮同一条中线 (见 LocalAniTopAppBarExpandedHeight). 不是手机时只换值、不换结构
    val topBarHeight = if (phone) TOUCH_PHONE_HEADER_ITEM + TOUCH_PHONE_HEADER_VERTICAL_PADDING * 2 else TopAppBarDefaults.TopAppBarExpandedHeight
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalAniTopAppBarExpandedHeight provides topBarHeight,
            LocalAniSurfacePalette provides palette,
        ) { TouchPhonePressStyle(content) }
    }
}

/**
 * 长按海报卡出系统的菜单: 把问卡片的那一头交给平台 ([setSource]; iPhone 经系统底栏, iPad 经 PlatformCardMenu, 都是 iOS 26 起), 卡片不再自己认长按; 离开组合时收回。
 * [setLayerSource] = 弹窗那一层 (「查看全部」的画廊) 也挂一份 (见 PlatformCardMenu.setLayerCardMenuSource); null = 平台只有主界面那一份 (iPhone, 画廊是底部面板)。
 * 预览上的条目信息先看本地有没有, 没有才去取 (同进详情页那一次), 等不过 5 秒就只写卡片上的字; 只有本地用户能取消追番 (Bangumi 不能取消收藏)。
 */
@Composable
internal fun TouchCardMenuSync(
    host: Any,
    setSource: (PhoneCardMenuSource?) -> Unit,
    navigator: AniNavigator,
    playback: PlaybackSessionEntry,
    setLayerSource: ((layerView: Any, source: PhoneCardMenuSource?) -> Unit)? = null,
) {
    // 交给系统的是点: 按窗口本身的 density 换, 不乘界面缩放
    val density = LocalWindowDensity.current.density
    val labels = TvWallCardSystemMenu.Labels(
        states = listOf(
            TvWallCardSystemMenu.Labels.State(UnifiedCollectionType.WISH, stringResource(Lang.subject_collection_wish), "heart"),
            TvWallCardSystemMenu.Labels.State(UnifiedCollectionType.DOING, stringResource(Lang.subject_collection_doing), "play.circle"),
            TvWallCardSystemMenu.Labels.State(UnifiedCollectionType.DONE, stringResource(Lang.subject_collection_done), "checkmark.circle"),
            TvWallCardSystemMenu.Labels.State(UnifiedCollectionType.ON_HOLD, stringResource(Lang.subject_collection_on_hold), "pause.circle"),
            TvWallCardSystemMenu.Labels.State(UnifiedCollectionType.DROPPED, stringResource(Lang.subject_collection_dropped), "xmark.circle"),
        ),
        remove = stringResource(Lang.subject_collection_delete),
        removeConfirm = stringResource(Lang.touch_phone_card_remove_confirm),
        removeNote = stringResource(Lang.touch_phone_card_remove_note),
        ratingSummaryFormat = stringResource(Lang.subject_details_rating_summary),
        ratingCountFormat = stringResource(Lang.subject_details_ratings_count),
        status = rememberSubjectStatusStrings(),
        share = stringResource(Lang.touch_phone_card_share),
        openInSafari = stringResource(Lang.touch_phone_card_open_in_safari),
        play = stringResource(Lang.touch_phone_card_play),
        download = stringResource(Lang.touch_phone_card_download),
        accessoryDropHint = stringResource(Lang.touch_phone_accessory_drop_hint, "%1\$s"),
        subscribe = stringResource(Lang.tv_subscribe_subscribe),
        image = TvWallCardSystemMenu.Labels.ImageLabels(
            share = stringResource(Lang.touch_phone_card_image_share),
            save = stringResource(Lang.touch_phone_card_image_save),
            copy = stringResource(Lang.touch_phone_card_image_copy),
            saved = stringResource(Lang.touch_phone_card_image_saved),
            denied = stringResource(Lang.touch_phone_card_image_denied),
            failed = stringResource(Lang.touch_phone_card_image_failed),
        ),
    )
    val currentLabels by rememberUpdatedState(labels)
    val scope = rememberCoroutineScope()
    val repository = remember { GlobalKoin.get<SubjectCollectionRepository>() }
    val people = remember { GlobalKoin.get<PersonDetailsRepository>() }
    val setType = remember { GlobalKoin.get<SetSubjectCollectionTypeOrDeleteUseCase>() }
    val context = LocalContext.current
    val toaster = LocalToaster.current
    val noEpisode = stringResource(Lang.touch_phone_card_no_episode)
    val playFailed = stringResource(Lang.touch_phone_card_play_failed)
    val currentNavigator by rememberUpdatedState(navigator)
    val currentPlayback by rememberUpdatedState(playback)
    val currentContext by rememberUpdatedState(context)
    val currentNoEpisode by rememberUpdatedState(noEpisode)
    val currentPlayFailed by rememberUpdatedState(playFailed)
    val page = cardMenuSurface()
    // 基础订阅的地方 (手机、iPad) 菜单里列「订阅」; 电视那套订阅界面有自己的入口
    val basicSubscriptions = touchBasicSubscriptionsAvailable && LocalTvSubscribeFlow.current == null
    val subscriptionReads = remember { GlobalKoin.getOrNull<SubscriptionReads>() }
    DisposableEffect(host, density, page) {
        TvWallCardSystemMenu.enabled = true
        TvWallCardSystemMenu.pageSurface = page
        /** 播 [episodeId]: [background] = 在后台播, 人留在这一页 (不保留播放会话的形态没有后台会话, 照样进播放页); 被一起看挡下返回 false */
        fun startEpisode(id: Int, episodeId: Int, background: Boolean): Boolean {
            // 后台起别的集: 一起看跟随房主时同进播放页一样被挡 (进播放页的那一路在 navigateEpisodeDetails 里挡)
            if (background && !EpisodeNavigationGuardRegistry.checkOrNotifyDenied(id, episodeId)) return false
            if (!background || !currentPlayback.startInBackground(id, episodeId, currentContext, BackgroundStart.Play)) {
                currentNavigator.navigateEpisodeDetails(id, episodeId)
            }
            return true
        }

        fun sourceOf(layer: Any?): PhoneCardMenuSource = TvWallCardSystemMenu.source(
            density, { currentLabels }, scope,
            layer = layer,
            subject = { id -> withTimeoutOrNull(5.seconds) { repository.subjectCollectionFlow(id).first() } },
            collectionType = { repository.getSubjectCollectionTypeOffline(it) },
            canRemove = { UserProfiles.current.isLocal },
            setCollectionType = { id, type -> setType(id, type) },
            // 播哪一集同追番页卡片上的播放键 (playKeyEpisodeId); 后台播放 (卡片拖到常驻条上) 同常驻条上的播放键
            play = play@{ id, background ->
                // 读不到 (超时、条目删了或没权限看): 说读取失败, 不当成没有能播的集
                val info = try {
                    withTimeoutOrNull(5.seconds) { repository.subjectCollectionFlow(id).first() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (info == null) {
                    toaster.toast(currentPlayFailed)
                    return@play false
                }
                val episodeId = info.playKeyEpisodeId()
                if (episodeId == null) {
                    toaster.toast(currentNoEpisode)
                    return@play false
                }
                startEpisode(id, episodeId, background)
            },
            playEpisode = { id, episodeId -> startEpisode(id, episodeId, background = true) },
            toast = { toaster.toast(it) },
            // 同详情页的「下载」: 进这一部的缓存页
            download = { id -> currentNavigator.navigateSubjectCaches(id) },
            subscribed = subscriptionReads?.takeIf { basicSubscriptions }?.let { reads -> { id -> reads.subscribedNow(id) } },
            setSubscribed = { id, subscribe, name -> TouchSubscriptions.setSubscribed(id, subscribe, toaster, name) },
            // 角色、制作人员长按的预览上的简介 (只问人物 / 角色本身, 不问详情页另要的那几个计数)
            peopleSummary = { target ->
                withTimeoutOrNull(5.seconds) {
                    when (target) {
                        is PeoplePreviewTarget.Person -> people.personSummary(target.personId)
                        is PeoplePreviewTarget.Character -> people.characterSummary(target.characterId)
                    }
                }
            },
        )
        setSource(sourceOf(null))
        val layers = mutableSetOf<Any>()
        TvWallCardSystemMenu.attachLayer = setLayerSource?.let { set -> { layer -> if (layers.add(layer)) set(layer, sourceOf(layer)) } }
        onDispose {
            TvWallCardSystemMenu.enabled = false
            TvWallCardSystemMenu.attachLayer = null
            setSource(null)
            layers.forEach { setLayerSource?.invoke(it, null) }
        }
    }
}
