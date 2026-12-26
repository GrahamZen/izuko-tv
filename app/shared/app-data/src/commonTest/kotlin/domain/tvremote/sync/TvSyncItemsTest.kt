/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote.sync

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.models.preference.CloudDriveAccount
import me.him188.ani.app.data.models.preference.DriveAddedShare
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.repository.media.ManualBrowseMemories
import me.him188.ani.app.data.repository.media.MediaSourceInstanceRepositoryImpl
import me.him188.ani.app.data.repository.media.MediaSourceSaves
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionsSaveData
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepositoryImpl
import me.him188.ani.app.data.repository.user.PreferencesRepositoryImpl
import me.him188.ani.app.domain.danmaku.server.DanmakuServerEntry
import me.him188.ani.app.domain.danmaku.server.DanmakuServerStore
import me.him188.ani.app.domain.media.continuation.MemorySubjectSourceStore
import me.him188.ani.app.domain.media.continuation.SubjectSourceTable
import me.him188.ani.app.domain.mediasource.MediaSourceTags
import me.him188.ani.app.domain.mediasource.instance.MediaSourceSave
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscription
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.tvremote.TvSyncIdentity
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createDirectories
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.platform.Uuid
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

/** 观看数据以外的内容: 几台手机与电视各一套数据, 手机那头跑 [syncWith]、电视那头跑 [answer], 中间不经网络 */
class TvSyncItemsTest {
    private val dir = SystemPaths.createTempDirectory("tv-sync-items-test")

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    // region 合并

    @Test
    fun `first sync merges both sides and deletes nothing`() = runSyncTest {
        phone.rules.add(rule("aaa"))
        tv.rules.add(rule("bbb"))
        assertEquals(emptyList(), sync())
        assertEquals(setOf("aaa", "bbb"), phone.ruleTexts())
        assertEquals(setOf("aaa", "bbb"), tv.ruleTexts())
    }

    @Test
    fun `after the first sync a removal carries over in both directions`() = runSyncTest {
        phone.rules.add(rule("aaa"))
        tv.rules.add(rule("bbb"))
        sync()
        phone.rules.remove(phone.rules.flow.first().single { it.regex == "bbb" })
        sync()
        assertEquals(setOf("aaa"), tv.ruleTexts())
        tv.rules.remove(tv.rules.flow.first().single { it.regex == "aaa" })
        sync()
        assertEquals(emptySet(), phone.ruleTexts())
        // 又加回来的照样过去
        phone.rules.add(rule("aaa"))
        sync()
        assertEquals(setOf("aaa"), tv.ruleTexts())
    }

    @Test
    fun `nothing is written when neither side changed`() = runSyncTest {
        phone.rules.add(rule("aaa"))
        tv.settings.videoScaffoldConfig.update { copy(autoPlayNext = !autoPlayNext) }
        sync()
        assertNothingToDo()
    }

    @Test
    fun `setting changed on one side only is taken without asking`() = runSyncTest {
        val before = tv.settings.videoScaffoldConfig.flow.first().autoPlayNext
        phone.settings.videoScaffoldConfig.update { copy(autoPlayNext = !before) }
        assertEquals(emptyList(), sync())
        assertEquals(!before, tv.settings.videoScaffoldConfig.flow.first().autoPlayNext)
    }

    @Test
    fun `setting changed on both sides before the first sync is asked and follows the choice`() = runSyncTest {
        phone.settings.defaultMediaPreference.update { copy(alliance = "A") }
        tv.settings.defaultMediaPreference.update { copy(alliance = "B") }
        val conflict = sync().single()
        assertEquals(TvSyncItem.MEDIA_PREFERENCE to "alliance", conflict.item to conflict.key)
        assertEquals("A", phone.settings.defaultMediaPreference.flow.first().alliance)
        assertEquals("B", tv.settings.defaultMediaPreference.flow.first().alliance)

        assertEquals(emptyList(), sync(decided = mapOf(conflict.item to mapOf(conflict.key to TvSyncSide.TV))))
        assertEquals("B", phone.settings.defaultMediaPreference.flow.first().alliance)

        // 选过之后就知道先后了: 照后改的, 不再问
        phone.settings.defaultMediaPreference.update { copy(alliance = "C") }
        assertEquals(emptyList(), sync())
        assertEquals("C", tv.settings.defaultMediaPreference.flow.first().alliance)
    }

