/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.app.domain.media.continuation.DriveFolderLineage
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.continuation.TorrentReleaseGroup
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.continuation.encodedKey
import me.him188.ani.app.domain.media.selector.MaybeExcludedMedia
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.mediasource.codec.MediaSourceTier
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.SubtitleLanguage
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

/** 一个版本对这套偏好的结果 */
enum class VersionStanding {
    /**
     * 满足偏好: 只按偏好挑也挑得出它里面的一条 (类别在「数据源类型的先后」里 ([Version.kindListed]), 分辨率、字幕语言对得上;
     * 这部作品播放时记下的字幕组、分辨率、字幕语言、数据源都对得上, 同播放时自动选源的偏好内候选)
     */
    PREFERRED,

    /** 没被排除, 但不满足偏好: 类别不在「数据源类型的先后」里 ([Version.kindListed] 为 false), 或类别在而别的对不上 */
    NOT_PREFERRED,

    /** 这一集在这条线索上的资源都被选源器排除了 */
    EXCLUDED,
}

/** 不满足偏好的版本 ([VersionStanding.NOT_PREFERRED]) 差在哪 (见 [Version.mismatches]); 订阅记下没有版本的原因时也存它 */
@Serializable
enum class VersionMismatch {
    /** 类别不在「数据源类型的先后」里 */
    KIND,

    /** 分辨率不在偏好里 */
    RESOLUTION,

    /** 字幕语言不在偏好里 */
    LANGUAGE,
}

/**
 * 一个版本: 一条线索上这一集的资源, 见 [SourceSelectionService.versions].
 *
 * @property key 线索的键 ([encodedKey]), 判两个版本是不是同一个
 * @property name 给人看的名字: 字幕组、网盘里的发布名与位置、站点的线路 (见 [versionNameOf])
 * @property media 这一集在这条线索上的资源, 选源器排好的先后 (被排除的在后)
 * @property best 这个版本里最想要的那条: 偏好内挑出来的; 没有就是没被排除的里排最前的; 全被排除时是最接近能用的那条 ([closestToUsable])
 * @property excludedBy 整个版本被排除时 [best] 的原因
 * @property kindListed 这个版本的类别在这套偏好的「数据源类型的先后」里 (同 [VersionStanding.PREFERRED] 判类别的那一处, 见 KindOrder.allows);
 *   先后不限、不归类的源都算在里面
 * @property episodeSizeBytes 一集多大: 合集按集数摊; 不知道大小为 null
 * @property batch [best] 是合集 (一个种子里几集)
 * @property latestEpisode 结果里这条线索上出到的最大一集 (含别的集的资源), 写季内集号的线索换成这部作品的集号 ([LineageNumbering]); 认不出集号为 null
 * @property occurrences 这一集在这条线索上搜到几条 (几个站收了同一个种子算几次)
 * @property episodesCovered 结果里这条线索上有的不同正片集数 (含别的集的资源; 认不出集号的整季包当全有, 为 [Int.MAX_VALUE])
 * @property coveredEpisodes 结果里这条线索上的资源写明了的正片集号 (含别的集的资源; 合集只算它写着的几集, 集号同 [latestEpisode] 换成这部作品的);
 *   认不出集号的整季包不在里面 (看 [episodesCovered])
 * @property preferenceRank 偏好内的版本 [best] 在这套偏好里排第几档; 偏好外、被排除的为 null
 * @property behind 还没发这一集: 上一集有, 这一集在这条线索上还没有 (见 [SourceSelectionService.versions] 的 `previous`);
 *   这时 [media]、[best]、[standing] 都照上一集
 * @property mismatches 不满足偏好的版本 [best] 差在哪; 满足偏好的、被排除的为空
 * @property releasedAt 结果里这条线索上各集最早的发布时刻 (只算单集的资源, 发布时刻不知道的不算; 集号同 [latestEpisode] 换成这部作品的):
 *   订阅照它算这一路平常比播出晚多久 (见 rules.VersionRules.recentLagsOf)
 * @property pinnable 能不能指定成整部的版本 (订阅设计 J1.4): 因「不是这部」「别的季」「开播前很早就发了」被排除的不能 (照 J1.4 核对永远取不到集),
 *   列在「已排除」里写原因; 因偏好被排除的 (排除的字幕组、标题词、没字幕) 与没被排除的能
 */
data class Version(
    val lineage: PlaybackLineage,
    val key: String,
    val name: String,
    val category: SourceCategory,
    val mediaSourceId: String,
    val tier: MediaSourceTier?,
    val media: List<Media>,
    val best: Media,
    val standing: VersionStanding,
    val excludedBy: MediaExclusionReason?,
    val kindListed: Boolean,
    val episodeSizeBytes: Long?,
    val batch: Boolean,
    val latestEpisode: EpisodeSort?,
    val occurrences: Int,
    val episodesCovered: Int = 0,
    val preferenceRank: PreferenceRank? = null,
    val behind: Boolean = false,
    val mismatches: Set<VersionMismatch> = emptySet(),
    val releasedAt: Map<EpisodeSort, Long> = emptyMap(),
    val coveredEpisodes: Set<EpisodeSort> = emptySet(),
    /** 这行实际合并进来的其它版本键。订阅列表照它认当前版本与上次使用，不影响选源或下载用的线索。 */
    internal val mergedKeys: Set<String> = emptySet(),
) {
    val pinnable: Boolean get() = excludedBy !in NOT_THIS_WORK
}

