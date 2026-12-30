/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import androidx.compose.ui.text.AnnotatedString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.notice.NoticeEntry
import me.him188.ani.app.domain.tvremote.TvRemoteNotice
import me.him188.ani.app.ui.downloads.TvSubscribeNewEpisodes
import me.him188.ani.app.ui.notice.TvBangumiOutageNotice
import me.him188.ani.app.ui.notice.TvBangumiRecoveredNotice
import me.him188.ani.app.ui.notice.TvFeedbackNotice
import me.him188.ani.app.ui.notice.TvNoticeAction
import me.him188.ani.app.ui.notice.TvNoticeDestination
import me.him188.ani.app.ui.notice.TvNoticeDetail
import me.him188.ani.app.ui.notice.TvNoticeKind
import me.him188.ani.app.ui.notice.TvNoticePairedAction
import me.him188.ani.app.ui.notice.TvNoticeParagraph
import me.him188.ani.app.ui.notice.TvNoticeTone
import me.him188.ani.app.ui.notice.TvPendingCollectionsNotice
import me.him188.ani.app.ui.notice.TvReleaseNotice
import me.him188.ani.app.ui.notice.TvShownNotice
import me.him188.ani.app.ui.notice.TvSubscribeAttentionNotice
import me.him188.ani.app.ui.notice.TvSubscribeCollectionNotice
import me.him188.ani.app.ui.notice.TvSubscribeMissingNotice
import me.him188.ani.app.ui.notice.TvSubscribeNewEpisodeNotice
import me.him188.ani.app.ui.notice.TvSubscribeNewWorksNotice
import me.him188.ani.app.ui.notice.TvSubscribePausedNotice
import me.him188.ani.app.ui.notice.TvSubscribeReviewNotice
import me.him188.ani.app.ui.notice.TvUpdateNotice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** 控制台接口里给配对的手机与平板的几项 (见 RemoteNoticesForPhone.kt), 与手机按种类分的那张表 (TvRemoteNotice.tvOnly) */
class RemoteNoticesForPhoneTest {
    private fun shown(
        key: String = "a",
        at: Long = 1,
        seen: Boolean = false,
        read: Boolean = false,
        title: String = "title",
        body: List<TvNoticeParagraph> = emptyList(),
        subject: String? = null,
        actions: List<TvNoticeAction> = emptyList(),
    ) = TvShownNotice(
        NoticeEntry(Notice(TvSubscribePausedNotice.id, key, at), pending = true, seen = seen, read = read),
        title,
        TvSubscribePausedNotice,
        TvNoticeDetail(body, actions = actions, subject = subject),
        actions,
    )

    private fun json(notice: TvShownNotice): JsonObject = buildJsonObject { putForPhone(notice) }

    @Test
    fun `an item carries its kind and the text of its explanation`() {
        val json = json(
            shown(
                seen = true,
                subject = "work",
                body = listOf(
                    TvNoticeParagraph(AnnotatedString("first"), title = "head"),
                    TvNoticeParagraph(AnnotatedString("second"), bullet = true, tone = TvNoticeTone.entries.first { it != TvNoticeTone.Normal }),
                ),
            ),
        )
        assertEquals(TvSubscribePausedNotice.id, json["kind"]!!.jsonPrimitive.content)
        assertEquals(TvSubscribePausedNotice.category.name, json["cat"]!!.jsonPrimitive.content)
        assertEquals("true", json["seen"]!!.jsonPrimitive.content)
        assertEquals("work", json["subject"]!!.jsonPrimitive.content)
        val body = json["body"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("first", "second"), body.map { it["t"]!!.jsonPrimitive.content })
        assertEquals("head", body[0]["h"]!!.jsonPrimitive.content)
        assertNull(body[0]["b"])
        assertNull(body[0]["c"])
        assertEquals("true", body[1]["b"]!!.jsonPrimitive.content)
        assertEquals(TvNoticeTone.entries.first { it != TvNoticeTone.Normal }.name, body[1]["c"]!!.jsonPrimitive.content)
    }

