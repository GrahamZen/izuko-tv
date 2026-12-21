/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.schedule.AnimeSeason
import me.him188.ani.app.data.models.subject.CanonicalTagKind
import me.him188.ani.app.domain.search.SearchSort
import me.him188.ani.app.domain.search.SubjectSearchQuery
import me.him188.ani.app.platform.PhoneFilterOption
import me.him188.ani.app.platform.PhoneFilterRow
import me.him188.ani.app.platform.PhoneFilterSheet
import me.him188.ani.app.platform.PhoneFilterSheetListener
import me.him188.ani.app.platform.platformPhoneSheets
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.theme.LocalAniSurfacePalette
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.tvPosterWallColorScheme
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.platformBackIcon
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.exploration_search_filter_season_all
import me.him188.ani.app.ui.lang.exploration_search_filter_year_all
import me.him188.ani.app.ui.lang.media_selector_bt_filter_reset
import me.him188.ani.app.ui.lang.search_tv_filter
import me.him188.ani.app.ui.lang.search_tv_filter_any
import me.him188.ani.app.ui.lang.search_tv_filter_rating_min
import me.him188.ani.app.ui.lang.search_tv_filter_season
import me.him188.ani.app.ui.lang.search_tv_filter_sort
import me.him188.ani.app.ui.lang.search_tv_filter_year
import me.him188.ani.app.ui.lang.touch_phone_filter_cancel
import me.him188.ani.app.ui.lang.touch_phone_filter_done
import me.him188.ani.app.ui.lang.touch_phone_filter_separator
import me.him188.ani.app.ui.lang.touch_phone_filter_tags
import me.him188.ani.app.ui.lang.tv_rail_back
import me.him188.ani.app.ui.main.AccountDivider
import me.him188.ani.app.ui.main.AccountGroup
import me.him188.ani.app.ui.main.TouchPhoneGroupedTheme
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme
import org.jetbrains.compose.resources.stringResource

/**
 * 手机上搜索的筛选面板 (同 iOS 的半屏 sheet, 见苹果人机界面指南「Sheets」): 顶上 取消 / 筛选 / 完成, 第一组 排序、最低评分、年份、季度 (选了年份才有),
 * 第二组「标签」下面各标签维度; 每行右边写现在选的, 点了推一页选项 (单选点了就选上并退回来, 多选在那一页里勾); 最下面「重置」。
 * 改动先记在草稿里 ([TvSearchFilterDraft]), 完成才应用 ([onConfirm]), 取消或往下滑关掉不应用 ([onDismiss])。
 *
 * iPhone (iOS 15 起) 由系统画 (见 PlatformPhoneSheets.showFilterSheet), 别处用 Compose 照着画 ([TouchPhoneFilterSheetPanel]); 两边画的是同一份内容
 * ([touchPhoneFilterSheet])。
 */
@Composable
internal fun TouchPhoneSearchFilterSheet(
    query: SubjectSearchQuery,
    filterState: SearchFilterState,
    years: List<Int>,
    onConfirm: (SubjectSearchQuery) -> Unit,
    onDismiss: () -> Unit,
) {
    val draft = remember { TvSearchFilterDraft(query) }
    val labels = rememberTouchPhoneFilterLabels(filterState.chips.map { it.kind })
    // 读草稿里的状态: 改了一项就重排一次, 推给系统 / 重画
    val sheet = touchPhoneFilterSheet(draft, years, filterState.chips, labels)
    val currentConfirm by rememberUpdatedState { onConfirm(draft.applyTo(query)) }
    val currentDismiss by rememberUpdatedState(onDismiss)
    val listener = remember(draft) {
        object : PhoneFilterSheetListener {
            override fun onFilterOption(rowKey: String, optionKey: String) = draft.select(rowKey, optionKey)
            override fun onFilterReset() = draft.reset()
            override fun onFilterDone() = currentConfirm()
            override fun onFilterCancel() = currentDismiss()
        }
    }
    val bar = platformPhoneSheets
    if (bar != null) {
        // 系统画的面板照 App 的配色 (同头像面板: 浅色下海报墙那套灰)
        val colors = TvDetailsColors()
        val native = sheet.copy(background = colors.first, rowBackground = colors.second)
        LaunchedEffect(bar, native) { bar.showFilterSheet(native, listener) }
        DisposableEffect(bar) { onDispose { bar.hideFilterSheet() } }
    } else {
        TouchPhoneFilterSheetPanel(sheet, listener)
    }
}

