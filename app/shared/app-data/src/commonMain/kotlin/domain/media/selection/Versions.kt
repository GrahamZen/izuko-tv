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
import kotlin.reflect.KClass

/** 一个版本对这套偏好的结果 */
enum class VersionStanding {
    /** 满足偏好: 只按偏好挑也挑得出它里面的一条 (类别在「数据源类型的先后」里 ([Version.kindListed]), 分辨率、字幕语言对得上) */
    PREFERRED,

    /** 没被排除, 但不满足偏好: 类别不在「数据源类型的先后」里 ([Version.kindListed] 为 false), 或类别在而别的对不上 */
    NOT_PREFERRED,

    /** 这一集在这条线索上的资源都被选源器排除了 */
    EXCLUDED,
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
 * @property latestEpisode 结果里这条线索上出到的最大一集 (含别的集的资源); 认不出集号为 null
 * @property occurrences 这一集在这条线索上搜到几条 (几个站收了同一个种子算几次)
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
)

/**
 * 整个版本都被排除时写哪条原因: 取这一集里最接近能用的那条, 表里越靠前越接近.
 * 看不出含哪几集的分卷可能就有这一集, 排最前; 其余照 [MediaExclusionReason] 里的先后. 表里没有的排最后.
 */
private val EXCLUSION_CLOSENESS: List<KClass<out MediaExclusionReason>> = listOf(
    MediaExclusionReason.UnknownVolumeEpisodes::class,
    MediaExclusionReason.EpisodeMismatch::class,
    MediaExclusionReason.SingleEpisodeForCompleteSubject::class,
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
 * 网盘是文件认出的发布名, 后面补上分享在站点上的剧名 (没有时是分享里的路径) 或自己网盘里的文件夹路径 (见 [driveNameOf]).
 * [sourceName] 是数据源的名字, 不知道为 null.
 */
internal fun versionNameOf(lineage: PlaybackLineage, best: Media, sourceName: String?): String = when (lineage) {
    is TorrentLineage -> listOf(
        TorrentReleaseGroup.label(lineage.alliance.ifBlank { best.properties.alliance }),
        lineage.resolution,
        lineage.subtitleLanguageIds.joinToString("") { SubtitleLanguage.tryParse(it)?.displayName ?: it },
    ).filter { it.isNotBlank() }.joinToString(" ")

    is WebSourceLineage -> listOf(sourceName ?: lineage.subjectName, lineage.channel).filter { it.isNotBlank() }.joinToString(" · ")
    is DriveShareLineage -> driveNameOf(best.originalTitle, lineage.share.siteTitle.ifBlank { lineage.share.path.joinToString("/") }, lineage.share.path.lastOrNull())
    is DriveFolderLineage -> driveNameOf(best.originalTitle, lineage.folder.path.joinToString("/"), null)
}.ifBlank { sourceName.orEmpty() }.ifBlank { best.originalTitle }

/**
 * 网盘版本的名字: 资源标题 [title] 里认出的发布名 (见 [driveReleaseNameOf]; 认不出时用所在文件夹的名字 [folder]) 在前,
 * 分享在站点上的剧名或文件夹路径 [place] 补在后面: 同一个分享里几个发布各成一个版本时名字分得开.
 */
internal fun driveNameOf(title: String, place: String, folder: String?): String {
    val release = driveReleaseNameOf(title).ifBlank { folder.orEmpty() }
    return listOf(release, place).filter { it.isNotBlank() }.distinct().joinToString(" · ")
}

/**
 * 网盘资源标题 (「分享在站点上的剧名 / 文件夹 / 文件名」, 自己网盘是「文件夹 / 文件名」) 里的发布名: 从文件名往前, 每一段开头方括号里的
 * (「[LoliHouse] 黑暗召唤师… - 05 [WebRip 1080p]」→「LoliHouse」). 不算发布名的: 方括号里只是集数、分辨率、季、月份的;
 * 方括号里是存放的地方的 (「[某某网盘]番名」); 方括号后面紧跟冒号的是栏目名 (分享标题「【标题】：孤独摇滚！ (2022) 1080P 全集」). 认不出为空.
 */
internal fun driveReleaseNameOf(title: String): String {
    for (part in title.split(" / ").asReversed()) {
        val bracket = LEADING_BRACKET.find(part.trim()) ?: continue
        if (bracket.groups[2] != null) continue
        val name = bracket.groupValues[1].trim()
        if (name.isNotEmpty() && !NOT_A_RELEASE.matches(name)) return TorrentReleaseGroup.label(name)
    }
    return ""
}

/** 开头的方括号, 第 2 组是紧跟着的冒号 (有冒号时是栏目名) */
private val LEADING_BRACKET = Regex("""^[\[【]([^\]】]{1,40})[\]】]\s*([:：])?""")

/** 开头方括号里不是发布名的: 集数、分辨率、季 (S01、第二季)、月份 (10月新番)、存放的地方 (以「网盘」「云盘」结尾的) */
private val NOT_A_RELEASE = Regex("""(?i)\d+|\d{3,4}[pi]|[48]k|s\d+(e\d+)?|第.{1,3}[季期]|\d{1,2}月.*|.*(网盘|網盤|云盘|雲端硬碟)""")

/** 一集多大: 合集按它含的集数摊 (认不出几集的按出到的最大集号摊); 不知道大小为 null */
internal fun episodeSizeOf(media: Media, batch: Boolean): Long? {
    val size = media.properties.size.inBytes.takeIf { it > 0 } ?: return null
    if (!batch) return size
    val range = media.episodeRange
    val episodes = range?.knownSorts?.count()?.takeIf { it > 0 }
        ?: range?.knownSorts?.maxOrNull()?.number?.toInt()
        ?: 1
    return size / episodes.coerceAtLeast(1)
}

/** 资源是合集: 一个种子里几集 (线索记着合集, 或范围里不止一集) */
internal fun isBatch(lineage: PlaybackLineage, media: Media): Boolean =
    (lineage as? TorrentLineage)?.packMediaId != null || media.episodeRange?.hasSeveralEpisodes() == true

private fun EpisodeRange.hasSeveralEpisodes(): Boolean = knownSorts.take(2).count() > 1
