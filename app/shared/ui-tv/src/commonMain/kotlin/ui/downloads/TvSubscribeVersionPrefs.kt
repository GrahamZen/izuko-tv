/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipRole
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGlassTab
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNote
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNoteLook
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionLayout
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelContent
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.settings_media_subtitle_language
import me.him188.ani.app.ui.lang.settings_tab_media_selector
import me.him188.ani.app.ui.lang.tv_subscribe_onboarding_height_info
import me.him188.ani.app.ui.lang.tv_subscribe_onboarding_kinds_info
import me.him188.ani.app.ui.lang.tv_subscribe_pref_exclude
import me.him188.ani.app.ui.lang.tv_subscribe_pref_include
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_any
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_download_default
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_download_info
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_download_reset
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_group_find
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_height_custom_info
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_keywords
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_keywords_console
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_keywords_none
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_kinds
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_min_height
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_more
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_more_info
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_shared
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_shared_download
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_subtitles_info
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_title
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_tab_download
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_tab_playback
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 版本偏好只有这一个界面 ([TvSubscribeVersionPrefsDialog]): 版本列表里的「更改版本偏好」(订阅详情的版本、单集选资源)、
 * 引导修改页的「版本偏好」、设置里的「版本偏好」, 开的都是改了当场存的那份 ([TvSubscribeEditPrefsDialog]).
 * 「查找」那一组改的是开播选源那一份偏好 ([TvSubscribeMediaPrefs]), 播放时选资源也照它; 版本列表照选源器给的满足 / 不满足 / 已排除分.
 * 弹窗里另有「下载」那一组 (同时下几集、看过的集也下载、别处有缓存时, 存 [SubscriptionSettings]; 挂载位置 9, 见 TvSubscribeDownloadSettings.kt).
 */

/** 版本偏好弹窗「更多选源偏好 ›」开的设置那一类: 选源偏好 (字幕语言、分辨率、类别先后…) 都在「观看偏好」 */
internal val TV_SUBSCRIBE_MORE_SOURCES_TAB: SettingsTab = SettingsTab.MEDIA_SELECTOR

/** 版本偏好 ([media]) 与跟它在同一个弹窗里的下载的几项 (存在 [SubscriptionSettings]) */
@Immutable
internal data class TvSubscribePrefs(
    val media: TvSubscribeMediaPrefs,
    val maxActiveDownloads: Int,
    val downloadWatched: Boolean,
)

internal fun tvSubscribePrefsOf(settings: SubscriptionSettings, media: TvSubscribeMediaPrefs): TvSubscribePrefs =
    TvSubscribePrefs(media, settings.maxActiveDownloads, settings.downloadWatched)

/**
 * 版本偏好弹窗: 外框是面板弹窗, 内容是原生的选项框 ([TvNativeOptionPanel], 说明区在右边一栏). 标题下面两个签「播放 / 下载」(看着 [tab] 那一套,
 * 换签报 [onTab]), 标题下那句照签写这一套用在哪. 一项一行 (左边写这一项, 右边几个胶囊), 各组有小字组标题 (见 [tvSubscribePrefsRows]):
 * - 查找: 下载那栏先一行「默认设置」(没改过写跟随默认、跟着的是什么 [downloadFollow], 同胶囊一样高的淡字; 改过的一颗「恢复默认」[onResetDownload],
 *   两种样子一样高, 改了第一下行不变高); 类别 (标先后;
 *   都不选为不限)、最低分辨率 (设置的「观看偏好」里排成了别的样子时哪颗都不选)、字幕语言 (标先后; 都不选为不限)、标题包含 / 排除 (只照存的写一行, 在 Web 控制台里改)、
 *   播放那栏多「更多选源偏好」(给了 [onMoreSources] 时有: 开设置的「观看偏好」);
 * - 下载 (见 [tvSubscribeDownloadPrefsRows]; 两套共用一份): 同时下几集、已经看过的集、同一集别处有缓存时.
 * 右边一栏写聚焦那一项的名字与意思; 给了 [status] 时分隔线下写它 (这部番有几个版本满足、改了当场生效之类; [statusLoading] 时前面转圈).
 * 两个签照高的那个定高 (另一个签的各行交给选项框留高, [TvNativeOptionPanelContent.reserveRows]), 换签时弹窗不变高.
 * 一打开落第一行第一颗; 上下按行走落那一行选中的那颗 (类别落选上的第一颗). [prefs] 是看着的那一套与下载的几项, 改了交给 [onChange];
 * 关掉 (返回键) 交给 [onDismiss].
 */
