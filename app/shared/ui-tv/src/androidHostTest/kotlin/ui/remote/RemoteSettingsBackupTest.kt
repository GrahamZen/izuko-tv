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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.add
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionsSaveData
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepositoryImpl
import me.him188.ani.app.data.repository.user.PreferencesRepositoryImpl
import me.him188.ani.app.data.repository.user.TokenRepository
import me.him188.ani.app.data.repository.user.TokenSave
import me.him188.ani.app.domain.backup.SettingsBackup
import me.him188.ani.app.domain.backup.SettingsBackupItem
import me.him188.ani.app.domain.backup.SettingsBackupUser
import me.him188.ani.app.domain.backup.SettingsBackupWatching
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderRoots
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.app.domain.tvremote.sync.TvSyncEntry
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.domain.tvremote.sync.TvSyncItemsFiles
import me.him188.ani.app.domain.tvremote.sync.TvSyncLocal
import me.him188.ani.app.domain.tvremote.sync.TvSyncPart
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.net.URLEncoder
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Web 控制台的设置备份接口 [RemoteSettingsBackup]: 列内容、照勾选导出、认文件、照勾选导入。读写本身见 app-data 的 `SettingsBackupTest` */
class RemoteSettingsBackupTest {
    private val dir = SystemPaths.createTempDirectory("remote-settings-backup-test")
    private val settings = PreferencesRepositoryImpl(MemoryDataStore(mutablePreferencesOf()), UserProfile(1))
    private val sources = MemorySources()

    @BeforeTest
    fun setUp() {
        val items = TvSyncItems(files("own"), files("device"), createParts = { listOf(sources) }, scope = CoroutineScope(Dispatchers.Default))
        val backup = SettingsBackup(
            settings,
            DanmakuRegexFilterRepositoryImpl(MemoryDataStore(emptyList())),
            TokenRepository(MemoryDataStore(TokenSave.Initial)),
            items,
            NoWatching,
            MediaSourceSubscriptionRepository(MemoryDataStore(MediaSourceSubscriptionsSaveData.Default.copy(list = emptyList()))),
            currentUser = { SettingsBackupUser(local = false, bangumiId = 1, name = "Me") },
            deviceName = { "TV" },
            localFolders = LocalFolderRoots.None,
            signIn = { true },
        )
        startKoin { modules(module { single { backup } }) }
        RemoteSettingsBackup.readText = { it.toString() }
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
        RemoteSettingsBackup.readText = { it.load() }
        dir.deleteRecursively()
    }

    @Test
    fun `the list to export has sections and sources and which of them carry a login`() {
        val list = call("GET", RemoteSettingsBackup.LIST_PATH)
        val items = list.items()
        assertEquals(setOf("danmaku", "sources", "settings", "preference", "playback"), items.keys)
        assertTrue(items.values.all { it["on"]!!.jsonPrimitive.boolean })
        assertTrue(items.values.all { it.text("title").isNotBlank() && it.text("note").isNotBlank() })
        val rows = list.sourceRows()
        assertEquals(setOf("Plain", "Private"), rows.map { it.text("name") }.toSet())
        assertEquals(listOf("Private"), rows.filter { it["login"] != null }.map { it.text("name") })
        assertEquals(JsonArray(emptyList()), list["login"])
        assertNull(list["missing"])
        assertNull(list["sources"]!!.jsonObject["others"])
        assertTrue("{0}" in list["sources"]!!.jsonObject.text("chosen") && "{1}" in list["sources"]!!.jsonObject.text("chosen"))
    }

    @Test
    fun `only the chosen items and sources are exported`() {
        val text = export("""{"items":["sources","playback"],"sources":["own:rss|plain"]}""")
        assertFalse("hunter2" in text, text)
        val opened = open(text)
        assertEquals(setOf("sources", "playback"), opened.items().keys)
        assertEquals(listOf("Plain"), opened.sourceRows().map { it.text("name") })
        assertEquals("TV", opened.text("device"))
        assertNotNull(opened["missing"])
        // 文件里没有、这台上有的
        assertEquals("Private", opened["sources"]!!.jsonObject["others"]!!.jsonObject.text("note"))
    }

    @Test
    fun `a chosen file is imported as ticked`() {
        runBlocking { settings.danmakuEnabled.set(false) }
        val text = export("""{"items":["settings","danmaku","sources"],"sources":["own:rss|plain"]}""")
        runBlocking { settings.danmakuEnabled.set(true) }
        sources.entries -= "own:rss|plain"

        assertTrue(import(text, listOf("sources"))["ok"]!!.jsonPrimitive.boolean)
        assertTrue(runBlocking { settings.danmakuEnabled.flow.first() })
        assertEquals(setOf("own:rss|plain", "own:web-dav|private"), sources.entries.keys)

        // 记事本存的文件可能带 BOM
        assertTrue(import("\uFEFF$text\n", listOf("settings", "danmaku", "sources"), deleteOthers = true)["ok"]!!.jsonPrimitive.boolean)
        assertFalse(runBlocking { settings.danmakuEnabled.flow.first() })
        assertEquals(setOf("own:rss|plain"), sources.entries.keys)
    }

