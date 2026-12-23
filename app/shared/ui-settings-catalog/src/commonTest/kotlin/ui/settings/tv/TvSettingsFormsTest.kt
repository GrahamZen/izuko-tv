/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.models.preference.PikPakConfig
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.repository.torrent.TrackerSubscriptionEntry
import me.him188.ani.app.data.repository.user.PreferencesRepositoryImpl
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_settings_form_danmaku_rule_disabled
import me.him188.ani.app.ui.lang.tv_settings_form_danmaku_rule_status
import me.him188.ani.app.ui.lang.tv_settings_form_invalid_regex
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_status_disabled
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_status_no_password
import me.him188.ani.app.ui.lang.tv_settings_form_pikpak_status_signed_in
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_empty_list
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_entry
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_entry_failed
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_entry_never
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_entry_stale
import me.him188.ani.app.ui.lang.tv_settings_form_trackers_total
import me.him188.ani.app.ui.settings.tabs.network.ProxyUIMode
import me.him188.ani.app.ui.settings.tabs.network.toUIConfig
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 要打字的设置的表单 ([TvSettingsForms]): 按内存里的设置仓库真存一遍 —— 校验不过整次不存、多行去空去重、密码只写不读、
 * 存地址顺带切过去; 以及不碰仓库的几段 (PikPak 换账号、tracker 订阅的状态).
 */
class TvSettingsFormsTest {
    private val repository = PreferencesRepositoryImpl(MemoryDataStore(emptyPreferences()))

    @BeforeTest
    fun setUp() {
        startKoin { modules(module { single<SettingsRepository> { repository } }) }
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
    }

    /** 代理方式跟着表单 (控制台画在输入框上面): 地址空着时没有「自定义」 (出厂带着默认地址, 所以有); 改成不用时地址与账号都留着, 再选回来接着用 */
    @Test
    fun `proxy mode can be turned off and back on without losing the address`() = runTest {
        val form = TvSettingsForms.proxy
        val choice = form.choice!!
        suspend fun options() = choice.options().map { it.first }
        assertTrue(form.load().values.getValue("url").isNotBlank())
        assertEquals(listOf("DISABLED", "SYSTEM", "CUSTOM"), options())

        assertTrue(form.save(mapOf("url" to "")).ok)
        assertEquals(listOf("DISABLED", "SYSTEM"), options())

        assertTrue(form.save(mapOf("url" to "http://192.168.1.2:7890", "username" to "u", "password" to "p")).ok)
        assertEquals(listOf("DISABLED", "SYSTEM", "CUSTOM"), options())
        assertEquals("CUSTOM", choice.current())

        assertTrue(choice.select("DISABLED").ok)
        assertEquals("DISABLED", choice.current())
        assertEquals("http://192.168.1.2:7890", form.load().values["url"])
        assertTrue(choice.select("CUSTOM").ok)
        val config = repository.proxySettings.flow.first().toUIConfig()
        assertEquals(ProxyUIMode.CUSTOM, config.mode)
        assertEquals("p", config.manualPassword)
    }

    @Test
    fun `a lines form saves nothing when one line is invalid`() = runTest {
        val form = TvSettingsForms.peerIpRules
        val bad = form.save(mapOf("lines" to "10.0.0.1\nnot an ip"))
        assertFalse(bad.ok)
        assertEquals(emptyList(), repository.torrentPeerConfig.flow.first().localRule.blockedIpPattern)

        assertTrue(form.save(mapOf("lines" to " 10.0.0.1 \n\n10.0.0.1\n10.0.12.*")).ok)
        assertEquals(listOf("10.0.0.1", "10.0.12.*"), repository.torrentPeerConfig.flow.first().localRule.blockedIpPattern)
        assertEquals("10.0.0.1\n10.0.12.*", form.load().values["lines"])
    }

    /** Peer 规则逐行检查: IP 规则用过滤时同一个解析器, 正则要编译得过 (写错的正则会让建过滤器时抛异常) */
    @Test
    fun `peer rules are checked line by line`() = runTest {
        assertTrue(TvSettingsForms.peerIpRules.save(mapOf("lines" to "10.0.0.1/24\n10.0.12.*\n10.0.24.100-200\nff06:1234::cafe-dead\n\n")).ok)
        assertEquals(4, repository.torrentPeerConfig.flow.first().localRule.blockedIpPattern.size)

        assertTrue(TvSettingsForms.peerIpBlackList.save(mapOf("lines" to "1.2.3.4\n2001:db8::1")).ok)
        assertFalse(TvSettingsForms.peerIpBlackList.save(mapOf("lines" to "example.com")).ok)

        for (form in listOf(TvSettingsForms.peerIdRules, TvSettingsForms.peerClientRules)) {
            assertTrue(form.save(mapOf("lines" to "-HP[0-9]{4}-\ngo\\.torrent(\\sdev)?")).ok)
            assertFalse(form.save(mapOf("lines" to "-XL\n(unclosed")).ok)
        }
        assertEquals(listOf("-HP[0-9]{4}-", "go\\.torrent(\\sdev)?"), repository.torrentPeerConfig.flow.first().localRule.blockedClientRegex)
    }