    @Test
    fun `later change wins once both sides have synced`() = runSyncTest {
        sync()
        phone.settings.defaultMediaPreference.update { copy(alliance = "earlier") }
        phone.items.export(TvSyncItem.entries.map { it.code })
        tv.settings.defaultMediaPreference.update { copy(alliance = "later") }
        assertEquals(emptyList(), sync())
        assertEquals("later", phone.settings.defaultMediaPreference.flow.first().alliance)
    }

    @Test
    fun `value changed while the other side merges is not overwritten`() = runSyncTest {
        sync()
        phone.settings.defaultMediaPreference.update { copy(alliance = "phone") }
        sync { tv.settings.defaultMediaPreference.update { copy(alliance = "changed meanwhile") } }
        assertEquals("changed meanwhile", tv.settings.defaultMediaPreference.flow.first().alliance)
        sync()
        assertEquals("changed meanwhile", phone.settings.defaultMediaPreference.flow.first().alliance)
    }

    @Test
    fun `removal made while the app was not running is still noticed`() = runSyncTest {
        phone.rules.add(rule("aaa"))
        sync()
        phone.rules.remove(phone.rules.flow.first().single())
        phone.restart()
        tv.restart()
        sync()
        assertEquals(emptySet(), tv.ruleTexts())
    }

    @Test
    fun `resolution stays on each device`() = runSyncTest {
        phone.settings.defaultMediaPreference.update { copy(resolution = "720P", alliance = "A") }
        tv.settings.defaultMediaPreference.update { copy(resolution = "2160P") }
        sync()
        val onTv = tv.settings.defaultMediaPreference.flow.first()
        assertEquals("2160P" to "A", onTv.resolution to onTv.alliance)
    }

    @Test
    fun `an item left out of the sync is untouched`() = runSyncTest {
        phone.rules.add(rule("aaa"))
        phone.settings.defaultMediaPreference.update { copy(alliance = "A") }
        phone.items.choose(setOf(TvSyncItem.DANMAKU))
        sync()
        assertEquals(setOf("aaa"), tv.ruleTexts())
        assertEquals(null, tv.settings.defaultMediaPreference.flow.first().alliance)
    }

    // endregion

    // region 跟着账号走

    @Test
    fun `a device joining later takes the settings of the account without asking and lists are merged`() = runSyncTest {
        phone.prefer("A")
        phone.rules.add(rule("aaa"))
        sync()
        val tv2 = device("tv2").apply {
            prefer("B")
            rules.add(rule("bbb"))
        }
        assertEquals(emptyList(), sync(tv = tv2))
        assertEquals("A", tv2.alliance())
        assertEquals(setOf("aaa", "bbb"), tv2.ruleTexts())
        assertTrue(round.changed)
        sync()
        assertEquals(setOf("aaa", "bbb"), tv.ruleTexts())
        assertNothingToDo()
        assertNothingToDo(tv = tv2)
    }

    @Test
    fun `a difference waiting for the user is not settled by another TV`() = runSyncTest {
        phone.prefer("A")
        tv.prefer("B")
        val conflict = sync().single()
        val tv2 = device("tv2")
        val held = mapOf(conflict.item to setOf(conflict.key))
        phone.rules.add(rule("aaa"))
        assertEquals(emptyList(), sync(tv = tv2, held = held))
        assertEquals(setOf("aaa"), tv2.ruleTexts())
        assertEquals(null, tv2.alliance())
        assertEquals(conflict.key, sync().single().key)
        // 选过之后照常传给第二台
        sync(decided = mapOf(conflict.item to mapOf(conflict.key to TvSyncSide.TV)))
        sync(tv = tv2)
        assertEquals("B", tv2.alliance())
    }

    @Test
    fun `what the account removed is removed from a device joining later`() = runSyncTest {
        phone.rules.add(rule("aaa"))
        sync()
        phone.rules.remove(phone.rules.flow.first().single())
        sync()
        val tv2 = device("tv2").apply { rules.add(rule("aaa")) }
        sync(tv = tv2)
        assertEquals(emptySet(), tv2.ruleTexts())
    }

    @Test
    fun `a new device starts with what the account syncs and then keeps its own ticks`() = runSyncTest {
        phone.items.choose(setOf(TvSyncItem.DANMAKU))
        phone.rules.add(rule("aaa"))
        phone.prefer("A")
        sync()
        val phone2 = device("phone2").apply { prefer("B") }
        sync(phone2)
        assertEquals(setOf(TvSyncItem.DANMAKU), phone2.items.chosen.value)
        assertEquals(1, phone2.joins, "设置照账号的变了, 告诉用户")
        assertEquals(setOf("aaa"), phone2.ruleTexts())
        assertEquals("B", phone2.alliance())
        // 在第二台手机上改勾选: 第一台手机不变, 之后才来的第三台照最近选的
        phone2.items.choose(setOf(TvSyncItem.PLAYBACK))
        sync(phone2)
        sync()
        assertEquals(setOf(TvSyncItem.DANMAKU), phone.items.chosen.value)
        val phone3 = device("phone3")
        sync(phone3)
        assertEquals(setOf(TvSyncItem.PLAYBACK), phone3.items.chosen.value)
        phone.restart()
        assertEquals(setOf(TvSyncItem.DANMAKU), phone.items.choice(), "重启后还在")
        assertEquals(1 to 0, phone2.joins to phone.joins)
    }