/** 面板上的字 (组合里取好再交给 [touchPhoneFilterSheet]); [kinds] 各标签维度的名字, 顺序同 [SearchFilterState.chips]; [separator] 选中的几个标签之间的分隔。 */
internal class TouchPhoneFilterLabels(
    val title: String,
    val cancel: String,
    val done: String,
    val reset: String,
    val tags: String,
    val sort: String,
    val rating: String,
    val year: String,
    val season: String,
    val any: String,
    val allYears: String,
    val allSeasons: String,
    val sortNames: Map<SearchSort, String>,
    val kinds: List<String>,
    val separator: String,
)

@Composable
private fun rememberTouchPhoneFilterLabels(kinds: List<CanonicalTagKind?>): TouchPhoneFilterLabels = TouchPhoneFilterLabels(
    title = stringResource(Lang.search_tv_filter),
    cancel = stringResource(Lang.touch_phone_filter_cancel),
    done = stringResource(Lang.touch_phone_filter_done),
    reset = stringResource(Lang.media_selector_bt_filter_reset),
    tags = stringResource(Lang.touch_phone_filter_tags),
    sort = stringResource(Lang.search_tv_filter_sort),
    rating = stringResource(Lang.search_tv_filter_rating_min),
    year = stringResource(Lang.search_tv_filter_year),
    season = stringResource(Lang.search_tv_filter_season),
    any = stringResource(Lang.search_tv_filter_any),
    allYears = stringResource(Lang.exploration_search_filter_year_all),
    allSeasons = stringResource(Lang.exploration_search_filter_season_all),
    sortNames = SearchSort.entries.associateWith { tvSearchSortLabel(it) },
    kinds = kinds.map { tvSearchFilterKindLabel(it) },
    separator = stringResource(Lang.touch_phone_filter_separator),
)

/**
 * 从草稿 [draft] 排出面板的内容: 排序、最低评分 (不限 / 7+ / 8+ / 9+)、年份 (有年份可选时; 全部年份 + 各年, 新的在前)、季度 (选了年份才有),
 * 各标签维度 [chips] (多选, 右边写选中的几个)。有东西不是默认值时「重置」才按得了。
 */
internal fun touchPhoneFilterSheet(
    draft: TvSearchFilterDraft,
    years: List<Int>,
    chips: List<SearchFilterChipState>,
    labels: TouchPhoneFilterLabels,
): PhoneFilterSheet {
    fun single(key: String, title: String, options: List<PhoneFilterOption>) = PhoneFilterRow(
        key = key,
        title = title,
        value = options.firstOrNull { it.selected }?.title.orEmpty(),
        options = options,
        multiple = false,
    )

    val rows = buildList {
        add(single(ROW_SORT, labels.sort, SearchSort.entries.map { PhoneFilterOption(it.name, labels.sortNames[it].orEmpty(), draft.sort == it) }))
        add(
            single(
                ROW_RATING, labels.rating,
                listOf<Int?>(null, 7, 8, 9).map { min -> PhoneFilterOption(min?.toString() ?: OPTION_ANY, min?.let { "$it+" } ?: labels.any, draft.minRating == min) },
            ),
        )
        if (years.isNotEmpty()) {
            add(
                single(
                    ROW_YEAR, labels.year,
                    listOf(PhoneFilterOption(OPTION_ANY, labels.allYears, draft.year == null)) +
                        years.map { PhoneFilterOption(it.toString(), it.toString(), draft.year == it) },
                ),
            )
            if (draft.year != null) {
                add(
                    single(
                        ROW_SEASON, labels.season,
                        listOf(PhoneFilterOption(OPTION_ANY, labels.allSeasons, draft.season == null)) +
                            AnimeSeason.entries.map { PhoneFilterOption(it.name, "Q${it.quarterNumber}", draft.season == it) },
                    ),
                )
            }
        }
    }
    val tagRows = chips.mapIndexed { index, chip ->
        val selected = chip.values.filter { draft.selectedTags[it] == true }
        PhoneFilterRow(
            key = ROW_TAG_PREFIX + index,
            title = labels.kinds.getOrNull(index).orEmpty(),
            value = selected.joinToString(labels.separator).ifEmpty { labels.any },
            options = chip.values.map { PhoneFilterOption(it, it, draft.selectedTags[it] == true) },
            multiple = true,
        )
    }
    val default = SubjectSearchQuery(keywords = "")
    val resetEnabled = draft.selectedTags.any { it.value } || draft.sort != default.sort || draft.minRating != null || draft.year != null
    return PhoneFilterSheet(
        title = labels.title,
        cancel = labels.cancel,
        done = labels.done,
        reset = labels.reset,
        resetEnabled = resetEnabled,
        rows = rows,
        tagsTitle = labels.tags,
        tagRows = tagRows,
    )
}

