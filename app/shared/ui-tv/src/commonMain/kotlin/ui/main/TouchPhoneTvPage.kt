/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.TvSyncStatus
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.ui.foundation.tv.TouchSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.domain.tvremote.KnownTv
import me.him188.ani.app.domain.tvremote.TvLaunchQrMode
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteNotices
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.widgets.AniPanelInnerBackHandler
import me.him188.ani.app.ui.foundation.setClipEntryText
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.LocalAniPanelBottomPadding
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_remote_checking
import me.him188.ani.app.ui.lang.touch_phone_remote_connected
import me.him188.ani.app.ui.lang.touch_phone_remote_disconnect
import me.him188.ani.app.ui.lang.touch_phone_remote_not_connected
import me.him188.ani.app.ui.lang.touch_phone_remote_title
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_outdated
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_outdated_hint
import me.him188.ani.app.ui.lang.touch_phone_local_network_denied
import me.him188.ani.app.ui.lang.touch_phone_remote_unreachable_short
import me.him188.ani.app.ui.lang.touch_phone_tv_add
import me.him188.ani.app.ui.lang.touch_phone_tv_current
import me.him188.ani.app.ui.lang.touch_phone_tv_forget
import me.him188.ani.app.ui.lang.touch_phone_tv_in_use
import me.him188.ani.app.ui.lang.touch_phone_tv_known
import me.him188.ani.app.ui.lang.touch_phone_tv_sync
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_only
import me.him188.ani.app.ui.lang.touch_tv_notices_title
import me.him188.ani.app.ui.lang.touch_tv_sync_conflicts_title
import me.him188.ani.app.ui.lang.tv_remote_address_copied
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Language
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.lang.touch_phone_web_console
import me.him188.ani.app.ui.lang.touch_phone_web_console_summary
import me.him188.ani.app.ui.lang.touch_tv_launch_qr

/**
 * 「电视」面板 (手机上从底下升起, 平板上居中): 头像旁边的「电视」([TouchTvPanel])、常驻条按住出的菜单、详情页与播放器的投屏按钮、动作面板里「播放到电视」那一行打开它。
 * 见 docs/contributing/code/tv-remote.md「连接」, 从上往下:
 * - 标题行右边「反馈」: 写这台电视的反馈 (见 [TouchTvPanelTitle]);
 * - 当前电视: 电视报的名字、这会儿连不连得上 (打开面板、换了电视时读一次), 名字右边「打开 Izuko」
 *   (电视上没在显示 Izuko 时切过去, 三态同网页控制台; 在显示时变灰);
 * - 电视的通知: 最近几条与「全部通知」, 点一条在这个面板里翻到它的说明 (见 TouchTvPanelNotices.kt);
 * - 「播放到电视」开关 (打开时顺手开电视上的「从手机打开 Izuko」, 见 TvRemoteLink.followFront)、Web 控制台、与其他设备同步 (点开在这个面板里选同步哪几项, 见 [TouchTvSyncPage]; 没连着电视、但有别的设备能同步时只有这一行)、断开;
 *   选过「电视上的二维码仍在显示」以后怎么办 (自动关闭 / 保持显示, 见 TouchPhoneLaunchQrBanner) 的多一行, 在这里改回来;
 * - 绑定过的设备 ([TvRemoteLink.known], 最近用过的在前): 点一台电视或平板换过去, 垃圾桶删掉; 只能同步的 iPhone、iPad 写着同步到哪一步了; 附近还没绑定的;
 * - 「扫码添加电视」: 同动作面板里的连接页 (扫码或输入控制台地址), 连上的那台排到最前并成为当前电视.
 *
 * 长按当前电视那张卡或绑定过的一台, 复制它的控制台地址 (完整的 `http://IP:端口/token/`, 能直接在浏览器里打开或贴进连接页).
 *
 * @param noticeKey 打开就翻到电视的这一条通知 (点了横幅)
 */
