/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.backup

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.models.preference.CloudDriveAccount
import me.him188.ani.app.data.models.preference.MediaSourceProxySettings
import me.him188.ani.app.data.models.preference.ProxyAuthorization
import me.him188.ani.app.data.models.preference.ProxyConfig
import me.him188.ani.app.data.models.preference.ProxyMode
import me.him188.ani.app.data.models.preference.ProxySettings
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.repository.media.ManualBrowseMemories
import me.him188.ani.app.data.repository.media.MediaSourceInstanceRepositoryImpl
import me.him188.ani.app.data.repository.media.MediaSourceSaves
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionsSaveData
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepositoryImpl
import me.him188.ani.app.data.repository.user.PreferencesRepositoryImpl
import me.him188.ani.app.data.repository.user.TokenRepository
import me.him188.ani.app.data.repository.user.TokenSave
import me.him188.ani.app.domain.danmaku.server.DanmakuServerEntry
import me.him188.ani.app.domain.danmaku.server.DanmakuServerStore
import me.him188.ani.app.domain.media.continuation.MemorySubjectSourceStore
import me.him188.ani.app.domain.media.continuation.SubjectSourceTable
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveProtocol
import me.him188.ani.app.domain.mediasource.clouddrive.DriveLibraryConfig
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderDrive
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderRoot
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderRoots
import me.him188.ani.app.domain.mediasource.instance.MediaSourceSave
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscription
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.subscription.SyncedSubscription
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.domain.tvremote.sync.TvSyncItemsFiles
import me.him188.ani.app.domain.tvremote.sync.tvSyncParts
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.absolutePath
import me.him188.ani.utils.io.createDirectories
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.platform.Uuid
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 导出一台设备上的内容, 导入到另一台 */
class SettingsBackupTest {
    private val dir = SystemPaths.createTempDirectory("settings-backup-test")

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    // region 导出

    @Test
    fun `sign-in details are listed but not chosen by default`() = runBackupTest {
        old.signInToDrive()
        old.tokens.restoreFromTokenSave(token)
        val here = old.backup.read()
        assertTrue(SettingsBackupItem.DRIVE_ACCOUNTS in here.items && SettingsBackupItem.BANGUMI_LOGIN in here.items)
        val pick = SettingsBackupPick(here.defaultItems)
        assertFalse(SettingsBackupItem.DRIVE_ACCOUNTS in pick.items || SettingsBackupItem.BANGUMI_LOGIN in pick.items)
        assertFalse(here.hasLogin(pick))
        val text = old.backup.export(here, pick)
        assertFalse("drive-cookie" in text || "r-token" in text, text)
        assertTrue(here.hasLogin(SettingsBackupPick(setOf(SettingsBackupItem.DRIVE_ACCOUNTS))))
        assertTrue(here.hasLogin(SettingsBackupPick(setOf(SettingsBackupItem.BANGUMI_LOGIN))))
    }

    @Test
    fun `proxy and source passwords count as sign-in details only when chosen`() = runBackupTest {
        old.settings.proxySettings.set(
            ProxySettings(MediaSourceProxySettings(ProxyMode.CUSTOM, ProxyConfig(authorization = ProxyAuthorization("u", "p")))),
        )
        old.addOwnSource("home", password = "secret")
        old.addOwnSource("plain")
        val here = old.backup.read()
        assertTrue(here.hasLogin(SettingsBackupPick(setOf(SettingsBackupItem.SETTINGS))))
        val sources = setOf(SettingsBackupItem.MEDIA_SOURCES)
        assertTrue(here.hasLogin(SettingsBackupPick(sources)))
        assertFalse(here.hasLogin(SettingsBackupPick(sources, setOf(here.source("plain").id))))
        // 自己搭的弹幕服务器: 令牌在域名后面
        old.servers.update { it.copy(servers = listOf(DanmakuServerEntry("open", "https://danmaku.example.org"), DanmakuServerEntry("own", "https://danmaku.example.com/87654321"))) }
        assertEquals(listOf("own"), old.backup.read().sources.filter { it.kind == SettingsBackupSource.Kind.DANMAKU_SERVER && it.hasLogin }.map { it.name })
        assertFalse("secret" in old.backup.export(here, SettingsBackupPick(sources, setOf(here.source("plain").id))))
    }

