/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import me.him188.ani.app.domain.media.cache.engine.TorrentFilesState
import me.him188.ani.app.domain.media.cache.engine.TorrentVideoFile
import me.him188.ani.app.domain.subscription.EpisodeFileChange
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelContent
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_episode_video_loading_torrent_metadata
import me.him188.ani.app.ui.lang.tv_subscribe_change_file_confirm
import me.him188.ani.app.ui.lang.tv_subscribe_change_file_delete_done
import me.him188.ani.app.ui.lang.tv_subscribe_change_file_delete_unfinished
import me.him188.ani.app.ui.lang.tv_subscribe_change_file_title
import me.him188.ani.app.ui.lang.tv_subscribe_episode_files_also_matched_tag
import me.him188.ani.app.ui.lang.tv_subscribe_episode_files_fallback_tag
import me.him188.ani.app.ui.lang.tv_subscribe_episode_files_matched_tag
import me.him188.ani.app.ui.lang.tv_subscribe_episode_files_title
import me.him188.ani.app.ui.lang.tv_subscribe_version_no_episode_file
import me.him188.ani.app.ui.lang.tv_subscribe_version_torrent_unavailable
import me.him188.ani.app.ui.lang.tv_subscribe_versions_this_copy_tag
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import org.jetbrains.compose.resources.stringResource

/*
 * 单集资源列表 (更换资源… / 选择资源…) 里 BT 资源种子里的文件 (领域层的 TorrentFileListing):
 * - 长按一行开的详情里多一项「匹配的文件」: 打开时才取种子信息 (取的时候写「正在获取种子信息」), 取到后写匹配到的文件 (种子里的路径 · 大小),
 *   一个都对不上写「未找到本集对应的文件」, 取不到写「暂时无法获取种子信息」([tvMatchedFileOf]); 取到了多一颗「更换文件…」, 开 [TvSubscribeEpisodeFilesDialog]
 *   列种子里的视频, 挑了照 [tvEpisodeVersionPickOf] 提交所选文件, 要换掉已下好的文件时先确认归属.
 * - 同一条资源对得上这一集的不止一个文件时, 列表里每个文件一行 ([tvSubscribeVersionsWithFiles]): 只在已经知道文件列表的资源上 (长按取过的, 不联网),
 *   名字下面写各自文件名里认出的集数, 行键、「当前下载」照那个文件认.
 */

/** 长按的详情里「匹配的文件」那一项 */
internal sealed interface TvMatchedFile {
    /** 正在获取种子信息 */
    data object Fetching : TvMatchedFile

    /** 取不到种子信息 */
    data object Unavailable : TvMatchedFile

    /** 取到了, 一个都对不上这一集 */
    data object NotFound : TvMatchedFile

    /** 匹配到的那个 */
    data class Found(val file: TorrentVideoFile) : TvMatchedFile
}

/** 匹配到的是哪个: 这一集缓存过的照它取的那个 ([TorrentFilesState.Listed.cachedPath]); 否则建缓存会取的那个 ([TorrentFilesState.Listed.defaultPath]) 对得上这一集才算 */
internal fun tvMatchedFileOf(state: TorrentFilesState): TvMatchedFile = when (state) {
    TorrentFilesState.Fetching -> TvMatchedFile.Fetching
    TorrentFilesState.Unavailable -> TvMatchedFile.Unavailable
    is TorrentFilesState.Listed -> state.cachedPath?.let { path -> state.files.firstOrNull { it.path == path } }?.let(TvMatchedFile::Found)
        ?: state.files.firstOrNull { it.path == state.defaultPath && it.matches }?.let(TvMatchedFile::Found)
        ?: TvMatchedFile.NotFound
}

/** 「匹配的文件」那一项写的: 文件名 (在这个种子的全部文件 [paths] 当中写的名字, 见 [tvTorrentFileNames]; 一行放不下时截掉的正是要核对的文件名, 不写文件夹) · 大小 */
internal fun tvTorrentFileText(file: TorrentVideoFile, paths: List<String>): String = "${tvTorrentFileName(file.path, paths)} · ${file.size.bytes}"

