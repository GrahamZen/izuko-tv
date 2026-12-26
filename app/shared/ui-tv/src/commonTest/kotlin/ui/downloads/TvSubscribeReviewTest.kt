/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionInfo
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionInfoItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionItem
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_subscribe_download_none
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_line_started_episodes
import me.him188.ani.app.ui.lang.tv_subscribe_download_on
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_line_started_episodes_more
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_line_started_new_only
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_line_started_nothing
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_saved
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 逐部查看的推算 (TvSubscribeReview.kt) 与状态 ([TvSubscribeReviewState], 数据经假的 [TvSubscribeReviewSource]): 有哪几部、换到哪一部、存了以后去哪
 * (存过的留在弹窗里、换得回去、再存就是改它), 改了没存的留着, 「版本」一行是自动还是指定、下面写用的那一路, 一打开选哪一档, 「下载」一行下面那句.
 */
class TvSubscribeReviewTest {
    private fun work(id: Int) = TvSubscribeReviewWork(id)

    private val airing = TvSubscribeOptions(finished = false, hasAired = true)
    private val finished = TvSubscribeOptions(finished = true, hasAired = true)

    private val ani = testPicked("ANi 1080P", "bt")
    private val giri = testPicked("girigiri", "web")

    /** 版本列表里指定的那一个 */
    private val sub = VersionChoice.Pinned(testLineage("web", "Sub"), "Sub")

    private fun details(
        title: String,
        options: TvSubscribeOptions = airing,
        initial: TvDownloadPick = TvDownloadPick.Off,
        versions: TvSubscribeReviewVersions = TvSubscribeReviewVersions(VersionMode.AUTO, auto = ani),
    ) = TvSubscribeReviewDetails(title, TvSubscribeHeadline.Unknown, options, initial, versions)

    /** 连载中, 已播出而本机没有的是第 11、12 集 (都没看过) */
    private val withAired = TvSubscribeOptions(
        finished = false, hasAired = true,
        aired = listOf(11, 12).map { TvDownloadEpisode(1, it, "$it", "", watched = false, TvDownloadEpisodeState.NONE) },
    )

    // ---- 有哪几部

    @Test
    fun `without given subjects the dialog lists every work found in its order`() {
        val works = listOf(work(3), work(2), work(5))
        assertEquals(listOf(3, 2, 5), tvSubscribeReviewOrder(works, emptyList(), null), "连载中、已完结合成一条, 都列")
        assertEquals(listOf(3, 2, 5), tvSubscribeReviewOrder(works, emptyList(), 2), "从一部打开时也列全部, 停在它")
    }

    @Test
    fun `given subjects keep their order without the works no longer in the list`() {
        val works = listOf(work(1), work(2), work(3), work(4))
        assertEquals(listOf(3, 1), tvSubscribeReviewOrder(works, listOf(3, 9, 1, 3), null))
        assertEquals(listOf(4, 3, 1), tvSubscribeReviewOrder(works, listOf(3, 1), 4), "给了的里面没有起点时起点放最前")
        assertEquals(listOf(3, 1), tvSubscribeReviewOrder(works, listOf(3, 1), 1))
    }

    // ---- 换到哪一部

    @Test
    fun `left and right move to the neighbouring work and wrap around at the ends`() {
        val queue = TvSubscribeReviewQueue(listOf(1, 2, 3), current = 1)
        assertEquals(3, queue.stepped(forward = false).current, "最前面那一部按左到最后一部")
        assertEquals(1, queue.stepped(forward = false, held = true).current, "按住的连发到头停住")
        val second = queue.stepped(forward = true)
        assertEquals(2, second.current)
        assertEquals(3, second.stepped(true, held = true).current, "按住的连发接着换")
        assertEquals(1, second.stepped(true).stepped(true).current, "最后面那一部按右回到第一部")
        assertEquals(2, TvSubscribeReviewQueue(listOf(1, 2, 3), current = 2, gone = setOf(1)).stepped(true).stepped(true).current, "绕回去也跳过不在了的")
        assertEquals(2, TvSubscribeReviewQueue(listOf(1, 2, 3), current = 1, saved = setOf(2)).stepped(true).current, "存过的也换得回去")
        assertEquals(3, TvSubscribeReviewQueue(listOf(1, 2, 3), current = 1, gone = setOf(2)).stepped(true).current, "别处处理掉的跳过")
        assertNull(TvSubscribeReviewQueue(listOf(1, 2, 3), current = 3, gone = setOf(1, 2)).neighbor(forward = false))
        assertEquals(listOf(1, 3), TvSubscribeReviewQueue(listOf(1, 2, 3), current = 1, saved = setOf(3), gone = setOf(2)).present, "作品列表列存过的、不列不在了的")
    }

