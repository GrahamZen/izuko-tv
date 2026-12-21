/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 认集弹窗每一环问的是种子里的哪个文件 ([torrentPathOf]) */
class EpisodeFileChainTest {
    @Test
    fun `a copy in the torrent folder is the file it took`() {
        assertEquals("Show - 02.mkv", torrentPathOf(DisplacedCopy.InTorrent("Show - 02.mkv")))
    }

    @Test
    fun `a copy in the media library is the file recorded when it moved in`() {
        assertEquals("Show/Show - 01.mkv", torrentPathOf(DisplacedCopy.InLibrary("Show/Show - 01.mkv")))
    }

    // 片库里没记路径的 (原有的、外面放进去的) 当外部放进去的, 认不出是哪个文件
    @Test
    fun `a copy in the media library without a recorded path or a cloud copy is not recognized`() {
        assertNull(torrentPathOf(DisplacedCopy.InLibrary(null)))
        assertNull(torrentPathOf(DisplacedCopy.CloudOnly))
    }
}
