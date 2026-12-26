/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */


package me.him188.ani.app.ui.main

import kotlinx.serialization.json.Json
import me.him188.ani.app.domain.tvremote.sync.TvSyncConflict
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.ui.main.TvSyncValueText.Plain
import me.him188.ani.app.ui.main.TvSyncValueText.Switch
import kotlin.test.Test
import kotlin.test.assertEquals

/** 两边不一致的那几处怎么写给用户看 (见 TouchTvSyncConflicts.kt) */
class TouchTvSyncConflictsTest {
    private fun conflict(key: String, phone: String, tv: String) =
        TvSyncConflict(TvSyncItem.MEDIA_PREFERENCE, key, Json.parseToJsonElement(phone), Json.parseToJsonElement(tv))

    @Test
    fun `words the user wrote are shown and an empty list is not set`() = assertEquals(
        Plain("A、B") to Plain(""),
        tvSyncConflictValues(conflict("alliance", """{"alliance":null,"alliancePatterns":["A","B"]}""", """{"alliance":null,"alliancePatterns":[]}"""), "、"),
    )

    @Test
    fun `switches and numbers are shown`() {
        assertEquals(Switch(true) to Switch(false), tvSyncConflictValues(conflict("autoPlayNext", """{"autoPlayNext":true}""", """{"autoPlayNext":false}"""), "、"))
        assertEquals(
            Plain("1.5") to Plain("1.0"),
            tvSyncConflictValues(
                conflict("playbackSpeed", """{"rememberPlaybackSpeed":true,"playbackSpeed":1.5}""", """{"rememberPlaybackSpeed":true,"playbackSpeed":1.0}"""),
                "、",
            ),
        )
        // 存的是「显示没有字幕的」, 名字是「隐藏无字幕资源」
        assertEquals(
            Switch(false) to Switch(true),
            tvSyncConflictValues(conflict("withoutSubtitle", """{"showWithoutSubtitle":true}""", """{"showWithoutSubtitle":false}"""), "、"),
        )
    }

    @Test
    fun `codes and values that look the same are left out`() {
        assertEquals(null, tvSyncConflictValues(conflict("opEdSkipDuration", """{"opEdSkipDuration":"PT1M25S"}""", """{"opEdSkipDuration":"PT1M30S"}"""), "、"))
        assertEquals(null, tvSyncConflictValues(conflict("kindOrder", """{"kindOrder":["WEB","BT"]}""", """{"kindOrder":["BT","WEB"]}"""), "、"))
        assertEquals(
            null,
            tvSyncConflictValues(
                conflict("skipOpEd", """{"autoSkipOpEd":true,"skipOpEdMode":"A"}""", """{"autoSkipOpEd":true,"skipOpEdMode":"B"}"""),
                "、",
            ),
        )
    }

    @Test
    fun `order is shown from the first difference among sources both have`() = assertEquals(
        Plain("B → C → D…") to Plain("D → B → C…"),
        tvSyncConflictValues(
            conflict(
                "order",
                """["src:u|web|A","own:web|phone only","src:u|web|B","src:u|web|C","src:u|web|D","src:u|web|E"]""",
                """["src:u|web|A","src:u|web|D","src:u|web|B","src:u|web|C","src:u|web|E"]""",
            ),
            "、",
        ),
    )

    @Test
    fun `sources are called by their name when it is known`() {
        val names = mapOf("own:cloud-drive|webdav-1" to "My NAS", "src:u|web|b-id" to "Source B")
        assertEquals("My NAS", tvSyncConflictDetail(conflict("own:cloud-drive|webdav-1", "{}", "{}").copy(names = names)))
        assertEquals("http://nas:8096", tvSyncConflictDetail(conflict("own:jellyfin|http://nas:8096", "{}", "{}")))
        assertEquals(
            Plain("Source B → dmhy") to Plain("dmhy → Source B"),
            tvSyncConflictValues(conflict("order", """["src:u|web|b-id","src:u|dmhy|"]""", """["src:u|dmhy|","src:u|web|b-id"]""").copy(names = names), "、"),
        )
    }
}