    @Test
    fun `tracker subscriptions take web addresses one per line`() = runTest {
        val form = TvSettingsForms.trackerSubscriptions
        assertFalse(form.save(mapOf("lines" to "udp://a.example:1337/announce")).ok)
        assertTrue(form.save(mapOf("lines" to " https://a.example/best.txt \n\nhttp://b.example/list\n")).ok)
        assertEquals("https://a.example/best.txt\nhttp://b.example/list", repository.anitorrentConfig.flow.first().trackerSubscriptionUrls)
    }

    @Test
    fun `alliance lists accept commas as separators`() = runTest {
        assertTrue(TvSettingsForms.preferredAlliances.save(mapOf("lines" to "A, B，C\nD")).ok)
        assertEquals(listOf("A", "B", "C", "D"), repository.defaultMediaPreference.flow.first().alliancePatterns)
    }

    /**
     * 偏好的字幕组选版本时当正则用 (审查第 41 条: 写错的一条让每一部都选不出版本): 每一条都要编译得过, 有一条不行整次不存, 说是哪一条.
     * 逗号分开写在一行里的也逐条查.
     */
    @Test
    fun `preferred subtitle groups must be valid regular expressions`() = runTest {
        val form = TvSettingsForms.preferredAlliances
        assertTrue(form.save(mapOf("lines" to "ANi\nLoliHouse|喵萌")).ok)
        val bad = form.save(mapOf("lines" to "ANi, *\n北宇治"))
        assertFalse(bad.ok)
        assertEquals(tvText(Lang.tv_settings_form_invalid_regex, "*"), bad.message)
        assertFalse(form.save(mapOf("lines" to "(unclosed")).ok)
        assertEquals(listOf("ANi", "LoliHouse|喵萌"), repository.defaultMediaPreference.flow.first().alliancePatterns, "写错的那一次一条都没存")
    }

    /** 排除的字幕组选版本时编译不了的照字面认 (compileUserPatterns), 不查 */
    @Test
    fun `excluded subtitle groups are not checked as regular expressions`() = runTest {
        assertTrue(TvSettingsForms.excludedAlliances.save(mapOf("lines" to "*\n(")).ok)
        assertEquals(listOf("*", "("), repository.defaultMediaPreference.flow.first().excludedAlliancePatterns)
    }

    @Test
    fun `trackers kept as one string are split into lines and joined back`() = runTest {
        val form = TvSettingsForms.extraTrackers
        assertFalse(form.save(mapOf("lines" to "tracker.example.com")).ok)
        assertTrue(form.save(mapOf("lines" to "udp://a:1\nhttps://b/announce")).ok)
        assertEquals("udp://a:1\nhttps://b/announce", repository.anitorrentConfig.flow.first().extraTrackers)
    }

    @Test
    fun `saving a proxy switches to it and clearing it stops using it`() = runTest {
        val form = TvSettingsForms.proxy
        val initial = repository.proxySettings.flow.first().toUIConfig().mode
        assertFalse(form.save(mapOf("url" to "not a proxy")).ok)
        assertEquals(initial, repository.proxySettings.flow.first().toUIConfig().mode)

        assertTrue(form.save(mapOf("url" to "http://192.168.1.2:7890", "username" to "u", "password" to "p")).ok)
        val saved = repository.proxySettings.flow.first().toUIConfig()
        assertEquals(ProxyUIMode.CUSTOM, saved.mode)
        assertEquals("p", saved.manualPassword)

        // 密码只写不读: 读出来不给, 只说存过; 留空再存保持原来的
        val loaded = form.load()
        assertNull(loaded.values["password"])
        assertTrue("password" in loaded.secretsSet)
        assertTrue(form.save(mapOf("url" to "http://192.168.1.2:7890", "username" to "u", "password" to "")).ok)
        assertEquals("p", repository.proxySettings.flow.first().toUIConfig().manualPassword)

        assertTrue(form.save(mapOf("url" to "")).ok)
        val cleared = repository.proxySettings.flow.first().toUIConfig()
        assertEquals(ProxyUIMode.DISABLED, cleared.mode)
        assertEquals("", cleared.manualUrl)
    }

    private val signedIn = PikPakConfig(
        enabled = true,
        username = "a@example.com",
        password = "old",
        refreshToken = "token",
        legacyNoticeAnswered = true,
    )

    @Test
    fun `a new pikpak username clears the session and takes the password typed with it`() {
        assertEquals(
            signedIn.copy(username = "b@example.com", password = "new", refreshToken = "", legacyNoticeAnswered = false),
            TvSettingsForms.pikpakCredentials(signedIn, " b@example.com ", "new"),
        )
        // 没填密码: 旧账号的密码不留给新账号
        assertEquals(
            signedIn.copy(username = "b@example.com", password = "", refreshToken = "", legacyNoticeAnswered = false),
            TvSettingsForms.pikpakCredentials(signedIn, "b@example.com", ""),
        )
    }

