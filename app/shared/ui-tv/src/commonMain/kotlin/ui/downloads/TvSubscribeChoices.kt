/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Immutable
import kotlinx.datetime.LocalDate
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SeriesWork
import me.him188.ani.app.domain.subscription.SeriesWorkFormat
import me.him188.ani.app.domain.subscription.SeriesWorkKind
import me.him188.ani.app.domain.subscription.SubjectAiring
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.estimateAiring
import me.him188.ani.app.domain.subscription.schedule.LocalRouteEpisodes
import me.him188.ani.app.domain.subscription.schedule.episodesOf
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.toLocalDateOrNull

/*
 * 逐部查看「下载」一行 (产品设计 §11 N1、O3) 与订阅弹窗上要推算的, 都是纯函数:
 * 「下载」一行这部作品要的 ([TvSubscribeOptions]: 打开下载时会下哪几集已播出的、勾选弹窗里一打开勾着哪几集), 弹窗里定的下载 ([TvDownloadPick]),
 * 标题下那一行 ([tvSubscribeHeadlineOf]) 与同系列 ([tvSubscribeSeriesEntries]).
 */

/**
 * 逐部查看里定的下载 (产品设计 O3 / O4): 开没开 [on], 开着时勾选弹窗里勾着的已播出集 [chosen] (null = 没动过勾, 照一打开勾着的).
 * 换成不下载时勾的留着, 换回自动下载照旧; 交给订阅的只是改了的那部分, 见 [TvSubscribeOptions.choiceOf].
 */
@Immutable
internal data class TvDownloadPick(val on: Boolean, val chosen: Set<Int>? = null) {
    /** 存下时的样子: 不下载的不带勾 */
    fun stored(): TvDownloadPick = if (on) this else Off

    companion object {
        /** 不下载 */
        val Off = TvDownloadPick(on = false)
    }
}

/**
 * 一部作品逐部查看「下载」一行要的: 打开下载时已播出的哪几集下 (「已全选（5 集）›」开的勾选弹窗).
 * 一打开勾的是当前用户档没看过的正片 (整机「下载已看剧集」勾上时看过的也勾), 看过的能自己勾上; 本机已有这一路下好的、订阅正在下的不重下 (锁着),
 * 下好的只有别的版本的 ([otherVersion]) 能勾: 勾上照当前版本另下一份, 原来的留着.
 *
 * @property finished 已完结 (没有以后播出的剧集)
 * @property hasAired 已经有集播出 (不是未开播; 读不出播到哪的照有)
 * @property aired 已播出的正片 (各集带本机怎么样了、看过没有), 按集的先后; 还没读出来、认不出是哪几集为 null
 * @property downloadWatched 整机「下载已看剧集」勾着: 看过的一打开也勾着; 没勾时看过的一打开不勾 (写「已看过」, 能勾上)
 * @property planned 能勾的里一打开勾着的 (领域层的选集表照记录给的: 跳过的、删掉的不勾); 读不出为 null (照 [pickedByDefault])
 * @property skipped 记录里跳过的几集 (勾选弹窗里没勾时写「不下载」)
 * @property deleted 交付过而本机已经没有了的几集: 勾选弹窗里写「已删除」(看过的也是), 一打开不勾, 看没看过都能勾, 勾上就重下
 * @property afterOn 下载开着、在打开以后播出的几集 (J2.5 照下, 看过的也下): 看没看过都能勾, 去掉勾就记「跳过」
 * @property localRoutes 本机下好的正片是从哪几路下的 (照它认 [otherVersion], 见 [forRoute])
 * @property otherVersion 本机下好的都是别的版本的几集 (跟弹窗上此刻的那一路比; 还没有版本、认不出时为空, 照锁着的)
 * @property replacing 已经要了照当前版本另下一份、还没下好的几集: 一打开勾着
 */