@Composable
internal fun TvSubscribeVersionPrefsDialog(
    prefs: TvSubscribePrefs,
    tab: TvSubscribePrefsTab,
    onTab: (TvSubscribePrefsTab) -> Unit,
    onChange: (TvSubscribePrefs) -> Unit,
    onDismiss: () -> Unit,
    downloadFollow: String? = null,
    onResetDownload: (() -> Unit)? = null,
    status: String? = null,
    statusLoading: Boolean = false,
    onMoreSources: (() -> Unit)? = null,
) {
    val content = tvSubscribeVersionPrefsContent(
        prefs, tab, TvSubscribeDownloadDefaultRow(downloadFollow, reset = onResetDownload != null), status, statusLoading, onMoreSources != null,
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            when (id) {
                TV_SUBSCRIBE_PREFS_MORE -> onMoreSources?.invoke()
                TV_SUBSCRIBE_PREFS_RESET -> onResetDownload?.invoke()
                else -> tvSubscribePrefsPick(prefs, id)?.let(onChange)
            }
        }

        override fun onTabSelected(id: String) {
            onTab(if (id == TV_SUBSCRIBE_PREFS_TAB_DOWNLOAD) TvSubscribePrefsTab.DOWNLOAD else TvSubscribePrefsTab.PLAYBACK)
        }
    }
    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        // 标题行在原生内容里
        title = null,
        heightFraction = TV_SUBSCRIBE_PREFS_DIALOG_HEIGHT_FRACTION,
        maxWidth = TV_SUBSCRIBE_PREFS_DIALOG_WIDTH,
    ) {
        TvNativeOptionPanel(content, listener)
    }
}

/**
 * 版本偏好弹窗里的选项框 (见 [TvSubscribeVersionPrefsDialog]): 看着 [tab] 那一套; [downloadRow] 只在下载那栏画; [moreSources] = 播放那栏有「更多选源偏好」.
 * 另一个签的各行 (照同一份 [prefs] 排) 交给选项框留高: 两个签各自多出的行 (播放那栏的「更多选源偏好」、下载那栏的「默认设置」) 不一样多、不一样高时,
 * 矮的那个签在最下面留空, 换签时弹窗不变高.
 */
@Composable
internal fun tvSubscribeVersionPrefsContent(
    prefs: TvSubscribePrefs,
    tab: TvSubscribePrefsTab,
    downloadRow: TvSubscribeDownloadDefaultRow,
    status: String?,
    statusLoading: Boolean,
    moreSources: Boolean,
): TvNativeOptionPanelContent {
    val download = tab == TvSubscribePrefsTab.DOWNLOAD
    return TvNativeOptionPanelContent(
        header = TvNativeDialogHeader(
            stringResource(Lang.tv_subscribe_prefs_title),
            stringResource(if (download) Lang.tv_subscribe_prefs_shared_download else Lang.tv_subscribe_prefs_shared),
        ),
        tabs = listOf(
            TvNativeGlassTab(TV_SUBSCRIBE_PREFS_TAB_PLAYBACK, stringResource(Lang.tv_subscribe_prefs_tab_playback)),
            TvNativeGlassTab(TV_SUBSCRIBE_PREFS_TAB_DOWNLOAD, stringResource(Lang.tv_subscribe_prefs_tab_download)),
        ),
        selectedTab = if (download) TV_SUBSCRIBE_PREFS_TAB_DOWNLOAD else TV_SUBSCRIBE_PREFS_TAB_PLAYBACK,
        rows = tvSubscribePrefsRows(prefs, moreSources = !download && moreSources, downloadRow = downloadRow.takeIf { download }),
        reserveRows = tvSubscribePrefsRows(prefs, moreSources = download && moreSources, downloadRow = downloadRow.takeIf { !download }),
        layout = TvNativeOptionLayout.SIDE,
        summary = status,
        summaryLoading = statusLoading,
        landing = TvNativeLanding(target = tvSubscribePrefsKindId(SourceCategory.entries.first()), token = Unit),
    )
}

