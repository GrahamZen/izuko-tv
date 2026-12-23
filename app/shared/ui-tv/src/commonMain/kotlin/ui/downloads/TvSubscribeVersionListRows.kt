/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.cache.engine.TorrentFilesState
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListItem
import me.him188.ani.app.ui.foundation.tv.nativeview.focusable

/**
 * 版本列表最前面、排在版本前的一行 (不定版本的订法、单集的「自动选择」): 键 [key] (这几行里唯一)、名字 [label]、底下一句 [detail],
 * [highlighted] 时没聚焦也铺浅底 (现在就是这种订法); 选了做 [onClick]. 打开时落第一行.
 */
internal class TvSubscribeVersionLead(
    val key: String,
    val label: String,
    val detail: String,
    val highlighted: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * 版本列表各行要的字 (都已换成字): 版本那几行的模板 [versions]、类别名 [kindLabels]; 折起来的那些没有标签时写的 [belowTag] (不满足偏好);
 * 现在订的这次没列到时底下写的 [currentMissing]; 排除的右边写的原因 [exclusion] (见 [tvSubscribeExclusionText]);
 * 在线那一类一条线路比同一个源的别的线路落后时胶囊上接的「第 %1$s 集」[episode].
 */
internal class TvSubscribeVersionListTexts(
    val versions: TvSubscribeVersionTexts,
    val kindLabels: Map<SourceCategory, String>,
    val belowTag: String,
    val currentMissing: String,
    val exclusion: (MediaExclusionReason?) -> String,
    val episode: String,
)

/** 已排除的版本右边写的各种原因 (同开播时选源面板「已排除」里的字) */
internal class TvSubscribeExclusionTexts(
    val titleMismatch: String,
    val seasonMismatch: String,
    val beforeAiring: String,
    val alliance: String,
    val excludedTitle: String,
    val noSubtitle: String,
    val singleEpisode: String,
    val unsupported: String,
    val episodeMismatch: String,
    val cacheNotReady: String,
    val volumeEpisodesUnknown: String,
)

/**
 * 已排除的版本右边写的原因 ([reason], 同开播时选源面板「已排除」里的字); 没有原因写空. 每一种都列出来 (不写 else): 以后加了新的原因,
 * 这里编译不过, 照它补一句.
 */
internal fun tvSubscribeExclusionText(reason: MediaExclusionReason?, texts: TvSubscribeExclusionTexts): String = when (reason) {
    null -> ""
    MediaExclusionReason.SubjectNameMismatch -> texts.titleMismatch
    MediaExclusionReason.FromSequelSeason, MediaExclusionReason.FromSeriesSeason -> texts.seasonMismatch
    MediaExclusionReason.PublishedBeforeAiring -> texts.beforeAiring
    MediaExclusionReason.ExcludedAlliance -> texts.alliance
    MediaExclusionReason.ExcludedTitle -> texts.excludedTitle
    MediaExclusionReason.MediaWithoutSubtitle -> texts.noSubtitle
    is MediaExclusionReason.SingleEpisodeForCompleteSubject -> texts.singleEpisode
    // 原盘 (BDMV、ISO) 等这台设备的播放器放不了的
    MediaExclusionReason.UnsupportedByPlatformPlayer -> texts.unsupported
    is MediaExclusionReason.EpisodeMismatch -> texts.episodeMismatch
    MediaExclusionReason.CacheNotReady -> texts.cacheNotReady
    // 看不出含哪几集的 BD 分卷 (可能就有这一集, 能手选)
    MediaExclusionReason.UnknownVolumeEpisodes -> texts.volumeEpisodesUnknown
}

/**
 * 版本列表这一次排出来的样子 (见 [tvSubscribeVersionListRows]): 交给原生列表的项 [items] 与签上面的几行 [pinned] (排在版本前的那几行);
 * 版本那几行 (在线那一类是一颗颗胶囊) 的 id → 版本 [versions] (选、长按看详情);
 * 落点用的几个键: 此刻用的那一行 [current] (签上面铺浅底的那一行, 如自动时的「自动」; 不然是现在订的那个版本的那一行或那一颗; 没列着为 null)、
 * 第一个能选的那一行 [first]、展开的不满足偏好的第一行 [firstBelow]、展开的已排除的第一行 [firstExcluded];
 * 列着的版本照列表的先后 [listed] (详情里上下键换上一个 / 下一个).
 */
internal class TvSubscribeVersionListRows(
    val items: List<TvNativeListItem>,
    val pinned: List<TvNativeListItem.Choice>,
    val versions: Map<String, TvSubscribeVersion>,
    val current: String?,
    val first: String?,
    val firstBelow: String?,
    val firstExcluded: String?,
    val listed: List<TvSubscribeVersion>,
)

/**
 * 签上面那几行的一句说明在单行排法的右边一栏里怎么分两行 ([TvNativeListItem.Choice.aside]): 在第一个分句处换行 (「；」「; 」, 再是中文的「，」),
 * 照宽度折会断在词中间; 没有分句、已经分好行的照原样 (照宽度折).
 */
internal fun tvSubscribeAsideClauses(text: String): String {
    if ('\n' in text) return text
    for (separator in listOf("；", "; ", "，")) {
        val at = text.indexOf(separator)
        if (at > 0 && at + separator.length < text.length) {
            return text.substring(0, at + separator.length).trimEnd() + "\n" + text.substring(at + separator.length)
        }
    }
    return text
}

/** 「显示不符合偏好的版本（N）」那一行的键 */
internal const val TV_VERSION_LIST_MORE_KEY = "more"

/** 「显示 / 收起已排除的版本（N）」那一行的键 */
internal const val TV_VERSION_LIST_EXCLUDED_KEY = "excluded"

/** 列表还没有版本、列完了一个都没有时那一句的键 */
private const val TV_VERSION_LIST_EMPTY_KEY = "empty"

/** 排在版本前的那一行 ([TvSubscribeVersionLead]) 在签上面的键 */
internal fun tvSubscribeVersionLeadKey(key: String): String = "lead-$key"

/**
 * 排版本列表 ([shown] = 照选着的类别留下的; 见 [TvSubscribeVersionListDialog]): [leading] 的几行放在签上面 ([TvSubscribeVersionListRows.pinned]);
 * 列表自上而下: 版本 (列着的不止一类时按类别分节、节标题是类别; 现在订的铺浅底、不满足偏好时压淡, 这次没列到时底下列完了才写
 * [TvSubscribeVersionListTexts.currentMissing]); 在线那一类一个源一行几颗胶囊 (见 [tvSubscribeWebVersionRows]);
 * 不满足偏好的折成一行, [showBelow] 时换成压淡的一行行 (没有标签的写不符合版本偏好); 已排除的一行开关, [showExcluded] 时下面压淡列出
 * (没有标签的写排除原因); [emptyNote] 时 (列完了、一个都没有、上面没写查不成) 写一句没有版本 (整部的写「暂无可选版本」, [notAired] 时写「开播后自动查找版本」,
 * 首播过了却没有能查的集、整部不查时写为什么 ([unlistedNote], 同订阅那一句, 如「Bangumi 暂无分集播出日期」); 单集的 ([episode]) 写「本集暂无可用资源」; 最近一次外站没答上来
 * ([unanswered]) 时写「查找失败，下次打开时重试」, 不当成查完了没有).
 * 已经知道种子文件列表的资源 ([knownFiles]) 对得上这一集的文件不止一个时每个文件一行 ([tvSubscribeVersionsWithFiles]).
 * 版本名去掉番名 ([titles]); 标签照 [tagOf] (挪进来的已排除的那一行后面跟着排除原因, 见 tvSubscribeWithLocalCopies). 在线源上这一路所在的条目跟这部作品的名字不一样时 (同一个站上的续篇、别的季),
 * 胶囊、行名最前面写多出来的那一截 ([tvSubscribeSiteNameExtra], 如「续篇 · 简中 · 第 13 集」). 名字下面那一行照 [underOf] (单集资源列表写标题里认出的集数, 别的用法为空).
 * 行键照 [tvSubscribeVersionRowKeys] (列表补全时焦点留在原来那一行).
 * 签上面那几行与各版本都是单行排法 ([TvNativeListItem.Choice.aside]): 名字一行, 小字在右边折两行 (版本的照 [tvSubscribeVersionAside] 分行).
 */
internal fun tvSubscribeVersionListRows(
    shown: TvSubscribeVersionChoices,
    leading: List<TvSubscribeVersionLead>,
    showBelow: Boolean,
    showExcluded: Boolean,
    listing: Boolean,
    notAired: Boolean,
    emptyNote: Boolean,
    titles: List<String>,
    texts: TvSubscribeVersionListTexts,
    tagOf: (TvSubscribeVersion) -> String,
    unanswered: Boolean = false,
    episode: Boolean = false,
    unlistedNote: String? = null,
    underOf: (TvSubscribeVersion) -> String = { "" },
    knownFiles: Map<String, TorrentFilesState.Listed> = emptyMap(),
): TvSubscribeVersionListRows {
    val t = texts.versions
    fun tags(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString(" · ")
    // 在线源上这一路所在的条目跟这部作品的名字不一样时多出来的那一截, 写在名字最前面 (看得出不是同一季)
    val siteExtra = { version: TvSubscribeVersion -> (version.lineage as? WebSourceLineage)?.let { tvSubscribeSiteNameExtra(it.subjectName, titles) } }
    val nameOf = { version: TvSubscribeVersion -> tags(siteExtra(version).orEmpty(), tvSubscribeShortVersionLabel(version.label, titles)) }
    val items = ArrayList<TvNativeListItem>()
    val versions = LinkedHashMap<String, TvSubscribeVersion>()
    val listed = ArrayList<TvSubscribeVersion>()
    var firstBelow: String? = null
    var firstExcluded: String? = null
    var currentKey: String? = null
    val pinned = leading.map { lead ->
        TvNativeListItem.Choice(tvSubscribeVersionLeadKey(lead.key), lead.label, tvSubscribeAsideClauses(lead.detail), highlighted = lead.highlighted, aside = true)
    }
    val sections = tvSubscribeVersionSections(shown)
    for ((kind, sectionList) in sections) {
        if (sections.size > 1) items += TvNativeListItem.Section("h-$kind", texts.kindLabels[kind].orEmpty())
        val list = tvSubscribeVersionsWithFiles(sectionList, knownFiles)
        val keys = tvSubscribeVersionRowKeys(list, "v")
        if (kind == SourceCategory.WEB) {
            for ((row, chips) in tvSubscribeWebVersionRows(list, keys, shown, listing, texts, tagOf, siteExtra)) {
                items += row
                chips.forEach { (key, version) ->
                    versions[key] = version
                    listed += version
                    if (version === shown.current) currentKey = key
                }
            }
            continue
        }
        list.forEachIndexed { index, version ->
            val current = tvSubscribeIsVersion(version, shown.current)
            val missing = current && shown.currentMissing
            val detail = when {
                !missing -> tvSubscribeVersionAside(version, t, "")
                listing -> ""
                else -> texts.currentMissing
            }
            // 挪进来的已排除的那一行 (本机那份, 见 tvSubscribeWithLocalCopies): 标签后面跟着排除原因; 现在订的那一行被排除了照旧只写标签
            val reason = version.excludedBy?.takeIf { !current }?.let(texts.exclusion).orEmpty()
            items += TvNativeListItem.Choice(
                keys[index], nameOf(version), detail,
                tags(tagOf(version), reason),
                dim = current && !version.matches,
                highlighted = current,
                longClickable = true,
                aside = true,
                under = underOf(version),
            )
            versions[keys[index]] = version
            listed += version
            if (current) currentKey = keys[index]
        }
    }
    if (shown.below.isNotEmpty()) {
        if (showBelow) {
            val below = tvSubscribeVersionsWithFiles(shown.below, knownFiles)
            val keys = tvSubscribeVersionRowKeys(below, "b")
            firstBelow = keys.first()
            below.forEachIndexed { index, version ->
                items += TvNativeListItem.Choice(
                    keys[index],
                    nameOf(version),
                    tvSubscribeVersionAside(version, t, texts.kindLabels[version.kind].orEmpty()),
                    tags(tagOf(version).ifEmpty { texts.belowTag }),
                    dim = true,
                    longClickable = true,
                    aside = true,
                    under = underOf(version),
                )
                versions[keys[index]] = version
                listed += version
            }
        } else {
            items += TvNativeListItem.Choice(TV_VERSION_LIST_MORE_KEY, tvFill(t.moreBelow, shown.below.size), dim = true)
        }
    }
    if (shown.excluded.isNotEmpty()) {
        items += TvNativeListItem.Choice(
            TV_VERSION_LIST_EXCLUDED_KEY,
            tvFill(if (showExcluded) t.hideExcluded else t.showExcluded, shown.excluded.size),
            dim = true,
        )
        if (showExcluded) {
            val excluded = tvSubscribeVersionsWithFiles(shown.excluded, knownFiles)
            val keys = tvSubscribeVersionRowKeys(excluded, "x")
            firstExcluded = keys.first()
            excluded.forEachIndexed { index, version ->
                items += TvNativeListItem.Choice(
                    keys[index],
                    nameOf(version),
                    tvSubscribeVersionAside(version, t, texts.kindLabels[version.kind].orEmpty()),
                    tags(tagOf(version).ifEmpty { texts.exclusion(version.excludedBy) }),
                    dim = true,
                    longClickable = true,
                    aside = true,
                    under = underOf(version),
                )
                versions[keys[index]] = version
                listed += version
            }
        }
    }
    if (emptyNote) items += TvNativeListItem.Empty(
        TV_VERSION_LIST_EMPTY_KEY,
        when {
            episode -> if (unanswered) t.unansweredFirst else t.noEpisodeReleases
            unlistedNote != null -> unlistedNote
            notAired -> t.notAired
            unanswered -> t.unansweredFirst
            else -> t.noVersions
        },
    )
    return TvSubscribeVersionListRows(
        items = items,
        pinned = pinned,
        versions = versions,
        current = leading.firstOrNull { it.highlighted }?.let { tvSubscribeVersionLeadKey(it.key) } ?: currentKey,
        first = leading.firstOrNull()?.let { tvSubscribeVersionLeadKey(it.key) } ?: items.firstOrNull { it.focusable }?.key,
        firstBelow = firstBelow,
        firstExcluded = firstExcluded,
        listed = listed,
    )
}

/**
 * 在线那一类的版本 [list] (各行的键 [keys]) 一个源一行 ([TvNativeListItem.Chips], 照源在列表里第一次出现的先后): 左边源名, 底下写这个源几条线路里
 * 最新的「更新至第 N 集」(现在订的这次没列到时列完了写 [TvSubscribeVersionListTexts.currentMissing]); 右边一条线路一颗胶囊 —— 写线路名
 * (版本名去掉打头的源名; 没有线路的写源名), 比这个源最新的那集落后的接「第 N 集」, 有标签的 ([tagOf]) 接标签; 现在订的那颗选中着、不接标签;
 * 这一路所在的条目跟这部作品的名字不一样时
 * 最前面写 [extraOf] 给的那一截 (「续篇 · 简中 · 第 13 集」).
 * 返回每一行与它的几颗 (胶囊的 id → 版本).
 */
internal fun tvSubscribeWebVersionRows(
    list: List<TvSubscribeVersion>,
    keys: List<String>,
    shown: TvSubscribeVersionChoices,
    listing: Boolean,
    texts: TvSubscribeVersionListTexts,
    tagOf: (TvSubscribeVersion) -> String,
    extraOf: (TvSubscribeVersion) -> String? = { null },
): List<Pair<TvNativeListItem.Chips, List<Pair<String, TvSubscribeVersion>>>> =
    list.zip(keys).groupBy { (version, _) -> version.sourceId }.map { (sourceId, entries) ->
        val newest = entries.maxByOrNull { (version, _) -> version.latestSort.toFloatOrNull() ?: -1f }?.first?.latestSort.orEmpty()
        val newestValue = newest.toFloatOrNull()
        val missing = entries.any { (version, _) -> version === shown.current && shown.currentMissing }
        val detail = when {
            !missing -> if (newest.isEmpty()) "" else tvFill(texts.versions.upTo, newest)
            listing -> ""
            else -> texts.currentMissing
        }
        val chips = entries.map { (version, key) ->
            val current = version === shown.current
            val channel = version.label.removePrefix(version.sourceName).trim().removePrefix("·").trim().ifEmpty { version.label }
            val behind = newestValue != null && (version.latestSort.toFloatOrNull() ?: newestValue) < newestValue
            val label = listOfNotNull(
                extraOf(version),
                channel,
                tvFill(texts.episode, version.latestSort).takeIf { behind },
                tagOf(version).takeIf { !current && it.isNotEmpty() },
            version.excludedBy?.takeIf { !current }?.let(texts.exclusion)?.takeIf { it.isNotEmpty() },
            ).joinToString(" · ")
            TvNativeChip(key, label, selected = current, longClickable = true)
        }
        TvNativeListItem.Chips("w-$sourceId", entries.first().first.sourceName, detail, chips) to entries.map { (version, key) -> key to version }
    }

/**
 * 版本列表里各行的键 (加 [prefix] 分开各段), 照用户看到的那个版本认: 类别与名字 (字幕组、分辨率、字幕语言).
 * 列表补全时同一个版本会换来源 (几个 BT 站有同一个字幕组的发布, 先查完的那个站先列出来, 后来换成别的站的) 或换它代表的那条资源,
 * 键里的这些跟着变的话这一行会被重建, 焦点掉出这一行. 同一个名字有几行时退回版本的键, 同一个版本有几条资源各占一行 (单集挑资源) 再带上资源分开;
 * 同一条资源对得上这一集的几个文件各占一行 ([TvSubscribeVersion.file]) 时再带上那个文件.
 */
internal fun tvSubscribeVersionRowKeys(versions: List<TvSubscribeVersion>, prefix: String): List<String> {
    val byName = versions.groupingBy { it.kind to it.label }.eachCount()
    val byKey = versions.groupingBy { it.key }.eachCount()
    return versions.map { version ->
        val key = when {
            byName[version.kind to version.label] == 1 -> "$prefix-${version.kind}-${version.label}"
            byKey[version.key] == 1 -> "$prefix-${version.key}"
            else -> "$prefix-${version.key}-${version.item?.mediaId}"
        }
        version.file?.let { "$key-file-${it.path}" } ?: key
    }
}

/**
 * 在线源上一路所在的条目名 [siteName] (站上的作品名, 见 [WebSourceLineage.subjectName]) 跟这部作品的名字 [titles] 不一样时, 版本列表上写在这一路前面的那一截
 * (看得出不是同一季, 如「续篇」「第三季」): 照「同系列作品」胶囊短名去系列名的办法 ([tvSeriesShortName]) 拿这部的各个名字去掉打头相同的那段,
 * 取剩下最短的; 一个名字都对不上打头的写站上的全名. 跟某个名字完全一样或只差标点空格的为 null (不写); 没有名字可比的也为 null.
 */
internal fun tvSubscribeSiteNameExtra(siteName: String, titles: List<String>): String? {
    val names = titles.filter { it.isNotBlank() }
    if (siteName.isBlank() || names.isEmpty()) return null
    val key = tvSubscribeNameKey(siteName)
    if (names.any { tvSubscribeNameKey(it) == key }) return null
    return names.map { tvSeriesShortName(siteName, it) }.filter { it != siteName }.minByOrNull { it.length } ?: siteName
}

/** 比名字用的: 只留文字与数字 (标点、空格不算), 大小写不分 */
private fun tvSubscribeNameKey(name: String): String = name.filter { it.isLetterOrDigit() }.lowercase()

