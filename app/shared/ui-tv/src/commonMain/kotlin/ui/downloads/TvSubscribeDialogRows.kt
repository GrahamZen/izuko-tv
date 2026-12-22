/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.todayIn
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.subscription.rules.NothingToLookFor
import me.him188.ani.app.domain.subscription.rules.nothingToLookForAtSubscribing
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SeriesWork
import me.him188.ani.app.domain.subscription.SeriesWorkKind
import me.him188.ani.app.domain.subscription.SubjectAiring
import me.him188.ani.app.domain.subscription.SubscribeDownloadPreview
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_new_works_off
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_new_works_on
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_caption
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_check
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_row
import me.him188.ani.app.ui.lang.tv_subscribe_toast_new_works_off
import me.him188.ani.app.ui.lang.tv_subscribe_toast_new_works_on
import me.him188.ani.app.ui.lang.tv_subscribe_confirm_title
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_save
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_adds
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_removes
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_removes_confirm
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_unchanged
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_series_hint
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_series_title
import me.him188.ani.app.ui.lang.tv_subscribe_headline_airing
import me.him188.ani.app.ui.lang.tv_subscribe_headline_airing_open
import me.him188.ani.app.ui.lang.tv_subscribe_headline_airing_plain
import me.him188.ani.app.ui.lang.tv_subscribe_headline_finished
import me.him188.ani.app.ui.lang.tv_subscribe_headline_finished_plain
import me.him188.ani.app.ui.lang.tv_subscribe_headline_not_aired
import me.him188.ani.app.ui.lang.tv_subscribe_headline_not_aired_tbd
import me.him188.ani.app.ui.lang.tv_subscribe_reading
import me.him188.ani.app.ui.lang.tv_subscribe_review_note
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_sentence_pair
import me.him188.ani.app.ui.lang.tv_subscribe_series_none
import me.him188.ani.app.ui.lang.tv_subscribe_series_row
import me.him188.ani.app.ui.lang.tv_subscribe_settings_subtitle
import me.him188.ani.app.ui.lang.tv_subscribe_settings_title
import me.him188.ani.app.ui.lang.tv_subscribe_subscribe
import me.him188.ani.app.ui.lang.tv_subscribe_toast_review_after_batch
import me.him188.ani.app.ui.lang.tv_subscribe_toast_review_later
import me.him188.ani.app.ui.lang.tv_subscribe_toast_not_aired
import me.him188.ani.app.ui.lang.tv_subscribe_toast_not_aired_some
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unlisted_no_episodes
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unlisted_some
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unlisted_undated
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unlisted_unread
import me.him188.ani.app.ui.lang.tv_subscribe_toast_subscribed_many
import me.him188.ani.app.ui.lang.tv_subscribe_toast_subscribed_named
import me.him188.ani.app.ui.lang.tv_subscribe_toast_subscribed_plain
import me.him188.ani.app.ui.lang.tv_subscribe_toast_subscribed_series
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unsubscribed_series
import me.him188.ani.app.ui.lang.tv_subscribe_toast_unsubscribed_series_deleted
import me.him188.ani.datasources.api.PackedDate
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_downloads
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_downloads_auto
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_downloads_finished
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_downloads_new
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_downloads_none
import me.him188.ani.app.ui.lang.tv_subscribe_dialog_sentence_subscribe
import me.him188.ani.app.ui.lang.tv_subscribe_review_note_aired
import me.him188.ani.app.ui.lang.tv_subscribe_toast_aired
import org.jetbrains.compose.resources.pluralStringResource
import me.him188.ani.app.ui.foundation.getPluralStringOffMain

/*
 * 订阅弹窗 (产品设计「订阅弹窗」): 一种弹窗三种用法 ([TvSubscribeDialogUse]), 弹窗上改了的在它的请求里 ([TvSubscribeDialogRequest]);
 * 各行、改了以后按主按钮会怎样见 TvSubscribeDialogPicks.kt, 同系列胶囊上的短名见 TvSubscribeSeriesNames.kt.
 * 弹窗里不定下载与版本: 订上的下载照这一类的默认设置、版本自动 (见 SubscriptionCommands.subscribe), 查到版本后进「已查到版本」, 在通知里逐部查看.
 * 这里还有打开前要读的 ([subscribeFacts]) 与几处共用的字 (标题下那一行、底部那一句).
 */

