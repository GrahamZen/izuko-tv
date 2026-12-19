/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.app.domain.subscription.schedule.EpisodeDownload
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonSpec
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheck
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheckItemLook
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipRole
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGap
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListNav
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListRow
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_action_delete
import me.him188.ani.app.ui.lang.tv_subscribe_dl_auto
import me.him188.ani.app.ui.lang.tv_subscribe_dl_button_cancel
import me.him188.ani.app.ui.lang.tv_subscribe_dl_button_delete
import me.him188.ani.app.ui.lang.tv_subscribe_dl_button_delete_none
import me.him188.ani.app.ui.lang.tv_subscribe_dl_button_download_none
import me.him188.ani.app.ui.lang.tv_subscribe_dl_button_download
import me.him188.ani.app.ui.lang.tv_subscribe_dl_cancel
import me.him188.ani.app.ui.lang.tv_subscribe_dl_cancel_delete
import me.him188.ani.app.ui.lang.tv_subscribe_dl_cancel_delete_body_unsized
import me.him188.ani.app.ui.lang.tv_subscribe_dl_cancel_delete_unsized
import me.him188.ani.app.ui.lang.tv_subscribe_dl_delete_body_unsized
import me.him188.ani.app.ui.lang.tv_subscribe_dl_cancel_delete_body
import me.him188.ani.app.ui.lang.tv_subscribe_dl_cancel_delete_confirm
import me.him188.ani.app.ui.lang.tv_subscribe_dl_cancel_delete_title
import me.him188.ani.app.ui.lang.tv_subscribe_dl_delete
import me.him188.ani.app.ui.lang.tv_subscribe_dl_delete_body
import me.him188.ani.app.ui.lang.tv_subscribe_dl_delete_size
import me.him188.ani.app.ui.lang.tv_subscribe_dl_delete_title
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download_from
import me.him188.ani.app.ui.lang.tv_subscribe_dl_empty
import me.him188.ani.app.ui.lang.tv_subscribe_dl_empty_filter
import me.him188.ani.app.ui.lang.tv_subscribe_dl_filter_active
import me.him188.ani.app.ui.lang.tv_subscribe_dl_filter_done
import me.him188.ani.app.ui.lang.tv_subscribe_dl_filter_label
import me.him188.ani.app.ui.lang.tv_subscribe_dl_filter_none
import me.him188.ani.app.ui.lang.tv_subscribe_dl_hint_none
import me.him188.ani.app.ui.lang.tv_subscribe_dl_keep
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download_all_new_copy
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download_from_all_new_copy
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download_from_new_copy
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download_new_copy
import me.him188.ani.app.ui.lang.tv_subscribe_dl_other_version
import me.him188.ani.app.ui.lang.tv_subscribe_dl_other_version_only
import me.him188.ani.app.ui.lang.tv_subscribe_dl_pick_watched
import me.him188.ani.app.ui.lang.tv_subscribe_dl_speed
import me.him188.ani.app.ui.lang.tv_subscribe_dl_title
import me.him188.ani.app.ui.lang.tv_subscribe_dl_toast_auto_off
import me.him188.ani.app.ui.lang.tv_subscribe_dl_toast_auto_off_stopped
import me.him188.ani.app.ui.lang.tv_subscribe_dl_toast_auto_on
import me.him188.ani.app.ui.lang.tv_subscribe_dl_toast_deleted
import me.him188.ani.app.ui.lang.tv_subscribe_dl_toast_requested
import me.him188.ani.app.ui.lang.tv_subscribe_downloads_select_all
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_tab_all
import me.him188.ani.app.ui.lang.tv_subscribe_toast_download_cancelled
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 订阅详情的「下载管理」弹窗 (产品设计 §12): 上面一行是下载开关 (「自动下载」勾着是自动下载, 不勾是不下载; 版本在订阅详情的「订阅版本」里改),
 * 下面列全部已播出的剧集, 筛选、勾选, 右下「删除」「下载」当场办、弹窗不关. 本机已有此刻那一路下好的一份的集不再下载 (要换用那一集的「更换资源…」);
 * 本机下好的都是别的版本的集 ([EpisodeStatus.otherVersionOnly]) 照当前版本另下一份, 原来那份留着.
 * 一集归哪一类、勾着的按两颗各办哪几集、底下那一句, 都是纯函数 ([tvDownloadItems]、[tvDownloadActionsOf]).
 */

/** 下载弹窗里一集归哪一类 (筛选胶囊) */
internal enum class TvDownloadGroup {
    /** 未下载: 不下的、跳过的、删掉的 (本机没有下好的一份, 也不在要下的里) */
    NONE,

    /** 下载中: 要下而还没下好的 (在下、被挡着、等更新、等版本、出了问题) */
    ACTIVE,

    /** 已下载: 本机有下好的 */
    DONE,
}

/** [kind] (同订阅详情列表里那一行, 见 [tvSubscribeEpisodeKind]) 在下载弹窗里归哪一类; [wanted] = 要下 (J2, [EpisodeStatus.wanted]) */
internal fun tvDownloadGroupOf(kind: TvEpisodeRowKind, wanted: Boolean): TvDownloadGroup = when {
    kind == TvEpisodeRowKind.DONE -> TvDownloadGroup.DONE
    wanted && kind != TvEpisodeRowKind.DELETED && kind != TvEpisodeRowKind.SKIPPED -> TvDownloadGroup.ACTIVE
    else -> TvDownloadGroup.NONE
}

