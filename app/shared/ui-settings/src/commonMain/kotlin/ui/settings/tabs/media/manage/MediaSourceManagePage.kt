/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveRegistry
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderAccess
import me.him188.ani.app.domain.mediasource.codec.MediaSourceCodecManager
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscription
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.ui.adaptive.AniTopAppBar
import me.him188.ani.app.ui.adaptive.AniTopAppBarDefaults
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.navigation.BackHandlerWithGesture
import me.him188.ani.app.ui.foundation.setClipEntryText
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarInset
import me.him188.ani.app.ui.foundation.tv.TouchTopBarAction
import me.him188.ani.app.ui.foundation.tv.TouchTopBarActions
import me.him188.ani.app.ui.foundation.widgets.BackNavigationIconButton
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.menuHeightCap
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_source_add
import me.him188.ani.app.ui.lang.settings_media_source_cancel
import me.him188.ani.app.ui.lang.settings_media_source_done
import me.him188.ani.app.ui.lang.settings_media_source_more
import me.him188.ani.app.ui.lang.settings_media_source_select_all
import me.him188.ani.app.ui.lang.settings_media_source_deselect_all
import me.him188.ani.app.ui.lang.settings_media_source_selected_count
import me.him188.ani.app.ui.lang.settings_media_source_stop_test
import me.him188.ani.app.ui.lang.settings_media_source_subscription_add_dialog
import me.him188.ani.app.ui.lang.settings_media_source_subscription_copied
import me.him188.ani.app.ui.lang.settings_media_source_subscription_delete_description
import me.him188.ani.app.ui.lang.settings_media_source_subscription_enable_all
import me.him188.ani.app.ui.lang.settings_media_source_subscription_export_all
import me.him188.ani.app.ui.lang.settings_tab_media_source
import me.him188.ani.app.ui.lang.source_manage_add_local_folder
import me.him188.ani.app.ui.lang.source_manage_delete_confirm
import me.him188.ani.app.ui.lang.source_manage_delete_many_confirm
import me.him188.ani.app.ui.lang.source_manage_delete_none
import me.him188.ani.app.ui.lang.source_manage_delete_skipped
import me.him188.ani.app.ui.lang.source_manage_disable_all
import me.him188.ani.app.ui.lang.source_manage_export_none
import me.him188.ani.app.ui.lang.source_manage_exported
import me.him188.ani.app.ui.lang.source_manage_reorder
import me.him188.ani.app.ui.lang.source_manage_select
import me.him188.ani.app.ui.lang.source_manage_tab_drives
import me.him188.ani.app.ui.lang.source_manage_tab_list
import me.him188.ani.app.ui.lang.source_manage_tab_local
import me.him188.ani.app.ui.lang.source_manage_tab_subscriptions
import me.him188.ani.app.ui.lang.source_manage_test_all
import me.him188.ani.app.ui.lang.tv_settings_drive_webdav_add
import me.him188.ani.app.ui.settings.SettingsViewModel
import me.him188.ani.app.ui.settings.tabs.media.source.EditMediaSourceDialog
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourcePresentation
import me.him188.ani.app.ui.settings.tabs.media.source.SourceDeepTestDialog
import me.him188.ani.app.ui.settings.tabs.media.source.openMediaSourceConfiguration
import org.jetbrains.compose.resources.stringResource

/** 数据源管理的几页 */
enum class MediaSourceManageTab { LIST, SUBSCRIPTIONS, DRIVES, LOCAL }

/** 打开设置的「数据源管理」里的 [tab] 这一页. 电视版的数据源设置不分页, 只打开那一类. */
fun AniNavigator.navigateMediaSourceManage(tab: MediaSourceManageTab) {
    requestedTab = tab
    navigateSettings(SettingsTab.MEDIA_SOURCE)
}

/** 下一次打开时先看哪一页 ([navigateMediaSourceManage] 写, 页面第一次组合时取走) */
private var requestedTab: MediaSourceManageTab? = null

/**
 * 触屏设置的「数据源管理」: 顶上分段换「列表」「订阅」「网盘」「本地」四页, 「+」加的是这一页的东西.
 * 电视上的同一类见 TvSettingsEntriesSources, 要打字的那些在 Web 控制台的数据源标签里 (分页同这里).
 *
 * @param wide 两栏设置页的右栏: 顶上只有分段与按钮 (左栏已经写着「数据源管理」); 不然顶上是返回与标题, 分段在下面一行
 * @param paneColor 这一栏的底色
 * @param onBack 窄屏左上角的返回
 */
