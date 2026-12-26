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
import androidx.compose.runtime.remember
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.ui.download.rejectionText
import me.him188.ani.app.ui.lang.cache_details_torrent_state_downloading_metadata
import me.him188.ani.app.tools.WeekTexts
import me.him188.ani.app.tools.rememberWeekTexts
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.tv_subscribe_hold_bt_service
import me.him188.ani.app.ui.lang.tv_subscribe_hold_drive_login
import me.him188.ani.app.ui.lang.tv_subscribe_hold_drive_space
import me.him188.ani.app.ui.lang.tv_subscribe_hold_low_space
import me.him188.ani.app.ui.lang.tv_subscribe_hold_storage
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_subscribe_version_unlisted
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_card_found
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_card_line
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_card_title
import me.him188.ani.app.ui.lang.tv_subscribe_aired_days
import me.him188.ani.app.ui.lang.tv_subscribe_late_in_alert_days
import me.him188.ani.app.ui.lang.tv_subscribe_late_in_alert_hours
import me.him188.ani.app.ui.lang.tv_subscribe_late_in_search_days
import me.him188.ani.app.ui.lang.tv_subscribe_late_in_search_hours
import me.him188.ani.app.ui.lang.tv_subscribe_late_note_alert
import me.him188.ani.app.ui.lang.tv_subscribe_late_note_search
import me.him188.ani.app.ui.lang.tv_subscribe_usual_lag_days
import me.him188.ani.app.ui.lang.tv_subscribe_usual_lag_hours
import me.him188.ani.app.ui.lang.tv_subscribe_aired_hours
import me.him188.ani.app.ui.lang.tv_subscribe_airing_completed
import me.him188.ani.app.ui.lang.tv_subscribe_airing_next
import me.him188.ani.app.ui.lang.tv_subscribe_airing_next_unknown
import me.him188.ani.app.ui.lang.tv_subscribe_airing_premiere
import me.him188.ani.app.ui.lang.tv_subscribe_airing_unknown
import me.him188.ani.app.ui.lang.tv_subscribe_airing_weekly_at
import me.him188.ani.app.ui.lang.tv_subscribe_airing_weekly_on
import me.him188.ani.app.ui.lang.tv_subscribe_airs_at
import me.him188.ani.app.ui.lang.tv_subscribe_attempts
import me.him188.ani.app.ui.lang.tv_subscribe_card_airing
import me.him188.ani.app.ui.lang.tv_subscribe_card_airing_next
import me.him188.ani.app.ui.lang.tv_subscribe_card_downloading
import me.him188.ani.app.ui.lang.tv_subscribe_card_downloading_plain
import me.him188.ani.app.ui.lang.tv_subscribe_card_paused
import me.him188.ani.app.ui.lang.tv_subscribe_card_finished
import me.him188.ani.app.ui.lang.tv_subscribe_card_finished_downloaded
import me.him188.ani.app.ui.lang.tv_subscribe_card_finished_plain
import me.him188.ani.app.ui.lang.tv_subscribe_card_finished_plain_downloaded
import me.him188.ani.app.ui.lang.tv_subscribe_card_next
import me.him188.ani.app.ui.lang.tv_subscribe_card_premiere
import me.him188.ani.app.ui.lang.tv_subscribe_card_premiere_unknown
import me.him188.ani.app.ui.lang.tv_subscribe_card_waiting
import me.him188.ani.app.ui.lang.tv_subscribe_date
import me.him188.ani.app.ui.lang.tv_subscribe_downloaded
import me.him188.ani.app.ui.lang.tv_subscribe_downloaded_size
import me.him188.ani.app.ui.lang.tv_subscribe_downloading
import me.him188.ani.app.ui.lang.tv_subscribe_episode
import me.him188.ani.app.ui.lang.tv_subscribe_episodes_header
import me.him188.ani.app.ui.lang.tv_subscribe_follow_stats
import me.him188.ani.app.ui.lang.tv_subscribe_hint_details
import me.him188.ani.app.ui.lang.tv_subscribe_hint_play
import me.him188.ani.app.ui.lang.tv_subscribe_kind_bt
import me.him188.ani.app.ui.lang.tv_subscribe_kind_drive
import me.him188.ani.app.ui.lang.tv_subscribe_kind_web
import me.him188.ani.app.ui.lang.tv_subscribe_label_preference
import me.him188.ani.app.ui.lang.tv_subscribe_label_version
import me.him188.ani.app.ui.lang.tv_subscribe_late_episode
import me.him188.ani.app.ui.lang.tv_subscribe_late_episode_hours
import me.him188.ani.app.ui.lang.tv_subscribe_late_episode_plain
import me.him188.ani.app.ui.lang.tv_subscribe_look_held_blocked
import me.him188.ani.app.ui.lang.tv_subscribe_look_held_blocked_note
import me.him188.ani.app.ui.lang.tv_subscribe_look_held_limit
import me.him188.ani.app.ui.lang.tv_subscribe_look_held_limit_note
import me.him188.ani.app.ui.lang.tv_subscribe_no_version_aired
import me.him188.ani.app.ui.lang.tv_subscribe_no_version_auto
import me.him188.ani.app.ui.lang.tv_subscribe_version_checking
import me.him188.ani.app.ui.lang.tv_subscribe_version_queued
import me.him188.ani.app.ui.lang.tv_subscribe_not_aired_yet
import me.him188.ani.app.ui.lang.tv_subscribe_other_versions
import me.him188.ani.app.ui.lang.tv_subscribe_pending_download_failed
import me.him188.ani.app.ui.lang.tv_subscribe_pending_late
import me.him188.ani.app.ui.lang.tv_subscribe_play
import me.him188.ani.app.ui.lang.tv_subscribe_play_local
import me.him188.ani.app.ui.lang.tv_subscribe_done_storage_missing
import me.him188.ani.app.ui.lang.tv_subscribe_stage_awaiting_new_copy
import me.him188.ani.app.ui.lang.tv_subscribe_play_online
import me.him188.ani.app.ui.lang.tv_subscribe_play_special
import me.him188.ani.app.ui.lang.tv_subscribe_pref_any_height
import me.him188.ani.app.ui.lang.tv_subscribe_pref_exclude
import me.him188.ani.app.ui.lang.tv_subscribe_pref_height
import me.him188.ani.app.ui.lang.tv_subscribe_pref_include
import me.him188.ani.app.ui.lang.tv_subscribe_pref_any_kind
import me.him188.ani.app.ui.lang.tv_subscribe_pref_height_custom
import me.him188.ani.app.ui.lang.tv_subscribe_pref_more
import me.him188.ani.app.ui.lang.tv_subscribe_fail_failed
import me.him188.ani.app.ui.lang.tv_subscribe_fail_release_gone
import me.him188.ani.app.ui.lang.tv_subscribe_fail_no_file
import me.him188.ani.app.ui.lang.tv_subscribe_fail_no_info
import me.him188.ani.app.ui.lang.tv_subscribe_fail_not_on_version
import me.him188.ani.app.ui.lang.tv_subscribe_fail_stuck_bt
import me.him188.ani.app.ui.lang.tv_subscribe_fail_stuck_other
import me.him188.ani.app.ui.lang.tv_subscribe_pending_download_stalled
import me.him188.ani.app.ui.lang.tv_subscribe_pending_outside_preference
import me.him188.ani.app.ui.lang.tv_subscribe_play_aired
import me.him188.ani.app.ui.lang.tv_subscribe_reason_late
import me.him188.ani.app.ui.lang.tv_subscribe_remaining_hours
import me.him188.ani.app.ui.lang.tv_subscribe_remaining_minutes
import me.him188.ani.app.ui.lang.tv_subscribe_stage_aired
import me.him188.ani.app.ui.lang.tv_subscribe_stage_playable
import me.him188.ani.app.ui.lang.tv_subscribe_row_not_downloading
import me.him188.ani.app.ui.lang.tv_subscribe_row_upcoming
import me.him188.ani.app.ui.lang.tv_subscribe_size_of
import me.him188.ani.app.ui.lang.tv_subscribe_stage_done
import me.him188.ani.app.ui.lang.tv_subscribe_stage_download_failed
import me.him188.ani.app.ui.lang.tv_subscribe_stage_downloading
import me.him188.ani.app.ui.lang.tv_subscribe_stage_downloading_at
import me.him188.ani.app.ui.lang.tv_subscribe_stage_late
import me.him188.ani.app.ui.lang.tv_subscribe_stage_missing_on_route
import me.him188.ani.app.ui.lang.tv_subscribe_stage_no_version
import me.him188.ani.app.ui.lang.tv_subscribe_stage_paused_at
import me.him188.ani.app.ui.lang.tv_subscribe_stage_queued
import me.him188.ani.app.ui.lang.tv_subscribe_stage_removed
import me.him188.ani.app.ui.lang.tv_subscribe_stage_waiting
import me.him188.ani.app.ui.lang.tv_subscribe_version_miss
import me.him188.ani.app.ui.lang.tv_subscribe_watched
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_1
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_2
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_3
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_4
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_5
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_6
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_7
import me.him188.ani.app.ui.subject.collection.date
import me.him188.ani.utils.httpdownloader.DownloadRejection
import org.jetbrains.compose.resources.stringResource

