/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import me.him188.ani.app.ui.settings.tv.TvFormPage
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 「设置」标签: 分类列表与各组卡片对得上; 设置清单里的表单 (见 [RemoteSettingsForms]) 按 page 有地方画,
 * 并提交到 [RemoteSettings] 认的路径.
 */
class RemoteControlPageSettingsTest {
    private val page = renderRemoteControlPage(
        initialTab = "settings",
        searchFormHtml = "",
        requestSectionHtml = "",
    )

    /**
     * 第一屏的每一行都有对应的一组卡片, 各张卡片的容器都归进了某一组 (没归进去的卡片在网页上就看不到了).
     */
    @Test
    fun `general settings are grouped behind a category list`() {
        val rows = Regex("""<button type="button" class="set-nav-row" data-group="(\w+)">""")
            .findAll(page).map { it.groupValues[1] }.toList()
        val groups = Regex("""<div class="set-group" data-group="(\w+)" hidden>\n(.*?)\n</div>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(page)
            .associate { m ->
                m.groupValues[1] to Regex("""<div id="(set-[\w-]+)"></div>""").findAll(m.groupValues[2]).map { it.groupValues[1] }.toList()
            }

        assertEquals(rows, groups.keys.toList())
        // 搜索时各组对得上的卡片平铺成一页, 每组前面有组名小标题
        for (g in groups.keys) assertContains(page, "<div class=\"set-group\" data-group=\"$g\" hidden>\n<h2 class=\"set-group-h\">")
        assertContains(page, """<input type="search" id="set-q" placeholder="搜索设置" aria-label="搜索设置" autocomplete="off">""")
        assertEquals(
            mapOf(
                "account" to listOf("set-profiles", "set-account", "set-history"),
                "play" to listOf("set-forms-play", "set-dmrules", "set-dmservers"),
                "subscribe" to listOf("set-subscribe"),
                "network" to listOf("set-forms-network", "set-bangumi"),
                "device" to listOf("set-look", "set-front", "set-keep"),
                "feedback" to listOf("set-feedback"),
                "maintain" to listOf("set-update", "set-logs", "set-perf", "set-backup", "set-migrate"),
            ),
            groups,
        )
    }

    /** 「调试」组只在 debug 包的页面里有, 排在最后, 卡片提交到调试接口. */
    @Test
    fun `debug group only exists in debug builds`() {
        val debugPage = renderRemoteControlPage(
            initialTab = "settings",
            searchFormHtml = "",
            requestSectionHtml = "",
            debugTools = true,
        )
        val rows = Regex("""<button type="button" class="set-nav-row" data-group="(\w+)">""").findAll(debugPage).map { it.groupValues[1] }.toList()
        assertEquals("debug", rows.last())
        assertContains(debugPage, "<div class=\"set-group\" data-group=\"debug\" hidden>\n<h2 class=\"set-group-h\">调试</h2>\n<div id=\"set-debug\"></div>\n</div>")
        assertContains(debugPage, "if (dbgBox) bindDebug(dbgBox);")
        assertContains(debugPage, "post('api/settings/debug/set', { key: key, value: value })")
        assertFalse(page.contains("data-group=\"debug\""))
    }

    /**
     * 表单按 page 分到「播放与弹幕」「网络」两组与数据源标签的 BT 页: 每个 page 都有容器, 三处都提交到表单的两个接口;
     * 缓存放在哪、片库只在电视上改 (有引导), 不在网页上.
     */
    @Test
    fun `catalog forms are rendered by page and saved through the form endpoints`() {
        val boxes = mapOf(TvFormPage.Play to "set-forms-play", TvFormPage.Network to "set-forms-network", TvFormPage.Bt to "src-bt")
        assertEquals(TvFormPage.entries.toSet(), boxes.keys)
        for ((formPage, box) in boxes) {
            assertContains(page, """<div id="$box"></div>""")
            assertContains(page, "${formPage.id}: document.getElementById('$box')")
            assertContains(page, "bindForms(formBoxes.${formPage.id});")
        }
        assertContains(page, "renderForms(d.forms);")
        assertContains(page, "post('api/settings/form/save', data)")
        assertContains(page, "post('api/settings/form/action', { form: f.getAttribute('data-form'), action: b.getAttribute('data-faction') })")
        // 密码框不回显已存的密码
        assertContains(page, """'<input type="password" name="' + esc(x.id) + '" autocomplete="new-password"' + ph + '>'""")
        assertTrue("data-group=\"storage\"" !in page)
    }

    /** 设置备份走 RemoteSettingsBackup 的两个接口 */
    @Test
    fun `backup card uses its endpoints`() {
        assertContains(page, SETTINGS_EXTRAS_SCRIPT)
        assertContains(SETTINGS_EXTRAS_SCRIPT, "getJson('${RemoteSettingsBackup.LIST_PATH}', 20000)")
        assertContains(SETTINGS_EXTRAS_SCRIPT, "post('${RemoteSettingsBackup.EXPORT_PATH}', { pick: ")
        assertContains(SETTINGS_EXTRAS_SCRIPT, "send('${RemoteSettingsBackup.OPEN_PATH}', 'text/plain', text)")
        assertContains(SETTINGS_EXTRAS_SCRIPT, "send('${RemoteSettingsBackup.IMPORT_PATH}', 'application/json', ")
    }

    /** 网页上新加的文案都在译文表里 (英文页面不会漏出简体) */
    @Test
    fun `new card texts are translated`() {
        val keys = REMOTE_I18N_TABLE.map { it.zh }.toSet()
        val texts = Regex("""(?<![\w.])T\('([^']+)'""").findAll(SETTINGS_EXTRAS_SCRIPT).map { it.groupValues[1] }.toList()
        assertTrue(texts.size > 5)
        for (t in texts) assertTrue(t in keys, "没有译文：$t")
    }