/** 下载那栏的「默认设置」一行: 没改过时跟着的是什么 ([follow]); [reset] = 改过, 有「恢复默认」 */
internal data class TvSubscribeDownloadDefaultRow(val follow: String?, val reset: Boolean)

/** 版本偏好弹窗的各行 (见 [TvSubscribeVersionPrefsDialog]); 各颗的 id 见 [tvSubscribePrefsPick] */
@Composable
private fun tvSubscribePrefsRows(prefs: TvSubscribePrefs, moreSources: Boolean, downloadRow: TvSubscribeDownloadDefaultRow?): List<TvNativeOptionItem> {
    val media = prefs.media
    val kindLabels = rememberTvSubscribeKindLabels()
    val anyLabel = stringResource(Lang.tv_subscribe_prefs_any)
    val keywordsMaxWidthPx = with(LocalDensity.current) { TV_SUBSCRIBE_PREFS_KEYWORDS_MAX_WIDTH.roundToPx() }
    // 选上的标先后 (类别先后就是偏好的先后), 加的排在最后
    val kinds = kindLabels.entries.map { (kind, label) ->
        val order = media.kinds?.indexOf(kind) ?: -1
        TvNativeChip(tvSubscribePrefsKindId(kind), label, selected = order >= 0, order = (order + 1).takeIf { order >= 0 })
    }
    val heights = TV_SUBSCRIBE_PREFS_HEIGHTS.map { height ->
        TvNativeChip(
            tvSubscribePrefsHeightId(height), if (height == 0) anyLabel else tvSubscribeHeightLabel(height),
            selected = !media.customResolutions && media.minHeight == height,
        )
    }
    // 字幕语言同类别: 选上的标先后
    val subtitles = TV_SUBSCRIBE_SUBTITLE_LANGUAGES.map { (id, label) ->
        val order = media.subtitles?.indexOf(id) ?: -1
        TvNativeChip(tvSubscribePrefsSubtitleId(id), stringResource(label), selected = order >= 0, order = (order + 1).takeIf { order >= 0 })
    }
    val heightInfo = stringResource(Lang.tv_subscribe_onboarding_height_info)
    val customInfo = stringResource(Lang.tv_subscribe_prefs_height_custom_info)
    // 「查找」一组, 后面接「下载」那一组 (挂载位置 9, 见 TvSubscribeDownloadSettings.kt)
    return buildList {
        add(TvNativeOptionItem.GroupTitle("group-find", stringResource(Lang.tv_subscribe_prefs_group_find)))
        if (downloadRow != null) {
            add(
                TvNativeOptionItem.Row(
                    "row-download-default", stringResource(Lang.tv_subscribe_prefs_download_default),
                    if (downloadRow.reset) {
                        listOf(TvNativeChip(TV_SUBSCRIBE_PREFS_RESET, stringResource(Lang.tv_subscribe_prefs_download_reset), role = TvNativeChipRole.ACTION))
                    } else {
                        // 同「恢复默认」那颗一样高: 改了第一下行不变高
                        listOf(TvNativeNote("download-follow", downloadRow.follow.orEmpty(), look = TvNativeNoteLook.CHIP))
                    },
                    info = tvPrefsInfo(Lang.tv_subscribe_prefs_download_info),
                ),
            )
        }
        add(tvPrefsRow("row-kinds", stringResource(Lang.tv_subscribe_prefs_kinds), kinds, tvPrefsInfo(Lang.tv_subscribe_onboarding_kinds_info)))
        add(
            tvPrefsRow(
                "row-height", stringResource(Lang.tv_subscribe_prefs_min_height), heights,
                TvOptionInfo(text = if (media.customResolutions) heightInfo + "\n" + customInfo else heightInfo),
            ),
        )
        add(tvPrefsRow("row-subtitles", stringResource(Lang.settings_media_subtitle_language), subtitles, tvPrefsInfo(Lang.tv_subscribe_prefs_subtitles_info)))
        // 存的照写 (放不下截断); 后面那句提示放得下多少写多少, 折行也不挤掉前面的
        add(
            TvNativeOptionItem.Row(
                "row-keywords", stringResource(Lang.tv_subscribe_prefs_keywords),
                listOf(
                    TvNativeNote("keywords", tvSubscribeKeywords(media), look = TvNativeNoteLook.PLAIN, maxWidthPx = keywordsMaxWidthPx),
                    TvNativeNote("keywords-console", stringResource(Lang.tv_subscribe_prefs_keywords_console)),
                ),
            ),
        )
        if (moreSources) {
            add(
                tvPrefsRow(
                    "row-more", stringResource(Lang.tv_subscribe_prefs_more),
                    listOf(TvNativeChip(TV_SUBSCRIBE_PREFS_MORE, stringResource(Lang.settings_tab_media_selector), role = TvNativeChipRole.OPENS)),
                    tvPrefsInfo(Lang.tv_subscribe_prefs_more_info),
                ),
            )
        }
        addAll(tvSubscribeDownloadPrefsRows(prefs))
    }
}