@Immutable
internal data class TvSubscribeOptions(
    val finished: Boolean,
    val hasAired: Boolean,
    val aired: List<TvDownloadEpisode>? = null,
    val downloadWatched: Boolean = false,
    val planned: Set<Int>? = null,
    val skipped: Set<Int> = emptySet(),
    val deleted: Set<Int> = emptySet(),
    val afterOn: Set<Int> = emptySet(),
    val localRoutes: List<LocalRouteEpisodes> = emptyList(),
    val otherVersion: Set<Int> = emptySet(),
    val replacing: Set<Int> = emptySet(),
) {
    /** 照弹窗上此刻的那一路 [route] (还没有、还在算为 null) 认本机下好的哪几集只有别的版本的 ([otherVersion]) */
    fun forRoute(route: PickedVersion?): TvSubscribeOptions {
        val others = if (route == null || localRoutes.isEmpty()) {
            emptySet()
        } else {
            val here = localRoutes.episodesOf(route.lineage)
            aired.orEmpty().filter { it.state == TvDownloadEpisodeState.DONE && it.episodeId !in here }.mapTo(LinkedHashSet()) { it.episodeId }
        }
        return if (others == otherVersion) this else copy(otherVersion = others)
    }

    /** 已播出而没有这一路的正片 (本机没有, 或下好的只有别的版本的 [otherVersion]), 按集的先后; 认不出是哪几集为 null */
    val missing: List<TvDownloadEpisode>? get() = aired?.filterNot { it.local && it.episodeId !in otherVersion }

    /**
     * 勾选弹窗里能勾的已播出剧集: [missing] 的都能勾 (看过的也能, 一打开勾不勾见 [plannedPicks]; 本机已有这一路的、订阅正在下的锁着), 按集的先后;
     * 认不出是哪几集为 null
     */
    val candidates: List<TvDownloadEpisode>? get() = missing

    /**
     * 读不出选集表 ([planned]) 时一打开勾着的: 没看过的, 「下载已看剧集」勾着时看过的也勾, 删过的、打开下载以后播出的看没看过都勾
     */
    private fun TvDownloadEpisode.pickedByDefault(): Boolean = downloadWatched || !watched || episodeId in deleted || episodeId in afterOn

    /** 「只选未看剧集」按下去勾着的: 能勾的里当前用户档没看过的 (看过的去掉勾, 打开下载以后播出的看过的也去掉); 下好了别的版本的不算, 要另下的自己勾 */
    val unwatchedPicks: Set<Int>
        get() = candidates.orEmpty().filterNot { it.watched || it.keepsOtherVersion }.mapTo(LinkedHashSet()) { it.episodeId }

    /** 下好的只有别的版本的, 也还没要另下一份: 一打开不勾 */
    private val TvDownloadEpisode.keepsOtherVersion: Boolean get() = episodeId in otherVersion && episodeId !in replacing

    /** 能勾的里有看过的: 勾选弹窗「全选」旁边才有「只选未看剧集」(都没看过时它同「全选」) */
    val hasWatchedCandidates: Boolean get() = candidates.orEmpty().any { it.watched }

    /** 已完结、已播出的都在本机: 「下载」一行只写「剧集都已在本机」(没有能下的) */
    val allLocal: Boolean get() = finished && missing?.isEmpty() == true

    /** 「下载」一行下面有「已播出的 N 集」那一行: 有能勾的已播出剧集 (本机没有的, 看过的也算) */
    val offersPick: Boolean get() = !candidates.isNullOrEmpty()

    /** 能勾的已播出剧集里照下载计划勾着的 (没改过勾时选集弹窗一打开勾的): [planned] 里的; 读不出计划时照 [pickedByDefault]; 下好了别的版本的不勾 */
    private val plannedPicks: Set<Int>
        get() = candidates.orEmpty().filter { !it.keepsOtherVersion && (planned?.contains(it.episodeId) ?: it.pickedByDefault()) }
            .mapTo(LinkedHashSet()) { it.episodeId }

    /** 照 [download] 下时勾选弹窗里勾着的 (能勾的里): 动过勾的照动成的 ([TvDownloadPick.chosen]), 没动过的照一打开的 ([plannedPicks]) */
    fun pickedOf(download: TvDownloadPick): Set<Int> {
        val chosen = download.chosen ?: plannedPicks
        return candidates.orEmpty().map { it.episodeId }.filterTo(LinkedHashSet()) { it in chosen }
    }

    /** 照 [download] 下时能勾的已播出剧集里没勾的有几集 (「可选 5 集，已选 3 集 ›」) */
    fun skippedCount(download: TvDownloadPick): Int = candidates.orEmpty().size - pickedOf(download).size

    /** 勾选弹窗里勾着 [picked] 时的下载: 自动下载, 勾着的就是要下的已播出集 (本机已有的锁着, 不在里面) */
    fun withPicked(picked: Set<Int>): TvDownloadPick = TvDownloadPick(on = true, chosen = picked)

    /**
     * 存的时候交给订阅的下载 (O3 / O4): 上一次存下的 (没存过是一打开的) 是 [since], 此刻是 [download].
     * - 跟 [since] 一样 (原样保存、只改版本): null, 下载不动 —— 开关关着时手动要的集也不会被清掉;
     * - 换成不下载: [DownloadChoice.Off];
     * - 原来关着、此刻打开: 交弹窗里能勾的各集的完整选择 (勾着的、没勾的都交). 订阅打开时会照它自己此刻算的「一打开勾着的」补,
     *   那份可能跟弹窗里显示的不一样 (别的用户档看过、弹窗打开后又存过), 交完整选择就只照显示的办; 锁着的 (本机已有、在下的) 不交;
     * - 原来开着的: 只交跟 [since] 比改了的勾 (勾上的、去掉勾的). 锁着的、没碰过的不交, 订阅那边不动它们.
     * 勾上的里下好的只有别的版本的 ([otherVersion]) 另外标出来, 订阅照当前版本另下一份.
     */
    fun choiceOf(download: TvDownloadPick, since: TvDownloadPick): DownloadChoice? {
        val now = download.stored()
        val before = since.stored()
        if (now == before) return null
        if (!now.on) return DownloadChoice.Off
        val picked = pickedOf(now)
        if (!before.on) {
            val editable = candidates.orEmpty().mapTo(LinkedHashSet()) { it.episodeId }
            return DownloadChoice.Auto(chosen = picked, unchosen = editable - picked, newCopies = picked intersect otherVersion)
        }
        val base = pickedOf(before)
        if (picked == base) return null
        val added = picked - base
        return DownloadChoice.Auto(chosen = added, unchosen = base - picked, newCopies = added intersect otherVersion)
    }
}