@Composable
fun MediaSourceManagePage(
    vm: SettingsViewModel,
    wide: Boolean,
    paneColor: Color,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val navigator = LocalNavigator.current
    val clipboard = LocalClipboard.current
    val toaster = LocalToaster.current
    val manager = remember { GlobalKoin.get<MediaSourceManager>() }
    val registry = remember { GlobalKoin.get<CloudDriveRegistry>() }
    val settings = remember { GlobalKoin.get<SettingsRepository>() }
    val localFolders = remember { GlobalKoin.getOrNull<LocalFolderAccess>() }
    val operations = remember(vm) { SourceOperations(manager, GlobalKoin.get<MediaSourceCodecManager>(), registry, vm.backgroundScope) }
    val tests = remember { SourceTestRunner(scope) }
    val singleTest = remember { SourceTestRunner(scope) }

    val subscriptionState = vm.mediaSourceSubscriptionGroupState
    val groupState = vm.mediaSourceGroupState
    val editState = vm.editMediaSourceState
    val presentations = groupState.mediaSources
    val subscriptions = subscriptionState.subscriptions
    val sources = remember(presentations, subscriptions) {
        val names = subscriptions.associate { it.subscriptionId to it.shortName }
        presentations.map { it.toManagedSource(names) }
    }
    val byId = remember(presentations) { presentations.associateBy { it.instanceId } }

    var tab by rememberSaveable { mutableStateOf(requestedTab?.also { requestedTab = null } ?: MediaSourceManageTab.LIST) }
    val list = rememberSourceListState()
    var openedSubscription by rememberSaveable { mutableStateOf<String?>(null) }
    var openedSource by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf<SourceAdding?>(null) }
    var deepTesting by remember { mutableStateOf<MediaSourcePresentation?>(null) }
    var deleting by remember { mutableStateOf<List<ManagedSource>?>(null) }
    var deletingSubscription by remember { mutableStateOf<MediaSourceSubscription?>(null) }

    val subscription = openedSubscription?.takeIf { tab == MediaSourceManageTab.SUBSCRIPTIONS }?.let(subscriptionState::findSubscription)
    val visible = sources.filterSources(list.filter, list.query, list.subscriptionId)
    val selected = list.selected?.let { ids -> visible.filter { it.id in ids } }
    val restoreOrder by remember(settings) { settings.mediaSelectorSettings.flow.map { it.restoreSubscriptionOrder } }.collectAsStateWithLifecycle(false)

    fun copyText(text: String, toast: suspend () -> String) {
        scope.launch {
            clipboard.setClipEntryText(text)
            toaster.toast(toast())
        }
    }

    fun export(chosen: List<MediaSourcePresentation>) {
        val exportable = chosen.filter(operations::canExport)
        if (exportable.isEmpty()) scope.launch { toaster.toast(getStringOffMain(Lang.source_manage_export_none)) }
        else copyText(operations.export(exportable)) { getStringOffMain(Lang.source_manage_exported, exportable.size) }
    }

    fun delete(chosen: List<ManagedSource>) {
        if (chosen.any { it.subscriptionId == null }) deleting = chosen
        else scope.launch { toaster.toast(getStringOffMain(Lang.source_manage_delete_none)) }
    }

    // 返回先退出多选、调整顺序、订阅详情, 再离开这一类
    BackHandlerWithGesture(enabled = list.selected != null || list.order != null || subscription != null) {
        when {
            list.order != null -> list.order = null
            list.selected != null -> list.stopSelecting()
            else -> openedSubscription = null
        }
    }

    /** 复制一份以后直接打开它的编辑页 */
    fun copyAndEdit(source: MediaSourcePresentation) {
        scope.launch { navigator.navigateEditMediaSource(source.factoryId, operations.copy(source)) }
    }

    val bottomInset = maxOf(
        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding(),
        LocalTouchPhoneBarInset.current,
    )
    val contentPadding = PaddingValues(bottom = bottomInset + if (list.selected != null) SELECTION_BAR_SPACE else 24.dp)

    CompositionLocalProvider(
        // 触屏设置页铺的是底色, 没有 Surface 给文字颜色
        LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        LocalSourceManageBlockColor provides if (wide) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier) {
            when {
                list.order != null -> ManageTopBar(
                    title = { AniTopAppBarDefaults.Title(stringResource(Lang.source_manage_reorder)) },
                    leading = { TextButton(onClick = { list.order = null }) { Text(stringResource(Lang.settings_media_source_cancel)) } },
                ) {
                    TextButton(
                        onClick = {
                            val order = list.order.orEmpty()
                            scope.launch {
                                operations.reorder(order)
                                list.order = null
                            }
                        },
                    ) { Text(stringResource(Lang.settings_media_source_done)) }
                }

                selected != null -> ManageTopBar(
                    title = { AniTopAppBarDefaults.Title(stringResource(Lang.settings_media_source_selected_count, selected.size)) },
                    leading = { TextButton(onClick = list::stopSelecting) { Text(stringResource(Lang.settings_media_source_done)) } },
                ) {
                    val all = visible.isNotEmpty() && selected.size == visible.size
                    TextButton(onClick = { list.setSelected(visible.map { it.id }, !all) }) {
                        Text(stringResource(if (all) Lang.settings_media_source_deselect_all else Lang.settings_media_source_select_all))
                    }
                }

                subscription != null -> ManageTopBar(
                    title = { AniTopAppBarDefaults.Title(subscription.shortName) },
                    leading = { BackNavigationIconButton({ openedSubscription = null }) },
                ) {
                    val own = groupState.mediaSourcesOfSubscription(subscription.subscriptionId)
                    ManageActions(ManageAction.more {
                        item(stringResource(Lang.settings_media_source_subscription_enable_all), own.any { !it.isEnabled }) {
                            operations.setEnabled(own.map { it.instanceId }, true)
                        }
                        item(stringResource(Lang.source_manage_disable_all), own.any { it.isEnabled }) {
                            operations.setEnabled(own.map { it.instanceId }, false)
                        }
                        item(stringResource(Lang.settings_media_source_subscription_export_all), own.isNotEmpty()) {
                            scope.launch {
                                clipboard.setClipEntryText(subscriptionState.exportToString(subscription))
                                toaster.toast(getStringOffMain(Lang.settings_media_source_subscription_copied))
                            }
                        }
                    })
                }

                else -> {
                    val tabs: @Composable (Modifier) -> Unit = { tabsModifier ->
                        SourceManageTabs(
                            listOf(
                                MediaSourceManageTab.LIST to stringResource(Lang.source_manage_tab_list),
                                MediaSourceManageTab.SUBSCRIPTIONS to stringResource(Lang.source_manage_tab_subscriptions),
                                MediaSourceManageTab.DRIVES to stringResource(Lang.source_manage_tab_drives),
                                MediaSourceManageTab.LOCAL to stringResource(Lang.source_manage_tab_local),
                            ),
                            tab,
                            onSelect = { tab = it },
                            tabsModifier,
                        )
                    }
                    ManageTopBar(
                        title = {
                            if (wide) tabs(Modifier.widthIn(max = WIDE_TABS_WIDTH).fillMaxWidth())
                            else AniTopAppBarDefaults.Title(stringResource(Lang.settings_tab_media_source))
                        },
                        leading = { if (!wide) BackNavigationIconButton(onBack) },
                    ) {
                        when (tab) {
                            MediaSourceManageTab.LIST -> ManageActions(
                                ManageAction.add(stringResource(Lang.settings_media_source_add)) { adding = SourceAdding.TEMPLATE },
                                ManageAction.more {
                                    item(stringResource(if (tests.running) Lang.settings_media_source_stop_test else Lang.source_manage_test_all), sources.isNotEmpty()) {
                                        if (tests.running) tests.stop() else tests.test(presentations.map { it.connectionTester })
                                    }
                                    item(stringResource(Lang.source_manage_select), sources.isNotEmpty()) { list.startSelecting() }
                                },
                            )

                            MediaSourceManageTab.SUBSCRIPTIONS ->
                                ManageActions(ManageAction.add(stringResource(Lang.settings_media_source_subscription_add_dialog)) { adding = SourceAdding.SUBSCRIPTION })

                            MediaSourceManageTab.DRIVES ->
                                ManageActions(ManageAction.add(stringResource(Lang.settings_media_source_add)) { adding = SourceAdding.TEMPLATE })

                            MediaSourceManageTab.LOCAL -> if (localFolders == null) {
                                ManageActions(ManageAction.add(stringResource(Lang.tv_settings_drive_webdav_add)) { adding = SourceAdding.WEBDAV })
                            } else ManageActions(
                                ManageAction.add(stringResource(Lang.settings_media_source_add), menu = {
                                    item(stringResource(Lang.source_manage_add_local_folder)) { vm.backgroundScope.launch { addLocalFolder(manager, registry) } }
                                    item(stringResource(Lang.tv_settings_drive_webdav_add)) { adding = SourceAdding.WEBDAV }
                                }),
                            )
                        }
                    }
                    if (!wide) tabs(Modifier.fillMaxWidth().padding(horizontal = SourceManageEdge).padding(bottom = 10.dp))
                }
            }

            Box(Modifier.fillMaxWidth().weight(1f)) {
                val pages = rememberSaveableStateHolder()
                val drives by registry.drives.collectAsState()
                when {
                    list.order != null -> SourceOrderList(sources, list, restoreOrder, paneColor, contentPadding)
                    subscription != null -> SubscriptionDetails(
                        subscription,
                        groupState.mediaSourcesOfSubscription(subscription.subscriptionId),
                        subscriptionState,
                        onShowSources = {
                            list.showSubscription(subscription.subscriptionId)
                            openedSubscription = null
                            tab = MediaSourceManageTab.LIST
                        },
                        onCopyLink = { copyText(subscription.url) { getStringOffMain(Lang.settings_media_source_subscription_copied) } },
                        onDelete = { deletingSubscription = subscription },
                        contentPadding,
                    )

                    else -> pages.SaveableStateProvider(tab.name) {
                        when (tab) {
                            MediaSourceManageTab.LIST -> SourceListTab(
                                sources,
                                list,
                                testerOf = { byId[it]?.connectionTester },
                                onSetEnabled = operations::setEnabled,
                                onOpen = { openedSource = it.id },
                                onReorder = {
                                    list.showAll()
                                    list.order = sources.map { it.id }
                                },
                                contentPadding,
                            )

                            MediaSourceManageTab.SUBSCRIPTIONS -> SubscriptionsTab(
                                subscriptionState,
                                groupState::mediaSourcesOfSubscription,
                                restoreOrder,
                                onRestoreOrder = { on ->
                                    vm.backgroundScope.launch { settings.mediaSelectorSettings.update { copy(restoreSubscriptionOrder = on) } }
                                },
                                onOpen = { openedSubscription = it },
                                onAdd = { adding = SourceAdding.SUBSCRIPTION },
                                contentPadding,
                            )

                            MediaSourceManageTab.DRIVES -> {
                                val states by vm.cloudDriveGroupStates.collectAsStateWithLifecycle()
                                DrivesTab(states.filterNot { it.protocol.isUserAdded }, contentPadding)
                            }

                            MediaSourceManageTab.LOCAL -> LocalSourcesTab(
                                drives.orEmpty().filter { it.protocol.isUserAdded },
                                localFolders,
                                manager,
                                registry,
                                vm.backgroundScope,
                                isEnabled = { drive -> presentations.any { it.belongsTo(drive) && it.isEnabled } },
                                onSetEnabled = { drive, on -> operations.setEnabled(presentations.filter { it.belongsTo(drive) }.map { it.instanceId }, on) },
                                contentPadding,
                            )
                        }
                    }
                }
                if (selected != null) {
                    val chosen = selected.mapNotNull { byId[it.id] }
                    SourceSelectionBar(
                        selected,
                        onSetEnabled = { on -> operations.setEnabled(selected.map { it.id }, on) },
                        onTest = { tests.test(chosen.map { it.connectionTester }) },
                        onExport = { export(chosen) },
                        onDelete = { delete(selected) },
                        Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset + 12.dp),
                    )
                }
            }
        }

        val opened = openedSource?.let { id -> sources.firstOrNull { it.id == id } }
        val presentation = opened?.let { byId[it.id] }
        if (opened != null && presentation != null) {
            val tiers by remember(manager) { manager.mediaSourceTiersFlow() }.collectAsState(null)
            SourceActionsPanel(
                opened,
                presentation.mediaSourceId,
                presentation.connectionTester,
                tiers?.channelTiers?.get(presentation.mediaSourceId).orEmpty().mapValues { it.value.value.toInt() },
                SourceActions(
                    test = { singleTest.test(listOf(presentation.connectionTester)) },
                    deepTest = { deepTesting = presentation },
                    openConfig = { navigator.openMediaSourceConfiguration(presentation, editState) }.takeIf { operations.canConfigure(presentation) },
                    copy = { copyAndEdit(presentation) }.takeIf { operations.canCopy(presentation) },
                    export = { export(listOf(presentation)) }.takeIf { operations.canExport(presentation) },
                    delete = { delete(listOf(opened)) }.takeIf { opened.subscriptionId == null },
                ),
                onSetEnabled = { operations.setEnabled(listOf(opened.id), it) },
                onDismissRequest = { openedSource = null },
            )
        }

        SourceAddDialogs(adding, { adding = it }, groupState, subscriptionState, editState)
        editState.editMediaSourceState?.takeIf { adding == null }?.let { EditMediaSourceDialog(it, onDismissRequest = editState::cancelEdit) }
        deepTesting?.let { SourceDeepTestDialog(it, onDismissRequest = { deepTesting = null }) }
        deleting?.let { chosen ->
            val custom = chosen.filter { it.subscriptionId == null }
            val skipped = chosen.size - custom.size
            SourceManageDeleteDialog(
                text = (custom.singleOrNull()?.let { stringResource(Lang.source_manage_delete_confirm, it.name) }
                    ?: stringResource(Lang.source_manage_delete_many_confirm, custom.size)) +
                    if (skipped > 0) "\n" + stringResource(Lang.source_manage_delete_skipped, skipped) else "",
                onConfirm = {
                    operations.delete(custom.mapNotNull { byId[it.id] })
                    list.stopSelecting()
                },
                onDismissRequest = { deleting = null },
            )
        }
        deletingSubscription?.let {
            SourceManageDeleteDialog(
                text = stringResource(
                    Lang.settings_media_source_subscription_delete_description,
                    groupState.mediaSourcesOfSubscription(it.subscriptionId).size,
                ),
                onConfirm = {
                    openedSubscription = null
                    subscriptionState.delete(it)
                },
                onDismissRequest = { deletingSubscription = null },
            )
        }
    }
}