    @Test
    fun `local folders that are not on this device are named under the list`() {
        val folder = """{"serializedArguments":{"protocol":{"id":"local-1","type":"local"}}}"""
        sources.entries += "own:cloud-drive|local-1" to Json.parseToJsonElement(folder).jsonObject
        val list = call("GET", RemoteSettingsBackup.LIST_PATH)
        assertTrue("Movies" in list.sourceRows().map { it.text("name") })
        assertNull(list["missingFolders"])
        val opened = open(export("""{"items":["sources"],"sources":null}"""))
        assertTrue("Movies" in opened.text("missingFolders"))
        assertFalse("Movies" in opened.sourceRows().map { it.text("name") })
    }

    @Test
    fun `files that are not a backup are refused with a message`() {
        for (bad in listOf("", "hello", "{}")) {
            for (answer in listOf(open(bad), import(bad, listOf("settings")))) {
                assertFalse(answer["ok"]!!.jsonPrimitive.boolean)
                assertTrue(answer.text("message").isNotBlank())
            }
        }
    }

    @Test
    fun `a device that scans the console gets the whole file`() {
        val text = call("GET", RemoteSettingsBackup.EXPORT_PATH).text("content")
        assertTrue("hunter2" in text)
        assertEquals(setOf("danmaku", "sources", "settings", "preference", "playback"), open(text).items().keys)
    }

    @Test
    fun `only the endpoints that take a file have a larger limit`() {
        assertNotNull(RemoteSettingsBackup.maxBodyBytes(RemoteSettingsBackup.IMPORT_PATH))
        assertNotNull(RemoteSettingsBackup.maxBodyBytes(RemoteSettingsBackup.OPEN_PATH))
        assertNull(RemoteSettingsBackup.maxBodyBytes(RemoteSettingsBackup.EXPORT_PATH))
        assertNull(RemoteSettingsBackup.maxBodyBytes("api/settings/form/save"))
        assertNull(RemoteSettingsBackup.handle(LanHttpRequest("GET", RemoteSettingsBackup.IMPORT_PATH, "", ByteArray(0))))
    }

    private fun call(method: String, path: String, body: String = ""): JsonObject =
        assertNotNull(RemoteSettingsBackup.handle(LanHttpRequest(method, path, "", body.encodeToByteArray())))

    private fun export(pick: String): String =
        call("POST", RemoteSettingsBackup.EXPORT_PATH, "pick=" + URLEncoder.encode(pick, "UTF-8")).text("content")

    private fun open(text: String) = call("POST", RemoteSettingsBackup.OPEN_PATH, text)

    private fun import(text: String, items: List<String>, deleteOthers: Boolean = false) = call(
        "POST", RemoteSettingsBackup.IMPORT_PATH,
        buildJsonObject {
            putJsonObject("pick") {
                putJsonArray("items") { items.forEach { add(it) } }
                put("sources", null as String?)
                put("deleteOthers", deleteOthers)
            }
            put("content", text)
        }.toString(),
    )

    private fun JsonObject.text(key: String): String = this[key]!!.jsonPrimitive.content
    private fun JsonObject.items(): Map<String, JsonObject> =
        this["sections"]!!.jsonArray.flatMap { it.jsonObject["items"]!!.jsonArray }.associate { it.jsonObject.text("id") to it.jsonObject }

    private fun JsonObject.sourceRows(): List<JsonObject> =
        this["sources"]!!.jsonObject["sections"]!!.jsonArray.flatMap { it.jsonObject["rows"]!!.jsonArray }.map { it.jsonObject }

    private fun files(name: String) = TvSyncItemsFiles(dir.resolve("$name.json"), dir.resolve("$name-shelf.json"))

    /** 两个自己加的数据源, 一个填着密码 */
    private class MemorySources : TvSyncPart {
        var entries: Map<String, JsonObject> = mapOf(
            "own:rss|plain" to JsonObject(emptyMap()),
            "own:web-dav|private" to JsonObject(mapOf("password" to JsonPrimitive("hunter2"))),
        )
        override val item get() = TvSyncItem.MEDIA_SOURCES
        override val changes: Flow<Unit> get() = emptyFlow()
        override suspend fun read() = entries.mapValues { TvSyncLocal(it.value) }
        override suspend fun names() = mapOf("own:rss|plain" to "Plain", "own:web-dav|private" to "Private", "own:cloud-drive|local-1" to "Movies")
        override suspend fun write(entries: Map<String, TvSyncEntry>) {
            for ((key, entry) in entries) this.entries = if (entry.gone) this.entries - key else this.entries + (key to entry.value.jsonObject)
        }
    }

    private object NoWatching : SettingsBackupWatching {
        override suspend fun switchAccount(bangumiId: Int) = true
        override suspend fun readHistory() = emptyList<EpisodeHistory>()
        override suspend fun mergeHistory(incoming: List<EpisodeHistory>) = Unit
        override suspend fun readSubscriptions() = SyncedSubscriptions()
        override suspend fun addSubscriptions(incoming: SyncedSubscriptions) = true
    }
}
