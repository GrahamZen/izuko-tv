/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

// 数据源按候选归类 (同 TabletSourcePanel 的分段)
@file:OptIn(UnsafeOriginalMediaAccess::class)

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.media.selector.MaybeExcludedMedia
import me.him188.ani.app.domain.media.selector.UnsafeOriginalMediaAccess
import me.him188.ani.app.domain.mediasource.clouddrive.cloudDriveLoginRequired
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.media_selector_sources
import me.him188.ani.app.ui.lang.tablet_source_type_drive
import me.him188.ani.app.ui.lang.tablet_source_type_issues
import me.him188.ani.app.ui.lang.tablet_source_type_login
import me.him188.ani.app.ui.lang.tv_source_all
import me.him188.ani.app.ui.lang.tv_source_group_local
import me.him188.ani.app.ui.lang.tv_source_group_online
import me.him188.ani.app.ui.lang.tv_source_kind_bt
import me.him188.ani.app.ui.mediafetch.MediaSourceResultPresentation
import me.him188.ani.app.ui.subject.episode.tv.source.TvSourceRailKeys
import me.him188.ani.app.ui.subject.episode.tv.source.TvSourceType
import me.him188.ani.app.ui.subject.episode.tv.source.tvSourceGroupKey
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import org.jetbrains.compose.resources.stringResource

/*
 * 数据源「类型」一排: 全部 / 本地 / 网盘 / 在线 / BT. 平板的数据源面板、缓存页选源与 Web 控制台的选源 (服务端给每个源写 `sec`) 共用这里的归类.
 * 点一类, 下面的列表只剩这一类, 「数据源」那里再出这一类的源胶囊 (见 [TabletSourceTypePicker]); 打开时停在「全部」, 不出源胶囊.
 * 只有一类 (比如只配了在线源) 时不出这一排, 照旧直接铺开所有源的胶囊.
 */

/**
 * 一个数据源归哪一类: 有候选 ([sample]) 的跟它的候选走 (同列表分段, 见 [sectionOf]); 没有候选的 (还在查、查不成、没结果) 按数据源本身认 ——
 * 本地缓存、BT 按资源类型; 要登录网盘的算网盘; 本机 / 局域网上的 ([TvSourceType.local]) 算本地; 网盘类型的 (见 TV 选源的分组) 算网盘; 其余算在线.
 */
internal fun tabletSourceSectionOf(
    kind: MediaSourceKind,
    type: TvSourceType?,
    driveLoginRequired: Boolean,
    sample: Media?,
    mediaSection: (Media) -> TabletSourceSection = ::sectionOf,
): TabletSourceSection = when {
    sample != null -> mediaSection(sample)
    kind == MediaSourceKind.LocalCache -> TabletSourceSection.LOCAL
    kind == MediaSourceKind.BitTorrent -> TabletSourceSection.BT
    driveLoginRequired -> TabletSourceSection.DRIVE
    type?.local == true -> TabletSourceSection.LOCAL
    tvSourceGroupKey(type) == TvSourceRailKeys.GROUP_DRIVE -> TabletSourceSection.DRIVE
    else -> TabletSourceSection.WEB
}

/**
 * 「类型」一排该选哪一类: 正看着某一类 ([typeFilter], [TabletSourceSection] 的名字) 又只看着其中一个源 ([sourceFilter]) 时, 那个源换了类
 * (还在查时按源本身归类, 候选回来后跟候选走, 见 [tabletSourceSectionOf]; 如局域网的 Jellyfin 先算在线、有结果后算本地), 类型跟着它换过去 ——
 * 不然那一类的列表里没有它、「数据源」那一排也没有它的胶囊, 列表空着又取消不了。别的情况照 [typeFilter]。[sections] 见 [tabletSourceSections]。
 */
internal fun tabletFollowedTypeFilter(
    sourceFilter: String?,
    sections: Map<String, TabletSourceSection>,
    typeFilter: String?,
    tabsVisible: Boolean,
): String? {
    // 选下单个源时可能只有一类。后续结果让类型栏出现后，选中来源的按钮也要继续可见。
    if (typeFilter == null && !tabsVisible) return null
    val section = sourceFilter?.let { sections[it] } ?: return typeFilter
    return section.name
}

/**
 * 各数据源 (按 mediaSourceId) 归哪一类, 见 [tabletSourceSectionOf]. [types] 按实例 id (见 tvSourceTypesFlow).
 * 不在 [sources] 里的候选 (本地缓存、补进列表的正在播放那条) 按候选本身归类.
 */