    @Test
    fun `items with nothing in them are not listed`() = runBackupTest {
        val items = old.backup.read().items
        for (empty in listOf(SettingsBackupItem.HISTORY, SettingsBackupItem.SUBSCRIPTIONS, SettingsBackupItem.SUBJECT_CHOICES, SettingsBackupItem.DRIVE_ACCOUNTS, SettingsBackupItem.BANGUMI_LOGIN)) {
            assertFalse(empty in items, empty.code)
        }
    }

    @Test
    fun `a device that scanned the console gets everything but the Bangumi login`() = runBackupTest {
        old.signInToDrive()
        old.tokens.restoreFromTokenSave(token)
        val text = old.backup.exportForOtherDevice()
        assertFalse("r-token" in text)
        val opened = new.backup.open(text, fromOtherDevice = true)
        assertTrue(SettingsBackupItem.DRIVE_ACCOUNTS in opened.items)
        assertFalse(SettingsBackupItem.BANGUMI_LOGIN in opened.items)
        // 那台设备的外观与缩放不默认带过来
        assertFalse(SettingsBackupItem.SETTINGS in opened.defaultItems)
        assertTrue(SettingsBackupItem.PLAYBACK in opened.defaultItems)
    }

    // endregion

    // region 应用设置与同一份设置里的别的项

    @Test
    fun `only the chosen fields of a shared settings object are taken`() = runBackupTest {
        old.settings.videoScaffoldConfig.update { copy(playbackSpeed = 2f, enableFramePreview = !enableFramePreview) }
        old.settings.defaultMediaPreference.update { copy(resolution = "720P") }
        val hadPreview = new.settings.videoScaffoldConfig.flow.first().enableFramePreview
        new.settings.videoScaffoldConfig.update { copy(playbackSpeed = 1.5f) }

        transfer(SettingsBackupItem.SETTINGS)
        new.settings.videoScaffoldConfig.flow.first().let {
            assertEquals(!hadPreview, it.enableFramePreview)
            assertEquals(1.5f, it.playbackSpeed)
        }
        assertFalse(new.settings.defaultMediaPreference.flow.first().resolution == "720P")

        transfer(SettingsBackupItem.PLAYBACK, SettingsBackupItem.MEDIA_PREFERENCE)
        assertEquals(2f, new.settings.videoScaffoldConfig.flow.first().playbackSpeed)
        assertEquals("720P", new.settings.defaultMediaPreference.flow.first().resolution)
    }

    @Test
    fun `a field left at its default is reset to the default`() = runBackupTest {
        val default = old.settings.videoScaffoldConfig.flow.first().playbackSpeed
        new.settings.videoScaffoldConfig.update { copy(playbackSpeed = 2f) }
        transfer(SettingsBackupItem.PLAYBACK)
        assertEquals(default, new.settings.videoScaffoldConfig.flow.first().playbackSpeed)
    }

    @Test
    fun `an item left out of the file is not offered`() = runBackupTest {
        val here = old.backup.read()
        val opened = new.backup.open(old.backup.export(here, SettingsBackupPick(setOf(SettingsBackupItem.PLAYBACK))))
        assertEquals(setOf(SettingsBackupItem.PLAYBACK), opened.items)
        assertNull(opened.user)
        // 勾选里多写的也不会写进来
        new.settings.danmakuEnabled.set(false)
        new.backup.import(opened, SettingsBackupPick(SettingsBackupItem.entries.toSet()))
        assertFalse(new.settings.danmakuEnabled.flow.first())
    }

    // endregion

    // region 屏蔽词

    @Test
    fun `danmaku rules are merged by pattern`() = runBackupTest {
        old.rules.add(rule("both", enabled = false))
        old.rules.add(rule("old"))
        new.rules.add(rule("both"))
        new.rules.add(rule("new"))
        transfer(SettingsBackupItem.DANMAKU)
        assertEquals(mapOf("both" to false, "new" to true, "old" to true), new.rules.flow.first().associate { it.regex to it.enabled })
    }

    // endregion

    // region 数据源

