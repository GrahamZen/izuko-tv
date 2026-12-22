/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.delay
import me.him188.ani.app.ui.foundation.navigation.BackHandlerWithGesture
import me.him188.ani.app.ui.foundation.widgets.platformBackIcon
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.notification_empty
import me.him188.ani.app.ui.lang.notification_mark_all_read
import me.him188.ani.app.ui.lang.notification_title
import me.him188.ani.app.ui.lang.tv_rail_back
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TouchPhoneGlassCircle
import me.him188.ani.app.ui.main.TouchPhoneGroupedTheme
import me.him188.ani.app.ui.main.TouchPhoneHeaderRow
import me.him188.ani.app.ui.main.touchPhoneNativeTopBar
import me.him188.ani.app.ui.main.touchPhoneTopInsets
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme
import org.jetbrains.compose.resources.stringResource

/**
 * 手机上 (isTouchPhone) 的通知中心: 页面导航里的一页 (见 TouchPhoneNoticeRoute), 照 iOS 的标准排法 (设计稿: iPhone 画布「通知页照 iOS 标准」)。
 *
 * - 两级: 列表 ([TouchPhoneNoticeList]) → 点一行推进它的说明 ([TouchPhoneNoticeDetail]; 左上返回、返回键、右滑回列表)。打开时指定了哪一行
 *   ([TvNoticeDialogState.focusKey], 如横幅上点的那条、反馈通知的「查看」、叠在上面的弹窗关掉回来) 直接开它的说明 (那个签的行取到了才开)。
 *   换签回列表。说的那一行没了 (当场做完处理掉、别处处理了) 回列表。
 * - 顶栏: 左边返回 (说明里回列表, 列表上退出这一页), 列表上右边是这个签的几颗按钮: 没有时间、只有一个操作的行 ([phoneCommand], 如「写反馈」),
 *   「通知」签有没读过的时再加一颗「全部标为已读」。iPhone 上交给系统画 (见 [TouchPhoneNoticeTopBar]), 别处 Compose 画同样的玻璃按钮。
 * - 「通知」签里没读过的: 说明开着满 [TV_NOTICE_READ_AFTER] 算读过 (同电视右栏), 列表里左滑一行也能标; 别的签开说明时报 [TvNoticeTab.onShown] (同电视右栏换成它)。
 *
 * 行、正文与操作同电视、平板是同一份数据 ([rememberTvNoticeColumnItems]、[TvNoticeTab.rememberItems]), 这里照字段画、不认种类:
 * 加一种通知、一个签、一种正文块都不用在这里另写 (正文块里手机没专门画法的照电视那套 Compose 画法, 见 [TouchPhoneNoticeBlocks])。
 */