/** 点了 [rowKey] 那一行的 [optionKey]: 单选的选上它 (换了年份时季度回到全部), 标签切换选没选。 */
internal fun TvSearchFilterDraft.select(rowKey: String, optionKey: String) {
    when {
        rowKey == ROW_SORT -> SearchSort.entries.firstOrNull { it.name == optionKey }?.let { sort = it }
        rowKey == ROW_RATING -> minRating = optionKey.toIntOrNull()
        rowKey == ROW_YEAR -> {
            val newYear = optionKey.toIntOrNull()
            // 季度从属于年份 (同电视筛选弹窗)
            if (newYear != year) season = null
            year = newYear
        }

        rowKey == ROW_SEASON -> season = AnimeSeason.entries.firstOrNull { it.name == optionKey }
        rowKey.startsWith(ROW_TAG_PREFIX) -> selectedTags[optionKey] = selectedTags[optionKey] != true
    }
}

private const val ROW_SORT = "sort"
private const val ROW_RATING = "rating"
private const val ROW_YEAR = "year"
private const val ROW_SEASON = "season"
private const val ROW_TAG_PREFIX = "tag:"
private const val OPTION_ANY = "any"

/**
 * Compose 画的筛选面板 (没有系统画的时候: 安卓手机、iOS 26 以前), 照 iOS 的样子: 顶上 取消 / 标题 / 完成, 分组的行, 点一行在面板里翻到那一行的选项
 * (左上返回回来), 最下面「重置」。配色同头像面板。
 */
