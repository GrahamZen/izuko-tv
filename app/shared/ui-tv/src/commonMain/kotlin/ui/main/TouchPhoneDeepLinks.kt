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
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/** 从应用外面要打开的地方 (见 [TouchPhoneDeepLinks]). */
sealed interface TouchPhoneDeepLink {
    /** 桌面图标长按的「搜索」: 切到搜索标签 */
    data object Search : TouchPhoneDeepLink

    /** 桌面图标长按的「继续观看」: 打开常驻条第一页的播放目标 */
    data object ContinueWatching : TouchPhoneDeepLink

    /** Bangumi 条目链接 (别的 App 分享过来、浏览器里点开): 打开这部的详情页 */
    data class Subject(val subjectId: Int) : TouchPhoneDeepLink
}

/**
 * 从应用外面打开应用里的某个地方 (iPhone 桌面图标长按的快捷操作、Bangumi 条目链接, 见 application iosMain 的 openIosUrl):
 * 系统把链接交给应用, [open] 认出来记下, 根上的 [TouchPhoneDeepLinkHost] (拿得到导航器) 等主页起好了再跳过去。
 * 冷启动时链接比界面先到, 记着等界面; 后来的顶替先到还没跳的。
 *
 * 认得的链接 ([parse]): `ani://shortcut/search`、`ani://shortcut/continue` (快捷操作);
 * `https://bgm.tv/subject/<编号>` (也认 bangumi.tv、chii.in, 前面带 www. 的, 以及 `ani://subject/<编号>`)。
 */
object TouchPhoneDeepLinks {
    private val logger = logger<TouchPhoneDeepLinks>()
    internal val pending = MutableStateFlow<TouchPhoneDeepLink?>(null)

    /** 认得 [url] 就记下等着跳并返回 true; 认不出返回 false (交给别处处理) */
    fun open(url: String): Boolean {
        val link = parse(url) ?: return false
        logger.info { "Opening from outside the app: $link" }
        pending.value = link
        return true
    }

    fun parse(url: String): TouchPhoneDeepLink? {
        val text = url.trim()
        when (text.lowercase()) {
            "$SCHEME://shortcut/search" -> return TouchPhoneDeepLink.Search
            "$SCHEME://shortcut/continue" -> return TouchPhoneDeepLink.ContinueWatching
        }
        val match = SUBJECT_LINK.matchEntire(text) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it > 0 }?.let { TouchPhoneDeepLink.Subject(it) }
    }

    /** 应用自己的链接前缀 (同扫码登录那几个) */
    const val SCHEME = "ani"

    private val SUBJECT_LINK = Regex(
        """(?i)(?:https?://(?:www\.)?(?:bgm\.tv|bangumi\.tv|chii\.in)|$SCHEME:/)/subject/(\d+)(?:[/?#].*)?""",
    )
}

/** 等待冷启动的播放目标期间保留链接。收集任务取消时可重新处理，重复到达的同一请求只消费一次。 */
internal suspend fun claimTouchLink(
    pending: MutableStateFlow<TouchPhoneDeepLink?>,
    link: TouchPhoneDeepLink,
    choices: Flow<TouchPlaybackChoice>,
): TouchPlaybackChoice? {
    val choice = if (link == TouchPhoneDeepLink.ContinueWatching) choices.first() else TouchPlaybackChoice(null, false)
    currentCoroutineContext().ensureActive()
    return choice.takeIf { pending.compareAndSet(link, null) }
}

/**
 * 等到能从应用外面跳页 (外面的链接、点开的系统通知): 冷启动时它们比导航栈先到, 先等栈建好 (还没建好时读 [AniNavigator.backStack] 会抛错),
 * 再等栈里有主页 (不在首次引导、选人页上). [phone]: 手机上再等主页按启动设置选好标签, 不然刚跳过去又被换回启动的那一页.
 */
internal suspend fun AniNavigator.awaitTouchMain(phone: Boolean) {
    val stack = awaitBackStack()
    snapshotFlow { stack.any { it is NavRoutes.Main } }.first { it }
    if (phone) snapshotFlow { TouchPhoneTabStacks.initialTabApplied }.first { it }
}

/**
 * 跳到外面要打开的地方 (见 [TouchPhoneDeepLinks]); 挂在手机与平板外壳的根上。导航栈建好、里面有主页 (不在首次引导、选人页上) 才跳,
 * 没有就等着 (冷启动时链接比导航栈先到)。「继续观看」没有可播放目标时停在首页。
 */
@Composable
fun TouchPhoneDeepLinkHost(navigator: AniNavigator) {
    val phone = isTouchPhone()
    LaunchedEffect(navigator, phone) {
        TouchPhoneDeepLinks.pending.filterNotNull().collectLatest { link ->
            navigator.awaitTouchMain(phone)
            val choice = claimTouchLink(TouchPhoneDeepLinks.pending, link, TvUpNextStore.touchPlaybackChoices) ?: return@collectLatest
            when (link) {
                // 手机切到「搜索」标签的最上面一页 (不回到上次在搜索里看的那几页); 平板 (iPad) 没有那排标签, 同侧边栏的「搜索」推进搜索页, 不动下面开着的页面
                TouchPhoneDeepLink.Search -> if (phone) TouchPhoneTabStacks.selectRoot(TouchPhoneTab.Search, navigator) else navigator.navigateSubjectSearch()
                TouchPhoneDeepLink.ContinueWatching -> {
                    val last = choice.target
                    if (last != null) {
                        navigator.navigateEpisodeDetails(last.subjectId, last.episodeId, force = choice.hasSession)
                    } else if (phone) {
                        TouchPhoneTabStacks.selectRoot(TouchPhoneTab.Home, navigator)
                    } else {
                        navigator.popBackOrNavigateToMain(MainScreenPage.Exploration)
                    }
                }

                is TouchPhoneDeepLink.Subject -> navigator.navigateSubjectDetails(link.subjectId, placeholder = null)
            }
        }
    }
}
