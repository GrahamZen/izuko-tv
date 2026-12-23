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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.platform.PhoneAccessoryMenuItem
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.exploration_schedule
import me.him188.ani.app.ui.lang.exploration_search
import me.him188.ani.app.ui.lang.main_screen_page_cache_management
import me.him188.ani.app.ui.lang.media_selector_sources
import me.him188.ani.app.ui.lang.notification_title
import me.him188.ani.app.ui.lang.person_details_person
import me.him188.ani.app.ui.lang.playback_history_title
import me.him188.ani.app.ui.lang.settings
import me.him188.ani.app.ui.lang.subject_details_characters
import me.him188.ani.app.ui.lang.subject_details_tab_details
import me.him188.ani.app.ui.lang.touch_phone_card_play
import me.him188.ani.app.ui.lang.touch_phone_web_console
import me.him188.ani.app.ui.lang.touch_subscribe_list_title
import me.him188.ani.app.ui.subject.details.layout.TvPhoneDetailsMoreRequest
import me.him188.ani.app.ui.lang.subject_details_tv_feedback
import me.him188.ani.app.ui.lang.comment_open_in_bangumi
import me.him188.ani.app.ui.lang.watch_together_title
import me.him188.ani.app.ui.lang.touch_phone_share
import org.jetbrains.compose.resources.stringResource

/*
 * iPhone 系统顶栏里几颗按钮长按出的菜单 (系统顶栏按钮长按是出菜单, 见 PhoneTopButton.menu), 由 TouchPhoneNativeTopBarHost 挂上、点了交回这里:
 * - 返回键: 往回的几页 (同系统返回键长按列出的历史), 选了退回那一页;
 * 另有详情页的「⋯」: 点了直接出 (不是长按), 分享、一起看、在 Bangumi 打开、反馈, 选了交给详情页去做 (见 TvPhoneDetailsMoreRequest)。
 */

/** 返回键长按的那一项; 后面是那一页在导航栈里的位置 */
private const val BACK_TO_PREFIX = "back-to:"

/** 返回键长按至多列几页 */
private const val BACK_MENU_MAX = 10

/** 详情页「⋯」菜单的那一项; 后面是 TvPhoneDetailsMoreRequest 的动作 */
private const val DETAILS_MORE_PREFIX = "details-more:"

/**
 * 返回键长按的菜单: 导航栈里往回的几页 (最近的在上, 至多 [BACK_MENU_MAX] 页), 写页名 (详情、播放页写番名; 搜索写搜索词);
 * 栈里只有这一页时没有菜单。叫不出名字的页 (授权、首次引导) 不列。
 */
@Composable
internal fun rememberTouchPhoneBackMenu(backStack: List<NavRoutes>?): List<PhoneAccessoryMenuItem> {
    val stack = backStack.orEmpty()
    // 菜单里列得出的那几页 (往回至多 BACK_MENU_MAX 页); 只查这几页的番名
    val shown = stack.lastIndex - 1 downTo maxOf(0, stack.lastIndex - BACK_MENU_MAX)
    val names = rememberSubjectNames(shown.mapNotNull { stack[it].backMenuNameLookupId() }.toSet())
    val labels = BackLabels(
        tab = TouchPhoneTabStacks.current.iconAndLabel().second,
        search = stringResource(Lang.exploration_search),
        details = stringResource(Lang.subject_details_tab_details),
        play = stringResource(Lang.touch_phone_card_play),
        downloads = stringResource(Lang.main_screen_page_cache_management),
        person = stringResource(Lang.person_details_person),
        character = stringResource(Lang.subject_details_characters),
        settings = stringResource(Lang.settings),
        schedule = stringResource(Lang.exploration_schedule),
        history = stringResource(Lang.playback_history_title),
        notices = stringResource(Lang.notification_title),
        webConsole = stringResource(Lang.touch_phone_web_console),
        subscriptions = stringResource(Lang.touch_subscribe_list_title),
        sources = stringResource(Lang.media_selector_sources),
    )
    return shown.mapNotNull { index ->
        val title = labels.titleOf(stack[index], names) ?: return@mapNotNull null
        PhoneAccessoryMenuItem(BACK_TO_PREFIX + index, title, null, "")
    }
}

/**
 * 详情页右上角「⋯」点了出的系统菜单 (同 Compose 画的那份, 见 TvPhoneDetailsMoreButton): 分享、一起看、在 Bangumi 打开、反馈。
 */