/** 偏好弹窗的一行: 左边写这一项, 右边几颗胶囊, 落在选中的那颗 */
internal fun tvPrefsRow(id: String, label: String, controls: List<TvNativeChip>, info: TvOptionInfo): TvNativeOptionItem.Row =
    TvNativeOptionItem.Row(id, label, controls, anchor = controls.firstOrNull { it.selected }?.id, info = info)

/**
 * 版本偏好弹窗里按了 [id] 那一颗之后的偏好; 不是这几行的为 null (「下载」那一组见 [tvSubscribeDownloadPrefsPick]).
 * 类别、字幕语言: 选上的再按去掉, 没选的加在最后; 都去掉了为不限. 最低分辨率: 按哪颗就是哪颗 (自定义过的照它重写).
 */
internal fun tvSubscribePrefsPick(prefs: TvSubscribePrefs, id: String): TvSubscribePrefs? {
    val media = prefs.media
    SourceCategory.entries.firstOrNull { tvSubscribePrefsKindId(it) == id }?.let { kind ->
        val current = media.kinds.orEmpty()
        val kinds = if (kind in current) current - kind else current + kind
        return prefs.copy(media = media.copy(kinds = kinds.ifEmpty { null }))
    }
    TV_SUBSCRIBE_PREFS_HEIGHTS.firstOrNull { tvSubscribePrefsHeightId(it) == id }?.let {
        return prefs.copy(media = media.copy(minHeight = it, customResolutions = false))
    }
    TV_SUBSCRIBE_SUBTITLE_LANGUAGES.firstOrNull { tvSubscribePrefsSubtitleId(it.first) == id }?.let { (language, _) ->
        val on = language !in media.subtitles.orEmpty()
        return prefs.copy(media = media.copy(subtitles = media.subtitles.withSubtitle(language, on)))
    }
    return tvSubscribeDownloadPrefsPick(prefs, id)
}

private fun tvSubscribePrefsKindId(kind: SourceCategory): String = "kind-${kind.name}"

private fun tvSubscribePrefsHeightId(height: Int): String = "height-$height"

private fun tvSubscribePrefsSubtitleId(language: String): String = "subtitle-$language"

/** 「更多选源偏好」那一颗 */
private const val TV_SUBSCRIBE_PREFS_MORE = "more-sources"

/** 下载那栏改过时的「恢复默认」 */
internal const val TV_SUBSCRIBE_PREFS_RESET = "download-reset"

/** 两个签 */
internal const val TV_SUBSCRIBE_PREFS_TAB_PLAYBACK = "prefs-tab-playback"
internal const val TV_SUBSCRIBE_PREFS_TAB_DOWNLOAD = "prefs-tab-download"

