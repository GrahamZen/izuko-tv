/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ios

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.exploration_search
import me.him188.ani.app.ui.lang.playback_history_episode_label
import me.him188.ani.app.ui.lang.playback_up_next_continue
import me.him188.ani.app.ui.main.TouchPhoneDeepLinks

/**
 * 桌面图标长按的快捷操作由 Swift 建 (ContentView.swift 的 PhoneQuickActions): 这里只给几行字。
 * 快捷操作的对象 (UIApplicationShortcutItem) 不在 Kotlin 里建: Kotlin/Native 直接建它时偶尔拿到坏的参数, 冷启动时在主线程崩掉。
 */
interface IosQuickActionsHost {
    /**
     * 换上快捷操作: 「继续播放」([continueTitle], 副标题 [continueSubtitle] 写最近看的那部与第几集; 没看过时 [continueTitle] 为 null, 不列) 与「搜索」([searchTitle])。
     * 类型分别是 `continue` 与 `search`, 点了转成 `ani://shortcut/<类型>` 交给 [openIosUrl]。
     */
    fun setShortcutItems(continueTitle: String?, continueSubtitle: String?, searchTitle: String)
}

/** Swift 在建 Compose 页面之前放进来; 没有时不设快捷操作 */
var iosQuickActionsHost: IosQuickActionsHost? = null

/**
 * 桌面上长按 Izuko 图标出来的快捷操作: 「继续播放」(副标题写最近看的那部与第几集; 没看过时不列) 与「搜索」, 跟着播放记录换。
 * 点了由 Swift 的场景代理 (iOSApp.swift) 转成 `ani://shortcut/<类型>` 交给 [openIosUrl], 跳转见 [TouchPhoneDeepLinks]。
 */
internal fun startIosQuickActions(scope: CoroutineScope) {
    scope.launch(Dispatchers.Main) {
        GlobalKoin.get<EpisodePlayHistoryRepository>().flow
            .map { records -> records.firstOrNull { it.subjectId != null } }
            .distinctUntilChanged { a, b -> a?.episodeId == b?.episodeId && a?.subjectName == b?.subjectName }
            .collect { last ->
                val host = iosQuickActionsHost ?: return@collect
                val episode = last?.episodeSort?.let { sort ->
                    getStringOffMain(Lang.playback_history_episode_label, if (sort == sort.toInt().toFloat()) sort.toInt().toString() else sort.toString())
                }
                host.setShortcutItems(
                    continueTitle = last?.let { getStringOffMain(Lang.playback_up_next_continue) },
                    continueSubtitle = last?.let { listOfNotNull(it.subjectName?.takeIf(String::isNotBlank), episode).joinToString(" · ").ifBlank { null } },
                    searchTitle = getStringOffMain(Lang.exploration_search),
                )
            }
    }
}

/**
 * 从应用外面交进来的链接 (Swift 调: 快捷操作、`onOpenURL`): 认得的 (见 [TouchPhoneDeepLinks]) 记下等主页起好了跳过去, 返回 true。
 * 冷启动时比界面先到也行。
 */
@Suppress("unused") // Called from Swift
fun openIosUrl(url: String): Boolean = TouchPhoneDeepLinks.open(url)
