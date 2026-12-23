/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepository
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepositoryImpl
import me.him188.ani.app.data.repository.user.PreferencesRepositoryImpl
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 控制台「弹幕屏蔽词」卡片 ([RemoteDanmakuRules]): 照网页发的请求改内存里的仓库; 卡片在页面里, 文案都有译文. */
class RemoteDanmakuRulesTest {
    private val settings: SettingsRepository = PreferencesRepositoryImpl(MemoryDataStore(mutablePreferencesOf()))
    private val rules: DanmakuRegexFilterRepository = DanmakuRegexFilterRepositoryImpl(
        MemoryDataStore(
            listOf(
                DanmakuRegexFilter(id = "a", name = "", regex = "spoiler", enabled = true),
                DanmakuRegexFilter(id = "b", name = "long", regex = "^.{40,}$", enabled = false),
            ),
        ),
    )

    @BeforeTest
    fun setUp() {
        startKoin {
            modules(
                module {
                    single { settings }
                    single { rules }
                },
            )
        }
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
    }

    private fun request(body: String?): JsonObject = RemoteSettings.handle(
        LanHttpRequest(if (body == null) "GET" else "POST", RemoteDanmakuRules.PATH, "", body.orEmpty().toByteArray()),
    )!!

    private fun JsonObject.on(id: String) =
        getValue("rules").jsonArray.map { it.jsonObject }.first { it.getValue("id").jsonPrimitive.content == id }.getValue("on").jsonPrimitive.boolean

    private fun JsonObject.flag(name: String) = getValue(name).jsonPrimitive.boolean

    @Test
    fun `the master switch and single rules are changed separately`() = runBlocking {
        assertTrue(request(null).flag("enabled"))

        val off = request("op=enable&id=&on=")
        assertTrue(off.flag("ok"))
        assertFalse(off.flag("enabled"))
        assertFalse(settings.danmakuFilterConfig.flow.first().enableRegexFilter)
        assertTrue(off.on("a"))

        assertTrue(request("op=toggle&id=b&on=1").on("b"))
        assertEquals(listOf(true, true), rules.flow.first().map { it.enabled })
        assertFalse(settings.danmakuFilterConfig.flow.first().enableRegexFilter)
    }

    @Test
    fun `deleting removes only that rule`() = runBlocking {
        assertTrue(request("op=delete&id=a").flag("ok"))
        assertEquals(listOf("b"), rules.flow.first().map { it.id })
        // 电视上已经删掉的那条, 网页还停在旧的列表上
        assertFalse(request("op=delete&id=a").flag("ok"))
        assertFalse(request("op=unknown&id=b").flag("ok"))
        assertEquals(listOf("b"), rules.flow.first().map { it.id })
    }

    @Test
    fun `the card holds the add form and its texts are translated`() {
        val page = renderRemoteControlPage(initialTab = "settings", searchFormHtml = "", requestSectionHtml = "")
        assertContains(page, DANMAKU_RULES_SCRIPT)
        assertContains(page, DANMAKU_RULES_STYLE)
        assertContains(page, "if (window.loadDanmakuRules) window.loadDanmakuRules();")
        // 加规则的表单画在这张卡片里, 清单那边照旧有这一张, 网页不再另画
        assertContains(page, "if (f.key !== 'danmakuRule') (by[f.page] || by.play).push(f);")
        assertContains(DANMAKU_RULES_SCRIPT, "{ form: 'danmakuRule', regex: input.value }")
        val keys = REMOTE_I18N_TABLE.map { it.zh }.toSet()
        val texts = Regex("""(?<![\w.])T\('([^']+)'""").findAll(DANMAKU_RULES_SCRIPT).map { it.groupValues[1] }.toList()
        assertTrue(texts.size > 5)
        for (t in texts) assertTrue(t in keys, "没有译文：$t")
    }
}
