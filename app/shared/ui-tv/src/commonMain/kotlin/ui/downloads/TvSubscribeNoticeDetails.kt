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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.LateSource
import me.him188.ani.app.domain.subscription.schedule.SearchState
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.app.domain.subscription.view.SubscriptionLiveView
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_notice_detail_more_episodes
import me.him188.ani.app.ui.lang.tv_notice_detail_user_picked_waiting
import me.him188.ani.app.ui.lang.tv_notice_detail_why_user_picked
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_found
import me.him188.ani.app.ui.lang.settings_subscribe_bt_stall
import me.him188.ani.app.ui.lang.settings_subscribe_bt_stall_never
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_bt_setting
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_bt_setting_picked
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_kept
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_late_setting
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_source_disabled
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_source_removed
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_unreachable
import me.him188.ani.app.ui.lang.settings_subscribe_late_action
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_looking
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_missing_outside
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_none
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_outside
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_downloads_after
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_late_settings
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_playable_after
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_still_downloading
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_switched
import me.him188.ani.app.ui.lang.tv_subscribe_change
import me.him188.ani.app.ui.lang.tv_subscribe_episode
import me.him188.ani.app.ui.lang.tv_subscribe_play
import me.him188.ani.app.ui.lang.tv_subscribe_remind_download_failed
import me.him188.ani.app.ui.lang.tv_subscribe_remind_download_failed_count
import me.him188.ani.app.ui.lang.tv_subscribe_remind_download_stalled
import me.him188.ani.app.ui.lang.tv_subscribe_remind_download_stalled_count
import me.him188.ani.app.ui.lang.tv_subscribe_remind_late
import me.him188.ani.app.ui.lang.tv_subscribe_remind_late_count
import me.him188.ani.app.ui.lang.tv_subscribe_remind_choose
import me.him188.ani.app.ui.lang.tv_subscribe_remind_choose_episode
import me.him188.ani.app.ui.lang.tv_subscribe_remind_replace
import me.him188.ani.app.ui.lang.tv_subscribe_remind_replace_episode
import me.him188.ani.app.ui.lang.tv_subscribe_stage_late
import me.him188.ani.app.ui.lang.video_player_play
import me.him188.ani.app.ui.notice.TvNoticeAction
import me.him188.ani.app.ui.notice.TvNoticeDestination
import me.him188.ani.app.ui.notice.TvNoticeDetail
import me.him188.ani.app.ui.notice.TvNoticeParagraph
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_subscribe_remind_outside_preference
import me.him188.ani.app.ui.lang.tv_subscribe_remind_outside_preference_count
import me.him188.ani.app.ui.foundation.getPluralStringOffMain

/*
 * 通知右栏里订阅「出了问题」的说明与操作 (产品设计 §11 N3; 文案标准见 notices.md「样子」): 一部一条, 标题照最早那一集的原因;
 * 正文按集写 —— 这一集怎么了 (更新延迟 / 怎么下不成: 原因同订阅详情这一集那一行, 有的后面多半句, 见 TvSubscribeFailReason.kt), 下一行应用做了什么 (另找到了照它下、别的版本也还没有; 不另找的写为什么或别的版本已有),
 * 来源打不开的多一句. 断更的末尾一句「断更等待时间」在设置里能改, BT 没进度判的一句「BT 下载停滞时限」能改.
 * 操作: 「更换第 N 集的资源」、「更改版本」(选了就整部换), 不下载的作品别的版本已有最早那一集时前面多「播放第 N 集」(从那一路播).
 */

/** 一部出了问题的集时能做的操作 (先后 = 右栏里的先后, 第一个最直接) */
internal enum class TvSubscribeAttentionAction {
    /** 从别的版本播最早那一集 (J5.2: 断更只通知的作品, 存着的版本列表看得出别的版本已经有了; 只播, 不改订阅) */
    PLAY,

