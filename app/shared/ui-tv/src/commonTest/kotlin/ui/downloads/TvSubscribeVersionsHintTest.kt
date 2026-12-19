/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_version_change_hint
import me.him188.ani.app.ui.lang.tv_subscribe_versions_hint
import kotlin.test.Test
import kotlin.test.assertEquals

/** 版本列表上面那一句 ([tvSubscribeVersionsHint]): 选了版本会怎样 (产品设计 O7). */
class TvSubscribeVersionsHintTest {
    @Test
    fun `picking a version says later episodes use it`() {
        assertEquals(listOf(Lang.tv_subscribe_versions_hint), tvSubscribeVersionsHint(downloads = false))
    }

    @Test
    fun `a show that downloads also says downloaded and downloading episodes stay`() {
        assertEquals(listOf(Lang.tv_subscribe_versions_hint, Lang.tv_subscribe_version_change_hint), tvSubscribeVersionsHint(downloads = true))
    }
}
