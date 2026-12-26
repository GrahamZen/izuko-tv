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
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.SearchState
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_subscribe_label_update
import me.him188.ani.app.ui.lang.tv_subscribe_update_downloads_after
import me.him188.ani.app.ui.lang.tv_subscribe_update_episode
import me.him188.ani.app.ui.lang.tv_subscribe_update_looking
import me.him188.ani.app.ui.lang.tv_subscribe_update_none
import me.him188.ani.app.ui.lang.tv_subscribe_update_outside
import me.him188.ani.app.ui.lang.tv_subscribe_update_switched
import me.him188.ani.app.ui.lang.tv_subscribe_update_usual_days
import me.him188.ani.app.ui.lang.tv_subscribe_update_usual_hours
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.hours

/*
 * 订阅详情卡右边最后一行「更新状态」(产品设计「订阅详情」): 用的那一路上还没有的那一集播出多久了、这一路通常晚多久、再过多久会怎样;
 * 断更了的写晚了多久、另找得怎样. 没有这样的集时这一行让给版本偏好 (见 TvSubscribeHeroPanel).
 */

/** 「更新状态」那一行自己的字; 播出多久、延迟多久、还有多久用 [TvSubscribeHeroTexts] 里同列表、详情共用的 */
@Immutable
internal class TvSubscribeUpdateTexts(
    val label: String = "",
    /** 第几集接它怎样了: 「第 11 集已播出 2 天」 */
    val episode: String = "%1\$s %2\$s",
    /** 用的那一路通常在播出多久以后更新 */
    val usualDays: TvCountText = TvCountText(""),
    val usualHours: TvCountText = TvCountText(""),
    /** 断更以后另找得怎样; 不另找的 ([SearchState.NOT_SEARCHED]) 没有 */
    val searches: Map<SearchState, String> = emptyMap(),
    /** 断更而不另找、出了会照常下的 */
    val downloadsAfter: String = "",
)

@Composable
internal fun rememberTvSubscribeUpdateTexts(): TvSubscribeUpdateTexts = TvSubscribeUpdateTexts(
    label = stringResource(Lang.tv_subscribe_label_update),
    episode = stringResource(Lang.tv_subscribe_update_episode, "%1\$s", "%2\$s"),
    usualDays = tvCountText(Res.plurals.tv_subscribe_update_usual_days, "%1\$d"),
    usualHours = tvCountText(Res.plurals.tv_subscribe_update_usual_hours, "%1\$d"),
    searches = mapOf(
        SearchState.LOOKING to stringResource(Lang.tv_subscribe_update_looking),
        SearchState.FOUND to stringResource(Lang.tv_subscribe_update_switched),
        SearchState.NONE to stringResource(Lang.tv_subscribe_update_none),
        SearchState.OUTSIDE_PREFERENCE to stringResource(Lang.tv_subscribe_update_outside),
    ),
    downloadsAfter = stringResource(Lang.tv_subscribe_update_downloads_after),
)

/**
 * 「更新状态」那一行: 有断更的集写最早那一集 ([tvSubscribeLateLine]), 没有就写在等更新的那一集 ([tvSubscribeWaitingLine]).
 * 还没有用的那一路 (版本那一行写着在查、没找到)、没有在等的集时为空.
 */
internal fun tvSubscribeUpdateLine(input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): TvSubscribeLine {
    if (input.subscription.version.inUse == null) return TvSubscribeLine("")
    return tvSubscribeLateLine(input, texts) ?: tvSubscribeWaitingLine(input, texts) ?: TvSubscribeLine("")
}

/**
 * 断更的集里最早的那一集: 提醒色写比预计更新的时刻晚了多久, 接另找得怎样 (不另找而要下的写更新后自动下载; 不下载的不接).
 * 断更的集同卡上那一行一个判法 ([tvSubscribeAttention]): 订着这一部的都提醒, 不下载的也是. 没有为 null.
 *
 * 晚了多久从这一集在用的那一路上预计更新的时刻算 ([EpisodeStatus.expectedAtMillis]: 已带上这一路通常晚多久, 先行配信的早一周就该有了);
 * 不到 24 小时写小时, 满 24 小时写天 ([tvSubscribeSpanOf]); 不知道预计时刻的只写哪一集.
 */
private fun tvSubscribeLateLine(input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): TvSubscribeLine? {
    val stuck = tvSubscribeAttention(input.subscribed)?.episodes?.firstOrNull { it.reason == TvSubscribePendingReason.LATE } ?: return null
    val late = input.stateOf(stuck.episodeId) ?: return null
    val fact = late.expectedAtMillis?.let { expected ->
        val span = tvSubscribeSpanOf(input.nowMillis - expected)
        tvFill((if (span.days) texts.lateEpisode else texts.lateEpisodeHours).of(span.amount), late.sort, span.amount)
    } ?: tvFill(texts.lateEpisodePlain, late.sort)
    val then = if (stuck.downloadsAfter) texts.update.downloadsAfter else texts.update.searches[stuck.search].orEmpty()
    return TvSubscribeLine(normal = then, warn = fact, label = texts.update.label)
}

/**
 * 播出了、没看、用的那一路上还没有的集里写一集 (这一路已经出到后面的不算, [EpisodeStatus.missingOnRoute]): 到时会判断更的里最早的, 都不会判的写最新的. 写播出多久了、这一路通常播出多久后更新
 * (知道、满一小时的才写)、再过多久会怎样 ([tvSubscribeLateIn]). 没有为 null.
 */
private fun tvSubscribeWaitingLine(input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): TvSubscribeLine? {
    // 最新的在前
    val waiting = tvSubscribeEpisodes(input).filter {
        it.aired && !it.watched && tvSubscribeEpisodeKind(it) == TvEpisodeRowKind.WAITING && it.state?.missingOnRoute != true
    }
    val episode = waiting.lastOrNull { (it.state?.lateAtMillis ?: 0) > input.nowMillis } ?: waiting.firstOrNull() ?: return null
    val aired = tvSubscribeAirFact(episode.air, input, texts).ifEmpty { texts.stages[EpisodeStage.WAITING].orEmpty() }
    val usual = input.subscription.version.inUse?.lagMillis?.takeIf { it >= 1.hours.inWholeMilliseconds }?.let(::tvSubscribeSpanAround)
    return TvSubscribeLine(
        listOfNotNull(
            tvFill(texts.update.episode, episode.sort, aired),
            usual?.let { tvFill((if (it.days) texts.update.usualDays else texts.update.usualHours).of(it.amount), it.amount) },
            tvSubscribeLateIn(episode.state, input, texts).ifEmpty { null },
        ).joinToString(" · "),
        label = texts.update.label,
    )
}

/** 在等更新的那一集还有多久算断更: 「1 天后查找其他版本」, 不会为它找的写「1 天后提醒」; 到时不判的 ([EpisodeStatus.lateAtMillis] 没有的) 为空 */
internal fun tvSubscribeLateIn(state: EpisodeStatus?, input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): String {
    val at = state?.lateAtMillis?.takeIf { it > input.nowMillis } ?: return ""
    val span = tvSubscribeSpanAround(at - input.nowMillis)
    val text = if (state.searchedWhenLate) {
        if (span.days) texts.searchInDays else texts.searchInHours
    } else {
        if (span.days) texts.alertInDays else texts.alertInHours
    }
    return tvFill(text.of(span.amount), span.amount)
}
