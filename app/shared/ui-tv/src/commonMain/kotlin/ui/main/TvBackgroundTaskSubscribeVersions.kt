/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.domain.subscription.schedule.SelectionItem
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.view.PickingView
import me.him188.ani.app.domain.subscription.view.SubscriptionLiveView
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.downloads.TvCountText
import me.him188.ani.app.ui.downloads.TvSubscribeDebugStage
import me.him188.ani.app.ui.downloads.tvCountText
import me.him188.ani.app.ui.downloads.tvFill
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_hold
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_low_memory
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_next
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_offline
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_open
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_playing
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_queued
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_requeued
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_sources
import me.him188.ani.app.ui.lang.tv_background_task_subscribe_versions_work
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/**
 * 动作面板顶上的「正在为订阅查找版本」: 读模型的选版本进度 ([SubscriptionLiveView.picking]; 只算订阅的, 别处交给查询中心的查询不在里面) 有正在查、排着的时有一条, 正在查的、排着的都没有了就没有.
 * 小字照此刻的状态写 (见 [tvSubscribeVersionsTaskView]); 长按去订阅页 ([openSubscriptions]; `null` = 去不了, 长按不做事、不写提示); 停不了 (自动的), 不给 ✕.
 * 动作面板是导航外面的弹窗, 组合里没有导航器: 去订阅页由面板传进来.
 */
@Composable
internal fun rememberTvSubscribeVersionsTask(openSubscriptions: (() -> Unit)?): TvBackgroundTask? {
    val liveView = remember { GlobalKoin.getOrNull<SubscriptionLiveView>() }
    // 查一个源报一次, 面板上半秒更新一次就够; 控制台摆了假的照假的 (TvSubscribeDebugStage)
    val pickingFlow = remember { liveView?.picking?.let { TvSubscribeDebugStage.pickingOf(it) }?.atMostEvery(500.milliseconds) ?: flowOf(null) }
    val picking by pickingFlow.collectAsState(null)
    val texts = rememberTvSubscribeVersionsTaskTexts()
    val p = picking ?: return null
    val view = tvSubscribeVersionsTaskView(p, texts) ?: return null
    return TvBackgroundTask(
        key = "subscribe-versions",
        title = stringResource(Lang.tv_background_task_subscribe_versions),
        detail = view.detail,
        progress = view.progress,
        open = openSubscriptions,
        hint = openSubscriptions?.let { stringResource(Lang.tv_background_task_subscribe_versions_open) },
    )
}

/** 「正在为订阅查找版本」小字用的几句 (模板, 占位符由 [tvFill] 填) */
internal data class TvSubscribeVersionsTaskTexts(
    /** 「「X」」 */
    val work: String,
    /** 「已查 x/y 个数据源」 */
    val sources: TvCountText,
    /** 「另有 N 部排队」 */
    val queued: String,
    /** 「另有 N 部重新查找」 */
    val requeued: String,
    /** 「下一部 14:20 开始」 */
    val next: String,
    /** 「数据源暂时无法查询，15:40 后继续」 */
    val hold: String,
    val playing: String,
    val offline: String,
    val lowMemory: String,
)

@Composable
private fun rememberTvSubscribeVersionsTaskTexts(): TvSubscribeVersionsTaskTexts {
    val s = "%1\$s"
    val d = "%1\$d"
    return TvSubscribeVersionsTaskTexts(
        work = stringResource(Lang.tv_background_task_subscribe_versions_work, s),
        sources = tvCountText(Res.plurals.tv_background_task_subscribe_versions_sources, d, "%2\$d"),
        queued = stringResource(Lang.tv_background_task_subscribe_versions_queued, d),
        requeued = stringResource(Lang.tv_background_task_subscribe_versions_requeued, d),
        next = stringResource(Lang.tv_background_task_subscribe_versions_next, s),
        hold = stringResource(Lang.tv_background_task_subscribe_versions_hold, s),
        playing = stringResource(Lang.tv_background_task_subscribe_versions_playing),
        offline = stringResource(Lang.tv_background_task_subscribe_versions_offline),
        lowMemory = stringResource(Lang.tv_background_task_subscribe_versions_low_memory),
    )
}

/** 那一条的小字与进度 (0..1; `null` = 不定式地走) */
internal data class TvSubscribeVersionsTaskView(val detail: String?, val progress: Float?)