@Composable
internal fun rememberTouchPhoneDetailsMoreMenu(): List<PhoneAccessoryMenuItem> {
    val share = stringResource(Lang.touch_phone_share)
    val together = stringResource(Lang.watch_together_title)
    val external = stringResource(Lang.comment_open_in_bangumi)
    val feedback = stringResource(Lang.subject_details_tv_feedback)
    return remember(share, together, external, feedback) {
        listOf(
            PhoneAccessoryMenuItem(DETAILS_MORE_PREFIX + TvPhoneDetailsMoreRequest.SHARE, share, null, "square.and.arrow.up"),
            PhoneAccessoryMenuItem(DETAILS_MORE_PREFIX + TvPhoneDetailsMoreRequest.TOGETHER, together, null, "person.2"),
            PhoneAccessoryMenuItem(DETAILS_MORE_PREFIX + TvPhoneDetailsMoreRequest.OPEN_EXTERNAL, external, null, "arrow.up.right.square"),
            PhoneAccessoryMenuItem(DETAILS_MORE_PREFIX + TvPhoneDetailsMoreRequest.FEEDBACK, feedback, null, "exclamationmark.bubble"),
        )
    }
}

/** 顶栏菜单里选了 [key]: 是这里的那几种就做 (退回那一页 / 交给详情页) 并返回 true, 别的返回 false */
internal fun onTouchPhoneTopBarMenuItem(key: String, navigator: AniNavigator): Boolean {
    when {
        key.startsWith(BACK_TO_PREFIX) -> {
            val index = key.removePrefix(BACK_TO_PREFIX).toIntOrNull() ?: return true
            // 菜单出来之后栈变了 (别处跳了页) 时那一页可能不在了, 不动
            navigator.backStack.getOrNull(index)?.let { navigator.popBackStack(it, inclusive = false) }
        }

        key.startsWith(DETAILS_MORE_PREFIX) -> TvPhoneDetailsMoreRequest.action = key.removePrefix(DETAILS_MORE_PREFIX)

        else -> return false
    }
    return true
}

private class BackLabels(
    val tab: String,
    val search: String,
    val details: String,
    val play: String,
    val downloads: String,
    val person: String,
    val character: String,
    val settings: String,
    val schedule: String,
    val history: String,
    val notices: String,
    val webConsole: String,
    val subscriptions: String,
    val sources: String,
) {
    /** [route] 那一页在菜单里叫什么; [names] 本机记着的番名。叫不出名字的页 null */
    fun titleOf(route: NavRoutes, names: Map<Int, String>): String? = when (route) {
        is NavRoutes.Main -> tab
        is NavRoutes.SubjectSearch -> route.keyword?.takeIf { it.isNotBlank() } ?: search
        is NavRoutes.SubjectDetail -> route.backMenuTitle()
            ?: names[route.subjectId] ?: details
        is NavRoutes.EpisodeDetail -> names[route.subjectId]?.let { "$it · $play" } ?: play
        is NavRoutes.SubjectCaches -> names[route.subjectId]?.let { "$it · $downloads" } ?: downloads
        is NavRoutes.TvSubjectCaches -> names[route.subjectId]?.let { "$it · $downloads" } ?: downloads
        is NavRoutes.PersonDetail -> person
        is NavRoutes.CharacterDetail -> character
        is NavRoutes.Settings, NavRoutes.TorrentPeerSettings -> settings
        is NavRoutes.EditMediaSource -> sources
        is NavRoutes.Caches, is NavRoutes.CacheDetail -> downloads
        NavRoutes.Schedule -> schedule
        NavRoutes.PlaybackHistory -> history
        NavRoutes.Notices -> notices
        NavRoutes.TvWebConsole -> webConsole
        NavRoutes.SubscriptionList -> subscriptions
        // 订阅详情只有电视形态有, 手机上走不到
        is NavRoutes.SubscriptionDetail -> names[route.subjectId] ?: details
        is NavRoutes.OAuthAuthorize, NavRoutes.TvOnboarding -> null
    }
}

private fun NavRoutes.SubjectDetail.backMenuTitle(): String? =
    placeholder?.let { it.nameCN.ifBlank { it.name } }?.takeIf { it.isNotBlank() }

internal fun NavRoutes.backMenuNameLookupId(): Int? = when (this) {
    is NavRoutes.SubjectDetail -> subjectId.takeIf { backMenuTitle() == null }
    is NavRoutes.EpisodeDetail -> subjectId
    is NavRoutes.SubjectCaches -> subjectId
    is NavRoutes.TvSubjectCaches -> subjectId
    else -> null
}

/** [subjectIds] 的番名 (本机库里记着的中文名, 没有用原名); 库里没有的不在表里 */
@Composable
private fun rememberSubjectNames(subjectIds: Set<Int>): Map<Int, String> {
    val database = remember { GlobalKoin.get<AniDatabase>() }
    val names by produceState(emptyMap<Int, String>(), subjectIds) {
        value = withContext(Dispatchers.Default) {
            subjectIds.mapNotNull { id ->
                database.subjectCollection().getById(id)?.let { row -> row.nameCn.ifBlank { row.name }.takeIf { it.isNotBlank() }?.let { id to it } }
            }.toMap()
        }
    }
    return names
}
