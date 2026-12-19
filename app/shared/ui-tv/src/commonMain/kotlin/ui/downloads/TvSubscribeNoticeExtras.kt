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
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.todayIn
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.view.PickingView
import me.him188.ani.app.domain.subscription.view.SubjectPicking
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_headline_airing
import me.him188.ani.app.ui.lang.tv_subscribe_headline_airing_open
import me.him188.ani.app.ui.lang.tv_subscribe_headline_airing_plain
import me.him188.ani.app.ui.lang.tv_subscribe_headline_finished
import me.him188.ani.app.ui.lang.tv_subscribe_headline_finished_plain
import me.him188.ani.app.ui.lang.tv_subscribe_headline_not_aired
import me.him188.ani.app.ui.lang.tv_subscribe_headline_not_aired_tbd
import me.him188.ani.app.ui.subject.collection.isHiddenNsfw
import me.him188.ani.datasources.api.PackedDate
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.foundation.getPluralStringOffMain

/*
 * 通知里订阅的另几样跟着状态的来源 (产品设计「通知」, 见 TvSubscribeNoticeSources):
 * - 「暂时没有版本」那一条的各部 ([tvSubscribeMissingItems]): 查完了也没有满足版本偏好的、还没有能查的集的、自动选的版本断更而重挑也没有的,
 *   有了能用的那一路就拿掉;
 * - 「已查到版本」这一批还有没查完的 ([tvSubscribeReviewHeld], 连导入还没出首轮结论的): 还有时那条通知不算新的, 这一批查完再弹一次.
 */

/** 通知要的另几样 (见文件头): 一次订上的这一批还有没查完的 [reviewHeld]、[missing] */
@Immutable
internal data class TvSubscribeNoticeExtras(
    val reviewHeld: Boolean = false,
    val missing: List<TvSubscribeMissingItem> = emptyList(),
)

/**
 * 「暂时没有版本」那一条里的一部: 名字 [title]、数据层记下的没有版本 [miss] (为什么、查到了什么, 一行写的那句照它, 见 [tvSubscribeMissLine];
 * 没记过为 null)、变成这样的时刻 [atMillis];
 * [tracking] = 首播后两天内查过还没有 ([VersionMiss.waiting]), 正在跟踪: 列着、不弹横幅, 满两天还没有改成告诉过的 (弹一次).
 */
@Immutable
internal data class TvSubscribeMissingItem(
    val subjectId: Int,
    val title: String,
    val atMillis: Long,
    val miss: VersionMiss? = null,
    val tracking: Boolean = false,
) {
    /** 为什么没有版本: 查完了没有满足版本偏好的, 或还没有能查的集 */
    val reason: MissReason get() = miss?.reason ?: MissReason.NO_MATCH
}

/**
 * 「暂时没有版本」那一条的各部: 这个档订着、告诉过没有版本的 ([missing]: 作品 → 变成这样的时刻, 见 `Subscriptions.missingFlow`; 查完了没有满足偏好的
 * 与还没有能查的集的都在), 首播后两天内查过还没有、正在跟踪的 ([TvSubscribeMissingItem.tracking]: 时刻照这一回没有版本的起点
 * [VersionMiss.sinceMillis], 补查不改它); 只有还没定下版本的作品 (用着的版本某一集断更了在「出了问题」那一条里, 见 [tvSubscribeAttention]).
 * 告诉过的在前, 各自变成这样晚的在前. 此刻已经有了用的那一路的 (刚指定了一个、后台刚查到, 数据层还没记成告诉过) 当场不列;
 * 不再订阅的、NSFW 设为隐藏的、名字还没读出来的不列.
 */
internal fun tvSubscribeMissingItems(snapshot: TvSubscribeSnapshot, missing: Map<Int, Long>, airedOnly: Boolean = false): List<TvSubscribeMissingItem> {
    // 列得出来的: 订着的、NSFW 没设为隐藏的、名字读出来了的; 「不下载作品的新集通知」选了「播出后」([airedOnly]) 时不下载的作品不列 (不在后台选版本)
    fun shown(subjectId: Int): Pair<TvSubscribed, String>? {
        val subscribed = snapshot.of(subjectId)?.takeIf { it.follow } ?: return null
        if (airedOnly && !subscribed.autoDownload) return null
        if (subscribed.info?.isHiddenNsfw() == true) return null
        return subscribed to (snapshot.titleOf(subjectId) ?: return null)
    }

    fun withoutVersion(subjectId: Int, atMillis: Long, tracking: Boolean): TvSubscribeMissingItem? {
        val (subscribed, title) = shown(subjectId) ?: return null
        val version = subscribed.subscription.version
        if (version.inUse != null) return null
        return TvSubscribeMissingItem(subjectId, title, atMillis, version.miss, tracking = tracking)
    }

    val told = missing.mapNotNull { (subjectId, atMillis) -> withoutVersion(subjectId, atMillis, tracking = false) }
    val tracking = snapshot.subscriptions.mapNotNull { (subjectId, subscribed) ->
        val miss = subscribed.version.miss?.takeIf { it.waiting && it.reason == MissReason.NO_MATCH } ?: return@mapNotNull null
        if (subjectId in missing) return@mapNotNull null
        withoutVersion(subjectId, miss.sinceMillis, tracking = true)
    }
    return (told + tracking).sortedWith(compareBy<TvSubscribeMissingItem> { it.tracking }.thenByDescending { it.atMillis })
}

