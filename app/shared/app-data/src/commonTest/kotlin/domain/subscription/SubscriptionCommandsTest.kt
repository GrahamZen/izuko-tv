/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.TvPlayNextAction
import me.him188.ani.app.data.network.SeriesEdges
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.domain.media.TestMediaList
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.continuation.encodedKey
import me.him188.ani.app.domain.media.download.EpisodeFileChain
import me.him188.ani.app.domain.media.download.EpisodeFileChainOutcome
import me.him188.ani.app.domain.media.download.EpisodeFileChainResult
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequest
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.SubscriptionOrigin.Import
import me.him188.ani.app.domain.subscription.SubscriptionOrigin.User
import me.him188.ani.app.domain.subscription.rules.EpisodeEdit
import me.him188.ani.app.domain.subscription.rules.withDevice
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.SelectionItem
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.schedule.SelectionProgress
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 订阅的命令与读法 ([SubscriptionCommands]、[SubscriptionReads]、[SubscriptionOnboarding]、[SubscriptionNewWorks], 产品设计 §7.3 操作表):
 * 订上 (O1)、取消 (O2)、开关下载 (O3 / O4)、要 / 取消 / 换资源 / 删除一集 (O5、O6、O10、O12)、换版本 (O7)、看过 (O11)、默认设置 (O13),
 * 以及引擎写回的 (E3、E4、E14) 与沿用的新作通知、引导、导入、设置. 订阅整机一份; 换用户档 = 重启进程 ([tv] 重新读文件).
 * 系列关系图是手搭的; 一个系列: TV 1 (播完) → 剧场版 10 (上映了) → TV 2 (在播) → 剧场版 11 (没上映) → TV 3 (没开播).
 */
class SubscriptionCommandsTest {
    private var now = START

    /** 订阅记录的文件 (整机一份, 各用户档各一份) */
    private val files = TestRecordFiles()

    /** 本机的下载 (真的下载监督; 一个测试里换档也是同一台电视的) */
    private var disk: TestDownloads? = null
    private fun TestScope.disk(): TestDownloads = disk ?: TestDownloads(this).also { disk = it }

    /** 当前用户档此刻各部已播出的正片 (集 → 看过没有; 照集的先后) */
    private var aired: Map<Int, List<Pair<Int, Boolean>>> = emptyMap()

    /** 各部各集的播出时刻 (O3 去掉勾时分开下载以后、以前播出的) */
    private var airedAt: Map<Int, Map<Int, Long>> = emptyMap()

    /** 分集表读不出来的作品 */
    private var unreadable: Set<Int> = emptySet()

    private fun node(id: Int, airDate: PackedDate, tags: List<String> = listOf("TV"), episodes: Int? = 12) =
        SeriesNode(id, "s$id", "", "", tags, false, airDate, episodes)

    private fun movie(id: Int, airDate: PackedDate) = node(id, airDate, tags = listOf("剧场版"), episodes = 1)

    /** 一条链: [nodes] 依次是前一部的续集 */
    private fun chain(vararg nodes: SeriesNode): SeriesLookup {
        val links = nodes.toList().zipWithNext()
        val byId = nodes.associateBy { it.id }
        return object : SeriesLookup {
            override fun edgesOf(subjectId: Int): SeriesEdges? =
                if (subjectId !in byId) null
                else SeriesEdges(prequels = links.filter { it.second.id == subjectId }.map { it.first }, sequels = links.filter { it.first.id == subjectId }.map { it.second })

            override fun nodeOf(subjectId: Int): SeriesNode? = byId[subjectId]
        }
    }

    /** TV 1 (播完) → 剧场版 10 (上映了) → TV 2 (在播) → 剧场版 11 (没上映) → TV 3 (没开播) */
    private val series = chain(node(1, FINISHED), movie(10, FINISHED), node(2, AIRING), movie(11, FUTURE), node(3, FUTURE))

    /** 用户档 [profile] 在用这台电视 (一个进程): 记录、命令、读法都照这一份文件读 */
    private inner class Tv(
        scope: TestScope,
        profile: Int,
        lookup: SeriesLookup?,
        airing: Map<Int, AiringState>,
        collected: Flow<List<CollectedSubject>>,
    ) {
        val store = files.store(profile) { now }

        /** 本地读得出的完结还是连载 (读已播出的集时可能补回分集: 见 [onRead]) */
        val airingNow = airing.toMutableMap()

        /** 读已播出的集要等这么久 (联网补取) */
        var readDelay: Duration = Duration.ZERO

        /** 读到第 subjectId 部已播出的集的那一刻 (补回了分集) */
        var onRead: (Int) -> Unit = {}
        val facts = SubscriptionAiring(
            local = { ids -> ids.mapNotNull { id -> airingNow[id]?.let { id to it } }.toMap() },
            series = { lookup },
            clock = { now },
            timeZone = { ZONE },
        )
        val disk = scope.disk()

        /** 这个进程此刻的用户档 */
        var processProfile = profile

        /** O10b 交给下载那边办的几串换文件与认集, 与这一次回的结果 (默认办成、被认上的是认给的那几集) */
        val chains = mutableListOf<EpisodeFileChain>()
        var chainResult: (EpisodeFileChain) -> EpisodeFileChainResult = { chain ->
            EpisodeFileChainResult(EpisodeFileChainOutcome.DONE, assigned = chain.handovers.map { MediaCacheKey(chain.key.mediaId, chain.key.subjectId, it.episodeId.toString()) })
        }

        /** 版本列表里因不是这部、别的季被排除的那几路 (版本的键) */
        var notPinnable: Set<String> = emptySet()
        val commands = SubscriptionCommands(
            store, facts,
            airedFacts = { subjectId ->
                delay(readDelay)
                onRead(subjectId)
                if (subjectId in unreadable) null
                else AiredFacts(
                    aired[subjectId].orEmpty(),
                    disk.copies().filter { it.subjectId == subjectId && it.finished }.mapNotNullTo(HashSet()) { it.episodeId },
                    airedAt[subjectId].orEmpty(),
                )
            },
            supervisor = disk.supervisor,
            profileId = { processProfile },
            changeEpisodeFiles = { chain -> chains += chain; chainResult(chain) },
            pinnable = { _, key -> notPinnable.takeIf { key in it }?.let { false } },
        )
        /** 协调器的选版本进度 (导入的首轮结论看它) */
        val selection = MutableStateFlow(SelectionProgress())
        val reads = SubscriptionReads(store, clock = { now }, selection = selection)
        val newWorks = SubscriptionNewWorks(store, series = { lookup })
        val onboarding = SubscriptionOnboarding(commands, reads, collectedSubjects = { collected })
        val records = SubscriptionCoordinatorRecords(store)

        suspend fun entry(subjectId: Int) = reads.subscriptions().getValue(subjectId)
        suspend fun state(subjectId: Int, episodeId: Int) = entry(subjectId).subscription.episode(episodeId).state

        /** 协调器选版本定下了 [subjectIds] (自动选的 [key]) */
        suspend fun decide(vararg subjectIds: Int, key: String = "a") {
            for (id in subjectIds) records.versionPicked(id, pick(key))
        }

        /**
         * 系列 1 的新作通知 (没开的先开, 开的那一刻主线上已有的都算见过: [subjectIds] 照调试入口忘掉, 当它们是之后才出的) 里发现 [subjectIds]
         */
        suspend fun findNewWorks(vararg subjectIds: Int): List<Int> {
            if (reads.newWorksFlow.first().none { it.seriesId == 1 }) {
                newWorks.turnOn(1, "s1", User)
                newWorks.debugForget(1, subjectIds.toSet())
            }
            return newWorks.recordFound(1) { watch ->
                val known = watch.known.orEmpty()
                NewWorksCheck(subjectIds.filter { it !in known }.map { node(it, FUTURE) }, known + subjectIds.toSet())
            }.map { it.subjectId }
        }
    }

    private fun TestScope.tv(
        profile: Int = A,
        lookup: SeriesLookup? = series,
        airing: Map<Int, AiringState> = emptyMap(),
        collected: Flow<List<CollectedSubject>> = flowOf(emptyList()),
    ) = Tv(this, profile, lookup, airing, collected)

    /** 记下 [tv] 之后每一次写发的变更 */
    private fun TestScope.changesOf(tv: Tv): List<SubscriptionRecordChange> {
        val changes = mutableListOf<SubscriptionRecordChange>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { tv.store.changes.collect { changes += it } }
        return changes
    }

    private fun lineage(key: String) = TorrentLineage("bt", null, key, "1080P", listOf("CHS"))
    private fun pick(key: String, label: String = "group $key") = PickedVersion(lineage(key), label)
    private val owner2 = DownloadOwner.Subscription(2, START)

    // ---- O1 订阅

    @Test
    fun `A1 O1 by the factory defaults a show is subscribed with an automatic version and no download`() = runTest {
        val tv = tv()
        aired = mapOf(2 to listOf(21 to false))
        assertTrue(tv.commands.subscribe(2, User).subscribed)
        val entry = tv.entry(2)
        assertEquals(START, entry.subscribedAtMillis)
        assertEquals(false, entry.subscription.finished)
        assertEquals(DownloadSwitch(), entry.download)
        assertEquals(VersionMode.AUTO, entry.version.mode)
        assertEquals(SelectionRequest(User, START), entry.selection.request)
        assertTrue(entry.episodes.isEmpty())
        assertNull(entry.news, "R7 等版本定下 (E3) 才记")
        assertFalse(tv.commands.subscribe(2, User).subscribed, "已经订阅着的不动")
    }

    // 验收 A138 (第十轮审查 #4): 订阅先排队落盘, 每一部取到分集以后再判完结还是连载
    @Test
    fun `A138 O1 a finished work whose episodes are read during the import is subscribed as finished`() = runTest {
        val tv = tv()
        // 连载中的自动下载, 完结的不下
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = mapOf(2 to (1..12).map { 20 + it to false })
        // 起初本地没有分集 (估算成连载); 读已播出的集时补回了分集, 已经播完
        tv.onRead = { id -> if (id == 2) tv.airingNow[2] = AiringState.FINISHED }
        val result = tv.commands.subscribeAll(listOf(2), Import).getValue(2)
        assertTrue(result.subscribed)
        assertTrue(result.finished)
        assertFalse(result.downloading)
        val entry = tv.entry(2)
        assertEquals(true, entry.subscription.finished)
        assertFalse(entry.autoDownload)
        assertTrue(entry.episodes.isEmpty())
    }

    @Test
    fun `A138 O1 a batch is saved work by work and not only once every work is read`() = runTest {
        val tv = tv()
        tv.commands.startImports(backgroundScope)
        tv.readDelay = 10.seconds
        val ids = (2..11).toList()
        val batch = backgroundScope.async { tv.commands.subscribeAll(ids, Import) }
        runCurrent()
        // 排上了: 整批记下 (还没订上)
        assertEquals(ids, tv.store.state().device.imports.map { it.subjectId })
        advanceTimeBy(10_001)
        runCurrent()
        assertEquals(setOf(2), tv.store.state().subjects.keys.intersect(ids.toSet()))
        advanceTimeBy(40.seconds)
        runCurrent()
        assertEquals(5, tv.store.state().subjects.keys.intersect(ids.toSet()).size)
        advanceTimeBy(60.seconds)
        runCurrent()
        assertTrue(batch.await().values.all { it.subscribed })
        assertTrue(tv.store.state().device.imports.isEmpty())
    }

