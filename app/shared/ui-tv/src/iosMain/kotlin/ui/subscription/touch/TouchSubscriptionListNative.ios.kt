/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitViewController
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.platform.PlatformSubscriptionList
import me.him188.ani.app.platform.PlatformSubscriptionListContent
import me.him188.ani.app.platform.PlatformSubscriptionListDone
import me.him188.ani.app.platform.PlatformSubscriptionListListener
import me.him188.ani.app.platform.PlatformSubscriptionListNotice
import me.him188.ani.app.platform.PlatformSubscriptionListPage
import me.him188.ani.app.platform.PlatformSubscriptionListRow
import me.him188.ani.app.platform.PlatformSubscriptionListSection
import me.him188.ani.app.platform.PlatformSubscriptionListStrings
import me.him188.ani.app.platform.platformSubscriptionList
import me.him188.ani.app.ui.foundation.bangumiCoverThumbnailUrl
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarInset
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.foundation.tv.tvPosterWallBackground
import me.him188.ani.app.ui.foundation.tv.wall.CardPreview
import me.him188.ani.app.ui.foundation.tv.wall.CardPreviewTarget
import me.him188.ani.app.ui.foundation.tv.wall.TvWallCardSystemMenu
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.cache_management_enter_selection_mode
import me.him188.ani.app.ui.lang.cache_subject_cancel
import me.him188.ani.app.ui.lang.playback_history_exit_selection
import me.him188.ani.app.ui.lang.playback_history_select_all
import me.him188.ani.app.ui.lang.touch_phone_card_play
import me.him188.ani.app.ui.lang.touch_subscribe_empty
import me.him188.ani.app.ui.lang.touch_subscribe_feed_more
import me.him188.ani.app.ui.lang.touch_subscribe_feed_unwatched
import me.him188.ani.app.ui.lang.touch_subscribe_hint
import me.him188.ani.app.ui.lang.touch_subscribe_list_selected
import me.him188.ani.app.ui.lang.touch_subscribe_list_title
import me.him188.ani.app.ui.lang.touch_subscribe_list_unsubscribe_body
import me.him188.ani.app.ui.lang.touch_subscribe_notifications_off
import me.him188.ani.app.ui.lang.touch_subscribe_notifications_off_body
import me.him188.ani.app.ui.lang.touch_subscribe_open_settings
import me.him188.ani.app.ui.lang.touch_subscribe_section_airing
import me.him188.ani.app.ui.lang.touch_subscribe_section_finished
import me.him188.ani.app.ui.lang.touch_subscribe_unsubscribe_tv
import me.him188.ani.app.ui.lang.touch_subscribe_unsubscribe_tv_some
import me.him188.ani.app.ui.lang.tv_rail_back
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_title
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_title_many
import org.jetbrains.compose.resources.stringResource
import platform.UIKit.UIViewController

/**
 * iPhone、iPad 上的「全部订阅」(见 [TouchSubscriptionListNative] 的 expect): Swift 画的那一页 ([platformSubscriptionList] 建的, 连同导航栏与搜索)
 * 嵌在这里, 内容 (同 Compose 那一页: 分「连载中 / 已完结」、一行的第二行写下一集、没看的集数; 另带搜索认的名字) 整份推过去;
 * 返回、点了、左滑、多选后批量取消、下拉刷新报回来 ([NativeSubscriptionList])。
 * 每一行另在卡片菜单里登记一条 (不占位置, 编号推过去): 「⋯」与长按出的菜单、预览、拖出去、右滑的「播放」都同长按卡片。
 * 返回手势先退出多选。
 */
