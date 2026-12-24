/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.navigation.BackHandlerWithGesture
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.menuHeightCap
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.media_selector_load_failed
import me.him188.ani.app.ui.lang.media_selector_manual_captcha_unsupported
import me.him188.ani.app.ui.lang.media_selector_manual_channels
import me.him188.ani.app.ui.lang.media_selector_manual_default_channel
import me.him188.ani.app.ui.lang.media_selector_manual_episodes_count
import me.him188.ani.app.ui.lang.media_selector_manual_no_result
import me.him188.ani.app.ui.lang.media_selector_manual_no_sources
import me.him188.ani.app.ui.lang.media_selector_manual_remember_selection
import me.him188.ani.app.ui.lang.media_selector_manual_result_count
import me.him188.ani.app.ui.lang.media_selector_retry
import me.him188.ani.app.ui.lang.media_selector_search_hint
import me.him188.ani.app.ui.lang.media_selector_sources
import me.him188.ani.app.ui.lang.tv_source_manual
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowsePresentation
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowseSource
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowseState
import me.him188.ani.app.ui.mediaselect.manual.ManualLoadState
import me.him188.ani.app.ui.subject.details.layout.TV_PAD_EPISODE_NUMBER_MIN_WIDTH
import me.him188.ani.app.ui.subject.details.sections.focusEpisodeCardColors
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subject.episode.tv.remote.rememberTvRemoteManualBrowse
import me.him188.ani.datasources.api.source.BrowseChannel
import me.him188.ani.datasources.api.source.BrowseSubject
import org.jetbrains.compose.resources.stringResource

/**
 * 手动查找 ([TabletSidePanel.MANUAL_SEARCH], 数据源面板「手动查找」推进的一层): [TabletManualBrowse], 用播放页那一份状态
 * ([EpisodeViewModel.manualBrowseState], 同电视选源面板的「手动查找」), 关了再开还停在原来的源、词与条目.
 *
 * 栏顶 ← 回数据源, ✕ 收起整个面板. 打开的条目 (线路与剧集那一页) 有自己的 ←, 系统返回也先退它 ([TabletPlayerState.innerBack]:
 * 播放页的返回键在骨架根上先被平板这一层收走, 到不了页面里的 BackHandler).
 * 点一集就换成它播; 之后收不收面板跟设置「选择数据源后自动关闭」(同电视).
 */
@Composable
internal fun TabletManualSearchPanel(vm: EpisodeViewModel, tablet: TabletPlayerState) {
    val manual = rememberTvRemoteManualBrowse(vm) ?: vm.manualBrowseState // 遥控模式: 数据源是电视的
    DisposableEffect(manual, tablet) {
        tablet.innerBack = {
            val opened = manual.presentationFlow.value.openedSubject != null
            if (opened) manual.closeSubject()
            opened
        }
        onDispose { tablet.innerBack = null }
    }
    TabletManualBrowse(
        manual,
        header = { title, subtitle, onBack, scrolled ->
            TabletPanelHeader(title, onClose = { tablet.closeShown() }, onBack = onBack, subtitle = subtitle, scrolled = scrolled)
        },
        onBack = { tablet.pop() },
        onPlayed = { if (vm.videoScaffoldConfig.hideSelectorOnSelect) tablet.closeShown() },
        modifier = Modifier.fillMaxSize(),
    )
}

/** 手动查找页的栏顶: 标题、副标题 (打开的条目写它在哪个源)、← 、下面的内容滚上去没有. 由宿主画 (播放页侧栏 / 缓存页弹窗各有各的栏顶). */
internal typealias TabletManualBrowseHeader = @Composable (title: String, subtitle: String?, onBack: () -> Unit, scrolled: Boolean) -> Unit

/**
 * 平板的手动查找页 (播放页侧栏与缓存页选源共用), 状态是上游的 [ManualBrowseState], 界面全用平板面板那一套 (玻璃底的柔和胶囊、卡片、集号格, 强调色只换字色),
 * 不嵌上游的手动查找页: 上游那几样 (描边下拉框、实底搜索框、描边集号按钮、实底选中行) 压在模糊底上与平板别的面板不是一个样子.
 *
 * 两页, 按有没有打开的条目 ([ManualBrowsePresentation.openedSubject]) 切换:
 * - 查找: 栏顶「手动查找」(← = [onBack]) → 「数据源」下拉 (写着当前的源, 点开竖着列能浏览的源; 源常有三四十个, 铺成胶囊会把搜索框挤到屏外,
 *   同上游用下拉) → 搜索框 → 结果 (查找中 / 失败可重试 / 没有结果 / 「共 N 条结果」+ 一张卡片里一行一个条目).
 * - 条目: 栏顶条目名 + 源名 (← 退回结果, 系统返回同) → 「线路」胶囊 (只有一条没名字的线路时不出, 同上游) → 「剧集 N 项」与「记住选择」→ 集号格 (同选集面板的集号格, 当前这一集的那一格是强调色).
 * 打开时与换源、当前集就绪时照上游调 [ManualBrowseState.searchIfNeeded]. 点一集直接播 ([ManualBrowseState.play]), 播上了调 [onPlayed], 播不了提示一句.
 *
 * @param showRememberSelection 缓存页不写浏览记忆, 不放「记住选择」(同上游).
 */