    @Test
    fun `importing sources adds and updates but deletes nothing`() = runBackupTest {
        old.addOwnSource("shared", password = "newer")
        old.addOwnSource("old only")
        new.addOwnSource("shared", password = "older")
        new.addOwnSource("new only")
        val opened = transfer(SettingsBackupItem.MEDIA_SOURCES)
        assertEquals(setOf("shared", "old only", "new only"), new.ownSources().keys)
        assertEquals("newer", new.ownSources().getValue("shared"))
        assertEquals(listOf("new only"), opened.othersHere.map { it.name })
    }

    @Test
    fun `deleting other sources is a separate choice`() = runBackupTest {
        old.addOwnSource("old only")
        new.addOwnSource("new only")
        new.subscribe("https://example.com/new.json", "s1")
        new.servers.update { it.copy(servers = listOf(DanmakuServerEntry(name = "mine", url = "https://danmaku.example.org"))) }
        val opened = new.backup.open(old.exported())
        assertEquals(setOf("new only", "example.com/new.json", "mine"), opened.othersHere.mapTo(HashSet()) { it.name })
        new.backup.import(opened, SettingsBackupPick(setOf(SettingsBackupItem.MEDIA_SOURCES), deleteOtherSources = true))
        assertEquals(setOf("old only"), new.ownSources().keys)
        assertEquals(emptyList(), new.subscriptions.flow.first())
        assertTrue(new.instances.flow.first().none { it.config.subscriptionId != null })
        assertEquals(emptyList(), new.servers.current().servers)
    }

    @Test
    fun `a subscription brings its sources with their switches right away`() = runBackupTest {
        old.subscribe("https://example.com/list.json", "s1", "s2")
        val off = old.instances.flow.first().single { it.config.idInSubscription == "s2" }
        old.instances.updateSave(off.instanceId) { copy(isEnabled = false) }
        val opened = transfer(SettingsBackupItem.MEDIA_SOURCES)
        val subscription = new.subscriptions.flow.first().single()
        assertEquals("https://example.com/list.json", subscription.url)
        assertEquals(2, opened.sources.single { it.kind == SettingsBackupSource.Kind.SUBSCRIPTION }.count)
        val sources = new.instances.flow.first().filter { it.config.subscriptionId == subscription.subscriptionId }
        assertEquals(mapOf("s1" to true, "s2" to false), sources.associate { it.config.idInSubscription!! to it.isEnabled })
        assertEquals(1, new.subscriptionUpdates)
        // 再导一次不会变成两份
        transfer(SettingsBackupItem.MEDIA_SOURCES)
        assertEquals(2, new.instances.flow.first().count { it.config.subscriptionId == subscription.subscriptionId })
    }

    @Test
    fun `only the chosen sources are written and they take the order of the file`() = runBackupTest {
        for (name in listOf("c", "b", "a")) old.addOwnSource(name)
        old.subscribe("https://example.com/list.json", "s1")
        for (name in listOf("a", "b", "c")) new.addOwnSource(name, password = "mine")
        val opened = new.backup.open(old.exported())
        new.backup.import(opened, SettingsBackupPick(setOf(SettingsBackupItem.MEDIA_SOURCES), setOf(opened.source("c").id, opened.source("a").id)))
        // 没勾的之间先后不变
        assertEquals(listOf("c", "a", "b"), new.ownSources().keys.toList())
        assertEquals("mine", new.ownSources().getValue("b"))
        assertEquals(emptyList(), new.subscriptions.flow.first())
    }

    @Test
    fun `a local folder comes back when this device has the folder`() = runBackupTest {
        old.addLocalFolder("Movies", folder("disk/movies"), folder("disk/gone"))
        old.addOwnSource("mine")
        dir.resolve("disk/movies").createDirectories()
        new.disks += folder("disk")
        val opened = transfer(SettingsBackupItem.MEDIA_SOURCES)
        assertEquals(emptyList(), opened.missingFolders)
        assertEquals(old.localFolder("Movies"), new.localFolder("Movies"))
        // 清除数据再导入: 编号不变, 指着它的记录还认得出
        assertEquals(old.instances.flow.first().single { it.name == "Movies" }.mediaSourceId, new.instances.flow.first().single { it.name == "Movies" }.mediaSourceId)
        transfer(SettingsBackupItem.MEDIA_SOURCES)
        assertEquals(1, new.instances.flow.first().count { it.name == "Movies" })
    }