/** 「匹配的文件」那一项: 每个文件一行的那种写那一行的文件 [rowFile]; 别的照种子的情况 [state] ([tvMatchedFileOf]) */
@Composable
internal fun tvMatchedFileText(rowFile: TorrentVideoFile?, state: TorrentFilesState): String =
    when (val shown = rowFile?.let(TvMatchedFile::Found) ?: tvMatchedFileOf(state)) {
        TvMatchedFile.Fetching -> stringResource(Lang.subject_episode_video_loading_torrent_metadata)
        TvMatchedFile.Unavailable -> stringResource(Lang.tv_subscribe_version_torrent_unavailable)
        TvMatchedFile.NotFound -> stringResource(Lang.tv_subscribe_version_no_episode_file)
        is TvMatchedFile.Found -> tvTorrentFileText(shown.file, (state as? TorrentFilesState.Listed)?.files?.map { it.path }.orEmpty())
    }

/**
 * 列表里的版本 [versions] 照已经知道的文件列表 ([known]: 资源 id → 那条资源种子里的文件) 展开: 对得上这一集的文件不止一个的, 每个文件一行
 * ([TvSubscribeVersion.file]); 别的照原样一行
 */
internal fun tvSubscribeVersionsWithFiles(versions: List<TvSubscribeVersion>, known: Map<String, TorrentFilesState.Listed>): List<TvSubscribeVersion> =
    versions.flatMap { version ->
        val matching = version.item?.mediaId?.let(known::get)?.files.orEmpty().filter { it.matches }
        if (matching.size < 2) listOf(version) else matching.map { version.copy(file = it) }
    }

/** [version] 是不是 [current] 那个版本 (展开成每个文件一行的照它展开前认) */
internal fun tvSubscribeIsVersion(version: TvSubscribeVersion, current: TvSubscribeVersion?): Boolean =
    current != null && (version === current || (version.file != null && version.copy(file = null) == current))

/**
 * 「更换文件…」开的列表 (叠在版本详情上, 同框): 标题「选择文件 · 第 N 集」([sort]), 种子里的视频 [listed] 一个一行 (名字是种子里的路径,
 * 小字是大小); 缓存过的标「当前下载」, 没有匹配时标出「默认下载」的文件, 打开时落在铺浅底的那一行. 按确定交 [onPick], 按返回 [onDismiss].
 */
@Composable
internal fun TvSubscribeEpisodeFilesDialog(
    listed: TorrentFilesState.Listed,
    sort: String,
    onPick: (TorrentVideoFile) -> Unit,
    onDismiss: () -> Unit,
) {
    val texts = TvEpisodeFileTexts(
        cached = stringResource(Lang.tv_subscribe_versions_this_copy_tag),
        matched = stringResource(Lang.tv_subscribe_episode_files_matched_tag),
        fallback = stringResource(Lang.tv_subscribe_episode_files_fallback_tag),
        alsoMatched = stringResource(Lang.tv_subscribe_episode_files_also_matched_tag),
    )
    val matched = (tvMatchedFileOf(listed) as? TvMatchedFile.Found)?.file?.path
    val items = tvEpisodeFileItems(listed, matched, texts)
    val content = TvNativeListPanelContent(
        header = TvNativeDialogHeader(stringResource(Lang.tv_subscribe_episode_files_title, sort)),
        items = items,
        landing = TvNativeLanding(target = items.firstOrNull { it.highlighted }?.key, fallback = listOfNotNull(items.firstOrNull()?.key), token = listed),
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            listed.files.firstOrNull { tvEpisodeFileKey(it.path) == id }?.let(onPick)
        }
    }
    AniCenteredPanelDialog(onDismissRequest = onDismiss, title = null, maxWidth = TV_SUBSCRIBE_DIALOG_WIDE, stackSameFrame = true) {
        TvNativeListPanel(content, listener, Modifier.fillMaxHeight())
    }
}

/** 文件列表各行标签的字 */
@Immutable
internal class TvEpisodeFileTexts(val cached: String, val matched: String, val fallback: String, val alsoMatched: String)

