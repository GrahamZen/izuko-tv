/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

/** 订阅页标签的先后 (同追番页可以排): 存的是名字, 读出来对齐到此刻的几格 */
class TvSubscribeTabOrderTest {
    @Test
    fun `never sorted means the default order with new works last`() {
        assertEquals(TvSubscribeTab.entries, tvSubscribeTabOrderOf(emptyList()))
        assertEquals(TvSubscribeTab.NewWorks, tvSubscribeTabOrderOf(emptyList()).last())
    }

    @Test
    fun `a saved order is kept and tabs it does not know are put back in their default place`() {
        val mine = listOf("Upcoming", "Airing", "NewWorks", "Finished")
        assertEquals(listOf(TvSubscribeTab.Upcoming, TvSubscribeTab.Airing, TvSubscribeTab.NewWorks, TvSubscribeTab.Finished), tvSubscribeTabOrderOf(mine))
        // 排的时候还没有「新作通知」那一格: 照默认顺序补在已完结紧后面; 认不出的名字丢掉
        assertEquals(
            listOf(TvSubscribeTab.Finished, TvSubscribeTab.NewWorks, TvSubscribeTab.Airing, TvSubscribeTab.Upcoming),
            tvSubscribeTabOrderOf(listOf("Finished", "Gone", "Airing", "Upcoming")),
        )
    }
}