@Composable
internal fun TouchPhoneNoticePage(
    items: List<TvShownNotice>,
    state: TvNoticeDialogState,
    tabs: List<TvNoticeTab>,
    onAction: (index: Int, item: TvNoticeColumnItem, action: TvNoticeAction) -> Unit,
    onRead: (key: String) -> Unit,
    onSelectTab: (id: String, intoList: Boolean, focusKey: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedTab = tabs.firstOrNull { it.id == state.tab }
    val selected = selectedTab?.id ?: TvNoticeTab.NOTICES
    val noticeRows = rememberTvNoticeColumnItems(items, state)
    // 各签的行都在这里取 (位置固定, 换签时不从头取): 换过去时多半已经在了
    val tabRows = tabs.map { tab -> key(tab.id) { tab.rememberItems() } }
    LaunchedEffect(selectedTab) { selectedTab?.onTabShown() }
    val rows: List<TvNoticeColumnItem>? = if (selectedTab == null) noticeRows else tabRows[tabs.indexOf(selectedTab)]
    val labels = buildList {
        add(TvNoticeTabLabel(TvNoticeTab.NOTICES, stringResource(Lang.notification_title), items.any { it.kind.listed && !it.entry.read }))
        tabs.forEach { tab ->
            val fresh by remember(tab.id) { tab.hasFresh }.collectAsState(false)
            add(TvNoticeTabLabel(tab.id, stringResource(tab.label), fresh))
        }
    }

    // 说明那一级开着的是哪一行 (null = 列表); 换签回列表, 打开时指定了哪一行就等那一签的行取到了开它
    var detailKey by remember { mutableStateOf(state.focusKey?.takeIf { key -> rows.orEmpty().any { it.key == key && it.phoneCommand() == null } }) }
    var shownTab by remember { mutableStateOf(selected) }
    var pendingKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state) {
        if (state.tab != shownTab) {
            shownTab = state.tab
            detailKey = null
        }
        if (state.focusKey != null && state.focusKey != detailKey) pendingKey = state.focusKey
    }
    LaunchedEffect(pendingKey, rows) {
        val key = pendingKey ?: return@LaunchedEffect
        val list = rows ?: return@LaunchedEffect
        pendingKey = null
        if (list.any { it.key == key && it.phoneCommand() == null }) detailKey = key
    }
    val detail = rows?.firstOrNull { it.key == detailKey }
    if (detailKey != null && rows != null && detail == null) LaunchedEffect(detailKey) { detailKey = null }
    BackHandlerWithGesture(enabled = detailKey != null) { detailKey = null }

    val back: () -> Unit = { if (detailKey != null) detailKey = null else onDismiss() }
    val commands = rows.orEmpty().mapNotNull { row -> row.phoneCommand()?.let { row to it } }
    val markAllLabel = stringResource(Lang.notification_mark_all_read)
    val buttons = if (detailKey != null) emptyList() else buildList {
        commands.forEach { (row, action) ->
            add(
                TouchPhoneNoticeTopButton("command:${row.key}", row.symbol ?: "plus", row.icon, row.title) {
                    onAction(rows.orEmpty().indexOf(row), row, action)
                },
            )
        }
        if (selectedTab == null && noticeRows.any { it.fresh }) {
            add(TouchPhoneNoticeTopButton("mark-all-read", "envelope.open", Icons.Rounded.DoneAll, markAllLabel) {
                // 一次标完 (逐条报 onRead 会每条扫一遍整张表、各起一次存储更新)
                TvNotices.markReadKeys(freshNoticeKeys(noticeRows))
            })
        }
    }
    TouchPhoneNoticeTopBarSync(back, buttons)

    TouchPhoneNoticeTheme {
        val background = MaterialTheme.colorScheme.background
        Box(Modifier.fillMaxSize().background(background)) {
            AnimatedContent(
                targetState = detailKey,
                transitionSpec = {
                    // 推进说明: 新的从右边滑进来、压在上面, 列表往左退一点 (同 iOS 的导航); 回列表反过来
                    val push = targetState != null
                    (
                        if (push) {
                            slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 3 }
                        } else {
                            slideInHorizontally { -it / 3 } togetherWith slideOutHorizontally { it }
                        }
                        ).apply { targetContentZIndex = if (push) 1f else -1f }
                },
                label = "touchPhoneNotices",
            ) { key ->
                Box(Modifier.fillMaxSize().background(background)) {
                    if (key == null) {
                        TouchPhoneNoticeList(
                            labels = labels,
                            selected = selected,
                            onSelectTab = { id -> if (id != selected) onSelectTab(id, false, null) },
                            rows = rows,
                            emptyText = selectedTab?.emptyText() ?: stringResource(Lang.notification_empty),
                            onOpen = { row ->
                                val rowAction = row.rowAction
                                if (rowAction != null) onAction(rows.orEmpty().indexOf(row), row, rowAction) else detailKey = row.key
                            },
                            onMarkRead = if (selectedTab == null) { row -> onRead(row.key) } else null,
                        )
                    } else {
                        val shown = rememberTransitionNotice(key, rows)
                        if (shown != null) {
                            TouchPhoneNoticeDetail(
                                shown,
                                startsAtEnd = shown.bodyStartsAtEnd ?: selectedTab?.bodyStartsAtEnd ?: false,
                                onAction = { action -> onAction(rows.orEmpty().indexOf(shown), shown, action) },
                            )
                            // 说明开着: 「通知」签里没读过的说满一会儿算读过; 别的签告诉它换成了这一行
                            val currentOnRead by rememberUpdatedState(onRead)
                            LaunchedEffect(shown.key) {
                                if (selectedTab == null) {
                                    if (shown.fresh) {
                                        delay(TV_NOTICE_READ_AFTER)
                                        currentOnRead(shown.key)
                                    }
                                } else {
                                    selectedTab.onShown(shown.key)
                                }
                            }
                        }
                    }
                }
            }
            if (!touchPhoneNativeTopBar()) TouchPhoneNoticeComposeTopBar(back, buttons)
        }
    }
}