    @Test
    fun `a device that downloads by itself does not start with subscriptions`() = runSyncTest {
        phone.items.choose(setOf(TvSyncItem.SUBSCRIPTIONS, TvSyncItem.DANMAKU))
        sync()
        val tablet = device("tablet").apply { subscriptionsByDefault = false }
        assertEquals(setOf(TvSyncItem.HISTORY), tablet.items.choice(), "账号的还不知道: 只同步播放记录")
        assertEquals(null, tablet.items.chosen.value)
        sync(tablet)
        assertEquals(setOf(TvSyncItem.DANMAKU), tablet.items.chosen.value)
        // 自己勾上的照自己的
        tablet.items.choose(setOf(TvSyncItem.SUBSCRIPTIONS))
        assertEquals(setOf(TvSyncItem.SUBSCRIPTIONS), tablet.items.choice())
    }

    @Test
    fun `a phone and a tablet sync only what both have ticked`() = runSyncTest {
        val tablet = device("tablet").apply { picksHere = true }
        tablet.items.claim(tablet.user)
        tablet.items.choose(setOf(TvSyncItem.DANMAKU))
        phone.rules.add(rule("aaa"))
        phone.prefer("A")
        sync(phone, tablet)
        assertEquals(setOf("aaa"), tablet.ruleTexts())
        assertEquals(null, tablet.alliance())
        assertTrue(TvSyncItem.MEDIA_PREFERENCE in round.declined && TvSyncItem.DANMAKU !in round.declined)
        // 平板勾上以后就来
        tablet.items.choose(setOf(TvSyncItem.DANMAKU, TvSyncItem.MEDIA_PREFERENCE))
        sync(phone, tablet)
        assertEquals("A", tablet.alliance())
        assertTrue(TvSyncItem.MEDIA_PREFERENCE !in round.declined)
    }

    @Test
    fun `an item ticked again takes the later change instead of undoing it`() = runSyncTest {
        phone.rules.add(rule("aaa"))
        phone.rules.add(rule("bbb"))
        sync()
        phone.items.choose(emptySet())
        phone.rules.remove(phone.rules.flow.first().single { it.regex == "aaa" })
        tv.rules.add(rule("ccc"))
        sync()
        assertEquals(setOf("bbb") to setOf("aaa", "bbb", "ccc"), phone.ruleTexts() to tv.ruleTexts())
        phone.items.choose(setOf(TvSyncItem.DANMAKU))
        sync()
        assertEquals(setOf("bbb", "ccc") to setOf("bbb", "ccc"), phone.ruleTexts() to tv.ruleTexts())
    }

    @Test
    fun `two groups that meet keep later changes and otherwise follow the one turned on first`() = runSyncTest {
        phone.prefer("A")
        sync()
        val phone2 = device("phone2").apply { prefer("B") }
        val tv2 = device("tv2")
        phone2.items.choose(TvSyncItem.entries.toSet())
        sync(phone2, tv2)
        assertEquals("B", tv2.alliance())
        val autoPlayNext = !phone2.settings.videoScaffoldConfig.flow.first().autoPlayNext
        phone2.settings.videoScaffoldConfig.update { copy(autoPlayNext = autoPlayNext) }
        sync(phone2, tv2)
        // 第一组的手机配对了第二组的电视
        assertEquals(emptyList(), sync(phone, tv2))
        assertEquals("A" to "A", phone.alliance() to tv2.alliance())
        assertEquals(autoPlayNext, phone.settings.videoScaffoldConfig.flow.first().autoPlayNext)
        // 再传给第二组的手机
        assertEquals(emptyList(), sync(phone2, tv2))
        assertEquals("A", phone2.alliance())
        assertNothingToDo(phone2, tv2)
    }

