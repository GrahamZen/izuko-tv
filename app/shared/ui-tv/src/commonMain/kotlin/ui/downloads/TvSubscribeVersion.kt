/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.query.QueryHold
import androidx.compose.runtime.Immutable
import me.him188.ani.app.domain.media.cache.engine.TorrentVideoFile
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.schedule.SourceListing
import me.him188.ani.app.domain.subscription.schedule.VersionListView
import me.him188.ani.app.domain.subscription.schedule.VersionRow
import me.him188.ani.app.domain.subscription.view.ListedVersion
import me.him188.ani.app.domain.subscription.view.VersionChoices
import me.him188.ani.app.domain.subscription.view.VersionFit
import me.him188.ani.app.domain.subscription.view.VersionList
import me.him188.ani.app.domain.subscription.view.VersionUse
import me.him188.ani.datasources.api.Media

/**
 * 版本列表里的一个版本 (界面读的那一份): 读模型分好的一行 ([ListedVersion]: 查询中心的结果经选源服务分的版本, 带对偏好的结论与跟订阅记录的关系)
 * 换过来 ([toTvSubscribeVersion]), 订阅详情的版本列表、确认弹窗「指定版本」、单集选资源、版本详情都读它.
 *
 * @property key 线索的键 (同 [PickedVersion.key])
 * @property lineage 这个版本的线索 (指定它时交给读写层)
 * @property label 版本名 (字幕组 · 分辨率 · 语言、网盘的文件夹、在线的线路)
 * @property kind 类别 (BT / 在线 / 网盘)
 * @property sourceId 列到它的数据源; [sourceName] 是它的名字
 * @property latestSort 列到第几集; 不知道为空
 * @property delayHours 这条线索平常比电视晚多久 (小时, 早的为负); 不知道为 null
 * @property fit 对偏好的结论 (选源服务分的); 正在用的那一路这次没列到、照记录补的那一行为 null
 * @property excludedBy 已排除的原因; 没排除为 null
 * @property episodeSizeBytes 一集多大 (合集照集数均摊); 不知道为 null
 * @property batch 列到的那一条一条里不止一集 (BT 合集)
 * @property count 这一组几条资源 (几个站收录了它)
 * @property faster 比现在用的那一路更新更快 (只在连载中标)
 * @property item 这一集上这个版本最好的那条资源 (单集下载用的就是它); 照记录补的那一行为 null
 * @property use 正在用的那一行是怎么定的 (自动 / 指定); 别的行为 null
 * @property former 上次取消订阅前用的那一路
 * @property notRefreshed 这次没刷新: 资源都来自这次没答上来的站, 照那个站上一次查成的结果列着 (标「未刷新」, 见 [VersionRow.notRefreshed])
 * @property pinnable 能指定成整部的版本: 因不是这部、别的季、开播前很早就发了被排除的不能 (见 [me.him188.ani.app.domain.media.selection.Version.pinnable]); 照记录补的那一行能
 * @property file 单集资源列表里这一行是 [item] 种子里的哪个视频 (同一条资源对得上这一集的不止一个文件时每个一行, 见 TvSubscribeEpisodeFiles.kt); 别的为 null
 * @property localCopy 单集资源列表里照本机记录补的一行: 这一集本机的一份, 这次查到的列表里没有它 (见 TvSubscribeLocalCopies.kt); [item] 是那一份当初的资源
 */
@Immutable
internal data class TvSubscribeVersion(
    val key: String,
    val lineage: PlaybackLineage,
    val label: String,
    val kind: SourceCategory,
    val sourceId: String,
    val sourceName: String,
    val latestSort: String,
    val delayHours: Double?,
    val fit: VersionFit?,
    val excludedBy: MediaExclusionReason? = null,
    val episodeSizeBytes: Long? = null,
    val batch: Boolean = false,
    val count: Int = 1,
    val faster: Boolean = false,
    val item: Media? = null,
    val use: VersionUse? = null,
    val former: Boolean = false,
    val notRefreshed: Boolean = false,
    val pinnable: Boolean = true,
    val file: TorrentVideoFile? = null,
    val localCopy: Boolean = false,
) {
    /** 满足偏好 (照记录补的那一行不知道, 照满足算: 不压暗) */
    val matches: Boolean get() = fit == null || fit == VersionFit.PREFERRED

    /** 类别不在「数据源类型的先后」里 (版本列表上标「不在版本偏好里」) */
    val otherKind: Boolean get() = fit == VersionFit.OTHER_KIND
}