    @Test
    fun `an item tells the phone how each action is done there`() {
        val run = TvNoticeDestination.Run {}
        val acts = json(
            shown(
                actions = listOf(
                    TvNoticeAction("play", run, paired = TvNoticePairedAction.Play(1, 2)),
                    TvNoticeAction("details", run, paired = TvNoticePairedAction.Details(3)),
                    TvNoticeAction("intro", run, paired = TvNoticePairedAction.EpisodeIntro(1, 2)),
                    TvNoticeAction("run", run, paired = TvNoticePairedAction.RunOnTv),
                    TvNoticeAction("pick", run),
                ),
            ),
        )["acts"]!!.jsonArray.map { it.toString() }
        assertEquals(
            listOf(
                """{"l":"play","do":"play","sid":1,"ep":2}""",
                """{"l":"details","do":"details","sid":3}""",
                """{"l":"intro","do":"intro","sid":1,"ep":2}""",
                """{"l":"run","do":"run"}""",
                """{"l":"pick"}""",
            ),
            acts,
        )
    }

    @Test
    fun `a new episode notice tells the phone when every episode is downloaded`() {
        fun ready(downloaded: Boolean) = json(
            TvShownNotice(
                NoticeEntry(
                    TvSubscribeNewEpisodeNotice.noticesOf(listOf(TvSubscribeNewEpisodes(1, "work", listOf(8 to "8", 9 to "9"), 5L, downloaded = downloaded))).single(),
                    pending = true, seen = false, read = false,
                ),
                "title", TvSubscribeNewEpisodeNotice, null, emptyList(),
            ),
        )["ready"]
        assertEquals("""{"sid":1,"eps":[8,9],"sorts":["8","9"]}""", ready(downloaded = true).toString())
        assertNull(ready(downloaded = false))
    }

    @Test
    fun `the marker changes with anything the phone shows`() {
        val base = remoteNoticesRevision(listOf(shown()))
        assertEquals(base, remoteNoticesRevision(listOf(shown())))
        val changed = listOf(
            emptyList(),
            listOf(shown(), shown(key = "b")),
            listOf(shown(at = 2)),
            listOf(shown(seen = true)),
            listOf(shown(seen = true, read = true)),
            listOf(shown(title = "other")),
            listOf(shown(subject = "work")),
            listOf(shown(actions = listOf(TvNoticeAction("play", TvNoticeDestination.Run {})))),
            listOf(shown(body = listOf(TvNoticeParagraph(AnnotatedString("text"))))),
        ).map(::remoteNoticesRevision)
        for (rev in changed) assertNotEquals(base, rev)
        assertEquals(changed.size, changed.toSet().size)
    }

    /** 手机自己也会通知的那几种按种类的 id 认 (TvRemoteNotice.tvOnly): 电视这边改了 id 或加了种类时这里对不上 */
    @Test
    fun `the phone knows which kinds it posts itself`() {
        fun tvOnly(kind: TvNoticeKind) = TvRemoteNotice(key = kind.id, kind = kind.id, title = "", atMillis = 0).tvOnly
        val both = listOf(
            TvReleaseNotice, TvBangumiOutageNotice, TvBangumiRecoveredNotice,
            TvSubscribeNewWorksNotice, TvSubscribeCollectionNotice, TvSubscribeNewEpisodeNotice,
        )
        val tv = listOf(
            TvPendingCollectionsNotice, TvUpdateNotice, TvSubscribeReviewNotice, TvSubscribeMissingNotice,
            TvSubscribeAttentionNotice, TvSubscribePausedNotice, TvFeedbackNotice,
        )
        assertEquals(both.map { it.id to false } + tv.map { it.id to true }, (both + tv).map { it.id to tvOnly(it) })
    }
}