/**
 * 下载弹窗里的一集: 第几集 [sort]、集标题 [name]、看过没有 [watched]、归哪一类 [group].
 * 第二行: 到了哪一步 [status] (同订阅详情列表那一格, [warn] = 要处理的, 提醒色)、在下的速度 [speedBytes] (本机那份在下、没暂停时)、
 * 靠右那句 [fact] (大小 · 已看、还要多久、下次查找…)、用的哪条资源 [resource] (字幕组 分辨率)、那份不是现在订的版本 [otherVersion].
 * 删除删的是本机这一集的各份, 谁下的都算 ([deletable]: 有能删的, 见 [tvSubscribeDeletable]; 一共多大 [deleteBytes], 有不知道多大的为 null: 写大小的那几句不写大小).
 * [otherVersionOnly]: 下好了, 而本机下好的各份都不是此刻用的那一路的 ([EpisodeStatus.otherVersionOnly]): 行上写「已下载其他版本」, 「下载」照当前版本另下一份.
 */
@Immutable
internal data class TvDownloadItem(
    val episodeId: Int,
    val sort: String,
    val name: String,
    val watched: Boolean,
    val group: TvDownloadGroup,
    val status: String = "",
    val warn: Boolean = false,
    val fact: String = "",
    val speedBytes: Long? = null,
    val resource: String = "",
    val otherVersion: Boolean = false,
    val deletable: Boolean = false,
    val deleteBytes: Long? = 0,
    val otherVersionOnly: Boolean = false,
    /** J7.5 保留已下载分组，另有一份待查的新请求可取消。 */
    val pendingReplacement: Boolean = false,
)

/**
 * 下载弹窗列的集: 这部作品已播出的剧集, 按集号先后 (订阅详情列表最新的在前, 这里反过来). 到了哪一步、靠右那句同列表里那一行
 * ([tvSubscribeEpisodeStatus]); 用的哪条资源与速度照本机那一份, 出了问题的行 ([TvEpisodeRowKind.FAILED]) 说的是订阅那一份: 资源名写订阅请下载那边下的那条
 * ([requested]: 集 → 资源, 见 [TvSubscribeModel.requestedMediaOf]; 没有不写), 不写速度, 本机另一份 (别处缓存的) 的名字与速度不混进这一行;
 * 订阅下的那份实际是哪一路下的 ([EpisodeDownload.lineageKey]) 跟订的版本此刻用的不一样时标出来.
 */
internal fun tvDownloadItems(input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts, requested: Map<Int, Media> = emptyMap()): List<TvDownloadItem> =
    tvSubscribeEpisodes(input).filter { it.aired }.asReversed().map { episode ->
        val status = tvSubscribeEpisodeStatus(input, episode, texts)
        val state = episode.state
        val group = tvDownloadGroupOf(status.kind, state?.wanted == true)
        val copy = episode.copy?.takeIf { group != TvDownloadGroup.NONE }
        val media = copy?.media
        val troubled = status.kind == TvEpisodeRowKind.FAILED
        // 这一集订阅下的那份实际是哪一路下的 (整部换了版本以后接着下完、留着的那份还是原来那一路); 本机那份就是订阅下的那份时才算
        // (别处缓存的那份不知道是哪个版本), 说不准归属的 (另找来的、亲手挑的) 不标
        val download = state?.download
        val lineage = download?.lineageKey?.takeIf { copy == null || copy.mediaId == download.mediaId }
        val using = input.subscription.version.inUse?.key
        // 删除删本机这一集的各份 (谁下的都算)
        val deletable = tvSubscribeDeletable(state)
        val here = state?.copies.orEmpty()
        TvDownloadItem(
            episodeId = episode.id,
            sort = episode.sort,
            name = episode.name,
            watched = episode.watched,
            group = group,
            status = status.text,
            warn = status.kind.tone == TvPanelTone.Warn,
            fact = status.fact,
            // 暂停着的、BT 还在获取种子信息的不写速度 (本来就没在下, 0 B/s 会被当成没速度、标提醒色): 照行上写的那一份 (见 tvSubscribeShownProgressOf),
            // 与本机那份停着
            speedBytes = copy?.takeIf { !troubled && !it.completed && !it.paused && tvSubscribeShownProgressOf(episode.copies, state).let { shown -> shown?.paused != true && shown?.awaitingInfo != true } }?.speedBytes,
            // 在下的新的那份还没建起来、手上只有下好的旧份时同样写订阅请的那条
            resource = (if (troubled || status.kind == TvEpisodeRowKind.DOWNLOADING && copy?.completed == true) requested[episode.id] else media)
                ?.let(::tvDownloadResourceLabel).orEmpty(),
            // 在等另下的那一份时行上已经写明是其他版本
            otherVersion = group != TvDownloadGroup.NONE && using != null && lineage != null && lineage != using && !tvSubscribeAwaitsNewCopy(status.kind, state),
            deletable = deletable,
            // 没下完的照已经下到的算; 下好的有一份不知道多大时不写大小
            deleteBytes = when {
                !deletable -> 0
                here.any { it.finished && it.totalBytes <= 0 } -> null
                else -> here.sumOf { if (it.finished) it.totalBytes else (it.totalBytes * it.progress).toLong() }
            },
            otherVersionOnly = group == TvDownloadGroup.DONE && state?.otherVersionOnly == true,
            pendingReplacement = group == TvDownloadGroup.DONE && tvSubscribeCanCancel(status.kind, state),
        )
    }

