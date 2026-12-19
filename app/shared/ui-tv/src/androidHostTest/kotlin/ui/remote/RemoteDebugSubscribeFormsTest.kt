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
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.SubscribeConfirms
import me.him188.ani.app.domain.subscription.SubscribeDefaults
/** 控制台订阅调试接口的表单: 开关与设置的解析校验、`subscribe/open` 打开哪一支. */
class RemoteDebugSubscribeFormsTest {
    @Test
    fun `a regex with commas stays one entry`() {
        assertEquals(listOf("/S0[12]{1,2}/"), remoteKeywords("/S0[12]{1,2}/"))
        assertEquals(listOf("ANi", "LoliHouse", "/S0[12]{1,2}/", "喵萌"), remoteKeywords("ANi, LoliHouse\n/S0[12]{1,2}/,喵萌"))
        // 正则里转义的 / 不算结尾
        assertEquals(listOf("/a\\/b,c/", "d"), remoteKeywords("/a\\/b,c/,d"))
    }

    @Test
    fun `switches take 1 or true and reject anything else`() {
        assertEquals(true, remoteFlag("1"))
        assertEquals(false, remoteFlag("false"))
        assertNull(remoteFlag(null))
        assertFailsWith<IllegalArgumentException> { remoteFlag("yes") }
    }

    @Test
    fun `the download mode is read ignoring case`() {
        assertEquals(DownloadMode.AUTO, remoteDownloadModeOf("mode", "auto"))
        assertEquals(DownloadMode.OFF, remoteDownloadModeOf("mode", " OFF "))
        assertNull(remoteDownloadModeOf("mode", null))
        assertFailsWith<IllegalArgumentException> { remoteDownloadModeOf("mode", "later") }
    }

    @Test
    fun `the defaults change one kind at a time and keep the rest`() {
        val current = SubscribeDefaults(airing = DownloadMode.OFF, finished = DownloadMode.AUTO)
        fun change(vararg form: Pair<String, String>) = remoteDefaultsChange(mapOf(*form))?.invoke(current)
        // 都没给: 不改
        assertNull(change())
        assertEquals(current.copy(finished = DownloadMode.OFF), change("finished.mode" to "off"))
        assertEquals(current.copy(airing = DownloadMode.AUTO), change("unfinished.mode" to "auto"))
        // 哪一项认不出就抛错, 什么都不改
        assertFailsWith<IllegalArgumentException> { change("unfinished.mode" to "later") }
    }

    @Test
    fun `confirmations change together or one kind at a time`() {
        val current = SubscribeConfirms(delete = false)
        fun change(all: Boolean? = null, unsubscribe: Boolean? = null, delete: Boolean? = null) =
            remoteConfirmsChange(all, unsubscribe, delete)?.invoke(current)
        // 都没给: 不改
        assertNull(change())
        // confirm: 两类一起
        assertEquals(SubscribeConfirms.None, change(all = false))
        assertEquals(SubscribeConfirms.All, change(all = true))
        // 只给一类: 别的类不动
        assertEquals(SubscribeConfirms(unsubscribe = false, delete = false), change(unsubscribe = false))
        assertEquals(SubscribeConfirms.All, change(delete = true))
        // 一起给: 单类的盖过两类一起的
        assertEquals(SubscribeConfirms(unsubscribe = true, delete = false), change(all = false, unsubscribe = true))
    }

    private fun open(vararg fields: Pair<String, String>, subscribed: Boolean = false) = remoteSubscribeOpenOf(mapOf(*fields), subscribed)

    @Test
    fun `an unknown flow is rejected`() {
        assertIs<RemoteSubscribeOpen.Rejected>(open("what" to "subscrib", "subject" to "1"))
        assertIs<RemoteSubscribeOpen.Rejected>(open("subject" to "1"))
    }

    @Test
    fun `flows open only where the menu offers them`() {
        // 没订阅时菜单里是「订阅」
        assertEquals(RemoteSubscribeOpen.Subscribe(1), open("what" to "subscribe", "subject" to "1"))
        assertIs<RemoteSubscribeOpen.Rejected>(open("what" to "subscribe", "subject" to "1", subscribed = true))
        // 订阅着时「订阅」打勾 (再点是取消订阅), 多「订阅详情」
        assertEquals(RemoteSubscribeOpen.Detail(1), open("what" to "detail", "subject" to "1", subscribed = true))
        assertIs<RemoteSubscribeOpen.Rejected>(open("what" to "detail", "subject" to "1"))
        assertEquals(RemoteSubscribeOpen.Unsubscribe(1), open("what" to "unsubscribe", "subject" to "1", subscribed = true))
        assertIs<RemoteSubscribeOpen.Rejected>(open("what" to "unsubscribe", "subject" to "1"))
        assertEquals(RemoteSubscribeOpen.Onboarding, open("what" to "onboarding"))
    }

    @Test
    fun `the download and settings dialogs of the detail open whether or not the work is subscribed`() {
        for (subscribed in listOf(true, false)) {
            assertEquals(RemoteSubscribeOpen.Downloads(1), open("what" to "downloads", "subject" to "1", subscribed = subscribed))
            assertEquals(RemoteSubscribeOpen.Settings(1), open("what" to "settings", "subject" to "1", subscribed = subscribed))
        }
        assertIs<RemoteSubscribeOpen.Rejected>(open("what" to "downloads"))
    }

    @Test
    fun `subscribing by default opens only where the show is not subscribed yet`() {
        assertEquals(RemoteSubscribeOpen.ByDefault(1), open("what" to "default", "subject" to "1"))
        assertIs<RemoteSubscribeOpen.Rejected>(open("what" to "default", "subject" to "1", subscribed = true))
        assertIs<RemoteSubscribeOpen.Rejected>(open("what" to "default"))
    }
}