    @Test
    fun `another account starts with its own settings and the first one gets its back`() = runSyncTest {
        phone.prefer("A")
        phone.rules.add(rule("aaa"))
        sync()
        val phone2 = device("phone2").apply {
            user = user.copy(bangumiId = 2)
            prefer("Z")
            rules.add(rule("zzz"))
            items.choose(TvSyncItem.entries.toSet())
        }
        // 电视换了账号登录
        tv.user = phone2.user
        tv.items.claim(tv.user, begin = false)
        assertEquals(null, tv.items.account.value)
        assertEquals(emptyList(), sync(phone2, tv))
        assertEquals("Z", tv.alliance())
        assertEquals(setOf("zzz"), tv.ruleTexts())
        assertEquals("Z", phone2.alliance())
        assertEquals(setOf("zzz"), phone2.ruleTexts())
        tv.rules.add(rule("yyy"))
        tv.restart()
        // 又登录回来
        tv.user = phone.user
        assertEquals(emptyList(), sync())
        assertEquals("A", tv.alliance())
        assertEquals(setOf("aaa"), tv.ruleTexts())
        assertEquals("A" to setOf("aaa"), phone.alliance() to phone.ruleTexts())
        assertNothingToDo()
        // 第二个账号后来改的也还在
        tv.user = phone2.user
        sync(phone2, tv)
        assertEquals(setOf("yyy", "zzz"), phone2.ruleTexts())
    }

    @Test
    fun `another user of the TV syncs their own settings but not what all users share`() = runSyncTest {
        phone.prefer("A")
        phone.rules.add(rule("aaa"))
        phone.addServer("https://first.example.org")
        sync()
        val phone2 = device("phone2").apply {
            user = user.copy(bangumiId = 2)
            prefer("Z")
            rules.add(rule("zzz"))
            addServer("https://second.example.org")
            items.choose(TvSyncItem.entries.toSet())
        }
        tv.profiles = setOf(1, 2)
        tv.switchTo(TvSyncIdentity(local = false, bangumiId = 2, profileId = 2))
        assertEquals(emptyList(), sync(phone2, tv))
        assertEquals(setOf(TvSyncItem.MEDIA_SOURCES, TvSyncItem.DRIVE_ACCOUNTS), round.others)
        assertEquals("Z" to setOf("zzz"), tv.alliance() to tv.ruleTexts())
        assertEquals("Z" to setOf("zzz"), phone2.alliance() to phone2.ruleTexts())
        assertEquals(setOf("https://first.example.org"), tv.serverUrls())
        assertEquals(setOf("https://second.example.org"), phone2.serverUrls())
        assertNothingToDo(phone2, tv)

        // 第一个用户的不受影响; 第二个用户在电视上改了共用的, 也算改了
        tv.addServer("https://third.example.org")
        tv.switchTo(phone.user)
        assertEquals("A" to setOf("aaa"), tv.alliance() to tv.ruleTexts())
        sync()
        assertEquals(emptySet(), round.others)
        assertEquals(setOf("https://first.example.org", "https://third.example.org"), phone.serverUrls())

        // 第一个用户删掉以后, 共用的归现在的
        tv.profiles = setOf(2)
        tv.switchTo(TvSyncIdentity(local = false, bangumiId = 2, profileId = 2))
        sync(phone2, tv)
        assertEquals(emptySet(), round.others)
        assertTrue("https://second.example.org" in tv.serverUrls())
    }

    @Test
    fun `what users of the phone share is not given to the TV of another user`() = runSyncTest {
        phone.addServer("https://first.example.org")
        sync()
        val tv2 = device("tv2").apply { user = user.copy(bangumiId = 2) }
        phone.profiles = setOf(1, 2)
        phone.switchTo(TvSyncIdentity(local = false, bangumiId = 2, profileId = 2))
        phone.items.choose(TvSyncItem.entries.toSet())
        phone.prefer("Z")
        sync(phone, tv2)
        assertEquals(setOf(TvSyncItem.MEDIA_SOURCES, TvSyncItem.DRIVE_ACCOUNTS), round.others)
        assertEquals("Z", tv2.alliance())
        assertEquals(emptySet(), tv2.serverUrls())
    }

    @Test
    fun `nothing is read before sync was turned on for the account`() = runTest {
        val pair = Pair2(this)
        pair.phone.rules.add(rule("aaa"))
        assertEquals(emptyList(), pair.sync())
        assertFalse(pair.round.changed)
        assertEquals(emptySet(), pair.tv.ruleTexts())
        assertEquals(null, pair.phone.items.account.value)
    }

    // endregion

    // region 弹幕服务器