@Composable
private fun ManageTopBar(title: @Composable () -> Unit, leading: @Composable () -> Unit, actions: @Composable RowScope.() -> Unit) {
    AniTopAppBar(
        title = title,
        navigationIcon = leading,
        actions = actions,
        colors = AniThemeDefaults.topAppBarColors(containerColor = Color.Transparent),
    )
}

/** 顶栏右边的一颗按钮: 点了做 [onClick], 或 (有 [menu] 时) 出菜单 */
private class ManageAction(
    val key: String,
    val icon: ImageVector,
    val label: String,
    val menu: (@Composable ManageMenuScope.() -> Unit)?,
    val onClick: () -> Unit,
) {
    companion object {
        fun add(label: String, menu: (@Composable ManageMenuScope.() -> Unit)? = null, onClick: () -> Unit = {}) =
            ManageAction("add", Icons.Rounded.Add, label, menu, onClick)

        @Composable
        fun more(menu: @Composable ManageMenuScope.() -> Unit) =
            ManageAction("more", Icons.Rounded.MoreVert, stringResource(Lang.settings_media_source_more), menu, onClick = {})
    }
}

/** 顶栏右边的几颗, 一次交给 [TouchTopBarActions] (分几次交时系统顶栏只画最后那一次的); 其中至多一颗有菜单 */
@Composable
private fun RowScope.ManageActions(vararg actions: ManageAction) {
    var menuOpen by remember { mutableStateOf(false) }
    val buttons = actions.map { action ->
        TouchTopBarAction(action.key, action.icon, action.label) { if (action.menu != null) menuOpen = true else action.onClick() }
    }
    TouchTopBarActions(buttons) {
        for (button in buttons) IconButton(button.onClick) { Icon(button.icon, contentDescription = button.label) }
    }
    val menu = actions.firstNotNullOfOrNull { it.menu } ?: return
    Box {
        DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }, Modifier.menuHeightCap()) {
            ManageMenuScope { menuOpen = false }.menu()
        }
    }
}

private class ManageMenuScope(private val close: () -> Unit) {
    @Composable
    fun item(text: String, enabled: Boolean = true, onClick: () -> Unit) {
        DropdownMenuItem(
            text = { Text(text) },
            onClick = {
                close()
                onClick()
            },
            enabled = enabled,
        )
    }
}

/** 宽屏上分段最宽这么多, 右边留给按钮 */
private val WIDE_TABS_WIDTH = 440.dp

/** 多选时列表底部给操作条让出的高度 */
private val SELECTION_BAR_SPACE = 100.dp