/** 卡上那一行的字 (见 [tvSubscribeCardLineText]); 带参数的是模板, 算卡片时再填 */
@Immutable
internal class TvSubscribeCardTexts(
    val pending: Map<TvSubscribePendingReason, String>,
    val airing: String,
    val airingNext: String,
    val next: String,
    val downloading: String,
    val downloadingPlain: String,
    /** 在下的那一集停着时 (「第 6 集 · 已暂停 72%」) */
    val paused: String,
    /** 第几集 (「第 6 集」, 接在 BT 还在获取种子信息的那一集前面: 「第 6 集 · 正在获取种子信息」) 与那一句 */
    val episode: String = "%1\$s",
    val awaitingInfo: String = "",
    val waiting: String,
    /** 几集的集号之间的分隔 (「、」「, 」) */
    val listSeparator: String,
    val noVersion: String,
    /** 没有能查的集时写为什么 (见 [tvSubscribeUnlistedText]) */
    val unlisted: Map<MissReason, String> = emptyMap(),
    /** 在选版本时那一行写的 (见 [tvSubscribePickingText]) */
    val picking: TvSubscribePickingTexts = TvSubscribePickingTexts(),
    val premiere: String,
    val premiereUnknown: String,
    val finished: String,
    val finishedDownloaded: String,
    val finishedPlain: String,
    val finishedPlainDownloaded: String,
    val newWorksTitle: String = "%1\$s",
    val newWorksLine: String = "",
    val newWorksFound: TvCountText = TvCountText("%1\$d"),
    /** 最早那一集只有偏好外的版本有时那一行 (见 [TvSubscribeCardLine.Attention.outsidePreference]) */
    val outsidePreference: String = "",
    /** 判下不成的那一份还在接着下时那一行 (见 [TvSubscribeCardLine.Attention.stalled]) */
    val stalled: String = "",
    /** 日子怎么写 (「今天」「周三」「下周三」) */
    val week: WeekTexts = WeekTexts.SimplifiedChinese,
)

