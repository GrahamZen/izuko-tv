/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.serialization.json.jsonPrimitive
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.ui.mediafetch.MediaSourceResultPresentation
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class RemoteSourcesResponseCacheTest {
    @Test
    fun `poll reuses encoded responses and invalidates on source state and full search changes`() {
        val cache = RemoteSourcesResponseCache()
        val source = MediaSourceResultPresentation(
            instanceId = "a", mediaSourceId = "web", state = MediaSourceFetchState.Idle,
            info = MediaSourceInfo(displayName = "a"), kind = MediaSourceKind.WEB, totalCount = 0, isPreferred = false,
        )
        val initial = listOf(source)
        val first = cache.response(null, emptyList(), null, initial, false)
        val v = first.getValue("v").jsonPrimitive.content
        val same = cache.response(v, emptyList(), null, initial, false)
        assertEquals("true", same.getValue("same").jsonPrimitive.content)
        assertSame(same, cache.response(v, emptyList(), null, initial, false))
        assertSame(first, cache.response(null, emptyList(), null, initial, false))
        val changed = listOf(source.copy(state = MediaSourceFetchState.Working))
        val next = cache.response(v, emptyList(), null, changed, false)
        assertNotSame(first, next)
        assertEquals(null, next["same"])
        assertEquals("true", cache.response(v, emptyList(), null, changed, true).getValue("fullSearch").jsonPrimitive.content)
    }
}
