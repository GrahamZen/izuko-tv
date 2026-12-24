/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.main_screen_page_cache_management
import me.him188.ani.app.ui.lang.main_screen_page_collection
import me.him188.ani.app.ui.lang.main_screen_page_exploration
import me.him188.ani.app.ui.lang.main_screen_page_subscriptions
import org.jetbrains.compose.resources.stringResource

@Serializable
sealed class NavRoutes : NavKey {
    @Serializable
    data class Main(
        val initialPage: MainScreenPage,
        val requestSearchFocus: Boolean = false,
    ) : NavRoutes()

    /**
     * 第三方账号登录 / 绑定页.
     *
     * @param provider 平台 ID, 见 `OAuthPlatform.id`
     */
    @Serializable
    data class OAuthAuthorize(val provider: String) : NavRoutes()

    @Serializable
    data class Settings(
        /**
         * 如果指定了 [tab]，则直接跳转到指定的设置页. 在按返回时将回到上一页, 而不是设置页的导航 (list).
         *
         * 如果为 `null`, 则正常打开设置页的导航.
         */
        val tab: SettingsTab? = null,
    ) : NavRoutes()

    @Serializable
    data class SubjectSearch(
        val keyword: String? = null,
        val tags: List<String>? = null,
        /**
         * 这一次打开的编号, [AniNavigator.navigateSubjectSearch] 每次换一个. Navigation 3 按路由给每页存 rememberSaveable 状态与
         * ViewModel, 栈里两条相等的路由共用一份: 同一个标签点第二次时, 新开的那页拿到的是第一次那页此刻的状态 —— 包括用户在那页里
         * 换过的搜索词, 看起来就是点了标签却回到了别的搜索结果.
         */
        val instance: Long = 0,
    ) : NavRoutes()

    @Serializable
    data class SubjectDetail(
        val subjectId: Int,
        val placeholder: SubjectDetailPlaceholder? = null,
    ) : NavRoutes()

    @Serializable
    data class PersonDetail(
        val personId: Int,
        val role: PersonDetailRole = PersonDetailRole.Staff,
    ) : NavRoutes()

    @Serializable
    data class CharacterDetail(
        val characterId: Int,
    ) : NavRoutes()

    @Serializable
    data class SubjectCaches(
        val subjectId: Int,
    ) : NavRoutes()

    @Serializable
    data class EpisodeDetail(
        val subjectId: Int,
        val episodeId: Int,
    ) : NavRoutes()

    @Serializable
    data class EditMediaSource(
        val factoryId: String,
        val mediaSourceInstanceId: String,
    ) : NavRoutes()

    @Serializable
    data object TorrentPeerSettings : NavRoutes()

    @Serializable
    data object Caches : NavRoutes()

    @Serializable
    data class CacheDetail(
        val cacheId: String,
    ) : NavRoutes()

    @Serializable
    data object Schedule : NavRoutes()

    @Serializable
    data object PlaybackHistory : NavRoutes()

    /**
     * TV: 首次启动引导 (检测连 Bangumi 的网络、选连接方式、登录). 引导还没做过时作为起始页,
     * 做完换成 [Main]. 页面实现在 ui-tv, 经 `LocalTvOnboardingVariant` 注入.
     */
    @Serializable
    data object TvOnboarding : NavRoutes()

    /** TV: 一部作品的订阅详情 (详情页收藏钮菜单里的「订阅详情」). 页面实现在 ui-tv, 经 `LocalSubscriptionDetailPage` 注入. */
    @Serializable
    data class SubscriptionDetail(val subjectId: Int) : NavRoutes()

    /** 手机与平板投屏时一部作品在电视上的下载 (同 [SubjectCaches], 数据是电视的). 页面实现在 ui-tv, 经 `LocalTouchTvDownloadsPage` 注入. */
    @Serializable
    data class TvSubjectCaches(val subjectId: Int) : NavRoutes()

    /** 手机与 iPad: 订着的全部作品 (订阅页的「全部订阅」). 页面实现在 ui-tv, 经 `LocalTouchSubscriptionListPage` 注入. */
    @Serializable
    data object SubscriptionList : NavRoutes()

    /**
     * 手机: 通知中心 (电视与平板上是弹窗). 页面实现在 ui-tv, 经 `LocalTouchPhoneNoticesPage` 注入; 开关跟着通知的打开状态 (见 TouchPhoneNoticeRoute).
     */
    @Serializable
    data object Notices : NavRoutes()

    /**
     * 手机: 当前连着的那台电视的 Web 控制台, 在应用里打开 (网页由电视提供, 地址与 token 取自手机记着的那台). 页面实现在 ui-tv,
     * 经 `LocalTouchPhoneWebConsolePage` 注入.
     * @param page 打开时停在哪一页 (网页自己认的地址, 如 `settings/maintain`); null = 首页
     */
    @Serializable
    data class TvWebConsole(val page: String? = null) : NavRoutes()
}

/** Explicit entry identity; a person's asynchronously loaded careers never change their route. */
@Serializable
enum class PersonDetailRole { VoiceActor, Staff }

@Serializable
data class SubjectDetailPlaceholder(
    val id: Int,
    val name: String = "",
    val nameCN: String = "",
    val coverUrl: String = "",
)

@Serializable
enum class MainScreenPage {
    Exploration,
    Collection,
    CacheManagement,

    /** 订阅: 只有电视形态有 (侧边栏自己把它排在追番后面, 页面见 SubscriptionsPageSlot), 别的形态不列出来. */
    Subscriptions,
    ;

    companion object {
        @Stable
        val visibleEntries get() = entries.filter { it != Subscriptions }
    }
}

@Immutable
@Serializable
enum class SettingsTab {
    PROFILE,

    APPEARANCE,
    THEME,
    UPDATE,

    PLAYER,
    MEDIA_SOURCE,
    MEDIA_SELECTOR,
    SUBSCRIPTION, // 订阅下载: 只在设置清单 (ui-settings-catalog) 里有, 原来的设置页没有这一类

    PROXY,
    BT,

    //    CACHE, // 自动缓存, 4.10 删除
    STORAGE,

    SETTINGS_BACKUP,

    ABOUT,
    LOG,
    DEBUG,
    ;

    companion object {
        /**
         * 在 PC 上右侧默认显示的 tab.
         */
        val Default = APPEARANCE
    }
}

@Stable
fun MainScreenPage.getIcon() = when (this) {
    MainScreenPage.Exploration -> Icons.Rounded.TravelExplore
    MainScreenPage.Collection -> Icons.Rounded.Star
    MainScreenPage.CacheManagement -> Icons.Rounded.DownloadDone
    MainScreenPage.Subscriptions -> Icons.Rounded.Subscriptions // 铃铛只给侧边栏的「通知」
}

@Stable
@Composable
fun MainScreenPage.getText(): String = when (this) {
    MainScreenPage.Exploration -> stringResource(Lang.main_screen_page_exploration)
    MainScreenPage.Collection -> stringResource(Lang.main_screen_page_collection)
    MainScreenPage.CacheManagement -> stringResource(Lang.main_screen_page_cache_management)
    MainScreenPage.Subscriptions -> stringResource(Lang.main_screen_page_subscriptions)
}
