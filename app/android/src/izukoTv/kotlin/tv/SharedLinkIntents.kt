/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import me.him188.ani.app.ui.main.TouchPhoneDeepLinks

/**
 * 系统分享菜单里选了 Izuko (清单里 ACTION_SEND 那一项): 打开分享来的文字里第一个认得的 Bangumi 链接, 没有时提示一句 (见 [TouchPhoneDeepLinks]).
 * 冷启动时的那一个 Intent 与之后的 onNewIntent 都看. 启动页创建时调一次.
 *
 * Activity 记录里一直记着冷启动的那一个, 系统重建 Activity、从最近任务重开时会再交一次, 这时不处理 (同 withoutReplayedLink).
 */
internal fun attachSharedLinkIntents(activity: ComponentActivity) {
    val registry = activity.savedStateRegistry
    val restored = registry.consumeRestoredStateForKey(SAVED_STATE_KEY) != null
    registry.registerSavedStateProvider(SAVED_STATE_KEY) { Bundle().apply { putBoolean("created", true) } }
    val fromHistory = activity.intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
    if (!restored && !fromHistory) openSharedLink(activity.intent)
    activity.addOnNewIntentListener { openSharedLink(it) }
}

private fun openSharedLink(intent: Intent) {
    if (intent.action != Intent.ACTION_SEND) return
    TouchPhoneDeepLinks.openReceived(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty())
}

private const val SAVED_STATE_KEY = "me.him188.ani.android.tv.SharedLinkIntents"