@Composable
private fun TouchPhoneFilterSheetPanel(sheet: PhoneFilterSheet, listener: PhoneFilterSheetListener) {
    var openKey by remember { mutableStateOf<String?>(null) }
    val rowOf = { key: String? -> key?.let { k -> (sheet.rows + sheet.tagRows).firstOrNull { it.key == k } } }
    val open = rowOf(openKey)
    TvDetailsTheme { TouchPhoneGroupedTheme {
        AniCenteredPanelDialog(
            onDismissRequest = listener::onFilterCancel,
            heightFraction = TOUCH_PHONE_FILTER_SHEET_HEIGHT,
            title = {
                // 两种页的顶上一行一样高 (同 iOS 导航栏): 翻页时标题不上下跳; 标题居中, 两边让开按钮
                Box(Modifier.fillMaxWidth().height(TOUCH_PHONE_FILTER_SHEET_BAR), contentAlignment = Alignment.Center) {
                    if (open != null) {
                        IconButton(onClick = { openKey = null }, Modifier.align(Alignment.CenterStart)) {
                            Icon(platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack), contentDescription = stringResource(Lang.tv_rail_back))
                        }
                    } else {
                        TextButton(onClick = listener::onFilterCancel, Modifier.align(Alignment.CenterStart)) { Text(sheet.cancel) }
                        TextButton(onClick = listener::onFilterDone, Modifier.align(Alignment.CenterEnd)) {
                            Text(sheet.done, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(
                        open?.title ?: sheet.title,
                        Modifier.padding(horizontal = TOUCH_PHONE_FILTER_SHEET_TITLE_INSET),
                        textAlign = TextAlign.Center,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
        ) {
            if (open != null) BackHandler { openKey = null }
            // 高度固定 (占满面板给的那一档, 同 iOS sheet 停在一档高度上), 翻页在里面左右推: 进选项页从右边进来, 退回从左边回来
            AnimatedContent(
                targetState = openKey,
                modifier = Modifier.fillMaxHeight(),
                // 两页都没有底色、长短不一: 离开的那一页让出一截的同时很快淡掉 (新页短时盖不住旧页的下半截, 不淡就停在那里到动画完),
                // 退回时回来的那一页稍晚淡入, 不与退出去的那页叠着
                transitionSpec = {
                    val forward = targetState != null
                    val slide = tween<IntOffset>(TOUCH_PHONE_FILTER_SHEET_PUSH_MILLIS, easing = FastOutSlowInEasing)
                    val enter = slideInHorizontally(slide) { width -> if (forward) width else -width / 3 } +
                        fadeIn(tween(TOUCH_PHONE_FILTER_SHEET_FADE_MILLIS, delayMillis = if (forward) 0 else TOUCH_PHONE_FILTER_SHEET_FADE_MILLIS / 2))
                    val exit = slideOutHorizontally(slide) { width -> if (forward) -width / 3 else width } +
                        fadeOut(tween(TOUCH_PHONE_FILTER_SHEET_FADE_MILLIS))
                    (enter togetherWith exit) using SizeTransform(clip = true)
                },
                label = "filterSheetPage",
            ) { key ->
                val page = rowOf(key)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (page != null) {
                        AccountGroup {
                            page.options.forEachIndexed { index, option ->
                                if (index > 0) AccountDivider()
                                FilterOptionRow(option) {
                                    listener.onFilterOption(page.key, option.key)
                                    if (!page.multiple) openKey = null
                                }
                            }
                        }
                    } else {
                        AccountGroup { FilterRows(sheet.rows) { openKey = it } }
                        if (sheet.tagRows.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    sheet.tagsTitle,
                                    Modifier.padding(start = 12.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                AccountGroup { FilterRows(sheet.tagRows) { openKey = it } }
                            }
                        }
                        AccountGroup {
                            Text(
                                sheet.reset,
                                Modifier.fillMaxWidth().clickable(enabled = sheet.resetEnabled, onClick = listener::onFilterReset)
                                    .padding(vertical = 14.dp),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary.let { if (sheet.resetEnabled) it else it.copy(alpha = 0.4f) },
                            )
                        }
                    }
                }
            }
        }
    } }
}

/** Compose 版面板固定占窗口高的比例 (内容少时下面留空, 多了在里面滚); 顶上一行的高; 标题两边让开的宽 (左右按钮)。 */
private const val TOUCH_PHONE_FILTER_SHEET_HEIGHT = 0.72f
private val TOUCH_PHONE_FILTER_SHEET_BAR = 48.dp
private val TOUCH_PHONE_FILTER_SHEET_TITLE_INSET = 72.dp

/** 翻页的推进时长, 与离开那一页淡掉的时长 (毫秒)。 */
private const val TOUCH_PHONE_FILTER_SHEET_PUSH_MILLIS = 280
private const val TOUCH_PHONE_FILTER_SHEET_FADE_MILLIS = 150

/** 一组行: 左边名字, 右边现在选的 (灰字, 太长截断) 与 ›。 */
@Composable
private fun FilterRows(rows: List<PhoneFilterRow>, onOpen: (String) -> Unit) {
    rows.forEachIndexed { index, row ->
        if (index > 0) AccountDivider()
        Row(
            Modifier.fillMaxWidth().clickable { onOpen(row.key) }.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(row.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text(
                row.value,
                Modifier.widthIn(max = 200.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 选项页的一行: 名字, 选着的右边打勾。 */
@Composable
private fun FilterOptionRow(option: PhoneFilterOption, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(option.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (option.selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/**
 * 头像面板那套配色的面板底与分组底 (ARGB), 给系统画的面板用: 手机上是分组列表那一类面板 (浅色 #F2F2F7 底加白行, 深色 #1C1C1E 底加 #2C2C2E 的行,
 * 见 TouchPhoneGroupedTheme), 别处是 [TvDetailsTheme] 那套 (浅色下海报墙那套灰)。
 */
@Composable
internal fun TvDetailsColors(): Pair<Int, Int> {
    val base = MaterialTheme.colorScheme
    val palette = LocalAniSurfacePalette.current
    val phone = isTouchPhone()
    return remember(base, palette, phone) {
        val lightTheme = base.surface.luminance() >= 0.5f
        if (phone) {
            val tones = palette.tones(dark = !lightTheme)
            tones.groupedPanel.toArgb() to tones.groupedPanelRow.toArgb()
        } else {
            val scheme = if (lightTheme) tvPosterWallColorScheme(base, palette) else base
            scheme.surfaceContainerLow.toArgb() to scheme.surfaceContainer.toArgb()
        }
    }
}