/** 标题下那一行的字 (同 [tvSubscribeHeadlineText], 通知右栏在主线程外取) */
internal suspend fun tvSubscribeHeadlineTextOffMain(headline: TvSubscribeHeadline): String = when (headline) {
    is TvSubscribeHeadline.Airing -> when {
        headline.aired > 0 && headline.total != null -> getPluralStringOffMain(Res.plurals.tv_subscribe_headline_airing, headline.total, headline.aired, headline.total)
        headline.aired > 0 -> getStringOffMain(Lang.tv_subscribe_headline_airing_open, headline.aired)
        else -> getStringOffMain(Lang.tv_subscribe_headline_airing_plain)
    }

    is TvSubscribeHeadline.NotAired -> headline.date?.let { getStringOffMain(Lang.tv_subscribe_headline_not_aired, it.year, it.month.number, it.day) }
        ?: getStringOffMain(Lang.tv_subscribe_headline_not_aired_tbd)

    is TvSubscribeHeadline.Finished -> headline.total?.let { getStringOffMain(Lang.tv_subscribe_headline_finished, it) }
        ?: getStringOffMain(Lang.tv_subscribe_headline_finished_plain)

    TvSubscribeHeadline.Unknown -> ""
}

/**
 * 这一批算还在查的作品 (作品 → 选版本里的样子; [picking], 读模型的选版本进度): 新订上的正在查或排在队里. 上次列不成、等着再来的不算
 * (源都答不上来时可能一直这样).
 */
private fun tvSubscribeBatchPicking(picking: PickingView): Map<Int, SubjectPicking> =
    picking.subjects.filterValues { subject ->
        subject.kind == SelectionKind.NEW && when (subject) {
            is SubjectPicking.Checking -> true
            is SubjectPicking.Queued -> subject.retryAtMillis == 0L
        }
    }

/**
 * 一次订上的这一批还有在查的 ([tvSubscribeBatchPicking], 不论是用户按的还是后台订上的), 或导入 / 批量订阅的还有没出首轮结论的
 * ([importsUnsettled]: 还在导入队列里取分集的, 写进订阅了而选版本还没给出结论的; 见 `SubscriptionReads.importsUnsettledFlow`):
 * 「已查到版本」等这一批都有了首轮结论 (选好、延后再选或暂时不用查) 再算新的、再弹横幅 ([tvSubscribeReviewNoticeTime]), 一批只弹一次;
 * 都没有时先把已经有版本的告诉用户. 没有版本的作品本来就不在「已查到版本」里, 这一批里在查的就算.
 */
internal fun tvSubscribeReviewHeld(picking: PickingView, importsUnsettled: Set<Int>): Boolean =
    importsUnsettled.isNotEmpty() || tvSubscribeBatchPicking(picking).isNotEmpty()

/**
 * 后台订上 (不是用户按的) 的这一批还没查完的作品有几部: 选版本里在查的 ([tvSubscribeBatchPicking]) 并上导入还没出首轮结论的 ([importsUnsettled]),
 * 不算 [except] (刚订上的那几部). 它们查完之前「已查到版本」先不弹横幅 ([tvSubscribeReviewHeld]), 刚订上的也一样: 订阅时的提示照它写一句.
 */
internal fun tvSubscribeBackgroundBatch(picking: PickingView, importsUnsettled: Set<Int>, except: Set<Int>): Int {
    val picked = tvSubscribeBatchPicking(picking).filterValues { !it.userAsked }.keys
    return (picked + importsUnsettled - except).size
}

/**
 * 「已查到版本」那条通知的时间: 这一批查完了 ([held] 为 false) 时是最晚有了版本的那一部的时刻 (又有一部算新的);
 * 还在查时停在上次列出来的时刻 ([previous]), 内容照常更新, 不算新的、不弹横幅; 这一批第一部定下时还没列过的先不列 (null), 查完再列.
 * [items] 是此刻的各部; 一部都没有为 null.
 */
internal fun tvSubscribeReviewNoticeTime(items: List<TvSubscribeReviewItem>, held: Boolean, previous: Long?): Long? = when {
    items.isEmpty() -> null
    held -> previous
    else -> items.maxOf { it.foundAtMillis }
}
