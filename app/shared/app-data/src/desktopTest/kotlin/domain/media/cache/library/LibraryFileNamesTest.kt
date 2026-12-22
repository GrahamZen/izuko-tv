/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.library

import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.name
import me.him188.ani.utils.io.toKtPath
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** 片库里一份视频与它的字幕、说明文件共用一个基名, 同一集几份各占一个 ([freeLibraryBase]); 以前留下的共用字幕删、挪时留着 */
class LibraryFileNamesTest {
    @TempDir
    lateinit var dir: File

    private fun file(name: String) = File(dir, "番 [bgm-1]/$name").apply { parentFile.mkdirs(); writeText(name) }

    @Test
    fun `moving into a folder whose base name is taken by another container or a subtitle picks a numbered name`() {
        val root = dir.toKtPath().inSystem
        file("番 - 01 [bgmep-11].mp4")
        assertEquals("番 [bgm-1]/番 - 01 [bgmep-11] (2).mkv", freeLibraryRelativePath(root, "番 [bgm-1]/番 - 01 [bgmep-11].mkv"))
        file("番 - 02 [bgmep-12].chs.ass")
        assertEquals("番 [bgm-1]/番 - 02 [bgmep-12] (2).mkv", freeLibraryRelativePath(root, "番 [bgm-1]/番 - 02 [bgmep-12].mkv"))
        // 对照: 基名没人占着照原名; 以 . 开头的临时文件不算
        file(".番 - 03 [bgmep-13].mkv.moving")
        assertEquals("番 [bgm-1]/番 - 03 [bgmep-13].mkv", freeLibraryRelativePath(root, "番 [bgm-1]/番 - 03 [bgmep-13].mkv"))
    }

    @Test
    fun `subtitles shared by videos of the same base name belong to none of them`() {
        val mp4 = file("番 - 01 [bgmep-11].mp4")
        val mkv = file("番 - 01 [bgmep-11].mkv")
        file("番 - 01 [bgmep-11].chs.ass")
        file("番 - 01 [bgmep-11].mkv.izuko.json")
        assertEquals(emptyList(), librarySubtitlesOwnedBy(mkv.toKtPath().inSystem))
        assertEquals(emptyList(), librarySubtitlesOwnedBy(mp4.toKtPath().inSystem))
        // 对照: 只有它自己 (说明文件不算别的视频)
        val alone = file("番 - 02 [bgmep-12].mkv")
        file("番 - 02 [bgmep-12].mkv.izuko.json")
        val own = file("番 - 02 [bgmep-12].chs.ass")
        assertEquals(listOf(own.name), librarySubtitlesOwnedBy(alone.toKtPath().inSystem).map { it.name })
    }
}
