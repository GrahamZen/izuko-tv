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
import androidx.compose.runtime.LaunchedEffect
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_settings_note
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import org.jetbrains.compose.resources.StringResource

/*
 * 订阅详情里「下」的那几处 (下载的界面在哪些文件, 见 docs/contributing/code/tv/tv-subscribe-ui.md):
 * - 挂载位置 1: 按钮排的「下载管理」([tvSubscribeDownloadButtonShown]、控制台要开下载弹窗 [TvSubscribeDownloadsRequestEffect]),
 *   「订阅设置」底下那一句里提到它的半句 ([tvSubscribeSettingsNote]);
 * - 挂载位置 2: 右边偏好那一行 ([tvSubscribeDownloadPreferenceLine]) 与「剧集」右边的下载统计 ([tvSubscribeDownloadStats]);
 * - 挂载位置 3 里「播放」底下那行小字 ([tvSubscribePlayNote]).
 */

/**
 * 订阅详情里这个档在不在自动下载这一部 ([TvSubscribed.autoDownload]); 这一部还没读出来时先当在下 (同读出来之前的样子).
 * 偏好那一行、下载统计、换版本弹窗分两种都照它.
 */
internal fun tvSubscribeHeroDownloads(subscribed: TvSubscribed?): Boolean = subscribed?.autoDownload ?: true

/** 按钮排里的「下载管理」出不出 (挂载位置 1): 订阅着 ([follow]) 时 */
internal fun tvSubscribeDownloadButtonShown(follow: Boolean): Boolean = follow

/** 控制台要开 [subjectId] 的下载弹窗 ([TvSubscribeFlow.openDownloads]): 订阅详情显示着它时交给 [open] 并清掉 */
@Composable
internal fun TvSubscribeDownloadsRequestEffect(subjectId: Int?, flow: TvSubscribeFlow?, open: () -> Unit) {
    LaunchedEffect(subjectId, flow?.downloadsRequested) {
        if (subjectId != null && flow?.downloadsRequested == subjectId) {
            open()
            flow.downloadsRequested = null
        }
    }
}

/** 订阅详情「订阅设置」底下那一句: 版本与下载各在哪里改 */
internal fun tvSubscribeSettingsNote(): StringResource = Lang.tv_subscribe_settings_note

/** 订阅详情右边偏好那一行 (挂载位置 2): 这部在下 ([downloads], 见 [tvSubscribeHeroDownloads]) 时写「版本偏好」+ 存的几项; 否则空着 */
internal fun tvSubscribeDownloadPreferenceLine(downloads: Boolean, prefs: TvSubscribeMediaPrefs?, texts: TvSubscribeHeroTexts): TvSubscribeLine =
    prefs?.takeIf { downloads }?.let { tvSubscribePreferenceLine(it, texts) } ?: TvSubscribeLine("")

/** 卡右边的偏好那行: 「偏好」+ [tvSubscribeRuleSummary] */
internal fun tvSubscribePreferenceLine(prefs: TvSubscribeMediaPrefs, texts: TvSubscribeHeroTexts): TvSubscribeLine =
    TvSubscribeLine(tvSubscribeRuleSummary(prefs, texts), label = texts.preferenceLabel)

/**
 * 「剧集」小节标题右边那句 (挂载位置 2): 这个档在下这部 ([downloads]) 时写已下载 · 下载中 ([tvSubscribeStats]; 本机的下载还没读出来 [loaded] 时空着);
 * 不在下的为 null, 调用方写已播出 · 未看 ([tvSubscribeFollowStats]).
 */
internal fun tvSubscribeDownloadStats(input: TvSubscribeHeroInput, downloads: Boolean, loaded: Boolean, texts: TvSubscribeHeroTexts): String? =
    if (!downloads) null else if (loaded) tvSubscribeStats(input.downloads, texts) else ""

/**
 * 「剧集」小节标题右边那句: 已下载几集 · 占多大 · 下载中几集 (一集下了几份按一集算, 大小是本机下好的几份加起来; 下好了一份、另一个版本还在下的那一集两边都算).
 * 有下好的一份不知道多大 (在没接上的盘上、调度也不知道) 时不写大小, 不拿知道的那几集加起来顶.
 */
internal fun tvSubscribeStats(downloads: List<TvSubscribeDownload>, texts: TvSubscribeHeroTexts): String {
    val byEpisode = downloads.groupBy { it.episodeId }
    val done = byEpisode.filterValues { list -> list.any { it.completed } }
    val sizes = done.values.flatMap { list -> list.filter { it.completed }.map { it.totalBytes } }
    val downloading = byEpisode.count { (_, list) -> list.any { !it.completed } }
    val downloaded = if (done.isEmpty() || sizes.any { it == null }) tvFill(texts.downloaded, done.size)
    else tvFill(texts.downloadedSize, done.size, sizes.sumOf { it ?: 0 }.bytes.toString())
    return downloaded + " · " + tvFill(texts.downloading, downloading)
}

/**
 * 「播放第 N 集」底下那行小字: 这一集下好了 (本机播放; 下好的都在没接上的盘上时写盘没接上) / 在下 (下到多少, 写哪一份同这一集那一行与卡上,
 * 见 [tvSubscribeShownProgressOf]) / 没下 (在线播放; 照「播出后」通知的写播放时查找资源); 没有能播的为空.
 */
internal fun tvSubscribePlayNote(input: TvSubscribeHeroInput, play: TvSubscribePlay?, texts: TvSubscribeHeroTexts): String {
    play ?: return ""
    val downloads = input.downloads.filter { it.episodeId == play.episodeId }
    // 下好的都在没接上的盘上: 写盘没接上 (本机放不了)
    val done = downloads.filter { it.completed }
    if (done.isNotEmpty()) return if (done.all { it.unreadable }) texts.doneStorageMissing.ifEmpty { texts.playLocal } else texts.playLocal
    val state = input.stateOf(play.episodeId)
    val shown = tvSubscribeShownProgressOf(downloads, state) ?: return when {
        downloads.isNotEmpty() -> texts.stages[EpisodeStage.DOWNLOADING].orEmpty()
        input.subscribed.airedOnly -> texts.playAired.ifEmpty { texts.playOnline }
        else -> texts.playOnline
    }
    return tvSubscribeShownProgressText(shown, texts)
}