    @Test
    fun `danmaku servers and switched off sources carry over`() = runSyncTest {
        phone.servers.update { it.copy(servers = listOf(DanmakuServerEntry("自建", "https://dm.example.org")), disabledUrls = setOf("https://sub.example.org")) }
        sync()
        assertEquals(listOf("https://dm.example.org"), tv.servers.current().servers.map { it.url })
        assertEquals(setOf("https://sub.example.org"), tv.servers.current().disabledUrls)
        tv.servers.update { it.copy(disabledUrls = emptySet()) }
        sync()
        assertEquals(emptySet(), phone.servers.current().disabledUrls)
    }

    // endregion

    // region 数据源

    @Test
    fun `subscription added on the TV is added and updated on the phone`() = runSyncTest {
        tv.subscribe("https://subs.example.org/a.json", "源 1", "源 2")
        assertEquals(emptyList(), sync())
        assertEquals(listOf("https://subs.example.org/a.json"), phone.subscriptions.flow.first().map { it.url })
        assertEquals(1, phone.subscriptionUpdates)
    }

    @Test
    fun `source switched off on the TV is switched off on the phone once its subscription brought it`() = runSyncTest {
        tv.subscribe("https://subs.example.org/a.json", "源 1", "源 2")
        tv.instances.updateSave(tv.source("源 1").instanceId) { copy(isEnabled = false) }
        sync()
        // 手机上的订阅更新出数据源 (都开着)
        phone.fillSubscription("https://subs.example.org/a.json", "源 1", "源 2")
        assertEquals(emptyList(), sync())
        assertFalse(phone.source("源 1").isEnabled)
        assertTrue(phone.source("源 2").isEnabled)
        assertFalse(tv.source("源 1").isEnabled)
    }

    @Test
    fun `removing a subscription removes it and its sources on the other side`() = runSyncTest {
        tv.subscribe("https://subs.example.org/a.json", "源 1")
        phone.subscribe("https://subs.example.org/a.json", "源 1")
        sync()
        phone.instances.remove(phone.source("源 1").instanceId)
        phone.subscriptions.remove(phone.subscriptions.flow.first().single())
        sync()
        assertEquals(emptyList(), tv.subscriptions.flow.first())
        assertEquals(emptyList(), tv.instances.flow.first().filter { it.config.subscriptionId != null })
    }

    @Test
    fun `own source is added with its config and edits carry over`() = runSyncTest {
        phone.instances.add(ownSource("自己的源", searchUrl = "https://a.example.org"))
        sync()
        val onTv = tv.source("自己的源")
        assertEquals(ownConfig("自己的源", "https://a.example.org"), onTv.config.serializedArguments)
        assertEquals(phone.source("自己的源").mediaSourceId, onTv.mediaSourceId)
        tv.instances.updateSave(onTv.instanceId) { copy(config = config.copy(serializedArguments = ownConfig("自己的源", "https://b.example.org"))) }
        sync()
        assertEquals(ownConfig("自己的源", "https://b.example.org"), phone.source("自己的源").config.serializedArguments)
        tv.instances.remove(onTv.instanceId)
        sync()
        assertTrue(phone.instances.flow.first().none { it.name == "自己的源" })
    }

    @Test
    fun `tags of an imported source carry over with it`() = runSyncTest {
        val imported = ownSource("自己的源", searchUrl = "https://a.example.org")
        phone.instances.add(imported.copy(config = imported.config.copy(tags = listOf(MediaSourceTags.HLS_ADS))))
        sync()
        assertEquals(listOf(MediaSourceTags.HLS_ADS), tv.source("自己的源").config.tags)
        tv.instances.updateSave(tv.source("自己的源").instanceId) { copy(config = config.copy(tags = emptyList())) }
        sync()
        assertEquals(emptyList(), phone.source("自己的源").config.tags)
    }

    @Test
    fun `sources pointing at a folder of the device stay there`() = runSyncTest {
        phone.instances.add(driveSource("本机文件夹", type = "local", id = "local-1"))
        phone.instances.add(driveSource("家里的服务器", type = "webdav", id = "webdav-1"))
        sync()
        val names = tv.instances.flow.first().map { it.name }
        assertTrue("家里的服务器" in names)
        assertFalse("本机文件夹" in names)
    }

    @Test
    fun `order follows the side that rearranged it`() = runSyncTest {
        phone.subscribe("https://subs.example.org/a.json", "源 1", "源 2", "源 3")
        tv.subscribe("https://subs.example.org/a.json", "源 1", "源 2", "源 3")
        assertEquals(emptyList(), sync())
        val names = listOf("源 3", "源 1", "源 2")
        tv.instances.partiallyReorder(names.map { tv.source(it).instanceId })
        assertEquals(emptyList(), sync())
        assertEquals(names, phone.instances.flow.first().map { it.name }.filter { it in names })
        // 只多了一个源不算换了先后
        phone.instances.add(ownSource("自己的源", "https://a.example.org"))
        tv.instances.partiallyReorder(names.reversed().map { tv.source(it).instanceId })
        assertEquals(emptyList(), sync())
        assertEquals(names.reversed(), phone.instances.flow.first().map { it.name }.filter { it in names })
    }

