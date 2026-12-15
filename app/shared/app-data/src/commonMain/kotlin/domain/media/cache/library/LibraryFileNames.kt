/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.library

import kotlinx.io.files.Path
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.absolutePath
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.list
import me.him188.ani.utils.io.name
import me.him188.ani.utils.io.resolve

/*
 * 片库条目文件夹里, 一份视频与它的说明文件 (`<视频名>.izuko.json`)、外挂字幕 (`<基名>.<标签>.<扩展名>`、`<基名>.<扩展名>`) 共用一个基名
 * (视频名去掉扩展名), 字幕照基名配到视频上 (见 librarySubtitleFilesOf). 同一集几份 (几条资源、MP4 与 MKV) 各占一个基名, 不共用:
 * 给一份挑名字的地方 (搬进片库、搬家等) 都照 [freeLibraryBase] 挑. 以前留下的同基名、扩展名不同的几个视频分不出字幕是谁的 ([librarySubtitlesShared]),
 * 删一个、挪一个时字幕留在原处 ([librarySubtitlesOwnedBy]).
 */

/** [dir] 里基名 [base] 被占着: 有以 `<base>.` 开头的文件 (同基名任何扩展名的视频、它的字幕与说明文件; 以 `.` 开头的临时文件不算) */
internal fun libraryBaseTaken(dir: SystemPath, base: String): Boolean =
    dir.exists() && dir.list().any { file -> file.name.let { !it.startsWith(".") && it.startsWith("$base.") } }

/** 第一个整套 (视频、字幕、说明文件) 都没被占着的基名: [baseOf] 照第几份给基名 (1 是原名, 往后加序号) */
internal fun freeLibraryBase(dir: SystemPath, baseOf: (copy: Int) -> String): String {
    var copy = 1
    while (libraryBaseTaken(dir, baseOf(copy))) copy++
    return baseOf(copy)
}

/** 搬家时 [relativePath] (相对片库根目录) 搬到 [root] 下用的相对路径: 基名被占着时在扩展名前加 ` (2)`、` (3)` (见 [freeLibraryBase]) */
internal fun freeLibraryRelativePath(root: SystemPath, relativePath: String): String {
    val dir = relativePath.substringBeforeLast('/', "")
    val name = relativePath.substringAfterLast('/')
    val base = name.substringBeforeLast('.')
    val extension = name.substringAfterLast('.', "")
    val free = freeLibraryBase(if (dir.isEmpty()) root else root.resolve(dir)) { copy -> if (copy == 1) base else "$base ($copy)" }
    return (if (dir.isEmpty()) "" else "$dir/") + if (extension.isEmpty()) free else "$free.$extension"
}

/** [video] 所在的条目文件夹 */
internal fun libraryDirOf(video: SystemPath): SystemPath? = Path(video.absolutePath).parent?.inSystem

/** 跟 [video] 同基名、扩展名不同的别的视频还在 (以前留下的): 外挂字幕分不出是谁的 */
internal fun librarySubtitlesShared(video: SystemPath): Boolean {
    val dir = libraryDirOf(video) ?: return false
    val base = video.name.substringBeforeLast('.')
    return dir.list().any { file ->
        val name = file.name
        name != video.name && !name.startsWith(".") && !name.endsWith(MediaLibraryLayout.SIDECAR_SUFFIX) &&
            name.substringBeforeLast('.') == base && name.substringAfterLast('.').lowercase() !in librarySubtitleExtensions
    }
}

/** 跟着 [video] 走的外挂字幕 (删它、挪它时一起删): 同基名还有别的视频时 ([librarySubtitlesShared]) 一个都不算, 原处留着 */
internal fun librarySubtitlesOwnedBy(video: SystemPath): List<SystemPath> =
    if (librarySubtitlesShared(video)) emptyList() else librarySubtitleFilesOf(video)