/** 订阅弹窗是哪种用法 (标题、主按钮、按了以后订不订这一部自己) */
internal enum class TvSubscribeDialogUse {
    /** 菜单里点「订阅」: 标题「订阅「番名」」, 主按钮「订阅」, 这一部连同选中的同系列一起订上 */
    SUBSCRIBE,

    /** 订阅详情的「订阅设置」: 标题「订阅设置」, 主按钮「保存」 */
    SETTINGS,

    /** 新作通知详情里的「编辑」: 那个系列 (认系列的那一部自己也是一颗胶囊), 标题「「系列名」系列」, 主按钮「保存」 */
    SERIES,
}

/**
 * 一层订阅弹窗 ([TvSubscribeFlow.requests]): [id] 认是哪一层; [use] 哪种用法; [subjectId] 这一部 (新作通知的编辑是认系列的那一部,
 * [me.him188.ani.app.domain.subscription.NewWorksWatch.seriesId]), 名字 [title] (新作通知的编辑是系列名); 播到哪 [airing] 与首播日期 [airDate]
 * (标题下那一行; 读不出来为 null / [PackedDate.Invalid]; 新作通知的编辑不写); 弹窗上改了的 [picks]; [landing] = 盖上来的弹窗 (长按开的简介) 关掉后
 * 焦点落哪一颗 (看的那一部; null = 主按钮). 简介开着时这一层不画, 回来照这一份原样画.
 */
@Immutable
internal data class TvSubscribeDialogRequest(
    val id: Long,
    val use: TvSubscribeDialogUse,
    val subjectId: Int,
    val title: String,
    val airing: SubjectAiring? = null,
    val airDate: PackedDate = PackedDate.Invalid,
    /** 订的那一刻为什么还没有能查的集 (见 [TvSubscribeFacts.nothingToLookFor]) */
    val nothingToLookFor: NothingToLookFor? = null,
    /** 订上的话属于哪一类、会不会自动下载、下几集 (见 [TvSubscribeModel.subscribeDownloadPreview]); 读不出来为 null */
    val downloadPreview: SubscribeDownloadPreview? = null,
    val picks: TvSubscribePicks = TvSubscribePicks(),
    val landing: String? = null,
)

/**
 * 按主按钮时新作通知认哪个系列: 开着的那一份 [existing] ([me.him188.ani.app.domain.subscription.NewWorksWatch.seriesId]; 没开为 null,
 * 关掉照它); 没开时开 [subjectId] 所在的系列 ([tvNewWorksSeriesSubject]), 系列名 [name] ([tvNewWorksSeriesName]).
 */
@Immutable
internal data class TvNewWorksSeries(val existing: Int?, val subjectId: Int, val name: String)

/** 「同系列作品」那一排里每颗最宽多宽 (作品名长的截断, 聚焦时走马灯; 一排放不下时整行横着滚) */
internal val TV_SERIES_CHIP_MAX_WIDTH = 220.dp

/**
 * 点「订阅」时先读的一部作品: 条目与分集 [info] (本地没有分集的取过一次; 读不出来为 null)、播到哪 [airing] (读不出来为 null)、
 * 首播日期 [airDate]、名字 [title]、为什么还没有能查的集 [nothingToLookFor] (还没开播、首播过了却没有分集这些; 订阅的提示照它写,
 * 见 [nothingToLookForAtSubscribing]).
 */
internal class TvSubscribeFacts(
    val info: SubjectCollectionInfo?,
    val airing: SubjectAiring?,
    val airDate: PackedDate,
    val title: String,
    val nothingToLookFor: NothingToLookFor? = null,
) {
    /** 已经有集播出 (读不出播到哪的照有) */
    val hasAired: Boolean get() = airing?.state != AiringState.NOT_AIRED
}