@Composable
internal fun TouchPhoneTvPage(onDismiss: () -> Unit, noticeKey: String? = null) {
    // 翻到的那几页, 最后一个是眼前的; 空 = 面板第一页
    var pages by remember(noticeKey) { mutableStateOf<List<TvPanelPage>>(listOfNotNull(noticeKey?.let(TvPanelPage::Notice))) }
    val back = { pages = pages.dropLast(1) }
    val rootScroll = rememberScrollState()
    val listScroll = rememberScrollState()
    val navigator = LocalNavigator.current
    val leaveTo = { navigate: (AniNavigator) -> Unit ->
        onDismiss()
        navigate(navigator)
    }
    val openConsole = { page: String? -> leaveTo { it.navigate(NavRoutes.TvWebConsole(page)) } }
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    // 「与其他设备同步」那一页此刻勾着的: 每次从第一页点开重新照存着的来 (见 TvSyncItems.choiceToStartWith)
    val syncItems = remember { GlobalKoin.get<TvSyncItems>() }
    var syncChosen by remember { mutableStateOf<Set<TvSyncItem>?>(null) }
    val scope = rememberCoroutineScope()
    // 选完最后一处就没有不一致了, 那一页收起时标题里还写着那台的名字
    val sync = remember { GlobalKoin.get<TvRemoteSync>() }
    LaunchedEffect(sync) { sync.recheckLogins() }
    var conflictsWith by remember { mutableStateOf("") }
    LaunchedEffect(sync) { sync.itemsState.collect { state -> state.conflictsWith?.let { conflictsWith = link.nameOf(it) } } }
    val notices = remember { GlobalKoin.get<TvRemoteNotices>() }
    val openNotice = { key: String ->
        val consolePage = notices.consolePageOf(key)
        if (consolePage != null) openConsole(consolePage) else pages = pages + TvPanelPage.Notice(key)
    }
    // 配色同账户面板 (分组列表: 浅色下 #F2F2F7 底加白色分组, 见 TouchGroupedTheme): 从哪一处打开都是同一个样子
    TvDetailsTheme {
        TouchGroupedTheme {
            // 从底下升起的面板 (手机上 AniCenteredPanelDialog 画成底部面板), 同常见的投屏面板
            AniCenteredPanelDialog(
                onDismissRequest = onDismiss,
                title = {
                    TouchTvPanelTitle(
                        onBack = back.takeIf { pages.isNotEmpty() },
                        title = when (pages.lastOrNull()) {
                            TvPanelPage.Sync -> stringResource(Lang.touch_phone_tv_sync)
                            TvPanelPage.SyncConflicts -> stringResource(Lang.touch_tv_sync_conflicts_title, conflictsWith)
                            else -> stringResource(Lang.touch_tv_notices_title)
                        },
                        onFeedback = { openConsole(TV_CONSOLE_FEEDBACK_PAGE) }.takeIf { target != null },
                    )
                },
                // 几页一样高 (手机上占满到状态栏下面, 平板上撑到居中面板的最高): 翻到一条短的说明时面板不跟着变矮
                phoneCoversPage = true,
                // 列着通知与几台电视, 常常要滚
                phoneContentToEdge = true,
            ) {
                val bottom = LocalAniPanelBottomPadding.current
                AniPanelInnerBackHandler(enabled = pages.isNotEmpty(), onBack = back)
                TouchPanelPages(pages, depthOf = { it.size }) { shown -> when (val page = shown.lastOrNull()) {
                    null -> Column(Modifier.fillMaxHeight().verticalScroll(rootScroll, flingBehavior = tvTouchFlingBehavior()).padding(bottom = bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        TouchPhoneTvPanelContent(
                            onConsole = { openConsole(null) },
                            onNotice = openNotice,
                            onNotices = { pages = pages + TvPanelPage.Notices },
                            onSync = {
                                scope.launch {
                                    syncChosen = syncItems.choiceToStartWith()
                                    if (pages.isEmpty()) pages = listOf(TvPanelPage.Sync)
                                }
                            },
                        )
                    }

                    TvPanelPage.Sync -> TouchTvSyncPage(
                        chosen = syncChosen,
                        onChange = { syncChosen = it },
                        bottomPadding = bottom,
                        onConflicts = { pages = pages + TvPanelPage.SyncConflicts },
                    )

                    TvPanelPage.SyncConflicts -> TouchTvSyncConflictsPage(
                        bottomPadding = bottom,
                        // 收起的那一下还在画着这一页: 只翻回一次
                        onDone = { if (pages.lastOrNull() == TvPanelPage.SyncConflicts) back() },
                    )

                    TvPanelPage.Notices -> Column(Modifier.fillMaxHeight().verticalScroll(listScroll, flingBehavior = tvTouchFlingBehavior()).padding(bottom = bottom)) {
                        TouchTvNoticeList(onOpen = openNotice)
                    }

                    is TvPanelPage.Notice -> Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = bottom)) {
                        TouchTvNoticeDetail(page.key, onConsole = openConsole, onNavigate = leaveTo, onDone = back)
                    }
                } }
            }
        }
    }
}

/** 面板里翻到的一页 */
private sealed interface TvPanelPage {
    data object Notices : TvPanelPage
    data object Sync : TvPanelPage
    data object SyncConflicts : TvPanelPage
    data class Notice(val key: String) : TvPanelPage
}

