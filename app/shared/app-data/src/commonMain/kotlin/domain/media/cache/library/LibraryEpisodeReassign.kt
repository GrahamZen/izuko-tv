/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.copyTo
import me.him188.ani.utils.io.delete
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.moveTo
import me.him188.ani.utils.io.name
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.resolveSibling
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/** 认集时片库里资源 [mediaId] 的一份: [from] 那一集的改认给 [to] 这一集; [to] 为 null = 删掉 */
internal class LibraryCopyChange(val mediaId: String, val from: MediaCacheMetadata, val to: MediaCacheMetadata?)

/** 片库那几份认集办到哪了 */
internal sealed interface LibraryReassignResult {
    /** 文件都改好了 (列表已照文件夹更新), 删掉的那几份藏着: 整串办成了 [LibraryReassignment.commit], 别处没办成 [LibraryReassignment.undo] */
    class Done(val reassignment: LibraryReassignment) : LibraryReassignResult

    /** 有一份正在搬 (见 [LibraryCacheMover]): 什么都没动 */
    data object Moving : LibraryReassignResult

    /** 有一份片库里没有了、那块盘读不了、没有说明文件 (认不出是这条资源的): 什么都没动 */
    data object Missing : LibraryReassignResult

    /** 改名出错: 已还原 */
    data object Failed : LibraryReassignResult
}

/**
 * 片库里认集改好的文件. 删掉的那几份 (连说明文件、字幕) 与改认的那几份原来的说明文件此时改成了以 `.` 开头的名字 (扫描不认), [commit] 才真删;
 * [undo] 照做过的倒着改回去 (新写的说明文件删掉). 两样都在 [LibraryMediaCacheStorage.withRescan] 里做, 做完照文件夹重新扫描
 */
internal class LibraryReassignment internal constructor(
    private val storage: LibraryMediaCacheStorage,
    private val renames: List<Pair<SystemPath, SystemPath>>,
    private val written: List<SystemPath>,
    private val discarded: List<SystemPath>,
) {
    suspend fun commit() = withContext(Dispatchers.IO_) {
        discarded.forEach { runCatching { it.delete() } }
    }

    suspend fun undo() = storage.withRescan {
        withContext(Dispatchers.IO_) { undoFiles(renames, written) }
    }
}

/**
 * 片库里几份一次改认 ([changes], 每一份照它自己的资源编号认). 先把涉及的视频连同说明文件、只有它用的字幕都改成以 `.` 开头的临时名字 (链里一份要的名字
 * 正被另一份占着也不撞), 再逐个改到那一集的名字 (那一集的基名被占着时 —— 同基名任何扩展名的视频、字幕、说明文件 —— 照 [freeLibraryBase] 加 (2)、(3)),
 * 写上改认后的说明文件; 删掉的那几份留在临时名字等 [LibraryReassignment.commit]. 以前留下的同基名几个视频共用的字幕 ([librarySubtitlesShared])
 * 原处留着: 改认的那份复制一份带走, 删掉的那份不带. 出错时倒着改回去 (复制的删掉).
 * 改到一半断电、拔盘留下的临时名字的文件扫描不认, 不另清 (几乎碰不上).
 */
