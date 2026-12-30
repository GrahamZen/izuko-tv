/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarInset
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.foundation.tv.TouchTopBarAction
import me.him188.ani.app.ui.foundation.tv.TouchTopBarActions
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.DisplaySettings
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SettingsApplications
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Surface
import me.him188.ani.app.ui.foundation.tv.TouchSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.ui.adaptive.AniTopAppBar
import me.him188.ani.app.ui.adaptive.AniTopAppBarDefaults
import me.him188.ani.app.ui.foundation.lan.QrCodeImage
import me.him188.ani.app.ui.foundation.navigation.BackHandlerWithGesture
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.foundation.widgets.BackNavigationIconButton
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings
import me.him188.ani.app.ui.lang.settings_media_source_done
import me.him188.ani.app.ui.lang.touch_settings_close
import me.him188.ani.app.ui.settings.rendering.P2p
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * 两栏 (宽屏): 左栏分类 (分组小标题 + 分类), 右栏选中那一类的设置项, 进了一层 (单选、排序、组) 时是那一层.
 * 窄屏一次一栏: 点分类进去, 返回回到分类列表. [openedAtCategory] = 从别处直接跳到某一类 (窄屏时直接进那一类).
 */
@Composable
internal fun TouchSettingsLayout(
    content: TvSettingsContent,
    state: TvSettingsState,
    openedAtCategory: Boolean,
    embedded: (categoryId: String) -> TouchSettingsEmbedded?,
) {
    val navigator = LocalNavigator.current
    val nav by state.nav.collectAsState()
    val drilled = nav.drill.isNotEmpty()
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        val wide = maxWidth >= TOUCH_SETTINGS_TWO_PANE_MIN_WIDTH
        // 两栏时左右一起换, 新的一类建好之前留着上一类; 窄屏点了就进去, 不能先露出上一类
        val shown = if (wide) content else content.atCategory(nav.categoryId)
        // 嵌进来的内容只在这一类的第一屏 (没进下一层时)
        val embeddedHere = shown.railKey?.let(TvSettingsRowIds::parseCategory)?.takeIf { !drilled }?.let(embedded)
        LaunchedEffect(shown.railKey) {
            shown.railKey?.let(TvSettingsRowIds::parseCategory)?.let { TouchSettingsLastPosition.categoryId = it }
        }
        var inCategory by rememberSaveable { mutableStateOf(openedAtCategory) }
        BackHandlerWithGesture(enabled = drilled || (!wide && inCategory)) {
            if (!state.backInRight()) inCategory = false
        }
        when {
            wide -> Row(Modifier.fillMaxSize()) {
                TouchSettingsRail(
                    content, highlightSelected = true, onBack = navigator::popBackStack,
                    onSelect = state::onRailFocused,
                    modifier = Modifier.width(TOUCH_SETTINGS_RAIL_WIDTH).fillMaxHeight(),
                )
                // 同原来设置页的两栏: 左栏透出页面底色, 右栏是一张左边圆角的卡片
                val paneColor = MaterialTheme.colorScheme.surfaceContainerLow
                TouchSettingsDetail(
                    content, state, showBack = drilled, onBack = { state.backInRight() },
                    embedded = embeddedHere, paneColor = paneColor,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                        .clip(MaterialTheme.shapes.extraLarge.copy(topEnd = ZeroCornerSize, bottomEnd = ZeroCornerSize))
                        .background(paneColor),
                )
            }

            // 窄屏进了一类以后右上角一颗关闭: 直接退出整个设置, 不用一层层返回
            inCategory -> TouchSettingsDetail(
                shown, state, showBack = true, onBack = { if (!state.backInRight()) inCategory = false },
                onClose = navigator::popBackStack,
                embedded = embeddedHere, paneColor = AniThemeDefaults.pageContentBackgroundColor,
                modifier = Modifier.fillMaxSize(),
            )

            else -> TouchSettingsRail(
                content, highlightSelected = false, onBack = navigator::popBackStack,
                onSelect = { id ->
                    state.onRailFocused(id)
                    inCategory = true
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 左栏: 分组小标题与分类 (同原来设置页的导航列表). */
@Composable
private fun TouchSettingsRail(
    content: TvSettingsContent,
    highlightSelected: Boolean,
    onBack: () -> Unit,
    onSelect: (categoryId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        AniTopAppBar(
            title = { AniTopAppBarDefaults.Title(stringResource(Lang.settings)) },
            navigationIcon = { BackNavigationIconButton(onBack) },
            colors = AniThemeDefaults.topAppBarColors(containerColor = Color.Transparent),
        )
        val listState = rememberLazyListState()
        TouchPhoneStatusBarScrollToTop(listState)
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            state = listState,
            contentPadding = PaddingValues(
                start = 12.dp, end = 12.dp,
                // 手机上让开底栏 (设置页上照样在, 见 LocalTouchPhoneBarInset; 它已含底下的系统区域)
                bottom = maxOf(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding(), LocalTouchPhoneBarInset.current) + 16.dp,
            ),
            flingBehavior = tvTouchFlingBehavior(),
        ) {
            items(content.rail, key = { it.id }) { row ->
                val categoryId = TvSettingsRowIds.parseCategory(row.id)
                if (row.kind == TvSettingsRowKind.Header || categoryId == null) {
                    Text(
                        row.title,
                        Modifier.padding(horizontal = 16.dp).padding(top = 20.dp, bottom = 12.dp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    val tab = SettingsTab.entries.firstOrNull { it.name == categoryId }
                    NavigationDrawerItem(
                        label = { Text(row.title) },
                        selected = highlightSelected && row.id == content.railKey,
                        onClick = { onSelect(categoryId) },
                        icon = tab?.let { { Icon(touchSettingsTabIcon(it), contentDescription = null) } },
                    )
                }
            }
        }
    }
}

/**
 * 右栏: 这一屏的设置项. 点一行 = 电视上按确定 ([TvSettingsState.onRowClicked]), 同时选中它 —— 选中的行起它的焦点任务 (如网盘扫码登录要码)、
 * 画它的二维码与会话; 可挪顺序的行长按进入挪动, 用上下箭头挪. [embedded] 嵌在设置项上面 (见 [TouchSettingsEmbedded]), [paneColor] 是这一栏的底色.
 */
@Composable
private fun TouchSettingsDetail(
    content: TvSettingsContent,
    state: TvSettingsState,
    showBack: Boolean,
    onBack: () -> Unit,
    onClose: (() -> Unit)? = null,
    embedded: TouchSettingsEmbedded?,
    paneColor: Color,
    modifier: Modifier = Modifier,
) {
    embedded?.page?.let { page ->
        page(onClose == null, paneColor, onBack, modifier)
        return
    }
    val screen = content.right
    val categoryTitle = content.rail.firstOrNull { it.id == content.railKey }?.title.orEmpty()
    var selectedRow by remember(screen.key) { mutableStateOf<String?>(null) }
    var movingRow by remember(screen.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(screen.key, selectedRow) { state.onRowFocused(selectedRow) }
    DisposableEffect(state) { onDispose { state.onRowFocused(null) } }

    Column(modifier) {
        AniTopAppBar(
            title = { AniTopAppBarDefaults.Title(screen.title ?: categoryTitle) },
            navigationIcon = { if (showBack) BackNavigationIconButton(onBack) },
            actions = {
                if (onClose != null) {
                    val closeLabel = stringResource(Lang.touch_settings_close)
                    // 手机上照 iOS 画 (iOS 26 起交给系统顶栏), 见 TouchTopBarActions
                    TouchTopBarActions(listOf(TouchTopBarAction("close", Icons.Rounded.Close, closeLabel, onClick = onClose))) {
                        IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = closeLabel) }
                    }
                }
            },
            colors = AniThemeDefaults.topAppBarColors(containerColor = Color.Transparent),
        )
        // 进了单选 / 排序: 这一项的说明 (各选项共用的那段) 写在最上面
        val screenDescription = screen.rows.firstNotNullOfOrNull { row ->
            content.info[row.id]?.takeIf { row.kind == TvSettingsRowKind.Option && it.title != row.title }?.body
        }?.takeIf { it.isNotEmpty() }
        key(screen.key) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                val listState = rememberLazyListState()
                TouchPhoneStatusBarScrollToTop(listState)
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 8.dp, end = 8.dp,
                        bottom = maxOf(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding(), LocalTouchPhoneBarInset.current) + 24.dp,
                    ),
                    flingBehavior = tvTouchFlingBehavior(),
                ) {
                    screenDescription?.let { description ->
                        item(key = "description") {
                            Text(
                                description,
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = TOUCH_SETTINGS_CONTENT_MAX_WIDTH),
                                style = MaterialTheme.typography.bodyMedium,
                                color = ListItemDefaults.colors().supportingContentColor,
                            )
                        }
                    }
                    embedded?.let { item(key = "embedded") { it.content(paneColor) } }
                    items(if (embedded?.replacesRows == true) emptyList() else screen.rows, key = { it.id }) { row ->
                        row.panel?.let { panel ->
                            TouchChoicePanel(panel, row, onSelect = state::onRowClicked, Modifier.widthIn(max = TOUCH_SETTINGS_CONTENT_MAX_WIDTH))
                            return@items
                        }
                        val info = content.info[row.id]
                        val group = row.moveGroup
                        TouchSettingsRowView(
                            row = row,
                            info = info,
                            selected = row.id == selectedRow,
                            moving = row.id == movingRow,
                            onClick = {
                                movingRow = null
                                selectedRow = row.id
                                state.onRowClicked(row.id)
                            },
                            onLongClick = group?.let { { movingRow = row.id } },
                            onMove = group?.let { g ->
                                { delta: Int ->
                                    val order = screen.rows.filter { it.moveGroup == g }.map { it.id }.toMutableList()
                                    val from = order.indexOf(row.id)
                                    val to = from + delta
                                    if (from >= 0 && to in order.indices) {
                                        order.add(to, order.removeAt(from))
                                        state.onRowsReordered(row.id, order)
                                    }
                                }
                            },
                            onMoveDone = { movingRow = null },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 某一类的右栏嵌一整块别的设置页的内容 (只在这一类的第一屏), 见 [TouchSettingsPage].
 * [content] 的参数是右栏底色. 画在这一类剩下的设置项上面; [replacesRows] 时这一类在清单里的设置项不画 (这一块已经全有).
 *
 * [page] 不为 null 时这一类的右栏整个由它画, 顶栏也在内 (「数据源管理」); wide 为 true 是两栏里的右栏, 不画返回.
 */
internal class TouchSettingsEmbedded(
    val content: @Composable (paneColor: Color) -> Unit = {},
    val replacesRows: Boolean = false,
    val page: (@Composable (wide: Boolean, paneColor: Color, onBack: () -> Unit, modifier: Modifier) -> Unit)? = null,
)

/**
 * 一行: 标题、说明 (写在下面)、行尾的当前值 / 开关 / 勾, 选中时画二维码与会话气泡, 挪动时出上下箭头.
 * 要打字的一项 ([TvSettingsRow.form]) 点了弹表单, 不画控制台的码.
 */
@Composable
private fun TouchSettingsRowView(
    row: TvSettingsRow,
    info: TvSettingsInfo?,
    selected: Boolean,
    moving: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    onMove: ((Int) -> Unit)?,
    onMoveDone: () -> Unit,
) {
    if (row.kind == TvSettingsRowKind.Header) {
        TouchSettingsHeaderText(row.title, note = row.note)
        return
    }
    val sorted = TvSettingsRowIds.parseSorted(row.id) != null
    // 选项各自的说明 (标题就是这一档) 写在下面; 共用的那段在一屏的最上面
    val description = info?.body?.takeIf {
        it.isNotEmpty() && !sorted && (row.kind != TvSettingsRowKind.Option || info.title == row.title)
    }
    val showBubbles = selected && info != null && info.bubbles.isNotEmpty()
    val qr = info?.qr?.takeIf { !row.form }
    val hasSupporting = description != null || qr != null || moving || showBubbles
    ListItem(
        headlineContent = { Text(row.title) },
        modifier = Modifier
            .widthIn(max = TOUCH_SETTINGS_CONTENT_MAX_WIDTH)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        supportingContent = if (!hasSupporting) null else {
            {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    description?.let { Text(it) }
                    qr?.let { TouchSettingsQrBlock(it, selected) }
                    if (showBubbles) TouchSettingsBubbles(info.bubbles)
                    if (moving && onMove != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onMove(-1) }) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = null) }
                            IconButton(onClick = { onMove(1) }) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null) }
                            TextButton(onClick = onMoveDone) { Text(stringResource(Lang.settings_media_source_done)) }
                        }
                    }
                }
            }
        },
        leadingContent = touchSettingsRowLeading(row, info),
        trailingContent = {
            when {
                row.toggle != null -> TouchSwitch(checked = row.toggle == true, onCheckedChange = { onClick() })
                sorted -> Checkbox(checked = row.checked, onCheckedChange = { onClick() })
                row.kind == TvSettingsRowKind.Option -> if (row.checked) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }

                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    val status = row.status
                    // 有状态时同原来设置页测试连接那一组: 成了写耗时再打勾, 进行中只转圈, 失败只画红叉
                    if (row.value.isNotEmpty() && (status == null || status == TvRowStatus.Ok)) {
                        Text(
                            row.value,
                            Modifier.widthIn(max = TOUCH_SETTINGS_VALUE_MAX_WIDTH),
                            style = MaterialTheme.typography.labelLarge,
                            color = ListItemDefaults.colors().supportingContentColor,
                            maxLines = 2,
                        )
                    }
                    if (status != null) {
                        Spacer(Modifier.width(8.dp))
                        TouchSettingsStatusIcon(status)
                    }
                    if (row.chevron) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
                }
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = if (moving) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        ),
    )
}