/** 下载弹窗此刻列的各集的先后 (按集号、照 [state] 的筛选): 从它长按进去的一集的详情里上下键照这个换 */
@Composable
internal fun tvDownloadsOrder(input: TvSubscribeHeroInput, state: TvDownloadsState): List<Int> {
    val texts = rememberTvSubscribeHeroTexts()
    return remember(input, texts, state.filters) { tvDownloadShown(tvDownloadItems(input, texts), state.filters).map { it.episodeId } }
}

/** 一条资源在行上写的: 字幕组 (在线源是站点的线路) 与分辨率 */
internal fun tvDownloadResourceLabel(media: Media): String =
    listOf(media.properties.alliance, media.properties.resolution).filter { it.isNotBlank() }.joinToString(" ")

/** 筛选胶囊选着 [filters] 时列哪几集; 一颗都没选 = 全部 */
internal fun tvDownloadShown(items: List<TvDownloadItem>, filters: Set<TvDownloadGroup>): List<TvDownloadItem> =
    if (filters.isEmpty()) items else items.filter { it.group in filters }

/** 按了一颗筛选胶囊 [group] (null = 「全部」): 多选, 三类都选上等于「全部」 */
internal fun tvDownloadToggleFilter(filters: Set<TvDownloadGroup>, group: TvDownloadGroup?): Set<TvDownloadGroup> {
    if (group == null) return emptySet()
    val next = if (group in filters) filters - group else filters + group
    return if (next.size == TvDownloadGroup.entries.size) emptySet() else next
}

/**
 * 勾着的集按两颗按钮各办什么 (产品设计 §7.3 操作表):
 * @property download 「下载」办的 (O5): 勾着的里没下好、也不在要下的里的 (未下载那一类), 与下好的只是别的版本的 ([newCopies]);
 *   本机有此刻那一路下好的一份的不再下, 在下的不用再交
 * @property newCopies [download] 里本机下好的都是别的版本的 (O5a: 照当前版本另下一份, 原来那份留着)
 * @property cancel 「删除」那一颗里要下而本机还没有能删的 (O6: 记跳过, 没下完的停下删掉)
 * @property delete 「删除」那一颗里本机有能删的 (O12: 本机这一集的各份都删掉, 在等的新请求也撤掉, 这一集不再自动下)
 * @property deleteBytes [delete] 里下好的各份一共多大 (有一份不知道多大为 null: 不写大小)
 */
@Immutable
internal data class TvDownloadActions(
    val download: Set<Int> = emptySet(),
    val newCopies: Set<Int> = emptySet(),
    val cancel: Set<Int> = emptySet(),
    val delete: Set<Int> = emptySet(),
    val deleteBytes: Long? = 0,
) {
    /** 「删除」那一颗办的几集 (取消的与删的) */
    val removing: Set<Int> get() = cancel + delete

    /** 要删掉本机已有的几集 (照设置先确认) */
    val finished: Int get() = delete.size
}

/** [items] 里勾着 [selected] 的按两颗按钮各办什么 ([TvDownloadActions]); 不在 [items] 里的不算 (筛掉的、已经没有的) */
internal fun tvDownloadActionsOf(items: List<TvDownloadItem>, selected: Set<Int>): TvDownloadActions {
    val picked = items.filter { it.episodeId in selected }
    val deleting = picked.filter { it.deletable }
    return TvDownloadActions(
        download = picked.filter { it.group == TvDownloadGroup.NONE || it.otherVersionOnly }.mapTo(LinkedHashSet()) { it.episodeId },
        newCopies = picked.filter { it.otherVersionOnly }.mapTo(LinkedHashSet()) { it.episodeId },
        cancel = picked.filter { (it.group == TvDownloadGroup.ACTIVE || it.pendingReplacement) && !it.deletable }.mapTo(LinkedHashSet()) { it.episodeId },
        delete = deleting.mapTo(LinkedHashSet()) { it.episodeId },
        deleteBytes = if (deleting.any { it.deleteBytes == null }) null else deleting.sumOf { it.deleteBytes ?: 0L },
    )
}

/** 「删除」那一颗办完以后说什么 (见 [tvDownloadsRemovedOf]) */
internal sealed interface TvDownloadsRemoved {
    /** 只有要取消的, 一集都没记下: 暂时无法保存 */
    data object NotSaved : TvDownloadsRemoved

    /** 只有要取消的 (没有下好的要删): 已取消下载 */
    data object Cancelled : TvDownloadsRemoved

    /** 有下好的要删: 当场删成了 [deleted] 集、没删成 [notDeleted] 集 (同缓存页当场说) */
    data class Deleted(val deleted: Int, val notDeleted: Int) : TvDownloadsRemoved
}

/** 取消记下了 [cancelled] 那几集、当场删成了 [deleted] 那几集以后说什么 */
internal fun tvDownloadsRemovedOf(actions: TvDownloadActions, cancelled: Set<Int>, deleted: Set<Int>): TvDownloadsRemoved = when {
    actions.delete.isNotEmpty() -> TvDownloadsRemoved.Deleted(actions.delete.count { it in deleted }, actions.delete.count { it !in deleted })
    cancelled.isEmpty() -> TvDownloadsRemoved.NotSaved
    else -> TvDownloadsRemoved.Cancelled
}

