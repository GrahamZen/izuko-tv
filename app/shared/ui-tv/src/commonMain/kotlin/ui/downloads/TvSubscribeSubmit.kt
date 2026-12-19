/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.subscription.SubscribeResult
import kotlin.coroutines.cancellation.CancellationException

/** 订阅弹窗按下主按钮以后办事要用的几样 (见 [tvSubscribeSubmit]; [TvSubscribeFlow] 接到订阅模型上, 测试里换成替身) */
internal interface TvSubscribeSubmitOps {
    /** 一次订上这一批 (先整批排进队, 这一批办完才返回) */
    suspend fun subscribeAll(subjectIds: List<Int>): Map<Int, SubscribeResult>

    /** 取消订阅 [subjectId]; 返回取消了没有 (出错时 false) */
    suspend fun unsubscribe(subjectId: Int): Boolean

    /** 当场删这几份 [keys] (同缓存页); 返回没删成的那几份 */
    suspend fun deleteCopies(keys: Collection<MediaCacheKey>): Set<MediaCacheKey>

    /** [subjectId] 此刻还订阅着没有; 读不出来为 null */
    fun subscribedNow(subjectId: Int): Boolean?

    /** 开 [subjectId] 所在系列的新作通知 (系列名读不出时用 [fallbackName]); 返回开着的那一份, 没开成为 null */
    suspend fun turnOnNewWorks(subjectId: Int, fallbackName: String): Any?

    /** 关 [seriesId] 那一份新作通知 (记成你关的) */
    suspend fun turnOffNewWorks(seriesId: Int): Boolean
}

/**
 * 办完了的: 订上了的 [subscribed] (作品 → 属于已完结那一类, 照这一批的先后), 取消了的 [removed], 一起删了几集 [deleted] (没删为 null)、没删成几集 [notDeleted],
 * 新作通知办成了没有 [newWorksDone] (去掉预勾那一种不算, 不提示), 有没有写不进的 [failed]
 */
internal class TvSubscribeSubmitted(
    val subscribed: Map<Int, Boolean>,
    val removed: List<Int>,
    val deleted: Int?,
    val newWorksDone: Boolean,
    val failed: Boolean,
    val notDeleted: Int = 0,
)

/**
 * 照 [outcome] 办订阅弹窗上改了的 (弹窗已经关了, 在流程的作用域里办). 不用联网的先办: 去掉勾的照 [unsubscribe] 取消订阅 (没下完的停下;
 * 确认上勾了删除的, 取消成了的那几部当场删 [TvUnsubscribePlan.deleting], 没删成的照数记下), 新作通知照勾的打开、关掉或记成你关的 ([newWorks] 认是哪个系列); 再把弹窗这一部 [subjectId]
 * 与勾上的同系列整批交出去订上 ([TvSubscribeOutcome.subscribing]: 先都排进队, 要取资料, 等这一批办完). 这样新增还在取资料时切档 (这一段被取消),
 * 取消订阅与新作通知已经办了, 排进队的新增也接着办. 写不进的 (订阅文件写不进这类) 接住、接着办别的, 记成 [TvSubscribeSubmitted.failed];
 * 别处已经先办了的 (先订上了、已经取消了) 不算办成也不算失败. 提示照办完的写, 调用方等这里返回再弹.
 */
internal suspend fun tvSubscribeSubmit(
    ops: TvSubscribeSubmitOps,
    subjectId: Int,
    outcome: TvSubscribeOutcome,
    newWorks: TvNewWorksSeries,
    unsubscribe: TvUnsubscribePlan,
    log: (String) -> Unit = {},
): TvSubscribeSubmitted {
    var failed = false
    suspend fun <T> write(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("Subscribe dialog: write failed: $e")
        failed = true
        null
    }
    // 取消订阅出错时返回 false (同没订阅着): 还订阅着的才是没取消成
    val removed = unsubscribe.subjects.filter { id ->
        ops.unsubscribe(id).also { done -> if (!done && ops.subscribedNow(id) == true) failed = true }
    }
    val keys = removed.flatMap { unsubscribe.deleting[it].orEmpty().values.flatten() }
    val deleted = tvUnsubscribeDeletedOf(unsubscribe.deleting, removed, if (keys.isEmpty()) emptySet() else ops.deleteCopies(keys))
    val newWorksDone = when (outcome.newWorks) {
        TvNewWorksChange.TURN_ON -> write { ops.turnOnNewWorks(newWorks.subjectId, newWorks.name) } != null
        TvNewWorksChange.TURN_OFF -> newWorks.existing?.let { write { ops.turnOffNewWorks(it) } } == true
        // 去掉了订阅时的预勾: 记成你关的 (认系列照这一部), 不提示
        TvNewWorksChange.DECLINE -> {
            write { ops.turnOffNewWorks(newWorks.subjectId) }
            false
        }
        TvNewWorksChange.NONE -> false
    }
    // 这一部与勾上的同系列整批交出去 (先都排进队, 中途切档重启也接着办), 等这一批办完; 订上了的: 作品 → 属于已完结那一类
    val batch = outcome.subscribing(subjectId)
    val results = if (batch.isEmpty()) emptyMap() else write { ops.subscribeAll(batch) }.orEmpty()
    val subscribed = LinkedHashMap<Int, Boolean>()
    for (id in batch) results[id]?.takeIf { it.subscribed }?.let { subscribed[id] = it.finished }
    return TvSubscribeSubmitted(subscribed, removed, deleted.deleted.takeIf { it > 0 }, newWorksDone, failed, deleted.notDeleted)
}
