/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.preference.recognizesCopiedLinks
import me.him188.ani.app.data.repository.episode.EpisodeSubjectRepository
import me.him188.ani.app.data.repository.person.PersonDetailsRepository
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.platform.CopiedLinkSource
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.platform.files
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.toastWithAction
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_clipboard_copied_episode
import me.him188.ani.app.ui.lang.touch_clipboard_copied_link
import me.him188.ani.app.ui.lang.touch_clipboard_copied_named
import me.him188.ani.app.ui.lang.touch_clipboard_copied_person
import me.him188.ani.app.ui.lang.touch_clipboard_open_episode
import me.him188.ani.app.ui.lang.touch_clipboard_open_link
import me.him188.ani.app.ui.lang.touch_clipboard_open_named
import me.him188.ani.app.ui.lang.touch_clipboard_open_person
import me.him188.ani.app.ui.lang.tv_source_detail_open
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.readText
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.writeText
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** 触屏外壳的根上: 从应用外面来的链接 (快捷操作、拖进来的、搜索框里的), 与别的应用里复制的. */
@Composable
fun TouchExternalLinksHost(navigator: AniNavigator) {
    TouchPhoneDeepLinkHost(navigator)
    TouchCopiedLinkHost()
}

/**
 * 回到应用时剪贴板里有别的应用新复制的 Bangumi 链接 (见 [findBangumiLink]): 弹一条点得到的提示「打开《作品名》」, 点了才跳, 不点几秒后收起.
 * 同一次复制只提示一次 (记在数据目录, 重开应用也算); 应用自己复制的 (分享面板的「复制链接」) 不提示.
 * 由设置「识别复制的 Bangumi 链接」管 (安卓默认开, iOS 默认关, 见 ThemeSettings.recognizeCopiedLinks).
 */
@Composable
private fun TouchCopiedLinkHost() {
    val source = rememberCopiedLinkSource() ?: return
    val toaster = LocalToaster.current
    val dataDir = LocalContext.current.files.dataDir
    val focused by rememberUpdatedState(LocalWindowInfo.current.isWindowFocused)
    LaunchedEffect(source, toaster, dataDir) {
        val enabled = GlobalKoin.get<SettingsRepository>().themeSettings.flow.map { it.recognizesCopiedLinks }.distinctUntilChanged()
        val seen = CopiedLinkSeen(dataDir.resolve(CopiedLinkSeen.FILE_NAME))
        // 用 collect 不用 collectLatest: iOS 问允不允许粘贴时窗口失去焦点, 正在读的不能因此作废
        copiedLinkChecks(snapshotFlow { focused }, enabled).collect {
            delay(RETURN_SETTLE)
            val link = source.newCopiedLink(seen) ?: return@collect
            val text = copiedLinkText(link)
            toaster.toastWithAction(text.open, getStringOffMain(Lang.tv_source_detail_open), message = text.copied) {
                TouchPhoneDeepLinks.pending.value = link
            }
        }
    }
}

/** 这个平台的剪贴板; 不支持时 null. */
@Composable
internal expect fun rememberCopiedLinkSource(): CopiedLinkSource?

/** 该看一次剪贴板的时候: 窗口有了焦点 (回到应用) 而且设置开着; 在应用里刚打开这个设置时也看一次. */
internal fun copiedLinkChecks(focused: Flow<Boolean>, enabled: Flow<Boolean>): Flow<Unit> =
    combine(focused, enabled) { f, e -> f && e }.distinctUntilChanged().filter { it }.map { }

/** 剪贴板里新复制的那个链接; 看过的、没有认得的链接时 null. 读之前先记成看过: 用户不允许粘贴的也不再问. */
internal suspend fun CopiedLinkSource.newCopiedLink(seen: CopiedLinkSeen, find: (String) -> TouchPhoneDeepLink? = ::findBangumiLink): TouchPhoneDeepLink? {
    val stamp = stamp() ?: return null
    if (!seen.markSeen(stamp)) return null
    val text = suspendCancellableCoroutine<String?> { continuation -> readIfLink { if (continuation.isActive) continuation.resume(it) } } ?: return null
    return find(text).also { logger.info { "Copied text may contain a link, recognized: $it" } }
}

/** 看过的最后一次复制, 存在 [file]. */
internal class CopiedLinkSeen(private val file: SystemPath) {
    /** 记下 [stamp]; 已经是它时返回 false. */
    suspend fun markSeen(stamp: String): Boolean = withContext(Dispatchers.Default) {
        if (runCatching { file.exists() && file.readText() == stamp }.getOrDefault(false)) return@withContext false
        runCatching { file.writeText(stamp) }
        true
    }

    companion object {
        const val FILE_NAME = "copied-link-seen.txt"
    }
}

/** 提示的两种写法 (见 [toastWithAction]): 整条可点的 [open]「打开《作品名》」, 带按钮的 [copied]「已复制《作品名》的链接」. */
private class CopiedLinkText(val open: String, val copied: String)

/** 提示里的字: 查得到名字就写名字 (作品名带书名号, 角色与人物名用引号; 单集写的是作品名), 查得慢或查不到时不写. */
private suspend fun copiedLinkText(link: TouchPhoneDeepLink): CopiedLinkText {
    val name = withTimeoutOrNull(NAME_LOOKUP_LIMIT) {
        try {
            linkedName(link)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.info { "No name for the copied link $link: $e" }
            null
        }
    }?.takeIf { it.isNotBlank() }
    if (name == null) return CopiedLinkText(getStringOffMain(Lang.touch_clipboard_open_link), getStringOffMain(Lang.touch_clipboard_copied_link))
    val (open, copied) = when (link) {
        is TouchPhoneDeepLink.Episode -> Lang.touch_clipboard_open_episode to Lang.touch_clipboard_copied_episode
        is TouchPhoneDeepLink.Character, is TouchPhoneDeepLink.Person -> Lang.touch_clipboard_open_person to Lang.touch_clipboard_copied_person
        else -> Lang.touch_clipboard_open_named to Lang.touch_clipboard_copied_named
    }
    return CopiedLinkText(getStringOffMain(open, name), getStringOffMain(copied, name))
}

private suspend fun linkedName(link: TouchPhoneDeepLink): String? {
    suspend fun subjectName(id: Int) = GlobalKoin.get<SubjectCollectionRepository>().subjectCollectionFlow(id).first().subjectInfo.displayName
    return when (link) {
        is TouchPhoneDeepLink.Subject -> subjectName(link.subjectId)
        is TouchPhoneDeepLink.Episode -> GlobalKoin.get<EpisodeSubjectRepository>().getSubjectId(link.episodeId)?.let { subjectName(it) }
        is TouchPhoneDeepLink.Character -> GlobalKoin.get<PersonDetailsRepository>().characterDetailsFlow(link.characterId).first().character.displayName
        is TouchPhoneDeepLink.Person -> GlobalKoin.get<PersonDetailsRepository>().personDetailsFlow(link.personId).first().person.displayName
        else -> null
    }
}

private val logger = logger<CopiedLinkSeen>()

/** 回到应用后等这么久再看剪贴板: 窗口刚有焦点时系统还不一定让看, 也让开切回来的动画. */
private val RETURN_SETTLE = 500.milliseconds

/** 等名字最多这么久. */
private val NAME_LOOKUP_LIMIT = 3.seconds