/** 读 [subjectId] 的 [TvSubscribeFacts]: 本地没有条目或没有分集时先取一次 (见 [TvSubscribeModel.infoFetched]) */
internal suspend fun TvSubscribeModel.subscribeFacts(subjectId: Int): TvSubscribeFacts {
    val (info, unread) = infoRead(subjectId)
    val now = Clock.System.now()
    val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
    val airing = info?.airing(now, today)
    return TvSubscribeFacts(
        info, airing, info?.subjectInfo?.airDate ?: PackedDate.Invalid, info?.subjectInfo?.displayName.orEmpty(),
        nothingToLookFor = nothingToLookForAtSubscribing(info, unread, now, today),
    )
}

/** 标题下那一行的字 (见 [tvSubscribeHeadlineOf]) */
@Composable
internal fun tvSubscribeHeadlineText(headline: TvSubscribeHeadline): String = when (headline) {
    is TvSubscribeHeadline.Airing -> when {
        headline.aired > 0 && headline.total != null -> pluralStringResource(Res.plurals.tv_subscribe_headline_airing, headline.total, headline.aired, headline.total)
        headline.aired > 0 -> stringResource(Lang.tv_subscribe_headline_airing_open, headline.aired)
        else -> stringResource(Lang.tv_subscribe_headline_airing_plain)
    }

    is TvSubscribeHeadline.NotAired -> headline.date?.let { stringResource(Lang.tv_subscribe_headline_not_aired, it.year, it.month.number, it.day) }
        ?: stringResource(Lang.tv_subscribe_headline_not_aired_tbd)

    is TvSubscribeHeadline.Finished -> headline.total?.let { stringResource(Lang.tv_subscribe_headline_finished, it) }
        ?: stringResource(Lang.tv_subscribe_headline_finished_plain)

    TvSubscribeHeadline.Unknown -> ""
}

/** 订阅弹窗的标题 (读的时候转圈的那一个同它, 换过去时不跳字) */
@Composable
internal fun tvSubscribeDialogTitle(use: TvSubscribeDialogUse, title: String): String = when (use) {
    TvSubscribeDialogUse.SUBSCRIBE -> stringResource(Lang.tv_subscribe_confirm_title, title)
    TvSubscribeDialogUse.SETTINGS -> stringResource(Lang.tv_subscribe_settings_title)
    TvSubscribeDialogUse.SERIES -> stringResource(Lang.tv_subscribe_dialog_series_title, title)
}

/** 标题下那一行: 订阅时写播到哪 ([tvSubscribeHeadlineOf]); 订阅设置写「番名 · 播到哪」; 新作通知的「编辑」不写 */
@Composable
private fun tvSubscribeDialogSubtitle(request: TvSubscribeDialogRequest): String {
    if (request.use == TvSubscribeDialogUse.SERIES) return ""
    val headline = tvSubscribeHeadlineText(tvSubscribeHeadlineOf(request.airing, request.airDate))
    return when {
        request.use == TvSubscribeDialogUse.SUBSCRIBE -> headline
        headline.isEmpty() -> request.title
        else -> stringResource(Lang.tv_subscribe_settings_subtitle, request.title, headline)
    }
}

/**
 * 底部那一句, 写按主按钮会怎样 ([outcome]): 同系列一起订几部、取消订阅几部 (后面有取消订阅的确认时 [confirmsUnsubscribe] 只写「将取消订阅同系列 N 部作品。」,
 * 下载怎么办在确认上说; 没有确认时写清没下完的停下、下好的保留)、新作通知打开或关掉,
 * 这一部自己订上会自动下载时写下几集 ([preview], 见 [tvSubscribeDownloadSentence]), 有新订上的再接 [reviewNote] (「找到版本后发送通知…」, 照「播出后」通知的
 * 「新集播出后会通知你…」, 见 [tvSubscribeReviewNoteOf]; null 不接); 要订而上面一句都没有时写「将订阅这部作品。」;
 * 什么都不变时写 [unchanged] (订阅设置写版本与下载在哪里改, 见 [tvSubscribeSettingsNote]; 别的「没有改动。」).
 */