/** 订阅弹窗标题下那一行 (产品设计「两种弹窗」) */
@Immutable
internal sealed interface TvSubscribeHeadline {
    /**
     * 连载中: 已播出几集 ([aired], 数的是正片的集数, 不是序号: 第二季序号接着第一季的也从 1 数; 读不出分集为 0)、正片一共几集 ([total], 不知道为 null)
     */
    data class Airing(val aired: Int, val total: Int?) : TvSubscribeHeadline

    /** 未开播: 首播日期 ([date], 未定为 null) */
    data class NotAired(val date: LocalDate?) : TvSubscribeHeadline

    /** 已完结: 正片一共几集 ([total], 不知道为 null) */
    data class Finished(val total: Int?) : TvSubscribeHeadline

    /** 读不出播到哪: 不写 */
    data object Unknown : TvSubscribeHeadline
}

/** 照这部作品播到哪 [airing] (已播几集、一共几集)、首播日期 [airDate] 写标题下那一行 */
internal fun tvSubscribeHeadlineOf(airing: SubjectAiring?, airDate: PackedDate): TvSubscribeHeadline = when (airing?.state) {
    null -> TvSubscribeHeadline.Unknown
    AiringState.AIRING -> TvSubscribeHeadline.Airing(airing.aired, airing.total)
    AiringState.NOT_AIRED -> TvSubscribeHeadline.NotAired(airDate.toLocalDateOrNull())
    AiringState.FINISHED -> TvSubscribeHeadline.Finished(airing.total)
}

/**
 * 同系列作品里的一部: 名字 [title] (中文名, 没有时原名)、类型 [format]、播到哪 [airing] (按首播日期与集数推算)、首播日期 [airDate] (排先后)、
 * 正片集数 [episodes] (bangumi 写了才有)、原名 [originalName] 与封面 [image] (长按看的简介里写).
 */
@Immutable
internal data class TvSeriesEntry(
    val subjectId: Int,
    val title: String,
    val format: SeriesWorkFormat,
    val airing: AiringState,
    val airDate: PackedDate,
    val episodes: Int? = null,
    val originalName: String = "",
    val image: String = "",
)

/**
 * 订阅弹窗「同系列作品」那一排的几部 (产品设计「同系列」): [works] 里前传、续集一路走到底的各部与它们的番外、总集篇、剧场版、OVA、衍生作品 (相同世界观的不算;
 * 自己、宣传片、设置里隐藏的 NSFW 已经由 [me.him188.ani.app.domain.media.sourceprep.seriesWorksFlow] 去掉), 按首播先后, 日期未定的在后.
 * 播到哪照 [today] 推算 ([estimateAiring]).
 */
internal fun tvSubscribeSeriesEntries(works: List<SeriesWork>, today: LocalDate): List<TvSeriesEntry> =
    works.filter { it.kind != SeriesWorkKind.SAME_SETTING }
        .map { work ->
            val node = work.node
            val airing = node.estimateAiring(today)
            TvSeriesEntry(node.id, node.nameCn.ifBlank { node.name }, work.format, airing, node.airDate, node.episodes, node.name, node.imageLarge)
        }
        .sortedWith(compareBy<TvSeriesEntry> { !it.airDate.isValid }.thenBy { it.airDate })