    @Test
    fun `a new pikpak password clears the session and a blank one keeps everything`() {
        assertEquals(signedIn.copy(password = "new", refreshToken = ""), TvSettingsForms.pikpakCredentials(signedIn, "a@example.com", "new"))
        assertNull(TvSettingsForms.pikpakCredentials(signedIn, "a@example.com", ""))
    }

    @Test
    fun `clearing the pikpak username removes the account but not the switch`() {
        val cleared = TvSettingsForms.pikpakCredentials(signedIn, "", "typed")!!
        assertEquals("", cleared.username)
        assertEquals("", cleared.password)
        assertEquals("", cleared.refreshToken)
        assertTrue(cleared.enabled)
    }

    @Test
    fun `the pikpak password is never loaded into the form`() = runTest {
        repository.pikpakConfig.set(signedIn)
        val data = TvSettingsForms.pikpak.load()
        assertEquals("a@example.com", data.values["username"])
        assertNull(data.values["password"])
        assertTrue("password" in data.secretsSet)
    }

    @Test
    fun `pikpak status says what is missing and whether it is switched on`() {
        val resolver = TvTextResolver { res ->
            when (res) {
                Lang.tv_settings_form_pikpak_status_signed_in -> "signed in"
                Lang.tv_settings_form_pikpak_status_no_password -> "no password"
                Lang.tv_settings_form_pikpak_status_disabled -> "%1\$s, off"
                else -> "?"
            }
        }
        assertEquals("signed in", resolver.resolve(TvSettingsForms.pikpakStatus(signedIn)))
        assertEquals("no password, off", resolver.resolve(TvSettingsForms.pikpakStatus(PikPakConfig(username = "x"))))
    }

    @Test
    fun `each tracker subscription says how its last fetch went`() {
        assertNull(trackerSubscriptionStatus(emptyList()))
        val status = trackerSubscriptionStatus(
            listOf(
                TrackerSubscriptionEntry("https://a", listOf("udp://1", "udp://2"), fetchedAtMillis = 10),
                TrackerSubscriptionEntry("https://b", listOf("udp://2", "udp://3"), fetchedAtMillis = 20, error = "timeout"),
                TrackerSubscriptionEntry("https://c", error = TrackerSubscriptionEntry.EMPTY_LIST),
                TrackerSubscriptionEntry("https://d"),
            ),
            time = { "T$it" },
        )!!
        val resolver = TvTextResolver { res ->
            when (res) {
                Lang.tv_settings_form_trackers_total -> "total %1\$d"
                Lang.tv_settings_form_trackers_entry -> "%1\$s ok %2\$d at %3\$s"
                Lang.tv_settings_form_trackers_entry_stale -> "%1\$s stale (%2\$s) %3\$s %4\$d"
                Lang.tv_settings_form_trackers_entry_failed -> "%1\$s failed (%2\$s)"
                Lang.tv_settings_form_trackers_entry_never -> "%1\$s never"
                Lang.tv_settings_form_trackers_empty_list -> "empty"
                else -> "?"
            }
        }
        assertEquals(
            listOf("total 3", "https://a ok 2 at T10", "https://b stale (timeout) T20 2", "https://c failed (empty)", "https://d never"),
            resolver.resolve(status).lines(),
        )
    }

    @Test
    fun `danmaku rule status lists the rules and marks the ones switched off`() {
        assertNull(TvSettingsForms.danmakuRuleStatus(emptyList()))
        val status = TvSettingsForms.danmakuRuleStatus(
            listOf(
                DanmakuRegexFilter(id = "1", name = "", regex = "abc", enabled = true),
                DanmakuRegexFilter(id = "2", name = "", regex = "x+", enabled = false),
            ),
        )!!
        val resolver = TvTextResolver { res ->
            when (res) {
                Lang.tv_settings_form_danmaku_rule_status -> "%1\$d rules"
                Lang.tv_settings_form_danmaku_rule_disabled -> "%1\$s off"
                else -> "?"
            }
        }
        assertEquals(listOf("2 rules", "abc", "x+ off"), resolver.resolve(status).lines())
    }

    @Test
    fun `every form has its own key`() {
        val keys = TvSettingsForms.all.map { it.key }
        assertEquals(keys.distinct(), keys)
    }

    @Test
    fun `lines are trimmed and deduplicated`() {
        assertEquals(listOf("a", "b"), splitFormLines(" a \n\nb\na"))
        assertEquals(listOf("a", "b", "c"), splitFormLines("a,b，c", splitCommas = true))
        assertEquals(listOf("a,b"), splitFormLines("a,b"))
    }
}