/** 关掉下载时会停下的集 (提示「已停止 N 项自动下载」数它): 订阅下的、没下完的 ([state] 里订阅那一份没下完的集; O4 还没交付的「要」一起清掉) */
internal fun tvAutoDownloadStoppingOf(state: SubjectStatus?): Int = state?.episodes.orEmpty().count { it.download?.finished == false }

/**
 * 开或关下载 ([on]) 以后弹的那一句与它的参数: 没存上 ([saved] 为 false: 写不进、这一部已经不订了) 照实说没存上; 打开的「已开启」,
 * 关掉的照停下了几集 ([stopping], 见 [tvAutoDownloadStoppingOf]) 写.
 */
internal fun tvAutoDownloadToast(on: Boolean, stopping: Int, saved: Boolean): Pair<StringResource, List<Any>> = when {
    !saved -> Lang.tv_subscribe_review_toast_failed to emptyList()
    on -> Lang.tv_subscribe_dl_toast_auto_on to emptyList()
    stopping > 0 -> Lang.tv_subscribe_dl_toast_auto_off_stopped to listOf(stopping)
    else -> Lang.tv_subscribe_dl_toast_auto_off to emptyList()
}

/** 下载弹窗上的一颗按钮 */
internal enum class TvDownloadAction { DOWNLOAD, DELETE }

/**
 * 下载弹窗自己的状态: 选着的筛选 [filters]、勾着的集 [selected]、焦点在不在「删除」上 [deleteFocused] (底下那一句写哪一颗)、
 * 叠在上面的那一层 [layer]、弹窗再画出来时焦点落哪 [landing] (按了要确认的那一颗、长按的那一集的 id; null = 第一集).
 * 放在 [TvSubscribeHeroDialog.Downloads] 里: 长按一集看详情再回来, 选着的都还在.
 */
@Stable
internal class TvDownloadsState {
    var filters: Set<TvDownloadGroup> by mutableStateOf(emptySet())
    var selected: Set<Int> by mutableStateOf(emptySet())
    var deleteFocused: Boolean by mutableStateOf(false)
    var layer: TvDownloadsLayer? by mutableStateOf(null)
    var landing: Any? by mutableStateOf(null)
}

/** 盖上来的那一层关掉、回到下载弹窗时焦点落回的那一颗 ([TvDownloadsState.landing]; 一集用它的 id): 「删除」「下载」、标题行右边的版本 */
internal enum class TvDownloadsLanding { DELETE, DOWNLOAD, VERSION }

/** 下载弹窗上叠着的一层 */
internal sealed interface TvDownloadsLayer {
    /** 要删掉下好的集之前的确认: 按的是哪一颗 [action] (删除), 照勾着的 [actions] 办 */
    data class Confirm(val action: TvDownloadAction, val actions: TvDownloadActions) : TvDownloadsLayer
}

/**
 * 订阅详情的「下载管理」弹窗 ([TvSubscribeHeroDialog.Downloads]; 产品设计「下载弹窗」), 内容是原生的勾选网格列表框 ([TvNativeListPanel], 两列):
 * - 标题「「名字」的下载」, 下面一行播到哪; 右边一颗写此刻用的版本 ([tvDownloadsVersionChip]), 按下开版本列表 (另一个窗口, 同订阅详情的「订阅版本」),
 *   关掉回来焦点落回它.
 * - 网格上方: 「自动下载」(勾选, 同逐部查看的「下载」; 当场生效: 打开时照一打开勾的已播出集与之后播出的都下, 关了没下完的停下). 照订阅的版本下.
 *   一排筛选胶囊 全部 / 未下载 / 下载中 / 已下载 (多选), 右边「选已看过的」「全选」(只管筛出来的).
 * - 网格: 全部已播出的剧集 ([tvDownloadItems]), 一集两行; 按确定勾或去掉, 长按开这一集的详情 (看资源全名、挑一条资源).
 * - 底部: 左边一句写焦点所在那一颗按下去会怎样, 右边「删除 N 集」「下载 N 集」([tvDownloadActionsOf]; 下好的不算进「下载」). 按了当场生效、弹窗不关,
 *   勾去掉; 要删掉本机已有的集时照设置「操作前确认 · 删除下载」先确认, 落在「取消」.
 * - 按键见 tvNativePickMove: 网格左边、上边出去到「全选」, 右边与最后一行靠右的按下到「下载」, 最后一行靠左的按下到「删除」; 回来落刚才那一集.
 * - 落点: 一打开落第一集; 盖上来的那一层关掉回来落 [TvDownloadsState.landing] (一集、「删除」「下载」或版本那一颗; 那一集筛掉了落第一集), 落完清掉.
 * [input] 是订阅详情那一页的数据 (跟着变), 弹窗里各集的状态当场跟着变.
 */