internal fun tabletSourceSections(
    sources: List<MediaSourceResultPresentation>,
    candidates: List<MaybeExcludedMedia>,
    types: Map<String, TvSourceType>,
    mediaSection: (Media) -> TabletSourceSection = ::sectionOf,
): Map<String, TabletSourceSection> {
    val samples = candidates.groupBy { it.original.mediaSourceId }
    val bySource = sources.associate { source ->
        source.mediaSourceId to tabletSourceSectionOf(
            kind = source.kind,
            type = types[source.instanceId],
            driveLoginRequired = source.state.cloudDriveLoginRequired != null,
            sample = samples[source.mediaSourceId]?.first()?.original,
            mediaSection = mediaSection,
        )
    }
    return bySource + samples.filterKeys { it !in bySource }.mapValues { (_, list) -> mediaSection(list.first().original) }
}

/**
 * 「类型」一排的一格. [section] 为 null 是「全部」. [count] = 这一类的候选条数 (眼下列着的范围, 不随分辨率等下拉变, 同源胶囊上的数);
 * [working] = 这一类还有源在查; [loginRequired] = 有要登录网盘的源; [issues] = 查不成的源 (失败、要验证、限流; 不含要登录的);
 * [playing] = 正在播的在这一类. 「全部」只写条数.
 */
@Immutable
internal data class TabletSourceTypeTab(
    val section: TabletSourceSection?,
    val count: Int,
    val working: Boolean = false,
    val loginRequired: Boolean = false,
    val issues: Int = 0,
    val playing: Boolean = false,
)

/**
 * 「类型」一排: 「全部」+ 有源或有候选的几类 (按 本地 / 网盘 / 在线 / BT 排). 不到两类时返回空 (不出这一排).
 * [sources] = 胶囊里列的源 (已去掉本地缓存与停用的); [items] = 计数用的候选; [sections] 见 [tabletSourceSections].
 */
internal fun tabletSourceTypeTabs(
    sources: List<MediaSourceResultPresentation>,
    sections: Map<String, TabletSourceSection>,
    items: List<MaybeExcludedMedia>,
    playingSourceId: String?,
): List<TabletSourceTypeTab> {
    fun sectionOfSource(id: String) = sections[id] ?: TabletSourceSection.WEB
    val present = sources.mapTo(mutableSetOf()) { sectionOfSource(it.mediaSourceId) } +
            items.map { sectionOfSource(it.original.mediaSourceId) }
    if (present.size < 2) return emptyList()
    val counts = items.groupingBy { sectionOfSource(it.original.mediaSourceId) }.eachCount()
    val playing = playingSourceId?.let { sections[it] }
    return listOf(TabletSourceTypeTab(section = null, count = items.size)) +
            TabletSourceSection.entries.filter { it in present }.map { section ->
                val inSection = sources.filter { sectionOfSource(it.mediaSourceId) == section }
                TabletSourceTypeTab(
                    section = section,
                    count = counts[section] ?: 0,
                    working = inSection.any { it.isWorking },
                    loginRequired = inSection.any { it.state.cloudDriveLoginRequired != null },
                    issues = inSection.count { it.state.cloudDriveLoginRequired == null && it.hasIssue },
                    playing = section == playing,
                )
            }
}

/** 查不成: 失败、要验证、限流 (要登录网盘的另算). */
private val MediaSourceResultPresentation.hasIssue: Boolean
    get() = isFailedOrAbandoned || isCaptchaRequired || isRateLimited

/**
 * 选了一类之后源胶囊的顺序: 有结果的在前, 然后还在查的、暂停的、查不成的 (要登录、失败、要验证、限流), 没结果的最后 (默认收着);
 * 同一档里照数据源设置里的顺序.
 */
internal fun tabletSourceStateOrder(sources: List<MediaSourceResultPresentation>): List<MediaSourceResultPresentation> =
    sources.sortedBy { source ->
        when {
            source.totalCount > 0 -> 0
            source.isWorking -> 1
            source.isPaused -> 2
            source.state.cloudDriveLoginRequired != null || source.hasIssue -> 3
            else -> 4
        }
    }

/**
 * 「数据源」: 标题 → 「类型」一排 ([tabs] 为空时不出) → 选了一类 ([type]) 时这一类的源胶囊; 没有「类型」一排时直接铺开全部源的胶囊 (同以前).
 * 源胶囊的点法同 [TabletSourceChips]: 点一个只看它, 再点放开. 点一类 = [onType] (同时放开只看某个源, 见调用方).
 * [grouped] 见 [TabletSourceChips] (缓存页); 播放页选了一类之后按 [tabletSourceStateOrder] 排.
 */