    @Test
    fun `saving moves to the next unsaved work and wraps to the front and closes when all are saved`() {
        val queue = TvSubscribeReviewQueue(listOf(1, 2, 3), current = 2)
        val afterSecond = queue.saved(2)!!
        assertEquals(3, afterSecond.current, "先往后找")
        assertEquals(listOf(1, 2, 3), afterSecond.present, "存过的留在圆点里, 照打开时的先后")
        val afterThird = afterSecond.saved(3)!!
        assertEquals(1, afterThird.current, "到底从头找")
        // 换回存过的那一部再存一次: 改它, 转到还没存的那一部
        val revisited = afterThird.stepped(forward = true)
        assertEquals(2, revisited.current)
        assertEquals(1, revisited.saved(2)!!.current)
        assertNull(afterThird.saved(1), "都存过了关掉")
    }

    @Test
    fun `the work list jumps to a work still there`() {
        val queue = TvSubscribeReviewQueue(listOf(1, 2, 3), current = 1, saved = setOf(2), gone = setOf(3))
        assertEquals(2, queue.jumped(2).current)
        assertEquals(1, queue.jumped(3).current, "不在了的跳不过去")
    }

    @Test
    fun `works gone elsewhere drop out and saved ones and the work being saved stay`() {
        val queue = TvSubscribeReviewQueue(listOf(1, 2, 3), current = 1)
        val withoutFirst = queue.withPresent(setOf(2, 3))!!
        assertEquals(2, withoutFirst.current, "看着的那一部不在了转到下一部")
        assertEquals(1, queue.withPresent(setOf(2, 3), saving = 1)!!.current, "正在存的那一部存完之前照样算在")
        assertEquals(1, withoutFirst.withPresent(setOf(1, 2, 3))!!.stepped(forward = false).current, "又回来了的回来")
        assertEquals(1, queue.copy(saved = setOf(1)).withPresent(setOf(2, 3))!!.current, "这一次存过的不算不在 (存了就不在「已查到版本」里了)")
        assertNull(queue.withPresent(emptySet()), "都不在了关掉")
    }

    // ---- 改了没存的、存一部

    @Test
    fun `A199 downloads follow local changes independently of the review queue`() = runTest {
        val source = FakeSource(listOf(work(1), work(2)))
        val state = TvSubscribeReviewState(listOf(1, 2), 1)
        state.onWorks(source.present.value.orEmpty())
        backgroundScope.launch { state.followDownloads(source) }
        val label = TvCountText("已有下载 %1\$d 集")
        source.downloaded.value = mapOf(1 to 3)
        testScheduler.runCurrent()
        assertEquals("连载中 · 已有下载 3 集", state.withDownloads(1, "连载中", label))
        assertEquals("已有下载 3 集", state.withDownloads(1, "", label))
        assertEquals("", state.withDownloads(2, "", label))

        source.downloaded.value = mapOf(2 to 1)
        testScheduler.runCurrent()
        assertEquals("连载中", state.withDownloads(1, "连载中", label))
        assertEquals("已保存 · 已有下载 1 集", state.withDownloads(2, "已保存", label))
        assertEquals(listOf(1, 2), state.queue.present)
    }

    private class FakeSource(works: List<TvSubscribeReviewWork>) : TvSubscribeReviewSource {
        override val downloaded = MutableStateFlow(emptyMap<Int, Int>())
        override val versions = MutableStateFlow(emptyMap<Int, TvSubscribeReviewVersions>())
        val present = MutableStateFlow<List<TvSubscribeReviewWork>?>(works)
        val saved = mutableListOf<Triple<Int, VersionChoice?, DownloadChoice?>>()

        var failing = false

        /** 存好以后重读一部时给的 (没设的读不出来, 照旧的) */
        var reread: (Int) -> TvSubscribeReviewDetails = { error("not used") }
        override val works: Flow<List<TvSubscribeReviewWork>?> get() = present
        override suspend fun detailsOf(subjectId: Int): TvSubscribeReviewDetails = reread(subjectId)
        override suspend fun save(subjectId: Int, version: VersionChoice?, download: DownloadChoice?) {
            if (failing) error("disk full")
            saved += Triple(subjectId, version, download)
            present.value = present.value.orEmpty().filter { it.subjectId != subjectId }
        }
    }