/**
 * 通知页自行绘制背景，标题与分段标签使用本页前景色，避免继承外层的黑色文字。
 * 手机上是分组列表的配色 (浅色下 #F2F2F7 底加白色分组, 见 TouchPhoneGroupedTheme)。
 */
@Composable
internal fun TouchPhoneNoticeTheme(content: @Composable () -> Unit) {
    TvDetailsTheme {
        TouchPhoneGroupedTheme {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)
        }
    }
}

/** 每个 AnimatedContent 详情只保留自己的最后一帧，行被删除时仍能退场，动画结束后随组合释放。 */
@Composable
internal fun rememberTransitionNotice(key: String, rows: List<TvNoticeColumnItem>?): TvNoticeColumnItem? {
    val current = rows?.firstOrNull { it.key == key }
    var last by remember(key) { mutableStateOf(current) }
    if (current != null) SideEffect { last = current }
    return current ?: last
}

/** 批量标记时按键匹配当前通知，去重并让每条的查找开销保持固定。 */
internal fun freshNoticeKeys(rows: List<TvNoticeColumnItem>): Set<String> =
    rows.asSequence().filter { it.fresh }.mapTo(hashSetOf()) { it.key }

/**
 * 手机上这一行不列, 画成顶栏右边一颗按钮: 没有时间 ([TvNoticeColumnItem.atMillis] 为 null, 不是一件事) 且只有一个操作 (点这一行直接做的那一件,
 * 或唯一的那颗按钮), 如「我的反馈」最上面的「写反馈」。返回那个操作; 别的行 null。
 */
internal fun TvNoticeColumnItem.phoneCommand(): TvNoticeAction? = if (atMillis == null) rowAction ?: actions.singleOrNull() else null

/** 通知页顶栏右边的一颗按钮: [key] 认它, [symbol] 系统画时的图标名 (SF Symbols), [icon] Compose 画时的图标, [label] 无障碍说明。 */
@Immutable
internal class TouchPhoneNoticeTopButton(
    val key: String,
    val symbol: String,
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
)

/**
 * 通知页 (列表与说明两级都在这一页里) 的顶栏写什么、点了做什么: 页面写 ([TouchPhoneNoticeTopBarSync]), 系统画顶栏时 (TouchPhoneNativeTopBarHost)
 * 照 [buttons] 推给平台、点了返回调 [back]、点了右边那几颗调 [onButton]。
 */
internal object TouchPhoneNoticeTopBar {
    /** 右边那几颗: (键, 系统图标名) */
    var buttons: List<Pair<String, String>> by mutableStateOf(emptyList())

    /** 左上返回: 说明里回列表, 列表上退出这一页; 页面不在时 null (照常退一页) */
    var back: (() -> Unit)? = null

    var onButton: (key: String) -> Unit = {}
}

@Composable
private fun TouchPhoneNoticeTopBarSync(back: () -> Unit, buttons: List<TouchPhoneNoticeTopButton>) {
    val currentBack by rememberUpdatedState(back)
    val currentButtons by rememberUpdatedState(buttons)
    DisposableEffect(Unit) {
        TouchPhoneNoticeTopBar.back = { currentBack() }
        TouchPhoneNoticeTopBar.onButton = { key -> currentButtons.firstOrNull { it.key == key }?.onClick?.invoke() }
        onDispose {
            TouchPhoneNoticeTopBar.back = null
            TouchPhoneNoticeTopBar.onButton = {}
            TouchPhoneNoticeTopBar.buttons = emptyList()
        }
    }
    val described = buttons.map { it.key to it.symbol }
    SideEffect { TouchPhoneNoticeTopBar.buttons = described }
}

/** 系统不画顶栏时 (安卓手机) Compose 画的那一行: 左边返回、右边几颗, 同别的页面顶上的玻璃圆钮。 */
@Composable
private fun TouchPhoneNoticeComposeTopBar(back: () -> Unit, buttons: List<TouchPhoneNoticeTopButton>) {
    TouchPhoneHeaderRow(Modifier.windowInsetsPadding(touchPhoneTopInsets)) {
        TouchPhoneGlassCircle(onClick = back, onClickLabel = stringResource(Lang.tv_rail_back)) {
            Icon(platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack), contentDescription = null)
        }
        Spacer(Modifier.weight(1f).height(TOUCH_PHONE_HEADER_ITEM))
        buttons.forEach { button ->
            TouchPhoneGlassCircle(onClick = button.onClick, onClickLabel = button.label) {
                Icon(button.icon, contentDescription = null)
            }
        }
    }
}