@Composable
internal fun TvSubscribeDownloadsDialog(
    dialog: TvSubscribeHeroDialog.Downloads,
    input: TvSubscribeHeroInput,
    subjectId: Int,
    title: String,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onDialogChange: (TvSubscribeHeroDialog?) -> Unit,
) {
    val state = dialog.state
    val texts = rememberTvSubscribeHeroTexts()
    val toaster = LocalToaster.current
    val confirms by model.confirms.collectAsState()
    val requested by remember(subjectId) { model.requestedMediaOf(subjectId) }.collectAsState(remember(subjectId) { model.requestedMediaNow(subjectId) })
    val items = remember(input, texts, requested) { tvDownloadItems(input, texts, requested) }
    val shown = tvDownloadShown(items, state.filters)
    val actions = tvDownloadActionsOf(shown, state.selected)
    // 照订阅的版本下; 底下那句写从哪一路下 (指定的写指定的, 别的写此刻用的那一路)
    val subscription = input.subscription
    val routeLabel = subscription.version.inUse?.label?.let { tvSubscribeShortVersionLabel(it, listOf(title)) }

    // 「下载」照作品的版本办
    val runAction = { action: TvDownloadAction, chosen: TvDownloadActions ->
        tvDownloadsRun(action, chosen, state, subjectId, model, scope, toaster)
    }

    // 删除前的确认: 盖在下载管理上面 (确认框照自己的大小, 下载管理照画、被压暗, 看得见勾的是哪几集), 关掉焦点回到那一颗
    val confirmLayer = @Composable {
        val layer = state.layer
        if (layer is TvDownloadsLayer.Confirm) {
            val texts = tvDownloadsDeleteConfirm(layer.actions)
            TvSubscribeSummaryConfirmDialog(
                title = texts.title,
                body = texts.body,
                confirmLabel = texts.confirm,
                onConfirm = {
                    state.layer = null
                    runAction(layer.action, layer.actions)
                },
                onCancel = { state.layer = null },
                danger = true,
                cancelLabel = texts.cancel,
            )
        }
    }

    // 一打开落第一集; 从盖上来的那一层回来落回 [TvDownloadsState.landing] (那一集筛掉了落第一集); 记下这一次的就清掉
    val landing = remember { state.landing }
    LaunchedEffect(Unit) { state.landing = null }
    val subtitle = tvSubscribeHeadlineText(tvSubscribeHeadlineOf(input.info?.airing(Instant.fromEpochMilliseconds(input.nowMillis), Clock.System.todayIn(TimeZone.currentSystemDefault())), input.info?.subjectInfo?.airDate ?: PackedDate.Invalid))
    val filterLabels = mapOf(
        TvDownloadGroup.NONE to stringResource(Lang.tv_subscribe_dl_filter_none),
        TvDownloadGroup.ACTIVE to stringResource(Lang.tv_subscribe_dl_filter_active),
        TvDownloadGroup.DONE to stringResource(Lang.tv_subscribe_dl_filter_done),
    )
    val allLabel = stringResource(Lang.tv_subscribe_tab_all)
    val otherVersion = stringResource(Lang.tv_subscribe_dl_other_version)
    val otherVersionOnly = stringResource(Lang.tv_subscribe_dl_other_version_only)
    val speedTemplate = stringResource(Lang.tv_subscribe_dl_speed, "%1\$s")
    // 这里在面板外面, 读不到面板给的内容色 (tvSubscribeMutedColor 会拿到默认的黑色): 照面板的内容色 (onSurface) 压淡
    val muted = MaterialTheme.colorScheme.onSurface.copy(alpha = TV_SUBSCRIBE_MUTED_ALPHA)
    val warnColor = MaterialTheme.colorScheme.error
    val emptyNote = stringResource(if (items.isEmpty()) Lang.tv_subscribe_dl_empty else Lang.tv_subscribe_dl_empty_filter)
    val shownIds = shown.map { it.episodeId }
    val allShown = shown.isNotEmpty() && shown.all { it.episodeId in state.selected }
    val watched = shown.filter { it.watched }.map { it.episodeId }

    val run = { action: TvDownloadAction ->
        val needsConfirm = action == TvDownloadAction.DELETE && actions.finished > 0 && confirms?.delete != false
        if (needsConfirm) {
            state.landing = if (action == TvDownloadAction.DELETE) TvDownloadsLanding.DELETE else TvDownloadsLanding.DOWNLOAD
            state.layer = TvDownloadsLayer.Confirm(action, actions)
        } else {
            runAction(action, actions)
        }
    }

    val filters = TvNativeListRow(
        TV_DOWNLOADS_FILTER_ROW,
        buildList {
            add(TvNativeChip(TV_DOWNLOADS_FILTER_ALL, stringResource(Lang.tv_subscribe_dl_filter_label, allLabel, items.size), selected = state.filters.isEmpty()))
            for (group in TvDownloadGroup.entries) {
                add(
                    TvNativeChip(
                        tvDownloadFilterId(group),
                        stringResource(Lang.tv_subscribe_dl_filter_label, filterLabels.getValue(group), items.count { it.group == group }),
                        selected = group in state.filters,
                    ),
                )
            }
            // 右边「选择已看过的」与「全选」(只管筛出来的)
            add(TvNativeGap(TV_DOWNLOADS_FILTER_GAP))
            add(TvNativeChip(TV_DOWNLOADS_PICK_WATCHED, stringResource(Lang.tv_subscribe_dl_pick_watched), role = TvNativeChipRole.ACTION))
            add(TvNativeCheck(TV_DOWNLOADS_SELECT_ALL, stringResource(Lang.tv_subscribe_downloads_select_all), allShown))
        },
    )
    val content = TvNativeListPanelContent(
        header = TvNativeDialogHeader(stringResource(Lang.tv_subscribe_dl_title, title), subtitle, trailing = listOf(tvDownloadsVersionChip(subscription.version, title))),
        items = shown.map { item ->
            TvNativeListItem.Check(
                tvDownloadItemId(item.episodeId),
                tvFill(texts.episode, item.sort),
                checked = item.episodeId in state.selected,
                detail = item.name.takeIf { it.isNotBlank() }.orEmpty(),
                second = tvDownloadDetail(item, texts, speedTemplate, otherVersion, otherVersionOnly, muted, warnColor),
                longClickable = true,
            )
        },
        above = listOfNotNull(
            // 「自动下载」
            TvNativeListRow(
                TV_DOWNLOADS_AUTO_ROW,
                listOf(TvNativeCheck(TV_DOWNLOADS_AUTO, stringResource(Lang.tv_subscribe_dl_auto), input.autoDownload)),
                divider = true,
            ),
            filters,
        ),
        head = TV_DOWNLOADS_SELECT_ALL,
        note = emptyNote.takeIf { shown.isEmpty() },
        columns = TV_DOWNLOADS_COLUMNS,
        look = TvNativeCheckItemLook.TWO_LINES,
        // 照全部的集留高: 换筛选时弹窗不变尺寸
        minItems = items.size,
        summary = tvDownloadsSentence(actions, state.deleteFocused, routeLabel),
        buttons = listOf(
            TvNativeButtonSpec(
                TV_DOWNLOADS_DELETE,
                // 没有可删的只写「删除」(不写「删除 0 集」)
                when {
                    actions.removing.isEmpty() -> stringResource(Lang.tv_subscribe_dl_button_delete_none)
                    actions.finished == 0 -> stringResource(Lang.tv_subscribe_dl_button_cancel, actions.removing.size)
                    else -> stringResource(Lang.tv_subscribe_dl_button_delete, actions.removing.size)
                },
                actionEnabled = actions.removing.isNotEmpty(), danger = true,
            ),
            TvNativeButtonSpec(
                TV_DOWNLOADS_DOWNLOAD,
                if (actions.download.isEmpty()) stringResource(Lang.tv_subscribe_dl_button_download_none) else stringResource(Lang.tv_subscribe_dl_button_download, actions.download.size),
                actionEnabled = actions.download.isNotEmpty(),
            ),
        ),
        landing = TvNativeLanding(tvDownloadsLandingId(landing, shownIds), fallback = listOf(TV_DOWNLOADS_SELECT_ALL), token = Unit),
        nav = TvNativeListNav.PICK,
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            when (id) {
                TV_DOWNLOADS_AUTO -> {
                    val on = !input.autoDownload
                    // 关掉时会停下的: 订阅下的、没下完的
                    val stopping = if (on) 0 else tvAutoDownloadStoppingOf(model.status.value?.subjects?.get(subjectId))
                    scope.launch {
                        val saved = model.setDownload(subjectId, if (on) DownloadChoice.Auto() else DownloadChoice.Off)
                        val (text, args) = tvAutoDownloadToast(on, stopping, saved)
                        toaster.toast(getStringOffMain(text, *args.toTypedArray()))
                    }
                }

                TV_DOWNLOADS_FILTER_ALL -> state.filters = emptySet()
                TV_DOWNLOADS_PICK_WATCHED -> state.selected = state.selected + watched
                TV_DOWNLOADS_SELECT_ALL -> state.selected = if (allShown) state.selected - shownIds.toSet() else state.selected + shownIds
                TV_DOWNLOADS_DELETE -> run(TvDownloadAction.DELETE)
                TV_DOWNLOADS_DOWNLOAD -> run(TvDownloadAction.DOWNLOAD)
                TV_DOWNLOADS_VERSION -> {
                    state.landing = TvDownloadsLanding.VERSION
                    onDialogChange(TvSubscribeHeroDialog.Versions(back = dialog))
                }

                else -> {
                    TvDownloadGroup.entries.firstOrNull { tvDownloadFilterId(it) == id }?.let { group ->
                        state.filters = tvDownloadToggleFilter(state.filters, group)
                        // 筛掉的不再勾着: 按下去只办看得见的
                        val visible = tvDownloadShown(items, state.filters).mapTo(HashSet()) { it.episodeId }
                        state.selected = state.selected intersect visible
                        return
                    }
                    shown.firstOrNull { tvDownloadItemId(it.episodeId) == id }?.let { item ->
                        val episode = item.episodeId
                        state.selected = if (episode in state.selected) state.selected - episode else state.selected + episode
                    }
                }
            }
        }

        override fun onLongClick(id: String) {
            val item = shown.firstOrNull { tvDownloadItemId(it.episodeId) == id } ?: return
            state.landing = item.episodeId
            onDialogChange(TvSubscribeHeroDialog.EpisodeDetails(item.episodeId, back = dialog))
        }

        override fun onFocused(id: String?) {
            // 底下那一句写焦点所在那一颗按下去会怎样
            state.deleteFocused = id == TV_DOWNLOADS_DELETE
        }
    }

    AniCenteredPanelDialog(
        onDismissRequest = { onDialogChange(null) },
        // 标题行在原生内容里
        title = null,
        maxWidth = TV_SUBSCRIBE_DIALOG_WIDE,
    ) {
        TvNativeListPanel(content, listener)
        confirmLayer()
    }
}

