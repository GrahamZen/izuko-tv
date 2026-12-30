/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.repository.media.MediaSourceInstanceRepositoryImpl
import me.him188.ani.app.data.repository.media.MediaSourceSaves
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionsSaveData
import me.him188.ani.app.domain.media.continuation.BorrowedLineages
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.continuation.createTestLineageRepository
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAddedShareMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.DriveShareLocation
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderDrive
import me.him188.ani.app.domain.mediasource.instance.MediaSourceSave
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscription
import me.him188.ani.app.domain.tvremote.sync.text
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.utils.platform.Uuid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** 手机与电视各一套数据源 (同一个源两边编号不同), 手机带来的来源在电视上怎么认、什么时候用 */
class TvCastSourceTest {
    @Test
    fun `the source remembered on the phone is found under the TV id of the same source`() = runTest {
        val phone = device("Site A", "Site B")
        val tv = device("Site B", "Site A")
        phone.remember("Site A")
        assertNotEquals(phone.idOf("Site A"), tv.idOf("Site A"))

        tv.cast.offer(SUBJECT, phone.cast.sourceOf(SUBJECT))

        assertEquals(webLineage(tv.idOf("Site A")), tv.cast.lineageOf(SUBJECT))
        assertNull(tv.cast.lineageOf(SUBJECT + 1), "别的番不受影响")
    }

    @Test
    fun `what the TV already has is never replaced`() = runTest {
        val phone = device("Site A")
        phone.remember("Site A")
        val source = assertNotNull(phone.cast.sourceOf(SUBJECT))

        val subscribed = TorrentLineage("bt", null, "group", "1080P", listOf("CHS"))
        val following = device("Site A", subscribed = { subscribed })
        following.cast.offer(SUBJECT, source)
        assertEquals(subscribed, following.cast.lineageOf(SUBJECT), "电视订阅在用的版本")

        val remembering = device("Site A", remembersSource = true)
        remembering.cast.offer(SUBJECT, source)
        assertNull(remembering.cast.lineageOf(SUBJECT), "电视记住了源或手动找到的那一页")
    }

    @Test
    fun `a source the TV does not have or has turned off is not used`() = runTest {
        val phone = device("Site A")
        phone.remember("Site A")
        val source = phone.cast.sourceOf(SUBJECT)

        val without = device("Site B")
        without.cast.offer(SUBJECT, source)
        assertNull(without.cast.lineageOf(SUBJECT))

        val off = device("Site A")
        off.instances.updateSave(off.source("Site A").instanceId) { copy(isEnabled = false) }
        off.cast.offer(SUBJECT, source)
        assertNull(off.cast.lineageOf(SUBJECT))
    }

    @Test
    fun `a built-in source with the same id on both sides still has to exist on the TV`() = runTest {
        val phone = device()
        phone.instances.add(save("Built in", id = "builtin"))
        phone.lineages.setLineage(SUBJECT, webLineage("builtin"))
        val source = phone.cast.sourceOf(SUBJECT)

        val without = device("Site A")
        without.cast.offer(SUBJECT, source)
        assertNull(without.cast.lineageOf(SUBJECT))

        val with = device("Site A")
        with.instances.add(save("Built in", id = "builtin"))
        with.cast.offer(SUBJECT, source)
        assertEquals(webLineage("builtin"), with.cast.lineageOf(SUBJECT))
    }

    @Test
    fun `a drive share is opened by any share search of the same drive on the TV`() = runTest {
        val share = DriveShareLocation("share1", "abcd", "Some show", "folder1", listOf("Some show", "1080P"))
        val phone = device()
        val added = save("Added shares", factory = CloudDriveAddedShareMediaSource.FactoryId, drive = "drive-a")
        phone.instances.add(added)
        phone.lineages.setLineage(SUBJECT, DriveShareLineage(added.mediaSourceId, "drive-a", share))
        val source = assertNotNull(phone.cast.sourceOf(SUBJECT))

        val tv = device("Site A")
        tv.instances.add(save("Other drive search", factory = CloudDriveShareSearchMediaSource.FactoryId, drive = "drive-b"))
        tv.cast.offer(SUBJECT, source)
        assertNull(tv.cast.lineageOf(SUBJECT), "电视上只有别的网盘")

        val search = save("Drive search", factory = CloudDriveShareSearchMediaSource.FactoryId, drive = "drive-a")
        tv.instances.add(search)
        assertEquals(DriveShareLineage(search.mediaSourceId, "drive-a", share), tv.cast.lineageOf(SUBJECT))
    }

