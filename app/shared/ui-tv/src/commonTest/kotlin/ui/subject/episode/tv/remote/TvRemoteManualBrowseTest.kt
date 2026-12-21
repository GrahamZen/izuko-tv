/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.TestHttpMediaSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class TvRemoteManualBrowseTest {
    @Test
    fun `unchanged sources reuse their instances and a rename rebuilds just one`() {
        val a = RemoteManualSource("one", "web", "A")
        val b = RemoteManualSource("two", "web", "B")
        var builds = 0
        fun create(item: RemoteManualSource): MediaSourceInstance {
            builds++
            return MediaSourceInstance(
                item.instanceId, FactoryId(item.mediaSourceId), isEnabled = true, config = MediaSourceConfig.Default,
                source = TestHttpMediaSource(item.mediaSourceId, info = MediaSourceInfo(displayName = item.name)),
            )
        }
        val first = remoteManualInstances(emptyList(), listOf(a, b), ::create)
        val next = remoteManualInstances(first, listOf(b, a), ::create)
        assertSame(first[1], next[0])
        assertSame(first[0], next[1])
        assertEquals(2, builds)
        val renamed = remoteManualInstances(next, listOf(a.copy(name = "Z"), b), ::create)
        assertEquals("Z", renamed[0].source.info.displayName)
        assertSame(first[1], renamed[1])
        assertEquals(3, builds)
    }
}
