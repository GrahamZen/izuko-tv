/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class TvRemoteNoticesTest {
    private class FakeApi : TvRemoteNoticesApi {
        var list: List<TvRemoteNotice>? = emptyList()
        var user: String? = "u1"
        var reads = 0
        val marks = mutableListOf<Pair<List<String>, Boolean>>()
        val markedOn = mutableListOf<String>()

        /** 不为空时读列表要等它 */
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun list(root: String): TvRemoteNoticeList? {
            reads++
            val answer = list?.let { TvRemoteNoticeList(user, it) }
            gate?.await()
            return answer
        }

        override suspend fun mark(root: String, keys: Collection<String>, read: Boolean) {
            marks += keys.toList() to read
            markedOn += root
        }

        override suspend fun open(root: String, key: String): TvRemoteResult = TvRemoteResult.Rejected("$root $key")

        override suspend fun act(root: String, key: String, label: String): TvRemoteResult = TvRemoteResult.Rejected("$root $key $label")
    }

    private val api = FakeApi()
    private val root = MutableStateFlow<String?>("tv1")
    private val polled = MutableSharedFlow<TvAppState>(extraBufferCapacity = 1)
    private val otherUser = MutableStateFlow<Boolean?>(false)

    private var askUser: () -> Unit = {}

    private fun TestScope.notices() = TvRemoteNotices(root, polled, otherUser, api, backgroundScope, askUser = { askUser() }).also { runCurrent() }

    /** 电视的列表换成 [list], 手机轮询到标记 [marker] */
    private fun TestScope.poll(marker: String, vararg list: TvRemoteNotice, user: String = "u1") {
        api.list = list.toList()
        polled.tryEmit(TvAppState(false, false, false, false, false, false, noticesMarker = marker, user = user))
        runCurrent()
    }

    private fun notice(key: String, at: Long = 1, kind: String = "subscription.attention", seen: Boolean = false, bubbles: Boolean = true) =
        TvRemoteNotice(key = key, kind = kind, title = key, atMillis = at, seen = seen, bubbles = bubbles)

    private fun TvRemoteNotices.keys() = items.value?.map { it.key }

    @Test
    fun `the list is read again only when the marker changes`() = runTest {
        val notices = notices()
        assertNull(notices.items.value)
        poll("1", notice("a"))
        poll("1", notice("a"), notice("b"))
        assertEquals(1, api.reads)
        assertEquals(listOf("a"), notices.keys())
        poll("2", notice("a", at = 1), notice("b", at = 2))
        assertEquals(listOf("b", "a"), notices.keys())
    }

    @Test
    fun `a list that could not be read is asked for again`() = runTest {
        val notices = notices()
        api.list = null
        polled.tryEmit(TvAppState(false, false, false, false, false, false, noticesMarker = "1"))
        runCurrent()
        assertNull(notices.items.value)
        poll("1", notice("a"))
        assertEquals(listOf("a"), notices.keys())
    }

    @Test
    fun `only notices the phone does not post itself are counted`() = runTest {
        val notices = notices()
        poll("1", notice("a"), notice("b", kind = "subscription.newEpisode"), notice("c", seen = true), notice("d", kind = "app.update"))
        assertEquals(2, notices.unseenCount.value)
        assertEquals(4, notices.items.value?.size)
    }

    @Test
    fun `notices already there when the phone connects do not pop up`() = runTest {
        val notices = notices()
        poll("1", notice("a"))
        assertTrue(notices.arrivals.value.isEmpty())
        poll("2", notice("a"), notice("b"), notice("c", kind = "subscription.newEpisode"), notice("d", bubbles = false))
        assertEquals(listOf("b"), notices.arrivals.value.map { it.key })
        // 同一条时间变晚了算新的
        notices.dismissArrivals()
        runCurrent()
        assertTrue(notices.arrivals.value.isEmpty())
        poll("3", notice("a", at = 5), notice("b"))
        assertEquals(listOf("a"), notices.arrivals.value.map { it.key })
    }

    private fun readyNotice(key: String, seen: Boolean = false) =
        notice(key, kind = "subscription.newEpisode", seen = seen).copy(ready = TvReadyEpisodes(1, listOf(8), listOf("8")))

    @Test
    fun `an episode downloaded on the tv pops up but is not counted`() = runTest {
        val notices = notices()
        poll("1", notice("a", kind = "subscription.newEpisode"))
        assertEquals(emptyList(), notices.ready.value)
        // 之前还没下好的那条, 下好了才弹
        poll("2", readyNotice("a"))
        assertEquals(listOf("a"), notices.arrivals.value.map { it.key })
        assertEquals(listOf("a"), notices.ready.value?.map { it.key })
        assertEquals(0, notices.unseenCount.value)
    }

    @Test
    fun `reading in the background needs no polling and brings back the downloaded episodes`() = runTest {
        val notices = notices()
        api.list = listOf(notice("a"), readyNotice("b"))
        assertEquals(listOf("b"), notices.refresh()?.map { it.key })
        runCurrent()
        assertEquals(setOf("a", "b"), notices.keys()?.toSet())
        assertTrue(notices.arrivals.value.isEmpty())
        api.list = null
        assertNull(notices.refresh())
        root.value = null
        runCurrent()
        assertNull(notices.refresh())
    }

    @Test
    fun `reading in the background asks at once who is on the TV when that is not known yet`() = runTest {
        // 电视关着时连上的: 同步那边在等下一次重试, 还不知道电视上是谁
        otherUser.value = null
        var asked = 0
        askUser = {
            asked++
            otherUser.value = false
        }
        val notices = notices()
        api.list = listOf(readyNotice("a"))
        assertEquals(listOf("a"), notices.refresh()?.map { it.key })
        assertEquals(1, asked)
        // 知道了就不再问
        assertEquals(listOf("a"), notices.refresh()?.map { it.key })
        assertEquals(1, asked)
    }

    @Test
    fun `a sync that stopped because the TV was unreachable is tried early but not over and over`() {
        val time = TestTimeSource()
        val retry = TvSyncEarlyRetry(time)
        val unreachable = TvSyncStatus.Failed(TvSyncFailure.UNREACHABLE)
        assertFalse(retry.take(TvSyncStatus.Idle))
        assertFalse(retry.take(TvSyncStatus.Running))
        assertFalse(retry.take(TvSyncStatus.Done(1)))
        assertFalse(retry.take(TvSyncStatus.Failed(TvSyncFailure.MISMATCH)))
        assertTrue(retry.take(unreachable))
        time += 59.seconds
        assertFalse(retry.take(unreachable))
        time += 1.seconds
        assertTrue(retry.take(unreachable))
    }

    @Test
    fun `reading in the background leaves the notices of another user alone`() = runTest {
        val notices = notices()
        poll("1", notice("a"))
        // 电视上换了用户, 没有界面在轮询时只有回包里看得出来
        api.user = "u2"
        api.list = listOf(readyNotice("b"))
        assertNull(notices.refresh())
        assertEquals(listOf("a"), notices.keys())
        api.user = "u1"
        otherUser.value = true
        runCurrent()
        assertNull(notices.refresh())
        otherUser.value = null
        runCurrent()
        assertNull(notices.refresh())
        otherUser.value = false
        runCurrent()
        assertEquals(listOf("b"), notices.refresh()?.map { it.key })
    }

    @Test
    fun `seeing the list clears the number and the popup and tells the tv once`() = runTest {
        val notices = notices()
        poll("1")
        poll("2", notice("a"), notice("b"))
        assertEquals(2, notices.unseenCount.value)
        notices.markSeen()
        runCurrent()
        assertEquals(0, notices.unseenCount.value)
        assertTrue(notices.arrivals.value.isEmpty())
        assertFalse(notices.items.value!!.any { it.read })
        notices.markSeen()
        runCurrent()
        assertEquals(listOf(listOf("a", "b") to false), api.marks)
        // 电视还没记上时读到的照样算看过
        poll("3", notice("a"), notice("b"))
        assertEquals(0, notices.unseenCount.value)
    }

    @Test
    fun `reading one notice marks it read on the tv`() = runTest {
        val notices = notices()
        poll("1", notice("a"), notice("b"))
        notices.markRead("a")
        notices.markRead("a")
        runCurrent()
        assertEquals(listOf(listOf("a") to true), api.marks)
        assertEquals(mapOf("a" to true, "b" to false), notices.items.value!!.associate { it.key to it.read })
        assertEquals(1, notices.unseenCount.value)
    }

    @Test
    fun `another user on the tv is neither counted nor shown as a popup`() = runTest {
        val notices = notices()
        poll("1")
        poll("2", notice("a"))
        otherUser.value = true
        runCurrent()
        assertEquals(0, notices.unseenCount.value)
        assertTrue(notices.arrivals.value.isEmpty())
        assertEquals(listOf("a"), notices.keys())
        notices.markSeen()
        notices.markRead("a")
        runCurrent()
        assertTrue(api.marks.isEmpty())
    }

    @Test
    fun `nothing is counted or told before it is known who is on the tv`() = runTest {
        otherUser.value = null
        val notices = notices()
        poll("1", notice("a"))
        poll("2", notice("a"), notice("b"))
        assertEquals(listOf("a", "b"), notices.keys())
        assertEquals(0, notices.unseenCount.value)
        assertTrue(notices.arrivals.value.isEmpty())
        // 问清了是同一个人: 照常记数字、弹新来的
        otherUser.value = false
        runCurrent()
        assertEquals(2, notices.unseenCount.value)
        assertEquals(listOf("b"), notices.arrivals.value.map { it.key })
    }

    @Test
    fun `what was seen before knowing who is on the tv is told only when it is the same user`() = runTest {
        otherUser.value = null
        val notices = notices()
        poll("1", notice("a"))
        notices.markSeen()
        notices.markRead("a")
        runCurrent()
        assertTrue(api.marks.isEmpty())
        otherUser.value = false
        runCurrent()
        assertEquals(listOf(listOf("a") to false, listOf("a") to true), api.marks)
        assertEquals(0, notices.unseenCount.value)

        // 换到的一台上是别的用户: 一条也不标, 也不当成看过
        api.marks.clear()
        otherUser.value = null
        root.value = "tv2"
        runCurrent()
        poll("1", notice("c"))
        notices.markSeen()
        otherUser.value = true
        runCurrent()
        assertTrue(api.marks.isEmpty())
        assertFalse(notices.items.value!!.single().seen)
    }

    @Test
    fun `marks go to the tv they were made on and are dropped when it is switched before the answer`() = runTest {
        val notices = notices()
        poll("1", notice("a"))
        notices.markSeen()
        runCurrent()
        otherUser.value = null
        root.value = "tv2"
        runCurrent()
        poll("1", notice("b"))
        notices.markSeen()
        runCurrent()
        root.value = "tv3"
        runCurrent()
        otherUser.value = false
        runCurrent()
        assertEquals(listOf("tv1"), api.markedOn)
        poll("1", notice("c"))
        notices.markSeen()
        runCurrent()
        assertEquals(listOf("tv1", "tv3"), api.markedOn)
        assertEquals(listOf("c") to false, api.marks.last())
    }

    @Test
    fun `an answer from the previous tv that comes late is not shown`() = runTest {
        val notices = notices()
        val gate = CompletableDeferred<Unit>()
        api.gate = gate
        poll("1", notice("a"))
        root.value = "tv2"
        runCurrent()
        api.gate = null
        gate.complete(Unit)
        runCurrent()
        assertNull(notices.items.value)
        poll("1", notice("b"))
        assertEquals(listOf("b"), notices.keys())
    }

    @Test
    fun `popups waiting on the previous tv are gone after switching and do not come back`() = runTest {
        val notices = notices()
        poll("1")
        poll("2", notice("a"))
        assertEquals(1, notices.arrivals.value.size)
        root.value = "tv2"
        runCurrent()
        assertTrue(notices.arrivals.value.isEmpty())
        poll("1", notice("b"))
        root.value = "tv1"
        runCurrent()
        poll("2", notice("a"))
        assertEquals(listOf("a"), notices.keys())
        assertEquals(1, notices.unseenCount.value)
        assertTrue(notices.arrivals.value.isEmpty())
    }

    @Test
    fun `who is on the tv is known from how the last sync went`() {
        fun after(reason: TvSyncFailure, before: Boolean?) = otherUserAfter(TvSyncStatus.Failed(reason), before)
        assertEquals(false, otherUserAfter(TvSyncStatus.Done(1), before = true))
        assertEquals(true, after(TvSyncFailure.MISMATCH, before = false))
        assertEquals(false, after(TvSyncFailure.OUTDATED, before = null))
        assertEquals(false, after(TvSyncFailure.TV_SIGNED_OUT, before = null))
        // 连不上时问不出来: 照之前问到的
        assertNull(after(TvSyncFailure.UNREACHABLE, before = null))
        assertEquals(true, after(TvSyncFailure.UNREACHABLE, before = true))
        assertEquals(true, after(TvSyncFailure.ERROR, before = true))
        assertEquals(false, after(TvSyncFailure.ERROR, before = null))
    }

    @Test
    fun `switching tvs starts over`() = runTest {
        val notices = notices()
        poll("1", notice("a"))
        root.value = "tv2"
        runCurrent()
        assertNull(notices.items.value)
        // 另一台碰巧是同一个标记: 照样读, 已有的不弹
        poll("1", notice("b"))
        assertEquals(listOf("b"), notices.keys())
        assertTrue(notices.arrivals.value.isEmpty())
        assertEquals("tv2 b", (notices.openOnTv("b") as TvRemoteResult.Rejected).message)
        root.value = null
        runCurrent()
        assertNull(notices.items.value)
        assertNull(notices.openOnTv("b"))
    }

    @Test
    fun `switching the user on the tv starts over`() = runTest {
        val notices = notices()
        poll("1", notice("a"))
        poll("2", notice("b"), user = "u2")
        assertEquals(listOf("b"), notices.keys())
        assertTrue(notices.arrivals.value.isEmpty())
        poll("3", notice("b"), notice("c"), user = "u2")
        assertEquals(listOf("c"), notices.arrivals.value.map { it.key })
    }

    @Test
    fun `the tv answer is parsed`() {
        val json = """
            {"items":[
              {"key":"subscription.paused:LOW_SPACE","text":"Paused","sub":"Not enough space","at":5,"fresh":true,"pending":true,"href":"#cache","tv":true,
               "kind":"subscription.paused","cat":"Download","seen":true,"bubble":false,"subject":"TV","sid":7,"cover":["api/img?u=1","https://example.com/2"],"blur":true,
               "body":[{"t":"One"},{"t":"Two","h":"Title","b":true,"c":"Error"}],"link":{"t":"Open","u":"https://example.com"}},
              {"key":"app.update:4.0","text":"Update","at":1,"fresh":false,"pending":true,"tv":false,"kind":"app.update","cat":"Update","seen":true,"acts":[]},
              {"text":"no key"}
            ]}
        """.trimIndent()
        val (first, second) = TvRemoteNotice.parseList(Json.parseToJsonElement(json).jsonObject) { if ("://" in it) it else "http://tv/$it" }
        assertEquals("Download", first.category)
        assertTrue(first.seen && !first.read && first.pending && first.blurCover && !first.bubbles)
        assertEquals("cache", first.consoleHref)
        assertEquals(7, first.coverSubjectId)
        assertEquals(listOf("http://tv/api/img?u=1", "https://example.com/2"), first.covers)
        assertEquals(
            listOf(TvRemoteNoticeParagraph("One"), TvRemoteNoticeParagraph("Two", title = "Title", bullet = true, tone = "Error")),
            first.body,
        )
        assertEquals(TvRemoteNoticeLink("Open", "https://example.com"), first.link)
        assertEquals("app.update", second.kind)
        assertTrue(second.seen && second.read && second.tvOnly && second.bubbles)
        assertTrue(second.body.isEmpty() && second.actions.isEmpty())
    }

    @Test
    fun `only a notice without an explanation goes straight to its console page`() {
        val reply = TvRemoteNotice(key = "feedback:TICKET-1", kind = "feedback.reply", title = "", atMillis = 0, consoleHref = "settings/feedback")
        assertTrue(reply.opensConsole)
        assertTrue(reply.tvOnly)
        assertFalse(reply.copy(body = listOf(TvRemoteNoticeParagraph("text"))).opensConsole)
        assertFalse(reply.copy(consoleHref = null).opensConsole)
    }

    @Test
    fun `actions done here come with the way to do them and the rest have none`() {
        val mixed = TvRemoteNotice.parseList(
            Json.parseToJsonElement("""{"items":[{"key":"a","kind":"k","text":"A","acts":[{"l":"Play","do":"play","sid":1,"ep":2},{"l":"Details","do":"details","sid":3},{"l":"Intro","do":"intro","sid":1,"ep":2},{"l":"Seen","do":"run"},{"l":"Pick"},{"l":"New","do":"later"}]}]}""").jsonObject,
        ) { it }.single()
        assertEquals(
            listOf(
                TvRemoteNoticeAction("Play", TvRemoteNoticeAction.How.Play(1, 2)),
                TvRemoteNoticeAction("Details", TvRemoteNoticeAction.How.Details(3)),
                TvRemoteNoticeAction("Intro", TvRemoteNoticeAction.How.EpisodeIntro(1, 2)),
                TvRemoteNoticeAction("Seen", TvRemoteNoticeAction.How.RunOnTv),
                TvRemoteNoticeAction("Pick", null),
                // 这一版不认识的做法: 去电视上做
                TvRemoteNoticeAction("New", null),
            ),
            mixed.actions,
        )
    }

    @Test
    fun `the downloaded episodes of a new episode notice are read`() {
        fun ready(part: String) = TvRemoteNotice.parseList(
            Json.parseToJsonElement("""{"items":[{"key":"a","kind":"subscription.newEpisode","text":"A"$part}]}""").jsonObject,
        ) { it }.single().ready
        assertEquals(TvReadyEpisodes(1, listOf(8, 9), listOf("8", "9")), ready(""","ready":{"sid":1,"eps":[8,9],"sorts":["8","9"]}"""))
        assertNull(ready(""))
        assertNull(ready(""","ready":{"sid":1,"eps":[]}"""))
    }

    @Test
    fun `the marker comes from the notices part of the state`() {
        fun marker(text: String) = TvAppState.parse(Json.parseToJsonElement(text).jsonObject).noticesMarker
        assertEquals("r1", marker("""{"notices":{"fresh":1,"rev":"r1","items":[]}}"""))
        assertNull(marker("""{"away":true}"""))
    }
}