    @Test
    fun `local folders that are not on this device are named and left out`() = runBackupTest {
        old.addLocalFolder("Movies", folder("disk/movies"))
        old.addLocalFolder("Everything")
        old.addOwnSource("mine")
        // 没有盘 (iPhone)
        var opened = transfer(SettingsBackupItem.MEDIA_SOURCES)
        assertEquals(listOf("Movies", "Everything"), opened.missingFolders.map { it.name })
        assertEquals(listOf("mine"), opened.sources.map { it.name })
        assertEquals(listOf("mine"), new.ownSources().keys.toList())
        // 有盘、没有那个文件夹
        dir.resolve("disk").createDirectories()
        new.disks += folder("disk")
        opened = transfer(SettingsBackupItem.MEDIA_SOURCES)
        assertEquals(listOf("Movies"), opened.missingFolders.map { it.name })
        assertEquals(setOf("mine", "Everything"), new.ownSources().keys)
    }

    @Test
    fun `without the permission to read folders the disk being there is enough`() = runBackupTest {
        old.addLocalFolder("Movies", folder("disk/movies"))
        old.addLocalFolder("Elsewhere", folder("disk2/movies"))
        new.disks += folder("disk")
        new.canReadFolders = false
        val opened = transfer(SettingsBackupItem.MEDIA_SOURCES)
        assertEquals(listOf("Elsewhere"), opened.missingFolders.map { it.name })
        assertEquals(listOf("Movies"), new.ownSources().keys.toList())
    }

    @Test
    fun `a local folder whose disk is not connected is kept when the other sources are deleted`() = runBackupTest {
        old.addLocalFolder("Movies", folder("disk/movies"))
        old.addOwnSource("mine")
        val text = old.exported()
        // 同一台设备, 盘没接着
        old.addLocalFolder("Later", folder("disk/later"))
        val opened = old.backup.open(text)
        assertEquals(listOf("Movies"), opened.missingFolders.map { it.name })
        assertEquals(listOf("Later"), opened.othersHere.map { it.name })
        old.backup.import(opened, SettingsBackupPick(setOf(SettingsBackupItem.MEDIA_SOURCES), deleteOtherSources = true))
        assertEquals(setOf("Movies", "mine"), old.ownSources().keys)
    }

    @Test
    fun `a local folder is not counted as a drive login`() = runBackupTest {
        old.settings.cloudDriveAccounts.update { with("local-1", CloudDriveAccount(username = LocalFolderDrive.ACCOUNT_NAME)) }
        assertFalse(SettingsBackupItem.DRIVE_ACCOUNTS in old.backup.read().items)
        old.signInToDrive()
        assertEquals(1, old.backup.read().counts[SettingsBackupItem.DRIVE_ACCOUNTS])
    }

    @Test
    fun `choices that name a source arrive together with the source`() = runBackupTest {
        old.addOwnSource("mine")
        val id = old.instances.flow.first().single { it.name == "mine" }.mediaSourceId
        old.preferences.edit { it[stringPreferencesKey("42")] = """{"mediaSourceId":"$id"}""" }
        // 编号已经被这台上别的源占着: 会另起一个
        new.addOwnSource("other", mediaSourceId = id)
        transfer(SettingsBackupItem.MEDIA_SOURCES, SettingsBackupItem.SUBJECT_CHOICES)
        val mine = new.instances.flow.first().single { it.name == "mine" }.mediaSourceId
        assertEquals("""{"mediaSourceId":"$mine"}""", new.preferences.data.first()[stringPreferencesKey("42")])
    }

    // endregion

    // region 播放记录与订阅

    @Test
    fun `deleted history and cancelled subscriptions stay out of the file`() = runBackupTest {
        old.watching.history += listOf(EpisodeHistory(1, 1000, updatedAtMillis = 5), EpisodeHistory(2, 1000, updatedAtMillis = 5, deletedAtMillis = 6))
        old.watching.subscriptions = SyncedSubscriptions(first = true, listOf(SyncedSubscription(10, 1, name = "a"), SyncedSubscription(11, 1, subscribed = false)))
        val opened = transfer(SettingsBackupItem.HISTORY, SettingsBackupItem.SUBSCRIPTIONS)
        assertEquals(1, opened.counts[SettingsBackupItem.HISTORY])
        assertEquals(1, opened.counts[SettingsBackupItem.SUBSCRIPTIONS])
        assertEquals(listOf(1), new.watching.history.map { it.episodeId })
        assertEquals(listOf(10), new.watching.subscriptions.subjects.map { it.subjectId })
    }