@Composable
internal actual fun TouchSubscriptionListNative(navigator: AniNavigator, modifier: Modifier): Boolean {
    val bridge = platformSubscriptionList ?: return false
    val state by TouchSubscriptions.state.collectAsState()
    val notificationsOff by TouchSubscriptions.notificationsOff.collectAsState()
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val nsfw = rememberNsfwPolicy()
    val downloadingOnTv = rememberSubscriptionsDownloadingOnTv().orEmpty()
    val foreground = LocalPageIsForeground.current
    val host = viewModel { NativeSubscriptionList() }
    SideEffect {
        host.navigator = navigator
        host.toaster = toaster
        host.context = context
    }

    val strings = PlatformSubscriptionListStrings(
        unsubscribe = stringResource(Lang.tv_subscribe_unsubscribe),
        play = stringResource(Lang.touch_phone_card_play),
        more = stringResource(Lang.touch_subscribe_feed_more),
        confirmOne = stringResource(Lang.tv_subscribe_unsubscribe_title, PLACEHOLDER),
        confirmMany = stringResource(Lang.tv_subscribe_unsubscribe_title_many, PLACEHOLDER),
        confirmBody = stringResource(Lang.touch_subscribe_list_unsubscribe_body),
        confirmOnTv = stringResource(Lang.touch_subscribe_unsubscribe_tv),
        confirmSomeOnTv = stringResource(Lang.touch_subscribe_unsubscribe_tv_some, PLACEHOLDER),
        cancel = stringResource(Lang.cache_subject_cancel),
        selected = stringResource(Lang.touch_subscribe_list_selected, PLACEHOLDER),
        back = stringResource(Lang.tv_rail_back),
        select = stringResource(Lang.cache_management_enter_selection_mode),
        exitSelection = stringResource(Lang.playback_history_exit_selection),
        selectAll = stringResource(Lang.playback_history_select_all),
    )
    val page = host.page(bridge, strings)
    val background = tvPosterWallBackground().toArgb()
    // 赶在画出第一帧之前 (同一个颜色再给不重画)
    SideEffect { page.setPageBackground(background) }

    // 每一行在卡片菜单里登记一条 (不按位置找, 框是空的): 那一行的菜单、预览、拖出去照它的编号取, 同长按卡片; 点预览进详情
    val current = state
    val lines = current?.lines.orEmpty()
    val keys = lines.associate { it.subjectId to "$MENU_KEY_PREFIX${it.subjectId}" }
    DisposableEffect(lines, foreground) {
        for (line in lines) {
            val key = keys.getValue(line.subjectId)
            TvWallCardSystemMenu.put(
                key,
                TvWallCardSystemMenu.Entry(
                    CardPreview(CardPreviewTarget.Subject(line.subjectId), line.title, "", line.cover, line.nsfw && nsfw.obscuresOwned(line.subjectId)),
                    cover = { Rect.Zero },
                    cornerPx = 0f,
                    foreground = foreground,
                    layer = null,
                    receivesTouch = { false },
                ) { host.onOpen(line.subjectId) },
            )
        }
        onDispose { keys.values.forEach { TvWallCardSystemMenu.remove(it) } }
    }

    // 内容 (整份) 推过去
    if (current != null) {
        val unwatched = current.subjects.associate { it.subjectId to it.unwatched }
        val (finished, airing) = current.lines.partition { it.finished }
        val rows = current.lines.associate { line ->
            val count = unwatched[line.subjectId] ?: 0
            line.subjectId to PlatformSubscriptionListRow(
                subjectId = line.subjectId,
                title = line.title,
                detail = subtitleOf(line),
                unwatched = if (count > 0) stringResource(Lang.touch_subscribe_feed_unwatched, count) else null,
                coverUrl = bangumiCoverThumbnailUrl(line.cover, ROW_COVER_WIDTH_PX) ?: line.cover,
                obscured = line.nsfw && nsfw.obscuresOwned(line.subjectId),
                menuKey = keys.getValue(line.subjectId),
                searchNames = (listOf(line.title) + current.infos[line.subjectId]?.subjectInfo?.allNames.orEmpty()).distinct(),
                downloadingOnTv = line.subjectId in downloadingOnTv,
            )
        }
        val content = PlatformSubscriptionListContent(
            title = stringResource(Lang.touch_subscribe_list_title),
            sections = listOf(
                PlatformSubscriptionListSection("airing", stringResource(Lang.touch_subscribe_section_airing), airing.mapNotNull { rows[it.subjectId] }),
                PlatformSubscriptionListSection("finished", stringResource(Lang.touch_subscribe_section_finished), finished.mapNotNull { rows[it.subjectId] }),
            ),
            footer = stringResource(Lang.touch_subscribe_hint),
            emptyTitle = stringResource(Lang.touch_subscribe_empty),
            notificationsOff = if (notificationsOff) {
                PlatformSubscriptionListNotice(
                    stringResource(Lang.touch_subscribe_notifications_off),
                    stringResource(Lang.touch_subscribe_notifications_off_body),
                    stringResource(Lang.touch_subscribe_open_settings),
                )
            } else {
                null
            },
        )
        LaunchedEffect(page, content) { page.setContent(content) }
    }
    val bottom = LocalTouchPhoneBarInset.current
    LaunchedEffect(page, bottom) { page.setBottomInset(bottom.value.toDouble()) }
    BackHandler(enabled = host.editing) { page.setEditing(false) }
    TouchPhoneStatusBarScrollToTop { page.scrollToTop() }

    UIKitViewController(
        factory = { page.controller as UIViewController },
        modifier = modifier.fillMaxSize(),
        // 列表自己认滚动与点按, 不等 Compose 先看
        properties = UIKitInteropProperties(interactionMode = UIKitInteropInteractionMode.NonCooperative),
    )
    return true
}