internal suspend fun LibraryMediaCacheStorage.reassignCopies(changes: List<LibraryCopyChange>): LibraryReassignResult = withRescan {
    class Copy(val change: LibraryCopyChange, val video: SystemPath, val sidecar: LibrarySidecar)

    val roots = availableRoots()
    val copies = changes.map { change ->
        val entry = publishedEntry(change.mediaId, change.from) ?: return@withRescan LibraryReassignResult.Missing
        if (isMoving(entry)) return@withRescan LibraryReassignResult.Moving
        val root = roots[entry.place] ?: return@withRescan LibraryReassignResult.Missing
        val video = root.resolve(entry.relativePath)
        val sidecar = withContext(Dispatchers.IO_) { if (video.exists()) readLibrarySidecarFile(video) else null }
            ?.takeIf { it.save.origin.mediaId == change.mediaId } ?: return@withRescan LibraryReassignResult.Missing
        Copy(change, video, sidecar)
    }
    val renames = ArrayList<Pair<SystemPath, SystemPath>>()
    val written = ArrayList<SystemPath>()
    val discarded = ArrayList<SystemPath>()
    try {
        withContext(Dispatchers.IO_) {
            fun rename(from: SystemPath, to: SystemPath) {
                from.moveTo(to)
                renames += from to to
            }

            fun hiddenOf(file: SystemPath) = file.resolveSibling(".${file.name}$REASSIGN_SUFFIX")
            // 先都藏起来, 再逐个放到位; 跟同基名别的视频共用的字幕不藏, 改认时复制
            val subtitlesOf = copies.associateWith { librarySubtitlesOwnedBy(it.video) }
            val sharedSubtitlesOf = copies.associateWith { copy -> librarySubtitleFilesOf(copy.video) - subtitlesOf.getValue(copy).toSet() }
            for (copy in copies) {
                rename(copy.video, hiddenOf(copy.video))
                librarySidecarOf(copy.video).takeIf { it.exists() }?.let { rename(it, hiddenOf(it)) }
                subtitlesOf.getValue(copy).forEach { rename(it, hiddenOf(it)) }
            }
            for (copy in copies) {
                val hiddenFiles = listOf(hiddenOf(copy.video), hiddenOf(librarySidecarOf(copy.video))) + subtitlesOf.getValue(copy).map { hiddenOf(it) }
                val to = copy.change.to
                if (to == null) {
                    discarded += hiddenFiles
                    continue
                }
                val extension = copy.video.name.substringAfterLast('.', "")
                val base = freeLibraryBase(checkNotNull(libraryDirOf(copy.video))) { MediaLibraryLayout.episodeBaseName(to, it) }
                val target = copy.video.resolveSibling("$base.$extension")
                val oldBase = copy.video.name.substringBeforeLast('.')
                // 还是原来那个文件: 种子里的路径照旧记着
                writeLibrarySidecar(target, copy.sidecar.save.copy(metadata = to), copy.sidecar.pathInTorrent)
                written += librarySidecarOf(target)
                subtitlesOf.getValue(copy).forEach { subtitle -> rename(hiddenOf(subtitle), target.resolveSibling(base + subtitle.name.removePrefix(oldBase))) }
                sharedSubtitlesOf.getValue(copy).forEach { subtitle ->
                    val copied = target.resolveSibling(base + subtitle.name.removePrefix(oldBase))
                    written += copied
                    subtitle.copyTo(copied)
                }
                rename(hiddenOf(copy.video), target)
                discarded += hiddenOf(librarySidecarOf(copy.video))
                logger.info { "Media library: ${copy.video.name} of ${copy.change.mediaId} is now episode ${to.episodeId} as ${target.name}" }
            }
        }
    } catch (e: CancellationException) {
        withContext(Dispatchers.IO_) { undoFiles(renames, written) }
        throw e
    } catch (e: Exception) {
        logger.warn(e) { "Media library: failed to reassign ${changes.map { it.mediaId to it.from.episodeId }}, undoing" }
        withContext(Dispatchers.IO_) { undoFiles(renames, written) }
        return@withRescan LibraryReassignResult.Failed
    }
    LibraryReassignResult.Done(LibraryReassignment(this, renames, written, discarded))
}

/** 倒着改回 [renames] 做过的, 删掉新写的 [written] (改回不了的留着, 下次扫描照文件夹认) */
private fun undoFiles(renames: List<Pair<SystemPath, SystemPath>>, written: List<SystemPath>) {
    written.forEach { runCatching { it.delete() } }
    renames.asReversed().forEach { (from, to) -> runCatching { to.moveTo(from) } }
}

/** 认集时藏起来的文件名的后缀 (名字以 `.` 开头, 扫描不认) */
private const val REASSIGN_SUFFIX = ".izuko-reassign"

private val logger = logger<LibraryMediaCacheStorage>()