    @Test
    fun `history of another user is marked and not chosen`() = runBackupTest {
        old.watching.history += EpisodeHistory(1, 1000, updatedAtMillis = 5)
        new.user = SettingsBackupUser(local = false, bangumiId = 2, name = "B")
        val opened = new.backup.open(old.exported())
        assertTrue(opened.fromOtherUser)
        assertEquals("A", opened.user?.name)
        assertFalse(SettingsBackupItem.HISTORY in opened.defaultItems)
        // 还没登录: 不知道是不是别人的, 照常勾着
        new.user = null
        assertTrue(SettingsBackupItem.HISTORY in new.backup.open(old.exported()).defaultItems)
    }

    @Test
    fun `an item that cannot be written is reported and the others still go in`() = runBackupTest {
        old.watching.subscriptions = SyncedSubscriptions(subjects = listOf(SyncedSubscription(10, 1)))
        old.settings.danmakuEnabled.set(false)
        new.watching.subscribable = false
        val opened = new.backup.open(old.exported())
        assertEquals(setOf(SettingsBackupItem.SUBSCRIPTIONS), new.backup.import(opened, SettingsBackupPick(opened.defaultItems)).failed)
        assertFalse(new.settings.danmakuEnabled.flow.first())
    }

    // endregion

    // region 登录信息

    @Test
    fun `chosen sign-ins are restored`() = runBackupTest {
        old.signInToDrive()
        old.tokens.restoreFromTokenSave(token)
        transfer(SettingsBackupItem.DRIVE_ACCOUNTS, SettingsBackupItem.BANGUMI_LOGIN)
        assertEquals("drive-cookie", new.settings.cloudDriveAccounts.flow.first().of("drive").cookie)
        assertEquals(token, new.tokens.getTokenSaveSnapshot())
    }

    @Test
    fun `a login that Bangumi rejects is left out and the rest is imported`() = runBackupTest {
        old.settings.danmakuEnabled.set(false)
        old.tokens.restoreFromTokenSave(token)
        val mine = token.copy(refreshToken = "mine")
        new.tokens.restoreFromTokenSave(mine)
        new.loginRejected = true
        val opened = new.backup.open(old.exported())
        val result = new.backup.import(opened, SettingsBackupPick(setOf(SettingsBackupItem.SETTINGS, SettingsBackupItem.PLAYBACK, SettingsBackupItem.DANMAKU, SettingsBackupItem.BANGUMI_LOGIN)))
        assertTrue(result.loginRejected)
        assertEquals(setOf(SettingsBackupItem.BANGUMI_LOGIN), result.failed)
        assertEquals(setOf(SettingsBackupItem.SETTINGS, SettingsBackupItem.PLAYBACK, SettingsBackupItem.DANMAKU), result.imported)
        assertFalse(new.settings.danmakuEnabled.flow.first())
        assertEquals(mine, new.tokens.getTokenSaveSnapshot())
    }

    // 导入时换账号: 上一个账号的播放记录与订阅收起来, 导入的归新登录的账号
    @Test
    fun `records are imported into the account that the backup signs in to`() = runBackupTest {
        old.watching.history = listOf(EpisodeHistory(202, 1000, updatedAtMillis = 5))
        old.watching.subscriptions = SyncedSubscriptions(subjects = listOf(SyncedSubscription(20, 1)))
        old.tokens.restoreFromTokenSave(token)
        new.watching.history = listOf(EpisodeHistory(101, 1000, updatedAtMillis = 5))
        new.watching.owner = 9
        transfer(SettingsBackupItem.HISTORY, SettingsBackupItem.SUBSCRIPTIONS, SettingsBackupItem.BANGUMI_LOGIN)
        assertEquals(1, new.watching.owner)
        assertEquals(listOf(202), new.watching.history.map { it.episodeId })
        assertEquals(listOf(20), new.watching.subscriptions.subjects.map { it.subjectId })
        assertEquals(listOf(101), new.watching.setAside.map { it.episodeId })
    }