@Composable
private fun tvSubscribeDialogSentence(
    outcome: TvSubscribeOutcome,
    confirmsUnsubscribe: Boolean,
    unchanged: String,
    reviewNote: StringResource?,
    preview: SubscribeDownloadPreview? = null,
): String {
    val pair = stringResource(Lang.tv_subscribe_sentence_pair, "%1\$s", "%2\$s")
    val parts = buildList {
        if (outcome.added.isNotEmpty()) add(stringResource(Lang.tv_subscribe_dialog_sentence_adds, outcome.added.size))
        if (outcome.removed.isNotEmpty()) {
            add(stringResource(if (confirmsUnsubscribe) Lang.tv_subscribe_dialog_sentence_removes_confirm else Lang.tv_subscribe_dialog_sentence_removes, outcome.removed.size))
        }
        when (outcome.newWorks) {
            TvNewWorksChange.TURN_ON -> add(stringResource(Lang.tv_subscribe_dialog_sentence_new_works_on))
            TvNewWorksChange.TURN_OFF -> add(stringResource(Lang.tv_subscribe_dialog_sentence_new_works_off))
            TvNewWorksChange.NONE, TvNewWorksChange.DECLINE -> {}
        }
        if (outcome.subscribesSelf) tvSubscribeDownloadSentence(preview)?.let(::add)
        if (outcome.subscribes > 0 && reviewNote != null) add(stringResource(reviewNote))
        if (isEmpty() && outcome.subscribes > 0) add(stringResource(Lang.tv_subscribe_dialog_sentence_subscribe))
    }
    if (parts.isEmpty()) return unchanged
    return parts.reduce { a, b -> tvFill(pair, a, b) }
}

/**
 * 这一部订上会自动下载时 ([preview] 见 [SubscribeDownloadPreview]) 底下那一句: 连载中「选定版本后，自动下载已播出的 N 集和之后的新集。」(一集都没有「…自动下载之后的新集。」),
 * 已完结「选定版本后，自动下载 N 集。」(一集都没有「这部作品暂无需要下载的剧集。」); 已播出的读不出来写「选定版本后自动下载。」. 不自动下载、读不出来为 null
 */
@Composable
private fun tvSubscribeDownloadSentence(preview: SubscribeDownloadPreview?): String? {
    if (preview?.auto != true) return null
    val count = preview.episodes?.size ?: return stringResource(Lang.tv_subscribe_dialog_sentence_downloads_auto)
    return when {
        preview.finished && count > 0 -> pluralStringResource(Res.plurals.tv_subscribe_dialog_sentence_downloads_finished, count, count)
        preview.finished -> stringResource(Lang.tv_subscribe_dialog_sentence_downloads_none)
        count > 0 -> pluralStringResource(Res.plurals.tv_subscribe_dialog_sentence_downloads, count, count)
        else -> stringResource(Lang.tv_subscribe_dialog_sentence_downloads_new)
    }
}

/**
 * 新订上的作品照不照「播出后」通知 ([NoDownloadNotice.AIRED]: 下载关着的不在后台选版本): 选了「播出后」、两类作品默认都不下载为 true;
 * 没选「播出后」或两类都自动下载为 false; 一类下一类不下为 null (照作品完没完结, 订之前说不准). 读不出设置为 false
 */
internal fun tvSubscribeNewAiredOnly(settings: SubscriptionSettings?): Boolean? {
    if (settings?.noDownloadNotice != NoDownloadNotice.AIRED) return false
    val off = listOf(settings.defaults.airing, settings.defaults.finished).count { it == DownloadMode.OFF }
    return when (off) {
        2 -> true
        0 -> false
        else -> null
    }
}

