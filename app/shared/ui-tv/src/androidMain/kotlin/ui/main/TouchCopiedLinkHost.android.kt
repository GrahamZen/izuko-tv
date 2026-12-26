/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.textclassifier.TextClassifier
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.him188.ani.app.platform.CopiedLinkSource
import me.him188.ani.app.platform.CopiedTextCallback

@Composable
internal actual fun rememberCopiedLinkSource(): CopiedLinkSource? {
    // 剪贴板内容的时间安卓 8 起才有, 没有它分不出是不是新复制的
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val source = remember(context, lifecycle) {
        AndroidCopiedLinkSource(context.applicationContext) { lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
    }
    DisposableEffect(source) {
        source.watchOwnCopies()
        onDispose { source.stopWatching() }
    }
    return source
}

/** [resumed] 应用在不在前台: 在前台时剪贴板变了是应用自己复制的 (安卓 10 以前在后台也收得到别的应用复制的). */
@RequiresApi(Build.VERSION_CODES.O)
internal class AndroidCopiedLinkSource(context: Context, private val resumed: () -> Boolean) : CopiedLinkSource {
    private val clipboard: ClipboardManager? = context.getSystemService(ClipboardManager::class.java)
    private var ownTimestamp = -1L
    private val listener = ClipboardManager.OnPrimaryClipChangedListener {
        if (resumed()) ownTimestamp = clipboard?.primaryClipDescription?.timestamp ?: return@OnPrimaryClipChangedListener
    }

    fun watchOwnCopies() {
        clipboard?.addPrimaryClipChangedListener(listener)
    }

    fun stopWatching() {
        clipboard?.removePrimaryClipChangedListener(listener)
    }

    override fun stamp(): String? =
        clipboard?.primaryClipDescription?.timestamp?.takeIf { it != ownTimestamp }?.toString()

    override fun readIfLink(callback: CopiedTextCallback) {
        val description = clipboard?.primaryClipDescription
        if (description == null || !description.hasMimeType("text/*") || description.hasNoLink()) return callback.onText(null)
        val item = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
        callback.onText(item?.text?.toString() ?: item?.uri?.toString())
    }

    /** 系统看过内容 (安卓 12 起) 并且没有认出链接; 系统没看时不知道, 照样去读 */
    private fun ClipDescription.hasNoLink(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            classificationStatus == ClipDescription.CLASSIFICATION_COMPLETE &&
            getConfidenceScore(TextClassifier.TYPE_URL) == 0f
}