/** 组标题; [note] = 一屏最上面的一句说明, 画成小字. */
@Composable
internal fun TouchSettingsHeaderText(title: String, note: Boolean = false) {
    Text(
        title,
        Modifier.padding(start = 16.dp, end = 16.dp, top = if (note) 8.dp else 24.dp, bottom = if (note) 0.dp else 8.dp),
        style = if (note) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
        color = if (note) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
    )
}

/** 行首: 行自己的小图标 (如测试连接里各项服务的标志)、说明里的图 (头像、标志) 或调色板的色块. */
private fun touchSettingsRowLeading(row: TvSettingsRow, info: TvSettingsInfo?): (@Composable () -> Unit)? {
    val icon = row.icon
    val image = info?.image
    val swatch = row.swatch
    return when {
        icon != null -> {
            { TouchSettingsIcon(icon) }
        }

        image != null -> {
            {
                Image(
                    painterResource(image.res),
                    contentDescription = null,
                    Modifier.size(40.dp).clip(if (image.round) CircleShape else RoundedCornerShape(6.dp)),
                )
            }
        }

        swatch != null -> {
            { Spacer(Modifier.size(24.dp).clip(CircleShape).background(Color(swatch))) }
        }

        else -> null
    }
}

/** 行首的小图标 ([TvIcon]), 没给颜色时跟字色. */
@Composable
internal fun TouchSettingsIcon(icon: TvIcon, modifier: Modifier = Modifier) {
    Icon(icon.vector, contentDescription = null, modifier, tint = icon.tint ?: LocalContentColor.current)
}

