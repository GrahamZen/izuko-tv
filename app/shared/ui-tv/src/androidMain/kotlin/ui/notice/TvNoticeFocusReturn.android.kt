/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import java.lang.ref.WeakReference

@Composable
internal actual fun rememberTvNoticeFocusReturn(): TvNoticeFocusReturn {
    val view = LocalView.current
    return remember(view) { AndroidTvNoticeFocusReturn(view) }
}

/**
 * 照 [view] 所在窗口此刻持焦的那一个记: 焦点在 Compose 里的记那个语义节点 (同 Web 控制台读焦点、送焦点那样, 照节点编号认, 还的时候用它的
 * 「请求焦点」动作), 在原生视图里的记那个视图. 只拿弱引用, 页面撤掉了就还不了.
 */
private class AndroidTvNoticeFocusReturn(private val view: View) : TvNoticeFocusReturn {
    private sealed interface Target {
        class Native(val view: WeakReference<View>) : Target
        class Node(val root: WeakReference<ViewRootForTest>, val id: Int) : Target
    }

    private var target: Target? = null

    override fun capture() {
        val focused = view.rootView.findFocus()
        target = when {
            focused == null -> null
            focused is ViewRootForTest -> focusedNodeOf(focused.semanticsOwner.unmergedRootSemanticsNode)?.let { Target.Node(WeakReference(focused), it.id) }
            else -> Target.Native(WeakReference(focused))
        }
    }

    override fun restore(): Boolean {
        val to = target ?: return false
        target = null
        return when (to) {
            is Target.Native -> to.view.get()?.takeIf { it.isAttachedToWindow && it.isShown && it.isFocusable }?.requestFocus() == true
            is Target.Node -> {
                val root = to.root.get()?.takeIf { it.view.isAttachedToWindow } ?: return false
                val node = nodeOf(root.semanticsOwner.unmergedRootSemanticsNode, to.id) ?: return false
                node.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke() == true
            }
        }
    }

    override fun forget() {
        target = null
    }

    /** 持焦的那个节点 (带「请求焦点」动作的, 还得回去); 没有为 null */
    private fun focusedNodeOf(node: SemanticsNode): SemanticsNode? {
        if (node.config.getOrNull(SemanticsProperties.Focused) == true && node.config.getOrNull(SemanticsActions.RequestFocus) != null) return node
        return node.children.firstNotNullOfOrNull(::focusedNodeOf)
    }

    private fun nodeOf(node: SemanticsNode, id: Int): SemanticsNode? =
        if (node.id == id) node else node.children.firstNotNullOfOrNull { nodeOf(it, id) }
}
