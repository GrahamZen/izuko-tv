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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.Flow
import me.him188.ani.app.domain.media.cache.engine.TorrentFilesState
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.tv_source_detail_pick
import me.him188.ani.app.ui.lang.tv_subscribe_version_change_file
import me.him188.ani.app.ui.lang.tv_subscribe_version_episodes
import me.him188.ani.app.ui.lang.tv_subscribe_version_episodes_failed
import me.him188.ani.app.ui.lang.tv_subscribe_version_episodes_label
import me.him188.ani.app.ui.lang.tv_subscribe_version_episodes_loading
import me.him188.ani.app.ui.lang.tv_subscribe_version_episodes_none
import me.him188.ani.app.ui.lang.tv_subscribe_version_matched_file
import me.him188.ani.app.ui.lang.tv_subscribe_version_resource
import me.him188.ani.app.ui.subject.episode.tv.source.TvDetailsButton
import me.him188.ani.app.ui.subject.episode.tv.source.TvDetailsDialog
import me.him188.ani.app.ui.subject.episode.tv.source.TvSourceDetailField
import me.him188.ani.app.ui.subject.episode.tv.source.rememberTvSourceStrings
import me.him188.ani.app.ui.subject.episode.tv.source.mediaFields
import me.him188.ani.datasources.api.EpisodeSort
import org.jetbrains.compose.resources.stringResource

/**
 * 版本列表里长按一个版本开的详情 (同订阅详情里一集的详情, 见 [TvDetailsDialog]): 标题是完整的版本名, 底下类别 · 到第几集 · 每集多大 · 早晚;
 * 下面是这个版本代表的那条资源的各项, 多一项「资源」写它的原名 (看得出是哪一季、哪个字幕组发的; 与版本名一样时不写): 几个字的各项排成小格在上,
 * 「资源」在下面整行的那几项里排第一 (字幕组、来源、链接之前); [folderEpisodes] 时网盘版本多一行「包含剧集」(打开时现场列那个文件夹, 一个文件夹里放着连播的几季时
 * 只算这一部的, 见 [TvSubscribeModel.episodesInVersion]). 底下右边「选择」([onPick]) 同在列表里点这一行; [note] 写在信息底下 (现在订的这次没列到之类).
 * 上下键换上一个 / 下一个 (照列表里的先后, [versions]; 首尾循环, 按住接着换、到头停住, 见 [tvCarouselTarget]).
 * 给了 [filesOf] 的 (单集资源列表) BT 资源多一项「匹配的文件」: 开着时才取种子信息 (关掉就停), 写匹配到的文件或取的进度、取不到、没找到
 * (见 [tvMatchedFileOf]; 每个文件一行的那种写那一行的文件); 取到了「选择」左边多一颗「更换文件…」([onChangeFile], 见 TvSubscribeEpisodeFiles.kt).
 */