/** 行尾的状态 ([TvRowStatus]): 进行中转圈, 成了打勾, 失败红叉 (同原来设置页测试连接那一组). */
@Composable
internal fun TouchSettingsStatusIcon(status: TvRowStatus, modifier: Modifier = Modifier) {
    when (status) {
        TvRowStatus.Running -> CircularProgressIndicator(modifier.size(24.dp))
        TvRowStatus.Ok -> Icon(Icons.Default.Check, contentDescription = null, modifier, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        TvRowStatus.Failed -> Icon(Icons.Default.Close, contentDescription = null, modifier, tint = MaterialTheme.colorScheme.error)
    }
}

/**
 * 一行的二维码: 网页的码不画 (点这一行就在浏览器里打开); 要另一台设备扫的 (传日志、只有控制台才有的项) 在选中这一行后画出来,
 * 码上下写状态与说明; 点码也在这台设备上打开.
 */
@Composable
private fun TouchSettingsQrBlock(qr: TvSettingsQr, selected: Boolean) {
    when {
        qr.link || !selected -> {}
        else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (qr.status.isNotEmpty()) Text(qr.status, color = MaterialTheme.colorScheme.primary)
            qr.content?.let { code ->
                QrCodeImage(
                    code,
                    Modifier.size(TOUCH_SETTINGS_QR_SIZE),
                    quietZone = 16.dp,
                    foreground = Color.Black,
                    background = Color.White,
                )
            }
            if (qr.caption.isNotEmpty()) Text(qr.caption)
        }
    }
}

