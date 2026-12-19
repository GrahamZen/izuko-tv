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
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.subscription.schedule.VersionPreview
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionItem
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_saved
import org.jetbrains.compose.resources.StringResource

/*
 * 逐部查看弹窗 (「已查到版本」的「逐部查看」, 产品设计「通知」N1) 上要推算的, 都是纯函数: 这一次弹窗里有哪几部、先后与换到哪一部
 * ([tvSubscribeReviewOrder] / [TvSubscribeReviewQueue]), 各部改了没存的与存下的 ([TvSubscribeReviewEdit]) 与「下载」一行此刻的下载
 * ([tvSubscribeReviewDownloadOf]), 「版本」一行选着自动还是指定 ([tvSubscribeReviewVersionChoiceOf]) 与下面那一行写用的那一路
 * ([tvSubscribeReviewRouteOf]), 存的时候交什么 ([tvSubscribeReviewChoiceOf]), 「下载」一行下面那句 ([tvSubscribeReviewDownloadCaption]).
 */

/**
 * 弹窗里有哪几部、照什么先后 (打开时定下, 开着时不变): 「已查到版本」里的各部 ([works], 照它的先后). 给了 [subjectIds] 的照它
 * (不在「已查到版本」里的去掉), 没给的是全部; [startSubjectId] 在「已查到版本」里而不在 [subjectIds] 里时放最前.
 */
internal fun tvSubscribeReviewOrder(works: List<TvSubscribeReviewWork>, subjectIds: List<Int>, startSubjectId: Int?): List<Int> {
    val ids = works.mapTo(HashSet()) { it.subjectId }
    if (subjectIds.isEmpty()) return works.map { it.subjectId }
    val given = subjectIds.filter { it in ids }.distinct()
    return if (startSubjectId != null && startSubjectId in ids && startSubjectId !in given) listOf(startSubjectId) + given else given
}

/**
 * 这一次弹窗里的几部 (先后 [order], 打开时定下)、看着的那一部 [current]、这一次存过的 [saved]、别处已经不在「已查到版本」里的 [gone]
 * (别处确认了、看过去掉了、取消了订阅; 这一次存过的不算)、在弹窗里取消了订阅的 [unsubscribed] (存过的也算不在了). 存过的留在弹窗里:
 * 左右照打开时的先后走, 能回到它 (照存下的样子, 再存就是改它); 不在了的换不过去. 翻页圆点、作品列表列 [present].
 */