    @Test
    fun `records of another account are left out when its login is rejected`() = runBackupTest {
        old.watching.history = listOf(EpisodeHistory(202, 1000, updatedAtMillis = 5))
        old.watching.subscriptions = SyncedSubscriptions(subjects = listOf(SyncedSubscription(20, 1)))
        old.tokens.restoreFromTokenSave(token)
        val watched = setOf(SettingsBackupItem.HISTORY, SettingsBackupItem.SUBSCRIPTIONS, SettingsBackupItem.BANGUMI_LOGIN)
        val text = old.exported()
        new.loginRejected = true
        new.user = SettingsBackupUser(local = false, bangumiId = 9)
        assertEquals(watched, new.backup.import(new.backup.open(text), SettingsBackupPick(watched)).failed)
        assertEquals(emptyList(), new.watching.history)
        // 本来就是这个账号的照写
        new.user = SettingsBackupUser(local = false, bangumiId = 1)
        assertEquals(setOf(SettingsBackupItem.BANGUMI_LOGIN), new.backup.import(new.backup.open(text), SettingsBackupPick(watched)).failed)
        assertEquals(listOf(202), new.watching.history.map { it.episodeId })
    }

    // 上一个账号的没收起来: 不混在一起
    @Test
    fun `records are left out when the account could not be switched`() = runBackupTest {
        old.watching.history = listOf(EpisodeHistory(202, 1000, updatedAtMillis = 5))
        old.tokens.restoreFromTokenSave(token)
        new.watching.switchable = false
        val opened = new.backup.open(old.exported())
        val result = new.backup.import(opened, SettingsBackupPick(setOf(SettingsBackupItem.HISTORY, SettingsBackupItem.BANGUMI_LOGIN)))
        assertEquals(setOf(SettingsBackupItem.HISTORY), result.failed)
        assertEquals(emptyList(), new.watching.history)
    }

    // endregion

    // region 文件

    @Test
    fun `the file says where and when it was exported`() = runBackupTest {
        val opened = new.backup.open("\uFEFF" + old.exported() + "\n")
        assertEquals("old", opened.device)
        assertEquals(NOW, opened.exportedAtMillis)
    }

    /** 1.0 各版本导出的: 设置直接放在最外层, 没有数据源等 */
    @Test
    fun `backups of the 1 0 versions are still read`() = runBackupTest {
        new.settings.pikpakConfig.update { copy(username = "kept") }
        val opened = new.backup.open(PLAIN)
        assertEquals(
            setOf(SettingsBackupItem.DANMAKU, SettingsBackupItem.SETTINGS, SettingsBackupItem.MEDIA_PREFERENCE, SettingsBackupItem.PLAYBACK, SettingsBackupItem.BANGUMI_LOGIN),
            opened.items,
        )
        assertNull(opened.exportedAtMillis)
        assertEquals(1, opened.counts[SettingsBackupItem.DANMAKU])
        new.backup.import(opened, SettingsBackupPick(opened.defaultItems))
        assertFalse(new.settings.danmakuEnabled.flow.first())
        assertEquals(2f, new.settings.videoScaffoldConfig.flow.first().playbackSpeed)
        assertEquals(listOf("spoiler"), new.rules.flow.first().map { it.regex })
        assertEquals("kept", new.settings.pikpakConfig.flow.first().username)
        assertNull(new.tokens.getTokenSaveSnapshot().refreshToken)
        new.backup.import(opened, SettingsBackupPick(setOf(SettingsBackupItem.BANGUMI_LOGIN)))
        assertEquals("r-token", new.tokens.getTokenSaveSnapshot().refreshToken)
    }

    @Test
    fun `other files are rejected`() = runBackupTest {
        for (bad in listOf("", "not json", "[]", "{}", """{"format":"izuko-tv-profile","collections":[]}""", """{"uiSettings":"broken"}""")) {
            assertFailsWith<IllegalArgumentException>(bad) { new.backup.open(bad) }
        }
    }

    // endregion

    private class Scenario(val old: Device, val new: Device) {
        /** 从旧设备导出全部, 在新设备上只导入 [items] */
        suspend fun transfer(vararg items: SettingsBackupItem): OpenedSettingsBackup {
            val opened = new.backup.open(old.exported())
            assertEquals(emptySet(), new.backup.import(opened, SettingsBackupPick(items.toSet())).failed)
            return opened
        }
    }