@Composable
internal fun TabletSourceTypePicker(
    sources: List<MediaSourceResultPresentation>,
    sections: Map<String, TabletSourceSection>,
    tabs: List<TabletSourceTypeTab>,
    type: TabletSourceSection?,
    onType: (TabletSourceSection?) -> Unit,
    selectedId: String?,
    playingId: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    grouped: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(Lang.media_selector_sources),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (tabs.isEmpty()) {
            TabletSourceChips(sources, selectedId = selectedId, playingId = playingId, onSelect = onSelect, grouped = grouped)
        } else {
            TabletSourceTypeRow(tabs, selected = type, onSelect = onType)
            if (type != null) {
                val inType = sources.filter { (sections[it.mediaSourceId] ?: TabletSourceSection.WEB) == type }
                TabletSourceChips(
                    if (grouped) inType else tabletSourceStateOrder(inType),
                    selectedId = selectedId,
                    playingId = playingId,
                    onSelect = onSelect,
                    grouped = grouped,
                    showAll = false,
                )
            }
        }
    }
}

/**
 * 「类型」一排: 几格, 每格两行 —— 类型名 (正在播的那一类前面有音波图标) / 条数 (还在查时后面转圈; 有要登录的写「需登录」, 有查不成的写「N 个异常」, 红字).
 * 宽度见 [tabletSourceTypeWidths]. 选中那格只把字换成强调色 (同柔和胶囊, 不上底色、不描边).
 */
@Composable
internal fun TabletSourceTypeRow(
    tabs: List<TabletSourceTypeTab>,
    selected: TabletSourceSection?,
    onSelect: (TabletSourceSection?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = { TabletSourceTypeCells(tabs, selected, onSelect) },
    ) { measurables, constraints ->
        val gap = TABLET_SOURCE_TYPE_GAP.roundToPx()
        val widths = tabletSourceTypeWidths(
            natural = measurables.map { it.maxIntrinsicWidth(constraints.maxHeight) },
            available = constraints.maxWidth - gap * (measurables.size - 1).coerceAtLeast(0),
        )
        val placeables = measurables.mapIndexed { i, m -> m.measure(Constraints.fixedWidth(widths[i])) }
        layout(constraints.maxWidth, placeables.maxOfOrNull { it.height } ?: 0) {
            var x = 0
            placeables.forEach { p ->
                p.placeRelative(x, 0)
                x += p.width + gap
            }
        }
    }
}

/**
 * 「类型」一排各格的宽: 每格先拿到自己的字要的宽 ([natural]), 剩下的平分 (写着「需登录」「N 个异常」的那格宽一点);
 * 加起来放不下时退回等宽 (字截断).
 */
internal fun tabletSourceTypeWidths(natural: List<Int>, available: Int): List<Int> {
    if (natural.isEmpty()) return emptyList()
    val total = natural.sum()
    if (total > available) return List(natural.size) { (available / natural.size).coerceAtLeast(0) }
    val extra = (available - total) / natural.size
    return natural.map { it + extra }
}

@Composable
private fun TabletSourceTypeCells(
    tabs: List<TabletSourceTypeTab>,
    selected: TabletSourceSection?,
    onSelect: (TabletSourceSection?) -> Unit,
) {
    for (tab in tabs) {
        val on = tab.section == selected
        val tint = if (on) tabletAccent else MaterialTheme.colorScheme.onSurface
        val sub = if (on) tabletAccent else MaterialTheme.colorScheme.onSurfaceVariant
        Column(
            Modifier.height(TABLET_SOURCE_TYPE_HEIGHT)
                .clip(RoundedCornerShape(14.dp))
                .background(glassContainerColor())
                .selectable(selected = on, onClick = { onSelect(tab.section) }, role = Role.Tab)
                .padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (tab.playing) Icon(Icons.Rounded.GraphicEq, contentDescription = null, Modifier.size(14.dp), tint = tabletAccent)
                Text(
                    tabletSourceTypeLabel(tab.section),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tint,
                    fontWeight = if (on) FontWeight.Medium else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tab.count.toString(), style = MaterialTheme.typography.labelSmall, color = sub, maxLines = 1)
                if (tab.working) CircularProgressIndicator(Modifier.size(9.dp), strokeWidth = 1.dp)
                val attention = when {
                    tab.loginRequired -> stringResource(Lang.tablet_source_type_login)
                    tab.issues > 0 -> stringResource(Lang.tablet_source_type_issues, tab.issues)
                    else -> null
                }
                if (attention != null) {
                    Text(
                        "· $attention",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun tabletSourceTypeLabel(section: TabletSourceSection?): String = stringResource(
    when (section) {
        null -> Lang.tv_source_all
        TabletSourceSection.LOCAL -> Lang.tv_source_group_local
        TabletSourceSection.DRIVE -> Lang.tablet_source_type_drive
        TabletSourceSection.WEB -> Lang.tv_source_group_online
        TabletSourceSection.BT -> Lang.tv_source_kind_bt
    },
)

private val TABLET_SOURCE_TYPE_HEIGHT = 52.dp
private val TABLET_SOURCE_TYPE_GAP = 6.dp