    /** 最早那一集的资源列表 (换一条; 失效的也能挑) */
    EPISODE,

    /** 有最早那一集的版本列表; 选了一个就整部换成它 ([TvSubscribeHeroDialog.EpisodeVersionChange]) */
    VERSIONS,
}

/**
 * [attention] 能做的操作: 都有「更换第 N 集的资源」「更改版本」; 最早那一集别的版本已经有了
 * ([TvSubscribeStuckEpisode.otherVersion], 断更只通知的才有: 不下载的作品, 或「当前版本断更时」选了「只通知」) 时前面多「播放第 N 集」. 通知里的照此刻补齐的判 ([tvSubscribeAttentionNow]: 参数里不记别的版本)
 */
internal fun tvSubscribeAttentionActions(attention: TvSubscribeAttention): List<TvSubscribeAttentionAction> =
    listOfNotNull(
        TvSubscribeAttentionAction.PLAY.takeIf { attention.first.otherVersion != null },
        TvSubscribeAttentionAction.EPISODE,
        TvSubscribeAttentionAction.VERSIONS,
    )

/** 「出了问题」右栏里的一句字: 一般的 ([TvAttentionText]) 或分单复数的 ([TvAttentionPlural]); 换成字见 [tvAttentionLineText] */
@Immutable
internal sealed interface TvAttentionLine

/** 「出了问题」里的一句字 (操作名、右栏每集那两行): 文案 [resource] 与它的参数 [args] */
@Immutable
internal data class TvAttentionText(val resource: StringResource, val args: List<Any> = emptyList()) : TvAttentionLine

/** 分单复数的一句字: 文案 [resource] 照 [quantity] 选写法, 参数 [args] */
@Immutable
internal data class TvAttentionPlural(val resource: PluralStringResource, val quantity: Int, val args: List<Any> = emptyList()) : TvAttentionLine

/** 套着另一句的一句字: 文案 [resource] 的 `%1$s` 填 [inner] 换成的字 (通知里在原因后面接半句, 见 [tvFailReasonNoticeLine]) */
@Immutable
internal data class TvAttentionWrapped(val resource: StringResource, val inner: TvAttentionLine) : TvAttentionLine

/** [line] 换成字 */
internal suspend fun tvAttentionLineText(line: TvAttentionLine): String = when (line) {
    is TvAttentionText -> getStringOffMain(line.resource, *line.args.toTypedArray())
    is TvAttentionPlural -> getPluralStringOffMain(line.resource, line.quantity, *line.args.toTypedArray())
    is TvAttentionWrapped -> getStringOffMain(line.resource, tvAttentionLineText(line.inner))
}

/**
 * [attention] 的操作 [action] 按钮上的字 (照最早那一集). 有资源可换时写「更换第 N 集的资源」, 否则写「选择第 N 集的资源」,
 * 同资源列表的标题 (见 [tvSubscribeAttentionHolds]).
 */
internal fun tvSubscribeAttentionActionLabel(action: TvSubscribeAttentionAction, attention: TvSubscribeAttention): TvAttentionText = when (action) {
    TvSubscribeAttentionAction.PLAY -> TvAttentionText(Lang.tv_subscribe_play, listOf(attention.first.sort))
    TvSubscribeAttentionAction.EPISODE -> TvAttentionText(
        if (tvSubscribeAttentionHolds(attention)) Lang.tv_subscribe_remind_replace_episode else Lang.tv_subscribe_remind_choose_episode,
        listOf(attention.first.sort),
    )
    TvSubscribeAttentionAction.VERSIONS -> TvAttentionText(Lang.tv_subscribe_change)
}

