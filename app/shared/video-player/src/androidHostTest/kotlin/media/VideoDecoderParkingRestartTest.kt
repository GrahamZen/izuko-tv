/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.media

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 画面回来时重建解码器的 seek ([VideoDecoderParking.restartPositionOf]): 不能 seek 到当前位置, media3 会把它当成不用做
 * (暂停时进度不走, 按播放后只有声音、画面停到下一个关键帧).
 */
class VideoDecoderParkingRestartTest {
    @Test
    fun `the restart seek goes one millisecond back`() {
        assertEquals(603_747, VideoDecoderParking.restartPositionOf(603_748))
    }

    @Test
    fun `at the very start the restart seek goes one millisecond forward`() {
        assertEquals(1, VideoDecoderParking.restartPositionOf(0))
    }
}