/**
 * 卡上那一行 ([line], 见 [tvSubscribeCardOf]) 写成字, 与要不要用提醒色 (产品设计「订阅页」): 有要处理的事写原因名, 提醒色; 没有版本的
 * 「暂无符合版本偏好的版本」; 连载中「更新到第 6 集 · 下一集周三」, 有集在下的「第 6 集下载中 72%」, 应用在换资源的「第 6 集正在更换资源」,
 * 用的那一路上还没有的「第 7 集等待更新」; 未开播写开播日期; 已完结「共 28 集 · 已下载 6 集」.
 * [dayLabel] 把日子写成「今天」「周三」「下周三」这样. 在下的那一集下到多少 [percent] 另给 (见 [tvSubscribeProgressOf]; 不知道为 null, 只写下载中),
 * 停着的 ([paused]) 写「已暂停 72%」, BT 还在获取种子信息的 ([awaitingInfo]) 写「第 6 集 · 正在获取种子信息」.
 */
internal fun tvSubscribeCardLineText(
    line: TvSubscribeCardLine,
    texts: TvSubscribeCardTexts,
    timeZone: TimeZone,
    percent: Int? = null,
    paused: Boolean = false,
    awaitingInfo: Boolean = false,
    dayLabel: (LocalDate) -> String,
): Pair<String, Boolean> = when (line) {
    is TvSubscribeCardLine.Attention -> when {
        line.outsidePreference -> texts.outsidePreference
        line.stalled && texts.stalled.isNotEmpty() -> texts.stalled
        else -> texts.pending[line.reason].orEmpty()
    } to true
    is TvSubscribeCardLine.Selecting -> tvSubscribePickingText(line.picking, texts.picking) to false
    is TvSubscribeCardLine.NoVersion -> (texts.unlisted[line.reason] ?: texts.noVersion) to false
    is TvSubscribeCardLine.Downloading -> when {
        awaitingInfo -> listOf(tvFill(texts.episode, line.sort), texts.awaitingInfo).joinToString(" · ")
        percent != null -> tvFill(if (paused) texts.paused else texts.downloading, line.sort, "$percent%")
        else -> tvFill(texts.downloadingPlain, line.sort)
    } to false

    is TvSubscribeCardLine.Waiting -> tvFill(texts.waiting, tvSubscribeSortsText(line.sorts, texts.listSeparator)) to false
    is TvSubscribeCardLine.Airing -> {
        val next = line.next?.let { dayLabel(it.date(timeZone)) }
        when {
            line.latestSort != null && next != null -> tvFill(texts.airingNext, line.latestSort, next)
            line.latestSort != null -> tvFill(texts.airing, line.latestSort)
            next != null -> tvFill(texts.next, next)
            else -> ""
        } to false
    }

    is TvSubscribeCardLine.Premiere -> (line.premiere?.let { tvFill(texts.premiere, dayLabel(it.date(timeZone))) } ?: texts.premiereUnknown) to false
    is TvSubscribeCardLine.Finished -> when {
        line.total != null && line.downloaded > 0 -> tvFill(texts.finishedDownloaded, line.total, line.downloaded)
        line.total != null -> tvFill(texts.finished, line.total)
        line.downloaded > 0 -> tvFill(texts.finishedPlainDownloaded, line.downloaded)
        else -> texts.finishedPlain
    } to false

    is TvSubscribeCardLine.NewWorks -> (if (line.found == 0) texts.newWorksLine else tvFill(texts.newWorksFound.of(line.found), line.found)) to false

    TvSubscribeCardLine.Unknown -> "" to false
}