    /** 取消订阅不用确认时 (设置关着) 直接取消的那几部; [failing] 时取消不成 */
    private class UnsubscribingSource(works: List<TvSubscribeReviewWork>) : TvSubscribeReviewSource {
        val present = MutableStateFlow<List<TvSubscribeReviewWork>?>(works)
        val unsubscribed = mutableListOf<Int>()
        var failing = false
        override val works: Flow<List<TvSubscribeReviewWork>?> get() = present
        override suspend fun detailsOf(subjectId: Int): TvSubscribeReviewDetails = error("not used")
        override suspend fun save(subjectId: Int, version: VersionChoice?, download: DownloadChoice?) = Unit
        override fun confirmsUnsubscribe(): Boolean = false
        override suspend fun unsubscribe(subjectId: Int): Boolean {
            if (failing) return false
            unsubscribed += subjectId
            return true
        }
    }

    @Test
    fun `without the unsubscribe confirmation the work is unsubscribed at once and the next one shows`() = runTest {
        val source = UnsubscribingSource(listOf(work(1), work(2)))
        val state = TvSubscribeReviewState(listOf(1, 2), start = 1)
        state.details[1] = details("A")
        state.details[2] = details("B")
        val results = mutableListOf<Boolean>()
        // 取消不成: 留在这一部, 说暂时无法保存
        source.failing = true
        state.unsubscribeNow(this, source) { results += it }
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(false), results)
        assertEquals(1, state.queue.current)
        assertNull(state.unsubscribing)
        // 取消成了: 不开确认那一层, 这一部离开, 转到下一部
        source.failing = false
        state.unsubscribeNow(this, source) { results += it }
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(false, true), results)
        assertEquals(listOf(1), source.unsubscribed)
        assertNull(state.layer)
        assertEquals(2, state.queue.current)
    }

    @Test
    fun `choosing auto again after saving commits one re-pick and later saves leave the version alone`() = runTest {
        val source = FakeSource(listOf(work(1), work(2)))
        val state = TvSubscribeReviewState(listOf(1, 2), start = 1)
        state.details[1] = details("A")
        state.details[2] = details("B")
        source.reread = { state.details.getValue(it) }
        // 先原样存下 A (已是自动): 版本不动
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(Triple(1, null, null), source.saved.last())
        // 回到 A, 版本列表里主动选「按偏好自动选择」: 存的样子跟存下的一样, 但「保存」算改了, 按了交一次「自动」(照此刻的偏好重挑)
        state.onWorks(source.present.value!!)
        state.step(forward = false)
        assertEquals(1, state.queue.current)
        state.chooseVersion(VersionChoice.Auto)
        assertEquals(TvSubscribeReviewSaveState.CHANGED, state.saveStateOf(1))
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(Triple(1, VersionChoice.Auto, null), source.saved.last())
        assertEquals(2, source.saved.count { it.first == 1 }, "这一次重选交了一次")
        // 交过了消费掉: 再回来只改下载存, 版本照不动交, 不再带一次重挑
        state.step(forward = false)
        assertEquals(TvSubscribeReviewSaveState.SAVED, state.saveStateOf(1))
        state.chooseDownload(true)
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(null, source.saved.last().second)
        assertEquals(3, source.saved.count { it.first == 1 })
    }

    @Test
    fun `a pinned work switched back to auto reads as saved once read again and is not re-picked twice`() = runTest {
        val source = FakeSource(listOf(work(1), work(2)))
        val state = TvSubscribeReviewState(listOf(1, 2), start = 1)
        state.details[1] = details("A", versions = TvSubscribeReviewVersions(VersionMode.PINNED, pinned = ani))
        state.details[2] = details("B")
        // 存好后重读: 订阅已经是自动 (引擎照偏好挑了 ani)
        source.reread = { if (it == 1) details("A", versions = TvSubscribeReviewVersions(VersionMode.AUTO, auto = ani)) else state.details.getValue(it) }
        state.setVersion(VersionChoice.Auto)
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(Triple(1, VersionChoice.Auto, null), source.saved.last())
        // 重读回来: 写「已保存」, 版本行写自动挑的那一路
        state.onWorks(source.present.value!!)
        state.step(forward = false)
        assertEquals(1, state.queue.current)
        assertEquals(TvSubscribeReviewSaveState.SAVED, state.saveStateOf(1))
        val line = tvSubscribeReviewVersionLineOf(1, state.edits[1], state.details.getValue(1), state.previews, repick = 1 in state.repicks)
        assertEquals(TvSubscribeReviewVersionLine.Showing(TvSubscribeReviewRoute.Using(ani, pinned = false)), line)
        // 再按保存: 不再交一次「自动」
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(1, source.saved.count { it.first == 1 })
    }

    @Test
    fun `a saved work shows the version picked after it left the review queue`() = runTest {
        val source = FakeSource(listOf(work(1), work(2)))
        val state = TvSubscribeReviewState(listOf(1, 2), start = 1)
        state.details[1] = details("A", versions = TvSubscribeReviewVersions(VersionMode.AUTO, auto = giri))
        state.details[2] = details("B")
        backgroundScope.launch { state.followVersions(source) }
        // 存好后重读时自动还没重挑完, 读到的还是原来那一路
        source.reread = { state.details.getValue(it) }
        state.chooseDownload(true)
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        state.onWorks(source.present.value!!)
        source.versions.value = mapOf(1 to TvSubscribeReviewVersions(VersionMode.AUTO, auto = ani))
        testScheduler.runCurrent()
        state.step(forward = false)
        assertEquals(1, state.queue.current)
        assertEquals(ani, state.details.getValue(1).versions.auto)
        assertEquals(TvSubscribeReviewSaveState.SAVED, state.saveStateOf(1))
    }

    @Test
    fun `each explicit re-pick is committed exactly once across switching works and edits`() = runTest {
        val source = FakeSource(listOf(work(1), work(2)))
        val state = TvSubscribeReviewState(listOf(1, 2), start = 1)
        state.details[1] = details("A")
        state.details[2] = details("B")
        source.reread = { state.details.getValue(it) }
        fun autoCommits(subjectId: Int) = source.saved.count { it.first == subjectId && it.second == VersionChoice.Auto }
        // A 主动重选, 换到 B 也主动重选, 来回切: 还没存的重选都留着
        state.chooseVersion(VersionChoice.Auto)
        state.step(forward = true)
        state.chooseVersion(VersionChoice.Auto)
        state.step(forward = false)
        state.step(forward = true)
        assertEquals(setOf(1, 2), state.repicks.toSet())
        // 存 B: B 交一次; 之后改下载再存 B 不再带重挑
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(1, autoCommits(2))
        state.onWorks(source.present.value!!)
        assertEquals(1, state.queue.current, "存完转到还没存的 A")
        // A 改了下载 (换一套偏好), 再重按一次自动: 存的时候只交一次
        state.chooseDownload(true)
        state.chooseVersion(VersionChoice.Auto)
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(1, autoCommits(1))
        // 回到 B 只改下载存: B 的重选不再交
        state.step(forward = true)
        state.chooseDownload(true)
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(1, autoCommits(2))
        assertEquals(1, autoCommits(1))
        assertTrue(state.repicks.isEmpty())
    }

    @Test
    fun `unsaved edits stay when switching works and saving stores only the current one`() = runTest {
        val source = FakeSource(listOf(work(1), work(2)))
        val state = TvSubscribeReviewState(listOf(1, 2), start = 1)
        state.details[1] = details("A", withAired, initial = TvDownloadPick(on = true), versions = TvSubscribeReviewVersions(VersionMode.AUTO, auto = ani))
        state.details[2] = details("B")
        // 勾选弹窗里去掉第 11 集: 已播出要下的只有第 12 集
        state.pick(setOf(12))
        // 版本列表里选了别的版本
        state.chooseVersion(sub)
        state.step(forward = true)
        state.step(forward = false)
        assertEquals(TvSubscribeReviewEdit(sub, TvDownloadPick(on = true, chosen = setOf(12))), state.edits[1])
        state.step(forward = true)
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(Triple(2, null, null)), source.saved.toList(), "只存看着的这一部; 没动「版本」一行的版本不动, 没改的下载不交")
        assertEquals(1, state.queue.current, "存完转到还没存的那一部")
        assertEquals(TvSubscribeReviewEdit(download = TvDownloadPick.Off), state.edits[2], "记下存下的样子, 换回来照它显示")
        state.onWorks(source.present.value!!)
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(Triple(1, sub, DownloadChoice.Auto(chosen = emptySet(), unchosen = setOf(11))), source.saved.last(), "下载只交去掉勾的第 11 集")
        assertTrue(state.finished, "都存过了关掉")
        assertEquals(2, state.queue.saved.size)
    }

    @Test
    fun `after saving the episode choices are read again and turning download back on hands over the full selection`() = runTest {
        val source = FakeSource(listOf(work(1), work(2)))
        val state = TvSubscribeReviewState(listOf(1, 2), start = 1)
        // 开着下载, 此刻会下的为空 (看完了的用户档打开下载时没勾旧集); 这个用户档第 11、12 集都没看过
        val opened = details("A", withAired.copy(planned = emptySet()), initial = TvDownloadPick(on = true))
        state.details[1] = opened
        state.details[2] = details("B")
        // 关掉下载存下: 存好后照订阅此刻的重读 (关着时一打开勾的: 没看过的都勾)
        source.reread = { opened.copy(options = withAired.copy(planned = setOf(11, 12)), initialDownload = TvDownloadPick.Off) }
        state.chooseDownload(false)
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(DownloadChoice.Off, source.saved.last().third)
        assertEquals(setOf(11, 12), state.details.getValue(1).options.planned, "存好后重读了选集表")
        // 回到这一部, 再打开下载、只勾第 11 集: 没勾的第 12 集也交上去, 不由订阅照这个用户档没看过的补
        state.onWorks(source.present.value!!)
        state.step(forward = false)
        state.chooseDownload(true)
        state.pick(setOf(11))
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(Triple(1, null, DownloadChoice.Auto(chosen = setOf(11), unchosen = setOf(12))), source.saved.last())
    }

    @Test
    fun `a saved work stays in the dialog and saving it again changes it`() = runTest {
        val source = FakeSource(listOf(work(1), work(2)))
        val state = TvSubscribeReviewState(listOf(1, 2), start = 1)
        state.details[1] = details("A", initial = TvDownloadPick(on = true))
        state.details[2] = details("B")
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        state.onWorks(source.present.value!!)
        assertEquals(2, state.queue.current)
        // 按左回到存过的那一部: 还在, 照存下的样子
        state.step(forward = false)
        assertEquals(1, state.queue.current)
        assertTrue(1 in state.queue.saved)
        assertEquals(TvDownloadPick(on = true), tvSubscribeReviewDownloadOf(state.edits[1], state.details.getValue(1)))
        // 改成不下载再存: 存的是改过的, 还没关 (第二部没存)
        state.chooseDownload(false)
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(Triple(1, null, DownloadChoice.Off), source.saved.last(), "跟存下的 (自动下载) 比改成了不下载")
        assertEquals(2, state.queue.current)
        assertFalse(state.finished)
        assertEquals(1, state.queue.saved.size, "同一部存两次算一部")
    }

    @Test
    fun `unsubscribing a work in the dialog drops it and moves on and the last one closes the dialog`() = runTest {
        val source = FakeSource(listOf(work(1), work(2), work(3)))
        val state = TvSubscribeReviewState(listOf(1, 2, 3), start = 1)
        state.details[1] = details("A", initial = TvDownloadPick(on = true))
        state.details[2] = details("B")
        state.details[3] = details("C")
        // 存过第一部, 再回到它取消订阅: 存过的也去掉, 不再算存过
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        state.step(forward = false)
        state.open(TvSubscribeReviewLayer.UNSUBSCRIBE)
        assertEquals(TvSubscribeReviewLayer.UNSUBSCRIBE, state.layer)
        state.unsubscribed(1)
        assertNull(state.layer)
        assertEquals(listOf(2, 3), state.queue.present)
        assertEquals(2, state.queue.current, "转到它后面那一部")
        assertEquals(0, state.queue.saved.size)
        // 「已查到版本」还没跟上 (还列着它) 时也不回来
        state.onWorks(listOf(work(1), work(2), work(3)))
        assertEquals(listOf(2, 3), state.queue.present)
        // 返回 (不取消): 回到这一部, 焦点落回「取消订阅」
        state.open(TvSubscribeReviewLayer.UNSUBSCRIBE)
        state.back()
        assertEquals(TV_SUBSCRIBE_REVIEW_UNSUBSCRIBE, state.landingTarget)
        assertEquals(2, state.queue.current)
        // 关掉了再确认不算 (只认开着的那一层定下的那一部)
        state.unsubscribed(2)
        assertEquals(listOf(2, 3), state.queue.present)
        state.open(TvSubscribeReviewLayer.UNSUBSCRIBE)
        state.unsubscribed(2)
        assertFalse(state.finished)
        state.open(TvSubscribeReviewLayer.UNSUBSCRIBE)
        state.unsubscribed(3)
        assertTrue(state.finished, "一部都不剩了关掉")
    }

    @Test
    fun `the unsubscribe layer keeps the work it was opened for after confirming`() = runTest {
        val state = TvSubscribeReviewState(listOf(1, 2), start = 1)
        state.details[1] = details("A")
        state.details[2] = details("B")
        state.open(TvSubscribeReviewLayer.UNSUBSCRIBE)
        assertEquals(TvSubscribeReviewUnsubscribeTarget(1, "A"), state.unsubscribing, "opening it fixes the work and its name")
        state.unsubscribed(1)
        assertEquals(2, state.queue.current, "the queue moves to the next work")
        assertNull(state.unsubscribing)
        // 撤窗口的那几帧里再按一下确定: 照的还是第一部, 不碰第二部
        state.unsubscribed(1)
        state.unsubscribed(2)
        assertEquals(listOf(2), state.queue.present, "only the work the layer was opened for is dropped")
        assertFalse(state.finished)
    }

    @Test
    fun `the save button tells saved and changed works apart and a saved one moves on without writing`() = runTest {
        val source = FakeSource(listOf(work(1), work(2), work(3)))
        val state = TvSubscribeReviewState(listOf(1, 2, 3), start = 1)
        state.details[1] = details("A", initial = TvDownloadPick(on = true))
        state.details[2] = details("B")
        state.details[3] = details("C")
        assertEquals(TvSubscribeReviewSaveState.UNSAVED, state.saveStateOf(1))
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        state.onWorks(source.present.value!!)
        state.step(forward = false)
        assertEquals(1, state.queue.current)
        assertEquals(TvSubscribeReviewSaveState.SAVED, state.saveStateOf(1), "存过、没改: 已保存")
        // 按「已保存」: 不写, 转到下一部还没存的
        val writes = source.saved.size
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(writes, source.saved.size)
        assertEquals(2, state.queue.current)
        // 回去改成不下载: 保存修改; 改回下载又是已保存
        state.step(forward = false)
        state.chooseDownload(false)
        assertEquals(TvSubscribeReviewSaveState.CHANGED, state.saveStateOf(1))
        state.chooseDownload(true)
        assertEquals(TvSubscribeReviewSaveState.SAVED, state.saveStateOf(1))
        state.setVersion(sub)
        assertEquals(TvSubscribeReviewSaveState.CHANGED, state.saveStateOf(1), "改了版本也算改过")
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(Triple(1, sub, null), source.saved.last(), "保存修改照常存; 只改了版本, 下载不交")
        assertEquals(TvSubscribeReviewSaveState.SAVED, state.saveStateOf(1))
        // 还没有版本、选着「找到后再问我」存的 (什么都没写) 也算已保存
        state.details[3] = details("C", versions = TvSubscribeReviewVersions(VersionMode.AUTO, miss = VersionMiss(1, waiting = true)))
        state.stepTo(2)
        state.save(this, source) {}
        testScheduler.advanceUntilIdle()
        assertEquals(TvSubscribeReviewSaveState.SAVED, state.saveStateOf(3))
    }

    @Test
    fun `a failed save stays on the work and reports it`() = runTest {
        val source = FakeSource(listOf(work(1), work(2))).apply { failing = true }
        val state = TvSubscribeReviewState(listOf(1, 2), start = 1)
        state.details[1] = details("A")
        var failed = 0
        state.save(this, source) { failed++ }
        testScheduler.advanceUntilIdle()
        assertEquals(1, failed)
        assertEquals(1, state.queue.current)
        assertNull(state.saving)
        assertEquals(0, state.queue.saved.size)
    }

    // ---- 一打开那一档

    @Test
    fun `a review line writes the download and how many aired episodes it takes`() {
        fun text(download: Boolean = true, finished: Boolean = false, episodes: Int?) = tvSubscribeReviewDownloadText(download, finished, episodes)
        assertEquals(TvSubscribeReviewDownloadText(Lang.settings_subscribe_download_none), text(download = false, episodes = 3))
        // 读不出集数: 只写自动下载
        assertEquals(TvSubscribeReviewDownloadText(Lang.tv_subscribe_download_on), text(episodes = null))
        // 已完结: 下几集, 一集都不用下的写没有要下载的; 连载中: 下几集及新剧集, 一集都不用下的写仅下载新剧集
        assertEquals(TvSubscribeReviewDownloadText(Lang.tv_notice_subscribe_review_line_started_episodes, 13), text(finished = true, episodes = 13))
        assertEquals(TvSubscribeReviewDownloadText(Lang.tv_notice_subscribe_review_line_started_nothing), text(finished = true, episodes = 0))
        assertEquals(TvSubscribeReviewDownloadText(Lang.tv_notice_subscribe_review_line_started_episodes_more, 3), text(episodes = 3))
        assertEquals(TvSubscribeReviewDownloadText(Lang.tv_notice_subscribe_review_line_started_new_only), text(episodes = 0))
    }

    @Test
    fun `the notice lists works in the order their versions were found`() {
        fun item(id: Int, at: Long) = TvSubscribeReviewItem(id, "t$id", finished = false, foundAtMillis = at, mode = VersionMode.AUTO, version = ani, download = false)
        assertEquals(listOf(1, 2, 3), tvSubscribeReviewOrdered(listOf(item(3, 20), item(2, 10), item(1, 10))).map { it.subjectId }, "早的在前, 一样的按作品 id")
    }

    // ---- 「版本」一行

    @Test
    fun `the version row keeps the current version and changing the download does not touch it`() {
        val auto = details("A", initial = TvDownloadPick(on = true), versions = TvSubscribeReviewVersions(VersionMode.AUTO, auto = ani))
        assertEquals(VersionChoice.Auto, tvSubscribeReviewVersionChoiceOf(null, auto), "一打开照此刻的版本")
        val none = TvSubscribeReviewEdit(download = TvDownloadPick.Off)
        assertEquals(VersionChoice.Auto, tvSubscribeReviewVersionChoiceOf(none, auto), "改下载不动版本")
        val pinned = details("A", versions = TvSubscribeReviewVersions(VersionMode.PINNED, auto = ani, pinned = giri))
        assertEquals(VersionChoice.Pinned(giri.lineage, "girigiri"), tvSubscribeReviewVersionChoiceOf(none, pinned))
        assertEquals(VersionChoice.Auto, tvSubscribeReviewVersionChoiceOf(none.copy(version = VersionChoice.Auto), pinned), "「改回自动」照点的")
        // 指定了却没记着是哪个的照自动
        assertEquals(VersionChoice.Auto, tvSubscribeReviewVersionChoiceOf(null, details("A", versions = TvSubscribeReviewVersions(VersionMode.PINNED, auto = ani))))
    }

    @Test
    fun `the route line writes the version each choice uses`() {
        val versions = TvSubscribeReviewVersions(VersionMode.AUTO, auto = ani)
        assertEquals(TvSubscribeReviewRoute.Using(ani, pinned = false), tvSubscribeReviewRouteOf(VersionChoice.Auto, versions))
        val miss = VersionMiss(atMillis = 1, found = listOf("720P", "720P"))
        val missing = TvSubscribeReviewVersions(VersionMode.AUTO, miss = miss)
        assertEquals(TvSubscribeReviewRoute.Missing(miss), tvSubscribeReviewRouteOf(VersionChoice.Auto, missing))
        assertEquals(TvSubscribeReviewRoute.Using(PickedVersion(sub.lineage, "Sub"), pinned = true), tvSubscribeReviewRouteOf(sub, missing))
    }

    @Test
    fun `version names drop the title and write the kind when known`() {
        assertEquals("ANi 1080P", tvSubscribeReviewVersionName(null, "葬送的芙莉莲 ANi 1080P", listOf("葬送的芙莉莲")) { "BT" })
        assertEquals("BT · ANi 1080P", tvSubscribeReviewVersionName(ani.kind, "葬送的芙莉莲 ANi 1080P", listOf("葬送的芙莉莲")) { "BT" })
    }

    @Test
    fun `tapping a dot moves to that work and keeps the focus target`() {
        val state = TvSubscribeReviewState(listOf(1, 2, 3), start = 1)
        state.onWorks(listOf(work(1), work(3)))
        val token = state.landing
        state.stepTo(1)
        assertEquals(3, state.queue.current, "点的是圆点里的第 2 个 (不在了的那部不占点)")
        assertEquals(token + 1, state.landing)
        state.stepTo(1)
        assertEquals(token + 1, state.landing, "点当前那个不换")
        state.stepTo(5)
        assertEquals(3, state.queue.current, "没有那个点不动")
    }

    @Test
    fun `switching works lands on the same control and holding stops at the ends`() {
        val state = TvSubscribeReviewState(listOf(1, 2, 3), start = 1)
        assertEquals(TV_SUBSCRIBE_REVIEW_SAVE, state.landingTarget, "一打开落「保存」")
        state.focused = TV_SUBSCRIBE_CHIP_DOWNLOAD_ON
        val token = state.landing
        state.step(forward = false, held = true)
        assertEquals(1, state.queue.current, "按住的连发在第一部往前不动")
        assertEquals(token, state.landing, "没换就不挪焦点")
        state.step(forward = true)
        assertEquals(2, state.queue.current)
        assertEquals(TV_SUBSCRIBE_CHIP_DOWNLOAD_ON, state.landingTarget, "落回换之前那一颗")
        assertEquals(token + 1, state.landing)
        state.step(forward = true, held = true)
        state.step(forward = true, held = true)
        assertEquals(3, state.queue.current, "按住的连发到最后一部停住")
        state.step(forward = true)
        assertEquals(1, state.queue.current, "新按下的从最后一部回到第一部")
        state.step(forward = true)
        state.details[2] = details("B")
        state.open(TvSubscribeReviewLayer.LIST)
        state.back()
        assertEquals(TV_SUBSCRIBE_REVIEW_LIST, state.landingTarget, "列表关掉落回「N 部作品 ›」")
    }

    // ---- 「下载」一行下面那句

    @Test
    fun `the download caption describes the focused chip or else the selected one`() {
        val row = TvNativeOptionItem.Row(
            "row-download", "Download",
            listOf(TvNativeChip("download-off", "Off", selected = true), TvNativeChip("download-on", "On")),
            info = TvNativeOptionInfo(listOf(TvNativeOptionInfoItem("Off", "no download"), TvNativeOptionInfoItem("On", "unwatched ones")), 0, "note"),
        )
        assertEquals("no download", tvSubscribeReviewDownloadCaption(row, null))
        assertEquals("unwatched ones", tvSubscribeReviewDownloadCaption(row, "download-on"))
        assertEquals("no download", tvSubscribeReviewDownloadCaption(row, "review-save"), "焦点不在这一行时写选着的")
        assertEquals("note", tvSubscribeReviewDownloadCaption(row.copy(info = TvNativeOptionInfo(text = "note")), null))
        assertEquals("", tvSubscribeReviewDownloadCaption(row.copy(info = null), null))
    }

    @Test
    fun `an untouched version row saves no version`() {
        val work = details("A")
        assertNull(tvSubscribeReviewChoiceOf(null, work).first, "没动「版本」一行: 版本不动")
        assertFalse(tvSubscribeReviewChoiceOf(null, work).second.on, "一打开不下载")
        assertEquals(VersionChoice.Auto, tvSubscribeReviewChoiceOf(TvSubscribeReviewEdit(version = VersionChoice.Auto), work).first)
    }

    // ---- 「下载」一行与底下那一勾

    @Test
    fun `turning download off keeps the picked episodes for when it is turned back on but saves none`() {
        val state = TvSubscribeReviewState(listOf(1), start = 1)
        state.details[1] = details("A", withAired, initial = TvDownloadPick(on = true, chosen = setOf(12)))
        state.chooseDownload(false)
        assertEquals(TvDownloadPick(on = false, chosen = setOf(12)), state.edits[1]?.download)
        assertEquals(TvDownloadPick.Off, tvSubscribeReviewChoiceOf(state.edits[1], state.details.getValue(1)).second, "不下载的不带勾着的集")
        state.chooseDownload(true)
        assertEquals(TvDownloadPick(on = true, chosen = setOf(12)), tvSubscribeReviewChoiceOf(state.edits[1], state.details.getValue(1)).second)
    }

}