/** [action] 是第一个时, 通知横幅上短按直接做它、横幅上写的短名 (见 `TvNoticeAction.quick`; 不带集号; 更换 / 选择同 [tvSubscribeAttentionActionLabel]) */
internal fun tvSubscribeAttentionQuickLabel(action: TvSubscribeAttentionAction, attention: TvSubscribeAttention): TvAttentionText = when (action) {
    TvSubscribeAttentionAction.PLAY -> TvAttentionText(Lang.video_player_play)
    TvSubscribeAttentionAction.EPISODE -> TvAttentionText(if (tvSubscribeAttentionHolds(attention)) Lang.tv_subscribe_remind_replace else Lang.tv_subscribe_remind_choose)
    TvSubscribeAttentionAction.VERSIONS -> TvAttentionText(Lang.tv_subscribe_change)
}

/** 通知右栏与横幅都按最早那一集是否有资源可换来命名。 */
internal fun tvSubscribeAttentionHolds(attention: TvSubscribeAttention): Boolean = attention.first.holding

/**
 * 通知标题与订阅详情最上面那一行写的: 照最早那一集的原因 —— 「当前版本尚未更新第 N 集」「下载失败 · 第 N 集」, 那一份还在接着下的
 * ([tvSubscribeStuckWaits]) 写「下载停滞 · 第 N 集」, 只有偏好外的版本有、还没开始下的 ([tvSubscribeOutsidePreference]) 写「第 N 集暂无符合偏好的资源」;
 * 集号是同一种写法的那几集, 挨着的连号并成一段 (「第 01–24 集」, [tvSubscribeReminderSorts]).
 * 多于三段时不写集号, 写一共几集 (「下载失败 · 12 集」; 这时至少 4 集, 英文照复数写).
 */
internal fun tvSubscribeAttentionHeading(attention: TvSubscribeAttention, separator: String): TvAttentionText {
    val waits = tvSubscribeStuckWaits(attention.first)
    val outside = tvSubscribeOutsidePreference(attention.first)
    val same = attention.episodes.filter {
        it.reason == attention.reason && tvSubscribeStuckWaits(it) == waits && tvSubscribeOutsidePreference(it) == outside
    }.map { it.sort }
    val (named, counted) = when {
        attention.reason == TvSubscribePendingReason.LATE -> Lang.tv_subscribe_remind_late to Lang.tv_subscribe_remind_late_count
        waits -> Lang.tv_subscribe_remind_download_stalled to Lang.tv_subscribe_remind_download_stalled_count
        outside -> Lang.tv_subscribe_remind_outside_preference to Lang.tv_subscribe_remind_outside_preference_count
        else -> Lang.tv_subscribe_remind_download_failed to Lang.tv_subscribe_remind_download_failed_count
    }
    val sorts = tvSubscribeReminderSorts(same, separator)
    return if (sorts != null) TvAttentionText(named, listOf(sorts)) else TvAttentionText(counted, listOf(same.size))
}

/**
 * [stuck] 这一集只有偏好外的版本有 (R6.8 找完了, 别的版本有、不满足偏好, 不替你挑; 记成 [FailWhy.NOT_ON_VERSION]): 还没有下载目标, 不是下载出了错.
 * 标题与卡上写「暂无符合偏好的资源」, 正文照旧说别的版本有.
 */
internal fun tvSubscribeOutsidePreference(stuck: TvSubscribeStuckEpisode): Boolean =
    stuck.reason == TvSubscribePendingReason.FAILED && stuck.why == FailWhy.NOT_ON_VERSION

/**
 * 下不成的一集 [stuck] 判下不成的那一份 (没进度、拿不到种子信息) 此刻还在接着下 ([TvSubscribeStuckEpisode.downloading], 领域层现算):
 * 你挑的留着等 (J6.4), 应用挑的找到替换以前接着下 (J6.2); 有进度照常下好. 标题写「下载停滞」, 正文说下载仍在进行.
 * 另找到了的 (J5.1, 正换成另找的那条) 照「下载失败」写换了; 下到一半出错的、建不成的不会自己好, 也照「下载失败」.
 */