@Composable
internal fun rememberTvSubscribeCardTexts(): TvSubscribeCardTexts {
    val s1 = "%1\$s"
    val s2 = "%2\$s"
    val d1 = "%1\$d"
    val d2 = "%2\$d"
    val pending = mapOf(
        TvSubscribePendingReason.LATE to stringResource(Lang.tv_subscribe_pending_late),
        TvSubscribePendingReason.FAILED to stringResource(Lang.tv_subscribe_pending_download_failed),
    )
    val texts = TvSubscribeCardTexts(
        pending = pending,
        airing = stringResource(Lang.tv_subscribe_card_airing, s1),
        airingNext = stringResource(Lang.tv_subscribe_card_airing_next, s1, s2),
        next = stringResource(Lang.tv_subscribe_card_next, s1),
        downloading = stringResource(Lang.tv_subscribe_card_downloading, s1, s2),
        downloadingPlain = stringResource(Lang.tv_subscribe_card_downloading_plain, s1),
        paused = stringResource(Lang.tv_subscribe_card_paused, s1, s2),
        episode = stringResource(Lang.tv_subscribe_episode, s1),
        awaitingInfo = stringResource(Lang.cache_details_torrent_state_downloading_metadata),
        waiting = stringResource(Lang.tv_subscribe_card_waiting, s1),
        listSeparator = stringResource(Lang.list_separator),
        noVersion = stringResource(Lang.tv_subscribe_version_miss),
        unlisted = rememberTvSubscribeUnlistedTexts(),
        picking = rememberTvSubscribePickingTexts(),
        premiere = stringResource(Lang.tv_subscribe_card_premiere, s1),
        premiereUnknown = stringResource(Lang.tv_subscribe_card_premiere_unknown),
        finished = stringResource(Lang.tv_subscribe_card_finished, d1),
        finishedDownloaded = stringResource(Lang.tv_subscribe_card_finished_downloaded, d1, d2),
        finishedPlain = stringResource(Lang.tv_subscribe_card_finished_plain),
        finishedPlainDownloaded = stringResource(Lang.tv_subscribe_card_finished_plain_downloaded, d1),
        newWorksTitle = stringResource(Lang.tv_subscribe_new_works_card_title, s1),
        newWorksLine = stringResource(Lang.tv_subscribe_new_works_card_line),
        newWorksFound = tvCountText(Res.plurals.tv_subscribe_new_works_card_found, d1),
        outsidePreference = stringResource(Lang.tv_subscribe_pending_outside_preference),
        stalled = stringResource(Lang.tv_subscribe_pending_download_stalled),
        week = rememberWeekTexts(),
    )
    return remember(texts.airingNext, texts.premiere, texts.finishedDownloaded, texts.week, pending) { texts }
}

