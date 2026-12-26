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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.preference.BangumiMirrorHosts
import me.him188.ani.app.data.repository.episode.EpisodeSubjectRepository
import me.him188.ani.app.domain.foundation.BangumiEndpointProvider
import me.him188.ani.app.domain.foundation.LoadError
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_link_episode_not_found
import me.him188.ani.app.ui.lang.touch_link_opening_episode
import me.him188.ani.app.ui.lang.touch_link_unsupported
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.koin.mp.KoinPlatformTools
import kotlin.time.Duration.Companion.milliseconds

/** 从应用外面要打开的地方 (见 [TouchPhoneDeepLinks]). */
sealed interface TouchPhoneDeepLink {
    /** 桌面图标长按的「搜索」: 切到搜索标签 */
    data object Search : TouchPhoneDeepLink

    /** 桌面图标长按的「继续观看」: 打开常驻条第一页的播放目标 */
    data object ContinueWatching : TouchPhoneDeepLink

    /** Bangumi 条目链接 (别的 App 拖进来、分享过来): 打开这部的详情页 */
    data class Subject(val subjectId: Int) : TouchPhoneDeepLink

    /** 角色、人物链接: 打开介绍页 */
    data class Character(val characterId: Int) : TouchPhoneDeepLink
    data class Person(val personId: Int) : TouchPhoneDeepLink

    /** 单集链接: 打开播放页的这一集. 链接里没有条目编号, 跳之前查一次 (见 [openLinkedEpisode]) */
    data class Episode(val episodeId: Int) : TouchPhoneDeepLink

    /** 拖进来的东西里没有认得的链接: 提示一句 */
    data object Unsupported : TouchPhoneDeepLink
}

/**
 * 从应用外面打开应用里的某个地方 (iPhone 桌面图标长按的快捷操作、Bangumi 链接, 见 application iosMain 的 openIosUrl 与 openIosDrop;
 * 复制的链接见 [TouchCopiedLinkHost], 搜索框里的见 [openPastedLink]): 认出来的记在 [pending], 根上的 [TouchPhoneDeepLinkHost]
 * (拿得到导航器) 等主页起好了再跳过去。冷启动时链接比界面先到, 记着等界面; 后来的顶替先到还没跳的。
 *
 * 认得的链接 ([parse]): `ani://shortcut/search`、`ani://shortcut/continue` (快捷操作), 与 [findBangumiLink] 认得的。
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

    /** 打开 [text] 里第一个认得的 Bangumi 链接, 一个都没有时返回 false */
    fun openIn(text: String): Boolean {
        val link = findBangumiLink(text) ?: return false
        logger.info { "Opening a link found in text: $link" }
        pending.value = link
        return true
    }

    /** 从别的 App 拖进来、分享来的链接或一段文字: 同 [openIn], 没有认得的时提示一句 */
    fun openReceived(text: String) {
        if (!openIn(text)) pending.value = TouchPhoneDeepLink.Unsupported
    }

    fun parse(url: String): TouchPhoneDeepLink? {
        val text = url.trim()
        when (text.lowercase()) {
            "$SCHEME://shortcut/search" -> return TouchPhoneDeepLink.Search
            "$SCHEME://shortcut/continue" -> return TouchPhoneDeepLink.ContinueWatching
        }
        return findBangumiLink(text, wholeText = true)
    }

    /** 应用自己的链接前缀 (同扫码登录那几个) */
    const val SCHEME = "ani"
}

/**
 * [text] 里第一个认得的 Bangumi 链接: `https://bgm.tv/subject/<编号>` 与同样写法的 `character`、`person`、`ep`, 以及 `ani://subject/<编号>` 这种。
 * 域名认 bgm.tv、bangumi.tv、chii.in 与应用知道的镜像 ([canonicalUrl] 把镜像换回原站: 内置的、更新来的清单与用户自己填的), 前面带不带 www. 都行。
 * 别的网站不认: 豆瓣的条目链接也是 `/subject/<编号>`。
 *
 * @param wholeText 链接要从头开始 (整段就是一个链接), 否则在一段文字里找
 */