/**
 * 照 [action] 办勾着的 ([actions]): 勾去掉, 交给订阅记下 (当场记进记录, 各集当场照新的阶段写; 建、停、删在后台办),
 * 记下了说办了什么, 一集都没记下 (记录写不进) 说暂时无法保存.
 * 下载: 记成要 ([TvSubscribeModel.requestEpisodes]), 照订阅取. 删除: 要下而没下好的记跳过 ([TvSubscribeModel.cancelEpisodes]),
 * 本机已有的把这一集的各份都删掉 ([TvSubscribeModel.deleteEpisodes]).
 */
private fun tvDownloadsRun(
    action: TvDownloadAction,
    actions: TvDownloadActions,
    state: TvDownloadsState,
    subjectId: Int,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    toaster: Toaster,
) {
    when (action) {
        TvDownloadAction.DOWNLOAD -> {
            val ids = actions.download
            if (ids.isEmpty()) return
            state.selected = state.selected - ids
            scope.launch {
                val recorded = model.requestEpisodes(subjectId, ids)
                toaster.toast(
                    if (recorded.isNotEmpty()) getStringOffMain(Lang.tv_subscribe_dl_toast_requested, recorded.size)
                    else getStringOffMain(Lang.tv_subscribe_review_toast_failed),
                )
            }
        }

        TvDownloadAction.DELETE -> {
            val ids = actions.removing
            if (ids.isEmpty()) return
            state.selected = state.selected - ids
            scope.launch {
                val cancelled = if (actions.cancel.isEmpty()) emptySet() else model.cancelEpisodes(subjectId, actions.cancel)
                val deleted = if (actions.delete.isEmpty()) emptySet() else model.deleteEpisodes(subjectId, actions.delete)
                toaster.toast(
                    when (val removed = tvDownloadsRemovedOf(actions, cancelled, deleted)) {
                        TvDownloadsRemoved.NotSaved -> getStringOffMain(Lang.tv_subscribe_review_toast_failed)
                        TvDownloadsRemoved.Cancelled -> getStringOffMain(Lang.tv_subscribe_toast_download_cancelled)
                        is TvDownloadsRemoved.Deleted -> when {
                            removed.notDeleted == 0 -> getStringOffMain(Lang.tv_subscribe_dl_toast_deleted, removed.deleted)
                            removed.deleted == 0 -> tvDeleteFailedText(removed.notDeleted)
                            else -> tvJoinedToast(getStringOffMain(Lang.tv_subscribe_dl_toast_deleted, removed.deleted), tvDeleteFailedText(removed.notDeleted))
                        }
                    },
                )
            }
        }
    }
}