internal fun tvSubscribeStuckWaits(stuck: TvSubscribeStuckEpisode): Boolean =
    stuck.reason == TvSubscribePendingReason.FAILED && stuck.downloading && stuck.search != SearchState.FOUND

/**
 * 「出了问题」右栏正文 ([tvSubscribeAttentionBody]) 读的领域层状态: 每集的阶段与问题 (怎么下不成的、是不是用户挑的、另找到哪一步、来源打不开、别的版本已有、
 * 原来那份还在)、订阅下的那份是不是 BT. 通知照它重算 (见 TvNoticeKind.textChanges): 出了问题的集没变而这几样变了也一样.
 */
internal fun tvSubscribeAttentionTextChanges(): Flow<*>? {
    val liveView = GlobalKoin.getOrNull<SubscriptionLiveView>() ?: return null
    return liveView.status.map(::tvSubscribeAttentionTextInputs).distinctUntilChanged()
}

/** [tvSubscribeAttentionTextChanges] 看的那几样: 下载进度这类正文不写的变了不算 */
internal fun tvSubscribeAttentionTextInputs(state: SubscriptionStatus?): Map<Int, Map<Int, List<Any?>>>? =
    state?.subjects?.mapValues { (_, subject) ->
        subject.episodes.associate { episode ->
            val problem = episode.problem
            episode.episodeId to listOf(
                episode.stage, problem?.kind, problem?.failWhy, episode.download?.bt, problem?.userPicked, problem?.search, problem?.stalledAfterHours,
                problem?.keptCopy, problem?.leftDownloading, problem?.lateSource, problem?.elsewhere,
                problem != null && episode.wanted, problem != null && (episode.copies.isNotEmpty() || !episode.download?.mediaId.isNullOrEmpty()),
            )
        }
    }

/**
 * 通知参数里记的卡住的几集 [recorded] (分集、集号、原因与是否有资源可换, 见 TvSubscribeAttentionNotice) 照领域层此刻的 [status] ([subjectId] 那一部) 补齐:
 * 每集换成调度此刻的那一集 ([tvSubscribeStuckOf]: 怎么下不成、另找到哪一步、来源打不开、别的版本已有…); 此刻读不出来的照通知记下的.
 * 右栏正文、操作与操作去哪都照补齐的.
 */
internal fun tvSubscribeAttentionNow(subjectId: Int, recorded: TvSubscribeAttention, status: SubscriptionStatus?): TvSubscribeAttention {
    val live = status?.subjects?.get(subjectId)?.episodes.orEmpty().associateBy { it.episodeId }
    return recorded.copy(episodes = recorded.episodes.map { noticed -> live[noticed.episodeId]?.let(::tvSubscribeStuckOf) ?: noticed })
}

/** [tvSubscribeAttentionNow] 照领域层此刻的状态 (叠上控制台摆的假状态, 同通知的来源) 补齐; 通知标题照它写 */
internal fun tvSubscribeAttentionLive(subjectId: Int, recorded: TvSubscribeAttention): TvSubscribeAttention =
    tvSubscribeAttentionNow(subjectId, recorded, TvSubscribeDebugStage.shown(GlobalKoin.getOrNull<SubscriptionLiveView>()?.status?.value))

/**
 * 右栏正文 ([subjectId] 出了问题的 [attention], 已照此刻补齐, 见 [tvSubscribeAttentionNow]): 一集一段 (至多 [TV_SUBSCRIBE_NOTICE_EPISODES], 多的写「另有 N 集」),
 * 标题是第几集, 几行 ([tvSubscribeStuckLines]): 怎么了、应用做了什么. 末尾: 有断更的集接一句「断更等待时间」在设置里能改 (自动下载的作品连同「当前版本断更时」, [tvSubscribeLateActionApplies]); 有照「BT 下载停滞时限」判下载失败的集
 * 接一句时限在设置里能改、能设为不限 ([tvSubscribeBtStallSentence]). 这一集现在那份是不是 BT 照 [status].
 */
