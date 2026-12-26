/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TvSyncItemsNewerTest {
    private fun itemsAt(notice: String) = TvAppState.parse(Json.parseToJsonElement(notice).jsonObject).itemsAt

    @Test
    fun `only a later change on the TV calls for a sync`() {
        assertTrue(tvSyncItemsNewer(itemsAt("""{"itemsAt":20}"""), marker = 10, outdated = false))
        assertFalse(tvSyncItemsNewer(itemsAt("""{"itemsAt":10}"""), marker = 10, outdated = false))
        // 还没同步过的由第一次同步带上
        assertFalse(tvSyncItemsNewer(itemsAt("""{"itemsAt":20}"""), marker = null, outdated = false))
    }

    @Test
    fun `an old version is left alone until it is updated`() {
        assertFalse(tvSyncItemsNewer(itemsAt("{}"), marker = null, outdated = true))
        // 更新以后刚启动, 还没变过: 0
        assertTrue(tvSyncItemsNewer(itemsAt("""{"itemsAt":0}"""), marker = null, outdated = true))
    }
}
