/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.combine
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks
import me.him188.ani.app.ui.foundation.tv.isTouchPhone

/**
 * 手机上 (isTouchPhone) 通知中心是页面导航里的一页 ([NavRoutes.Notices]), 同详情页、设置那样推进来退出去 (iOS 上横滑进出、能右滑返回);
 * 电视与平板上是弹窗。开没开照旧记在 [TvNotices.dialog], 各处照旧调 [TvNotices.open] / [TvNotices.close], 这里把它与返回栈对上:
 * - 打开了、栈里没有这一页: 推进来;
 * - 推进来过、这一页被退掉了 (左上返回、返回键、右滑): 记成关掉;
 * - 又打开了一次 (横幅上点了, 换签、换到哪一条), 这一页上面压着别的页面: 退回到这一页;
 * - 关掉了、栈里还有这一页 (别处调了 close, 如通知里点了「自动更新」): 退掉它, 上面压着别的页面时连同上面的一起退;
 * - 栈里有这一页但没打开 (进程重建后恢复出来的返回栈): 退掉;
 * - 手机上换了标签, 这一页收在别的标签那一叠里 (见 TouchPhoneTabStacks): 不算退掉, 切回去还在; 在这个标签上又打开了一次, 推进这一叠。
 * 从一条通知跳去的页面压在这一页上面, 返回就回到通知 (不像弹窗那样先收起、回来再重新打开)。由 [TvNoticeHost] 在手机上挂着。
 */
@Composable
internal fun TouchPhoneNoticeRouteSync(navigator: AniNavigator) {
    LaunchedEffect(navigator) {
        navigator.awaitBackStack()
        var pushed = false
        var last: TvNoticeDialogState? = null
        // 导航栈, 与别的标签收着的页 (见 TouchPhoneTabStacks.retained)
        val stacks = snapshotFlow { navigator.backStack.toList().let { it to TouchPhoneTabStacks.retained(it).drop(it.size) } }
        try {
            combine(TvNotices.dialog, stacks) { state, (stack, otherTabs) -> Triple(state, stack, otherTabs) }
                .collect { (state, stack, otherTabs) ->
                    val step = touchPhoneNoticeRouteStep(
                        open = state != null,
                        reopened = state != null && state !== last,
                        inStack = stack.any { it is NavRoutes.Notices },
                        onTop = stack.lastOrNull() is NavRoutes.Notices,
                        pushed = pushed,
                        inOtherTab = otherTabs.any { it is NavRoutes.Notices },
                    )
                    last = state
                    pushed = step.pushed
                    when (step.action) {
                        TouchPhoneNoticeRouteAction.Push -> navigator.navigate(NavRoutes.Notices)
                        TouchPhoneNoticeRouteAction.Close -> TvNotices.close()
                        TouchPhoneNoticeRouteAction.BackToPage -> navigator.popBackStack(NavRoutes.Notices, inclusive = false)
                        TouchPhoneNoticeRouteAction.PopTop -> navigator.popBackStack()
                        TouchPhoneNoticeRouteAction.PopWithAbove -> navigator.popBackStack(NavRoutes.Notices, inclusive = true)
                        TouchPhoneNoticeRouteAction.None -> {}
                    }
                    // 这一页不在眼前 (收在别的标签里、上面压着别的页面) 时新来的通知不算看过
                    TvNotices.setPageHidden(state != null && stack.lastOrNull() !is NavRoutes.Notices)
                }
        } finally {
            TvNotices.setPageHidden(false)
        }
    }
}

/**
 * 不是手机布局了 (手机横过来、分屏拉宽到平板布局) 而通知那一页还在返回栈里: 通知改由 [TvNoticeHost] 画成弹窗, 这一页从栈里拿掉,
 * 只拿掉它自己, 压在它上面的页面 (从一条通知跳去的) 留着。它在栈顶时通知开着的照开着 (弹窗接着画); 上面压着页面时通知收起
 * (同弹窗里跳页面时收起), 不然弹窗会盖在那个页面上。由 [TvNoticeHost] 在不是手机布局时挂着; 再变回手机布局时 [TouchPhoneNoticeRouteSync]
 * 照开没开重新推进来, 栈里不会剩下一页旧的通知让它连同上面的页面一起退掉。
 */
