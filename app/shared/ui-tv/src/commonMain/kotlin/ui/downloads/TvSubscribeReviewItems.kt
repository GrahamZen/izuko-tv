/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.ui.foundation.getPluralStringOffMain
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.settings_subscribe_download_none
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_line_started_episodes
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_line_started_episodes_more
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_line_started_new_only
import me.him188.ani.app.ui.lang.tv_notice_subscribe_review_line_started_nothing
import me.him188.ani.app.ui.lang.tv_subscribe_download_on
import me.him188.ani.app.ui.lang.tv_subscribe_kind_bt
import me.him188.ani.app.ui.lang.tv_subscribe_kind_drive
import me.him188.ani.app.ui.lang.tv_subscribe_kind_web
import me.him188.ani.app.ui.lang.tv_subscribe_review_has_downloads_count
import me.him188.ani.app.ui.lang.tv_subscribe_version_auto
import me.him188.ani.app.ui.lang.tv_subscribe_version_miss
import me.him188.ani.app.ui.lang.tv_subscribe_version_pinned
import me.him188.ani.app.ui.lang.tv_subscribe_version_unlisted
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 「N 部作品已有版本」(产品设计 §11 N1): 这台设备订着、有了用的那一路而还没看过的作品, 连载中、已完结合成一条通知 (见 TvSubscribeReviewNotice).
 * 这里是右栏一部一行要的 ([TvSubscribeReviewItem]) 与那一行的字 ([tvSubscribeReviewLine]).
 */

/**
 * 「已查到版本」里的一部.
 *
 * @property finished 已完结 (下载那一段: 以后没有新剧集)
 * @property foundAtMillis 有了用的那一路的时刻 (见 [TvSubscribeModel.news])
 * @property mode 版本是哪一种; [version] 是用的那一路
 * @property download 开着自动下载
 * @property episodes 自动下载的: 已播出、要下而还没下好的几集; 读不出来为 null
 * @property downloadedEpisodes 本机下好了这部的几集正片 (见 [TvSubscribeModel.localRoutes]、[LocalRoute.downloadedEpisodes]): 有的那一行右边写「已有下载 N 集」
 */
@Immutable
internal data class TvSubscribeReviewItem(
    val subjectId: Int,
    val title: String,
    val finished: Boolean,
    val foundAtMillis: Long,
    val mode: VersionMode,
    val version: PickedVersion,
    val download: Boolean,
    val episodes: Int? = null,
    val downloadedEpisodes: Int = 0,
) {
    /** 本机有这部下好的正片 */
    val hasDownloads: Boolean get() = downloadedEpisodes > 0
}

/** 这一部此刻的版本是哪一种, 写成版本的选择 (版本列表、下载弹窗交给数据层的): 指定的带上指定的那个 (没有时照自动) */
internal fun SubscribedSubject.versionChoice(): VersionChoice = version.tvSubscribeChoice()

/** 版本是哪一种的名字: 自动 / 指定 */
internal fun tvSubscribeVersionModeLabel(mode: VersionMode): StringResource = when (mode) {
    VersionMode.AUTO -> Lang.tv_subscribe_version_auto
    VersionMode.PINNED -> Lang.tv_subscribe_version_pinned
}

/** 资源类别的名字: BT / 网盘 / 在线 */
internal fun tvSubscribeKindLabel(kind: SourceCategory): StringResource = when (kind) {
    SourceCategory.BT -> Lang.tv_subscribe_kind_bt
    SourceCategory.DRIVE -> Lang.tv_subscribe_kind_drive
    SourceCategory.WEB -> Lang.tv_subscribe_kind_web
}

/** 下载那一段的字 [text]; 带集数的 [episodes] 是要填进去的集数 */
internal data class TvSubscribeReviewDownloadText(val text: StringResource, val episodes: Int? = null)

/**
 * 下载那一段: 不下载的「不下载」; 自动下载的「自动下载 13 集」, 连载中的 (以后还有剧集播出)「自动下载 3 集及新剧集」, 已播出的一集都不用下时
 * 连载中「仅下载新剧集」、已完结「没有要下载的剧集」. 集数读不出来 ([episodes] 为 null) 时只写「自动下载」.
 */
internal fun tvSubscribeReviewDownloadText(download: Boolean, finished: Boolean, episodes: Int?): TvSubscribeReviewDownloadText = when {
    !download -> TvSubscribeReviewDownloadText(Lang.settings_subscribe_download_none)
    episodes == null -> TvSubscribeReviewDownloadText(Lang.tv_subscribe_download_on)
    episodes == 0 -> TvSubscribeReviewDownloadText(
        if (finished) Lang.tv_notice_subscribe_review_line_started_nothing else Lang.tv_notice_subscribe_review_line_started_new_only,
    )

    else -> TvSubscribeReviewDownloadText(
        if (finished) Lang.tv_notice_subscribe_review_line_started_episodes else Lang.tv_notice_subscribe_review_line_started_episodes_more,
        episodes,
    )
}

/**
 * 右栏一部的那一行 (「 · 」连): 哪一种 · 类别 · 版本名 (去掉重复的番名) · 下载那一段 ([tvSubscribeReviewDownloadText]):
 * 「自动 · BT · ANi 1080P 繁中 · 自动下载 3 集及新剧集」「自动 · 在线 · 某站 · 不下载」; 本机有这部下好的正片 ([TvSubscribeReviewItem.hasDownloads]) 时最后接「已有下载 N 集」.
 */
internal suspend fun tvSubscribeReviewLine(item: TvSubscribeReviewItem): String = buildList {
    add(getStringOffMain(tvSubscribeVersionModeLabel(item.mode)))
    add(getStringOffMain(tvSubscribeKindLabel(item.version.kind)))
    add(tvSubscribeShortVersionLabel(item.version.label, listOf(item.title)))
    val download = tvSubscribeReviewDownloadText(item.download, item.finished, item.episodes)
    add(download.episodes?.let { getStringOffMain(download.text, it) } ?: getStringOffMain(download.text))
    if (item.hasDownloads) add(getPluralStringOffMain(Res.plurals.tv_subscribe_review_has_downloads_count, item.downloadedEpisodes, item.downloadedEpisodes))
}.joinToString(" · ")

/**
 * 定不下时那一句 (确认弹窗的版本行): 查完后写明原因 (见 [tvSubscribeMissSummary]); 还没有能查的集的
 * 「暂时无法查找版本 · Bangumi 上还没有分集信息」(见 [tvSubscribeUnlistedText])
 */
@Composable
internal fun tvSubscribeVersionMissText(miss: VersionMiss?): String {
    miss?.reason?.let(::tvSubscribeUnlistedText)?.let { reason ->
        return stringResource(Lang.tv_subscribe_version_unlisted) + " · " + stringResource(reason)
    }
    return tvSubscribeMissSummary(rememberTvSubscribeMissTexts(), miss, stringResource(Lang.tv_subscribe_version_miss))
}

/** 右栏的先后 (同逐部查看): 有了版本早的在前, 一样的按作品 id */
internal fun tvSubscribeReviewOrdered(items: List<TvSubscribeReviewItem>): List<TvSubscribeReviewItem> =
    items.sortedWith(compareBy<TvSubscribeReviewItem> { it.foundAtMillis }.thenBy { it.subjectId })
