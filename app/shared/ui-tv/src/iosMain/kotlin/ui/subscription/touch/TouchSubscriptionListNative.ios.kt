/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitViewController
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.platform.PlatformSubscriptionListContent
import me.him188.ani.app.platform.PlatformSubscriptionListDone
import me.him188.ani.app.platform.PlatformSubscriptionListListener
import me.him188.ani.app.platform.PlatformSubscriptionListNotice
import me.him188.ani.app.platform.PlatformSubscriptionListPage
import me.him188.ani.app.platform.PlatformSubscriptionListRow
import me.him188.ani.app.platform.PlatformSubscriptionListSection
import me.him188.ani.app.platform.PlatformSubscriptionListStrings
import me.him188.ani.app.platform.platformSubscriptionList
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarInset
import me.him188.ani.app.ui.foundation.tv.TouchTopBarAction
import me.him188.ani.app.ui.foundation.tv.TouchTopBarActions
import me.him188.ani.app.ui.foundation.tv.TouchTopBarLeading
import me.him188.ani.app.ui.foundation.tv.wall.CardPreview
import me.him188.ani.app.ui.foundation.tv.wall.CardPreviewTarget
import me.him188.ani.app.ui.foundation.tv.wall.TvWallCardSystemMenu
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.platformBackIcon
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.cache_management_enter_selection_mode
import me.him188.ani.app.ui.lang.cache_subject_cancel
import me.him188.ani.app.ui.lang.playback_history_exit_selection
import me.him188.ani.app.ui.lang.playback_history_select_all
import me.him188.ani.app.ui.lang.touch_subscribe_empty
import me.him188.ani.app.ui.lang.touch_subscribe_feed_more
import me.him188.ani.app.ui.lang.touch_subscribe_feed_unwatched
import me.him188.ani.app.ui.lang.touch_subscribe_hint
import me.him188.ani.app.ui.lang.touch_subscribe_list_count
import me.him188.ani.app.ui.lang.touch_subscribe_list_selected
import me.him188.ani.app.ui.lang.touch_subscribe_list_title
import me.him188.ani.app.ui.lang.touch_subscribe_list_unsubscribe_body
import me.him188.ani.app.ui.lang.touch_subscribe_notifications_off
import me.him188.ani.app.ui.lang.touch_subscribe_notifications_off_body
import me.him188.ani.app.ui.lang.touch_subscribe_open_settings
import me.him188.ani.app.ui.lang.touch_subscribe_section_airing
import me.him188.ani.app.ui.lang.touch_subscribe_section_finished
import me.him188.ani.app.ui.lang.tv_rail_back
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_title
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_title_many
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TouchPhoneHeaderRow
import me.him188.ani.app.ui.main.touchPhoneTopInsets
import org.jetbrains.compose.resources.stringResource
import platform.UIKit.UIViewController

/**
 * iPhone、iPad 上的「全部订阅」(见 [TouchSubscriptionListNative] 的 expect): Swift 画的那一页 ([platformSubscriptionList] 建的) 嵌在这里,
 * 内容 (同 Compose 那一页: 分「连载中 / 已完结」、一行的第二行写下一集、没看的集数) 整份推过去; 点了、左滑、多选后批量取消、下拉刷新报回来。
 * 每一行另在卡片菜单里登记一条 (不占位置, 编号推过去): 「⋯」与长按出的菜单、预览、拖出去都同长按卡片。
 * 顶上一行 (返回 / 选择; 多选时退出 / 全选 / 取消订阅) 照 iOS 画 (iPhone iOS 26 起交给系统), 中间的字由那一页自己写。返回键先退出多选。
 */