    private fun runBackupTest(block: suspend Scenario.() -> Unit) = runTest {
        Scenario(device("old"), device("new")).block()
    }

    private fun TestScope.device(name: String) = Device(name, dir.resolve(name), backgroundScope)

    private class Device(val name: String, dir: SystemPath, scope: CoroutineScope) {
        init {
            dir.createDirectories()
        }

        val settings = PreferencesRepositoryImpl(MemoryDataStore<Preferences>(mutablePreferencesOf()), UserProfile(1))
        val rules = DanmakuRegexFilterRepositoryImpl(MemoryDataStore(emptyList()))
        val tokens = TokenRepository(MemoryDataStore(TokenSave.Initial))
        val servers = DanmakuServerStore(dir.resolve("servers.json"))
        val instances = MediaSourceInstanceRepositoryImpl(MemoryDataStore(MediaSourceSaves(emptyList())))
        val subscriptions = MediaSourceSubscriptionRepository(MemoryDataStore(MediaSourceSubscriptionsSaveData.Default.copy(list = emptyList())))
        val preferences = MemoryDataStore<Preferences>(mutablePreferencesOf())
        val watching = MemoryWatching()
        var user: SettingsBackupUser? = SettingsBackupUser(local = false, bangumiId = 1, name = "A")
        var subscriptionUpdates = 0

        /** Bangumi 不认备份里的登录 */
        var loginRejected = false

        private val items = TvSyncItems(
            TvSyncItemsFiles(dir.resolve("items.json"), dir.resolve("shelf.json")),
            TvSyncItemsFiles(dir.resolve("shared.json"), dir.resolve("shared-shelf.json")),
            createParts = {
                tvSyncParts(
                    settings, rules, servers, instances, subscriptions, preferences, MemoryDataStore(ManualBrowseMemories.Empty),
                    SubjectSourceTable(MemorySubjectSourceStore()),
                    onSubscriptionAdded = { subscriptionUpdates++ },
                    sourceNames = { instances.flow.first().associate { it.instanceId to it.name } },
                    ensureShareSource = {},
                )
            },
            scope = scope,
        )

        /** 接着的盘 */
        val disks = mutableListOf<String>()
        var canReadFolders = true
        private val localFolders = object : LocalFolderRoots {
            override fun roots() = disks.map { LocalFolderRoot(it, it) }
            override fun isAccessible() = canReadFolders
        }

        val backup = SettingsBackup(
            settings, rules, tokens, items, watching, subscriptions,
            currentUser = { user }, deviceName = { name }, localFolders = localFolders, signIn = ::signIn, clock = { NOW },
        )

        private suspend fun signIn(login: TokenSave): Boolean {
            if (loginRejected) return false
            tokens.restoreFromTokenSave(login)
            return true
        }

        suspend fun exported(): String = backup.read().let { backup.export(it, SettingsBackupPick(it.items)) }

        suspend fun signInToDrive() = settings.cloudDriveAccounts.update {
            with("drive", CloudDriveAccount(cookie = "drive-cookie", username = "u", loggedInAt = 1))
        }

        suspend fun addOwnSource(name: String, password: String? = null, mediaSourceId: String = Uuid.randomString()) = instances.add(
            MediaSourceSave(
                instanceId = Uuid.randomString(),
                mediaSourceId = mediaSourceId,
                factoryId = FactoryId("web-dav"),
                isEnabled = true,
                config = MediaSourceConfig(
                    serializedArguments = buildJsonObject {
                        put("name", name)
                        put("password", password)
                    },
                ),
            ),
        )

        /** 加一个本地文件夹, 媒体文件夹是 [folders] (空 = 各块盘的根) */
        suspend fun addLocalFolder(name: String, vararg folders: String) = instances.add(
            MediaSourceSave(
                instanceId = Uuid.randomString(),
                mediaSourceId = Uuid.randomString(),
                factoryId = FactoryId("cloud-drive"),
                isEnabled = true,
                config = MediaSourceConfig(
                    serializedArguments = buildJsonObject {
                        put("name", name)
                        val protocol = LocalFolderDrive.newProtocol(name)
                        put("protocol", Json.encodeToJsonElement(CloudDriveProtocol.serializer(), protocol.copy(library = DriveLibraryConfig(folders.map(LocalFolderDrive::idOf)))))
                    },
                ),
            ),
        )