@Composable
internal fun TabletManualBrowse(
    state: ManualBrowseState,
    header: TabletManualBrowseHeader,
    onBack: () -> Unit,
    onPlayed: () -> Unit,
    modifier: Modifier = Modifier,
    showRememberSelection: Boolean = true,
) {
    val presentation by state.presentationFlow.collectAsStateWithLifecycle()
    LaunchedEffect(state, presentation.selectedSourceId, presentation.target?.subjectName) {
        state.searchIfNeeded()
    }
    val opened = presentation.openedSubject
    // 缓存页的弹窗里返回键走到这里 (播放页另由 TabletPlayerState.innerBack 先收)
    BackHandlerWithGesture(enabled = opened != null, onBack = state::closeSubject)

    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val currentOnPlayed by rememberUpdatedState(onPlayed)
    val loadFailed = stringResource(Lang.media_selector_load_failed)
    val play: (Int) -> Unit = { index ->
        scope.launch {
            when (state.play(index)) {
                true -> currentOnPlayed()
                false -> toaster.toast(loadFailed)
                null -> Unit // 上一次点的还在进行
            }
        }
    }

    val grid = rememberLazyGridState()
    Column(modifier) {
        if (opened == null) {
            header(stringResource(Lang.tv_source_manual), null, onBack, grid.canScrollBackward)
        } else {
            header(opened.name, presentation.selectedSource?.info?.displayName, state::closeSubject, grid.canScrollBackward)
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(TV_PAD_EPISODE_NUMBER_MIN_WIDTH),
            state = grid,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            flingBehavior = tvTouchFlingBehavior(),
        ) {
            if (opened == null) {
                searchPage(state, presentation)
            } else {
                subjectPage(state, presentation, showRememberSelection, play)
            }
        }
    }
}