internal suspend fun tvSubscribeAttentionBody(subjectId: Int, attention: TvSubscribeAttention, status: SubscriptionStatus?): List<TvNoticeParagraph> {
    val live = status?.subjects?.get(subjectId)?.episodes.orEmpty().associateBy { it.episodeId }
    val episodes = attention.episodes.map { stuck -> stuck to (live[stuck.episodeId]?.download?.bt == true) }
    val shown = episodes.take(TV_SUBSCRIBE_NOTICE_EPISODES)
    val more = episodes.size - shown.size
    return buildList {
        for ((stuck, bt) in shown) {
            val lines = tvSubscribeStuckLines(stuck, bt).map { tvAttentionLineText(it) }
            add(TvNoticeParagraph(lines.joinToString("\n"), title = getStringOffMain(Lang.tv_subscribe_episode, stuck.sort)))
        }
        if (more > 0) add(TvNoticeParagraph(getPluralStringOffMain(Res.plurals.tv_notice_detail_more_episodes, more, more)))
        if (episodes.any { (stuck, _) -> stuck.reason == TvSubscribePendingReason.LATE }) {
            val wait = getStringOffMain(Lang.settings_subscribe_late_wait)
            val sentence = if (episodes.any { (stuck, _) -> tvSubscribeLateActionApplies(stuck) }) {
                getStringOffMain(Lang.tv_notice_subscribe_stuck_late_settings, wait, getStringOffMain(Lang.settings_subscribe_late_action))
            } else {
                getStringOffMain(Lang.tv_notice_subscribe_stuck_late_setting, wait)
            }
            add(TvNoticeParagraph(sentence))
        }
        tvSubscribeBtStallSentence(episodes.map { (stuck, _) -> stuck })?.let { sentence ->
            val setting = getStringOffMain(Lang.settings_subscribe_bt_stall)
            add(TvNoticeParagraph(getStringOffMain(sentence, setting, getStringOffMain(Lang.settings_subscribe_bt_stall_never))))
        }
    }
}

/**
 * 出了问题的一集 [stuck] 在右栏写的几行: 怎么了 (更新延迟, 或怎么下不成的: 同订阅详情那一行的原因, 有的后面多半句, 见 [tvFailReasonNoticeLine]);
 * 断更的这一路的来源怎么了接一句 ([tvSubscribeLateSourceLine]: 暂时打不开 J4.2、停用了、删掉了 J4.4); 不另找的断更 (J5.2、不下的集) 接一句
 * 当前版本更新后即可播放, 要下的集写更新后会自动下载 ([TvSubscribeStuckEpisode.downloadsAfter]) (这一路的数据源删掉了的等不到、停用了的先要重新启用, 不写; 停用的只写重新启用的指引); 应用做了什么 (照 [TvSubscribeStuckEpisode.search]) —— 另找到了照它下 (J5.1「已为第 N 集更换版本…」)、
 * 正在别的版本里找、别的版本也还没有 (之后接着找)、别的版本有而不符合偏好 (不替你挑, 之后接着找); 不另找的: 断更的别的版本已有时写一句 (只显示), 下不成的写为什么没换 (你挑的资源 J6.4: 那一份还在接着下的
 * [tvSubscribeStuckWaits] 同一句里说下载仍在进行, 别的说不会再重试; 应用挑的都另找, J6.2). 应用挑的那一份还在接着下的
 * (找到替换以前, J6.2) 接一句原来的资源仍在下载. 原来交付过的那份还在的 ([TvSubscribeStuckEpisode.kept]) 最后多一句照常能播.
 * [bt] = 这一集现在那份是 BT.
 */
