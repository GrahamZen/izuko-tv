/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.media

import android.media.MediaCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerTraceTest {
    @Test
    fun `a burst of events is cut off and the next window tells how many were not recorded`() {
        val limiter = PlayerTrace.BurstLimiter(maxEvents = 2, windowMillis = 1_000)
        assertEquals(0, limiter.next(5_000))
        assertEquals(0, limiter.next(5_100))
        assertNull(limiter.next(5_200))
        assertNull(limiter.next(5_900))
        assertEquals(2, limiter.next(6_000))
        assertEquals(0, limiter.next(6_100))
    }

    @Test
    fun `a decoder taken back by the system does not mark the device`() {
        assertFalse(OffScreenDecoderFault.isFaultCode(MediaCodec.CodecException.ERROR_RECLAIMED))
        assertTrue(OffScreenDecoderFault.isFaultCode(0x80000000.toInt()))
        // 不是 CodecException (如解码器已经停了) 没有错误码, 照旧算
        assertTrue(OffScreenDecoderFault.isFaultCode(null))
    }
}
