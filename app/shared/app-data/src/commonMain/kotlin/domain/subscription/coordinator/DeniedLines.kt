package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.serialization.Serializable
import me.him188.ani.app.domain.media.download.supervisor.RequestStatus
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.subscription.rules.DeadMedia
import me.him188.ani.app.domain.subscription.rules.EpisodeView
import me.him188.ani.app.domain.subscription.rules.RuleInput
import me.him188.ani.app.domain.subscription.rules.excludedMediaOf
import me.him188.ani.app.domain.subscription.rules.lineKeyOf
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days

/**
 * 这台设备上下不了的在线线路 (J6.7): 应用挑的那条在建下载时视频服务器明确拒绝 ([why]: 地区不允许、拒绝访问), 这条线路 (源 + 线路) 上的
 * 应用不再拿来建下载 (查版本、顺着这一路看、只跟着不下的集照旧认它), 到 [retryAtMillis] 再让一集去试; 从 [sinceMillis] 起记着.
 * 只记被拒到几点; 此刻有没有哪一集在试每一轮照下载那边现算 ([DeniedLines.tries]), 不另记.
 */
@Serializable
data class DeniedLine(val why: FailWhy, val sinceMillis: Long, val retryAtMillis: Long)

/** 在一条被拒线路上试着的那一集: 第 [subjectId] 部第 [episodeId] 集 */
data class LineTry(val subjectId: Int, val episodeId: Int)

internal object DeniedLines {
    /** 被拒以后隔多久再试一次 */
    val RETRY: Duration = 1.days

    /** 交给下载那边这么久还没下到字节的 (排着没建出来、建了不动) 不再算在试: 它自己照旧排着, 别的集能试 */
    val TRY_HOLD: Duration = 1.days

    /** 这几种下不成说的是这条线路在这台设备上下不了, 不是这一条资源的事 (链接失效、一时出错是单条资源的事) */
    fun deniable(why: FailWhy): Boolean = why == FailWhy.REGION_DENIED || why == FailWhy.FORBIDDEN

    /**
     * 此刻各条被拒线路上在试的那几集 (现算): 下载那边存着的请求 ([requests]: 交了、没撤回的, 不论哪一部、你挑的也算) 里资源在这条线路上的,
     * 交过去不到 [TRY_HOLD] 或那一份 ([copies] 里这一回建的) 已经下到了字节. 请求一撤 (取消、关下载、不订了、换了别的) 就不在里面
     */
    fun tries(lines: Map<String, DeniedLine>, requests: List<RequestStatus>, copies: List<SupervisedDownload>?, now: Long): Map<String, Set<LineTry>> {
        if (lines.isEmpty()) return emptyMap()
        val byCacheId = copies.orEmpty().associateBy { it.cacheId }
        val result = HashMap<String, MutableSet<LineTry>>()
        for (status in requests) {
            val key = lineKeyOf(status.request.media)?.takeIf { it in lines } ?: continue
            val copy = status.cacheId?.let { byCacheId[it] }
            val moved = copy != null && (copy.finished || copy.progress > 0f)
            if (!moved && now - status.submittedAtMillis >= TRY_HOLD.inWholeMilliseconds) continue
            result.getOrPut(key) { HashSet() } += LineTry(status.request.subjectId, status.episodeId)
        }
        return result
    }

    /** 此刻给 [subjectId] 第 [episodeId] 集挑来下载时不要的线路: 还没到再试时刻的, 与到了但别的集在试的 ([tries]) */
    fun blockedFor(lines: Map<String, DeniedLine>, tries: Map<String, Set<LineTry>>, subjectId: Int, episodeId: Int, now: Long): Set<String> =
        lines.filter { (key, line) ->
            val trying = tries[key].orEmpty()
            line.retryAtMillis > now || trying.isNotEmpty() && LineTry(subjectId, episodeId) !in trying
        }.keys

    /** [subjectId] 那一部各集 ([episodeIds]) 此刻挑来下载时不要的线路 (见 [blockedFor]; 没有的集不列) */
    fun blockedByEpisode(
        lines: Map<String, DeniedLine>,
        tries: Map<String, Set<LineTry>>,
        subjectId: Int,
        episodeIds: List<Int>,
        now: Long,
    ): Map<Int, Set<String>> {
        if (lines.isEmpty()) return emptyMap()
        return episodeIds.associateWith { blockedFor(lines, tries, subjectId, it, now) }.filterValues { it.isNotEmpty() }
    }

    /** [key] 那条线路又被拒 ([why]): 从此刻起再等 [RETRY] */
    fun denied(lines: Map<String, DeniedLine>, key: String, why: FailWhy, now: Long): Map<String, DeniedLine> =
        lines + (key to DeniedLine(why, lines[key]?.sinceMillis ?: now, now + RETRY.inWholeMilliseconds))

    /** 这条线路上有一份 (哪一部、谁挑的都算) 下到了字节或下好了: 这台设备上能下, 去掉 */
    fun working(lines: Map<String, DeniedLine>, requests: List<RequestStatus>, copies: List<SupervisedDownload>?): Map<String, DeniedLine> {
        if (lines.isEmpty() || copies == null) return lines
        val byCacheId = copies.associateBy { it.cacheId }
        val works = requests.mapNotNullTo(HashSet()) { status ->
            val copy = status.cacheId?.let { byCacheId[it] } ?: return@mapNotNullTo null
            lineKeyOf(status.request.media)?.takeIf { copy.finished || copy.progress > 0f }
        }
        return if (works.none { it in lines }) lines else lines - works
    }
}

/** 给 [view] 那一集挑时不要的: 失效的 (R6.5) 与这台设备上下不了的线路 ([DeniedLines.blockedFor]) */
internal fun RuleInput.excludedWithLines(view: EpisodeView, lines: Map<String, DeniedLine>, tries: Map<String, Set<LineTry>>, now: Long): DeadMedia =
    excludedMediaOf(view).copy(lines = DeniedLines.blockedFor(lines, tries, subjectId, view.episodeId, now))