/** 高亮本机或默认取的文件, 其它对得上这集的也标明。退回取第一个视频不代表匹配到了这集 (A83、A172)。 */
internal fun tvEpisodeFileItems(listed: TorrentFilesState.Listed, matched: String?, texts: TvEpisodeFileTexts): List<TvNativeListItem.Choice> {
    val names = tvTorrentFileNames(listed.files.map { it.path })
    return listed.files.map { file ->
        TvNativeListItem.Choice(
            key = tvEpisodeFileKey(file.path),
            label = names[file.path] ?: file.path,
            detail = file.size.bytes.toString(),
            tag = when (file.path) {
                listed.cachedPath -> texts.cached
                matched -> texts.matched
                listed.defaultPath -> texts.fallback
                else -> if (file.matches) texts.alsoMatched else ""
            },
            highlighted = file.path == (matched ?: listed.defaultPath),
            aside = true,
        )
    }
}

/**
 * 种子里各文件 ([paths], 完整路径) 在列表里写的名字: 路径最后一段 —— 合集的文件多半在同一个长文件夹下, 写全路径每行前面一长段相同、后面截掉就分不开;
 * 最后一段同名的几个 (不同文件夹) 各自带上上一层文件夹
 */
internal fun tvTorrentFileNames(paths: List<String>): Map<String, String> {
    val segments = paths.associateWith { it.split('/', '\\') }
    val clashing = segments.values.groupingBy { it.last() }.eachCount().filterValues { it > 1 }.keys
    return segments.mapValues { (_, parts) -> if (parts.last() in clashing) parts.takeLast(2).joinToString("/") else parts.last() }
}

/** [path] 在 [paths] (同一个种子里的全部文件) 当中写的名字, 见 [tvTorrentFileNames] */
internal fun tvTorrentFileName(path: String, paths: List<String>): String =
    tvTorrentFileNames(if (path in paths) paths else paths + path).getValue(path)

private fun tvEpisodeFileKey(path: String): String = "file-$path"

/** 长按资源列表里的一行能列种子里的文件的那条资源: 只有 BT 资源有 (在线、网盘的没有文件入口, 详情里不写「匹配的文件」); 别的为 null */
internal fun tvTorrentFilesTarget(version: TvSubscribeVersion): Media? = version.item?.takeIf { it.kind == MediaSourceKind.BitTorrent }

/**
 * 详情里取到的文件列表 [listed] (连同它是哪条资源的 [listedFor]) 能不能当这一刻显示的这条资源 [shown] 的用: 版本列表刷新后同一个版本换了代表的资源 (同组的修正版),
 * 上一条资源的文件列表不能拿来写「匹配的文件」、也不能跟着新资源交下去 (「更换文件…」照它开); 新的还没取到时照在取写
 */
internal fun tvFilesOfShown(listedFor: String?, listed: TorrentFilesState?, shown: String?): TorrentFilesState? = listed?.takeIf { listedFor == shown }

/**
 * 等「更换文件？」确认的那一次 (一开始那一集的那份在网盘, 订阅回了 [EpisodeFileChange.NEEDS_DELETE]): 交出去的那一串 [submit],
 * 要删的那一份的文件名 [cachedName], 那一份下好了没有 [finished]
 */
@Immutable
internal class TvFileChange(val submit: TvFileChainStep.Submit, val cachedName: String, val finished: Boolean)

/**
 * 「更换文件？」: 只在那一份不能改指时弹 (搬进片库的、网盘、在线的; 能改指的直接改, 不弹). 下载的确认就是删除的确认, 不看「操作前确认 · 删除下载」的开关;
 * 说明用错误色写清删什么 (下好的「将删除已下载的文件「A」…」, 没下完的「将停止并删除未完成的下载「A」…」), 按钮靠右「取消」「删除并下载」(错误色),
 * 一打开落「取消」. 确认了交 [onConfirm] (带删除再办一次).
 */
@Composable
internal fun TvSubscribeChangeFileConfirm(change: TvFileChange, onConfirm: () -> Unit, onCancel: () -> Unit) {
    TvSubscribeSummaryConfirmDialog(
        title = stringResource(Lang.tv_subscribe_change_file_title),
        body = "",
        warning = stringResource(
            if (change.finished) Lang.tv_subscribe_change_file_delete_done else Lang.tv_subscribe_change_file_delete_unfinished,
            change.cachedName,
        ),
        confirmLabel = stringResource(Lang.tv_subscribe_change_file_confirm),
        onConfirm = onConfirm,
        onCancel = onCancel,
        danger = true,
    )
}
