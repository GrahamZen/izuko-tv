/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/** 选源的「类型」一排 (见网页里的 srcTypes / srcTypeRow): 播放器标签与缓存选资源两处都接上, 文案有译文. */
class RemoteSourceTypeRowTest {
    private val page = renderRemoteControlPage(initialTab = "player", searchFormHtml = "", requestSectionHtml = "")

    @Test
    fun `player and cache pickers both show the type row`() {
        assertEquals(2, Regex("""window\.srcTypes\(""").findAll(page).count(), "播放器与缓存选资源两处都要按类型分")
        assertContains(page, "window.srcTypeRow(types, srcType, playSec, 'data-stype')")
        assertContains(page, "window.srcTypeRow(types, ccType, null, 'data-cctype')")
        assertEquals(2, Regex("""window\.srcByState\(""").findAll(page).count(), "选了一类之后两处都按状态排源胶囊")
        assertContains(page, ".src-type.on {")
    }

    @Test
    fun `type row texts are translated`() {
        for (key in listOf("需登录", "{0} 个异常", "这一类数据源没有匹配的结果", "本地", "网盘", "在线", "全部")) {
            assertContains(page, "T('$key'")
            REMOTE_I18N_TABLE.single { it.zh == key }
        }
    }
}
