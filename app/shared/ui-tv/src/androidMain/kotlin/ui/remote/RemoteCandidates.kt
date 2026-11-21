/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.domain.media.selector.MaybeExcludedMedia
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.UnsafeOriginalMediaAccess
import me.him188.ani.app.domain.media.selector.blocksSelection
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveRegistry
import me.him188.ani.app.domain.mediasource.clouddrive.DriveVideoBitrates
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.media_selector_item_cache_not_ready
import me.him188.ani.app.ui.lang.media_selector_item_excluded_alliance
import me.him188.ani.app.ui.lang.media_selector_item_excluded_title
import me.him188.ani.app.ui.lang.media_selector_item_published_before_airing
import me.him188.ani.app.ui.lang.media_selector_item_volume_episodes_unknown
import me.him188.ani.app.ui.lang.media_selector_item_no_subtitle
import me.him188.ani.app.ui.lang.media_selector_item_season_mismatch
import me.him188.ani.app.ui.lang.media_selector_item_single_episode_resource
import me.him188.ani.app.ui.lang.media_selector_item_subject_title_mismatch
import me.him188.ani.app.ui.lang.media_selector_item_unsupported_playback
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.isLowEffort
import org.koin.mp.KoinPlatform
import kotlin.reflect.KClass

/**
 * 候选资源列表的 JSON, 「播放器」标签 ([RemotePlayerHandle]) 与缓存页 ([RemoteCache]) 共用: 两边给的都是选择器的
 * `filteredCandidates` (放行的 / 被排除的), 手机上是同一种列表 —— 按数据源分组、每源最多 [MAX_ITEMS_PER_SOURCE] 条、
 * 分辨率 / 字幕 / 字幕组下拉筛选、可显示被排除的及原因.
 */
@OptIn(UnsafeOriginalMediaAccess::class)
internal object RemoteCandidates {
    /** 每个数据源最多列这么多条; BT 源一搜几百条, 手机上翻不完也没意义, 其余让用户在电视上看. */
    const val MAX_ITEMS_PER_SOURCE = 40