    @Test
    fun `A138 O1 an import cut short goes on after a restart with the time and defaults it was queued with`() = runTest {
        val tv = tv()
        val process = CoroutineScope(backgroundScope.coroutineContext + Job())
        tv.commands.startImports(process)
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = (2..4).associateWith { listOf(it * 10 + 1 to false) }
        tv.readDelay = 10.seconds
        val queuedAt = now
        backgroundScope.launch { tv.commands.subscribeAll(listOf(2, 3, 4), Import) }
        advanceTimeBy(15.seconds)
        runCurrent()
        assertEquals(setOf(2), tv.store.state().subjects.keys)
        // 进程被杀; 之后设置改了、时间过了
        process.cancel()
        now += 60_000
        tv.commands.updateDefaults { it.with(false, DownloadMode.OFF) }
        // 起来了: 接着办剩下的, 照排队时的时刻与设置, 办过的不重办
        tv.commands.startImports(backgroundScope)
        advanceTimeBy(30.seconds)
        runCurrent()
        assertEquals(setOf(2, 3, 4), tv.store.state().subjects.keys)
        for (id in listOf(3, 4)) {
            assertEquals(queuedAt, tv.entry(id).subscribedAtMillis)
            assertTrue(tv.entry(id).autoDownload)
            assertEquals(setOf(id * 10 + 1), tv.entry(id).episodes.keys)
        }
        assertTrue(tv.store.state().device.imports.isEmpty())
    }

    // 第十一轮审查 #10: 排队时是档 1, 后来接着办时是档 2: 已播出那一批不照档 2 的进度定, 留给档 1 补 (R5a)
    @Test
    fun `A138 O1 an import resumed under another profile leaves the aired episodes to the profile that queued it`() = runTest {
        val tv = tv()
        val process = CoroutineScope(backgroundScope.coroutineContext + Job())
        tv.commands.startImports(process)
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = (2..3).associateWith { listOf(it * 10 + 1 to false) }
        tv.readDelay = 10.seconds
        backgroundScope.launch { tv.commands.subscribeAll(listOf(2, 3), Import) }
        advanceTimeBy(15.seconds)
        runCurrent()
        assertEquals(setOf(2), tv.store.state().subjects.keys)
        assertEquals(setOf(21), tv.entry(2).episodes.keys)
        // 进程被杀; 起来时是档 2 (档 2 读到的进度不算)
        process.cancel()
        tv.processProfile = 2
        tv.commands.startImports(backgroundScope)
        advanceTimeBy(30.seconds)
        runCurrent()
        assertEquals(setOf(2, 3), tv.store.state().subjects.keys)
        assertTrue(tv.entry(3).autoDownload)
        assertTrue(tv.entry(3).episodes.isEmpty())
        assertTrue(tv.entry(3).download.airedUnread)
        assertEquals(1, tv.entry(3).download.airedBy?.profileId)
    }

    // 第十一轮审查 #11: 整批导入还在一部一部取分集时, 在电视上单独订一部: 先于还没办的导入订上
    @Test
    fun `A138 O1 a show subscribed on the TV is not queued behind an import`() = runTest {
        val tv = tv()
        tv.commands.startImports(backgroundScope)
        tv.readDelay = 1.seconds
        backgroundScope.launch { tv.commands.subscribeAll((100 until 160).toList(), Import) }
        advanceTimeBy(1500)
        runCurrent()
        backgroundScope.launch { tv.commands.subscribe(2, User) }
        advanceTimeBy(3.seconds)
        runCurrent()
        assertTrue(2 in tv.store.state().subjects.keys, "subscribed before the rest of the import")
        // 导入照旧一部一部办完, 批内先后不变
        advanceTimeBy(70.seconds)
        runCurrent()
        assertEquals((100 until 160).toSet() + 2, tv.store.state().subjects.keys)
    }

    // 第十一轮审查 #16: 导入的这一批里还没有首轮结论的作品 —— 还在队里的、订上了协调器还没看过的、排着等轮到的; 挑定了版本、延后再选的离开
    @Test
    fun `N1 the works of an import without a first conclusion`() = runTest {
        val tv = tv()
        tv.commands.startImports(backgroundScope)
        tv.readDelay = 10.seconds
        backgroundScope.launch { tv.commands.subscribeAll(listOf(2, 3), Import) }
        runCurrent()
        assertEquals(setOf(2, 3), tv.reads.importsUnsettled(), "both queued")
        advanceTimeBy(11.seconds)
        runCurrent()
        assertEquals(setOf(2), tv.store.state().subjects.keys)
        assertEquals(setOf(2, 3), tv.reads.importsUnsettled(), "2 is subscribed but the coordinator has not looked at it yet")
        // 协调器看过 2, 排着等轮到
        tv.selection.value = SelectionProgress(queued = listOf(SelectionItem(2, "", SelectionKind.NEW)), atMillis = now, looked = setOf(2))
        assertEquals(setOf(2, 3), tv.reads.importsUnsettled())
        // 2 挑定了版本
        tv.decide(2)
        assertEquals(setOf(3), tv.reads.importsUnsettled())
        advanceTimeBy(11.seconds)
        runCurrent()
        // 3 订上了, 协调器看过: 排成延后再选 (J3.3)
        tv.selection.value = SelectionProgress(
            queued = listOf(SelectionItem(3, "", SelectionKind.NEW, retryAtMillis = now + 30 * 60_000L)),
            atMillis = now, looked = setOf(2, 3),
        )
        assertEquals(emptySet(), tv.reads.importsUnsettled())
    }

    @Test
    fun `A138 O1 an import whose caller is cancelled still finishes`() = runTest {
        val tv = tv()
        tv.commands.startImports(backgroundScope)
        tv.readDelay = 10.seconds
        val caller = launch { tv.commands.subscribeAll(listOf(2, 3, 4), Import) }
        advanceTimeBy(5.seconds)
        caller.cancel()
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(setOf(2, 3, 4), tv.store.state().subjects.keys)
    }

    @Test
    fun `A2 O1 a class set to download marks the aired episodes not watched as wanted`() = runTest {
        val tv = tv(airing = mapOf(1 to AiringState.FINISHED))
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = mapOf(2 to listOf(21 to true, 22 to true, 23 to false, 24 to false), 1 to listOf(11 to false))
        val result = tv.commands.subscribe(2, User)
        assertTrue(result.downloading)
        val entry = tv.entry(2)
        assertEquals(DownloadSwitch(on = true, onAtMillis = START), entry.download)
        assertEquals(mapOf(23 to episodeRecord(state = EpisodeState.WANT), 24 to episodeRecord(state = EpisodeState.WANT)), entry.episodes)
        // R2: 已完结的照「已完结作品」那一类 (出厂不下载)
        tv.commands.subscribe(1, User)
        assertEquals(true, tv.entry(1).subscription.finished)
        assertFalse(tv.entry(1).autoDownload)
    }

    // 验收 A244、A252: 基础订阅 (新装) 一按就订, 不下载; 存着的「自动下载」不照
    @Test
    fun `A244 the basic subscription subscribes without a download whatever the stored defaults say`() = runTest {
        val tv = tv()
        tv.commands.updateSettings { it.copy(advanced = false, defaults = it.defaults.with(false, DownloadMode.AUTO)) }
        aired = mapOf(2 to listOf(21 to false, 22 to false))
        val result = tv.commands.subscribe(2, User)
        assertTrue(result.subscribed)
        assertFalse(result.downloading)
        assertFalse(tv.entry(2).autoDownload)
        assertTrue(tv.entry(2).episodes.isEmpty())
        assertEquals(DownloadMode.AUTO, files.device().settings.defaults.airing, "存着的值不改 (B0.9)")
    }

    // 验收 A250、A251: 切到基础时打开了自动下载的照 O4 关掉; 切回高级订阅都不动
    @Test
    fun `A250 switching to the basic subscription turns off the automatic downloads in the same write`() = runTest {
        val tv = tv()
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = mapOf(2 to listOf(21 to false), 3 to listOf(31 to false))
        tv.commands.subscribe(2, User)
        tv.commands.subscribe(3, User)
        assertEquals(2, tv.commands.autoDownloadingCount())
        assertTrue(tv.commands.setAdvanced(false))
        assertFalse(tv.entry(2).autoDownload)
        assertFalse(tv.entry(3).autoDownload)
        assertTrue(tv.entry(2).episodes.values.none { it.state == EpisodeState.WANT }, "还没下好的不再下")
        assertEquals(false, files.device().settings.advanced)
        assertTrue(tv.commands.setAdvanced(true))
        assertFalse(tv.entry(2).autoDownload, "切回高级订阅不动订阅")
    }

    // 验收 A302: 导入还没办完就切到基础订阅: 正在读分集的、排着的订上都不下载, 确认里的部数也算上它们
    @Test
    fun `A302 switching to the basic subscription during an import leaves no automatic download`() = runTest {
        val tv = tv(airing = mapOf(4 to AiringState.FINISHED))
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        tv.commands.startImports(backgroundScope)
        tv.readDelay = 10.seconds
        aired = (2..5).associateWith { listOf(it * 10 + 1 to false) }
        backgroundScope.launch { tv.commands.subscribeAll((2..5).toList(), Import) }
        advanceTimeBy(15.seconds)
        runCurrent()
        assertEquals(setOf(2), tv.store.state().subjects.keys, "正在读第 3 部的分集")
        assertTrue(tv.entry(2).autoDownload)
        assertEquals(3, tv.commands.autoDownloadingCount(), "订上的一部与排着的两部连载中的; 已完结的照默认设置不下载")
        assertTrue(tv.commands.setAdvanced(false))
        assertEquals(0, tv.commands.autoDownloadingCount())
        advanceTimeBy(40.seconds)
        runCurrent()
        assertEquals((2..5).toSet(), tv.store.state().subjects.keys, "照样都订上")
        for (id in 2..5) {
            assertFalse(tv.entry(id).autoDownload, "$id")
            assertTrue(tv.entry(id).episodes.isEmpty(), "$id")
        }
    }

    @Test
    fun `A51 downloading the watched episodes too marks them wanted as well`() = runTest {
        val tv = tv()
        tv.commands.updateSettings { it.copy(downloadWatched = true, defaults = it.defaults.with(false, DownloadMode.AUTO)) }
        aired = mapOf(2 to listOf(21 to true, 22 to false))
        tv.commands.subscribe(2, User)
        assertEquals(setOf(21, 22), tv.entry(2).episodes.keys)
    }

    @Test
    fun `A242 the subscribe dialog previews the aired episodes an automatic download would fetch`() = runTest {
        val tv = tv()
        aired = mapOf(2 to listOf(21 to true, 22 to false, 23 to false), 3 to listOf(31 to false))
        // 出厂不下载: 不写这一句
        assertEquals(SubscribeDownloadPreview(finished = false, auto = false), tv.commands.subscribeDownloadPreview(2))
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        // 已播出、没看过的; 本机已有的不另下, 不算
        tv.disk.copy(2, 23, finished = true)
        assertEquals(setOf(22), tv.commands.subscribeDownloadPreview(2)?.episodes)
        // 勾了「下载已看剧集」时看过的也算
        tv.commands.updateSettings { it.copy(downloadWatched = true) }
        assertEquals(setOf(21, 22), tv.commands.subscribeDownloadPreview(2)?.episodes)
        // 已完结那一类照它自己的默认 (不下载); 改成自动下载时照它下
        tv.airingNow[3] = AiringState.FINISHED
        assertEquals(SubscribeDownloadPreview(finished = true, auto = false), tv.commands.subscribeDownloadPreview(3))
        tv.commands.updateDefaults { it.with(true, DownloadMode.AUTO) }
        assertEquals(SubscribeDownloadPreview(finished = true, auto = true, episodes = setOf(31)), tv.commands.subscribeDownloadPreview(3))
        // 订阅着的不预览
        tv.commands.subscribe(2, User)
        assertNull(tv.commands.subscribeDownloadPreview(2))
    }