/** 说明里的会话 (如反馈的回复): 自己的靠右. */
@Composable
private fun TouchSettingsBubbles(bubbles: List<TvSettingsBubble>) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (bubble in bubbles) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (bubble.mine) Arrangement.End else Arrangement.Start) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (bubble.mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.widthIn(max = TOUCH_SETTINGS_BUBBLE_MAX_WIDTH),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(bubble.meta, style = MaterialTheme.typography.labelSmall)
                        if (bubble.text.isNotEmpty()) Text(bubble.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** 分类的图标 (同原来的设置页; 「订阅」占了 Subscriptions, 「数据源」用播放器里数据源按钮的图标). */
private fun touchSettingsTabIcon(tab: SettingsTab): ImageVector = when (tab) {
    SettingsTab.PROFILE -> Icons.Outlined.AccountCircle
    SettingsTab.APPEARANCE -> Icons.Outlined.SettingsApplications
    SettingsTab.THEME -> Icons.Outlined.Palette
    SettingsTab.UPDATE -> Icons.Outlined.Update
    SettingsTab.PLAYER -> Icons.Outlined.SmartDisplay
    SettingsTab.MEDIA_SOURCE -> Icons.Outlined.DisplaySettings
    SettingsTab.MEDIA_SELECTOR -> Icons.Outlined.FilterList
    SettingsTab.SUBSCRIPTION -> Icons.Outlined.Subscriptions
    SettingsTab.PROXY -> Icons.Outlined.VpnKey
    SettingsTab.BT -> Icons.Filled.P2p
    SettingsTab.STORAGE -> Icons.Outlined.Storage
    SettingsTab.SETTINGS_BACKUP -> Icons.Outlined.Settings
    SettingsTab.ABOUT -> Icons.Outlined.Info
    SettingsTab.LOG -> Icons.Outlined.Feedback
    SettingsTab.DEBUG -> Icons.Outlined.Science
}

/** 宽度够两栏的门槛、左栏宽、右栏内容的最大宽 (再宽读着累)、行尾值的最大宽、二维码边长、气泡最大宽. */
private val TOUCH_SETTINGS_TWO_PANE_MIN_WIDTH = 600.dp
private val TOUCH_SETTINGS_RAIL_WIDTH = 300.dp
private val TOUCH_SETTINGS_CONTENT_MAX_WIDTH = 840.dp
private val TOUCH_SETTINGS_VALUE_MAX_WIDTH = 220.dp
private val TOUCH_SETTINGS_QR_SIZE = 200.dp
private val TOUCH_SETTINGS_BUBBLE_MAX_WIDTH = 480.dp