/**
 * 订阅弹窗底下那一句里新订上的那一截: 照「播出后」通知的写播出后通知, 平常写找到版本后通知. 知道这一部自己自动不自动下载 ([selfAuto], 见 [SubscribeDownloadPreview.auto])
 * 时照它 (下载的照常查版本); 不知道时照两类的默认 ([tvSubscribeNewAiredOnly]), 说不准的不写
 */
internal fun tvSubscribeReviewNoteOf(settings: SubscriptionSettings?, selfAuto: Boolean? = null): StringResource? = when {
    settings?.noDownloadNotice != NoDownloadNotice.AIRED -> Lang.tv_subscribe_review_note
    selfAuto != null -> if (selfAuto) Lang.tv_subscribe_review_note else Lang.tv_subscribe_review_note_aired
    else -> when (tvSubscribeNewAiredOnly(settings)) {
        true -> Lang.tv_subscribe_review_note_aired
        false -> Lang.tv_subscribe_review_note
        null -> null
    }
}

/**
 * 订阅弹窗按了主按钮、办完之后的提示: 订上了几部 (这一部自己 [self], 名字 [name]; 同系列 [added] 部; 接「查到版本后会发送通知。」,
 * 这一部还没有能查的集时换成为什么 ([nothingToLookFor]: 「这部作品开播后查找版本…」这些), 一起订的同系列里还没有能查的集的 ([others]) 再接
 * 「其中 N 部尚未开播…」「其中 N 部还没有分集信息…」([tvSubscribeOthersLaterText]),
 * 后台订上的还有 [behind] 部在这一批里查着时接「正在为另外 N 部作品查找版本，完成后会一并通知。」, 见 [tvSubscribeLaterText])、
 * 取消订阅了同系列 [removed] 部 (已下载的保留; 取消订阅的确认上勾了删除时写删了几集 [deleted])、新作通知怎样了 [newWorks] (办成了的才写); 有写不进的 ([failed]) 末尾接「暂时无法保存，请稍后重试」
 * (一样都没办成时只写这一句). 订上的都照「播出后」通知 ([aired], 见 [TvSubscribeModel.airedOnlyAll]) 时接的是「新集播出后会通知你。」, 不写查版本.
 * 什么都没办、也没有写不进的为 null.
 */
internal suspend fun tvSubscribeSubmitToast(
    self: Boolean,
    name: String,
    added: Int,
    removed: Int,
    newWorks: TvNewWorksChange,
    failed: Boolean = false,
    behind: Int = 0,
    nothingToLookFor: NothingToLookFor? = null,
    others: TvNothingToLookForCounts = TvNothingToLookForCounts(),
    deleted: Int? = null,
    notDeleted: Int = 0,
    aired: Boolean = false,
): String? {
    val pair = getStringOffMain(Lang.tv_subscribe_sentence_pair, "%1\$s", "%2\$s")
    val later = if (aired) {
        getStringOffMain(Lang.tv_subscribe_toast_aired)
    } else {
        tvSubscribeLaterText(behind, nothingToLookFor.takeIf { self })
            .let { text -> tvSubscribeOthersLaterText(others)?.let { tvFill(pair, text, it) } ?: text }
    }
    val parts = buildList {
        when {
            self && name.isNotEmpty() && added > 0 -> add(getStringOffMain(Lang.tv_subscribe_toast_subscribed_many, name, added + 1, added, later))
            self && name.isNotEmpty() -> add(getStringOffMain(Lang.tv_subscribe_toast_subscribed_named, name, later))
            self -> add(tvFill(pair, getStringOffMain(Lang.tv_subscribe_toast_subscribed_plain), later))
            added > 0 -> add(getStringOffMain(Lang.tv_subscribe_toast_subscribed_series, added, later))
        }
        when {
            removed > 0 && deleted != null -> add(getPluralStringOffMain(Res.plurals.tv_subscribe_toast_unsubscribed_series_deleted, deleted, removed, deleted))
            removed > 0 -> add(getStringOffMain(Lang.tv_subscribe_toast_unsubscribed_series, removed))
        }
        if (notDeleted > 0) add(tvDeleteFailedText(notDeleted))
        when (newWorks) {
            TvNewWorksChange.TURN_ON -> add(getStringOffMain(Lang.tv_subscribe_toast_new_works_on))
            TvNewWorksChange.TURN_OFF -> add(getStringOffMain(Lang.tv_subscribe_toast_new_works_off))
            TvNewWorksChange.NONE, TvNewWorksChange.DECLINE -> {}
        }
        if (failed) add(getStringOffMain(Lang.tv_subscribe_review_toast_failed))
    }
    return parts.takeIf { it.isNotEmpty() }?.reduce { a, b -> tvFill(pair, a, b) }
}