@Immutable
internal data class TvSubscribeReviewQueue(
    val order: List<Int>,
    val current: Int,
    val saved: Set<Int> = emptySet(),
    val gone: Set<Int> = emptySet(),
    val unsubscribed: Set<Int> = emptySet(),
) {
    /** [subjectId] 还能换过去 (在这一次里、也还在; 存过的也算) */
    fun isPresent(subjectId: Int): Boolean = subjectId in order && subjectId !in gone && subjectId !in unsubscribed

    /**
     * 在弹窗里取消了 [subjectId] 的订阅: 从这一次里去掉 (存过的不再算存过), 看着的是它时转到它后面最近一部还能换过去的. 一部都不剩了为 null.
     */
    fun unsubscribedOf(subjectId: Int): TvSubscribeReviewQueue? {
        val next = copy(saved = saved - subjectId, unsubscribed = unsubscribed + subjectId)
        if (next.isPresent(next.current)) return next
        return next.around(next.current, next::isPresent)?.let { next.copy(current = it) }
    }

    /** 还能换过去的几部, 照打开时的先后 (翻页圆点、作品列表列它们) */
    val present: List<Int> get() = order.filter(::isPresent)

    /**
     * 往后 ([forward]) 或往前最近的一部还能换过去的 ([present] 里相邻的那一部): 首尾循环, 按住的连发 ([held]) 到头停住 (见 [tvCarouselTarget]);
     * 不用换为 null
     */
    fun neighbor(forward: Boolean, held: Boolean = false): Int? {
        val shown = present
        return tvCarouselTarget(shown.indexOf(current), shown.size, if (forward) 1 else -1, held)?.let(shown::get)
    }

    /** 左右键在一行里到了头再按: 换到那一边最近的一部 (首尾循环, 按住的到头停住) */
    fun stepped(forward: Boolean, held: Boolean = false): TvSubscribeReviewQueue = neighbor(forward, held)?.let { copy(current = it) } ?: this

    /** 作品列表里按了 [subjectId]、触屏点了它那个圆点: 换到它 (已经换不过去的不动) */
    fun jumped(subjectId: Int): TvSubscribeReviewQueue = if (isPresent(subjectId)) copy(current = subjectId) else this

    /**
     * 存好了 [subjectId]: 记下; 它是看着的那一部时转到它后面最近一部还没存过的 (到底从头找). 都存过了为 null (关掉弹窗).
     */
    fun saved(subjectId: Int): TvSubscribeReviewQueue? {
        val next = copy(saved = saved + subjectId)
        val unsaved = next.around(subjectId) { next.isPresent(it) && it !in next.saved } ?: return null
        return if (current == subjectId) next.copy(current = unsaved) else next
    }

    /**
     * 「已查到版本」此刻是 [present] 这几部 ([saving] = 正在存的那一部, 存完之前照样算在): 不在了的记成不在 (又回来了的回来; 这一次存过的
     * 不算不在); 看着的那一部不在了转到它后面最近一部还能换过去的. 一部都不剩了为 null.
     */
    fun withPresent(present: Set<Int>, saving: Int? = null): TvSubscribeReviewQueue? {
        val next = copy(gone = order.filterTo(HashSet()) { it !in present && it != saving && it !in saved })
        if (next.isPresent(next.current)) return next
        return next.around(next.current, next::isPresent)?.let { next.copy(current = it) }
    }

    /** [from] 之后最近一部合 [accept] 的, 到底从头找 ([from] 自己不算); 没有为 null */
    private fun around(from: Int, accept: (Int) -> Boolean): Int? {
        val index = order.indexOf(from)
        return (order.drop(index + 1) + order.take(index.coerceAtLeast(0))).firstOrNull(accept)
    }
}

/**
 * 一部在弹窗里改了的 (存过以后就是存下的样子): 「版本」一行定的 [version] (没动过为 null: 照此刻的版本)、「下载」一行与勾选弹窗定的 [download]
 * (没动过为 null: 照一打开的; 换成不下载时勾的集留着, 换回自动下载照旧). 换到别的作品再换回来还在; 关掉弹窗就没了.
 */
@Immutable
internal data class TvSubscribeReviewEdit(
    val version: VersionChoice? = null,
    val download: TvDownloadPick? = null,
)

/** 「下载」一行此刻的下载: 改过的照改的, 没动过的照 [TvSubscribeReviewDetails.initialDownload] */
internal fun tvSubscribeReviewDownloadOf(edit: TvSubscribeReviewEdit?, details: TvSubscribeReviewDetails): TvDownloadPick =
    edit?.download ?: details.initialDownload

/** 一部此刻的版本 (订阅的版本行) 是哪一种, 写成「版本」一行的选择: 指定的带上指定的那个; 别的 (与指定了却没记着是哪个的) 是自动 */
internal fun TvSubscribeReviewVersions.choice(): VersionChoice =
    pinned?.takeIf { mode == VersionMode.PINNED }?.let { VersionChoice.Pinned(it.lineage, it.label, it.lagMillis) } ?: VersionChoice.Auto

/** 「版本」一行此刻是什么 (产品设计「通知」逐部查看弹窗): 在弹窗里定过的照定的, 没动过的照此刻的版本; 改下载不动版本 */
internal fun tvSubscribeReviewVersionChoiceOf(edit: TvSubscribeReviewEdit?, details: TvSubscribeReviewDetails): VersionChoice =
    edit?.version ?: details.versions.choice()