    @Test
    fun `A48 O1 E14 the aired episodes cannot be read - R5a until they are read`() = runTest {
        val tv = tv()
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        unreadable = setOf(2)
        tv.commands.subscribe(2, User)
        assertTrue(tv.entry(2).download.airedUnread)
        assertEquals(AiredBy(profileId = 1, includeWatched = false), tv.entry(2).download.airedBy, "记下是哪个档、那一刻勾没勾「下载已看剧集」")
        assertTrue(tv.entry(2).episodes.isEmpty())
        tv.records.airedRead(2, setOf(21))
        assertFalse(tv.entry(2).download.airedUnread)
        assertNull(tv.entry(2).download.airedBy)
        assertEquals(EpisodeState.WANT, tv.state(2, 21))
        // 不是待读取的不动
        tv.records.airedRead(2, setOf(22))
        assertNull(tv.state(2, 22))
    }

    @Test
    fun `A48 O3 E14 the ticks saved while the episodes cannot be read are recorded and only the others are settled when read`() = runTest {
        val tv = tv()
        aired = mapOf(2 to listOf(21 to false, 22 to false, 23 to false))
        tv.commands.subscribe(2, User)
        tv.commands.requestEpisodes(2, setOf(22), User)
        // 选集弹窗打开时读得到; 保存时分集表读不出来: 勾上 21、去掉 22 的勾
        unreadable = setOf(2)
        assertTrue(tv.commands.save(2, null, DownloadChoice.Auto(chosen = setOf(21), unchosen = setOf(22)), User), "保存照实返回成功")
        assertEquals(EpisodeState.WANT, tv.state(2, 21), "勾上的当场记要")
        assertNull(tv.state(2, 22), "去掉勾的当场清掉要")
        assertTrue(tv.entry(2).download.airedUnread)
        assertEquals(setOf(21, 22), tv.entry(2).download.airedTouched)
        // 分集表读到了: 只补没碰过的
        tv.records.airedRead(2, setOf(21, 22, 23))
        assertEquals(EpisodeState.WANT, tv.state(2, 23))
        assertNull(tv.state(2, 22), "你去掉勾的不补回来")
        assertEquals(emptySet(), tv.entry(2).download.airedTouched)
    }