/** 每集阶段、资源类别的文案 (原生视图的数据在组合里一次算好, 这里先把字取齐). */
@Immutable
internal class TvSubscribeTexts(
    private val episodeTemplate: String,
    private val stages: Map<EpisodeStage, String>,
    private val kinds: Map<SourceCategory, String>,
) {
    fun episode(sort: String): String = episodeTemplate.replace("%1\$s", sort)

    fun stage(stage: EpisodeStage): String = stages[stage].orEmpty()

    fun kind(kind: SourceCategory): String = kinds[kind].orEmpty()
}

@Composable
internal fun rememberTvSubscribeTexts(): TvSubscribeTexts {
    // 带参数的取成模板 (参数原样塞回占位符), 用的时候再填
    val episode = stringResource(Lang.tv_subscribe_episode, "%1\$s")
    // 产品设计 §12: 等待播出、出了问题 (行上照原因另写)、下载中、等待下载、已下载、已删除、不下载、可播放、等待更新、等待版本
    val stages = mapOf(
        EpisodeStage.NOT_AIRED to stringResource(Lang.tv_subscribe_row_upcoming),
        EpisodeStage.PROBLEM to stringResource(Lang.tv_subscribe_stage_download_failed),
        EpisodeStage.DOWNLOADING to stringResource(Lang.tv_subscribe_stage_downloading),
        EpisodeStage.HELD to stringResource(Lang.tv_subscribe_stage_queued),
        EpisodeStage.DOWNLOADED to stringResource(Lang.tv_subscribe_stage_done),
        EpisodeStage.DELETED to stringResource(Lang.tv_subscribe_stage_removed),
        EpisodeStage.SKIPPED to stringResource(Lang.tv_subscribe_row_not_downloading),
        EpisodeStage.AVAILABLE to stringResource(Lang.tv_subscribe_stage_playable),
        EpisodeStage.WAITING to stringResource(Lang.tv_subscribe_stage_waiting),
        EpisodeStage.NO_VERSION to stringResource(Lang.tv_subscribe_stage_no_version),
    )
    val bt = stringResource(Lang.tv_subscribe_kind_bt)
    val drive = stringResource(Lang.tv_subscribe_kind_drive)
    val web = stringResource(Lang.tv_subscribe_kind_web)
    return remember(episode, stages, bt, drive, web) {
        TvSubscribeTexts(episode, stages, mapOf(SourceCategory.BT to bt, SourceCategory.DRIVE to drive, SourceCategory.WEB to web))
    }
}