/**
 * 建出来的那一页与它报回来的操作。跟着页面导航里的这一条走 (进详情时这里离开组合, 返回后嵌回的还是同一页: 滚到的位置、搜索框里的字都在),
 * 退出这一条才丢。
 */
private class NativeSubscriptionList : ViewModel(), PlatformSubscriptionListListener {
    /** 此刻界面上的那几样, 每次重组更新 */
    lateinit var navigator: AniNavigator
    lateinit var toaster: Toaster
    lateinit var context: Context

    /** 在多选 */
    var editing by mutableStateOf(false)
        private set

    private var page: PlatformSubscriptionListPage? = null

    fun page(bridge: PlatformSubscriptionList, strings: PlatformSubscriptionListStrings): PlatformSubscriptionListPage =
        page ?: bridge.makePage(strings, this).also { page = it }

    override fun onCleared() {
        // 页面拿着这个监听, 两边互相拿着的 Kotlin 与 Swift 对象回收不掉
        page = null
    }

    override fun onBack() {
        navigator.popBackStack()
    }

    override fun onOpen(subjectId: Int) {
        navigator.navigateSubjectDetails(subjectId, placeholder = null)
    }

    override fun onUnsubscribe(subjectIds: List<Int>, confirmed: Boolean) {
        if (confirmed) TouchSubscriptions.unsubscribeAll(subjectIds, toaster)
        else subjectIds.forEach { TouchSubscriptions.setSubscribed(it, subscribe = false, toaster) }
    }

    override fun onRefresh(done: PlatformSubscriptionListDone) {
        TouchSubscriptions.refresh(toaster)
        // 刷完 (转圈的那个状态落回 false) 再告诉页面收起转圈
        TouchSubscriptions.refreshDone { done.onDone() }
    }

    override fun onOpenNotificationSettings() {
        openAppNotificationSettings(context)
    }

    override fun onEditingChanged(editing: Boolean) {
        this.editing = editing
    }
}

/** 一行左边的封面多宽 (48 点, 3 倍屏): 取图床的缩略图, 原图常有两三千像素宽 */
private const val ROW_COVER_WIDTH_PX = 144

/** 文案里番名 / 部数的位置, 页面那边换成真的 */
private const val PLACEHOLDER = "{}"

/** 每一行在卡片菜单里登记的编号前缀 */
private const val MENU_KEY_PREFIX = "subscription-list-"