/**
 * 「正在为订阅查找版本」那一条怎么写; 没有正在查的、也没有排着的时为 `null` (不出这一条).
 *
 * 小字按先后取第一种对得上的:
 * - 有正在查的 (后台的那一部优先, 只有用户在订阅详情里按的就写它): 「「X」· 已查 5/12 个数据源 · 另有 8 部排队」, 还不知道要查几个源时不写中间那段;
 *   排着的里重挑、清单过期重查的另写「另有 N 部重新查找」;
 * - 后台停着 ([PickingView.pausedBy], 读模型只给整批的三样挡): 播放页开着「播放时暂停查找」、没网「联网后继续」、内存低「内存不足，稍后继续」;
 * - 排着的都是上次列不成、还没到再来的时刻: 「数据源暂时无法查询，15:40 后继续」(最早那一部的时刻);
 * - 等总量放行: 「下一部 14:20 开始 · 另有 8 部排队」;
 * - 轮到下一部而还没交出去 (一眨眼): 照正在查的写那一部.
 *
 * 进度是各类还没查完的这一批合起来查好了几部 / 一共几部 (协调器给的进度里的 `batches`); 这一批都查完了 (只剩用户按的) 时不定式地走.
 * 时刻照 [timeZone] 写成「时:分」, 进到整分 (说「15:40 后继续」时到点了才继续).
 */
internal fun tvSubscribeVersionsTaskView(
    picking: PickingView,
    texts: TvSubscribeVersionsTaskTexts,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): TvSubscribeVersionsTaskView? {
    val progress = picking.progress
    if (progress.current.isEmpty() && progress.queued.isEmpty()) return null
    fun working(item: SelectionItem, rest: List<SelectionItem>): String = listOfNotNull(
        tvFill(texts.work, item.title),
        item.takeIf { it.sourcesTotal > 0 }?.let { tvFill(texts.sources.of(it.sourcesTotal), it.sourcesChecked, it.sourcesTotal) },
    ).plus(tvSubscribeVersionsQueuedTexts(rest, texts)).joinToString(" · ")

    val running = progress.current.firstOrNull { !it.userAsked } ?: progress.current.firstOrNull()
    val paused = when (picking.pausedBy) {
        QueryHold.Playing -> texts.playing
        QueryHold.Offline -> texts.offline
        QueryHold.LowMemory -> texts.lowMemory
        // 读模型只给上面三样整批的挡
        is QueryHold.DriveLogin, is QueryHold.Budget, null -> null
    }
    val first = progress.queued.firstOrNull()
    val nextStart = progress.nextStartAtMillis
    val detail = when {
        running != null -> working(running, progress.queued)
        paused != null -> paused
        first == null -> null
        // 排着的先是现在就能查的, 列不成等着再来的在后面: 第一部也在等, 就是都在等
        first.retryAtMillis > 0 -> tvFill(texts.hold, tvSubscribeClock(first.retryAtMillis, timeZone))
        nextStart != null -> (
            listOf(tvFill(texts.next, tvSubscribeClock(nextStart, timeZone))) +
                tvSubscribeVersionsQueuedTexts(progress.queued.drop(1), texts)
            ).joinToString(" · ")

        else -> working(first, progress.queued.drop(1))
    }
    val open = progress.batches.values.filter { !it.finished }
    val total = open.sumOf { it.total }
    val ratio = if (total > 0) (open.sumOf { it.done }.toFloat() / total).coerceIn(0f, 1f) else null
    return TvSubscribeVersionsTaskView(detail, ratio)
}

/** 排着的几部: 新订阅的写「另有 N 部排队」, 重挑、重查的写「另有 N 部重新查找」; 没有的那种不写 */
private fun tvSubscribeVersionsQueuedTexts(queued: List<SelectionItem>, texts: TvSubscribeVersionsTaskTexts): List<String> {
    val fresh = queued.count { it.kind == SelectionKind.NEW }
    val again = queued.size - fresh
    return listOfNotNull(
        fresh.takeIf { it > 0 }?.let { tvFill(texts.queued, it) },
        again.takeIf { it > 0 }?.let { tvFill(texts.requeued, it) },
    )
}

/** 几点几分 ([timeZone]; 进到整分) */
internal fun tvSubscribeClock(millis: Long, timeZone: TimeZone): String {
    val time = Instant.fromEpochMilliseconds(millis + 59_999).toLocalDateTime(timeZone)
    return time.hour.toString().padStart(2, '0') + ":" + time.minute.toString().padStart(2, '0')
}
