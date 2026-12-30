/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.ui.notice.TvNoticePairedAction
import me.him188.ani.app.ui.notice.TvNoticeTone
import me.him188.ani.app.ui.notice.TvShownNotice
import me.him188.ani.app.ui.notice.TvSubscribeNewEpisodeNotice

/**
 * `api/notices` 的一项里只有配对的手机与平板用的那几样 (app-data 的 TvRemoteNotice 读它; 网页版控制台不看):
 * 种类与类别 (手机按种类分只有电视知道的与手机自己也会通知的, 按类别画图标)、看没看过、弹不弹横幅、说的是哪一部作品 (手机照自己的 NSFW 设置打码),
 * 操作 (`acts`: 字与在手机上怎么做, 见 [TvNoticePairedAction]; 没有 `do` 的只能在电视上做), 这几集都下好了的新剧集 (`ready`: 作品、分集与集号),
 * 与说明 (是哪一个、一段段正文).
 */
internal fun JsonObjectBuilder.putForPhone(notice: TvShownNotice) {
    put("kind", notice.kind.id)
    put("cat", notice.kind.category.name)
    put("seen", notice.entry.seen)
    put("bubble", notice.kind.bubbles(notice.notice))
    notice.cover?.let { put("sid", it.subjectId) }
    putJsonArray("acts") {
        for (action in notice.actions) addJsonObject {
            put("l", action.label)
            when (val paired = action.paired) {
                is TvNoticePairedAction.Play -> {
                    put("do", "play")
                    put("sid", paired.subjectId)
                    put("ep", paired.episodeId)
                }

                is TvNoticePairedAction.Details -> {
                    put("do", "details")
                    put("sid", paired.subjectId)
                }

                is TvNoticePairedAction.EpisodeIntro -> {
                    put("do", "intro")
                    put("sid", paired.subjectId)
                    put("ep", paired.episodeId)
                }

                TvNoticePairedAction.RunOnTv -> put("do", "run")
                null -> Unit
            }
        }
    }
    if (notice.kind === TvSubscribeNewEpisodeNotice) TvSubscribeNewEpisodeNotice.readyOf(notice.notice)?.let { ready ->
        putJsonObject("ready") {
            put("sid", ready.subjectId)
            putJsonArray("eps") { ready.episodeIds.forEach { add(it) } }
            putJsonArray("sorts") { ready.sorts.forEach { add(it) } }
        }
    }
    val detail = notice.detail ?: return
    detail.subject?.let { put("subject", it) }
    if (detail.body.isNotEmpty()) putJsonArray("body") {
        for (paragraph in detail.body) addJsonObject {
            put("t", paragraph.text.text)
            paragraph.title?.let { put("h", it) }
            if (paragraph.bullet) put("b", true)
            if (paragraph.tone != TvNoticeTone.Normal) put("c", paragraph.tone.name)
        }
    }
}

/** 列表的标记: 哪几条、它们的字、看没看过、读没读过, 有一样变了就不同. 手机每次轮询拿到它, 变了才重读 `api/notices` */
internal fun remoteNoticesRevision(listed: List<TvShownNotice>): String {
    var hash = listed.size.toLong()
    for (notice in listed) {
        val entry = notice.entry
        val parts = arrayOf(
            notice.key, notice.notice.atMillis, entry.pending, entry.seen, entry.read, notice.title, notice.summary,
            notice.detail?.subject, notice.detail?.body, notice.actions.map { it.label },
        )
        for (part in parts) hash = hash * 31 + part.hashCode()
    }
    return hash.toString(36)
}