internal fun tvSubscribeStuckLines(stuck: TvSubscribeStuckEpisode, bt: Boolean): List<TvAttentionLine> {
    val kept = TvAttentionText(Lang.tv_notice_subscribe_stuck_kept).takeIf { stuck.kept }
    // A220 的段落标题已有集号，正文合并缺集原因和下一步。旧版可播放时仍保留提示。
    if (stuck.why == FailWhy.NOT_ON_VERSION && stuck.search == SearchState.OUTSIDE_PREFERENCE) {
        return listOfNotNull(TvAttentionText(Lang.tv_notice_subscribe_stuck_missing_outside), kept)
    }
    val waits = tvSubscribeStuckWaits(stuck)
    val what = when (stuck.reason) {
        TvSubscribePendingReason.LATE -> TvAttentionText(Lang.tv_subscribe_stage_late)
        TvSubscribePendingReason.FAILED -> tvFailReasonNoticeLine(tvSubscribeFailReason(stuck.why, stuck.stalledAfterHours, bt))
    }
    val source = stuck.lateSource?.let(::tvSubscribeLateSourceLine)
    val after = TvAttentionText(if (stuck.downloadsAfter) Lang.tv_notice_subscribe_stuck_downloads_after else Lang.tv_notice_subscribe_stuck_playable_after).takeIf {
        stuck.reason == TvSubscribePendingReason.LATE && stuck.search == SearchState.NOT_SEARCHED && stuck.lateSource != LateSource.REMOVED && stuck.lateSource != LateSource.DISABLED
    }
    val sort = listOf(stuck.sort)
    val done = when (stuck.search) {
        SearchState.FOUND -> TvAttentionText(Lang.tv_notice_subscribe_stuck_switched, sort)
        SearchState.NONE -> TvAttentionText(Lang.tv_notice_subscribe_stuck_none, sort)
        SearchState.OUTSIDE_PREFERENCE -> TvAttentionText(Lang.tv_notice_subscribe_stuck_outside, sort)
        SearchState.LOOKING -> TvAttentionText(Lang.tv_notice_subscribe_stuck_looking, sort)
        SearchState.NOT_SEARCHED -> when {
            stuck.reason == TvSubscribePendingReason.LATE -> TvAttentionText(Lang.tv_notice_subscribe_stuck_found, sort).takeIf { stuck.otherVersion != null }
            stuck.picked -> TvAttentionText(if (waits) Lang.tv_notice_detail_user_picked_waiting else Lang.tv_notice_detail_why_user_picked)
            // 应用挑的下不成都在所有来源里另找 (J6.2), 写的是上面那几种
            else -> null
        }
    }
    val downloading = TvAttentionText(Lang.tv_notice_subscribe_stuck_still_downloading).takeIf { waits && !stuck.picked }
    return listOfNotNull(what, source, after, done, downloading, kept)
}

/** 卡住的一集 [stuck] 是断更, 怎么办照「当前版本断更时」定的 (自动下载的作品要下的集): 应用为它另找了, 或选了「只通知」等这一路 */
internal fun tvSubscribeLateActionApplies(stuck: TvSubscribeStuckEpisode): Boolean =
    stuck.reason == TvSubscribePendingReason.LATE && (stuck.search != SearchState.NOT_SEARCHED || stuck.downloadsAfter)

/**
 * 断更的这一路的来源怎么了的那一句 (接在「更新延迟」后面): 暂时打不开 (J4.2)「暂时无法访问当前版本的数据源。」; 停用了 (J4.4)
 * 「当前版本的数据源已停用，可在「设置」>「数据源管理」中重新启用。」; 删掉了 (J4.4)「当前版本的数据源已删除。」
 */
internal fun tvSubscribeLateSourceLine(source: LateSource): TvAttentionText = TvAttentionText(
    when (source) {
        LateSource.UNREACHABLE -> Lang.tv_notice_subscribe_stuck_unreachable
        LateSource.DISABLED -> Lang.tv_notice_subscribe_stuck_source_disabled
        LateSource.REMOVED -> Lang.tv_notice_subscribe_stuck_source_removed
    },
)