    // endregion

    // region 每部番记住的选择

    @Test
    fun `every source has a name to show`() = runSyncTest {
        phone.subscribe("https://sub.example.org/a", "one")
        val names = phone.items.partOf(TvSyncItem.MEDIA_SOURCES)!!.names()
        assertEquals(phone.instances.flow.first().size, names.size)
        assertTrue("one" in names.values)
        assertTrue(names.values.any { it.startsWith("Built-in ") })
    }

    @Test
    fun `choices point at the same source on the other device`() = runSyncTest {
        phone.subscribe("https://subs.example.org/a.json", "源 1")
        tv.subscribe("https://subs.example.org/a.json", "源 1")
        val onPhone = phone.source("源 1").mediaSourceId
        phone.preferences.edit { it[stringPreferencesKey("100")] = """{"alliance":"A","mediaSourceId":"$onPhone","lastMedia":"$onPhone.12"}""" }
        sync()
        val onTv = tv.source("源 1").mediaSourceId
        assertEquals(
            """{"alliance":"A","mediaSourceId":"$onTv","lastMedia":"$onTv.12"}""",
            tv.preferences.data.first()[stringPreferencesKey("100")],
        )
        // 换算过的两边算一样, 不来回写
        assertNothingToDo()
    }

    @Test
    fun `choice of a source the other device lacks waits for it`() = runSyncTest {
        phone.subscribe("https://subs.example.org/a.json", "源 1")
        val onPhone = phone.source("源 1").mediaSourceId
        phone.preferences.edit { it[stringPreferencesKey("100")] = """{"mediaSourceId":"$onPhone"}""" }
        sync()
        assertEquals(null, tv.preferences.data.first()[stringPreferencesKey("100")])
        tv.fillSubscription("https://subs.example.org/a.json", "源 1")
        sync()
        assertEquals("""{"mediaSourceId":"${tv.source("源 1").mediaSourceId}"}""", tv.preferences.data.first()[stringPreferencesKey("100")])
        assertEquals("""{"mediaSourceId":"$onPhone"}""", phone.preferences.data.first()[stringPreferencesKey("100")])
    }

    @Test
    fun `different choices before the first sync follow the TV without asking`() = runSyncTest {
        phone.preferences.edit { it[stringPreferencesKey("search_keywords:100")] = """["phone"]""" }
        tv.preferences.edit { it[stringPreferencesKey("search_keywords:100")] = """["tv"]""" }
        assertEquals(emptyList(), sync())
        assertEquals("""["tv"]""", phone.preferences.data.first()[stringPreferencesKey("search_keywords:100")])
    }

    @Test
    fun `the lineage played last wins`() = runSyncTest {
        phone.lineages.updateRow(100) { it.copy(played = """{"p":1}""", lastPlayedMillis = 2_000) }
        tv.lineages.updateRow(100) { it.copy(played = """{"p":2}""", lastPlayedMillis = 1_000) }
        sync()
        assertEquals("""{"p":1}""", tv.lineages.state().rows.getValue(100).played)
        assertEquals(2_000, tv.lineages.state().rows.getValue(100).lastPlayedMillis)
    }

    @Test
    fun `added shares carry over and the other device gets a source for them`() = runSyncTest {
        phone.settings.cloudDriveAddedShares.update { with("d1", of("d1").plus(100, DriveAddedShare(shareId = "s1", title = "分享"))) }
        sync()
        assertEquals(listOf("s1"), tv.settings.cloudDriveAddedShares.flow.first().of("d1").of(100).map { it.shareId })
        assertEquals(listOf("d1"), tv.shareSources)
        tv.settings.cloudDriveAddedShares.update { with("d1", of("d1").minus(100, "s1")) }
        sync()
        assertEquals(emptyList(), phone.settings.cloudDriveAddedShares.flow.first().of("d1").of(100))
    }

    // endregion

    // region 网盘登录

    @Test
    fun `drive login carries over while signing out stays on that device`() = runSyncTest {
        phone.signIn("d1", CloudDriveAccount(cookie = "c1", nickname = "me", loggedInAt = 100))
        assertEquals(emptyList(), sync())
        assertEquals("c1", tv.account("d1").cookie)
        phone.signIn("d1", CloudDriveAccount())
        sync()
        assertEquals("c1", tv.account("d1").cookie)
        assertFalse(phone.account("d1").isLoggedIn)
    }