/** 读模型的一行换成界面的版本; 数据源的名字照这一次列的各个源 ([names]: id → 名字), 没有的写 id */
internal fun ListedVersion.toTvSubscribeVersion(names: Map<String, String>): TvSubscribeVersion {
    val row = row ?: return recordedVersion(recorded!!)
    val v = row.version
    return TvSubscribeVersion(
        key = v.key,
        lineage = v.lineage,
        label = v.name,
        kind = v.category,
        sourceId = v.mediaSourceId,
        sourceName = names[v.mediaSourceId] ?: v.mediaSourceId,
        latestSort = v.latestEpisode?.toString().orEmpty(),
        delayHours = row.delayMillis?.let { it / 3_600_000.0 },
        fit = fit,
        excludedBy = v.excludedBy.takeIf { fit == VersionFit.EXCLUDED },
        episodeSizeBytes = v.episodeSizeBytes,
        batch = v.batch,
        count = v.occurrences,
        faster = faster,
        item = v.best,
        use = use,
        former = former,
        notRefreshed = row.notRefreshed,
        pinnable = v.pinnable,
    )
}

/** 正在用的那一路这次没列到: 照订阅记的那一路 (线索、名字、类别) 补的一行 */
private fun ListedVersion.recordedVersion(picked: PickedVersion) = TvSubscribeVersion(
    key = picked.key, lineage = picked.lineage, label = picked.label, kind = picked.kind, sourceId = picked.lineage.mediaSourceId,
    sourceName = "", latestSort = "", delayHours = null, fit = null, count = 0, use = use, former = former,
)

/**
 * 一部番 (或一集) 列到的版本 (读模型的一份, 见 [VersionList]): 版本的行 [rows] (照列表的先后), 读模型分好组、每行带结论的 [choices], 在列没有 [listing]、
 * 这一集还没播出 [notAired]、列完的时刻 [listedAtMillis] (没列过为 0; 标题下写「3 小时前查的」)、过期了在重列 [expired],
 * 这一次列的各个源 [sources] (在查、查完 (或照存着的结果出)、查不成、冷却到几点). [listedAtMillis] 是数据查回来的时刻: 有源照存着的结果出时是其中最早那一份的.
 * [unanswered]: 最近一次列的时候外站没答上来 (只有本机缓存、设备上的文件夹答了也是), 行照上一次列到的 (没列到过的照本机答的), 不算查完了没有版本; 下次打开再列.
 * [partial]: 这一次有外站答上来、也有外站没答上来 (没答上来的站照它上一次的结果列着, 那几行 [TvSubscribeVersion.notRefreshed]), 不算列完; 下次打开再列.
 * [unlisted]: 整部的列表首播过了却没有能查的集 (连载中而正片都没写播出日期是 [MissReason.UNDATED], 同订阅), 不查; 列表空着时照它写为什么.
 * [episodeId]: 列的是哪一集 (整部的列最新播出的那一集; 同 [VersionListView.episodeId]); 不知道为 null. 认标题的季数存不存疑照它 (见 TvSubscribeSeasonMismatch.kt).
 */