/** 一起订上的几部里还没有能查的集的: 尚未开播的 [notAired] 部, 首播过了 Bangumi 上却还没有分集 (或分集都没写日期) 的 [unlisted] 部 */
internal data class TvNothingToLookForCounts(val notAired: Int = 0, val unlisted: Int = 0)

/**
 * 订上的 [subjectIds] 里还没有能查的集的各有几部 ([TvNothingToLookForCounts]): 各读一次条目与分集 (本地没有分集的才去取, 同时取,
 * 见 [subscribeFacts]; 订上的那一刻取一次). 读不到的不算 (协调器之后会补取).
 */
internal suspend fun TvSubscribeModel.nothingToLookForAmong(subjectIds: Collection<Int>): TvNothingToLookForCounts = coroutineScope {
    val reasons = subjectIds.map { id -> async { subscribeFacts(id).nothingToLookFor } }.awaitAll()
    TvNothingToLookForCounts(
        notAired = reasons.count { it == NothingToLookFor.NOT_AIRED },
        unlisted = reasons.count { it == NothingToLookFor.NO_EPISODES || it == NothingToLookFor.UNDATED },
    )
}

/**
 * 一起订上的几部里还没有能查的集的那一句 ([counts]): 「其中 N 部尚未开播，开播后查找版本。」「其中 N 部的分集信息不完整，补全后会自动查找版本。」
 * (订阅弹窗的同系列、导入收藏); 都没有为 null.
 */
internal suspend fun tvSubscribeOthersLaterText(counts: TvNothingToLookForCounts): String? {
    val parts = buildList {
        if (counts.notAired > 0) add(getPluralStringOffMain(Res.plurals.tv_subscribe_toast_not_aired_some, counts.notAired, counts.notAired))
        if (counts.unlisted > 0) add(getPluralStringOffMain(Res.plurals.tv_subscribe_toast_unlisted_some, counts.unlisted, counts.unlisted))
    }
    if (parts.isEmpty()) return null
    val pair = getStringOffMain(Lang.tv_subscribe_sentence_pair, "%1\$s", "%2\$s")
    return parts.reduce { a, b -> tvFill(pair, a, b) }
}

/**
 * 订上以后那一句: 平常是「查到版本后会发送通知。」; 还没有能查的集的 ([nothingToLookFor]) 写为什么、什么时候查 (尚未开播的「这部作品开播后查找版本，
 * 查到后发送通知。」; 首播过了却没有分集的「Bangumi 上还没有这部作品的分集信息，有了分集后自动查找版本。」, 这时不进通知);
 * 后台订上的还有 [behind] 部在这一批里查着 (见 [tvSubscribeBackgroundBatch]) 时, 「已查到版本」要等它们查完才一起弹,
 * 写「正在为另外 N 部作品查找版本，完成后会一并通知。」
 */