    @Test
    fun `later login wins and a rotated cookie is not a change`() = runSyncTest {
        phone.signIn("d1", CloudDriveAccount(cookie = "c1", nickname = "me", loggedInAt = 100, shareSaveFolderId = "folder"))
        tv.signIn("d1", CloudDriveAccount(cookie = "c2", nickname = "me", loggedInAt = 200))
        sync()
        assertEquals("c2", phone.account("d1").cookie)
        assertEquals("folder", phone.account("d1").shareSaveFolderId)
        tv.signIn("d1", tv.account("d1").copy(cookie = "c2-rotated"))
        assertNothingToDo()
    }

    @Test
    fun `two logins of unknown age are left alone`() = runSyncTest {
        phone.signIn("d1", CloudDriveAccount(cookie = "c1", nickname = "a"))
        tv.signIn("d1", CloudDriveAccount(cookie = "c2", nickname = "b"))
        assertEquals(emptyList(), sync())
        assertEquals("c1" to "c2", phone.account("d1").cookie to tv.account("d1").cookie)
    }

    // endregion

    private fun rule(text: String) = DanmakuRegexFilter(Uuid.randomString(), name = "", regex = text)

    private fun runSyncTest(body: suspend Pair2.() -> Unit) = runTest {
        Pair2(this).run {
            phone.items.choose(TvSyncItem.entries.toSet())
            body()
        }
    }

    /** 一台手机、一台电视, 手机上全勾选了; 需要更多设备时用 [device] 另建 */
    private inner class Pair2(private val test: TestScope) {
        private var now = 1_000_000L
        private var lastRound: TvSyncRound? = null
        private var lastSent = 0
        val phone = device("phone")
        val tv = device("tv")

        fun device(name: String) = Device(dir.resolve(name), test.backgroundScope) { now++ }

        /** 手机连上电视同步一轮, 返回要问用户的; [meanwhile] = 手机合并时电视那边发生的 */
        suspend fun sync(
            phone: Device = this.phone,
            tv: Device = this.tv,
            decided: Map<TvSyncItem, Map<String, TvSyncSide>> = emptyMap(),
            held: Map<TvSyncItem, Set<String>> = emptyMap(),
            meanwhile: suspend () -> Unit = {},
        ): List<TvSyncConflict> {
            lastSent = 0
            val notMine = phone.items.claim(phone.user)!!
            val round = phone.items.syncWith(phone.user, notMine, decided, held, now = { now++ }) { request ->
                request.write?.let { write ->
                    lastSent = write.values.sumOf { it.size }
                    meanwhile()
                }
                tv.items.answer(tv.user, request, tv.picksHere)
            }!!
            lastRound = round
            return round.conflicts
        }

        /** 再同步一次, 两边都没有要写的 */
        suspend fun assertNothingToDo(phone: Device = this.phone, tv: Device = this.tv) {
            assertEquals(emptyList(), sync(phone, tv))
            assertEquals(0 to 0, lastRound!!.took to lastSent)
            assertFalse(lastRound!!.changed)
        }

        val round: TvSyncRound get() = lastRound!!
    }

    private class Own(val settings: PreferencesRepositoryImpl) {
        val rules = DanmakuRegexFilterRepositoryImpl(MemoryDataStore(emptyList()))
        val preferences = MemoryDataStore<Preferences>(mutablePreferencesOf())
        val lineages = SubjectSourceTable(MemorySubjectSourceStore())
    }

    private class Device(private val dir: SystemPath, private val scope: CoroutineScope, private val clock: () -> Long) {
        init {
            dir.createDirectories()
        }

        // 几个用户共用的
        private val allPreferences = MemoryDataStore<Preferences>(mutablePreferencesOf())
        val servers = DanmakuServerStore(dir.resolve("servers.json"))
        val instances = MediaSourceInstanceRepositoryImpl(MemoryDataStore(MediaSourceSaves.Default))
        val subscriptions = MediaSourceSubscriptionRepository(MemoryDataStore(MediaSourceSubscriptionsSaveData.Default.copy(list = emptyList())))

        /** 此刻用着的用户自己的 */
        private val own get() = owns.getOrPut(user.profileId) { Own(PreferencesRepositoryImpl(allPreferences, UserProfile(user.profileId))) }
        private val owns = HashMap<Int, Own>()
        val settings get() = own.settings
        val rules get() = own.rules
        val preferences get() = own.preferences
        val lineages get() = own.lineages
        var subscriptionUpdates = 0