    /** 「反馈」那一组: 卡片脚本在页面里, 进组时读一次; 网页上的文案与分类行的静态文字都在译文表里 */
    @Test
    fun `feedback group is wired and translated`() {
        assertContains(page, FEEDBACK_SCRIPT)
        assertContains(page, "if (g === 'feedback' && window.loadFeedback) window.loadFeedback();")
        val keys = REMOTE_I18N_TABLE.map { it.zh }.toSet()
        val texts = Regex("""(?<![\w.])T\('([^']+)'""").findAll(FEEDBACK_SCRIPT).map { it.groupValues[1] }.toList()
        assertTrue(texts.size > 10)
        for (t in texts) assertTrue(t in keys, "没有译文：$t")
        for (t in listOf("反馈", "故障反馈，以及标题 logo、对应作品修正的处理进度")) assertTrue(t in keys, "没有译文：$t")
    }

    /** 「最近改过」在首页最上面 (搜索框下面), 脚本在页面里, 首页画出来时跟着画; 账号、反馈、维护几组不记. */
    @Test
    fun `recently changed settings row is on the home page`() {
        assertContains(page, "<div id=\"set-home\">\n<div id=\"set-recent\" hidden></div>\n<div class=\"card set-nav set-me\">")
        assertContains(page, SETTINGS_RECENT_SCRIPT)
        assertContains(page, "if (!q && !g && window.paintRecentSettings) window.paintRecentSettings();")
        assertContains(SETTINGS_RECENT_SCRIPT, "var SKIP = { account: true, feedback: true, maintain: true };")
        val keys = REMOTE_I18N_TABLE.map { it.zh }.toSet()
        for (t in Regex("""(?<![\w.])T\('([^']+)'""").findAll(SETTINGS_RECENT_SCRIPT).map { it.groupValues[1] }) {
            assertTrue(t in keys, "没有译文：$t")
        }
    }

    /**
     * 停在「订阅」组时刷新页面 (地址 `#settings/subscribe`): 开页按地址落进这一组的那段, 切完标签后读一次订阅设置
     * (进「设置」标签时那批加载不含它, 平时只在点进这一组时读), 不然这一组是空的.
     * 测的是渲染出来的页面脚本这一层 (落组那段里有这一句、在切标签之后): 测试里没有 JS 引擎, 脚本没在这里跑.
     */
    @Test
    fun `landing on the subscribe group by address loads its settings`() {
        val landing = page.substring(page.indexOf("if (h0.indexOf('settings/') === 0) {"))
        val switched = landing.indexOf("show(TABS.indexOf(h0) >= 0 ? h0 : INITIAL_TAB);")
        val loads = landing.indexOf("if (cur === 'settings' && setGroup === 'subscribe' && window.loadSubscribeSettings) window.loadSubscribeSettings();")
        assertTrue(switched >= 0, "开页落组那段要在切标签")
        assertTrue(loads > switched, "落进「订阅」组时要在切完标签后读订阅设置 (读的函数是后面的脚本登记的)")
    }
}