    /**
     * 写入 `excludedCount` / `filters` / `groups`.
     *
     * 默认只列选择规则放行的 (Included); 勾了「显示被排除的」再加上 Excluded (附原因, 排在放行的后面).
     * 下拉筛选在截断之前做 —— 每个源最多 [MAX_ITEMS_PER_SOURCE] 条是筛选**之后**的, 不会漏掉符合条件的.
     * 下拉的选项与计数按「当前范围」(是否含被排除的) 算, 不受下拉本身影响, 选了一项其余选项不会消失.
     *
     * @param sourceOrder 分组顺序 (数据源列表的顺序); 缓存 (已下载好的) 若有, 放最前面
     * @param selected 当前选中的那个: 截断时挪到最前, 保证手机上看得到
     */
    fun JsonObjectBuilder.putCandidates(
        all: List<MaybeExcludedMedia>,
        sourceOrder: List<String>,
        sourceName: (sourceId: String, sample: Media) -> String,
        filter: RemoteMediaFilter,
        selected: Media? = null,
    ) {
        put("excludedCount", all.count { it is MaybeExcludedMedia.Excluded })
        val scope = if (filter.showExcluded) all else all.filter { it is MaybeExcludedMedia.Included }
        putJsonObject("filters") {
            putOptions("resolution", scope.map { it.original.properties.resolution }, { it }, ::resolutionRank)
            putOptions("subtitle", scope.flatMap { it.original.properties.subtitleLanguageIds }, ::subtitleLabel)
            putOptions("alliance", scope.map { it.original.properties.alliance }, { it })
        }
        val candidates = scope.filter { filter.accepts(it.original) }
            .sortedBy { if (it is MaybeExcludedMedia.Included) 0 else 1 } // 稳定排序: 各自保持原顺序
        val reasonTexts = if (candidates.any { it.exclusionReason != null }) loadReasonTexts() else emptyMap()

        val byId = candidates.groupBy { it.original.mediaSourceId }
        val order = buildList {
            byId.keys.filter { id -> byId.getValue(id).first().original.kind == MediaSourceKind.LocalCache }
                .let { addAll(it) }
            sourceOrder.filter { it in byId && it !in this }.let { addAll(it) }
            byId.keys.filter { it !in this }.let { addAll(it) }
        }
        putJsonArray("groups") {
            for (sourceId in order) {
                val list = byId[sourceId].orEmpty()
                if (list.isEmpty()) continue
                val selectedEntry = list.firstOrNull { it.original == selected }
                // 网页上对这个源勾了「显示全部」: 不截断
                val cap = if (sourceId == filter.fullSource) Int.MAX_VALUE else MAX_ITEMS_PER_SOURCE
                val shown = if (list.size <= cap) list else {
                    val head = list.take(cap)
                    if (selectedEntry != null && selectedEntry !in head) listOf(selectedEntry) + head.dropLast(1) else head
                }
                addJsonObject {
                    put("id", sourceId)
                    put("name", sourceName(sourceId, list.first().original))
                    // 网页按类型把候选分成可各自收起的几段 (本地 / 网盘 / 在线 / BT), BT 一搜几百条, 不该挡在在线源前面.
                    // 网盘的资源也是在线类型, 按播放地址是不是网盘的认出来, 同电视选源面板单独一段; 本机、局域网上的文件
                    // (本地文件夹、局域网 WebDAV, 见 CloudDriveProtocol.mediaLocation) 与本地缓存同在「本地」那段
                    put(
                        "kind",
                        when (list.first().original.kind) {
                            MediaSourceKind.LocalCache -> "cache"
                            MediaSourceKind.BitTorrent -> "bt"
                            else -> when {
                                list.first().original.location.isLowEffort() -> "local"
                                isCloudDriveMedia(list.first().original) -> "drive"
                                else -> "web"
                            }
                        },
                    )
                    put("total", list.size)
                    put("more", list.size - shown.size)
                    putJsonArray("items") {
                        for (entry in shown) addJsonObject {
                            putMedia(entry.original)
                            entry.exclusionReason?.let { reason ->
                                put("excluded", true)
                                put("reason", reasonTexts[reason::class] ?: reason.toString())
                                // 硬性不可用 (缓存还没下完) 电视上也不许选; 其余被排除的都能手动选
                                put("blocked", reason.blocksSelection)
                            }
                            // 匹配结果: 自动选源为什么挑了这条 / 为什么没挑它, 看这三项比看排除原因直观
                            // (排除原因只在被排除时才有). 条目名是模糊还是精确匹配上的、集号按 ep 还是 sort 对上的、
                            // 以及 0~100 的相似度 —— 「自动选源播错动画」那类问题就靠它定位.
                            (entry as? MaybeExcludedMedia.Included)?.metadata?.let { meta ->
                                put("similarity", meta.similarity)
                                put("subjectMatch", meta.subjectMatchKind.name)
                                put("episodeMatch", meta.episodeMatchKind.name)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun JsonObjectBuilder.putMedia(media: Media) {
        val props = media.properties
        put("id", media.mediaId)
        put("title", media.originalTitle)
        put("resolution", props.resolution.takeIf { it.isNotBlank() })
        put("subtitles", props.subtitleLanguageIds.map { subtitleLabel(it) }.distinct().joinToString("/").takeIf { it.isNotBlank() })
        put("alliance", props.alliance.takeIf { it.isNotBlank() })
        put("size", props.size.takeIf { it.inBytes > 0 }?.toString())
        // 网盘文件的平均码率 (大小 ÷ 时长), 别的资源没有
        put("bitrate", DriveVideoBitrates.label(media.mediaId))
        put("cached", media.kind == MediaSourceKind.LocalCache)
        // 发布时间 (毫秒): 种子发布、网盘文件上传的时间, 在线源多半不知道 (不给). 「早于本集开播」按它排除
        put("published", media.publishedTime.takeIf { it > 0 })
        // 播放页左滑「打开链接」: 数据源上的原始链接 (网页源是站点上这一集的播放页, 直链源是视频地址本身;
        // 缓存沿用来源资源的). 只给 http(s): 链接来自数据源配置, 别的协议 (javascript: 之类) 进了 href 就是在控制台页面里跑脚本
        put("url", media.originalUrl.takeIf { it.isHttpUrl() })
    }

    private fun String.isHttpUrl(): Boolean =
        startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true)

    /** 一个下拉框的选项: 取值 / 显示文字 / 条数; 空值不列. [rank] 非 null 时按它从高到低排, 否则按条数. */
    private fun JsonObjectBuilder.putOptions(
        key: String,
        values: List<String>,
        label: (String) -> String,
        rank: ((String) -> Int)? = null,
    ) {
        val counts = values.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
        val ordered = if (rank != null) {
            counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { rank(it.key) }.thenByDescending { it.value })
        } else {
            counts.entries.sortedByDescending { it.value }
        }
        putJsonArray(key) {
            for ((value, count) in ordered) addJsonObject {
                put("value", value)
                put("label", label(value))
                put("count", count)
            }
        }
    }

    /** 分辨率按清晰度排: 4K/2160 最高, 其余取数字部分 (1080P -> 1080). */
    private fun resolutionRank(value: String): Int {
        val v = value.uppercase()
        if ("4K" in v || "2160" in v) return 2160
        return v.filter { it.isDigit() }.take(4).toIntOrNull() ?: 0
    }

    /** 网盘里的文件 (播放地址是网盘的占位地址, 见 [CloudDriveRegistry.driveOf]); 没有网盘注册表时 (测试) 都不算. */
    private fun isCloudDriveMedia(media: Media): Boolean =
        runCatching { KoinPlatform.getKoin().get<CloudDriveRegistry>() }.getOrNull()?.driveOf(media.download.uri) != null

    /** 排除原因的文字, 与电视上选源面板的一致 (见 TvSourceStrings.exclusion). */
    private fun loadReasonTexts(): Map<KClass<out MediaExclusionReason>, String> = runBlocking {
        mapOf(
            MediaExclusionReason.ExcludedAlliance::class to getStringOffMain(Lang.media_selector_item_excluded_alliance),
            MediaExclusionReason.ExcludedTitle::class to getStringOffMain(Lang.media_selector_item_excluded_title),
            MediaExclusionReason.MediaWithoutSubtitle::class to getStringOffMain(Lang.media_selector_item_no_subtitle),
            MediaExclusionReason.SingleEpisodeForCompleteSubject::class to
                    getStringOffMain(Lang.media_selector_item_single_episode_resource),
            MediaExclusionReason.UnsupportedByPlatformPlayer::class to
                    getStringOffMain(Lang.media_selector_item_unsupported_playback),
            MediaExclusionReason.FromSequelSeason::class to getStringOffMain(Lang.media_selector_item_season_mismatch),
            MediaExclusionReason.FromSeriesSeason::class to getStringOffMain(Lang.media_selector_item_season_mismatch),
            MediaExclusionReason.SubjectNameMismatch::class to getStringOffMain(Lang.media_selector_item_subject_title_mismatch),
            MediaExclusionReason.CacheNotReady::class to getStringOffMain(Lang.media_selector_item_cache_not_ready),
            MediaExclusionReason.PublishedBeforeAiring::class to getStringOffMain(Lang.media_selector_item_published_before_airing),
            MediaExclusionReason.UnknownVolumeEpisodes::class to getStringOffMain(Lang.media_selector_item_volume_episodes_unknown),
        )
    }

    fun subtitleLabel(id: String): String = when (id.uppercase()) {
        "CHS" -> tr("简中")
        "CHT" -> tr("繁中")
        "JPN", "JP" -> tr("日语")
        "ENG", "EN" -> tr("英语")
        else -> id
    }
}