@Composable
internal actual fun TouchSubscriptionListNative(navigator: AniNavigator, modifier: Modifier): Boolean {
    val bridge = platformSubscriptionList ?: return false
    val state by TouchSubscriptions.state.collectAsState()
    val notificationsOff by TouchSubscriptions.notificationsOff.collectAsState()
    val toaster = LocalToaster.current
    val context = LocalContext.current
    val nsfw = rememberNsfwPolicy()
    val foreground = LocalPageIsForeground.current
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    val currentNavigator by rememberUpdatedState(navigator)
    val currentToaster by rememberUpdatedState(toaster)
    val currentContext by rememberUpdatedState(context)

    val strings = PlatformSubscriptionListStrings(
        unsubscribe = stringResource(Lang.tv_subscribe_unsubscribe),
        more = stringResource(Lang.touch_subscribe_feed_more),
        confirmOne = stringResource(Lang.tv_subscribe_unsubscribe_title, PLACEHOLDER),
        confirmMany = stringResource(Lang.tv_subscribe_unsubscribe_title_many, PLACEHOLDER),
        confirmBody = stringResource(Lang.touch_subscribe_list_unsubscribe_body),
        cancel = stringResource(Lang.cache_subject_cancel),
        selected = stringResource(Lang.touch_subscribe_list_selected, PLACEHOLDER),
    )
    val page = remember(bridge) {
        bridge.makePage(
            strings,
            object : PlatformSubscriptionListListener {
                override fun onOpen(subjectId: Int) {
                    currentNavigator.navigateSubjectDetails(subjectId, placeholder = null)
                }

                override fun onUnsubscribe(subjectIds: List<Int>) {
                    if (subjectIds.size == 1) TouchSubscriptions.setSubscribed(subjectIds.single(), subscribe = false, currentToaster)
                    else TouchSubscriptions.unsubscribeAll(subjectIds, currentToaster)
                }

                override fun onRefresh(done: PlatformSubscriptionListDone) {
                    TouchSubscriptions.refresh(currentToaster)
                    // 刷完 (转圈的那个状态落回 false) 再告诉页面收起转圈
                    TouchSubscriptions.refreshDone { done.onDone() }
                }

                override fun onOpenNotificationSettings() {
                    openAppNotificationSettings(currentContext)
                }

                override fun onSelectionChanged(editing: Boolean, selected: Int, total: Int) {
                    updateSelection(editing, selected, total)
                }

                private fun updateSelection(nowEditing: Boolean, nowSelected: Int, nowTotal: Int) {
                    editing = nowEditing
                    selected = nowSelected
                    total = nowTotal
                }
            },
        )
    }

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
                ) { currentNavigator.navigateSubjectDetails(line.subjectId, placeholder = null) },
            )
        }
        onDispose { keys.values.forEach { TvWallCardSystemMenu.remove(it) } }
    }

    // 内容 (整份) 推过去
    if (current != null) {
        val unwatched = current.subjects.associate { it.subjectId to it.unwatched }
        val (finished, airing) = current.lines.partition { it.finished }
        val unwatchedTotal = current.feed.size
        val summaryParts = buildList {
            add(stringResource(Lang.touch_subscribe_list_count, current.subscribed.size))
            if (unwatchedTotal > 0) add(stringResource(Lang.touch_subscribe_feed_unwatched, unwatchedTotal))
        }
        val rows = current.lines.associate { line ->
            val count = unwatched[line.subjectId] ?: 0
            line.subjectId to PlatformSubscriptionListRow(
                subjectId = line.subjectId,
                title = line.title,
                detail = subtitleOf(line),
                unwatched = if (count > 0) stringResource(Lang.touch_subscribe_feed_unwatched, count) else null,
                coverUrl = line.cover,
                obscured = line.nsfw && nsfw.obscuresOwned(line.subjectId),
                menuKey = keys.getValue(line.subjectId),
            )
        }
        val content = PlatformSubscriptionListContent(
            title = stringResource(Lang.touch_subscribe_list_title),
            summary = summaryParts.joinToString(" · "),
            covers = current.lines.filter { !(it.nsfw && nsfw.obscuresOwned(it.subjectId)) && it.cover.isNotEmpty() }.map { it.cover },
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
    BackHandler(enabled = editing) { page.setEditing(false) }

    Box(modifier.fillMaxSize()) {
        UIKitViewController(
            factory = { page.controller as UIViewController },
            modifier = Modifier.fillMaxSize(),
            // 列表自己认滚动与点按, 不等 Compose 先看
            properties = UIKitInteropProperties(interactionMode = UIKitInteropInteractionMode.NonCooperative),
        )
        TopBar(page, editing, selected, total, onBack = { navigator.popBackStack() })
    }
    return true
}

/** 顶上一行: 平常左边返回、右边「选择」(一部都没订时灰着); 多选时左边退出、右边全选 (全选上了换全不选) 与取消订阅 (一部没选时灰着) */
@Composable
private fun TopBar(page: PlatformSubscriptionListPage, editing: Boolean, selected: Int, total: Int, onBack: () -> Unit) {
    val leading = if (editing) {
        TouchTopBarAction("exit-selection", Icons.Rounded.Close, stringResource(Lang.playback_history_exit_selection)) { page.setEditing(false) }
    } else {
        TouchTopBarAction("back", platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack), stringResource(Lang.tv_rail_back), onClick = onBack)
    }
    val actions = if (editing) {
        listOf(
            TouchTopBarAction(
                "select-all", if (total > 0 && selected == total) Icons.Default.Deselect else Icons.Default.SelectAll,
                stringResource(Lang.playback_history_select_all),
            ) { page.toggleSelectAll() },
            TouchTopBarAction("unsubscribe", Icons.Rounded.NotificationsOff, stringResource(Lang.tv_subscribe_unsubscribe), enabled = selected > 0) {
                page.unsubscribeSelected()
            },
        )
    } else {
        listOf(
            TouchTopBarAction("select", Icons.Default.Checklist, stringResource(Lang.cache_management_enter_selection_mode), enabled = total > 0) {
                page.setEditing(true)
            },
        )
    }
    TouchPhoneHeaderRow(Modifier.windowInsetsPadding(touchPhoneTopInsets)) {
        Box(Modifier.widthIn(min = TOUCH_PHONE_HEADER_ITEM)) {
            TouchTopBarLeading(leading) { GlassButton(leading) }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.widthIn(min = TOUCH_PHONE_HEADER_ITEM), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TouchTopBarActions(actions) { actions.forEach { GlassButton(it) } }
        }
    }
}

/** 文案里番名 / 部数的位置, 页面那边换成真的 */
private const val PLACEHOLDER = "{}"

/** 每一行在卡片菜单里登记的编号前缀 */
private const val MENU_KEY_PREFIX = "subscription-list-"