    @Test
    fun `nothing is sent for what only the phone has`() = runTest {
        val phone = device("Site A")
        assertNull(phone.cast.sourceOf(SUBJECT), "没记过")

        phone.lineages.setLineage(SUBJECT, webLineage(Uuid.randomString()))
        assertNull(phone.cast.sourceOf(SUBJECT), "记的数据源已经删掉")

        val folder = save("Folder", protocolType = LocalFolderDrive.TYPE)
        phone.instances.add(folder)
        phone.lineages.setLineage(SUBJECT, webLineage(folder.mediaSourceId))
        assertNull(phone.cast.sourceOf(SUBJECT), "本地文件夹")
    }

    @Test
    fun `playing again without a source forgets the one brought before`() = runTest {
        val phone = device("Site A")
        val tv = device("Site A")
        phone.remember("Site A")
        tv.cast.offer(SUBJECT, phone.cast.sourceOf(SUBJECT))
        tv.cast.offer(SUBJECT, null)
        assertNull(tv.cast.lineageOf(SUBJECT))
    }

    @Test
    fun `a source written by a newer version is ignored`() = runTest {
        val tv = device("Site A")
        tv.cast.offer(SUBJECT, """{"type":"from-the-future","mediaSourceId":"x"}""")
        assertNull(tv.cast.lineageOf(SUBJECT))
        tv.cast.offer(SUBJECT, "not json")
        assertNull(tv.cast.lineageOf(SUBJECT))
    }

    /** 一台设备: 同一个订阅带来 [names] 这几个数据源, 编号随机 */
    private suspend fun device(vararg names: String, remembersSource: Boolean = false, subscribed: BorrowedLineages = BorrowedLineages.None): Device {
        val device = Device(remembersSource, subscribed)
        val subscriptionId = Uuid.randomString()
        device.subscriptions.add(MediaSourceSubscription(subscriptionId = subscriptionId, url = "https://example.org/sources.json"))
        for (name in names) device.instances.add(save(name, subscriptionId = subscriptionId))
        return device
    }

    private class Device(remembersSource: Boolean, subscribed: BorrowedLineages) {
        val instances = MediaSourceInstanceRepositoryImpl(MemoryDataStore(MediaSourceSaves.Empty))
        val subscriptions = MediaSourceSubscriptionRepository(MemoryDataStore(MediaSourceSubscriptionsSaveData.Default.copy(list = emptyList())))
        val lineages = createTestLineageRepository()
        val cast = TvCastSource(lineages, instances, subscriptions, subscribed, remembersSource = { remembersSource })

        suspend fun source(name: String) = instances.flow.first().single { (it.config.serializedArguments as JsonObject).text("name") == name }
        suspend fun idOf(name: String) = source(name).mediaSourceId
    }

    private fun save(
        name: String,
        id: String = Uuid.randomString(),
        subscriptionId: String? = null,
        protocolType: String? = null,
        factory: FactoryId = FactoryId("web-selector"),
        drive: String? = null,
    ) = MediaSourceSave(
        instanceId = Uuid.randomString(),
        mediaSourceId = id,
        factoryId = factory,
        isEnabled = true,
        config = MediaSourceConfig(
            serializedArguments = buildJsonObject {
                put("name", name)
                drive?.let { put("drive", it) }
                protocolType?.let { putJsonObject("protocol") { put("type", it) } }
            },
            subscriptionId = subscriptionId,
        ),
    )

    private suspend fun Device.remember(name: String) = lineages.setLineage(SUBJECT, webLineage(idOf(name)))

    private fun webLineage(sourceId: String): PlaybackLineage = WebSourceLineage(sourceId, "Some show", "Line 1", "https://site.example.org/1")

    private companion object {
        const val SUBJECT = 12
    }
}