    @Test
    fun `A8 O3 unticking with the download on while the episodes cannot be read skips the episode`() = runTest {
        val tv = tv()
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = mapOf(2 to listOf(21 to false, 22 to false))
        tv.commands.subscribe(2, User)
        tv.commands.cancelEpisodes(2, setOf(22), User)
        val downloading = tv.disk.copy(2, 21, owner2)
        unreadable = setOf(2)
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Auto(chosen = setOf(22), unchosen = setOf(21)), User))
        runCurrent()
        assertEquals(EpisodeState.SKIP, tv.state(2, 21), "分不清打开以前还是以后播出: 去掉勾的不下")
        assertEquals(EpisodeState.WANT, tv.state(2, 22), "勾上的记要 (跳过的撤掉)")
        assertFalse(downloading in tv.disk.cacheIds(), "在下的停下删掉")
    }

    // ---- E3、E4 引擎写回的版本、R7

    @Test
    fun `A1 E3 the first version found is news until seen and picking again keeps it`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        now += 1000
        tv.decide(2)
        assertEquals(VersionNews(START + 1000), tv.entry(2).news)
        assertEquals(mapOf(2 to START + 1000), tv.reads.newsFlow.first())
        // J1.2 / J1.3 还没看过时重挑: 还是没看过
        now += 1000
        tv.decide(2, key = "b")
        assertEquals(VersionNews(START + 1000), tv.entry(2).news)
        assertEquals(pick("b"), tv.entry(2).version.auto)
    }

    @Test
    fun `A6 E4 J1_5 nothing meets the preference - the version is dropped and the show is told once`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.decide(2)
        now += 1000
        tv.records.versionMissed(2, VersionMiss(now, listOf("720P")), dropAuto = true)
        val version = tv.entry(2).version
        assertNull(version.auto)
        assertNull(tv.entry(2).news, "进「暂时没有版本」, 不再在「已查到版本」里")
        assertEquals(mapOf(2 to now), tv.reads.missingFlow.first())
        // 一直没有时补查: 告诉的时刻不变
        val told = now
        now += 1000
        tv.records.versionMissed(2, VersionMiss(now))
        assertEquals(mapOf(2 to told), tv.reads.missingFlow.first())
        // 首播后两天内还在等的不告诉
        tv.commands.subscribe(3, User)
        tv.records.versionMissed(3, VersionMiss(now, waiting = true))
        assertFalse(3 in tv.reads.missingFlow.first())
    }

    @Test
    fun `A61 a version list finding one that meets the preference asks an automatic show without a version to pick again`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.decide(2)
        now += 1000
        tv.records.versionMissed(2, VersionMiss(now, listOf("720P")), dropAuto = true)
        now += 1000
        tv.commands.preferredListed(2)
        assertEquals(now, tv.entry(2).selection.request?.requestedAtMillis, "R9: the coordinator picks again from what the list found")
        // 已经有版本的不动
        tv.commands.subscribe(3, User)
        tv.decide(3)
        val decided = tv.entry(3).selection.request
        now += 1000
        tv.commands.preferredListed(3)
        assertEquals(decided, tv.entry(3).selection.request)
    }

    // ---- O3 / O4 开关下载

    @Test
    fun `A3 J1_2 switching the download picks the automatic version again whether it was seen or not`() = runTest {
        // 成对: 先「全部看过」再开下载, 和直接开下载, 一样照此刻那一套重挑 (R7 只管「已查到版本」那条通知列不列)
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.commands.subscribe(3, User)
        tv.decide(2, 3)
        now += 1000
        assertTrue(tv.commands.markSeen(setOf(2), User))
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Auto(), User))
        assertTrue(tv.commands.setDownload(3, DownloadChoice.Auto(), User))
        assertEquals(SelectionRequest(User, now), tv.entry(2).selection.request)
        assertEquals(SelectionRequest(User, now), tv.entry(3).selection.request)
    }

    @Test
    fun `A3 O3 turning the download on ticks the unwatched aired episodes and counts as seen`() = runTest {
        val tv = tv()
        aired = mapOf(2 to listOf(21 to true, 22 to false))
        tv.commands.subscribe(2, User)
        tv.decide(2)
        now += 1000
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Auto(), User))
        val entry = tv.entry(2)
        assertEquals(DownloadSwitch(on = true, onAtMillis = now), entry.download)
        assertEquals(mapOf(22 to episodeRecord(state = EpisodeState.WANT)), entry.episodes)
        assertNull(entry.news, "O11 改下载也算看过")
        // J1.2 还没看过时开关了下载: 记一次重挑 (R9)
        assertEquals(SelectionRequest(User, now), entry.selection.request)
    }

    @Test
    fun `A8 A9 O3 the ticks decide - unticked wanted ones are cleared and the local ones stay delivered`() = runTest {
        val tv = tv()
        aired = mapOf(2 to listOf(21 to false, 22 to false, 23 to false, 24 to false))
        tv.commands.subscribe(2, User)
        tv.commands.requestEpisodes(2, setOf(21), User)
        tv.commands.cancelEpisodes(2, setOf(23), User)
        tv.disk.copy(2, 24, finished = true)
        tv.records.episodesEdited(2, START, mapOf(24 to listOf(EpisodeEdit.Delivered(tv.store.refOf(2, 24), null))))
        // 只交改过的勾: 去掉第 21 集、勾上跳过的第 23 集
        tv.commands.setDownload(2, DownloadChoice.Auto(chosen = setOf(23), unchosen = setOf(21)), User)
        val episodes = tv.entry(2).episodes
        assertNull(episodes[21]?.state, "去掉勾的、原来有要的清掉")
        assertEquals(EpisodeState.WANT, episodes[22]?.state, "一打开勾着的")
        assertEquals(EpisodeState.WANT, episodes[23]?.state, "跳过的亲手勾上了")
        assertEquals(EpisodeState.DELIVERED, episodes[24]?.state, "本机已有的照旧是交付")
    }

    @Test
    fun `A204 O5a ticking an episode delivered from another version downloads the version in use again and keeps that copy`() = runTest {
        val tv = tv()
        aired = mapOf(2 to listOf(21 to false, 22 to false, 23 to false))
        tv.commands.subscribe(2, User)
        val pinned = lineage("b")
        assertTrue(tv.commands.save(2, VersionChoice.Pinned(pinned, "group b"), DownloadChoice.Auto(), User))
        // 第 21 集本机只有你自己缓存的一份 (认不出哪一路); 第 22 集有用的那一路下好的一份; 两集都交付过
        val other = tv.disk.copy(2, 21, finished = true, mediaId = "other-21")
        tv.disk.copy(2, 22, owner2, finished = true, lineageKey = pinned.encodedKey())
        tv.records.episodesEdited(
            2, START,
            mapOf(21 to listOf(EpisodeEdit.Delivered(tv.store.refOf(2, 21), null)), 22 to listOf(EpisodeEdit.Delivered(tv.store.refOf(2, 22), null))),
        )
        val untouched = tv.entry(2).episodes[23]
        now += 1000
        assertEquals(setOf(21, 22), tv.commands.requestEpisodes(2, setOf(21, 22), User))
        val episodes = tv.entry(2).episodes
        assertEquals(EpisodeState.REPLACE, episodes[21]?.state, "照当前版本再下一份, 下好了才交付")
        assertEquals(now, episodes[21]?.request?.id, "新请求")
        assertNull(episodes[21]?.request?.pick, "照用的那一路取, 不是你挑的")
        assertTrue(other in tv.disk.cacheIds(), "原来那份留着")
        // 对照: 本机已有用的那一路的一份, 照旧记「要」(E7 照它交付, 不另下)
        assertEquals(EpisodeState.WANT, episodes[22]?.state)
        assertEquals(untouched, episodes[23], "没勾的不动")
    }

    @Test
    fun `A8 O3 saving without changing a tick keeps a locked episode that is downloading`() = runTest {
        val tv = tv()
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = mapOf(2 to listOf(21 to false, 22 to false))
        tv.commands.subscribe(2, User)
        val downloading = tv.disk.copy(2, 21, owner2)
        // 选集弹窗里第 21 集在下 (锁着, 不交上来); 没改勾就保存, 或只改了别的一集
        assertTrue(tv.commands.save(2, null, DownloadChoice.Auto(), User))
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Auto(unchosen = setOf(22)), User))
        runCurrent()
        assertEquals(EpisodeState.WANT, tv.state(2, 21))
        assertTrue(downloading in tv.disk.cacheIds(), "在下的那一份不撤")
        assertNull(tv.state(2, 22))
    }

    @Test
    fun `A14 O4 saving the download off when it was already off keeps the episodes asked for by hand`() = runTest {
        val tv = tv()
        aired = mapOf(2 to listOf(21 to false, 22 to false))
        tv.commands.subscribe(2, User)
        tv.commands.requestEpisodes(2, setOf(22), User)
        val downloading = tv.disk.copy(2, 22, owner2)
        // 下载原本就关着: 原样保存、只改版本都不是 O4
        assertTrue(tv.commands.save(2, null, DownloadChoice.Off, User))
        assertTrue(tv.commands.save(2, VersionChoice.Pinned(lineage("b"), "group b"), DownloadChoice.Off, User))
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Off, User))
        runCurrent()
        assertEquals(EpisodeState.WANT, tv.state(2, 22))
        assertTrue(downloading in tv.disk.cacheIds())
    }

    @Test
    fun `O4 turning the download off clears the download failures and keeps the late episodes`() = runTest {
        val tv = tv()
        aired = mapOf(2 to listOf(21 to false, 22 to false, 23 to false))
        tv.commands.subscribe(2, User)
        tv.decide(2)
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Auto(), User))
        val key = pick("a").key
        // 下不成: 你挑的建不成; 应用取的这一路上没别的了
        tv.store.editEpisode(2, 21) { it.copy(state = EpisodeState.WANT).withPick("u21", START) }
        tv.records.episodesEdited(
            2, START,
            mapOf(
                21 to listOf(EpisodeEdit.Failed(tv.store.refOf(2, 21), "u21", FailWhy.REGION_DENIED, START, dead = false, remind = true)),
                22 to listOf(EpisodeEdit.Failed(tv.store.refOf(2, 22), "m22", FailWhy.STUCK, START, dead = true, remind = true)),
                // 断更
                23 to listOf(EpisodeEdit.Late(tv.store.refOf(2, 23), key, START, unreachable = false)),
            ),
        )
        assertEquals(TroubleKind.FAILED, tv.entry(2).episodes[21]?.trouble?.kind)
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Off, User))
        val episodes = tv.entry(2).episodes
        assertNull(episodes[21]?.trouble, "不下载了, 下不成的提醒去掉")
        assertNull(episodes[22]?.trouble, "不下载了, 下不成的提醒去掉")
        assertEquals(TroubleKind.LATE, episodes[23]?.trouble?.kind, "断更照旧提醒")
    }

    @Test
    fun `O10a choosing automatic opens a new request and the picked media is not marked dead`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        // 你挑的建不成 (J6.4 提醒过); 你挑的, 没出问题
        tv.store.editEpisode(2, 25) {
            it.copy(state = EpisodeState.WANT).withPick("u25", START, EpisodeTrouble(TroubleKind.FAILED, START, mediaId = "u25", failWhy = FailWhy.REGION_DENIED))
        }
        tv.store.editEpisode(2, 24) { it.copy(state = EpisodeState.WANT).withPick("u24", START) }
        now += 1
        assertTrue(tv.commands.autoPickEpisode(2, 25, User))
        assertTrue(tv.commands.autoPickEpisode(2, 24, User))
        val episodes = tv.entry(2).episodes
        for (id in listOf(25, 24)) {
            val record = episodes.getValue(id)
            assertTrue(checkNotNull(record.request).id > START, "第 $id 集开了新请求")
            assertNull(record.request?.pick, "第 $id 集之前你挑的不再用")
            assertNull(record.trouble, "第 $id 集之前的提醒跟着旧请求结束")
            assertTrue(record.dead.isEmpty(), "第 $id 集不记失效, 也不当成应用取的再判")
        }
    }

    @Test
    fun `A8 O3 unticking an episode aired after the download was on skips it and stops its copy`() = runTest {
        val tv = tv()
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = mapOf(2 to listOf(21 to false))
        tv.commands.subscribe(2, User)
        // 第 22 集在打开下载以后播出, 照 J2.5 在下 (没有记录)
        now += 1000
        aired = mapOf(2 to listOf(21 to false, 22 to false))
        airedAt = mapOf(2 to mapOf(21 to START - 1000, 22 to now))
        val downloading = tv.disk.copy(2, 22, owner2)
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Auto(unchosen = setOf(21, 22)), User))
        runCurrent()
        assertEquals(EpisodeState.SKIP, tv.state(2, 22), "打开下载以后播出的去掉勾记跳过")
        assertNull(tv.state(2, 21), "以前播出的只清掉要")
        assertFalse(downloading in tv.disk.cacheIds(), "在下的停下删掉")
    }

    @Test
    fun `A8 J2_5 the choices of the dialog tick a watched episode aired after the download was on`() = runTest {
        val tv = tv()
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = mapOf(2 to listOf(21 to true))
        tv.commands.subscribe(2, User)
        now += 1000
        // 两集都看过: 第 22 集在打开下载以后播出, 照 J2.5 在下, 弹窗里也勾着
        aired = mapOf(2 to listOf(21 to true, 22 to true))
        airedAt = mapOf(2 to mapOf(21 to START - 1000, 22 to now))
        assertEquals(setOf(22), tv.commands.airedChoicesOf(2)!!.ticked)
        tv.commands.cancelEpisodes(2, setOf(22), User)
        assertEquals(emptySet(), tv.commands.airedChoicesOf(2)!!.ticked, "跳过的不勾")
    }

    @Test
    fun `A8 O3 with the download on the choices tick only what J2 downloads now`() = runTest {
        val tv = tv()
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = mapOf(2 to listOf(21 to true, 23 to true))
        tv.commands.subscribe(2, User)
        now += 1000
        // 第 21 集开下载以前播出、后来标回没看过 (没记要, J2.6 不下); 第 22 集开下载以后播出; 第 23 集自己要了
        aired = mapOf(2 to listOf(21 to false, 22 to false, 23 to true))
        airedAt = mapOf(2 to mapOf(21 to START - 1000, 22 to now, 23 to START - 2000))
        tv.commands.requestEpisodes(2, setOf(23), User)
        assertEquals(setOf(22, 23), tv.commands.airedChoicesOf(2)!!.ticked)
        // 下载关着: 打开下载的预览照「一打开」, 没看过的勾着
        tv.commands.setDownload(2, DownloadChoice.Off, User)
        assertEquals(setOf(21, 22), tv.commands.airedChoicesOf(2)!!.ticked)
    }

    @Test
    fun `the choices of the dialog tick the unwatched and local ones and not the skipped or deleted ones`() = runTest {
        val tv = tv()
        aired = mapOf(2 to listOf(21 to true, 22 to false, 23 to false, 24 to false, 25 to false))
        tv.commands.subscribe(2, User)
        tv.commands.cancelEpisodes(2, setOf(23), User)
        tv.records.episodesEdited(2, START, mapOf(24 to listOf(EpisodeEdit.Delivered(tv.store.refOf(2, 24), null))))
        tv.disk.copy(2, 25, finished = true)
        val choices = tv.commands.airedChoicesOf(2)!!
        assertEquals(listOf(21, 22, 23, 24, 25), choices.aired)
        assertEquals(setOf(22, 25), choices.ticked)
        assertEquals(setOf(25), choices.local)
    }

    @Test
    fun `A4 O4 turning the download off clears the wanted ones not delivered and stops what is downloading`() = runTest {
        val tv = tv()
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = mapOf(2 to listOf(21 to false, 22 to false))
        tv.commands.subscribe(2, User)
        val downloading = tv.disk.copy(2, 21, owner2)
        val finished = tv.disk.copy(2, 22, owner2, finished = true)
        tv.records.episodesEdited(2, START, mapOf(22 to listOf(EpisodeEdit.Delivered(tv.store.refOf(2, 22), EpisodeState.WANT))))
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Off, User))
        runCurrent()
        val entry = tv.entry(2)
        assertFalse(entry.autoDownload)
        assertNull(entry.episodes[21]?.state)
        assertEquals(EpisodeState.DELIVERED, entry.episodes[22]?.state)
        assertFalse(downloading in tv.disk.cacheIds(), "没下完的停下删掉")
        assertTrue(finished in tv.disk.cacheIds(), "下好的留着")
    }

    // ---- O5、O6、O10、O12

    @Test
    fun `A14 A15 O5 requesting episodes marks them wanted and lifts a skip`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.commands.cancelEpisodes(2, setOf(27), User)
        assertEquals(setOf(22, 27), tv.commands.requestEpisodes(2, setOf(22, 27), User))
        assertEquals(EpisodeState.WANT, tv.state(2, 22))
        assertEquals(EpisodeState.WANT, tv.state(2, 27))
        assertEquals(emptySet(), tv.commands.requestEpisodes(9, setOf(1), User), "没订着的不记")
    }

    @Test
    fun `A13 O6 cancelling skips the episode and stops its download`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.commands.requestEpisodes(2, setOf(27), User)
        val copy = tv.disk.copy(2, 27, owner2)
        assertEquals(setOf(27), tv.commands.cancelEpisodes(2, setOf(27), User))
        runCurrent()
        assertEquals(EpisodeState.SKIP, tv.state(2, 27))
        assertFalse(copy in tv.disk.cacheIds())
    }

    @Test
    fun `O10 picking another media opens a new request and marks nothing dead`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        // 你挑的下不成 (J6.4 提醒过); 你挑的、没出问题; 你挑的下不成, 又挑回同一条
        fun failed(id: String, why: FailWhy) = EpisodeTrouble(TroubleKind.FAILED, START, mediaId = id, failWhy = why)
        tv.store.editEpisode(2, 25) { it.copy(state = EpisodeState.WANT).withPick("u25", START, failed("u25", FailWhy.STUCK)) }
        tv.store.editEpisode(2, 24) { it.copy(state = EpisodeState.WANT).withPick("u24", START) }
        tv.store.editEpisode(2, 23) { it.copy(state = EpisodeState.WANT).withPick("u23", START, failed("u23", FailWhy.REGION_DENIED)) }
        now += 1
        assertTrue(tv.commands.replaceEpisode(2, 25, TestMediaList.first().copy(mediaId = "n25"), User))
        assertTrue(tv.commands.replaceEpisode(2, 24, TestMediaList.first().copy(mediaId = "n24"), User))
        assertTrue(tv.commands.replaceEpisode(2, 23, TestMediaList.first().copy(mediaId = "u23"), User))
        val episodes = tv.entry(2).episodes
        // 当前请求是新挑的那条 (7.1b); 原来那一条不记失效, 不当成应用取的再判; 挑回同一条的是新请求 (编号是挑的那一刻), 旧请求的下不成不再算
        assertEquals("n25", episodes.getValue(25).request?.pick?.mediaId)
        assertEquals("n24", episodes.getValue(24).request?.pick?.mediaId)
        assertEquals("u23", episodes.getValue(23).request?.pick?.mediaId)
        assertEquals(START + 1, episodes.getValue(23).request?.id)
        assertNull(episodes.getValue(23).trouble)
        for (id in listOf(25, 24, 23)) assertTrue(episodes.getValue(id).dead.isEmpty(), "第 $id 集不记失效")
    }

    @Test
    fun `A16 O12 deleting an episode being replaced in the subscription stops the new pick too`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.disk.copy(2, 25, owner2, finished = true, mediaId = "old")
        val picked = TestMediaList.first().copy(mediaId = "new")
        assertTrue(tv.commands.replaceEpisode(2, 25, picked, User))
        tv.disk.unreadEpisodes = setOf(25)
        tv.disk.supervisor.submit(DownloadRequest(owner2, 2, 25, picked))
        runCurrent()
        // 在订阅里删这一集: 这一集都不要了, 新挑的也撤
        assertEquals(setOf(25), tv.commands.deleteEpisodes(2, setOf(25), User))
        runCurrent()
        assertEquals(EpisodeState.DELIVERED, tv.state(2, 25))
        assertEquals(emptyList(), tv.disk.supervisor.requests.value.orEmpty().filter { it.episodeId == 25 })
    }

    @Test
    fun `A18 O10 replacing a finished episode downloads another copy and keeps every copy here`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        val own = tv.disk.copy(2, 21, owner2, finished = true, mediaId = "a21")
        val mine = tv.disk.copy(2, 21, finished = true, mediaId = "u21")
        assertTrue(tv.commands.replaceEpisode(2, 21, TestMediaList.first().copy(mediaId = "b21"), User))
        assertEquals(EpisodeState.REPLACE, tv.state(2, 21))
        // 新挑的那一份下好了: 本机原来的两份都不动 (要删在缓存页或「删除下载」里删)
        val b = tv.disk.copy(2, 21, owner2, mediaId = "b21")
        tv.disk.finish(b)
        advanceTimeBy(DownloadSupervisor.TICK * 3)
        runCurrent()
        assertEquals(setOf(own, mine, b), tv.disk.cacheIds())
    }

    @Test
    fun `A18 O10 D1 the old copy stays once the new pick finishes`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        val old = tv.disk.copy(2, 21, owner2, finished = true, mediaId = "a21")
        assertTrue(tv.commands.replaceEpisode(2, 21, TestMediaList.first().copy(mediaId = "b21"), User))
        val b = tv.disk.copy(2, 21, owner2, mediaId = "b21")
        tv.disk.finish(b)
        advanceTimeBy(DownloadSupervisor.TICK * 3)
        runCurrent()
        assertTrue(old in tv.disk.cacheIds(), "换资源是再下一份, 旧的不动")
        assertTrue(b in tv.disk.cacheIds())
    }

    private fun episodeInfo(episodeId: Int) = EpisodeInfo(episodeId = episodeId, type = EpisodeType.MainStory, sort = EpisodeSort(episodeId))

    // 验收 A178 (用户定: 换文件时换下来的那份问是哪一集, 一环接一环; 认上就算有了)
    @Test
    fun `A178 O10b changing the file hands the old copy over and the episodes it lands on are delivered`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        val same = tv.disk.copy(2, 21, owner2, finished = true, mediaId = "a21")
        tv.commands.requestEpisodes(2, setOf(22, 23), User)
        val media = TestMediaList.first().copy(mediaId = "a21")
        now += 1
        // 第 21 集改用 B, 换下来的认给第 22 集, 第 22 集原来那份认给第 23 集, 第 23 集原来那份不属于任何一集
        assertEquals(
            EpisodeFileChange.CHANGED,
            tv.commands.changeEpisodeFile(2, 21, media, "Show/Show - 21.mkv", User, handovers = listOf(episodeInfo(22), episodeInfo(23)), deleteLast = true),
        )
        val chain = tv.chains.single()
        assertEquals(EpisodeFileChain(tv.disk.keyOf(same), "Show/Show - 21.mkv", listOf(episodeInfo(22), episodeInfo(23)), deleteLast = true), chain)
        assertEquals(EpisodeMedia("a21", media.mediaSourceId, START + 1, "Show/Show - 21.mkv"), tv.entry(2).subscription.episode(21).request?.pick)
        // 改用了新文件的那一份回到没下完: 本机没有别的下好的一份, 记「要」
        assertEquals(EpisodeState.WANT, tv.state(2, 21))
        // 被认上的两集记交付, 当前请求结束 (不再为它们另下)
        for (id in listOf(22, 23)) {
            assertEquals(EpisodeState.DELIVERED, tv.state(2, id))
            assertNull(tv.entry(2).subscription.episode(id).request)
        }
        // 对照: 不在这一串里的集不动
        assertEquals(null, tv.state(2, 24))
    }

    // 验收 A178b (用户定): 片库里两集互相选反, 链问到的片库那份认出就是起点挑的文件, 认回给起点: 起点改名得到它, 记交付, 不开新请求、不另下
    @Test
    fun `A178b O10b handing the last copy back to the starting episode delivers it without a new request`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.disk.copy(2, 21, owner2, finished = true, mediaId = "a21")
        tv.disk.copy(2, 22, owner2, finished = true, mediaId = "a21".replace("21", "22"))
        val media = TestMediaList.first().copy(mediaId = "a21")
        tv.chainResult = { chain ->
            val keyOf = { episodeId: Int -> MediaCacheKey(chain.key.mediaId, chain.key.subjectId, episodeId.toString()) }
            EpisodeFileChainResult(EpisodeFileChainOutcome.DONE, assigned = chain.handovers.map { keyOf(it.episodeId) } + chain.key)
        }
        assertEquals(
            EpisodeFileChange.DELIVERED,
            tv.commands.changeEpisodeFile(2, 21, media, "Show/Show - 21.mkv", User, handovers = listOf(episodeInfo(22)), lastToStart = true),
        )
        val chain = tv.chains.single()
        assertTrue(chain.lastToStart)
        assertFalse(chain.deleteLast)
        for (id in listOf(21, 22)) {
            assertEquals(EpisodeState.DELIVERED, tv.state(2, id))
            assertNull(tv.entry(2).subscription.episode(id).request, "第 $id 集不开新请求")
        }
    }

    @Test
    fun `a torrent file handed back to a library episode delivers it without a new request`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        val media = TestMediaList.first().copy(mediaId = "a21")
        tv.chainResult = { chain ->
            assertFalse(chain.lastToStart)
            EpisodeFileChainResult(EpisodeFileChainOutcome.DONE, assigned = listOf(MediaCacheKey("a21", "2", "22"), chain.key))
        }
        assertEquals(
            EpisodeFileChange.DELIVERED,
            tv.commands.changeEpisodeFile(2, 21, media, "Show/Show - 21.mkv", User, handovers = listOf(episodeInfo(22))),
        )
        for (id in listOf(21, 22)) {
            assertEquals(EpisodeState.DELIVERED, tv.state(2, id))
            assertNull(tv.entry(2).subscription.episode(id).request)
        }
    }

    // 验收 A178: 本机没有这条资源的一份照样记下; 问完以后变了、在播、片库在搬、办到一半出错的什么都不记
    @Test
    fun `A178 O10b a chain that is stale playing moving or failed records nothing`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.disk.copy(2, 21, owner2, finished = true, mediaId = "a21")
        val media = TestMediaList.first().copy(mediaId = "a21")
        val before = tv.entry(2).subscription
        for ((outcome, change) in listOf(
            EpisodeFileChainOutcome.STALE to EpisodeFileChange.STALE,
            EpisodeFileChainOutcome.PLAYING to EpisodeFileChange.PLAYING,
            EpisodeFileChainOutcome.LIBRARY_MOVING to EpisodeFileChange.LIBRARY_MOVING,
            EpisodeFileChainOutcome.FAILED to EpisodeFileChange.NOT_SAVED,
        )) {
            tv.chainResult = { EpisodeFileChainResult(outcome) }
            assertEquals(change, tv.commands.changeEpisodeFile(2, 21, media, "Show/Show - 21.mkv", User, handovers = listOf(episodeInfo(22))))
            assertEquals(before, tv.entry(2).subscription, "$outcome")
        }
        // 本机没有这条资源的一份 (下载那边什么都没做, 办成): 记下, 照指定的文件建
        tv.chainResult = { EpisodeFileChainResult(EpisodeFileChainOutcome.DONE) }
        assertEquals(EpisodeFileChange.CHANGED, tv.commands.changeEpisodeFile(2, 22, media.copy(mediaId = "a22"), "Show/Show - 22.mkv", User))
        assertEquals("Show/Show - 22.mkv", tv.entry(2).subscription.episode(22).request?.pick?.fileInTorrent)
    }

    // 验收 A178: 一开始那一集那份不认就要删 (网盘、片库而没认给哪一集) 先什么都不记, 红字确认以后删掉再记; 删不成的什么都不记
    @Test
    fun `A178 O10b a copy that must be deleted is deleted only after the confirmation and nothing is recorded when it fails`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        val other = tv.disk.copy(2, 21, finished = true, mediaId = "u21")
        val same = tv.disk.copy(2, 21, owner2, finished = true, mediaId = "a21")
        val media = TestMediaList.first().copy(mediaId = "a21")
        val before = tv.entry(2).subscription.episode(21)
        tv.chainResult = { EpisodeFileChainResult(EpisodeFileChainOutcome.NEEDS_DELETE) }
        assertEquals(EpisodeFileChange.NEEDS_DELETE, tv.commands.changeEpisodeFile(2, 21, media, "Show/Show - 21.mkv", User))
        assertEquals(before, tv.entry(2).subscription.episode(21))
        assertEquals(setOf(other, same), tv.disk.cacheIds())
        // 红字确认点了: 删掉那一份再记 (不再交那一串); 别的资源的那一份不动, 记「要 (换)」
        assertEquals(EpisodeFileChange.CHANGED, tv.commands.changeEpisodeFile(2, 21, media, "Show/Show - 21.mkv", User, deleteCopy = true))
        assertEquals(1, tv.chains.size)
        assertEquals(setOf(other), tv.disk.cacheIds())
        assertEquals(EpisodeState.REPLACE, tv.state(2, 21))
        // 确认以后删不成 (BT 服务没连上): 什么都不记、不建
        val again = tv.disk.copy(2, 22, owner2, finished = true, mediaId = "a22")
        val before22 = tv.entry(2).subscription.episode(22)
        tv.disk.storage.onDelete = { error("the torrent service is not connected") }
        assertEquals(EpisodeFileChange.NOT_DELETED, tv.commands.changeEpisodeFile(2, 22, media.copy(mediaId = "a22"), "Show/Show - 22.mkv", User, deleteCopy = true))
        assertTrue(again in tv.disk.cacheIds())
        assertEquals(before22, tv.entry(2).subscription.episode(22))
    }

    /** 别的站列出的那一行: 资源编号 [mediaId], 种子 [hash] */
    private fun rowOf(mediaId: String, hash: String) =
        TestMediaList.first().copy(mediaId = mediaId, mediaSourceId = "another-site", download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$hash"))

    // 验收 A179 (用户定「按种子认」): 在别的站列出的同一个种子那一行上换文件 = 改本机那一份; 记本机那一份的资源 (下载那边不为那一行另建一份)
    @Test
    fun `A179 O10b changing the file on the row of the same torrent from another site changes the copy here and records it`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        val torrent = "d".repeat(40)
        val here = tv.disk.copy(2, 21, owner2, finished = true, mediaId = "d21", hash = torrent)
        now += 1
        assertEquals(EpisodeFileChange.CHANGED, tv.commands.changeEpisodeFile(2, 21, rowOf("k21", torrent), "Show/Show - 21.mkv", User))
        assertEquals(tv.disk.keyOf(here), tv.chains.single().key)
        assertEquals(EpisodeMedia("d21", TestMediaList.first().mediaSourceId, START + 1, "Show/Show - 21.mkv"), tv.entry(2).subscription.episode(21).request?.pick)
        // 对照: 另一个种子的那一行照它自己的编号办、记
        tv.disk.copy(2, 22, owner2, finished = true, mediaId = "d22", hash = torrent)
        assertEquals(EpisodeFileChange.CHANGED, tv.commands.changeEpisodeFile(2, 22, rowOf("k22", "e".repeat(40)), "Show/Show - 22.mkv", User))
        assertEquals("k22", tv.chains.last().key.mediaId)
        assertEquals("k22", tv.entry(2).subscription.episode(22).request?.pick?.mediaId)
    }

    // 验收 A182 (外部审查 #47): 同一个种子从两个站来, 被认上的那几集那份是别的站编号的: 照作品与链里的集记交付, 当前请求结束; 认回给起点的同
    @Test
    fun `A182 O10b episodes handed copies of the same torrent listed by another site are delivered`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.disk.copy(2, 21, owner2, finished = true, mediaId = "a21")
        tv.commands.requestEpisodes(2, setOf(22, 23), User)
        val media = TestMediaList.first().copy(mediaId = "a21")
        tv.chainResult = { EpisodeFileChainResult(EpisodeFileChainOutcome.DONE, assigned = listOf(MediaCacheKey("a21", "2", "22"), MediaCacheKey("b23", "2", "23"))) }
        assertEquals(
            EpisodeFileChange.CHANGED,
            tv.commands.changeEpisodeFile(2, 21, media, "Show/Show - 21.mkv", User, handovers = listOf(episodeInfo(22), episodeInfo(23)), deleteLast = true),
        )
        for (id in listOf(22, 23)) {
            assertEquals(EpisodeState.DELIVERED, tv.state(2, id), "第 $id 集")
            assertNull(tv.entry(2).subscription.episode(id).request, "第 $id 集")
        }

        // 认回给起点的那一份是别的站编号的: 起点也记交付, 不开新请求
        tv.disk.copy(2, 24, owner2, finished = true, mediaId = "a24")
        tv.chainResult = { EpisodeFileChainResult(EpisodeFileChainOutcome.DONE, assigned = listOf(MediaCacheKey("a24", "2", "25"), MediaCacheKey("b24", "2", "24"))) }
        assertEquals(
            EpisodeFileChange.DELIVERED,
            tv.commands.changeEpisodeFile(2, 24, media.copy(mediaId = "a24"), "Show/Show - 24.mkv", User, handovers = listOf(episodeInfo(25)), lastToStart = true),
        )
        for (id in listOf(24, 25)) {
            assertEquals(EpisodeState.DELIVERED, tv.state(2, id), "第 $id 集")
            assertNull(tv.entry(2).subscription.episode(id).request, "第 $id 集")
        }
    }

    // 验收 A179: 换资源挑了别的站列出的同一个种子那一行, 本机已有这条资源的一份: 记本机那一份的资源, 照它交付
    @Test
    fun `A179 O10 picking the row of the same torrent from another site records the copy here`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        val torrent = "d".repeat(40)
        tv.disk.copy(2, 21, finished = true, mediaId = "d21", hash = torrent)
        assertTrue(tv.commands.replaceEpisode(2, 21, rowOf("k21", torrent), User))
        assertEquals("d21", tv.entry(2).subscription.episode(21).request?.pick?.mediaId)
        // 对照: 另一个种子的那一行记它自己
        tv.disk.copy(2, 22, finished = true, mediaId = "d22", hash = torrent)
        assertTrue(tv.commands.replaceEpisode(2, 22, rowOf("k22", "e".repeat(40)), User))
        assertEquals("k22", tv.entry(2).subscription.episode(22).request?.pick?.mediaId)
    }

    @Test
    fun `A18 O10 changing the media of a finished episode replaces it and an unfinished one is just wanted`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.disk.copy(2, 21, finished = true)
        val media = TestMediaList.first().copy(mediaId = "picked")
        assertTrue(tv.commands.replaceEpisode(2, 21, media, User))
        val record = tv.entry(2).subscription.episode(21)
        assertEquals(EpisodeState.REPLACE, record.state)
        assertEquals(TestPick("picked", media.mediaSourceId, START, byUser = true), record.media)
        assertTrue(tv.commands.replaceEpisode(2, 22, media.copy(mediaId = "other"), User))
        assertEquals(EpisodeState.WANT, tv.state(2, 22))
    }

    @Test
    fun `A10 A16 O12 deleting keeps a finished episode delivered and skips an unfinished one`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.commands.requestEpisodes(2, setOf(21, 22), User)
        val finished = tv.disk.copy(2, 21, owner2, finished = true)
        tv.records.episodesEdited(2, START, mapOf(21 to listOf(EpisodeEdit.Delivered(tv.store.refOf(2, 21), EpisodeState.WANT))))
        val unfinished = tv.disk.copy(2, 22, owner2)
        assertEquals(setOf(21, 22), tv.commands.deleteEpisodes(2, setOf(21, 22), User))
        runCurrent()
        assertEquals(EpisodeState.DELIVERED, tv.state(2, 21))
        assertEquals(EpisodeState.SKIP, tv.state(2, 22))
        assertFalse(finished in tv.disk.cacheIds())
        assertFalse(unfinished in tv.disk.cacheIds())
    }

    @Test
    fun `A205 O12 deleting removes every copy on this device whoever downloaded it`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        // 第 21 集: 订阅下好的一份、自己缓存的一份, 还有一份自己缓存的没下完; 第 22 集只有自己缓存的; 第 23 集只有自己缓存的、没下完; 第 24 集没选
        val own = tv.disk.copy(2, 21, owner2, finished = true, mediaId = "a21")
        val mine = tv.disk.copy(2, 21, finished = true, mediaId = "u21")
        val partial = tv.disk.copy(2, 21, mediaId = "p21")
        val elsewhere = tv.disk.copy(2, 22, finished = true, mediaId = "u22")
        val cached = tv.disk.copy(2, 23, mediaId = "p23")
        val kept = tv.disk.copy(2, 24, finished = true, mediaId = "u24")
        assertEquals(setOf(21, 22, 23), tv.commands.deleteEpisodes(2, setOf(21, 22, 23), User))
        runCurrent()
        for (id in listOf(own, mine, partial, elsewhere, cached)) assertFalse(id in tv.disk.cacheIds(), id)
        assertTrue(kept in tv.disk.cacheIds())
        // 下好过的记交付 (写「已删除」、不自动再下); 这部不下载、订阅没要过的第 23 集记录不动 (不写成「不下载」)
        assertEquals(EpisodeState.DELIVERED, tv.state(2, 21))
        assertEquals(EpisodeState.DELIVERED, tv.state(2, 22))
        assertNull(tv.state(2, 23))
    }

    @Test
    fun `A205 O12 deleting an unfinished copy cached by the user while download is on skips the episode`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Auto(chosen = emptySet(), unchosen = setOf(21, 22)), User))
        val cached = tv.disk.copy(2, 23, mediaId = "p23")
        assertEquals(setOf(23), tv.commands.deleteEpisodes(2, setOf(23), User))
        runCurrent()
        assertFalse(cached in tv.disk.cacheIds())
        assertEquals(EpisodeState.SKIP, tv.state(2, 23), "不然照 J2.5 又会下回来")
    }

    @Test
    fun `A16 O12 deleting an episode wanted but not created yet skips it`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.commands.requestEpisodes(2, setOf(23, 24), User)
        tv.disk.copy(2, 24, owner2)
        assertEquals(setOf(23, 24), tv.commands.deleteEpisodes(2, setOf(23, 24), User))
        // J2.1: 跳过的不再交请求
        assertEquals(EpisodeState.SKIP, tv.state(2, 23))
        assertEquals(EpisodeState.SKIP, tv.state(2, 24))
    }

    @Test
    fun `A10 O12 deleting an episode delivered whose copy is gone keeps it delivered and counts as deleted`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.records.episodesEdited(2, START, mapOf(21 to listOf(EpisodeEdit.Delivered(tv.store.refOf(2, 21), EpisodeState.WANT))))
        // 本机已经没有那一份: 没有要删的也算删成 (界面照「没删成 = 给的 − 返回的」说, 不报没删成)
        assertEquals(setOf(21), tv.commands.deleteEpisodes(2, setOf(21), User))
        assertEquals(EpisodeState.DELIVERED, tv.state(2, 21))
    }

    @Test
    fun `A206 O3 ticking an episode downloaded only in another version asks for another copy and an untouched one is left`() = runTest {
        aired = mapOf(2 to listOf(21 to false, 22 to false))
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.decide(2)
        // 第 21、22 集本机只有别的版本的 (自己缓存的); 第 21 集 E7 还没记交付, 第 22 集记了
        val first = tv.disk.copy(2, 21, finished = true, mediaId = "u21")
        val second = tv.disk.copy(2, 22, finished = true, mediaId = "u22")
        tv.records.episodesEdited(2, START, mapOf(22 to listOf(EpisodeEdit.Delivered(tv.store.refOf(2, 22), null))))
        now += 1
        // 打开下载: 勾上第 21 集 (标明另下一份), 第 22 集没勾
        assertTrue(tv.commands.save(2, null, DownloadChoice.Auto(chosen = setOf(21), unchosen = setOf(22), newCopies = setOf(21)), User))
        val record = tv.entry(2).subscription.episode(21)
        assertEquals(EpisodeState.REPLACE, record.state)
        assertEquals(now, record.request?.id, "开新请求照用的那一路取")
        assertNull(record.request?.pick)
        assertEquals(EpisodeState.DELIVERED, tv.state(2, 22))
        // 再勾一次 (已经在换): 请求不重开
        now += 1
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Auto(chosen = setOf(21), newCopies = setOf(21)), User))
        assertEquals(record.request?.id, tv.entry(2).subscription.episode(21).request?.id)
        // 勾上而没标另下的 (开着弹窗时才下好的): 照旧是交付
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Auto(chosen = setOf(22)), User))
        assertEquals(EpisodeState.DELIVERED, tv.state(2, 22))
        // 去掉勾: 不换了; 本机的两份都在
        assertTrue(tv.commands.setDownload(2, DownloadChoice.Auto(unchosen = setOf(21)), User))
        assertTrue(tv.state(2, 21) != EpisodeState.REPLACE)
        assertTrue(first in tv.disk.cacheIds() && second in tv.disk.cacheIds())
    }

    @Test
    fun `A206 O3 the new copy follows the version pinned in the same save`() = runTest {
        aired = mapOf(2 to listOf(21 to false))
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.decide(2)
        tv.disk.copy(2, 21, finished = true, mediaId = "u21")
        now += 1
        val version = VersionChoice.Pinned(lineage("b"), "group b")
        assertTrue(tv.commands.save(2, version, DownloadChoice.Auto(chosen = setOf(21), newCopies = setOf(21)), User))
        val entry = tv.entry(2)
        assertEquals(EpisodeState.REPLACE, entry.subscription.episode(21).state)
        assertEquals(entry.selection.version.inUse?.pickedAtMillis, entry.subscription.episode(21).request?.chosenAt)
    }

    // ---- O7 换版本、O11 看过、保存

    @Test
    fun `A7 O7 changing the version opens new requests for failed picks and the version requests are judged again from then`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.decide(2)
        val old = pick("a").key
        tv.records.episodesEdited(
            2, START,
            mapOf(
                21 to listOf(EpisodeEdit.Found(tv.store.refOf(2, 21), FoundMedia("m21", old, START), settled = true)),
                // 替你挑的 (原来那一路缺这一集时挑的)、原来那一路的断更
                29 to listOf(
                    EpisodeEdit.Late(tv.store.refOf(2, 29), old, START, unreachable = false), EpisodeEdit.SearchStarted(tv.store.refOf(2, 29), START),
                    EpisodeEdit.SearchFound(tv.store.refOf(2, 29), EpisodeMedia("x29", "s", START)),
                ),
                27 to listOf(EpisodeEdit.Failed(tv.store.refOf(2, 27), "d27", FailWhy.FAILED, START, dead = true, remind = true)),
            ),
        )
        // 你挑的判过下不成; 你挑的没出问题
        tv.store.editEpisode(2, 25) {
            it.copy(state = EpisodeState.WANT).withPick("u25", START, EpisodeTrouble(TroubleKind.FAILED, START, mediaId = "u25", failWhy = FailWhy.REGION_DENIED))
        }
        tv.store.editEpisode(2, 24) { it.copy(state = EpisodeState.WANT).withPick("u24", START) }
        val before = tv.entry(2).episodes
        now += 1
        assertTrue(tv.commands.setVersion(2, VersionChoice.Pinned(lineage("b"), "group b"), User))
        val after = tv.entry(2)
        assertEquals(VersionMode.PINNED, after.version.mode)
        val chosenAt = assertNotNull(after.version.inUse).pickedAtMillis
        // 你挑的判过下不成的: 换的那一刻开新请求照新的一路 (7.1b); 没出问题的照用
        assertEquals(EpisodeRequest(id = now, chosenAt = chosenAt), after.episodes.getValue(25).request)
        assertEquals("u24", after.episodes.getValue(24).request?.pick?.mediaId)
        // 照版本取的请求记录不在这一刻删改, 规则照「换了版本」当新请求 (requestNow); 失效的照旧
        assertEquals(before.getValue(21), after.episodes.getValue(21))
        assertEquals(before.getValue(29), after.episodes.getValue(29))
        assertTrue(after.episodes.getValue(29).request?.chosenAt != chosenAt)
        assertEquals(setOf("d27"), after.episodes.getValue(27).dead)
    }

    @Test
    fun `A99 J1_4 a version excluded as another work or season is not pinned`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.decide(2)
        tv.notPinnable = setOf(lineage("b").encodedKey())
        assertFalse(tv.commands.setVersion(2, VersionChoice.Pinned(lineage("b"), "group b"), User))
        assertFalse(tv.commands.save(2, VersionChoice.Pinned(lineage("b"), "group b"), null, User))
        assertEquals(VersionMode.AUTO, tv.entry(2).version.mode)
        // 别的照记
        assertTrue(tv.commands.setVersion(2, VersionChoice.Pinned(lineage("c"), "group c"), User))
        assertEquals(VersionMode.PINNED, tv.entry(2).version.mode)
    }

    @Test
    fun `J1_1 choosing automatic again picks again with the preference in use`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.decide(2)
        // 协调器照此刻那一套在存着的版本里重挑 (这里直接写挑定的结果)
        backgroundScope.launch {
            val request = tv.store.changes.map { tv.entry(2).selection.request }.first { it != null }!!
            tv.records.versionPicked(2, pick("b"))
            tv.records.requestHandled(2, request.requestedAtMillis)
        }
        runCurrent()
        now += 1
        val picked = assertIs<RepickResult.Picked>(tv.commands.repickAuto(2, User))
        assertEquals("group b", picked.version.label)
        assertNull(tv.entry(2).selection.request)
        // 没人办: 等一阵照还在挑给
        now += 1
        assertEquals(RepickResult.Picking, tv.commands.repickAuto(2, User))
        // 指定的不是这条路 (照 setVersion 改回自动)
        assertTrue(tv.commands.setVersion(2, VersionChoice.Pinned(lineage("c"), "group c"), User))
        assertNull(tv.commands.repickAuto(2, User))
    }

    // 验收 A130 (第十轮审查 #10)
    @Test
    fun `J1_1 choosing automatic again with no version yet asks for a pick`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        // 上次查完没有 (自动、还没有版本)
        tv.records.versionMissed(2, VersionMiss(now))
        assertNull(tv.entry(2).version.auto)
        backgroundScope.launch {
            val request = tv.store.changes.map { tv.entry(2).selection.request }.first { it != null }!!
            tv.records.versionPicked(2, pick("b"))
            tv.records.requestHandled(2, request.requestedAtMillis)
        }
        runCurrent()
        now += 1
        val picked = assertIs<RepickResult.Picked>(tv.commands.repickAuto(2, User))
        assertEquals("group b", picked.version.label)
        // 照偏好还是挑不出: 给查完没有
        val other = tv()
        other.commands.subscribe(3, User)
        other.records.versionMissed(3, VersionMiss(now))
        backgroundScope.launch {
            val request = other.store.changes.map { other.entry(3).selection.request }.first { it != null }!!
            other.records.versionMissed(3, VersionMiss(now + 1))
            other.records.requestHandled(3, request.requestedAtMillis)
        }
        runCurrent()
        now += 1
        assertIs<RepickResult.Missing>(other.commands.repickAuto(3, User))
    }

    @Test
    fun `choosing automatic after pinning drops the pinned version and asks for a pick`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.records.requestHandled(2, START)
        tv.commands.setVersion(2, VersionChoice.Pinned(lineage("p"), "P"), User)
        now += 1000
        tv.commands.setVersion(2, VersionChoice.Auto, User)
        val entry = tv.entry(2)
        assertEquals(VersionMode.AUTO, entry.version.mode)
        assertNull(entry.version.pinned)
        assertEquals(SelectionRequest(User, now), entry.selection.request)
    }

    @Test
    fun `A39 A40 O11 seen once or all at once`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.commands.subscribe(3, User)
        tv.decide(2, 3)
        assertEquals(setOf(2, 3), tv.reads.newsFlow.first().keys)
        assertTrue(tv.commands.markSeen(setOf(2, 3), User))
        assertEquals(emptyMap(), tv.reads.newsFlow.first())
        assertFalse(tv.entry(2).autoDownload, "下不下照各自的开关")
    }

    @Test
    fun `saving one show writes the version the download and seen at once`() = runTest {
        val tv = tv()
        aired = mapOf(2 to listOf(21 to false))
        tv.commands.subscribe(2, User)
        tv.decide(2)
        val changes = changesOf(tv)
        assertTrue(tv.commands.save(2, VersionChoice.Pinned(lineage("b"), "group b"), DownloadChoice.Auto(), User))
        assertEquals(1, changes.size)
        val entry = tv.entry(2)
        assertEquals(VersionMode.PINNED, entry.version.mode)
        assertTrue(entry.autoDownload)
        assertEquals(EpisodeState.WANT, entry.subscription.episode(21).state)
        assertNull(entry.news)
    }

    @Test
    fun `A8 O7 saving only a new version leaves the download switch and its ticks as they are`() = runTest {
        val tv = tv()
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        aired = mapOf(2 to listOf(21 to false, 22 to false))
        tv.commands.subscribe(2, User)
        tv.commands.setDownload(2, DownloadChoice.Auto(chosen = setOf(21), unchosen = setOf(22)), User)
        tv.decide(2)
        val downloading = tv.disk.copy(2, 21, owner2)
        assertTrue(tv.commands.save(2, VersionChoice.Pinned(lineage("b"), "group b"), null, User))
        assertTrue(tv.commands.save(2, null, null, User))
        runCurrent()
        val entry = tv.entry(2)
        assertEquals(VersionMode.PINNED, entry.version.mode)
        assertTrue(entry.autoDownload)
        assertEquals(EpisodeState.WANT, entry.subscription.episode(21).state)
        assertNull(entry.subscription.episode(22).state)
        assertTrue(downloading in tv.disk.cacheIds())
        assertNull(entry.news, "保存算看过")
    }

    @Test
    fun `A43 O13 changing the defaults affects only later subscriptions`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.commands.updateDefaults { it.with(false, DownloadMode.AUTO) }
        assertFalse(tv.entry(2).autoDownload)
        tv.commands.subscribe(3, User)
        assertTrue(tv.entry(3).autoDownload)
    }

    // ---- 引擎写回的每集记录

    @Test
    fun `the engine edits of an episode follow the latest record and give way to the user`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        // 你在这期间又换了资源: 规则定下时没有要 (换), 交付不盖掉
        tv.commands.replaceEpisode(2, 21, TestMediaList.first().copy(mediaId = "n"), User)
        tv.disk.copy(2, 21, finished = true)
        tv.commands.replaceEpisode(2, 21, TestMediaList.first().copy(mediaId = "n"), User)
        tv.records.episodesEdited(2, START, mapOf(21 to listOf(EpisodeEdit.Delivered(tv.store.refOf(2, 21), null))))
        assertEquals(EpisodeState.REPLACE, tv.state(2, 21))
        // 取消再订是新的一次: 上一次的改动不写
        tv.commands.unsubscribe(2, User)
        now += 1000
        tv.commands.subscribe(2, User)
        tv.records.episodesEdited(2, START, mapOf(22 to listOf(EpisodeEdit.Failed(tv.store.refOf(2, 22), "m", FailWhy.FAILED, now, dead = true, remind = true))))
        assertTrue(tv.entry(2).episodes.isEmpty())
    }

    @Test
    fun `R8 the lag goes to the matching route and R9 is cleared only for that request`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.decide(2)
        tv.records.lagLearned(2, pick("a").key, 3_600_000)
        tv.records.lagLearned(2, pick("z").key, 99)
        assertEquals(listOf(3_600_000L), tv.entry(2).version.auto?.recentLags)
        now += 1000
        tv.commands.subscribe(5, User)
        tv.records.requestHandled(5, START)
        assertEquals(SelectionRequest(User, START + 1000), tv.entry(5).selection.request)
        tv.records.requestHandled(5, START + 1000)
        assertNull(tv.entry(5).selection.request)
    }

    // ---- O2 取消订阅

    @Test
    fun `unsubscribing drops that show and remembers when it ended and its version`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        tv.commands.setVersion(2, VersionChoice.Pinned(lineage("v"), "group a"), User)
        tv.commands.subscribe(3, User)
        val downloaded = tv.disk.copy(2, 21, owner2, finished = true)
        now += 500
        assertTrue(tv.commands.unsubscribe(2, User))
        assertEquals(setOf(3), tv.reads.subscriptions().keys)
        assertEquals(Ended(START + 500, PickedVersion(lineage("v"), "group a", pickedAtMillis = START, chosenAtMillis = START), subscribedBy = 1), tv.store.state().device.ended[2])
        assertEquals(PickedVersion(lineage("v"), "group a", pickedAtMillis = START, chosenAtMillis = START), tv.reads.formerVersionOf(2))
        assertEquals(setOf(downloaded), tv.disk.cacheIds(), "下好的留着")
        assertFalse(tv.commands.unsubscribe(2, User))
        now += 1000
        assertTrue(tv.commands.subscribe(2, User).subscribed)
        assertEquals(START + 1500, tv.entry(2).subscribedAtMillis)
        assertEquals(START + 1500, tv.entry(2).version.createdAtMillis, "再订是新的一次")
    }

    @Test
    fun `A42 O2 D4 unsubscribing stops what is downloading and deletes only the copies listed in the confirmation`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        val ticked = tv.disk.copy(2, 21, owner2, finished = true)
        val tickedByHand = tv.disk.copy(2, 22, finished = true)
        val downloading = tv.disk.copy(2, 23, owner2)
        val kept = tv.disk.copy(2, 24, owner2, finished = true)
        assertTrue(tv.commands.unsubscribe(2, User))
        assertEquals(emptySet(), tv.commands.deleteCopies(listOf(tv.disk.keyOf(ticked), tv.disk.keyOf(tickedByHand))))
        // 勾着的两份当场删了
        assertFalse(ticked in tv.disk.cacheIds())
        assertFalse(tickedByHand in tv.disk.cacheIds())
        runCurrent()
        assertEquals(setOf(kept), tv.disk.cacheIds())
        assertFalse(downloading in tv.disk.cacheIds())
    }

    @Test
    fun `a download that cannot be deleted after the show is unsubscribed is reported at once and not deleted later`() = runTest {
        val tv = tv()
        tv.commands.subscribe(2, User)
        val copy = tv.disk.copy(2, 21, owner2, finished = true)
        tv.disk.storage.onDelete = { error("the torrent service is not connected") }
        assertTrue(tv.commands.unsubscribe(2, User))
        assertEquals(setOf(tv.disk.keyOf(copy)), tv.commands.deleteCopies(listOf(tv.disk.keyOf(copy))))
        assertFalse(tv.reads.isSubscribed(2))
        // 删不成当场说, 不记着自己再删
        tv.disk.storage.onDelete = {}
        advanceTimeBy(10.minutes)
        runCurrent()
        assertTrue(copy in tv.disk.cacheIds())
    }

    // ---- 新作通知、设置、引导、导入 (行为沿用)

    @Test
    fun `A55 new works found are told on every profile and not once the notice is turned off`() = runTest {
        val a = tv(A)
        assertEquals(listOf(3), a.findNewWorks(3))
        assertFalse(a.reads.isSubscribed(3))
        val b = tv(B)
        assertEquals(listOf(3), b.reads.newWorksToTellFlow.first().single().second.map { it.subjectId })
        assertEquals(emptyList(), b.findNewWorks(3))
        b.newWorks.turnOff(1, User)
        assertEquals(emptyList(), b.newWorks.recordFound(1) { NewWorksCheck(listOf(node(11, FUTURE)), emptySet()) })
        assertTrue(b.reads.newWorksToTellFlow.first().isEmpty())
    }

    @Test
    fun `A239 import turns on new works once per series and leaves the series you turned off`() = runTest {
        // 两个系列: 1 → 10 → 2 → 11 → 3 (series) 与 20 → 21
        val other = chain(node(20, FINISHED), node(21, AIRING))
        val both = object : SeriesLookup {
            override fun edgesOf(subjectId: Int): SeriesEdges? = series.edgesOf(subjectId) ?: other.edgesOf(subjectId)
            override fun nodeOf(subjectId: Int): SeriesNode? = series.nodeOf(subjectId) ?: other.nodeOf(subjectId)
        }
        val a = tv(lookup = both)
        a.newWorks.turnOff(20, User)
        val opened = a.newWorks.turnOnFor(mapOf(2 to "s2", 3 to "s3", 21 to "s21"), Import)
        // 同一个系列的 2、3 只开一份, 那一刻主线上已有的都算见过; 关过的 20 → 21 不开
        assertEquals(listOf(2), opened.map { it.seriesId })
        val watches = a.reads.newWorksFlow.first()
        assertEquals(1, watches.size)
        assertEquals(setOf(1, 10, 2, 11, 3), watches.single().known)
        assertTrue(a.reads.newWorksFlow.first().none { 21 in it })
        // 已经开着的不再开
        assertEquals(emptyList(), a.newWorks.turnOnFor(mapOf(1 to "s1"), Import))
        // 对照: 一部一部开 (订阅弹窗里勾上) 时你关过的也开
        assertNotNull(a.newWorks.turnOn(21, "s21", User))
    }

    @Test
    fun `settings changed together keep both changes`() = runTest {
        val tv = tv()
        val changes = changesOf(tv)
        files.hold()
        launch { tv.commands.updateDefaults { it.with(true, DownloadMode.AUTO) } }
        launch { tv.commands.updateSettings { it.copy(lateWait = it.lateWait.with(SourceCategory.BT, 72)) } }
        launch { tv.commands.setConfirm(SubscribeConfirmKind.DELETE, false) }
        runCurrent()
        files.release()
        runCurrent()
        val settings = tv.reads.settings()
        assertEquals(SubscribeDefaults(finished = DownloadMode.AUTO), settings.defaults)
        assertEquals(LateWaits(btHours = 72, from = LateWaitFrom.USUAL), settings.lateWait)
        assertEquals(SubscribeConfirms(delete = false), settings.confirms)
        assertEquals(settings, files.device().settings)
        val written = changes.size
        assertFalse(tv.commands.setConfirm(SubscribeConfirmKind.DELETE, false))
        assertEquals(written, changes.size)
    }

    @Test
    fun `the factory settings and the small switches are kept for the whole device`() = runTest {
        val tv = tv()
        assertEquals(SubscriptionSettings(advanced = true), tv.reads.settings(), "出厂的, 这里打开着高级订阅 (见 TestRecordFiles)")
        assertEquals(LateWaits(btHours = 24, driveHours = 24, webHours = 6), tv.reads.settings().lateWait)
        assertEquals(TvPlayNextAction.Doing, tv.reads.playNextAction())
        tv.commands.setPlayNextAction(TvPlayNextAction.Subscribe)
        assertEquals(TvPlayNextAction.Subscribe, tv.reads.playNextAction())
        assertFalse(tv.reads.optionHelpFlow.first())
        tv.commands.setOptionHelp(true)
        assertTrue(tv.reads.optionHelpFlow.first())
        tv.onboarding.markIntroduced()
        assertTrue(tv.reads.introducedFlow.first())
        assertFalse(tv.reads.onboardedFlow.first())
        tv.onboarding.setOnboardingState(onboarded = true, introduced = null)
        assertTrue(tv.reads.onboardedFlow.first())
        assertEquals(files.device().settings, tv.reads.settings())
    }

    @Test
    fun `finishing the guide keeps the settings changed on the way`() = runTest {
        val tv = tv()
        // 引导里各步改的当场就存了
        val defaults = SubscribeDefaults(airing = DownloadMode.AUTO)
        tv.commands.updateDefaults { defaults }
        tv.onboarding.finishOnboarding()
        val settings = tv.reads.settings()
        assertEquals(defaults, settings.defaults)
        assertTrue(settings.onboarded && settings.introduced)
    }

    // 验收 A262
    @Test
    fun `leaving the guide keeps the subscription style it had`() = runTest {
        val tv = tv()
        // 基础订阅 (出厂的)
        tv.commands.setAdvanced(false)
        tv.onboarding.markIntroduced()
        assertTrue(tv.reads.settings().introduced)
        assertFalse(tv.reads.settings().advanced, "看过第 1 页不换成高级订阅")
        // 成对: 高级订阅
        tv.commands.setAdvanced(true)
        tv.onboarding.markIntroduced()
        assertTrue(tv.reads.settings().advanced)
        tv.onboarding.finishOnboarding()
        assertTrue(tv.reads.settings().advanced)
    }

    @Test
    fun `importing queues the shows in one write and subscribes them one by one`() = runTest {
        val tv = tv()
        val changes = changesOf(tv)
        assertEquals(CollectionImportResult(setOf(1, 2, 3, 60, 61)), tv.onboarding.importCollections(setOf(1, 2, 3, 60, 61)))
        // 一次写排上整批, 之后办完一部写一部
        assertEquals(listOf(emptySet<Int>()) + listOf(1, 2, 3, 60, 61).map { setOf(it) }, changes.map { it.subjects })
        assertEquals(CollectionImportResult(emptySet()), tv.onboarding.importCollections(setOf(2, 3)), "已经订阅着的不动")
    }

    @Test
    fun `collections already subscribed are not listed for import`() = runTest {
        val collected = listOf(1, 2, 10, 60).map { CollectedSubject(it, "s$it", UnifiedCollectionType.DOING) }
        val tv = tv(collected = flowOf(collected))
        assertEquals(listOf(1, 2, 10, 60), tv.onboarding.importableFlow.first().map { it.subjectId })
        tv.commands.subscribe(2, User)
        assertEquals(listOf(1, 10, 60), tv.onboarding.importableFlow.first().map { it.subjectId })
    }

    @Test
    fun `how far a show has aired comes from the local data or else the series graph`() = runTest {
        val facts = tv(airing = mapOf(3 to AiringState.AIRING)).facts
        assertEquals(AiringState.FINISHED, facts.airingOf(1))
        assertEquals(AiringState.AIRING, facts.airingOf(2))
        assertEquals(AiringState.AIRING, facts.airingOf(3))
        assertEquals(AiringState.NOT_AIRED, facts.airingOf(99))
        assertEquals(AiringState.NOT_AIRED, tv(lookup = null).facts.airingOf(1))
        assertEquals(setOf(1), facts.finishedAmong(listOf(1, 2, 3, 99)))
    }

    @Test
    fun `A41 the standing new episode notice is kept for the current profile and this subscription only`() = runTest {
        val a = tv(A)
        a.commands.subscribe(2, User)
        a.commands.subscribe(3, User)
        val mark = NewEpisodeMark(episodeIds = listOf(42), atMillis = 5)
        a.commands.setNewEpisodeMarks(mapOf(2 to mark, 9 to NewEpisodeMark(listOf(1), 1)))
        assertEquals(mapOf(2 to mark), a.reads.newEpisodeMarksFlow.first())
        val b = tv(B)
        assertEquals(emptyMap(), b.reads.newEpisodeMarksFlow.first())
        b.commands.setNewEpisodeMarks(mapOf(3 to NewEpisodeMark(listOf(31), 6)))
        assertEquals(setOf(3), b.reads.newEpisodeMarksFlow.first().keys)
        val a2 = tv(A)
        assertEquals(mapOf(2 to mark), a2.reads.newEpisodeMarksFlow.first())
        a2.commands.unsubscribe(2, User)
        now += 1000
        a2.commands.subscribe(2, User)
        assertEquals(emptyMap(), a2.reads.newEpisodeMarksFlow.first())
    }

    @Test
    fun `a show is watched as it is subscribed and unsubscribed`() = runTest {
        val tv = tv()
        assertNull(tv.reads.subscribedNow(2), "文件还没读进来")
        val subscribed = tv.reads.subscribedFlow(2)
        assertFalse(subscribed.first())
        tv.commands.subscribe(2, User)
        assertTrue(subscribed.first())
        assertEquals(true, tv.reads.subscribedNow(2))
        tv.commands.unsubscribe(2, User)
        assertFalse(subscribed.first())
    }

    private companion object {
        /** 用户档 */
        const val A = 1
        const val B = 2

        /** 2027-01-15 */
        const val START = 1_800_000_000_000L

        val FUTURE = PackedDate(2027, 10, 1)

        /** 开播两周、12 集: 连载中 */
        val AIRING = PackedDate(2027, 1, 1)

        /** 两年前开播、12 集: 播完了 */
        val FINISHED = PackedDate(2025, 1, 1)

        /** 本机时区: [START] (08:00 UTC) 是这个时区那天的 0 点 */
        val ZONE = TimeZone.of("UTC-08:00")
    }
}