/**
 * 卡住的一集 [stuck] 是照「BT 下载停滞时限」判的下载失败 (带着 [TvSubscribeStuckEpisode.stalledAfterHours]): 通知里接一句时限在设置里能改.
 * 没带时限的 BT 停滞 (升级前的记录、那份不是订阅建的) 不照这项设置, 不接.
 */
internal fun tvSubscribeStuckBtStall(stuck: TvSubscribeStuckEpisode): Boolean =
    stuck.reason == TvSubscribePendingReason.FAILED && stuck.why == FailWhy.STUCK && stuck.stalledAfterHours != null

/**
 * 卡住的几集 [episodes] 里有照「BT 下载停滞时限」判的 ([tvSubscribeStuckBtStall]) 时右栏末尾接的那一句. 判了停滞那一份照样接着下, 设为「不限」
 * 只是不再判: 都是你挑的 (本来就不换) 写「…或设为「不限」不再提醒。」, 有应用挑的写「…设为「不限」时不再提醒，也不自动更换资源。」; 没有照它判的为 null.
 */
internal fun tvSubscribeBtStallSentence(episodes: List<TvSubscribeStuckEpisode>): StringResource? {
    val stalls = episodes.filter(::tvSubscribeStuckBtStall)
    if (stalls.isEmpty()) return null
    return if (stalls.all { it.picked }) Lang.tv_notice_subscribe_stuck_bt_setting_picked else Lang.tv_notice_subscribe_stuck_bt_setting
}

/**
 * 「出了问题」右栏 ([subjectId] 名为 [title], 通知参数里记的卡住的几集 [recorded]): 作品名、正文与操作 (标题是通知那一句). 几集先照领域层此刻的补齐
 * ([tvSubscribeAttentionNow]; 叠上控制台摆的假状态, 同通知的来源), 正文与操作都照补齐的. 操作照最早那一集: 播放从别的版本那一路播这一集
 * ([tvSubscribePlayOtherVersion]); 另两个开订阅详情里的那个弹窗 ([TvSubscribeDialogFromNotice]: 这一集的资源列表、有这一集的版本列表).
 */
internal suspend fun tvSubscribeAttentionDetail(subjectId: Int, title: String, recorded: TvSubscribeAttention): TvNoticeDetail {
    val status = TvSubscribeDebugStage.shown(GlobalKoin.getOrNull<SubscriptionLiveView>()?.status?.value)
    val attention = tvSubscribeAttentionNow(subjectId, recorded, status)
    val episodeId = attention.first.episodeId
    fun dialog(dialog: TvSubscribeHeroDialog) =
        TvNoticeDestination.Dialog { onDismiss -> TvSubscribeDialogFromNotice(subjectId, title, dialog, onDismiss) }
    suspend fun text(label: TvAttentionText) = tvAttentionLineText(label)
    val actions = tvSubscribeAttentionActions(attention).map { action ->
        val destination = when (action) {
            TvSubscribeAttentionAction.PLAY -> TvNoticeDestination.Page { navigator ->
                attention.first.otherVersion?.let { tvSubscribePlayOtherVersion(navigator, subjectId, episodeId, it) }
            }
            TvSubscribeAttentionAction.EPISODE -> dialog(TvSubscribeHeroDialog.EpisodeVersions(episodeId))
            TvSubscribeAttentionAction.VERSIONS -> dialog(TvSubscribeHeroDialog.EpisodeVersionChange(episodeId))
        }
        TvNoticeAction(text(tvSubscribeAttentionActionLabel(action, attention)), destination, text(tvSubscribeAttentionQuickLabel(action, attention)))
    }
    return TvNoticeDetail(body = tvSubscribeAttentionBody(subjectId, attention, status), actions = actions, subject = title)
}

/** 右栏正文里至多按集写几集: 资源名长, 遥控器翻不动右栏, 多的去订阅详情看 */
private const val TV_SUBSCRIBE_NOTICE_EPISODES = 2