internal suspend fun tvSubscribeLaterText(behind: Int, nothingToLookFor: NothingToLookFor? = null): String = when (nothingToLookFor) {
    NothingToLookFor.NOT_AIRED -> getStringOffMain(Lang.tv_subscribe_toast_not_aired)
    NothingToLookFor.NO_EPISODES -> getStringOffMain(Lang.tv_subscribe_toast_unlisted_no_episodes)
    NothingToLookFor.UNDATED -> getStringOffMain(Lang.tv_subscribe_toast_unlisted_undated)
    NothingToLookFor.UNREAD -> getStringOffMain(Lang.tv_subscribe_toast_unlisted_unread)
    null -> if (behind > 0) getPluralStringOffMain(Res.plurals.tv_subscribe_toast_review_after_batch, behind, behind) else getStringOffMain(Lang.tv_subscribe_toast_review_later)
}

/**
 * 订阅弹窗 (见文件头; 产品设计「订阅弹窗」): 选项弹窗 ([TvSubscribeSettingsDialog], 窄的那档宽, 内容是原生的选项框, 没有「说明」), 标题
 * ([tvSubscribeDialogTitle]) 与标题下一行 ([tvSubscribeDialogSubtitle]). 几行 ([tvSubscribeDialogRows]):
 * - 「同系列作品」: 这个系列里除了这一部以外的每一部一颗 (新作通知的编辑连认系列的那一部也列), 首播先后, 胶囊上写短名 ([tvSeriesShortName]);
 *   订阅着的一打开就选中, 按一颗换选中, 长按开那一部的简介 ([TvSubscribeFlow.openSeriesIntro]: 「选择」/「取消选择」也改这一排, 上下键换相邻的一部);
 *   下面一行小字照焦点写 (在某一颗上写它的全名 · 类型 · 年份 · 集数 · 播到哪, 不在这一排写「选中的一起订阅。长按可查看简介。」);
 *   一部都没有时写「暂无其他作品」;
 * - 「新作通知」: 一个勾选框「有新作时通知我」(这个系列开着的勾着; 订阅时没开过的默认勾着, 订阅设置、编辑照现在开没开), 下面一句写它是什么.
 * 同系列、订阅着的、新作通知还没读出来时两行先写在读 (流程已经一起等过一会儿, 见 [TvSubscribeFlow.subscribe]), 读出来换上, 行不变高.
 * 分隔线下一句写按主按钮会怎样 ([tvSubscribeDialogSentence]), 右边主按钮 (订阅「订阅」, 别的「保存」), 一打开焦点在它上面; 简介关掉回来落回看的那一部
 * ([TvSubscribeDialogRequest.landing]). 按主按钮照 [TvSubscribeOutcome] 办 ([TvSubscribeFlow.submit]); 按返回关掉这一层, 不改.
 */