/** 照作品、季核对就不是这一部这一季的排除原因: 这样被排除的版本不能指定 ([Version.pinnable]) */
private val NOT_THIS_WORK: Set<MediaExclusionReason> = setOf(
    MediaExclusionReason.SubjectNameMismatch,
    MediaExclusionReason.FromSequelSeason,
    MediaExclusionReason.FromSeriesSeason,
    MediaExclusionReason.PublishedBeforeAiring,
)

/**
 * 整个版本都被排除时写哪条原因: 取这一集里最接近能用的那条, 表里越靠前越接近.
 * 看不出含哪几集的分卷可能就有这一集, 排最前; 其余照 [MediaExclusionReason] 里的先后. 表里没有的排最后.
 */
private val EXCLUSION_CLOSENESS: List<KClass<out MediaExclusionReason>> = listOf(
    MediaExclusionReason.UnknownVolumeEpisodes::class,
    MediaExclusionReason.EpisodeMismatch::class,
    MediaExclusionReason.ExcludedAlliance::class,
    MediaExclusionReason.ExcludedTitle::class,
    MediaExclusionReason.MediaWithoutSubtitle::class,
    MediaExclusionReason.UnsupportedByPlatformPlayer::class,
    MediaExclusionReason.FromSequelSeason::class,
    MediaExclusionReason.FromSeriesSeason::class,
    MediaExclusionReason.PublishedBeforeAiring::class,
    MediaExclusionReason.SubjectNameMismatch::class,
    MediaExclusionReason.CacheNotReady::class,
)

/** [excluded] 里最接近能用的那条 (见 [EXCLUSION_CLOSENESS]); 一样接近的取排在前面的 */
internal fun closestToUsable(excluded: List<MaybeExcludedMedia.Excluded>): MaybeExcludedMedia.Excluded =
    excluded.minBy { entry -> EXCLUSION_CLOSENESS.indexOf(entry.exclusionReason::class).let { if (it < 0) EXCLUSION_CLOSENESS.size else it } }

/** 线索的类别: 种子 → BT, 网盘的文件夹与分享 → 网盘, 在线源的线路 → 在线 */
val PlaybackLineage.category: SourceCategory
    get() = when (this) {
        is TorrentLineage -> SourceCategory.BT
        is DriveShareLineage, is DriveFolderLineage -> SourceCategory.DRIVE
        is WebSourceLineage -> SourceCategory.WEB
    }

/**
 * 版本给人看的名字: BT 是字幕组、分辨率与字幕语言 (「喵萌奶茶屋 1080P 简中」), 在线是数据源与线路 (「ANi (直链) · ANi」),
 * 网盘同 BT 的写法, 发布名从文件认 (「NoxiaAI 4K 简中」, 见 [driveNameOf]). [sourceName] 是数据源的名字, 不知道为 null.
 */
internal fun versionNameOf(lineage: PlaybackLineage, best: Media, sourceName: String?): String = when (lineage) {
    is TorrentLineage -> listOf(
        TorrentReleaseGroup.label(lineage.alliance.ifBlank { best.properties.alliance }),
        lineage.resolution,
        lineage.subtitleLanguageIds.joinToString("") { SubtitleLanguage.tryParse(it)?.displayName ?: it },
    ).filter { it.isNotBlank() }.joinToString(" ")

    is WebSourceLineage -> listOf(sourceName ?: lineage.subjectName, lineage.channel).filter { it.isNotBlank() }.joinToString(" · ")
    // 认不出发布名时用所在文件夹的名字, 分享没有文件夹时用它在站点上的剧名
    is DriveShareLineage -> driveVersionNameOf(best, lineage.share.path.lastOrNull().orEmpty().ifBlank { lineage.share.siteTitle }, sourceName)
    is DriveFolderLineage -> driveVersionNameOf(best, lineage.folder.path.lastOrNull().orEmpty(), sourceName)
}.ifBlank { sourceName.orEmpty() }.ifBlank { best.originalTitle }

private fun driveVersionNameOf(best: Media, fallback: String, sourceName: String?): String =
    driveNameOf(best.originalTitle, fallback, best.properties.resolution, best.properties.subtitleLanguageIds, sourceName)

/**
 * 一集多大: 合集按它含的集数摊; 没列集号的 (整季包) 按这部的正片集数 [mainEpisodes] 摊, 也不知道时不知道 (不当整包是一集, 免得算成大得出格).
 * 不知道大小为 null.
 */
internal fun episodeSizeOf(media: Media, batch: Boolean, mainEpisodes: Int? = null): Long? {
    val size = media.properties.size.inBytes.takeIf { it > 0 } ?: return null
    if (!batch) return size
    val episodes = media.episodeRange?.knownSorts?.count()?.takeIf { it > 0 } ?: mainEpisodes ?: return null
    return size / episodes.coerceAtLeast(1)
}

/** 资源是合集: 一个种子里几集 (线索记着合集, 或范围里不止一集) */
internal fun isBatch(lineage: PlaybackLineage, media: Media): Boolean =
    (lineage as? TorrentLineage)?.packMediaId != null || media.episodeRange?.hasSeveralEpisodes() == true

private fun EpisodeRange.hasSeveralEpisodes(): Boolean = knownSorts.take(2).count() > 1