        suspend fun localFolder(name: String): JsonElement? =
            (instances.flow.first().single { it.name == name }.config.serializedArguments as JsonObject)["protocol"]

        /** 自己加的数据源: 名字 → 填的密码, 照先后 */
        suspend fun ownSources(): Map<String, String?> = instances.flow.first().filter { it.config.subscriptionId == null }
            .associate { it.name to it.password }

        /** 加一个订阅与它带来的数据源 */
        suspend fun subscribe(url: String, vararg ids: String) {
            val subscriptionId = Uuid.randomString()
            subscriptions.add(MediaSourceSubscription(subscriptionId, url))
            for (id in ids) {
                instances.add(
                    MediaSourceSave(
                        instanceId = Uuid.randomString(),
                        mediaSourceId = Uuid.randomString(),
                        factoryId = FactoryId("web-selector"),
                        isEnabled = true,
                        config = MediaSourceConfig(serializedArguments = buildJsonObject { put("name", "source $id") }, subscriptionId = subscriptionId, idInSubscription = id),
                    ),
                )
            }
        }
    }

    private class MemoryWatching : SettingsBackupWatching {
        var history = emptyList<EpisodeHistory>()
        var subscriptions = SyncedSubscriptions()
        var subscribable = true

        /** 播放记录是谁的, 与换账号时收起来的 */
        var owner: Int? = null
        var setAside = emptyList<EpisodeHistory>()
        var switchable = true

        override suspend fun switchAccount(bangumiId: Int): Boolean {
            if (switchable && owner != null && owner != bangumiId) {
                setAside = history
                history = emptyList()
                subscriptions = SyncedSubscriptions()
            }
            if (switchable) owner = bangumiId
            return switchable
        }

        override suspend fun readHistory() = history
        override suspend fun mergeHistory(incoming: List<EpisodeHistory>) {
            history = history + incoming
        }

        override suspend fun readSubscriptions() = subscriptions
        override suspend fun addSubscriptions(incoming: SyncedSubscriptions): Boolean {
            if (subscribable) subscriptions = incoming
            return subscribable
        }
    }

    /** 测试目录里的 [path], 写成设备上文件夹的样子 */
    private fun folder(path: String): String = dir.resolve(path).absolutePath.replace('\\', '/')

    private fun rule(regex: String, enabled: Boolean = true) = DanmakuRegexFilter(id = Uuid.randomString(), name = "", regex = regex, enabled = enabled)

    private fun OpenedSettingsBackup.source(name: String): SettingsBackupSource = assertNotNull(sources.firstOrNull { it.name == name }, name)

    private companion object {
        const val NOW = 1_798_000_000_000L

        val token = Json.decodeFromString(
            TokenSave.serializer(),
            """{"refreshToken":"r-token","accessTokens":{"bangumiAccessToken":"b-token","aniAccessToken":"","expiresAtMillis":1790000000000},"loginFlowVersion":1}""",
        )

        val MediaSourceSave.name: String get() = argument("name").orEmpty()
        val MediaSourceSave.password: String? get() = argument("password")
        private fun MediaSourceSave.argument(key: String): String? =
            ((config.serializedArguments as? JsonObject)?.get(key) as? JsonPrimitive)
                ?.takeIf { it.isString }?.content

        const val PLAIN = """{"danmakuEnabled":false,"danmakuConfig":{},"danmakuFilterConfig":{},"danmakuRegexFilters":[{"id":"1","name":"","regex":"spoiler","enabled":true}],
            "mediaSelectorSettings":{},"defaultMediaPreference":{},"profileSettings":{},"proxySettings":{},"mediaCacheSettings":{},"danmakuSettings":{},"uiSettings":{},
            "themeSettings":{},"updateSettings":{},"videoScaffoldConfig":{"playbackSpeed":2.0},"playerKernelConfig":{},"videoResolverSettings":{},"anitorrentConfig":{},
            "torrentPeerConfig":{},"oneshotActionConfig":{},"analyticsSettings":{},"debugSettings":{},"pikpakConfig":{"username":"someone"},
            "tokenStore":{"refreshToken":"r-token","loginFlowVersion":1}}"""
    }
}
