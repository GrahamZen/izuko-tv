/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.mutableStateOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 电视详情页圆钮行里的「订阅详情」(用户 12-14 定, 换掉「Bangumi」那颗): 这部订阅着才出; 「订阅」总开关关着、订阅还没读出来时不出.
 * 从它进订阅详情再返回, 焦点回到它 (用户 12-14 定), 不落「开始观看」; 在订阅详情里取消了订阅、它不在了, 落在圆钮行里接替它位置的那一颗 (「反馈」).
 */
class TvSubscribeDetailCapsuleTest {
    @Test
    fun `the button shows for a subscribed work`() {
        assertTrue(tvSubscribeDetailCapsuleShown(enabled = true, subscribed = true))
    }

    @Test
    fun `the button is hidden for a work not subscribed`() {
        assertFalse(tvSubscribeDetailCapsuleShown(enabled = true, subscribed = false))
    }

    @Test
    fun `the button is hidden while the subscriptions are not read yet`() {
        assertFalse(tvSubscribeDetailCapsuleShown(enabled = true, subscribed = null))
    }

    @Test
    fun `the button is hidden when subscriptions are turned off`() {
        assertFalse(tvSubscribeDetailCapsuleShown(enabled = false, subscribed = true))
    }

    @Test
    fun `returning after the button lands back on the button`() {
        val back = TvSubscribeDetailReturn(mutableStateOf(false), focus = null) { true }
        back.left()
        assertEquals(back.key, back.landing())
    }

    @Test
    fun `the landing on the button is given once`() {
        val back = TvSubscribeDetailReturn(mutableStateOf(false), focus = null) { true }
        back.left()
        back.landing()
        assertNull(back.landing())
    }

    @Test
    fun `leaving the page some other way keeps the page landing`() {
        val back = TvSubscribeDetailReturn(mutableStateOf(false), focus = null) { true }
        assertNull(back.landing())
    }

    @Test
    fun `a button gone after unsubscribing lands on the button now in its place`() {
        val back = TvSubscribeDetailReturn(mutableStateOf(false), focus = null) { false }
        back.left()
        assertEquals(back.successorKey, back.landing())
    }

    @Test
    fun `the landing in its place is given once too`() {
        var shown = false
        val back = TvSubscribeDetailReturn(mutableStateOf(false), focus = null) { shown }
        back.left()
        back.landing()
        assertNull(back.landing())
        shown = true
        assertNull(back.landing())
    }

    @Test
    fun `the pending return survives in the saved state`() {
        val saved = mutableStateOf(false)
        TvSubscribeDetailReturn(saved, focus = null) { true }.left()
        val rebuilt = TvSubscribeDetailReturn(saved, focus = null) { true }
        assertEquals(rebuilt.key, rebuilt.landing())
    }
}
