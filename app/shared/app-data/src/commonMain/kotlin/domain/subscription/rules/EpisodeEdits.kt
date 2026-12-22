/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeRequest
import me.him188.ani.app.domain.subscription.EpisodeSearch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.EpisodeTrouble
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.Refetch
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.schedule.FailWhy

/**
 * 引擎对一集记录的一次改动 (产品设计 §9 事件表里「记录怎么变」那一列, R6.3–R6.8): 规则照一部此刻的样子定, 协调器经
 * [me.him188.ani.app.domain.subscription.coordinator.CoordinatorRecords.episodesEdited] 在写锁里照那一刻的记录改 ([applyTo]).
 * 改当前请求的只改规则定下时的那一个请求 ([RequestRef], 7.1b): 你在这期间开了新请求的不改.
 */
sealed interface EpisodeEdit {
    fun applyTo(record: EpisodeRecord): EpisodeRecord

    /**
     * E2 用的那一路上查到了这一集 ([found], R6.6). [settled] = 照这一路办 (J4.5): 断更去掉, 还没建下载的替你挑的 (R6.4、R6.8) 清掉;
     * 已经照另找到的那条在下、下好了的 (J4.6) 为 false, 不回这一路. 取回的样子清掉 (查回来了)
     */
    data class Found(val ref: RequestRef, val found: FoundMedia, val settled: Boolean) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord = record.onRequest(ref) {
            if (!settled) it.copy(found = found, refetch = null)
            else it.copy(found = found, trouble = it.trouble?.takeUnless { t -> t.kind == TroubleKind.LATE || t.failWhy == FailWhy.NOT_ON_VERSION }, appPick = null, search = null, refetch = null)
        }
    }

    /** E17 查到过的那一条 ([mediaId], R6.6) 这一路上后来查不到了: 清掉 (这期间又查到了别的一条的不改) */
    data class Unfound(val ref: RequestRef, val mediaId: String) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord =
            record.onRequest(ref) { if (it.found?.mediaId == mediaId) it.copy(found = null, refetch = null) else it }
    }

    /**
     * E5 断更 (J4) 在 [lineageKey] 那一路上, 从 [atMillis] 起; [unreachable] = J4.2 来源打不开当成没有的. 当前请求已经记着问题的不改;
     * 规则定下时记着、此刻不显示的那一条 ([over]: J4.8 还没到期的、恢复了的) 照新的盖掉
     */
    data class Late(val ref: RequestRef, val lineageKey: String, val atMillis: Long, val unreachable: Boolean, val over: EpisodeTrouble? = null) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord {
            if (record.state == EpisodeState.DELIVERED) return record
            return record.onRequest(ref) {
                if (it.trouble != null && it.trouble != over) it
                else it.copy(trouble = EpisodeTrouble(TroubleKind.LATE, atMillis, lineageKey = lineageKey, unreachable = unreachable))
            }
        }
    }

    /**
     * E8 当前请求的那一份 ([mediaId]) 确定下不成了 ([why]; [stalledAfterHours] 是照设置判没进度的那一档), 从 [atMillis] 起:
     * - [dead] (应用挑的、替你挑的; J6.1、J6.2、J6.5): R6.5 记失效 (认得出种子的连种子 [hash] 一起记); 它是当前请求查到的、替你挑的那一条的清掉;
     * - [remind] (换不了要提醒的: J6.2–J6.4) 记 R6.7 下不成. 这个请求已经记着下不成的, 照第一次判的时刻 (同一条提醒, 不重新弹出).
     * 失效记在这一集上 (不跟请求走); 你在这期间开了新请求的只记失效
     */
    data class Failed(
        val ref: RequestRef,
        val mediaId: String,
        val why: FailWhy,
        val atMillis: Long,
        val dead: Boolean,
        val remind: Boolean,
        val stalledAfterHours: Int? = null,
        val hash: String? = null,
    ) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord {
            val marked = if (!dead) record else record.copy(dead = record.dead + mediaId, deadHashes = if (hash != null) record.deadHashes + hash else record.deadHashes)
            return marked.onRequest(ref) {
                val cleared = if (!dead) it else it.copy(
                    found = it.found?.takeUnless { found -> found.mediaId == mediaId },
                    appPick = it.appPick?.takeUnless { pick -> pick.mediaId == mediaId },
                )
                if (!remind) return@onRequest cleared
                val since = it.trouble?.takeIf { t -> t.kind == TroubleKind.FAILED }?.sinceMillis ?: atMillis
                cleared.copy(trouble = EpisodeTrouble(TroubleKind.FAILED, since, mediaId = mediaId, failWhy = why, stalledAfterHours = stalledAfterHours))
            }
        }
    }

    /** J4.5 / J4.6 / J6.6 当前请求的问题解决了: R6.7 清掉 ([kind] 那一种的; 别的问题不动) */
    data class Resolved(val ref: RequestRef, val kind: TroubleKind) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord =
            record.onRequest(ref) { if (it.trouble?.kind == kind) it.copy(trouble = null) else it }
    }

    /**
     * R6.8 当前请求要在所有来源里替你挑 (J2.4、J5.1、J6.2、J6.5), 从 [atMillis] 起; 已经在找、找到了的、你挑的请求不改.
     * 替你挑的那条是 [deniedPick] (在这台设备上下不了的线路上, J6.7) 的不算找到了, 换掉重挑.
     */
    data class SearchStarted(val ref: RequestRef, val atMillis: Long, val deniedPick: String? = null) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord = record.onRequest(ref) {
            val kept = it.appPick?.takeIf { pick -> pick.mediaId !in record.dead && pick.mediaId != deniedPick }
            if (it.search != null || it.pick != null || kept != null) it
            else it.copy(search = EpisodeSearch(atMillis), appPick = null)
        }
    }

    /**
     * R6.8 找完了没找到 (J3.2 照它往后排), 在 [atMillis]; [outsidePreference] = 别的版本有, 只是不满足偏好: 不替你挑, 提醒你 ——
     * 已经记着问题的 (断更、下不成) 照那一条写, 没有的 (J2.4 你要的旧集) 记下不成 ([FailWhy.NOT_ON_VERSION])
     */
    data class SearchLooked(val ref: RequestRef, val atMillis: Long, val outsidePreference: Boolean = false) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord = record.onRequest(ref) { request ->
            val search = request.search ?: return@onRequest request
            val trouble = request.trouble?.takeUnless { it.failWhy == FailWhy.NOT_ON_VERSION && !outsidePreference }
                ?: if (outsidePreference) EpisodeTrouble(TroubleKind.FAILED, atMillis, failWhy = FailWhy.NOT_ON_VERSION) else null
            request.copy(search = search.copy(lookedAtMillis = atMillis, retryAtMillis = 0, outsidePreference = outsidePreference), trouble = trouble)
        }
    }

    /** R6.8 源都没答上来 (J3.3): [atMillis] 以后再来 */
    data class SearchRetry(val ref: RequestRef, val atMillis: Long) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord =
            record.onRequest(ref) { request -> request.search?.let { request.copy(search = it.copy(retryAtMillis = atMillis)) } ?: request }
    }

    /** E6 另找、替你挑找到了 [media] (R6.4 当前请求替你挑的); R6.8 清掉. 你挑的请求不改 */
    data class SearchFound(val ref: RequestRef, val media: EpisodeMedia) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord =
            record.onRequest(ref) {
                if (it.pick != null) it
                else it.copy(appPick = media, search = null, refetch = null, trouble = it.trouble?.takeUnless { t -> t.failWhy == FailWhy.NOT_ON_VERSION })
            }
    }

    /** 7.1b 手里没有的那条资源 (查到的、你挑的、替你挑的) 这一次没取成: 连着没取成的次数加一, [retryAtMillis] 以后再取 */
    data class RefetchFailed(val ref: RequestRef, val retryAtMillis: Long) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord =
            record.onRequest(ref) { it.copy(refetch = Refetch((it.refetch?.failures ?: 0) + 1, retryAtMillis)) }
    }

    /**
     * E7 这一集本机有了下好的一份 (要 (换) 的只认当前请求自己的那一份): R6.3 记交付 (跳过的也改成交付), 当前请求结束.
     * 规则定下时这一集是 [from]; 你在这期间又改成了要 (换) 的不改 (那一次的新份还没下好). 要 (换) 的只在规则定下时的那个请求 ([ref]) 还是当前请求时改
     */
    data class Delivered(val ref: RequestRef, val from: EpisodeState?) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord {
            if (record.state == EpisodeState.REPLACE && from != EpisodeState.REPLACE) return record
            if (record.state == EpisodeState.REPLACE && !record.isOn(ref)) return record
            return record.copy(state = EpisodeState.DELIVERED, request = null)
        }
    }

    /** E9 当前请求 ([ref]) 自己的那一份没了: R6.2 记跳过, 当前请求结束 (同 O6 取消). 交付过的不改 (R6.3); 你在这期间开了新请求的不改 */
    data class CopyGone(val ref: RequestRef) : EpisodeEdit {
        override fun applyTo(record: EpisodeRecord): EpisodeRecord {
            if (record.state == EpisodeState.DELIVERED || !record.isOn(ref)) return record
            return record.copy(state = EpisodeState.SKIP, request = null)
        }
    }
}

/** 存着的当前请求是 [ref] 那一个 (没存的照版本取当作编号 0) */
private fun EpisodeRecord.isOn(ref: RequestRef): Boolean {
    val stored = request ?: return ref.id == 0L
    return stored.id == ref.id && stored.chosenAt == ref.chosenAt
}

/**
 * 当前请求照 [change] 改, 只改规则定下时的那一个 ([ref], 7.1b): 存着的就是它; 或它是引擎的「照版本取」(编号 0) 而存着的没有、或是换了版本以前的照版本取
 * (规则那一刻已当它结束、开了新请求). 你在这期间开了新请求 (编号变了、你挑了) 的不改
 */
internal inline fun EpisodeRecord.onRequest(ref: RequestRef, change: (EpisodeRequest) -> EpisodeRequest?): EpisodeRecord {
    val stored = request
    val base = when {
        stored != null && stored.id == ref.id && stored.chosenAt == ref.chosenAt -> stored
        ref.id == 0L && (stored == null || stored.pick == null && stored.chosenAt != ref.chosenAt) ->
            EpisodeRequest(chosenAt = ref.chosenAt)
        else -> return this
    }
    return withRequest(change(base))
}