private fun LazyGridScope.fullLine(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

private fun LazyGridScope.searchPage(state: ManualBrowseState, presentation: ManualBrowsePresentation) {
    fullLine("sources") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TabletManualLabel(stringResource(Lang.media_selector_sources))
            if (presentation.sources.isEmpty() && !presentation.isPlaceholder) {
                Text(
                    stringResource(Lang.media_selector_manual_no_sources),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                TabletManualSourcePicker(presentation.sources, presentation.selectedSource, onSelect = state::selectSource)
            }
        }
    }
    fullLine("search") {
        TabletManualSearchField(presentation.keyword, onKeywordChange = state::setKeyword, onSearch = state::search)
    }
    when (val results = presentation.results) {
        ManualLoadState.Idle -> Unit
        ManualLoadState.Loading -> fullLine("loading") { TabletManualLoading() }
        is ManualLoadState.Failed -> fullLine("failed") { TabletManualFailed(results, onRetry = state::retry) }
        is ManualLoadState.Success -> {
            fullLine("count") {
                TabletManualLabel(
                    stringResource(Lang.media_selector_manual_result_count, results.value.size),
                    Modifier.padding(top = 6.dp),
                )
            }
            if (results.value.isEmpty()) {
                fullLine("empty") { TabletManualNote(stringResource(Lang.media_selector_manual_no_result)) }
            } else {
                fullLine("results") { TabletManualResults(results.value, onOpen = state::openSubject) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun LazyGridScope.subjectPage(
    state: ManualBrowseState,
    presentation: ManualBrowsePresentation,
    showRememberSelection: Boolean,
    play: (Int) -> Unit,
) {
    when (val channels = presentation.channels) {
        ManualLoadState.Idle -> Unit
        ManualLoadState.Loading -> fullLine("loading") { TabletManualLoading() }
        is ManualLoadState.Failed -> fullLine("failed") { TabletManualFailed(channels, onRetry = state::retry) }
        is ManualLoadState.Success -> {
            // 只有一条没有名字的线路: 站点没有线路这回事, 不出这一行 (同上游)
            if (!(channels.value.size == 1 && channels.value.single().name == null)) {
                fullLine("channels") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TabletManualLabel(stringResource(Lang.media_selector_manual_channels))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            channels.value.forEachIndexed { index, channel ->
                                TabletSoftChip(
                                    channel.tabletLabel(),
                                    selected = index == presentation.selectedChannelIndex,
                                    onClick = { state.selectChannel(index) },
                                )
                            }
                        }
                    }
                }
            }
            val episodes = presentation.selectedChannel?.episodes.orEmpty()
            fullLine("episodes-header") {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TabletManualLabel(stringResource(Lang.media_selector_manual_episodes_count, episodes.size), Modifier.weight(1f))
                    if (showRememberSelection) {
                        Row(
                            Modifier.clip(CircleShape)
                                .toggleable(presentation.rememberSelection, role = Role.Switch, onValueChange = state::setRememberSelection)
                                .padding(start = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(Lang.media_selector_manual_remember_selection),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Switch(
                                checked = presentation.rememberSelection,
                                onCheckedChange = null,
                                colors = SwitchDefaults.colors(checkedTrackColor = tabletAccent),
                            )
                        }
                    }
                }
            }
            itemsIndexed(episodes, key = { index, _ -> "episode:$index" }) { index, episode ->
                TabletManualEpisodeCell(episode.name, selected = index == presentation.selectedEpisodeIndex, onClick = { play(index) })
            }
        }
    }
}

/** 分组的小标题 (同数据源面板的「数据源」). */
@Composable
private fun TabletManualLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TabletManualNote(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(vertical = 24.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun TabletManualSourceIcon(source: ManualBrowseSource) {
    val url = source.info.iconUrl
    if (url != null) AsyncImage(url, contentDescription = null, Modifier.size(18.dp).clip(RoundedCornerShape(3.dp)))
}

/**
 * 选源: 浅底圆角格 (同数据源面板的筛选下拉) 写着当前的源 (图标 + 名字) 与 ⌄, 点开竖着列能浏览的源, 当前的打勾、字换强调色; 选了换源并按当前词搜.
 */
@Composable
private fun TabletManualSourcePicker(sources: List<ManualBrowseSource>, selected: ManualBrowseSource?, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(glassContainerColor())
                .clickable(enabled = sources.isNotEmpty()) { expanded = true }
                .padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (selected != null) TabletManualSourceIcon(selected)
            Text(
                selected?.info?.displayName.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, Modifier.size(20.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.menuHeightCap()) {
            for (source in sources) {
                val current = source.instanceId == selected?.instanceId
                DropdownMenuItem(
                    text = {
                        Text(
                            source.info.displayName,
                            color = if (current) tabletAccent else Color.Unspecified,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = { Box(Modifier.size(18.dp)) { TabletManualSourceIcon(source) } },
                    trailingIcon = if (current) {
                        { Icon(Icons.Rounded.Check, contentDescription = null, tint = tabletAccent) }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        if (!current) onSelect(source.instanceId)
                    },
                )
            }
        }
    }
}

/** 搜索框: 玻璃底圆头, 同柔和胶囊; 输入法的「搜索」= 按这个词搜. */
@Composable
private fun TabletManualSearchField(keyword: String, onKeywordChange: (String) -> Unit, onSearch: () -> Unit) {
    val content = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(glassContainerColor()).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (keyword.isEmpty()) {
                Text(
                    stringResource(Lang.media_selector_search_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            BasicTextField(
                value = keyword,
                onValueChange = { onKeywordChange(it.trim('\n')) },
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = content),
                cursorBrush = SolidColor(tabletAccent),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            )
        }
    }
}

/** 搜到的条目: 一张玻璃卡片里一行一个 (名字 + ›), 行间细线. */
@Composable
private fun TabletManualResults(subjects: List<BrowseSubject>, onOpen: (BrowseSubject) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(glassContainerColor())) {
        subjects.forEachIndexed { index, subject ->
            if (index > 0) TabletHairline(Modifier.padding(horizontal = 16.dp))
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onOpen(subject) }.padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    subject.name,
                    Modifier.weight(1f).padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TabletManualLoading() {
    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(28.dp), color = tabletAccent)
    }
}

/** 查不了: 一句为什么 + 「重试」(要网页验证时没有重试, 同上游). */
@Composable
private fun TabletManualFailed(failed: ManualLoadState.Failed, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(if (failed.captchaUnsupported) Lang.media_selector_manual_captcha_unsupported else Lang.media_selector_load_failed),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        if (!failed.captchaUnsupported) {
            TabletSourceTextAction(Icons.Rounded.Refresh, stringResource(Lang.media_selector_retry), onRetry)
        }
    }
}

/** 集号格: 样子同选集面板的集号格 (玻璃底、圆角 12、高 52), 当前这一集的那一格同选集面板里正在播的那一格. */
@Composable
private fun TabletManualEpisodeCell(name: String, selected: Boolean, onClick: () -> Unit) {
    val colors = focusEpisodeCardColors(isPlaying = selected, isWatched = false, monochrome = false, glass = true)
    Box(
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp)).background(colors.container).clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name,
            style = MaterialTheme.typography.titleSmall,
            color = colors.sort,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BrowseChannel.tabletLabel(): String = label ?: name ?: stringResource(Lang.media_selector_manual_default_channel)