@Composable
internal fun TouchPhoneNoticeRouteDrop(navigator: AniNavigator) {
    LaunchedEffect(navigator) {
        navigator.awaitBackStack()
        snapshotFlow { navigator.backStack.toList() }.collect { stack ->
            if (stack.none { it is NavRoutes.Notices }) return@collect
            if (stack.last() !is NavRoutes.Notices) TvNotices.close()
            (navigator.backStack as? MutableList<NavRoutes>)?.removeAll { it is NavRoutes.Notices }
        }
    }
}

internal enum class TouchPhoneNoticeRouteAction { None, Push, Close, BackToPage, PopTop, PopWithAbove }

internal data class TouchPhoneNoticeRouteStep(val action: TouchPhoneNoticeRouteAction, val pushed: Boolean)

/**
 * [TouchPhoneNoticeRouteSync] 的一步: [open] 通知开着, [reopened] 这一下是新打开的一次 (状态换了), [inStack] / [onTop] 通知那一页在返回栈里 / 在栈顶,
 * [pushed] 之前推进来过 (还没退掉), [inOtherTab] 这一页收在手机上别的标签那一叠里. 返回要做的事与新的 [TouchPhoneNoticeRouteStep.pushed]。
 */
internal fun touchPhoneNoticeRouteStep(
    open: Boolean,
    reopened: Boolean,
    inStack: Boolean,
    onTop: Boolean,
    pushed: Boolean,
    inOtherTab: Boolean,
): TouchPhoneNoticeRouteStep =
    when {
        // 打开了、栈里没有, 收在别的标签里: 换了标签, 不算退掉; 在这个标签上又打开了一次, 推进这一叠
        open && !inStack && inOtherTab -> if (reopened) {
            TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.Push, pushed = true)
        } else {
            TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.None, pushed = pushed)
        }
        // 打开了、栈里没有: 第一次就推进来; 推进来过又不在了, 是用户把这一页退掉了
        open && !inStack -> if (!pushed) {
            TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.Push, pushed = true)
        } else {
            TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.Close, pushed = false)
        }
        // 开着、在栈里: 又打开了一次而上面压着别的页面, 退回到这一页
        open -> TouchPhoneNoticeRouteStep(
            if (reopened && !onTop) TouchPhoneNoticeRouteAction.BackToPage else TouchPhoneNoticeRouteAction.None,
            pushed = true,
        )
        // 关了、还在栈里: 退掉 (上面压着别的页面时连同上面的)
        inStack -> TouchPhoneNoticeRouteStep(
            if (onTop) TouchPhoneNoticeRouteAction.PopTop else TouchPhoneNoticeRouteAction.PopWithAbove,
            pushed = false,
        )

        else -> TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.None, pushed = false)
    }

/**
 * 通知那一页的内容 ([NavRoutes.Notices], 经 LocalTouchPhoneNoticesPage 注入): 通知中心 ([TvNoticeCenter]) 画成整页 (TouchPhoneNoticePage);
 * 一条的操作要去的页面压在这一页上面, 不收起通知。退出去的那一段 (通知已经关了, 页面还在滑出) 照最后一次打开时的画, 不闪空。
 */
@Composable
fun TouchPhoneNoticeRoute(navigator: AniNavigator, modifier: Modifier) {
    // 刚换成宽的布局、这一页还没从栈里拿掉 (见 [TouchPhoneNoticeRouteDrop]) 的那一下: 不画, 通知由弹窗画, 不叠出第二个
    if (!isTouchPhone()) return
    val state by TvNotices.dialog.collectAsState()
    val items by TvNotices.shown.collectAsState()
    val lastShown = remember { LastShownNotices() }
    state?.let { lastShown.state = it }
    val current = state ?: lastShown.state ?: return
    Box(modifier) {
        TvNoticeCenter(current, items.orEmpty(), onOpenPage = { destination, _ -> destination.navigate(navigator) })
    }
}

/** 最后一次打开时的状态 (不是快照状态: 只在组合里顺手记下, 改它不触发重组) */
private class LastShownNotices {
    var state: TvNoticeDialogState? = null
}