/** 存这一部时交的版本 (弹窗里定过的; 没动「版本」一行为 null: 版本不动) 与下载 (不下载的不带跳过的集) */
internal fun tvSubscribeReviewChoiceOf(edit: TvSubscribeReviewEdit?, details: TvSubscribeReviewDetails): Pair<VersionChoice?, TvDownloadPick> =
    edit?.version to tvSubscribeReviewDownloadOf(edit, details).stored()

/**
 * 一部在弹窗里存下时的样子 (只在弹窗开着时记, 判「保存」那颗写什么): 版本 [pinnedKey] (指定的那一路的键, 自动为 null; 照弹窗里此刻的,
 * 没动过的照记着的), 下载 [download] (不下载的不带勾的集).
 */
@Immutable
internal data class TvSubscribeReviewSaved(val pinnedKey: String?, val download: TvDownloadPick)

/** 这一部此刻在弹窗里的样子, 照存下时那样记 (同 [TvSubscribeReviewSaved]) */
internal fun tvSubscribeReviewSavedOf(edit: TvSubscribeReviewEdit?, details: TvSubscribeReviewDetails): TvSubscribeReviewSaved {
    val pinned = tvSubscribeReviewVersionChoiceOf(edit, details) as? VersionChoice.Pinned
    return TvSubscribeReviewSaved(pinned?.let { PickedVersion(it.lineage, it.label).key }, tvSubscribeReviewChoiceOf(edit, details).second)
}

/** 「保存」那一颗: 没存过「保存」, 存过、之后没改「已保存」(按了不写, 转到下一部还没存的), 存过又改了版本或下载「保存修改」 */
internal enum class TvSubscribeReviewSaveState { UNSAVED, SAVED, CHANGED }

/**
 * 这一部存下时是 [saved] (没存过为 null)、此刻是 [edit] 时「保存」那一颗写什么; 存过以后又主动选了「自动」还没存 ([repick]) 算改了
 * (存下的样子一样, 但按了要交一次重挑)
 */
internal fun tvSubscribeReviewSaveStateOf(
    saved: TvSubscribeReviewSaved?,
    edit: TvSubscribeReviewEdit?,
    details: TvSubscribeReviewDetails,
    repick: Boolean = false,
): TvSubscribeReviewSaveState = when {
    saved == null -> TvSubscribeReviewSaveState.UNSAVED
    repick -> TvSubscribeReviewSaveState.CHANGED
    saved == tvSubscribeReviewSavedOf(edit, details) -> TvSubscribeReviewSaveState.SAVED
    else -> TvSubscribeReviewSaveState.CHANGED
}

/** 「版本」一行下面那一行写的用的那一路 */
@Immutable
internal sealed interface TvSubscribeReviewRoute {
    /** 用 [version]; [pinned] = 指定的 (否则是自动挑的) */
    data class Using(val version: PickedVersion, val pinned: Boolean) : TvSubscribeReviewRoute

    /** 自动而没有能用的: 定不下 (照版本偏好查完了, [miss] 写找到了几个; 还没查完为 null) */
    data class Missing(val miss: VersionMiss?) : TvSubscribeReviewRoute
}

/** 这一路用的版本; 没有能用的为 null */
internal val TvSubscribeReviewRoute.version: PickedVersion?
    get() = (this as? TvSubscribeReviewRoute.Using)?.version

/** 这一部在弹窗里此刻 (还没存) 选的下载对应的那一套版本偏好 (产品设计 J1.2): 选着自动下载是下载那套, 不下载是播放那套 */
internal fun tvSubscribeReviewDraftKind(edit: TvSubscribeReviewEdit?, details: TvSubscribeReviewDetails): VersionPreferenceKind =
    if (tvSubscribeReviewDownloadOf(edit, details).on) VersionPreferenceKind.DOWNLOAD else VersionPreferenceKind.PLAYBACK

