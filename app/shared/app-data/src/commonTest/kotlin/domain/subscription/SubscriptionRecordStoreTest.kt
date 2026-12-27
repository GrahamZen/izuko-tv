/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import me.him188.ani.app.data.models.preference.TvPlayNextAction
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.app.domain.devicemigration.DataFileOwner
import me.him188.ani.app.domain.devicemigration.DeviceMigrationDataFiles
import me.him188.ani.app.domain.media.continuation.DriveFolderLineage
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.continuation.encodedKey
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.mediasource.clouddrive.DriveFolderLocation
import me.him188.ani.app.domain.mediasource.clouddrive.DriveShareLocation
import me.him188.ani.app.domain.subscription.rules.withSubject
import me.him188.ani.app.domain.subscription.rules.without
import me.him188.ani.app.domain.subscription.schedule.DownloadVersionPreference
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createDirectories
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.isDirectory
import me.him188.ani.utils.io.readText
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * 订阅记录的存与改 ([SubscriptionRecordStore]): 整机一份与当前用户档一份在一把锁里; 两层的读法与每次写都过一遍的
 * [SubscriptionsState.normalized]; 换电视; 收藏联动的规则 ([SubscriptionBindings]) 与确认开关是纯函数.
 */
class SubscriptionRecordStoreTest {
    /** 内存里的订阅记录文件: 锁、事件、两层的读法与过滤都用它 */
    private val files = TestRecordFiles(advanced = null)

    /** 临时目录里真的文件: 往返、读不懂、读出 IO 错、按用户档的文件、换电视用它 */
    private val tempDirectory = SystemPaths.createTempDirectory("subscription-record-store-test")
    private val path = tempDirectory.resolve(SubscriptionRecordStore.DEVICE_FILE_NAME)
    private fun profilePath(profile: Int) =
        tempDirectory.resolve(if (profile == 1) SubscriptionProfileState.FILE_NAME else "subscription_profile_user$profile.json")

    @AfterTest
    fun cleanup() {
        tempDirectory.deleteRecursively()
    }

    private var now = 1_000L
    private fun store(profile: Int = 1) = files.store(profile) { now }

    private fun fileStore(profile: Int = 1) = SubscriptionRecordStore(
        recordFileOf(JsonUserDataFile(path, SubscriptionStoreState.serializer())),
        recordFileOf(JsonUserDataFile(profilePath(profile), SubscriptionProfileState.serializer())),
        clock = { now },
    )

    /** 真文件里此刻存的整机那份 */
    private suspend fun savedDevice(): SubscriptionStoreState = JsonUserDataFile(path, SubscriptionStoreState.serializer()).read() ?: SubscriptionStoreState()

    private val torrent = TorrentLineage("dmhy", null, "喵萌奶茶屋", "1080P", listOf("CHS"))

    // ---- 读与写

