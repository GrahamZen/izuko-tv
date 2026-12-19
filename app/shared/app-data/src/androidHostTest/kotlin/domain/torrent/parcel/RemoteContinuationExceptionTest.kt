/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.parcel

import java.io.IOException
import java.net.ConnectException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * BT 服务里出的错传回应用 (A214): 网络出错的 (连同起因) 到了应用这边照样是 [IOException], 下载监督才分得出连不上; 别的照旧.
 */
class RemoteContinuationExceptionTest {
    @Test
    fun `a network failure in the torrent service is still an IOException in the app`() {
        val connect = ConnectException("Failed to connect to /127.0.0.1:8899").toRemoteContinuationException()
        assertTrue(connect.ioFailure)
        assertIs<IOException>(connect.smartCast())
        // 包了一层的也认
        val wrapped = IllegalStateException("fetching the torrent failed", ConnectException("timeout")).toRemoteContinuationException()
        assertIs<IOException>(wrapped.smartCast())
        // 别的错不当成连不上
        val other = IllegalArgumentException("bad torrent").toRemoteContinuationException()
        assertFalse(other.ioFailure)
        assertIs<RemoteContinuationException>(other.smartCast())
    }
}