/** hero 态的字 (见 [TvSubscribeHeroTexts]); 带参数的取成模板, 算的时候再填 */
@Composable
internal fun rememberTvSubscribeHeroTexts(): TvSubscribeHeroTexts {
    val s1 = "%1\$s"
    val s2 = "%2\$s"
    val d1 = "%1\$d"
    val d2 = "%2\$d"
    val d3 = "%3\$d"
    val base = rememberTvSubscribeTexts()
    val stages = EpisodeStage.entries.associateWith { base.stage(it) }
    val weekdays = listOf(
        stringResource(Lang.tv_subscribe_weekday_1), stringResource(Lang.tv_subscribe_weekday_2), stringResource(Lang.tv_subscribe_weekday_3),
        stringResource(Lang.tv_subscribe_weekday_4), stringResource(Lang.tv_subscribe_weekday_5), stringResource(Lang.tv_subscribe_weekday_6),
        stringResource(Lang.tv_subscribe_weekday_7),
    )
    val texts = TvSubscribeHeroTexts(
        versionLabel = stringResource(Lang.tv_subscribe_label_version),
        noVersionAuto = stringResource(Lang.tv_subscribe_no_version_auto),
        noVersionAired = stringResource(Lang.tv_subscribe_no_version_aired),
        picking = rememberTvSubscribePickingTexts(),
        modes = VersionMode.entries.associateWith { stringResource(tvSubscribeVersionModeLabel(it)) },
        versionMiss = stringResource(Lang.tv_subscribe_version_miss),
        miss = rememberTvSubscribeMissTexts(),
        versionUnlisted = stringResource(Lang.tv_subscribe_version_unlisted),
        unlisted = rememberTvSubscribeUnlistedTexts(),
        update = rememberTvSubscribeUpdateTexts(),
        lateEpisode = tvCountText(Res.plurals.tv_subscribe_late_episode, s1, d2),
        lateEpisodeHours = tvCountText(Res.plurals.tv_subscribe_late_episode_hours, s1, d2),
        lateEpisodePlain = stringResource(Lang.tv_subscribe_late_episode_plain, s1),
        preferenceLabel = stringResource(Lang.tv_subscribe_label_preference),
        anyHeight = stringResource(Lang.tv_subscribe_pref_any_height),
        customHeight = stringResource(Lang.tv_subscribe_pref_height_custom),
        anyKind = stringResource(Lang.tv_subscribe_pref_any_kind),
        listSeparator = stringResource(Lang.list_separator),
        heightAtLeast = stringResource(Lang.tv_subscribe_pref_height, s1),
        include = stringResource(Lang.tv_subscribe_pref_include, s1),
        exclude = stringResource(Lang.tv_subscribe_pref_exclude, s1),
        keywordsMore = stringResource(Lang.tv_subscribe_pref_more, s1, d2),
        weeklyAt = tvCountText(Res.plurals.tv_subscribe_airing_weekly_at, s1, s2, d3),
        weeklyOn = tvCountText(Res.plurals.tv_subscribe_airing_weekly_on, s1, d2),
        nextOn = tvCountText(Res.plurals.tv_subscribe_airing_next, s1, d2),
        nextUnknown = tvCountText(Res.plurals.tv_subscribe_airing_next_unknown, d1),
        premiere = tvCountText(Res.plurals.tv_subscribe_airing_premiere, s1, d2),
        completed = tvCountText(Res.plurals.tv_subscribe_airing_completed, d1),
        noEpisodes = stringResource(Lang.tv_subscribe_airing_unknown),
        date = stringResource(Lang.tv_subscribe_date, d1, d2, "%3\$s"),
        weekdays = weekdays,
        play = stringResource(Lang.tv_subscribe_play, s1),
        playSpecial = stringResource(Lang.tv_subscribe_play_special, s1),
        notAiredYet = stringResource(Lang.tv_subscribe_not_aired_yet),
        playLocal = stringResource(Lang.tv_subscribe_play_local),
        doneStorageMissing = stringResource(Lang.tv_subscribe_done_storage_missing),
        awaitingNewCopy = stringResource(Lang.tv_subscribe_stage_awaiting_new_copy),
        playOnline = stringResource(Lang.tv_subscribe_play_online),
        playAired = stringResource(Lang.tv_subscribe_play_aired),
        episodesHeader = stringResource(Lang.tv_subscribe_episodes_header),
        downloaded = stringResource(Lang.tv_subscribe_downloaded, d1),
        downloadedSize = stringResource(Lang.tv_subscribe_downloaded_size, d1, s2),
        downloading = stringResource(Lang.tv_subscribe_downloading, d1),
        episode = stringResource(Lang.tv_subscribe_episode, s1),
        stages = stages,
        downloadingPercent = stringResource(Lang.tv_subscribe_stage_downloading_at, s1),
        pausedAt = stringResource(Lang.tv_subscribe_stage_paused_at, s1),
        awaitingInfo = stringResource(Lang.cache_details_torrent_state_downloading_metadata),
        airsAt = stringResource(Lang.tv_subscribe_airs_at, s1),
        airedHours = stringResource(Lang.tv_subscribe_aired_hours, d1),
        airedDays = tvCountText(Res.plurals.tv_subscribe_aired_days, d1),
        searchInDays = tvCountText(Res.plurals.tv_subscribe_late_in_search_days, d1),
        searchInHours = tvCountText(Res.plurals.tv_subscribe_late_in_search_hours, d1),
        alertInDays = tvCountText(Res.plurals.tv_subscribe_late_in_alert_days, d1),
        alertInHours = tvCountText(Res.plurals.tv_subscribe_late_in_alert_hours, d1),
        usualLagDays = tvCountText(Res.plurals.tv_subscribe_usual_lag_days, d1),
        usualLagHours = tvCountText(Res.plurals.tv_subscribe_usual_lag_hours, d1),
        searchNote = stringResource(Lang.tv_subscribe_late_note_search, s1),
        alertNote = stringResource(Lang.tv_subscribe_late_note_alert, s1),
        remainingMinutes = stringResource(Lang.tv_subscribe_remaining_minutes, d1),
        remainingHours = stringResource(Lang.tv_subscribe_remaining_hours, d1),
        sizeOf = stringResource(Lang.tv_subscribe_size_of, s1, s2),
        watched = stringResource(Lang.tv_subscribe_watched),
        aired = stringResource(Lang.tv_subscribe_stage_aired),
        missingOnRoute = stringResource(Lang.tv_subscribe_stage_missing_on_route),
        followStats = stringResource(Lang.tv_subscribe_follow_stats, d1, d2),
        otherVersions = stringResource(Lang.tv_subscribe_other_versions, d1),
        attempts = tvCountText(Res.plurals.tv_subscribe_attempts, d1),
        lookLimit = stringResource(Lang.tv_subscribe_look_held_limit, s1),
        lookBlocked = stringResource(Lang.tv_subscribe_look_held_blocked, s1),
        lookLimitNote = stringResource(Lang.tv_subscribe_look_held_limit_note, s1),
        lookBlockedNote = stringResource(Lang.tv_subscribe_look_held_blocked_note, s1),
        hintPlay = stringResource(Lang.tv_subscribe_hint_play),
        kinds = SourceCategory.entries.associateWith { base.kind(it) },
        // 同通知右栏那一句 (tvFailReasonLine)
        failNoInfo = stringResource(Lang.tv_subscribe_fail_no_info),
        failStalledHours = tvCountText(Res.plurals.tv_subscribe_fail_stuck_bt, d1),
        failStalled = stringResource(Lang.tv_subscribe_fail_stuck_other),
        failFailed = stringResource(Lang.tv_subscribe_fail_failed),
        failReleaseGone = stringResource(Lang.tv_subscribe_fail_release_gone),
        failNoFile = stringResource(Lang.tv_subscribe_fail_no_file),
        failNotOnVersion = stringResource(Lang.tv_subscribe_fail_not_on_version),
        failRejected = DownloadRejection.entries.associateWith { stringResource(rejectionText(it)) },
        lateReason = stringResource(Lang.tv_subscribe_reason_late),
        holdReasons = mapOf(
            DeviceHold.STORAGE to stringResource(Lang.tv_subscribe_hold_storage),
            DeviceHold.LOW_SPACE to stringResource(Lang.tv_subscribe_hold_low_space),
            DeviceHold.BT_SERVICE to stringResource(Lang.tv_subscribe_hold_bt_service),
            DeviceHold.DRIVE_LOGIN to stringResource(Lang.tv_subscribe_hold_drive_login),
            DeviceHold.DRIVE_SPACE to stringResource(Lang.tv_subscribe_hold_drive_space),
        ),
        hintDetails = stringResource(Lang.tv_subscribe_hint_details),
    )
    // 每次组合都取一遍字很便宜; 按值比, 字没变 (同一种语言) 时给出同一个对象
    return remember(texts.versionLabel, texts.play, texts.date, texts.weekdays, texts.stages, texts.kinds) { texts }
}