@Immutable
internal data class TvSubscribeVersions(
    val rows: List<VersionRow> = emptyList(),
    val episodeId: Int? = null,
    val listing: Boolean = false,
    val notAired: Boolean = false,
    val unlisted: MissReason? = null,
    val listedAtMillis: Long = 0,
    val expired: Boolean = false,
    val sources: List<SourceListing> = emptyList(),
    val unanswered: Boolean = false,
    val partial: Boolean = false,
    val choices: TvSubscribeVersionChoices = TvSubscribeVersionChoices(current = null, matched = emptyList(), below = emptyList()),
    /** 「本机已下载」那一行的那一路本机下好了几集 (见 [VersionListView.localEpisodes]) */
    val localEpisodes: Int = 0,
) {
    /** 在查的源被全局的挡停着 (没网、内存低、播放页开着) 时是哪一种; 没停为 null */
    val pausedBy: QueryHold? get() = sources.firstNotNullOfOrNull { (it as? SourceListing.Searching)?.heldBy }

    /** 这一次真发请求的源有几个: 照存着的结果出的、开查时就在冷却里的不算 (同 [VersionListView.fetchingCount]) */
    val fetching: Int get() = sources.count { it.sendsRequests }

    /** 其中查完了几个: 查成、查不成都算 (这一次发了请求被拦下的是查不成; 同 [VersionListView.fetchedCount]) */
    val fetched: Int get() = sources.count { it.sendsRequests && it !is SourceListing.Searching }

    /** [kind] 这一类要查几个源 */
    fun totalOf(kind: SourceCategory): Int = sources.count { it.category == kind }

    /** [kind] 这一类查不成的 (报错、冷却中、要登录网盘才查得了) */
    fun failedOf(kind: SourceCategory): Int = sources.count {
        it.category == kind && (it is SourceListing.Failed || it is SourceListing.Cooling || it is SourceListing.NeedsLogin)
    }

    /** [kind] 这一类要登录网盘才查得了的 (没登录或登录过期, 这回没查) */
    fun needsLoginOf(kind: SourceCategory): Int = sources.count { it.category == kind && it is SourceListing.NeedsLogin }

    /** [kind] 这一类冷却到最晚的那个时刻; 没有冷却的为 null */
    fun coolingUntilOf(kind: SourceCategory): Long? =
        sources.filterIsInstance<SourceListing.Cooling>().filter { it.category == kind }.maxOfOrNull { it.untilMillis }

    /** 没被排除的版本里满足偏好的几个与其余几个 (偏好弹窗底下那一句) */
    fun preferredAndOthers(): Pair<Int, Int> {
        val fits = rows.map { VersionFit.of(it.version) }.filter { it != VersionFit.EXCLUDED }
        val preferred = fits.count { it == VersionFit.PREFERRED }
        return preferred to fits.size - preferred
    }

}

/** 读模型分好的几组换成界面的 */
internal fun VersionChoices.toTvSubscribeVersionChoices(names: Map<String, String>): TvSubscribeVersionChoices =
    TvSubscribeVersionChoices(
        current = current?.toTvSubscribeVersion(names),
        matched = matched.map { it.toTvSubscribeVersion(names) },
        below = below.map { it.toTvSubscribeVersion(names) },
        currentMissing = current?.missing == true,
        excluded = excluded.map { it.toTvSubscribeVersion(names) },
        local = local?.toTvSubscribeVersion(names),
    )

/** 读模型的一份版本列表换成界面的; 数据源的名字照这一次列的各个源 */
internal fun VersionList.toTvSubscribeVersions(): TvSubscribeVersions {
    val view = listing
    return TvSubscribeVersions(
        rows = view.rows,
        episodeId = view.episodeId,
        listing = view.listing,
        notAired = view.notAired,
        unlisted = view.unlisted,
        listedAtMillis = view.listedAtMillis ?: 0,
        expired = view.expired,
        sources = view.sources,
        unanswered = view.unanswered,
        partial = view.partial,
        choices = choices.toTvSubscribeVersionChoices(view.sources.associate { it.mediaSourceId to it.name }),
        localEpisodes = view.localEpisodes,
    )
}

/** 这个源这一次真发请求: 不是照存着的结果出的, 也不是开查时就在冷却里或要登录网盘 */
private val SourceListing.sendsRequests: Boolean
    get() = this !is SourceListing.Cooling && this !is SourceListing.NeedsLogin && (this as? SourceListing.Done)?.storedAtMillis == null

/** 版本列表一打开、还没读到时的样子: 在列 */
internal val TV_SUBSCRIBE_VERSIONS_READING = TvSubscribeVersions(listing = true)