/** 「电视」面板的第一页 (见 [TouchPhoneTvPage]) */
@Composable
private fun TouchPhoneTvPanelContent(onConsole: () -> Unit, onNotice: (key: String) -> Unit, onNotices: () -> Unit, onSync: () -> Unit) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    val known by link.known.collectAsState()
    val launchQrMode by link.launchQrMode.collectAsState()
    val scope = rememberCoroutineScope()
    // 当前这台连不连得上: null = 正在读
    var reachable by remember { mutableStateOf<Boolean?>(null) }
    val copyAddress = rememberCopyConsoleAddress()
    val appState = rememberTvAppState()
    val front = rememberTouchPhoneTvFront()
    // 系统拦着连局域网 (iPhone「本地网络」权限被拒): 连不上时改说去设置里打开
    val localNetworkDenied by link.localNetworkDenied.collectAsState()
    val currentRoot = target?.root
    // 连得上但电视上的 Izuko 太旧, 遥控不了
    val outdated = currentRoot?.let { root -> remember(root) { link.console(root).outdated }.collectAsState().value } == true
    LaunchedEffect(currentRoot) {
        reachable = null
        val root = currentRoot ?: return@LaunchedEffect
        suspend fun check() {
            val snapshot = link.console(root).player(previous = null)
            reachable = snapshot != null
            // 顺手记上电视此刻报的名字 (在电视上改过名的)
            (snapshot?.content?.get("device") as? JsonPrimitive)?.contentOrNull?.let { link.updateName(root, it) }
        }
        check()
        // 在设置里打开「本地网络」回来 (电视一回话就清掉被拒): 再读一次
        link.localNetworkDenied.drop(1).filter { !it }.collect { check() }
    }

    val t = target
    SectionLabel(stringResource(Lang.touch_phone_tv_current))
    val current = known.firstOrNull { it.root == t?.root }
    Group {
        if (t == null) {
            Text(
                stringResource(Lang.touch_phone_remote_not_connected),
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val host = current?.host ?: t.root
            Row(
                Modifier.fillMaxWidth()
                    .pointerInput(t.root) { detectTapGestures(onLongPress = { copyAddress(t.root) }) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        current?.name?.ifBlank { null } ?: host,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when {
                            reachable == null -> stringResource(Lang.touch_phone_remote_checking, host)
                            reachable == false && localNetworkDenied -> stringResource(Lang.touch_phone_local_network_denied)
                            reachable == false -> stringResource(Lang.touch_phone_remote_unreachable_short, host)
                            outdated -> stringResource(Lang.touch_phone_remote_tv_outdated)
                            else -> stringResource(Lang.touch_phone_remote_connected, host)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (reachable == false || outdated) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // 电视上没在显示 Izuko 时点了切过去 (三态同网页控制台), 在显示时变灰
                if (reachable == true && !outdated) TouchPhoneTvFrontButton(appState, front)
                if (reachable == false && localNetworkDenied) LocalNetworkSettingsButton()
            }
            // 电视太旧: 让先更新电视; 电视上没在显示 Izuko: 那句说明 (同动作面板那一行)
            val hint = when {
                reachable == true && outdated -> stringResource(Lang.touch_phone_remote_tv_outdated_hint)
                appState?.away == true -> tvAwayText(appState)
                else -> null
            }
            if (hint != null) {
                Text(
                    hint,
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // 断开、没读到时没有这一段
    TouchTvNoticesSection(onOpen = onNotice, onAll = onNotices)

    if (t != null) Group {
        Row(
            Modifier.fillMaxWidth().heightIn(min = SINGLE_LINE_ROW).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Cast, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(Lang.touch_phone_remote_title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            TouchSwitch(checked = t.enabled, onCheckedChange = { enabled -> scope.launch { link.setEnabled(enabled) } })
        }
        Divider()
        // 在应用里打开这台电视的 Web 控制台 (见 TouchPhoneWebConsolePage)
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onConsole).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(Lang.touch_phone_web_console), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(Lang.touch_phone_web_console_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Divider()
        // 与电视同步: 到哪一步了、没同步的原因、「同步」; 点开选同步哪几项 (见 TouchPhoneTvSyncRow)
        TouchPhoneTvSyncRow(onOpen = onSync)
        if (launchQrMode != TvLaunchQrMode.Ask) {
            Divider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = SINGLE_LINE_ROW).padding(start = 16.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(Lang.touch_tv_launch_qr), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                TvLaunchQrModeChooser(launchQrMode) { picked -> scope.launch { link.setLaunchQrMode(picked) } }
            }
        }
        Divider()
        TextButton(onClick = { scope.launch { link.disconnect() } }, Modifier.padding(horizontal = 4.dp)) {
            Text(stringResource(Lang.touch_phone_remote_disconnect), color = MaterialTheme.colorScheme.error)
        }
    }

    // 没连着电视: 配对过别的设备, 或别的设备来同步过, 照样看得到同步到哪一步、改勾选
    val syncChosen by remember { GlobalKoin.get<TvSyncItems>().chosen }.collectAsState()
    if (t == null && (known.isNotEmpty() || syncChosen != null)) Group { TouchPhoneTvSyncRow(onOpen = onSync) }

    TouchPhoneKnownDevices(link, known, t?.root)

    // 局域网里找到的、还没绑定的设备: 点了输它显示的配对码就连上 (见 TouchPhoneNearbyTvs)
    TouchPhoneNearbyTvs(link, known)

    TouchPhoneAddDevice(link)
}

/** 「连接过的设备」一段 (没有时不画): 点一台电视或平板换过去, 垃圾桶删掉. @param inUse 正在用的那台的控制台地址 */
@Composable
internal fun TouchPhoneKnownDevices(link: TvRemoteLink, known: List<KnownTv>, inUse: String?) {
    if (known.isEmpty()) return
    val scope = rememberCoroutineScope()
    val copyAddress = rememberCopyConsoleAddress()
    val statuses by remember { GlobalKoin.get<TvRemoteSync>().devices }.collectAsState()
    SectionLabel(stringResource(Lang.touch_phone_tv_known))
    Group {
        known.forEachIndexed { index, tv ->
            if (index > 0) Divider()
            if (tv.syncOnly) {
                SyncOnlyDeviceRow(tv, statuses[tv.root] ?: TvSyncStatus.Idle, onForget = { scope.launch { link.forget(tv.root) } })
                return@forEachIndexed
            }
            KnownTvRow(
                tv,
                inUse = tv.root == inUse,
                onClick = { if (tv.root != inUse) scope.launch { link.switchTo(tv.root) } },
                onForget = { scope.launch { link.forget(tv.root) } },
                onLongClick = { copyAddress(tv.root) },
            )
        }
    }
}

/** 「扫码添加电视」 */
@Composable
internal fun TouchPhoneAddDevice(link: TvRemoteLink) {
    var adding by remember { mutableStateOf(false) }
    FilledTonalButton(onClick = { adding = true }, Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, Modifier.padding(end = 8.dp))
        Text(stringResource(Lang.touch_phone_tv_add))
    }
    if (adding) TouchPhoneRemoteConnectDialog(link, onDismiss = { adding = false })
}

/** 绑定过的一台: 名字 (没报名字的写地址) 与地址, 正在用的那台带勾; 点了换过去, 长按复制控制台地址, 垃圾桶删掉. */
@Composable
private fun KnownTvRow(tv: KnownTv, inUse: Boolean, onClick: () -> Unit, onForget: () -> Unit, onLongClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = SINGLE_LINE_ROW)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 16.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tv.name.ifBlank { tv.host }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // 第二行: 有名字时写地址 (没名字时第一行就是地址, 不重复), 正在用的那台再写「正在使用」
            val detail = listOfNotNull(
                tv.host.takeIf { tv.name.isNotBlank() },
                if (inUse) stringResource(Lang.touch_phone_tv_in_use) else null,
            ).joinToString(" · ")
            if (detail.isNotEmpty()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (inUse) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (inUse) Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        IconButton(onClick = onForget) {
            Icon(Icons.Rounded.Delete, contentDescription = stringResource(Lang.touch_phone_tv_forget))
        }
    }
}

/** 配对过的一台只能同步的 iPhone 或 iPad: 名字、同步到哪一步了, 垃圾桶删掉; 不能换过去, 也没有控制台地址. */
@Composable
private fun SyncOnlyDeviceRow(tv: KnownTv, status: TvSyncStatus, onForget: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = SINGLE_LINE_ROW).padding(start = 16.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tv.name.ifBlank { tv.host }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${stringResource(Lang.touch_phone_tv_sync_only)} · ${tvSyncStatusText(status, syncOnly = true)}",
                style = MaterialTheme.typography.bodySmall,
                color = if (tvSyncFailed(status, syncOnly = true)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onForget) {
            Icon(Icons.Rounded.Delete, contentDescription = stringResource(Lang.touch_phone_tv_forget))
        }
    }
}

/** 复制控制台地址 (长按时): 震一下, 写进剪贴板, 提示「已复制 Web 控制台地址」(同动作面板里点地址). */
@Composable
private fun rememberCopyConsoleAddress(): (String) -> Unit {
    val clipboard = LocalClipboard.current
    val toaster = LocalToaster.current
    val haptic = LocalHapticFeedback.current
    val copied = stringResource(Lang.tv_remote_address_copied)
    val scope = rememberCoroutineScope()
    return { root ->
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            clipboard.setClipEntryText(root)
            toaster.toast(copied)
        }
    }
}

/** 只有一行字的行至少这么高: 与写着两行字的那些行排在一起不显得挤 */
private val SINGLE_LINE_ROW = 56.dp

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text,
        Modifier.padding(start = 4.dp, top = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun Group(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
internal fun Divider() {
    HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}