/**
 * 底下那一句: 一集都没勾时写怎么用; 只能删 (或取消) 时写取消几集、删几集、多大 (照要删的各份算), 只能下时写下载 —— 下几集、优先用哪个版本
 * ([routeLabel] = 用的那一路, 没定不写)、其中几集已下载其他版本 (另下一份, 原来的保留); 两样都能做时跟着焦点 (在「删除」上 [deleteFocused] 写删的那句, 别的写下载那句).
 */
@Composable
private fun tvDownloadsSentence(actions: TvDownloadActions, deleteFocused: Boolean, routeLabel: String?): String = when {
    actions.download.isEmpty() && actions.removing.isEmpty() -> stringResource(Lang.tv_subscribe_dl_hint_none)
    actions.download.isEmpty() || deleteFocused && actions.removing.isNotEmpty() -> {
        // 要下而没下好的 (在下、在等、被挡着) 是取消下载, 下好的是删除
        val unfinished = actions.cancel.size
        // 有一份不知道多大 (在没接上的盘上) 时不写大小
        val size = actions.deleteBytes?.bytes?.toString()
        when {
            unfinished > 0 && actions.delete.isNotEmpty() ->
                size?.let { stringResource(Lang.tv_subscribe_dl_cancel_delete, unfinished, actions.delete.size, it) }
                    ?: stringResource(Lang.tv_subscribe_dl_cancel_delete_unsized, unfinished, actions.delete.size)
            unfinished > 0 -> stringResource(Lang.tv_subscribe_dl_cancel, unfinished)
            size != null && (actions.deleteBytes ?: 0) > 0 -> stringResource(Lang.tv_subscribe_dl_delete_size, actions.delete.size, size)
            else -> stringResource(Lang.tv_subscribe_dl_delete, actions.delete.size)
        }
    }

    else -> {
        val (text, args) = tvDownloadsDownloadSentence(actions.download.size, actions.newCopies.size, routeLabel)
        stringResource(text, *args.toTypedArray())
    }
}

/**
 * 底下那句里下载那一句与它的参数: 下 [download] 集, 其中 [newCopies] 集已下载其他版本 (另下一份, 原来的保留), 优先用 [routeLabel] (没定为 null).
 * 要下的全是另下一份时不写「下载 N 集，其中 N 集」, 直接写「这 N 集已下载其他版本…」.
 */
internal fun tvDownloadsDownloadSentence(download: Int, newCopies: Int, routeLabel: String?): Pair<StringResource, List<Any>> = when {
    newCopies > 0 && newCopies == download ->
        if (routeLabel != null) Lang.tv_subscribe_dl_download_from_all_new_copy to listOf(routeLabel, download)
        else Lang.tv_subscribe_dl_download_all_new_copy to listOf(download)
    newCopies > 0 ->
        if (routeLabel != null) Lang.tv_subscribe_dl_download_from_new_copy to listOf(routeLabel, download, newCopies)
        else Lang.tv_subscribe_dl_download_new_copy to listOf(download, newCopies)
    routeLabel != null -> Lang.tv_subscribe_dl_download_from to listOf(routeLabel, download)
    else -> Lang.tv_subscribe_dl_download to listOf(download)
}