internal fun findBangumiLink(
    text: String,
    wholeText: Boolean = false,
    canonicalUrl: (String) -> String = {
        KoinPlatformTools.defaultContext().getOrNull()?.getOrNull<BangumiEndpointProvider>()?.canonicalUrl(it) ?: it
    },
): TouchPhoneDeepLink? {
    fun isBangumi(host: String): Boolean {
        val site = host.lowercase().removePrefix("www.")
        return site in BANGUMI_HOSTS || canonicalUrl("https://$site/").removeSuffix("/") == "https://${BangumiMirrorHosts.ORIGIN_ROOT}"
    }

    val matches = if (wholeText) sequenceOf(LINK.matchAt(text, 0)).filterNotNull() else LINK.findAll(text)
    for (match in matches) {
        val (host, kind, number) = match.destructured
        val id = number.toIntOrNull()?.takeIf { it > 0 } ?: continue
        if (host.isNotEmpty() && !isBangumi(host)) continue
        return when (kind.lowercase()) {
            "subject" -> TouchPhoneDeepLink.Subject(id)
            "character" -> TouchPhoneDeepLink.Character(id)
            "person" -> TouchPhoneDeepLink.Person(id)
            else -> TouchPhoneDeepLink.Episode(id)
        }
    }
    return null
}

private val BANGUMI_HOSTS = setOf(BangumiMirrorHosts.ORIGIN_ROOT, "bangumi.tv", "chii.in")

/** 编号后面可以跟路径、参数、标点或汉字 (在一段文字里), 不能紧跟字母. 第一组是网站的域名, `ani://` 开头时是空的 */
private val LINK = Regex(
    """(?i)(?:https?://([a-z0-9.-]+)|${TouchPhoneDeepLinks.SCHEME}:/)/(subject|character|person|ep)/(\d+)(?![0-9a-z_])""",
)

/**
 * 触屏的搜索框里 [before] 改成了 [after]: 是一次粘贴 (一下多出不止一个字) 而且带来了 Bangumi 链接时打开它并返回 true, 这次改动作废, 搜索词留着原来的.
 * 一个字一个字打出来的链接在提交搜索时才打开 (见 TvSearchPage).
 */
internal fun openPastedLink(before: String, after: String): Boolean =
    after.length > before.length + 1 && findBangumiLink(before) == null && TouchPhoneDeepLinks.openIn(after)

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
 * 打开单集链接: 先查这一集属于哪个条目 ([findSubject], 没有这一集时返回 null), 再开播放页. 查得慢时用 [showOpening] 说一声,
 * 免得松手后像没反应; 没有这一集用 [showNotFound], 查不成 (断网等) 用 [showError].
 */
internal suspend fun openLinkedEpisode(
    episodeId: Int,
    navigator: AniNavigator,
    findSubject: suspend (episodeId: Int) -> Int?,
    showOpening: suspend () -> Unit,
    showNotFound: suspend () -> Unit,
    showError: (Exception) -> Unit,
) {
    val subjectId = try {
        coroutineScope {
            val slow = launch {
                delay(EPISODE_LOOKUP_SLOW)
                showOpening()
            }
            findSubject(episodeId).also { slow.cancel() }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        return showError(e)
    }
    if (subjectId == null) showNotFound() else navigator.navigateEpisodeDetails(subjectId, episodeId)
}

/** 查单集属于哪个条目超过这么久就提示正在打开. */
internal val EPISODE_LOOKUP_SLOW = 800.milliseconds

/**
 * 跳到外面要打开的地方 (见 [TouchPhoneDeepLinks]); 挂在手机与平板外壳的根上。导航栈建好、里面有主页 (不在首次引导、选人页上) 才跳,
 * 没有就等着 (冷启动时链接比导航栈先到)。「继续观看」没有可播放目标时停在首页。
 */
@Composable
fun TouchPhoneDeepLinkHost(navigator: AniNavigator) {
    val phone = isTouchPhone()
    val toaster = LocalToaster.current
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
                is TouchPhoneDeepLink.Character -> navigator.navigateCharacterDetails(link.characterId)
                is TouchPhoneDeepLink.Person -> navigator.navigatePersonDetails(link.personId)
                is TouchPhoneDeepLink.Episode -> openLinkedEpisode(
                    link.episodeId,
                    navigator,
                    findSubject = GlobalKoin.get<EpisodeSubjectRepository>()::getSubjectId,
                    showOpening = { toaster.toast(getStringOffMain(Lang.touch_link_opening_episode)) },
                    showNotFound = { toaster.toast(getStringOffMain(Lang.touch_link_episode_not_found)) },
                    showError = { toaster.showLoadError(LoadError.fromException(it)) },
                )

                TouchPhoneDeepLink.Unsupported -> toaster.toast(getStringOffMain(Lang.touch_link_unsupported))
            }
        }
    }
}