/**
 * 「版本」一行要照哪一套预览 (存了以后自动的那一路照它重挑, 同保存的判断): 选着自动 (此刻自动的, 或此刻指定、弹窗里改回自动的, J1.1 / J1.2) 而
 * 弹窗里选的下载换了一套 ([tvSubscribeReviewDraftKind] 跟它此刻用的不一样) 时是那一套; 在弹窗里主动选了「自动」还没存 ([repick]: 存了照此刻的偏好重挑, R9)
 * 时是弹窗里选的那一套 (同一套也照它重算, 不写记着的); 看没看过、存没存过都一样. 选着指定的、没换一套也没主动重选的、不知道此刻用哪一套的为 null (照记着的写).
 */
internal fun tvSubscribeReviewPreviewKind(edit: TvSubscribeReviewEdit?, details: TvSubscribeReviewDetails, repick: Boolean = false): VersionPreferenceKind? {
    val current = details.kind ?: return null
    if (tvSubscribeReviewVersionChoiceOf(edit, details) is VersionChoice.Pinned) return null
    return tvSubscribeReviewDraftKind(edit, details).takeIf { it != current || repick }
}

/**
 * 弹窗打开、读好这一部时就在后台照它算好的那一套: 它此刻用的以外的那一套 (此刻用的那套挑的就是记着的版本, 不用再算); 不知道此刻用哪一套为 null
 */
internal fun tvSubscribeReviewOtherKind(details: TvSubscribeReviewDetails): VersionPreferenceKind? = when (details.kind) {
    VersionPreferenceKind.PLAYBACK -> VersionPreferenceKind.DOWNLOAD
    VersionPreferenceKind.DOWNLOAD -> VersionPreferenceKind.PLAYBACK
    null -> null
}

/** 一句提示: 文案 [resource] 与它的参数 [args] */
@Immutable
internal data class TvSubscribeReviewToast(val resource: StringResource, val args: List<Int> = emptyList())

/** 关掉逐部查看弹窗时的提示: 这一次存了 [saved] 部写「已保存 N 部作品的设置」; 一部都没存为 null */
internal fun tvSubscribeReviewClosingToast(saved: Int): TvSubscribeReviewToast? =
    if (saved > 0) TvSubscribeReviewToast(Lang.tv_subscribe_review_toast_saved, listOf(saved)) else null

/**
 * 「版本」一行下面那一行: 在照另一套挑 ([Choosing]), 这一集的查询资料一时读不出、过一会儿自己再读或这一轮外站都没答上来 ([Unavailable], 写「暂时无法查找版本」),
 * 或写用的那一路 ([Showing])
 */
@Immutable
internal sealed interface TvSubscribeReviewVersionLine {
    data object Choosing : TvSubscribeReviewVersionLine
    data object Unavailable : TvSubscribeReviewVersionLine
    data class Showing(val route: TvSubscribeReviewRoute) : TvSubscribeReviewVersionLine
}

/**
 * 第 [subjectId] 部「版本」一行下面写什么: 要照哪一套预览 ([tvSubscribeReviewPreviewKind]; [repick] = 主动选了「自动」还没存) 时照 [previews] 里的
 * (作品 → 那一套 → 算到哪了): 算好了照算出的写; 还没有、还在算 ([VersionPreviewState.Pending]) 为 [TvSubscribeReviewVersionLine.Choosing] (不写记着的那一路);
 * 这一集的查询资料一时读不出 ([VersionPreviewState.NotReady]: 预览自己过一会儿再读, 读得出了接着算) 或这一轮外站都没答上来
 * ([VersionPreviewState.Unanswered]: 下次打开再查) 为 [TvSubscribeReviewVersionLine.Unavailable];
 * 这一集没有能挑的 ([VersionPreviewState.NoEpisode]) 与不用预览的照记着的写.
 */
