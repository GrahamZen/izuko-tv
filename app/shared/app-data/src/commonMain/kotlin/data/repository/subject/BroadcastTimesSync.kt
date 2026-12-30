/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.subject

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.app.data.network.schedule.BANGUMI_DATA
import me.him188.ani.app.data.network.schedule.BangumiScheduleSource
import me.him188.ani.app.data.network.schedule.BroadcastRule
import me.him188.ani.app.data.network.schedule.toRecurrence
import me.him188.ani.app.data.persistent.database.dao.SubjectCollectionDao
import me.him188.ani.app.domain.foundation.RemoteRefresh
import me.him188.ani.app.domain.foundation.RepoFileStamp
import me.him188.ani.app.domain.foundation.RepoFileSync
import me.him188.ani.app.domain.foundation.RepoFileUpdates
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Instant

/**
 * bangumi-data 的放送时刻改了以后跟上. 开播前后它常改 (改时刻、补站点开播时刻、加新作品), 读一次就不管的话,
 * 早看过这一季的设备会一直照旧的时刻算哪天几点播.
 *
 * - **跟着更新重读**: 读过的近期开播的月份 ([BangumiScheduleSource.rereadBangumiData]), 同 [RepoFileSync] 的办法问有没有新的一版 —— 每小时一次,
 *   和别的仓库文件合用一个请求 ([RepoFileUpdates]); 版本号问的是放月文件的整个文件夹, 有新的一版才下.
 *   接口问不了时, 离上次确认满 [RepoFileUpdates.CONFIRM_EVERY] 才照分支重读.
 * - **写进条目表**: 条目表里存着每部的播出周期 ([SubjectRecurrenceFiller] 补的), 界面与订阅都从那里读. 读到的时刻变了 (进程启动时也对一遍)
 *   就把不一样的改过来; 近期开播、那时还查不到时刻的也补上.
 * - **正在用着的当场换**: 写完以后 [revision] 加一, 记着旧时刻的地方照它重查、重算. 各站点的开播时刻不进条目表, 变了同样加一.
 */
class BroadcastTimesSync(
    private val source: BangumiScheduleSource,
    private val updates: RepoFileUpdates,
    private val subjects: SubjectCollectionDao,
    scope: CoroutineScope,
) {
    private val logger = logger<BroadcastTimesSync>()

    private val _revision = MutableStateFlow(0)

    /** 时刻换过几次 (只在这个进程里有意义). 变的时候条目表已经写好了. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** 这个进程里最近一次确认是最新的时刻 */
    @Volatile
    private var confirmedAt: Long? = null

    /** 只在 [fetch] 里用, 同一时间只有一个 (见 [RemoteRefresh]) */
    private var failed: RepoFileUpdates.Attempt? = null

    init {
        scope.launch {
            source.bangumiDataTimes.collectIndexed { index, times ->
                val written = writeChanged(times.rules)
                // 第一次是进程启动时存着的那一份: 条目表没改就没有变
                if (index > 0 || written) _revision.update { it + 1 }
            }
        }
        RemoteRefresh(
            name = "bangumi-data",
            scope = scope,
            staleAfter = RepoFileSync.ASK_EVERY,
            checkEvery = RepoFileSync.CHECK_EVERY,
            foregroundAfter = RepoFileSync.ASK_EVERY,
            // 体检限时, 要下几份的不在那时取
            refreshOnNetworkCheck = false,
            lastFetchedAt = { confirmedAt },
            clock = updates.clock,
            fetch = ::fetch,
        )
    }

    private suspend fun fetch(forced: Boolean): Boolean {
        val held = source.heldBangumiData()
        if (!held.followed) return false // 近期开播的一个月都没读过: 没有要跟着更新的
        if (!forced && updates.resting(failed, RepoFileSync.RETRY_AFTER)) return false
        failed = updates.attempt() // 成了再清掉, 中途抛异常也算没成
        val current = when (val answer = updates.ask(BANGUMI_DATA, held.stamp, forced)) {
            is RepoFileUpdates.Answer.Unchanged -> {
                if (answer.stamp != held.stamp) source.confirmBangumiData(answer.stamp)
                true
            }

            is RepoFileUpdates.Answer.Newer -> source.rereadBangumiData(answer.stamp)
            RepoFileUpdates.Answer.Unknown -> rereadFromBranch(held.stamp)
        }
        if (!current) return false
        failed = null
        confirmedAt = updates.clock()
        return true
    }

    /** 接口问不了: 离上次确认满一天才照分支重读 (分支地址的边缘缓存最长 12 小时, 早了会把照版本号下的换回旧的). */
    private suspend fun rereadFromBranch(held: RepoFileStamp?): Boolean {
        val now = updates.clock()
        if (held != null && now - held.checkedAt < RepoFileUpdates.CONFIRM_EVERY.inWholeMilliseconds) return false
        return source.rereadBangumiData(RepoFileStamp(source = BANGUMI_DATA.branch, checkedAt = now))
    }

    /** 条目表里和 [rules] 不一样的改过来, 有改的返回 true. 还没有时刻的只补近期开播的: 早就播完的有没有都一样 (见 [mayStillAir]). */
    private suspend fun writeChanged(rules: Map<Int, BroadcastRule>): Boolean = try {
        val recent = Instant.fromEpochMilliseconds(updates.clock()) - BangumiScheduleSource.BANGUMI_DATA_FOLLOWED
        val changed = HashMap<Int, SubjectRecurrence>()
        for (ids in rules.keys.chunked(QUERY_CHUNK)) {
            for (stored in subjects.recurrencesOf(ids)) {
                val recurrence = runCatching { rules.getValue(stored.subjectId).toRecurrence() }.getOrNull() ?: continue
                val outdated = if (stored.recurrence == null) recurrence.startTime >= recent else stored.recurrence != recurrence
                if (outdated) changed[stored.subjectId] = recurrence
            }
        }
        if (changed.isNotEmpty()) {
            subjects.updateRecurrences(changed)
            logger.info { "Broadcast times: updated ${changed.size} subjects: ${changed.entries.take(LOGGED).joinToString { "${it.key} ${it.value.startTime}" }}" }
        }
        changed.isNotEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // 下次变了、下次启动再对
        logger.warn(e) { "Broadcast times: failed to update the stored subjects" }
        false
    }

    private companion object {
        /** 一次查条目表至多带几个编号 (SQLite 一条语句的参数个数有上限) */
        const val QUERY_CHUNK = 500

        /** 日志里至多列几部 */
        const val LOGGED = 20
    }
}