/** 偏好一项的意思 (右边一栏写的) */
@Composable
internal fun tvPrefsInfo(text: StringResource): TvOptionInfo = TvOptionInfo(text = stringResource(text))

/** 标题包含 / 排除照存的写一句 */
@Composable
private fun tvSubscribeKeywords(media: TvSubscribeMediaPrefs): String = buildList {
    if (media.include.isNotEmpty()) add(stringResource(Lang.tv_subscribe_pref_include, media.include.joinToString(stringResource(Lang.list_separator))))
    if (media.exclude.isNotEmpty()) add(stringResource(Lang.tv_subscribe_pref_exclude, media.exclude.joinToString(stringResource(Lang.list_separator))))
}.joinToString(" · ").ifEmpty { stringResource(Lang.tv_subscribe_prefs_keywords_none) }

/**
 * 版本偏好弹窗里各套改的类别、最低分辨率与字幕语言 ([edited]: 签 → 改成的样子) 跟存着的不一样的那几项存回去; 稍等一下再存 (连着按几下只存一次).
 * 别的几项 (标题包含 / 排除、分辨率的先后) 不经这里, 弹窗开着时在 Web 控制台或设置里改的照存着的.
 */
@Composable
internal fun TvSubscribeMediaPrefsAutosave(model: TvSubscribeModel, edited: Map<TvSubscribePrefsTab, TvSubscribeMediaPrefs>) {
    LaunchedEffect(edited) {
        if (edited.isEmpty()) return@LaunchedEffect
        delay(TV_SUBSCRIBE_RULE_SAVE_DELAY)
        for ((tab, media) in edited) tvSubscribeSaveMediaPrefs(model, tab, media)
    }
}

/** [edited] 里跟 [tab] 那一套存着的不一样的类别、最低分辨率、字幕语言当场存上 (见 [TvSubscribeMediaPrefsAutosave]) */
internal suspend fun tvSubscribeSaveMediaPrefs(model: TvSubscribeModel, tab: TvSubscribePrefsTab, edited: TvSubscribeMediaPrefs) {
    val stored = model.mediaPrefsOf(tab) ?: return
    if (edited.kinds != stored.kinds) model.setPrefKinds(tab, edited.kinds)
    if (!edited.customResolutions && (stored.customResolutions || edited.minHeight != stored.minHeight)) model.setPrefMinHeight(tab, edited.minHeight)
    if (edited.subtitles != stored.subtitles) model.setPrefSubtitles(tab, edited.subtitles)
}

/** 最低分辨率的几档; 0 = 不限 */
internal val TV_SUBSCRIBE_PREFS_HEIGHTS = listOf(0, 720, 1080, 2160)

/** 版本偏好弹窗多宽 (左边一项一行, 右边一栏写聚焦那一项的意思) */
private val TV_SUBSCRIBE_PREFS_DIALOG_WIDTH = TV_SUBSCRIBE_DIALOG_WIDE

/** 版本偏好弹窗最高占屏高多少: 九行加标题在 1080p 电视上差不多放得下, 少滚一点 */
private const val TV_SUBSCRIBE_PREFS_DIALOG_HEIGHT_FRACTION = 0.94f

/** 关键字那一行存的值最宽多少 (再长截断, 后面的提示照样写得下) */
private val TV_SUBSCRIBE_PREFS_KEYWORDS_MAX_WIDTH = 200.dp

/**
 * 设置里「版本偏好」: 改了当场存的版本偏好弹窗 (不针对哪一部, 底下只写改了当场生效), 关掉回设置. 关掉时还没存的偏好在订阅流程的作用域里存
 * (设置的浮层这时已经撤了).
 */
@Composable
fun TvSubscribePrefsFromSettings(onDismiss: () -> Unit) {
    val flow = LocalTvSubscribeFlow.current
    if (flow == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    TvSubscribeEditPrefsDialog(subjectId = null, flow.model, flow.scope, onDismiss)
}