internal fun tvSubscribeReviewVersionLineOf(
    subjectId: Int,
    edit: TvSubscribeReviewEdit?,
    details: TvSubscribeReviewDetails,
    previews: Map<Pair<Int, VersionPreferenceKind>, VersionPreviewState>,
    repick: Boolean = false,
): TvSubscribeReviewVersionLine {
    val kind = tvSubscribeReviewPreviewKind(edit, details, repick)
    if (kind != null) {
        when (val preview = previews[subjectId to kind]) {
            null, VersionPreviewState.Pending -> return TvSubscribeReviewVersionLine.Choosing
            is VersionPreviewState.NotReady -> return TvSubscribeReviewVersionLine.Unavailable
            VersionPreviewState.Unanswered -> return TvSubscribeReviewVersionLine.Unavailable
            is VersionPreviewState.Ready -> return TvSubscribeReviewVersionLine.Showing(tvSubscribeReviewPreviewRoute(preview.preview))
            VersionPreviewState.NoEpisode -> Unit
        }
    }
    return TvSubscribeReviewVersionLine.Showing(tvSubscribeReviewRouteOf(tvSubscribeReviewVersionChoiceOf(edit, details), details.versions))
}

/** 「版本」那一颗点开的版本列表标的当前版本: 那一颗写的那一路 (照另一套预览出的、记着的); 还在算、定不下的为 null */
internal fun tvSubscribeReviewPickRoute(line: TvSubscribeReviewVersionLine): PickedVersion? =
    ((line as? TvSubscribeReviewVersionLine.Showing)?.route as? TvSubscribeReviewRoute.Using)?.version

/** 照另一套预览出的那一路 ([preview]): 挑得出的用它, 挑不出的写差在哪 */
internal fun tvSubscribeReviewPreviewRoute(preview: VersionPreview): TvSubscribeReviewRoute =
    preview.picked?.let { TvSubscribeReviewRoute.Using(it, pinned = false) } ?: TvSubscribeReviewRoute.Missing(preview.miss)

/** 选着 [choice] 时用的那一路 (同订阅的「用的那一路」): 指定的用指定的, 自动用自动挑的 */
internal fun tvSubscribeReviewRouteOf(choice: VersionChoice, versions: TvSubscribeReviewVersions): TvSubscribeReviewRoute =
    if (choice is VersionChoice.Pinned) {
        val pinned = PickedVersion(choice.lineage, choice.label, choice.lagMillis)
        TvSubscribeReviewRoute.Using(pinned, pinned = true)
    } else {
        versions.auto?.let { TvSubscribeReviewRoute.Using(it, pinned = false) } ?: TvSubscribeReviewRoute.Missing(versions.miss)
    }

/**
 * 版本的名字, 同订阅详情的写法: 类别 [kind] · 版本名 (版本名里重复的番名去掉, 见 [tvSubscribeShortVersionLabel]); 不知道类别的只写版本名.
 */
internal fun tvSubscribeReviewVersionName(
    kind: SourceCategory?,
    label: String,
    titles: List<String>,
    kindName: (SourceCategory) -> String,
): String =
    listOfNotNull(
        kind?.let(kindName)?.takeIf { it.isNotEmpty() },
        tvSubscribeShortVersionLabel(label, titles),
    ).joinToString(" · ")

/**
 * 「下载」一行 ([row], 见 [tvSubscribeDownloadRows]) 下面那句: 焦点在这一行的一颗上 ([focusedId]) 时写那一颗的意思, 否则写选着的那一颗;
 * 这一行没有逐档说明的写那一句, 都没有为空.
 */
internal fun tvSubscribeReviewDownloadCaption(row: TvNativeOptionItem.Row, focusedId: String?): String {
    val info = row.info ?: return ""
    val chips = row.controls.filterIsInstance<TvNativeChip>()
    val shown = (chips.firstOrNull { it.id == focusedId } ?: chips.firstOrNull { it.selected })?.label
    return info.options.firstOrNull { it.label == shown }?.description ?: info.text
}