/** 删除前那个确认框的字: 标题、正文 (几句时一句一行)、确认那一颗、取消那一颗 (null = 「取消」) */
private class TvDownloadsConfirmTexts(val title: String, val body: String, val confirm: String, val cancel: String? = null)

/**
 * 「删除」的确认 (勾着的里有下好的才弹): 都是下好的「删除 N 集的下载？」; 还有没下完的 (取消下载) 时写清两样各几集, 确认「取消并删除」,
 * 返回那一颗写「保留」(免得同「取消下载」混). 大小照要删的各份算; 有一份不知道多大 (在没接上的盘上) 时不写大小.
 */
@Composable
private fun tvDownloadsDeleteConfirm(actions: TvDownloadActions): TvDownloadsConfirmTexts {
    val size = actions.deleteBytes?.bytes?.toString()
    val unfinished = actions.cancel.size
    if (unfinished <= 0) {
        return TvDownloadsConfirmTexts(
            stringResource(Lang.tv_subscribe_dl_delete_title, actions.delete.size),
            size?.let { stringResource(Lang.tv_subscribe_dl_delete_body, it) } ?: stringResource(Lang.tv_subscribe_dl_delete_body_unsized),
            stringResource(Lang.tv_subscribe_action_delete),
        )
    }
    return TvDownloadsConfirmTexts(
        stringResource(Lang.tv_subscribe_dl_cancel_delete_title, unfinished, actions.delete.size),
        size?.let { stringResource(Lang.tv_subscribe_dl_cancel_delete_body, actions.delete.size, it, actions.removing.size) }
            ?: stringResource(Lang.tv_subscribe_dl_cancel_delete_body_unsized, actions.delete.size, actions.removing.size),
        stringResource(Lang.tv_subscribe_dl_cancel_delete_confirm),
        stringResource(Lang.tv_subscribe_dl_keep),
    )
}

/**
 * 一集的第二行: 到了哪一步 (要处理的提醒色; 下好的只是别的版本的写 [otherVersionOnly]「已下载其他版本」) · 在下的速度 (0 时提醒色: 没有速度) · 靠右那句 ·
 * 用的资源 · 其他版本 (提醒色; 已写了「已下载其他版本」的不重复).
 */
private fun tvDownloadDetail(
    item: TvDownloadItem,
    texts: TvSubscribeHeroTexts,
    speedTemplate: String,
    otherVersion: String,
    otherVersionOnly: String,
    muted: Color,
    warn: Color,
) = buildAnnotatedString {
    var first = true
    fun part(text: String, highlight: Boolean = false) {
        if (text.isEmpty()) return
        if (!first) append(" · ")
        first = false
        if (highlight) withStyle(SpanStyle(color = warn)) { append(text) } else append(text)
    }
    withStyle(SpanStyle(color = muted)) {
        part(if (item.otherVersionOnly) otherVersionOnly else item.status, item.warn)
        item.speedBytes?.let { part(tvFill(speedTemplate, it.bytes.toString()), highlight = it == 0L) }
        part(item.fact)
        part(item.resource)
        if (item.otherVersion && !item.otherVersionOnly) part(otherVersion, highlight = true)
        if (item.watched && item.group == TvDownloadGroup.NONE && item.fact.isEmpty()) part(texts.watched)
    }
}

/** 下载弹窗里一集的 id */
internal fun tvDownloadItemId(episodeId: Int): String = "episode:$episodeId"

/** 下载弹窗里一颗筛选胶囊的 id (「全部」另有一个) */
internal fun tvDownloadFilterId(group: TvDownloadGroup): String = "filter:${group.name}"

/**
 * 下载弹窗画出来时焦点落哪 (列表框落点的 target): [landing] 是 [TvDownloadsState.landing] —— 一集的 id (它在筛出来的 [shown] 里时落它)、
 * 「删除」「下载」那一颗、标题行右边的版本; 别的 (一打开、那一集筛掉了) 为 null, 落第一集.
 */
internal fun tvDownloadsLandingId(landing: Any?, shown: List<Int>): String? = when (landing) {
    TvDownloadsLanding.DELETE -> TV_DOWNLOADS_DELETE
    TvDownloadsLanding.DOWNLOAD -> TV_DOWNLOADS_DOWNLOAD
    TvDownloadsLanding.VERSION -> TV_DOWNLOADS_VERSION
    is Int -> tvDownloadItemId(landing).takeIf { landing in shown }
    else -> null
}

/** 一行两项 (集标题放得下十来个字) */
private const val TV_DOWNLOADS_COLUMNS = 2

/** 上面两排、各颗控件与两颗按钮的 id (集与筛选胶囊的 id 带前缀, 不会撞上) */
private const val TV_DOWNLOADS_AUTO_ROW = "auto-row"
private const val TV_DOWNLOADS_AUTO = "auto-download"
private const val TV_DOWNLOADS_FILTER_ROW = "filter-row"
private const val TV_DOWNLOADS_FILTER_ALL = "filter:all"
private const val TV_DOWNLOADS_FILTER_GAP = "filter-gap"
private const val TV_DOWNLOADS_PICK_WATCHED = "pick-watched"
private const val TV_DOWNLOADS_SELECT_ALL = "select-all"
internal const val TV_DOWNLOADS_DELETE = "delete"
internal const val TV_DOWNLOADS_DOWNLOAD = "download"