@Composable
internal fun TvSubscribeVersionDetailsDialog(
    versions: List<TvSubscribeVersion>,
    initial: TvSubscribeVersion,
    subjectId: Int,
    model: TvSubscribeModel,
    onPick: (TvSubscribeVersion) -> Unit,
    onDismiss: () -> Unit,
    folderEpisodes: Boolean = true,
    note: (TvSubscribeVersion) -> String = { "" },
    filesOf: ((TvSubscribeVersion) -> Flow<TorrentFilesState>?)? = null,
    onChangeFile: ((TvSubscribeVersion, TorrentFilesState.Listed) -> Unit)? = null,
) {
    // 看的是哪个版本照它自己认, 不照下标: 列表每来一批会重排, 照下标的话内容自己换成别的版本, 按「选择」订的也成了换过去的那个
    var shown by remember { mutableStateOf(initial.identity()) }
    var last by remember { mutableStateOf(initial) }
    val index = tvSubscribeVersionIndex(versions, shown)
    // 重列后列表里暂时没有它: 接着显示上一回的内容
    val version = versions.getOrNull(index) ?: last
    SideEffect { last = version }
    val texts = rememberTvSubscribeVersionTexts()
    val kindLabels = rememberTvSubscribeKindLabels()
    val sourceStrings = rememberTvSourceStrings()
    val key = version.key
    val drive = folderEpisodes && version.kind == SourceCategory.DRIVE
    var read by remember(key) { mutableStateOf(false) }
    val episodes by produceState<List<EpisodeSort>?>(null, key, drive) {
        if (drive) value = model.episodesInVersion(subjectId, version.lineage)
        read = true
    }
    val episodesValue = when {
        !read -> stringResource(Lang.tv_subscribe_version_episodes_loading)
        episodes == null -> stringResource(Lang.tv_subscribe_version_episodes_failed)
        episodes!!.isEmpty() -> stringResource(Lang.tv_subscribe_version_episodes_none)
        else -> stringResource(Lang.tv_subscribe_version_episodes, tvEpisodeRuns(episodes!!, stringResource(Lang.list_separator)), episodes!!.size)
    }
    val media = version.item
    // 种子里的文件: 开着时才取, 换一条资源重取, 关掉就停. 只按这条资源 (它的编号) 认: 版本列表刷新后同一个版本换了代表的资源 (同组的修正版) 也重取;
    // 不按 [filesOf] 这个函数认, 调用方重组换了一个函数也不重取, 否则正在取的会话被关掉重开, 只有磁力的永远等不到限时
    val currentFilesOf by rememberUpdatedState(filesOf)
    val resource = media?.mediaId
    val filesFlow = remember(resource, filesOf == null) { currentFilesOf?.invoke(version) }
    // 取到的连同它是哪条资源的记着: 换了资源、新的还没取到时不拿上一条的写、不跟着新资源交下去 (见 tvFilesOfShown)
    val listing by produceState<Pair<String?, TorrentFilesState>?>(null, filesFlow) { filesFlow?.collect { value = resource to it } }
    val files = tvFilesOfShown(listing?.first, listing?.second, resource)
    val matchedText = filesFlow?.let { tvMatchedFileText(version.file, files ?: TorrentFilesState.Fetching) }
    val fields = buildList {
        media?.originalTitle?.takeIf { it.isNotBlank() && it != version.label }?.let { add(TvSourceDetailField(stringResource(Lang.tv_subscribe_version_resource), it)) }
        matchedText?.let { add(TvSourceDetailField(stringResource(Lang.tv_subscribe_version_matched_file), it)) }
        if (drive) add(TvSourceDetailField(stringResource(Lang.tv_subscribe_version_episodes_label), episodesValue))
        media?.let { addAll(mediaFields(it, sourceStrings, listOf(version.sourceName).filter { name -> name.isNotBlank() })) }
    }
    // 这次没列到、只照订阅记的名字补的那条没有到第几集与大小, 只写类别
    val subtitle = if (version.latestSort.isEmpty()) kindLabels[version.kind].orEmpty() else tvSubscribeVersionDetail(version, texts, kindLabels[version.kind].orEmpty())
    TvDetailsDialog(
        title = version.label,
        subtitle = subtitle,
        badges = emptyList(),
        fields = fields,
        note = note(version),
        buttons = listOfNotNull(
            (files as? TorrentFilesState.Listed)?.takeIf { it.files.isNotEmpty() && onChangeFile != null }?.let { listed ->
                TvDetailsButton(stringResource(Lang.tv_subscribe_version_change_file)) { onChangeFile?.invoke(version, listed) }
            },
            TvDetailsButton(stringResource(Lang.tv_source_detail_pick)) { onPick(version) },
        ),
        position = "${if (index >= 0) index + 1 else "–"} / ${versions.size}",
        onNavigate = { delta, held -> tvCarouselTarget(index.coerceAtLeast(0), versions.size, delta, held)?.let { shown = versions[it].identity() } },
        onDismiss = onDismiss,
    )
}

/**
 * 认一个版本用的 (列表每来一批会重排、换上新的对象): 版本的键 (线索); 照本机记录补的那一行 ([TvSubscribeVersion.localCopy]) 是那一份的资源编号
 * (同一条线索上查到的可能是别的种子); 同一条资源每个文件一行的再带上那个文件
 */
internal fun TvSubscribeVersion.identity(): String {
    val base = if (localCopy) "copy|${item?.mediaId}" else key
    return file?.let { "$base|${it.path}" } ?: base
}

/** [versions] 里 [shown] (见 [identity]) 那个版本的下标; 列表里已经没有它为 -1 */
internal fun tvSubscribeVersionIndex(versions: List<TvSubscribeVersion>, shown: String): Int = versions.indexOfFirst { it.identity() == shown }

/** 一串集数用 [separator] 连成「1–14、16」: 连续的普通集并成一段, 特别篇 (没有序号的) 照原样接在后面. */
internal fun tvEpisodeRuns(sorts: List<EpisodeSort>, separator: String): String {
    val runs = mutableListOf<ClosedFloatingPointRange<Float>>()
    for (number in sorts.mapNotNull { it.number }.distinct().sorted()) {
        val last = runs.lastOrNull()
        if (last != null && number - last.endInclusive == 1f) runs[runs.lastIndex] = last.start..number else runs += number..number
    }
    val text = { n: Float -> if (n % 1f == 0f) n.toInt().toString() else n.toString() }
    val numbered = runs.map { if (it.start == it.endInclusive) text(it.start) else "${text(it.start)}–${text(it.endInclusive)}" }
    return (numbered + sorts.filter { it.number == null }.map { it.toString() }).joinToString(separator)
}
