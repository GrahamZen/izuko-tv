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
import kotlin.test.assertNull

/**
 * 订阅流程画哪一层 ([tvSubscribeLayerOf]), 与简介里按了「查看详情」时收起来的那一串 ([TvSubscribePark]): 审查第 43 条 —— 在详情页上新开的
 * 订阅弹窗、转圈、取消订阅的确认照常画, 不等退回原来那一页才出来. 订阅弹窗 1 是原来那一层, 2 是在详情页上新开的.
 */
class TvSubscribeLayersTest {
    private val parked = listOf(TvSubscribePark(setOf(1L), intro = null))

    @Test
    fun `a subscribe dialog opened on the details page shows while the chain is put away`() {
        assertEquals(TvSubscribeLayer.Request(2), tvSubscribeLayerOf(listOf(1, 2), parked, introParent = null, unsubscribing = null, loading = null))
    }

    @Test
    fun `reading after pressing subscribe on the details page shows a spinner while the chain is put away`() {
        assertEquals(TvSubscribeLayer.Loading(7), tvSubscribeLayerOf(listOf(1), parked, introParent = null, unsubscribing = null, loading = 7))
    }

    @Test
    fun `an unsubscribe confirm opened on the details page shows while the chain is put away`() {
        assertEquals(TvSubscribeLayer.Unsubscribe(7), tvSubscribeLayerOf(listOf(1), parked, introParent = null, unsubscribing = 7, loading = null))
    }

    @Test
    fun `an intro opened on the new dialog shows over it`() {
        assertEquals(TvSubscribeLayer.Intro(2), tvSubscribeLayerOf(listOf(1, 2), parked, introParent = 2, unsubscribing = null, loading = null))
    }

    @Test
    fun `the chain put away is not drawn on the details page`() {
        assertNull(tvSubscribeLayerOf(listOf(1), parked, introParent = null, unsubscribing = null, loading = null))
    }

    @Test
    fun `with nothing put away the intro replaces the dialog that opened it`() {
        assertEquals(TvSubscribeLayer.Intro(1), tvSubscribeLayerOf(listOf(1), emptyList(), introParent = 1, unsubscribing = null, loading = null))
        assertEquals(TvSubscribeLayer.Request(1), tvSubscribeLayerOf(listOf(1), emptyList(), introParent = null, unsubscribing = null, loading = null))
        assertEquals(TvSubscribeLayer.Unsubscribe(1), tvSubscribeLayerOf(listOf(1), emptyList(), introParent = 1, unsubscribing = 1, loading = null))
    }

    /** 详情页上又经新弹窗的简介进了一层详情: 这次只收新开的那一层, 先收起来的那一份不重复记 */
    @Test
    fun `putting away again on a deeper details page takes only the dialogs opened since`() {
        assertEquals(TvSubscribePark(setOf(2L, 3L), intro = null), tvSubscribeParkOf(parked, listOf(1, 2, 3), intro = null))
        assertEquals(TvSubscribePark(setOf(1L), intro = null), tvSubscribeParkOf(emptyList(), listOf(1), intro = null))
    }
}