        /** 被连的时候也照自己的勾选 (平板) */
        var picksHere = false
        var subscriptionsByDefault = true

        /** 告诉过用户几次「照账号的加入了」 */
        var joins = 0

        /** 登录着的用户 */
        var user = TvSyncIdentity(local = false, bangumiId = 1, profileId = 1)

        /** 这台设备上有哪几个用户档 */
        var profiles = setOf(1)
        val shareSources = mutableListOf<String>()

        var items = newItems()
            private set

        /** 换用户: 应用重启成 [next] 的 */
        fun switchTo(next: TvSyncIdentity) {
            user = next
            restart()
        }

        /** 应用重启: 账本从文件里读回来 */
        fun restart() {
            items = newItems()
        }

        private fun newItems() = TvSyncItems(
            ownFiles = UserProfile(user.profileId).let {
                TvSyncItemsFiles(dir.resolve(it.scopedFileName(TvSyncItems.FILE_NAME)), dir.resolve(it.scopedFileName(TvSyncItems.SHELF_FILE_NAME)))
            },
            deviceFiles = TvSyncItemsFiles(dir.resolve(TvSyncItems.DEVICE_FILE_NAME), dir.resolve(TvSyncItems.DEVICE_SHELF_FILE_NAME)),
            createParts = {
                tvSyncParts(
                    settings, rules, servers, instances, subscriptions, preferences, MemoryDataStore(ManualBrowseMemories()), lineages,
                    onSubscriptionAdded = { subscriptionUpdates++ },
                    sourceNames = { instances.flow.first().associate { it.instanceId to (it.name ?: "Built-in ${it.factoryId.value}") } },
                    ensureShareSource = { shareSources += it },
                )
            },
            scope = scope,
            profiles = { profiles },
            clock = clock,
            subscriptionsByDefault = { subscriptionsByDefault },
            onJoined = { joins++ },
            // 测试里不在后台跟着变: 每次读的时候比出来
            startDelay = 1.days,
        )

        suspend fun prefer(alliance: String) = settings.defaultMediaPreference.update { copy(alliance = alliance) }
        suspend fun alliance() = settings.defaultMediaPreference.flow.first().alliance
        suspend fun addServer(url: String) = servers.update { it.copy(servers = it.servers + DanmakuServerEntry("", url)) }
        suspend fun serverUrls() = servers.current().servers.map { it.url }.toSet()
        suspend fun ruleTexts() = rules.flow.first().map { it.regex }.toSet()
        suspend fun source(name: String) = instances.flow.first().single { it.name == name }
        suspend fun account(drive: String) = settings.cloudDriveAccounts.flow.first().of(drive)
        suspend fun signIn(drive: String, account: CloudDriveAccount) = settings.cloudDriveAccounts.update { with(drive, account) }

        suspend fun subscribe(url: String, vararg sources: String) {
            subscriptions.add(MediaSourceSubscription(subscriptionId = Uuid.randomString(), url = url))
            fillSubscription(url, *sources)
        }

        /** 订阅更新出这几个数据源 (编号各设备随机) */
        suspend fun fillSubscription(url: String, vararg sources: String) {
            val id = subscriptions.flow.first().single { it.url == url }.subscriptionId
            for (name in sources) instances.add(ownSource(name, "https://$name.example.org", subscriptionId = id))
        }
    }

    private companion object {
        val MediaSourceSave.name: String? get() = (config.serializedArguments as? JsonObject)?.text("name")

        fun ownConfig(name: String, searchUrl: String): JsonElement = buildJsonObject {
            put("name", name)
            put("searchUrl", searchUrl)
        }

        fun ownSource(name: String, searchUrl: String, subscriptionId: String? = null): MediaSourceSave {
            val id = Uuid.randomString()
            return MediaSourceSave(
                instanceId = id,
                mediaSourceId = id,
                factoryId = FactoryId("web-selector"),
                isEnabled = true,
                config = MediaSourceConfig(serializedArguments = ownConfig(name, searchUrl), subscriptionId = subscriptionId),
            )
        }

        fun driveSource(name: String, type: String, id: String) = ownSource(name, "").let { save ->
            save.copy(
                factoryId = FactoryId("cloud-drive"),
                config = MediaSourceConfig(
                    serializedArguments = buildJsonObject {
                        put("name", name)
                        putJsonObject("protocol") {
                            put("type", type)
                            put("id", id)
                        }
                    },
                ),
            )
        }
    }
}
