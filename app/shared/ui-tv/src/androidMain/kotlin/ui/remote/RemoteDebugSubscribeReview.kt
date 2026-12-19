/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.him188.ani.app.ui.downloads.TvSubscribeFlow
import me.him188.ani.app.ui.downloads.TvSubscribeReview
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/** `api/debug/subscribe/open what=review` 打开哪几部: [subjectIds] (空 = 此刻「已查到版本」里的各部)、停在 [startSubjectId] (null = 第一部) */
internal sealed interface RemoteSubscribeReview {
    data class Open(val subjectIds: List<Int>, val startSubjectId: Int?) : RemoteSubscribeReview
    data class Rejected(val message: String) : RemoteSubscribeReview
}

/**
 * `api/debug/subscribe/open what=review [subjects=<条目 id,…>] [subject=<条目 id>]` 的表单: `subjects` 逗号分隔 (不给 = 此刻「已查到版本」里的各部),
 * `subject` = 停在哪一部 (同订阅详情的提醒行; 它还在查版本时也放进来). 数认不出回 [RemoteSubscribeReview.Rejected].
 */
internal fun remoteSubscribeReviewOf(form: Map<String, String>): RemoteSubscribeReview {
    val subjects = form["subjects"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    val ids = subjects.map { it.toIntOrNull() ?: return RemoteSubscribeReview.Rejected("subjects 要是逗号分隔的条目 id: $it") }
    val start = form["subject"]?.trim()?.takeIf { it.isNotEmpty() }?.let { it.toIntOrNull() ?: return RemoteSubscribeReview.Rejected("subject 要是条目 id: $it") }
    return RemoteSubscribeReview.Open(ids, start)
}

/**
 * 控制台调试接口开逐部查看 (`api/debug/subscribe/open what=review`, 见 [remoteSubscribeReviewOf]): 同通知里「逐部查看」/ 订阅详情的「已查到版本 · 查看」, 画在主界面这一层
 * (主界面要开着). 「已查到版本」里一部都没有时弹窗打开即关.
 */
internal object RemoteDebugSubscribeReview {
    private val logger = logger<RemoteDebugSubscribeReview>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun open(form: Map<String, String>): JsonObject {
        if (TvSubscribeFlow.active == null) return result(false, "主界面没开着")
        val review = remoteSubscribeReviewOf(form)
        if (review !is RemoteSubscribeReview.Open) return result(false, (review as RemoteSubscribeReview.Rejected).message)
        scope.launch { TvSubscribeReview.open(review.subjectIds, review.startSubjectId) }
        logger.info { "Remote debug: opened subscription review ${review.subjectIds} from ${review.startSubjectId ?: "-"}" }
        return result(true, "ok")
    }

    private fun result(ok: Boolean, message: String): JsonObject = buildJsonObject {
        put("ok", ok)
        put("message", message)
    }
}