    @Test
    fun `a device without a file has nothing and an unchanged write writes nothing nor tells`() = runTest {
        val store = store()
        val changes = mutableListOf<SubscriptionRecordChange>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.changes.collect { changes += it } }
        assertNull(store.peek(), "读之前没有")
        assertEquals(SubscriptionsState(SubscriptionStoreState(), SubscriptionProfileState()), store.state())
        assertTrue(store.write(SubscriptionOrigin.User) { state, _ -> state }.written)
        assertTrue(store.write(SubscriptionOrigin.User) { state, _ -> state.copy(device = state.device.copy()) }.written, "内容一样也不写")
        assertEquals(0, files.deviceFile.writes)
        assertEquals(emptyList(), changes, "没变的写不发")
        store.write(SubscriptionOrigin.Import) { state, _ -> state.copy(device = state.device.copy(subjects = mapOf(1 to Subscription(subscribedAtMillis = 100)))) }
        assertEquals(setOf(1), files.device().subjects.keys)
        assertEquals(0, files.profileFile(1).writes, "这个档的没变不写")
        assertEquals(listOf(SubscriptionRecordChange(setOf(1), SubscriptionOrigin.Import)), changes)
    }

    @Test
    fun `a write keeps a selection for every wanted subject and drops the ones nobody wants`() = runTest {
        val store = store()
        store.write(SubscriptionOrigin.User) { state, _ -> state.copy(device = state.device.copy(subjects = mapOf(1 to Subscription(subscribedAtMillis = 100)))) }
        assertEquals(SubjectSelection(SubscribedVersion(createdAtMillis = 100)), files.device().selections.getValue(1), "订上了就有一份空的自动版本")
        store.write(SubscriptionOrigin.User) { state, _ -> state.copy(device = state.device.copy(subjects = emptyMap())) }
        assertEquals(emptyMap(), files.device().selections, "谁都不要了去掉")
    }

    @Test
    fun `a change that cannot be written is not kept nor told`() = runTest {
        // 整机那份读出 IO 错 (同名目录代替): 这个进程里不写它 (见 JsonUserDataFile), 写不进
        path.createDirectories()
        val store = fileStore()
        val emitted = mutableListOf<SubscriptionsState>()
        val changes = mutableListOf<SubscriptionRecordChange>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.flow.collect { emitted += it } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.changes.collect { changes += it } }
        val change: (SubscriptionsState, Long) -> SubscriptionsState = { state, _ ->
            state.copy(device = state.device.copy(settings = state.device.settings.copy(defaults = state.device.settings.defaults.with(false, DownloadMode.AUTO))))
        }
        // 写不进: 不改 (界面上不当成存下了), 不发
        assertFalse(store.write(SubscriptionOrigin.User, change).written)
        assertEquals(DownloadMode.OFF, store.state().device.settings.defaults.airing)
        assertEquals(1, emitted.size)
        assertEquals(emptyList(), changes)
        assertTrue(path.isDirectory(), "原来的不盖掉")
        // 下次启动读得出来了: 照常写
        path.deleteRecursively()
        val next = fileStore()
        assertTrue(next.write(SubscriptionOrigin.User, change).written)
        assertEquals(DownloadMode.AUTO, savedDevice().settings.defaults.airing)
    }

    @Test
    fun `records that fail to read are not written and are read again a while later`() = runTest {
        fun defaults(mode: DownloadMode): (SubscriptionsState, Long) -> SubscriptionsState = { state, _ ->
            state.copy(device = state.device.copy(settings = state.device.settings.copy(defaults = state.device.settings.defaults.with(false, mode))))
        }
        assertTrue(store().write(SubscriptionOrigin.User, defaults(DownloadMode.AUTO)).written)
        // 下次启动时整机那份一时读不了 (IO 错): 给空的, 标着没读出来
        files.deviceFile.readFailing = true
        val store = store()
        assertEquals(DownloadMode.OFF, store.state().device.settings.defaults.airing)
        assertTrue(store.readFailed)
        // 这时不写 (不然拿空的盖掉原来的)
        val writes = files.deviceFile.writes
        assertFalse(store.write(SubscriptionOrigin.User, defaults(DownloadMode.OFF)).written)
        assertEquals(writes, files.deviceFile.writes)
        // 读得了了: 隔一会儿以后再读, 读成了照常
        files.deviceFile.readFailing = false
        assertTrue(store.readFailed, "没到再读的时候")
        now += SubscriptionRecordStore.REREAD_AFTER.inWholeMilliseconds
        assertEquals(DownloadMode.AUTO, store.state().device.settings.defaults.airing)
        assertFalse(store.readFailed)
        assertTrue(store.write(SubscriptionOrigin.User, defaults(DownloadMode.OFF)).written)
        assertEquals(DownloadMode.OFF, files.device().settings.defaults.airing)
    }

    @Test
    fun `the change is told outside the lock so a collector can read and write again`() = runTest {
        val store = store()
        val seen = mutableListOf<Set<Int>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            store.changes.collect { change ->
                // 收事件的人在回调里读、再写一次: 锁已经放开了
                seen += store.state().subjects.keys
                if (change.origin != SubscriptionOrigin.Engine) {
                    store.write(SubscriptionOrigin.Engine) { state, _ -> state.copy(device = state.device.copy(settings = state.device.settings.copy(optionHelp = true))) }
                }
            }
        }
        store.write(SubscriptionOrigin.User) { state, _ -> state.copy(device = state.device.copy(subjects = mapOf(1 to Subscription(subscribedAtMillis = 5)))) }
        assertEquals(listOf(setOf(1), setOf(1)), seen)
        assertTrue(store.state().device.settings.optionHelp)
    }

    @Test
    fun `the flow starts from the files and gives each written change`() = runTest {
        files.deviceFile.saved = SubscriptionStoreState(subjects = mapOf(1 to Subscription(subscribedAtMillis = 5)))
        val store = store()
        assertEquals(setOf(1), store.flow.first().subjects.keys)
        val collected = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            assertEquals(listOf(setOf(1), setOf(1, 2), setOf(2)), store.flow.take(3).toList().map { it.subjects.keys })
        }
        store.write(SubscriptionOrigin.User) { state, _ -> state.copy(device = state.device.copy(subjects = state.device.subjects + (2 to Subscription(subscribedAtMillis = 6)))) }
        store.write(SubscriptionOrigin.User) { state, _ -> state.copy(device = state.device.copy(subjects = state.device.subjects - 1)) }
        collected.join()
    }

    @Test
    fun `the whole store reads back from its json files`() = runTest {
        val version = SubscribedVersion(
            mode = VersionMode.AUTO,
            auto = PickedVersion(torrent, "喵萌 1080P", lagMillis = 3_600_000, pickedAtMillis = 10),
            miss = VersionMiss(30, listOf("720P")),
            createdAtMillis = 5,
            updatedAtMillis = 30,
        )
        val state = SubscriptionStoreState(
            subjects = mapOf(
                1 to Subscription(
                    subscribedAtMillis = 5,
                    finished = true,
                    download = DownloadSwitch(on = true, onAtMillis = 40, airedUnread = true),
                    news = VersionNews(8),
                    episodes = mapOf(
                        11 to episodeRecord(state = EpisodeState.WANT, found = FoundMedia("m11", "k", 41)),
                        12 to episodeRecord(state = EpisodeState.REPLACE, media = TestPick("m12", "dmhy", 45, byUser = true)),
                        13 to episodeRecord(state = EpisodeState.SKIP, dead = setOf("d")),
                        14 to episodeRecord(
                            state = EpisodeState.DELIVERED,
                            trouble = EpisodeTrouble(TroubleKind.FAILED, 50, mediaId = "m14", failWhy = FailWhy.STUCK, stalledAfterHours = 2),
                            search = EpisodeSearch(51, lookedAtMillis = 52, retryAtMillis = 53),
                        ),
                    ),
                ),
                2 to Subscription(subscribedAtMillis = 6),
            ),
            selections = mapOf(
                1 to SubjectSelection(version, request = SelectionRequest(SubscriptionOrigin.Import, 4)),
                2 to SubjectSelection(
                    SubscribedVersion(
                        auto = PickedVersion(DriveShareLineage("drive", "d", DriveShareLocation("s", "", "站", "f", listOf("番"))), "f"),
                        createdAtMillis = 6,
                    ),
                ),
            ),
            settings = SubscriptionSettings(
                defaults = SubscribeDefaults().with(true, DownloadMode.AUTO),
                downloadWatched = true,
                downloadPreference = DownloadVersionPreference(
                    kindOrder = listOf(SourceCategory.DRIVE, SourceCategory.BT),
                    fallbackResolutions = listOf("2160P"),
                    fallbackSubtitleLanguageIds = listOf("CHS"),
                    excludedTitlePatterns = listOf("原盘"),
                    requiredTitlePatterns = listOf("1080"),
                ),
                maxActiveDownloads = 3,
                lateWait = LateWaits(btHours = 48, driveHours = 72, webHours = 12, from = LateWaitFrom.AIRED),
                lateAction = LateAction.NOTIFY,
                confirms = SubscribeConfirms(delete = false),
                playNextAction = TvPlayNextAction.entries.last(),
                optionHelp = true,
                onboarded = true,
                introduced = true,
            ),
            bindings = SubscriptionBindings(
                subscribeOn = mapOf(UnifiedCollectionType.DOING to 100L),
                unsubscribeOn = mapOf(UnifiedCollectionType.DROPPED to 200L),
            ),
            newWorks = listOf(NewWorksWatch(1, "First", 4, known = setOf(1, 2, 3), found = listOf(NewWork(3, "第三季", 60)))),
            ended = mapOf(9 to Ended(80, PickedVersion(DriveFolderLineage("own", "d", DriveFolderLocation("f1", listOf("番", "第一季"))), "第一季"))),
        )
        assertTrue(fileStore().write(SubscriptionOrigin.User) { current, _ -> current.copy(device = state) }.written)
        assertTrue(path.exists())
        // 下次启动 (新的一份) 读回来一样
        assertEquals(state, fileStore().state().device)
    }

    @Test
    fun `the feedback text carries the device and the profile records in full`() = runTest {
        path.writeText("""{"subjects":{"3":{"subscribedAtMillis":7}}}""")
        val text = fileStore().feedbackText()
        val lines = text.lines()
        assertEquals(listOf("# device", "# profile"), lines.filter { it.startsWith("#") })
        assertTrue(lines[1].contains("\"subscribedAtMillis\":7"), "整机的那份照文件写")
        assertTrue(lines[1].contains("\"download\""), "默认值也写出来: $text")
    }

    @Test
    fun `fields the file does not have take their factory values`() = runTest {
        path.writeText("""{"subjects":{"3":{"subscribedAtMillis":7,"unknown":true}},"settings":{"onboarded":true}}""")
        val state = fileStore().state().device
        assertEquals(Subscription(subscribedAtMillis = 7), state.subjects.getValue(3))
        assertEquals(DownloadSwitch(), state.subjects.getValue(3).download, "没开过下载")
        assertNull(state.subjects.getValue(3).news, "文件里没记的: 不在「已查到版本」里")
        assertEquals(SubscriptionSettings(onboarded = true), state.settings)
        assertEquals(SubscribeConfirms.All, state.settings.confirms)
        assertEquals(SubscriptionBindings(), state.bindings)
        assertEquals(emptyList(), state.newWorks)
    }

    @Test
    fun `an unknown wait setting takes the factory one and keeps the subscriptions`() = runTest {
        // 1.1.0-alpha03 存的: 时长的键与现在的不同, 值可以是 null. 设置与订阅在同一个文件里, 读不懂它就丢了全部订阅
        path.writeText("""{"subjects":{"3":{"subscribedAtMillis":7}},"settings":{"introduced":true,"lateWait":{"bt":null,"drive":72}}}""")
        val state = fileStore().state().device
        assertEquals(setOf(3), state.subjects.keys)
        assertEquals(LateWaits(), state.settings.lateWait)
        assertFalse(state.settings.advanced)
    }

    @Test
    fun `both classes do not download by default and nothing else is taken`() {
        val state = SubscriptionStoreState()
        for (finished in listOf(false, true)) {
            assertEquals(DownloadMode.OFF, state.settings.defaults.of(finished))
        }
        assertFalse(state.settings.onboarded)
        assertEquals(emptyList(), state.newWorks)
        assertTrue(state.bindings.isEmpty)
        assertNull(SubscriptionProfileState().seen.sinceMillis)
    }

    // ---- 按用户档记的

    @Test
    fun `what a profile keeps reads back from its own file`() = runTest {
        val state = SubscriptionProfileState(
            seen = SeenCollections(mapOf(5 to SeenCollection(UnifiedCollectionType.DOING, 150)), sinceMillis = 100),
            asks = mapOf(
                6 to CollectionAsk(UnifiedCollectionType.DOING, SubscriptionBindingAction.SUBSCRIBE, 160, "s6"),
                7 to CollectionAsk(UnifiedCollectionType.DROPPED, SubscriptionBindingAction.UNSUBSCRIBE, 170, "s7", subscribedAtMillis = 5),
            ),
            newEpisodes = mapOf(8 to StandingNewEpisodes(subscribedAtMillis = 5, mark = NewEpisodeMark(listOf(12), 60))),
        )
        assertTrue(fileStore(2).write(SubscriptionOrigin.User) { current, _ -> current.copy(profile = state) }.written)
        assertTrue(profilePath(2).exists())
        assertEquals(state.copy(asks = state.asks - 7), fileStore(2).state().profile, "要问取消的那部已经不订阅了: 写的时候去掉")
        // 没有文件: 没看过、没有要问的
        assertEquals(SubscriptionProfileState(), fileStore(3).state().profile)
    }

    @Test
    fun `every profile sees the same subscriptions`() {
        val device = SubscriptionStoreState(subjects = mapOf(1 to Subscription(subscribedAtMillis = 10), 3 to Subscription(subscribedAtMillis = 3)))
        // 收藏通知: 取消那一侧 1 还订着 (记下时就是这一次订阅)、3 记下时是上一次订阅的、9 已经不订了; 订阅那一侧 4 没订着
        fun ask(action: SubscriptionBindingAction, subscribedAt: Long? = null) = CollectionAsk(UnifiedCollectionType.DROPPED, action, 1, subscribedAtMillis = subscribedAt)
        val mine = SubscriptionProfileState(
            asks = mapOf(
                1 to ask(SubscriptionBindingAction.UNSUBSCRIBE, 10),
                3 to ask(SubscriptionBindingAction.UNSUBSCRIBE, 2),
                9 to ask(SubscriptionBindingAction.UNSUBSCRIBE, 1),
                4 to ask(SubscriptionBindingAction.SUBSCRIBE),
            ),
        )
        val subscribing = SubscriptionsState(device, SubscriptionProfileState(asks = mapOf(3 to ask(SubscriptionBindingAction.SUBSCRIBE)))).normalized()
        assertEquals(emptyMap(), subscribing.profile.asks, "订阅那一侧订上了的不再问")
        val state = SubscriptionsState(device, mine)
        assertEquals(mapOf(1 to 10L, 3 to 3L), state.subjects.mapValues { it.value.subscribedAtMillis })
        assertEquals(state.subjects, SubscriptionsState(device, SubscriptionProfileState()).subjects, "别的用户档看到的一样")
        val settled = state.normalized()
        assertEquals(setOf(1, 4), settled.profile.asks.keys)
        assertEquals(setOf(1, 3), settled.device.selections.keys, "订着的每一部都有一份版本")
        assertSame(settled, settled.normalized(), "都还成立时不改")
        // 什么都没记的每集记录写的时候去掉
        val empty = settled.withSubject(1) { it.copy(episodes = mapOf(5 to episodeRecord())) }.normalized()
        assertEquals(emptyMap(), empty.device.subjects.getValue(1).episodes)
    }

    @Test
    fun `unsubscribing ends a show on the whole tv and keeps its version`() {
        val state = SubscriptionsState(SubscriptionStoreState(subjects = mapOf(5 to Subscription(subscribedAtMillis = 10))), SubscriptionProfileState())
        val ended = state.without(5, now = 30)
        assertEquals(emptyMap(), ended.subjects)
        assertEquals(Ended(30, null), ended.device.ended[5])
        assertEquals(emptyMap(), ended.normalized().device.selections)
    }

    @Test
    fun `a profile file that still keeps pending shows reads without them`() = runTest {
        // 按用户档记待确认时写下的那一项: 丢掉, 别的照读
        val kept = SubscriptionProfileState(newEpisodes = mapOf(8 to StandingNewEpisodes(subscribedAtMillis = 5, mark = NewEpisodeMark(listOf(12), 60))))
        val old = Json.encodeToString(SubscriptionProfileState.serializer(), kept)
            .replaceFirst("{", """{"pending":{"4":{"subscribedAtMillis":3}},""")
        profilePath(2).writeText(old)
        val state = fileStore(2).state()
        assertEquals(emptyMap(), state.subjects)
        assertEquals(kept.newEpisodes, state.profile.newEpisodes)
    }

    @Test
    fun `a standing new episode notice counts only for the subscription it was kept for`() {
        val mark = NewEpisodeMark(listOf(12), 60)
        val profile = SubscriptionProfileState(newEpisodes = mapOf(1 to StandingNewEpisodes(5, mark), 2 to StandingNewEpisodes(5, mark)))
        // 1 还是那一次订阅; 2 取消后又订了 (订上的时刻变了); 3 不订了
        val device = SubscriptionStoreState(subjects = mapOf(1 to Subscription(subscribedAtMillis = 5), 2 to Subscription(subscribedAtMillis = 9)))
        assertEquals(mapOf(1 to mark), profile.newEpisodesOf(SubscriptionsState(device, profile).subjects))
    }

    // ---- 换电视

    @Test
    fun `moving to another tv merges the subscriptions and takes the settings of the old one`() {
        val incoming = SubscriptionStoreState(
            subjects = mapOf(
                1 to Subscription(subscribedAtMillis = 10, download = DownloadSwitch(on = true, onAtMillis = 20)),
                2 to Subscription(subscribedAtMillis = 11),
            ),
            selections = mapOf(1 to SubjectSelection(SubscribedVersion(auto = PickedVersion(torrent, "旧电视"), createdAtMillis = 10))),
            settings = SubscriptionSettings(defaults = SubscribeDefaults().with(false, DownloadMode.AUTO), onboarded = true),
            bindings = SubscriptionBindings(subscribeOn = mapOf(UnifiedCollectionType.DOING to 100L)),
            newWorks = listOf(NewWorksWatch(1, "旧电视的", 30), NewWorksWatch(7, "两边都有", 40)),
            ended = mapOf(8 to Ended(5, PickedVersion(torrent, "旧电视"))),
        )
        val existing = SubscriptionStoreState(
            subjects = mapOf(2 to Subscription(subscribedAtMillis = 99), 3 to Subscription(subscribedAtMillis = 12)),
            selections = mapOf(3 to SubjectSelection(SubscribedVersion(createdAtMillis = 12))),
            settings = SubscriptionSettings(maxActiveDownloads = 5),
            bindings = SubscriptionBindings(unsubscribeOn = mapOf(UnifiedCollectionType.DROPPED to 50L)),
            newWorks = listOf(NewWorksWatch(7, "这台的", 5), NewWorksWatch(9, "这台的", 35)),
            ended = mapOf(8 to Ended(6, PickedVersion(torrent, "这台")), 9 to Ended(7, PickedVersion(torrent, "这台"))),
        )
        val merged = migratedSubscriptions(incoming, existing)
        assertEquals(setOf(1, 2, 3), merged.subjects.keys)
        assertEquals(incoming.subjects.getValue(1), merged.subjects.getValue(1))
        assertEquals(11, merged.subjects.getValue(2).subscribedAtMillis)
        assertEquals(setOf(1, 3), merged.selections.keys)
        assertEquals(incoming.settings, merged.settings)
        assertEquals(incoming.bindings, merged.bindings)
        assertEquals(listOf(1 to "旧电视的", 9 to "这台的", 7 to "两边都有"), merged.newWorks.map { it.seriesId to it.name })
        assertEquals(mapOf(8 to "旧电视", 9 to "这台"), merged.ended.mapValues { it.value.version!!.label })
        assertEquals(incoming, migratedSubscriptions(incoming, null))
    }

    @Test
    fun `A53 E15 moving to another tv wants again only the episodes this subscription downloaded that were still there`() {
        val episodes = mapOf(
            // 订阅自己下好、导出时还在
            1 to episodeRecord(state = EpisodeState.DELIVERED),
            2 to episodeRecord(state = EpisodeState.REPLACE, media = TestPick("n", "dmhy", 1, byUser = true)),
            // 交付以后你删了; 播放时缓存交付的 (不是订阅自己下的)
            3 to episodeRecord(state = EpisodeState.DELIVERED),
            4 to episodeRecord(state = EpisodeState.DELIVERED),
            6 to episodeRecord(state = EpisodeState.SKIP),
            7 to episodeRecord(state = EpisodeState.WANT, dead = setOf("d")),
        )
        val incoming = SubscriptionStoreState(subjects = mapOf(5 to Subscription(subscribedAtMillis = 10, episodes = episodes)), exportedOwnFinished = mapOf(5 to setOf(1)))
        val moved = migratedSubscriptions(incoming, null)
        val records = moved.subjects.getValue(5).episodes
        assertEquals(EpisodeState.WANT, records.getValue(1).state)
        // 要 (换) 的记「要」(新电视上没有旧电视那一份), 照你挑的那条下
        assertEquals(EpisodeState.WANT, records.getValue(2).state)
        assertEquals("n", records.getValue(2).media?.mediaId, "其余每集记录照搬")
        // 成对: 交付以后删过的、播放缓存交付的, 迁移后都照旧是交付 (不建下载)
        assertEquals(EpisodeState.DELIVERED, records.getValue(3).state)
        assertEquals(EpisodeState.DELIVERED, records.getValue(4).state)
        assertEquals(EpisodeState.SKIP, records.getValue(6).state)
        assertEquals(episodes.getValue(7), records.getValue(7))
        assertNull(moved.exportedOwnFinished, "清单只在搬的那一次用")
        // 旧电视没带清单: 一集都不重下
        val withoutList = migratedSubscriptions(incoming.copy(exportedOwnFinished = null), null).subjects.getValue(5).episodes
        assertEquals(EpisodeState.DELIVERED, withoutList.getValue(1).state)
    }

    @Test
    fun `E15 the exported subscription file carries the episodes this subscription downloaded that are still there`() {
        val owner = DownloadOwner.Subscription(5, 10)
        fun copy(episodeId: Int, owner: DownloadOwner, finished: Boolean = true, presence: Presence = Presence.PRESENT) = SupervisedDownload(
            cacheId = "c$episodeId", owner = owner, subjectId = 5, episodeId = episodeId, mediaId = "m$episodeId", slotKey = "c$episodeId",
            presence = presence, progress = 1f, totalBytes = 1, finished = finished, awaitingTorrentInfo = false, pausedForSpace = false,
            problem = null, createdAtMillis = 0,
        )
        val downloads = listOf(
            copy(1, owner),
            copy(2, owner, finished = false),
            copy(3, owner, presence = Presence.GONE),
            copy(4, DownloadOwner.Other),
            copy(8, DownloadOwner.Subscription(5, 9)),
        )
        assertEquals(mapOf(5 to setOf(1)), ownFinishedOf(mapOf(5 to 10L), downloads))
        val content = SubscriptionStoreState(subjects = mapOf(5 to Subscription(subscribedAtMillis = 10)))
        val json = Json { ignoreUnknownKeys = true }
        val bytes = json.encodeToString(SubscriptionStoreState.serializer(), content).encodeToByteArray()
        val exported = json.decodeFromString(SubscriptionStoreState.serializer(), assertNotNull(exportedSubscriptionFile(bytes, mapOf(5 to setOf(1)))).decodeToString())
        assertEquals(mapOf(5 to setOf(1)), exported.exportedOwnFinished)
        // 下载列表读不出: 交出原样
        assertNull(exportedSubscriptionFile(bytes, null))
    }

    @Test
    fun `the moved subscription file is merged into the one of this tv and an unreadable one is not moved`() = runTest {
        val incoming = SubscriptionStoreState(subjects = mapOf(1 to Subscription(subscribedAtMillis = 10)))
        val store = fileStore()
        store.write(SubscriptionOrigin.User) { state, _ -> state.copy(device = state.device.copy(subjects = mapOf(2 to Subscription(subscribedAtMillis = 20)))) }
        val rule = subscriptionDeviceMigrationRules(existing = { store.state().device }).merged.getValue(SubscriptionRecordStore.DEVICE_FILE_NAME)
        val moved = rule.merge(subscriptionJson(incoming), emptyMap())!!
        path.writeText(moved.decodeToString())
        assertEquals(setOf(1, 2), fileStore().state().device.subjects.keys)
        assertNull(rule.merge("not json".encodeToByteArray(), emptyMap()))
    }

    // 验收 A285: 用户在新电视上的编号不一样
    @Test
    fun `A285 who subscribed follows the user to the number they have on the new tv`() {
        val incoming = SubscriptionStoreState(
            subjects = mapOf(1 to Subscription(5, subscribedBy = 1), 2 to Subscription(6, subscribedBy = 2), 3 to Subscription(7), 4 to Subscription(8, subscribedBy = 9)),
            ended = mapOf(5 to Ended(9, subscribedBy = 2)),
        )
        val existing = SubscriptionStoreState(subjects = mapOf(6 to Subscription(5, subscribedBy = 1)))
        val moved = migratedSubscriptions(incoming, existing, profileIds = mapOf(1 to 3, 2 to 4))
        assertEquals(mapOf(1 to 3, 2 to 4, 3 to null, 4 to null, 6 to 1), moved.subjects.mapValues { it.value.subscribedBy })
        assertEquals(4, moved.ended.getValue(5).subscribedBy)
    }

    @Test
    fun `subscription files move with the device or the profile as registered`() {
        val rules = subscriptionDeviceMigrationRules(existing = { SubscriptionStoreState() })
        fun owner(name: String) = DeviceMigrationDataFiles.ownerOf(name, setOf(name), rules)
        // 订阅记录整机一份 (并进这台的); 按用户档记的跟着用户, 只有 1 号用户时也认得出
        assertEquals(DataFileOwner.Device, owner(SubscriptionRecordStore.DEVICE_FILE_NAME))
        assertEquals(DataFileOwner.Profile(1, SubscriptionProfileState.FILE_NAME), owner(SubscriptionProfileState.FILE_NAME))
        assertEquals(DataFileOwner.Profile(2, SubscriptionProfileState.FILE_NAME), owner("subscription_profile_user2.json"))
    }

    private fun subscriptionJson(state: SubscriptionStoreState): ByteArray =
        Json.encodeToString(SubscriptionStoreState.serializer(), state).encodeToByteArray()

    // ---- 收藏联动的规则

    /** 没给上次看到的: 从 0 开始看, 之后改的都算改动 */
    private fun SubscriptionBindings.actionFor(status: CollectionStatus, seen: SeenCollections = SeenCollections(sinceMillis = 0)) = actionFor(seen, status)

    @Test
    fun `a status checked in one binding list leaves the other`() {
        val bindings = SubscriptionBindings()
            .withChecked(UnifiedCollectionType.DOING, subscribe = false, checked = true, now = 10)
            .withChecked(UnifiedCollectionType.DOING, subscribe = true, checked = true, now = 20)

        assertEquals(mapOf(UnifiedCollectionType.DOING to 20L), bindings.subscribeOn)
        assertEquals(emptyMap(), bindings.unsubscribeOn)
        assertTrue(bindings.withChecked(UnifiedCollectionType.DOING, subscribe = true, checked = false, now = 30).isEmpty)
    }

    @Test
    fun `a binding acts only on a status set after it was checked`() {
        val bindings = SubscriptionBindings(
            subscribeOn = mapOf(UnifiedCollectionType.DOING to 100L),
            unsubscribeOn = mapOf(UnifiedCollectionType.DROPPED to 100L),
        )

        assertNull(bindings.actionFor(CollectionStatus(1, UnifiedCollectionType.DOING, 50)))
        assertEquals(SubscriptionBindingAction.SUBSCRIBE, bindings.actionFor(CollectionStatus(1, UnifiedCollectionType.DOING, 150)))
        assertEquals(SubscriptionBindingAction.UNSUBSCRIBE, bindings.actionFor(CollectionStatus(1, UnifiedCollectionType.DROPPED, 150)))
        assertNull(bindings.actionFor(CollectionStatus(1, UnifiedCollectionType.WISH, 150)))
    }

    @Test
    fun `a binding acts again only when the status changes`() {
        val bindings = SubscriptionBindings(subscribeOn = mapOf(UnifiedCollectionType.DOING to 100L))
        var seen = SeenCollections().withSeen(listOf(CollectionStatus(1, UnifiedCollectionType.DOING, 150)), 100)

        // 同一个状态再更新 (改评分、写短评): 不动, 手动取消了的不会被订回来
        assertNull(bindings.actionFor(CollectionStatus(1, UnifiedCollectionType.DOING, 200), seen))
        // 改成别的状态再改回来: 再订
        seen = seen.withSeen(listOf(CollectionStatus(1, UnifiedCollectionType.WISH, 250)), 100)
        assertEquals(SubscriptionBindingAction.SUBSCRIBE, bindings.actionFor(CollectionStatus(1, UnifiedCollectionType.DOING, 300), seen))
        assertSame(seen, seen.withSeen(listOf(CollectionStatus(1, UnifiedCollectionType.WISH, 250)), 100))
        // 同一个状态的更新时间照库里的记
        assertEquals(SeenCollection(UnifiedCollectionType.WISH, 300), seen.withSeen(listOf(CollectionStatus(1, UnifiedCollectionType.WISH, 300)), 100).at[1])
    }

    @Test
    fun `a collection row sent again with an older time is not a change`() {
        val bindings = SubscriptionBindings(unsubscribeOn = mapOf(UnifiedCollectionType.DROPPED to 100L))
        val seen = SeenCollections()
            .withSeen(listOf(CollectionStatus(1, UnifiedCollectionType.WISH, 150)), 100)
            .withSeen(listOf(CollectionStatus(1, UnifiedCollectionType.DROPPED, 300)), 100)
        // 库里的那一行 (想看, 150) 因为别的写入又发了一遍: 不算改了收藏, 记着的不动
        assertFalse(seen.changes(CollectionStatus(1, UnifiedCollectionType.WISH, 150)))
        assertNull(bindings.actionFor(CollectionStatus(1, UnifiedCollectionType.WISH, 150), seen))
        assertSame(seen, seen.withSeen(listOf(CollectionStatus(1, UnifiedCollectionType.WISH, 150)), 100))
        // 没收藏的 (更新时间 0) 也不算
        assertFalse(seen.changes(CollectionStatus(1, UnifiedCollectionType.NOT_COLLECTED, 0)))
        // 之后真的又改了: 算
        assertTrue(seen.changes(CollectionStatus(1, UnifiedCollectionType.DOING, 400)))
    }

    @Test
    fun `a change noted on this tv is not taken as one from elsewhere when the old row is sent again first`() {
        val bindings = SubscriptionBindings(unsubscribeOn = mapOf(UnifiedCollectionType.DROPPED to 100L))
        val noted = SeenCollections()
            .withSeen(listOf(CollectionStatus(1, UnifiedCollectionType.DOING, 150)), 100)
            .withNoted(1, UnifiedCollectionType.DROPPED, 500)
        // 库还没写进去, 旧的在看先被别的写入带着发了一遍: 不算
        assertFalse(noted.changes(CollectionStatus(1, UnifiedCollectionType.DOING, 150)))
        // 写进去了, Bangumi 记的时刻比本机的钟早: 状态一样, 不动作, 改记库里的时刻
        assertNull(bindings.actionFor(CollectionStatus(1, UnifiedCollectionType.DROPPED, 480), noted))
        val synced = noted.withSeen(listOf(CollectionStatus(1, UnifiedCollectionType.DOING, 150), CollectionStatus(1, UnifiedCollectionType.DROPPED, 480)), 100)
        assertEquals(SeenCollection(UnifiedCollectionType.DROPPED, 480), synced.at[1])
        // 之后别处改的照库里的钟比
        assertTrue(synced.changes(CollectionStatus(1, UnifiedCollectionType.DOING, 490)))
        // 在这台电视上正在改的只看状态
        assertEquals(
            SubscriptionBindingAction.UNSUBSCRIBE,
            bindings.actionFor(synced.withNoted(1, UnifiedCollectionType.DOING, 600), CollectionStatus(1, UnifiedCollectionType.DROPPED, 200), inApp = true),
        )
    }

    @Test
    fun `setting both binding lists at once keeps the time of a status that stays checked`() {
        val bindings = SubscriptionBindings(
            subscribeOn = mapOf(UnifiedCollectionType.DOING to 100L),
            unsubscribeOn = mapOf(UnifiedCollectionType.DROPPED to 100L),
        ).withLists(
            subscribe = setOf(UnifiedCollectionType.DOING, UnifiedCollectionType.WISH),
            unsubscribe = setOf(UnifiedCollectionType.ON_HOLD, UnifiedCollectionType.WISH, UnifiedCollectionType.DONE),
            now = 500,
        )

        assertEquals(mapOf(UnifiedCollectionType.DOING to 100L, UnifiedCollectionType.WISH to 500L), bindings.subscribeOn)
        // 两边都有的算订阅那边; 去掉的抛弃不在了
        assertEquals(mapOf(UnifiedCollectionType.ON_HOLD to 500L, UnifiedCollectionType.DONE to 500L), bindings.unsubscribeOn)
    }

    @Test
    fun `marking a show as watched can unsubscribe it like any other status`() {
        val bindings = SubscriptionBindings().withChecked(UnifiedCollectionType.DONE, subscribe = false, checked = true, now = 10)
        assertEquals(SubscriptionBindingAction.UNSUBSCRIBE, bindings.actionFor(CollectionStatus(1, UnifiedCollectionType.DONE, 150)))
    }

    // ---- 操作前确认

    @Test
    fun `each kind of confirmation is on by default and turns off on its own`() {
        val all = SubscribeConfirms()
        assertEquals(SubscribeConfirms.All, all)
        assertEquals(SubscribeConfirmKind.entries, all.enabled)
        // 关掉删除下载的确认: 取消订阅照旧先确认
        val noDelete = all.with(SubscribeConfirmKind.DELETE, false)
        assertEquals(SubscribeConfirms(delete = false), noDelete)
        assertEquals(listOf(SubscribeConfirmKind.UNSUBSCRIBE), noDelete.enabled)
        assertEquals(listOf(true, false), SubscribeConfirmKind.entries.map { noDelete[it] })
        // 一类一类都关掉、再打开一类
        val none = SubscribeConfirmKind.entries.fold(all) { confirms, kind -> confirms.with(kind, false) }
        assertEquals(SubscribeConfirms.None, none)
        assertEquals(emptyList(), none.enabled)
        assertEquals(listOf(SubscribeConfirmKind.UNSUBSCRIBE), none.with(SubscribeConfirmKind.UNSUBSCRIBE, true).enabled)
    }
}