@Composable
internal fun TvSubscribeDialogContent(flow: TvSubscribeFlow, request: TvSubscribeDialogRequest) {
    val model = flow.model
    val toaster = LocalToaster.current
    val id = request.id
    val series = rememberTvSeriesWorks(request.subjectId, model)
    val presence = tvSeriesPresenceOf(series)
    val profile by model.subscriptions.collectAsState()
    val watches by model.newWorks.collectAsState()
    val offs by model.newWorksOff.collectAsState()
    val today = remember { Clock.System.todayIn(TimeZone.currentSystemDefault()) }
    // 新作通知的编辑: 认系列的那一部自己也是一颗 (系列关系表里有它时)
    val anchor = remember(request.use, request.subjectId) { if (request.use == TvSubscribeDialogUse.SERIES) model.seriesNode(request.subjectId) else null }
    val entries = remember(series, anchor, today) {
        series?.works?.let { works -> tvSubscribeSeriesEntries(listOfNotNull(anchor?.let { SeriesWork(it, SeriesWorkKind.MAIN) }) + works, today) }.orEmpty()
    }
    val seriesName = remember(series, request.title, request.airDate, anchor) {
        tvSeriesNameOf(series?.works.orEmpty(), request.title, anchor?.airDate ?: request.airDate)
    }
    val facts = tvSeriesEntryFacts()
    val read = presence != TvSeriesPresence.LOADING && profile != null && watches != null && offs != null
    val works = if (!read) null else entries.map { entry ->
        TvSubscribePickWork(entry.subjectId, tvSeriesShortName(entry.title, seriesName), listOf(entry.title, facts(entry)).filter { it.isNotEmpty() }.joinToString(" · "))
    }
    val watch = tvNewWorksOfSeries(request.subjectId, series, watches)
    val base = TvSubscribeBaseline(
        works = works,
        subscribed = profile?.keys.orEmpty(),
        newWorks = watch != null,
        // 订阅时没定过的系列 (没开过、也没被你关过) 默认勾上; 订阅设置、编辑照现在开没开 (按「保存」不顺带打开)
        newWorksByDefault = request.use == TvSubscribeDialogUse.SUBSCRIBE && tvNewWorksOffOfSeries(request.subjectId, series, offs) == null,
        subscribesSelf = request.use == TvSubscribeDialogUse.SUBSCRIBE,
    )
    val picks = request.picks
    val outcome = tvSubscribeOutcomeOf(base, picks)
    var focused by remember { mutableStateOf<String?>(null) }
    val texts = TvSubscribeDialogTexts(
        seriesRow = stringResource(Lang.tv_subscribe_series_row),
        newWorksRow = stringResource(Lang.tv_subscribe_new_works_row),
        reading = stringResource(Lang.tv_subscribe_reading),
        seriesNone = stringResource(Lang.tv_subscribe_series_none),
        seriesHint = stringResource(Lang.tv_subscribe_dialog_series_hint),
        newWorksCheck = stringResource(Lang.tv_subscribe_new_works_check),
        newWorksCaption = stringResource(Lang.tv_subscribe_new_works_caption),
    )
    val chipMaxWidthPx = with(LocalDensity.current) { TV_SERIES_CHIP_MAX_WIDTH.roundToPx() }
    val seriesAnchor = request.landing?.let(::tvSubscribePickWorkOf)
    val newWorksSeries = TvNewWorksSeries(
        existing = watch?.seriesId,
        subjectId = tvNewWorksSeriesSubject(request.subjectId, series),
        name = tvNewWorksSeriesName(request.title, series),
    )
    TvSubscribeSettingsDialog(
        title = tvSubscribeDialogTitle(request.use, request.title),
        subtitle = tvSubscribeDialogSubtitle(request),
        onDismiss = { flow.closeRequest(id) },
        summary = tvSubscribeDialogSentence(
            outcome,
            // 「操作前确认 · 取消订阅」开着: 去掉勾的按下去先弹确认, 下载怎么办在确认上说
            confirmsUnsubscribe = model.confirms.collectAsState().value?.unsubscribe != false,
            unchanged = stringResource(if (request.use == TvSubscribeDialogUse.SETTINGS) tvSubscribeSettingsNote() else Lang.tv_subscribe_dialog_sentence_unchanged),
            reviewNote = tvSubscribeReviewNoteOf(model.config.collectAsState().value, request.downloadPreview?.auto?.takeIf { outcome.subscribesSelf }),
            preview = request.downloadPreview,
        ),
        confirmLabel = stringResource(if (request.use == TvSubscribeDialogUse.SUBSCRIBE) Lang.tv_subscribe_subscribe else Lang.tv_subscribe_dialog_save),
        onConfirm = { flow.submit(request, outcome, newWorksSeries, toaster) },
        rows = tvSubscribeDialogRows(base, picks, focused, texts, chipMaxWidthPx, seriesAnchor),
        // 照请求里此刻的那一份改 (连着按两下、还没重组时第二下不盖掉第一下)
        onControlClick = { cid -> flow.updateRequest(id) { r -> r.picks.click(cid, base)?.let { r.copy(picks = it) } ?: r } },
        onControlLongClick = { cid ->
            val work = tvSubscribePickWorkOf(cid)
            val entry = entries.firstOrNull { it.subjectId == work }
            if (entry != null && read) flow.openSeriesIntro(id, entry, entries)
        },
        maxWidth = TV_SUBSCRIBE_DIALOG_NARROW,
        focusConfirm = true,
        landing = request.landing,
        help = false,
        onControlFocused = { focused = it },
    )
}
