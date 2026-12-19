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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.media.cache.engine.TorrentFileListing
import me.him188.ani.app.domain.media.cache.engine.TorrentFilesState
import me.him188.ani.app.data.models.episode.displayName
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.domain.media.download.DisplacedCopy
import me.him188.ani.app.domain.media.download.HandoverStart
import me.him188.ani.app.domain.media.download.torrentPathOf
import me.him188.ani.app.domain.subscription.EpisodeFileChange
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.schedule.CopyOwner
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.VersionRow
import me.him188.ani.app.domain.subscription.view.ListedVersion
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.domain.media.selection.titleEpisodesOf
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_toast_requested
import me.him188.ani.app.ui.lang.tv_subscribe_action_cancel_download
import me.him188.ani.app.ui.lang.tv_subscribe_action_delete
import me.him188.ani.app.ui.lang.tv_subscribe_action_download_now
import me.him188.ani.app.ui.lang.tv_subscribe_action_choose
import me.him188.ani.app.ui.lang.tv_subscribe_action_replace
import me.him188.ani.app.ui.lang.tv_subscribe_change_subscription_version
import me.him188.ani.app.ui.lang.tv_subscribe_delete_desc
import me.him188.ani.app.ui.lang.tv_subscribe_delete_title
import me.him188.ani.app.ui.lang.tv_subscribe_episode_auto
import me.him188.ani.app.ui.lang.tv_subscribe_episode_auto_desc
import me.him188.ani.app.ui.lang.tv_subscribe_episode_download_title
import me.him188.ani.app.ui.lang.tv_subscribe_episode_replace_title
import me.him188.ani.app.ui.lang.tv_subscribe_episode_versions_hint
import me.him188.ani.app.ui.lang.tv_subscribe_episode_versions_hint_ask
import me.him188.ani.app.ui.lang.tv_subscribe_episode_versions_stop
import me.him188.ani.app.ui.lang.tv_subscribe_episode_versions_long_press
import me.him188.ani.app.ui.lang.tv_subscribe_version_change_long_press
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_sentence_pair
import me.him188.ani.app.ui.lang.tv_subscribe_toast_deleted
import me.him188.ani.app.ui.lang.tv_subscribe_toast_download_cancelled
import me.him188.ani.app.ui.lang.tv_subscribe_versions_dead_tag
import me.him188.ani.app.ui.lang.tv_subscribe_versions_subscribed_tag
import me.him188.ani.app.ui.lang.tv_subscribe_versions_this_copy_tag
import me.him188.ani.app.ui.lang.tv_subscribe_version_change_hint
import me.him188.ani.app.ui.lang.tv_subscribe_version_change_scope
import me.him188.ani.app.ui.subject.episode.tv.source.TvDetailsButton
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 一集的详情里「下」的那几颗按钮与它们开的弹窗 (挂载位置 4, 见 docs/contributing/code/tv/tv-subscribe-ui.md「下载挂在哪」):
 * 更换资源… (这一集的资源列表, [TvSubscribeEpisodeVersionsDialog])、最右那一格的下载 / 取消下载 / 删除下载 (删除前的确认 [TvSubscribeDeleteEpisodeDialog]),
 * 本机已有一份能删时, 另下一份的下载 / 取消下载在它左边另成一颗.
 */

/** 一集的详情里「下」的那几颗, 排列的先后见 [tvSubscribeDownloadEpisodeActions], 各占哪一格见 [tvEpisodeDownloadActionKey] */
internal enum class TvEpisodeDownloadAction { REPLACE, DELETE, CANCEL, DOWNLOAD }

/**
 * 已播出的剧集可以更换单集资源，不影响订阅版本（O10）。有未交付的请求时可取消（O6，见 [tvSubscribeCanCancel]）。
 * 没有成片时可下载（O5），只有其他版本时可另下当前版本（O5a）。[kind] 来自 [tvSubscribeEpisodeKind]。
 * 本机有能删的一份（[tvSubscribeDeletable]）就在最右侧提供删除操作（O12），不管是谁下的。
 */
internal fun tvSubscribeDownloadEpisodeActions(episode: TvSubscribeEpisode, kind: TvEpisodeRowKind): List<TvEpisodeDownloadAction> = buildList {
    if (episode.aired) add(TvEpisodeDownloadAction.REPLACE)
    val deletable = tvSubscribeDeletable(episode.state)
    val finished = episode.state?.copies.orEmpty().any { it.finished }
    when {
        tvSubscribeCanCancel(kind, episode.state) -> add(TvEpisodeDownloadAction.CANCEL)
        episode.aired && kind == TvEpisodeRowKind.DONE && episode.state?.otherVersionOnly == true -> add(TvEpisodeDownloadAction.DOWNLOAD)
        episode.aired && kind != TvEpisodeRowKind.DONE && !finished -> add(TvEpisodeDownloadAction.DOWNLOAD)
    }
    // 取消新请求和删除本机已有的是两个独立操作。
    if (deletable) add(TvEpisodeDownloadAction.DELETE)
}

/**
 * [action] 在这一排 [actions] 里占哪一格 ([TvDetailsButton.key]): 下载、取消下载、删除下载平常只有一颗, 都占最右那一格, 上下键换一集时焦点留在这一格上,
 * 能接着按; 旧份能删、又能另下一份 (或取消它) 时最右那一格是删除, 另下的那一颗自己一格.
 */
internal fun tvEpisodeDownloadActionKey(action: TvEpisodeDownloadAction, actions: List<TvEpisodeDownloadAction>): String = when (action) {
    TvEpisodeDownloadAction.REPLACE -> TV_EPISODE_DETAIL_REPLACE
    TvEpisodeDownloadAction.DELETE -> TV_EPISODE_DETAIL_TOGGLE
    TvEpisodeDownloadAction.CANCEL, TvEpisodeDownloadAction.DOWNLOAD ->
        if (TvEpisodeDownloadAction.DELETE in actions) TV_EPISODE_DETAIL_NEW_COPY else TV_EPISODE_DETAIL_TOGGLE
}

/**
 * 这一集本机有能删的 (删除下载删本机这一集的各份, 谁下的都删, O12 / D3): 下好的一份, 或不是这次订阅下的 (你自己缓存的、播放时缓存的, 没下完的也算).
 * 只有这次订阅在下的那一份时给的是取消下载
 */
internal fun tvSubscribeDeletable(state: EpisodeStatus?): Boolean =
    state?.copies.orEmpty().any { it.finished || it.owner != CopyOwner.THIS_SUBSCRIPTION }

/**
 * 一集的详情 ([TvSubscribeEpisodeDetailsDialog]) 里「下」的那几颗按钮 (哪几颗见 [tvSubscribeDownloadEpisodeActions]): 开这一集的资源列表那一颗
 * (手上有一份 [holding] 时写「更换资源…」, 没有写「选择资源…」, 见 [tvSubscribeEpisodeVersionsLabel]; 资源列表里按返回回这一集的详情);
 * 删除下载 (设置要确认的先问一下); 取消下载、下载当场做。已有成片时可保留旧份并取消新请求。按了弹窗不关, 这一集的状态一变就换字、
 * 照三种字里最长的留宽. 按了交给引擎记下, 记下了说办了什么, 没记下说暂时无法保存.
 */
@Composable
internal fun tvSubscribeDownloadEpisodeButtons(
    episode: TvSubscribeEpisode,
    status: TvEpisodeStatus,
    back: TvSubscribeHeroDialog?,
    subjectId: Int,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onDialogChange: (TvSubscribeHeroDialog?) -> Unit,
    holding: Boolean,
): List<TvDetailsButton> {
    val toaster = LocalToaster.current
    val downloadLabel = stringResource(Lang.tv_subscribe_action_download_now)
    val confirms by model.confirms.collectAsState()
    val replaceLabel = stringResource(tvSubscribeEpisodeVersionsLabel(holding))
    val deleteLabel = stringResource(Lang.tv_subscribe_action_delete)
    val cancelLabel = stringResource(Lang.tv_subscribe_action_cancel_download)
    val episodeId = episode.id
    // 最右那一格: 按了弹窗不关, 这一集的状态一变这一格就换字
    val toggleLabels = listOf(downloadLabel, cancelLabel, deleteLabel)
    val actions = tvSubscribeBasicEpisodeActions(tvSubscribeDownloadEpisodeActions(episode, status.kind), model.rememberBasicSubscription())
    return actions.map { action ->
        val key = tvEpisodeDownloadActionKey(action, actions)
        when (action) {
            // 更换资源 / 选择资源: 给这一集挑一条资源 (不改版本); 资源列表里按返回回这一集的详情
            TvEpisodeDownloadAction.REPLACE -> TvDetailsButton(replaceLabel, key = key) {
                onDialogChange(tvSubscribeEpisodeReplace(episodeId, back))
            }

            // 删除: 设置「操作前确认 · 删除下载」开着时先确认 (删完回到这里), 关着当场删这一集本机的各份
            TvEpisodeDownloadAction.DELETE -> TvDetailsButton(deleteLabel, key = key, danger = true, widthLabels = toggleLabels) {
                if (confirms?.delete != false) {
                    onDialogChange(TvSubscribeHeroDialog.DeleteEpisode(episodeId, back))
                } else {
                    tvSubscribeDeleteEpisodeNow(subjectId, episodeId, model, scope, toaster)
                }
            }

            // 取消下载只停掉未完成的请求，保留已下载的文件。
            TvEpisodeDownloadAction.CANCEL -> TvDetailsButton(cancelLabel, key = key, widthLabels = toggleLabels) {
                scope.launch {
                    val recorded = model.cancelEpisodes(subjectId, setOf(episodeId))
                    toaster.toast(getStringOffMain(if (episodeId in recorded) Lang.tv_subscribe_toast_download_cancelled else Lang.tv_subscribe_review_toast_failed))
                }
            }

            // 下载: 照订阅取 (用的那一路上有的照它, 没有的替你挑), 不弹确认
            TvEpisodeDownloadAction.DOWNLOAD -> TvDetailsButton(downloadLabel, key = key, widthLabels = toggleLabels) {
                tvSubscribeDownloadEpisodeNow(subjectId, episodeId, episode.sort, pick = null, model, scope, toaster)
            }
        }
    }
}

/**
 * 一集的详情里开资源列表那一颗写的: 手上有一份 ([holding]: 订阅下的那份、卡住没下成的也算, 与本机的每一份, 见 [tvSubscribeHeldMedia]) 时
 * 「更换资源…」(资源列表是「更换资源 · 第 N 集」), 没有时「选择资源…」(资源列表是「下载第 N 集」)
 */
internal fun tvSubscribeEpisodeVersionsLabel(holding: Boolean): StringResource =
    if (holding) Lang.tv_subscribe_action_replace else Lang.tv_subscribe_action_choose

/**
 * 一集的资源列表顶上那一句的几句话 (见 [tvSubscribeEpisodeVersionsHint]): 整部更改的范围 [scope] 和对下载的影响 [change]; 更换资源的订阅定了版本的 [decided]、还没定的 [ask],
 * 行上那份还在下时接的 [stop]; 末尾说长按的: 更改版本的 [changeLongPress], 更换资源的 [longPress] (多一句合集能看、能换匹配的文件); 两句并一句的 [pair]
 */
internal class TvEpisodeVersionsHintTexts(
    val scope: String,
    val change: String,
    val decided: String,
    val ask: String,
    val stop: String,
    val longPress: String,
    val changeLongPress: String,
    val pair: String,
)

/**
 * 一集的资源列表顶上那一句: 更改版本 ([change]) 说明整部生效和对下载的影响, 接「长按查看详情。」(列的是整部的版本, 长按看不到文件);
 * 更换资源写只换这一集 (订阅定了版本 [decided] 与没定的各一句), 行上那份还在下 ([stops], 见 [tvSubscribeReplaceStops]) 时接停下那句,
 * 末尾接「长按查看详情；合集可查看并更换匹配的文件。」—— 先说这一下会怎样, 最后说怎么用
 */
internal fun tvSubscribeEpisodeVersionsHint(change: Boolean, decided: Boolean, stops: Boolean, t: TvEpisodeVersionsHintTexts): String {
    val sentences = if (change) {
        listOf(t.scope, t.change, t.changeLongPress)
    } else {
        listOfNotNull(if (decided) t.decided else t.ask, t.stop.takeIf { stops }, t.longPress)
    }
    return sentences.reduce { a, b -> tvFill(t.pair, a, b) }
}

/** 一集的资源列表里选了一行以后做什么 (见 [tvEpisodeVersionPickOf]) */
internal sealed interface TvEpisodeVersionPick {
    /** 更改版本: 整部换成这一行的版本 (O7) */
    data object ChangeVersion : TvEpisodeVersionPick

    /**
     * 照 O10 交: 这一集要这一行的资源, [file] 是挑的种子里的那个文件 (null 照平常的挑法). [onDevice] 本机已有这条资源的一份 (照种子认, 别的站列出的
     * 同一个种子也算): 下载那边照 E7 交付它、结束这一集别的请求, 不另下; 提示写「改用本机已有的这一份」
     */
    data class Request(val file: String?, val onDevice: Boolean) : TvEpisodeVersionPick

    /**
     * 本机这条资源的一份取的是种子里别的文件 (或不知道取的哪个): 换文件挑 [file], 换下来的那一份下好了就问它是哪一集 (认集连环, 见 TvSubscribeFileChain.kt).
     * 那一份在网盘时订阅回 NEEDS_DELETE, 这时弹「更换文件？」([TvSubscribeChangeFileConfirm])
     */
    data class ChangeFile(val file: String) : TvEpisodeVersionPick
}

/**
 * 一集的资源列表里选了一行 (挑的是种子里的文件 [file] 时带上: 展开成每个文件一行的、「选择文件」里挑的): 更改版本那种 ([change]) 整部换;
 * 别的照 O10 交, 本机已有这条资源的一份 ([hasCopy], 见 tvSubscribeCopyOf) 的也交 —— 「当前下载」那个标签只管显示, 正在换别的资源时选回本机这份
 * 要交了才算数; 只有本机那份取的是别的文件 ([cached] 不是 [file]; 不知道取的哪个也算) 时换文件. 再选同一行照样再交 (前一次办不成时重开请求)
 */
internal fun tvEpisodeVersionPickOf(change: Boolean, file: String?, hasCopy: Boolean, cached: String?): TvEpisodeVersionPick = when {
    change -> TvEpisodeVersionPick.ChangeVersion
    file != null && hasCopy && cached != file -> TvEpisodeVersionPick.ChangeFile(file)
    else -> TvEpisodeVersionPick.Request(file, onDevice = hasCopy)
}

/** 一集的详情里下载那几格 ([TvDetailsButton.key]): 上下键换一集时焦点留在同一格 */
internal const val TV_EPISODE_DETAIL_REPLACE = "replace"
internal const val TV_EPISODE_DETAIL_TOGGLE = "toggle"
internal const val TV_EPISODE_DETAIL_NEW_COPY = "new-copy"

/**
 * 这一集的版本列表 (见 [TvSubscribeVersionListDialog]: 同换版本弹窗, 列的是 [episodeId] 这一集上的各个版本). 订的版本铺浅底、标「订阅版本」,
 * 本机这份标「当前下载」, 这一集下不成的标「失效」(别的站上同一个种子的也标, [tvSubscribeVersionDead]). 两种用法 ([dialog]):
 * - 更换资源 ([TvSubscribeHeroDialog.EpisodeVersions]; 单集详情、通知里「更换第 N 集的资源」): 这一集选一条下或换一条 (卡住、没下成、本机已经有的);
 *   本机还没有一份的最前面「自动选择」(以前挑的清掉, 照订阅取: 订的版本上有就用它, 没有按偏好挑; O10a). 按确定只这一集用它 (订阅还没定版本时它就成了订的版本), 再下一份
 *   (本机已有的几份都不动; 行上那份还在下的停下删掉, 见 [tvSubscribeReplaceStops]), 当场排进下载; 弹提示.
 * - 更改版本 ([TvSubscribeHeroDialog.EpisodeVersionChange]; 通知里出了问题的那一集): 只列有这一集的版本, 选了一个就整部换成它 (O7, 指定它;
 *   已下载和正在下载的剧集不受影响), 弹提示.
 * 定了以后回哪见 [tvSubscribeAfterEpisodePick] (从下载弹窗长按一集进来的回到下载弹窗, 别处进来的关掉); 按返回回 [back].
 */
@Composable
internal fun TvSubscribeEpisodeVersionsDialog(
    subjectId: Int,
    title: String,
    subscription: SubscribedSubject,
    dialog: TvSubscribeHeroDialog,
    episodeId: Int,
    back: TvSubscribeHeroDialog?,
    input: TvSubscribeHeroInput,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onDialogChange: (TvSubscribeHeroDialog?) -> Unit,
) {
    val change = dialog is TvSubscribeHeroDialog.EpisodeVersionChange
    // 这一部照的那一套 (已完结的照已完结那套): 一打开照手上的画, 之后跟着变
    val prefsFlow = remember(subjectId) { model.mediaPrefsFor(subjectId) }
    val prefs by prefsFlow.collectAsState(remember(subjectId) { model.mediaPrefsNow(subjectId) })
    val toaster = LocalToaster.current
    // 这一集一打开先画读模型手上存着的那一份, 过期了或没列过才在后台重列 (见 rememberTvSubscribeVersions)
    val versions = rememberTvSubscribeVersions(model, subjectId, episodeId) { model.versionsOf(subjectId, episodeId) }
    // 更换资源: 这一集本机的每一份照本机记录建的行 (不联网; 读出来当场有, 照偏好分好了换上), 本机的几份变了 (换文件、再下一份、删掉) 重读,
    // 重读时留着上一份; 更改版本列的是整部的版本, 不补
    val localIds = input.downloads.filter { it.episodeId == episodeId }.map { it.mediaId }.sorted()
    val localFlow = remember(subjectId, episodeId, localIds, change) {
        if (change) flowOf(emptyList()) else model.localCopyVersionsFlow(subjectId, episodeId)
    }
    val localRows by localFlow.collectAsState(emptyList<VersionRow>())
    // 单集的: 正在用的那一路照订阅记录; 这一集上没列到它就是没有, 读模型不补那一行. 本机的每一份列表里没有的补一行 (见 TvSubscribeLocalCopies.kt)
    val choices = remember(versions, localRows) {
        val names = versions.sources.associate { it.mediaSourceId to it.name }
        tvSubscribeWithLocalCopies(versions.choices, localRows.map { ListedVersion(it).toTvSubscribeVersion(names) })
    }
    // 这一集的完整状态 (取消下载、下好了的也读得到失效的资源与种子)
    val episode = input.stateOf(episodeId)
    val info = input.info?.episodes?.firstOrNull { it.episodeInfo.episodeId == episodeId }?.episodeInfo
    val sort = episode?.sort ?: info?.sort?.toString().orEmpty()
    // 手上的 (见 tvSubscribeHeldMedia)
    val held = tvSubscribeHeldMedia(input, episodeId)
    val replacing = held.isNotEmpty()
    val hintTexts = TvEpisodeVersionsHintTexts(
        scope = stringResource(Lang.tv_subscribe_version_change_scope),
        change = stringResource(Lang.tv_subscribe_version_change_hint),
        decided = stringResource(Lang.tv_subscribe_episode_versions_hint),
        ask = stringResource(Lang.tv_subscribe_episode_versions_hint_ask),
        stop = stringResource(Lang.tv_subscribe_episode_versions_stop),
        longPress = stringResource(Lang.tv_subscribe_episode_versions_long_press),
        changeLongPress = stringResource(Lang.tv_subscribe_version_change_long_press),
        pair = stringResource(Lang.tv_subscribe_sentence_pair, "%1\$s", "%2\$s"),
    )
    val subscribedTag = stringResource(Lang.tv_subscribe_versions_subscribed_tag)
    val thisCopyTag = stringResource(Lang.tv_subscribe_versions_this_copy_tag)
    val deadTag = stringResource(Lang.tv_subscribe_versions_dead_tag)
    val titleTexts = rememberTvTitleEpisodeTexts()
    // BT 资源种子里的文件 (见 TvSubscribeEpisodeFiles.kt): 长按的详情里才取; 已经取过的 (内存里记着, 不联网) 用来把对得上这一集的几个文件各列一行.
    // 详情里取到了一条就重读一遍, 列表跟着展开
    val listing = remember { if (change) null else GlobalKoin.getOrNull<TorrentFileListing>() }
    var listedTick by remember(episodeId) { mutableIntStateOf(0) }
    val btItems = choices.all.mapNotNull { it.item }.filter { it.kind == MediaSourceKind.BitTorrent }.distinctBy { it.mediaId }
    val knownFiles by produceState(emptyMap<String, TorrentFilesState.Listed>(), listing, btItems.map { it.mediaId }, listedTick) {
        value = btItems.mapNotNull { media -> listing?.known(media, input.info, episodeId)?.let { media.mediaId to it } }.toMap()
    }
    // 取种子文件的入口记住不变: 每次重组换一个新的, 详情里取的 flow 就跟着重建, 正在取的会话被关掉重开 (只有磁力的永远等不到限时)
    val subjectInfo by rememberUpdatedState(input.info)
    val filesOf: ((TvSubscribeVersion) -> Flow<TorrentFilesState>?)? = remember(listing, episodeId) {
        listing?.let { l ->
            // 只有 BT 资源有文件入口 (见 tvTorrentFilesTarget)
            { version -> tvTorrentFilesTarget(version)?.let { media -> l.files(media, subjectInfo, episodeId).onEach { if (it is TorrentFilesState.Listed) listedTick++ } } }
        }
    }
    // 定了以后: 从下载弹窗进来的回到它 (筛选、勾选照旧), 别处进来的关掉
    val close = { onDialogChange(tvSubscribeAfterEpisodePick(back)) }
    // 行上那一份 (这一集请求的那份, 没有时下好的): 还在下的, 换了以后停下删掉 (列表顶上那句照它写)
    val rowCopy = tvSubscribeEpisodeRowCopy(input, episodeId)
    // 照 O10 交 (挑的那一行是种子里某个文件的照那个文件; 本机已有这条资源的一份的提示改用本机那份)
    val download = { version: TvSubscribeVersion?, file: String?, onDevice: Boolean ->
        close()
        tvSubscribeDownloadEpisodeNow(subjectId, episodeId, sort, version, model, scope, toaster, file, onDevice)
    }
    // 换文件 (见 tvEpisodeVersionPickOf): 换下来的那一份下好了就一环一环问它是哪一集 (认集连环, 见 TvSubscribeFileChain.kt), 问完整串一次交.
    // 一开始那一集的那份在网盘时订阅回 NEEDS_DELETE, 弹「更换文件？」, 确认了带删除再交一次; 选了「不属于任何一集」(红字确认过) 而那份只能删的, 直接带删除再交
    val episodes = input.info?.episodes?.map { it.episodeInfo }.orEmpty()
    // 认集这一串 (见 TvFileChainSession): 每选一行开新的一次, 上一次没交的询问与还在读的那一步作废
    val chainSession = remember(episodeId) { TvFileChainSession() }
    var chainBusy by remember(episodeId) { mutableStateOf(false) }
    var changing by remember(episodeId) { mutableStateOf<TvFileChange?>(null) }
    // 一开始那一集是这一个对话的这一集 (每一环问的那一份都照一开始那一集本机那份的资源找, 见 TvSubscribeModel.displacedOf)
    val startEpisodeId = episodeId
    val chainReads = { media: Media ->
        object : TvFileChainReads {
            override suspend fun displacedOf(episodeId: Int, incoming: String?, claimed: Set<String>) =
                model.displacedOf(subjectId, startEpisodeId, episodeId, media, incoming, claimed)
            override suspend fun choicesOf(displaced: DisplacedCopy, chain: Set<Int>, claimed: Set<String>, startEpisodeId: Int, newFile: String) =
                model.handoversFor(
                    subjectId, startEpisodeId, media, displaced, episodes, chain, knownFiles[media.mediaId]?.files, claimed,
                    start = episodes.firstOrNull { it.episodeId == startEpisodeId }?.let { HandoverStart(it, newFile) },
                )

            override suspend fun nameOf(displaced: DisplacedCopy): String? {
                val files = knownFiles[media.mediaId]?.files
                return torrentPathOf(displaced)?.let { tvTorrentFileName(it, files?.map { f -> f.path }.orEmpty()) }
            }

            // 本机这条资源那一份 (照种子认, 见 tvSubscribeCopyOf) 多大
            override suspend fun sizeOf(episodeId: Int): Long? = tvSubscribeCopyOf(input, episodeId, media)?.totalBytes
        }
    }
    suspend fun submit(step: TvFileChainStep.Submit, deleteCopy: Boolean) {
        val result = model.changeEpisodeFile(
            subjectId, step.episodeId, step.media, step.newFile, step.handovers,
            deleteLast = step.deleteLast, lastToStart = step.lastToStart, deleteCopy = deleteCopy,
        )
        when {
            result == EpisodeFileChange.NEEDS_DELETE && !deleteCopy && step.deleteLast -> submit(step, deleteCopy = true)
            result == EpisodeFileChange.NEEDS_DELETE && !deleteCopy -> {
                chainSession.asking = null
                val copy = tvSubscribeCopyOf(input, episodeId, step.media)
                val name = knownFiles[step.media.mediaId]?.cachedPath?.substringAfterLast('/') ?: copy?.title.orEmpty()
                changing = TvFileChange(step, name, finished = copy?.completed == true)
            }

            else -> {
                chainSession.asking = null
                // 办成了连整个列表一起关; 办不成回到文件列表 (焦点照旧), 可以重挑
                if (result == EpisodeFileChange.CHANGED || result == EpisodeFileChange.DELIVERED) close()
                toaster.toast(tvFileChainToastText(tvFileChainToastOf(result, step)))
            }
        }
    }
    // 读下一步 ([token] 是这一串是哪一次的, 见 TvFileChainSession)
    val advance = { token: Int, next: suspend () -> TvFileChainStep ->
        scope.launch {
            chainBusy = true
            try {
                val step = next()
                // 读的时候又选了别的一行: 这一次作废了, 不弹、不交
                if (!chainSession.isCurrent(token)) return@launch
                when (step) {
                    is TvFileChainStep.Ask -> chainSession.asking = step.chain
                    is TvFileChainStep.Submit -> submit(step, deleteCopy = false)
                }
            } finally {
                chainBusy = false
            }
        }
    }
    // 选了一行 (挑的是种子里的文件时带上它与本机那份取的 [cached]), 见 tvEpisodeVersionPickOf; 「当前下载」那个标签只管显示
    // 三个入口 (直接按展开的那一行、详情里「选择」、「更换文件…」里挑) 都走这里, 都是新的一次 (上一次没交的认集作废)
    val pick = { version: TvSubscribeVersion, file: String?, cached: String? ->
        val token = chainSession.begin()
        val hasCopy = tvSubscribeCopyOf(input, episodeId, version.item) != null
        val media = version.item
        when (val picked = tvEpisodeVersionPickOf(change, file, hasCopy, cached)) {
            TvEpisodeVersionPick.ChangeVersion -> {
                close()
                tvSubscribeChangeVersionNow(subjectId, subscription, version, input.subscribed.autoDownload, model, scope, toaster)
            }

            is TvEpisodeVersionPick.Request -> download(version, picked.file, picked.onDevice)
            is TvEpisodeVersionPick.ChangeFile -> if (media != null) advance(token) { tvFileChainStart(chainReads(media), media, episodeId, sort, picked.file) }
        }
        Unit
    }
    val tagOf = { version: TvSubscribeVersion ->
        when {
            // 手上那一份 (本机的照种子认, 别的站列出的同一个种子也算; 每个文件一行的本机缓存的是这个文件才算), 见 tvSubscribeIsThisCopy
            tvSubscribeIsThisCopy(input, episodeId, version, knownFiles) -> thisCopyTag
            tvSubscribeVersionDead(episode, version.item) -> deadTag
            tvSubscribeIsVersion(version, choices.current) -> subscribedTag
            else -> ""
        }
    }

    // 换一集时从头来 (类别筛选、展开、详情)
    key(episodeId) {
        TvSubscribeVersionListDialog(
            title = when {
                change -> stringResource(Lang.tv_subscribe_change_subscription_version)
                replacing -> stringResource(Lang.tv_subscribe_episode_replace_title, sort)
                else -> stringResource(Lang.tv_subscribe_episode_download_title, sort)
            },
            subtitle = listOf(title, info?.displayName.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "),
            versions = versions,
            choices = choices,
            prefs = prefs ?: TvSubscribeMediaPrefs(),
            subjectId = subjectId,
            model = model,
            onPick = { pick(it, it.file?.path, knownFiles[it.item?.mediaId]?.cachedPath) },
            onDismiss = { onDialogChange(back) },
            titles = listOf(title),
            // 更换资源: 这里挑的只用于这一集, 不改整部的版本; 再下一份, 本机已有的都不动; 行上那份还在下的停下删掉, 照新的下 (见 tvSubscribeReplaceStops)
            // 末尾说长按 (见 tvSubscribeEpisodeVersionsHint)
            hint = tvSubscribeEpisodeVersionsHint(change, subscription.version.decided, tvSubscribeReplaceStops(rowCopy), hintTexts),
            onEditPrefs = { onDialogChange(TvSubscribeHeroDialog.Prefs(back = dialog)) },
            // 「更改版本」选了就整部指定: 不能指定的不选, 提示为什么
            pins = change,
            // 单集的资源列表: 一条都没有时写「本集暂无可用资源」 (更改版本那种列的是整部的版本)
            episode = !change,
            tagOf = tagOf,
            // 单集的资源列表: 名字下面写标题里认出的集数 (更改版本那种列的是整部的版本, 不写)
            // 每个文件一行的写那个文件名里认出的集数
            underOf = if (change) ({ "" }) else ({ version ->
                version.file?.let { tvTitleEpisodesText(it.episodes, titleTexts) }
                    ?: version.item?.let { tvTitleEpisodesText(titleEpisodesOf(it, input.info), titleTexts) }.orEmpty()
            }),
            // BT 资源种子里的文件: 已经知道的展开成每个文件一行, 长按的详情里取, 「更换文件…」挑了照那个文件再下一份
            knownFiles = knownFiles,
            filesOf = filesOf,
            onPickFile = if (change) null else ({ version, file, cached -> pick(version, file.path, cached) }),
            fileSort = sort,
            // 认集连环: 叠在最上面 (文件列表里挑的、直接按展开的那一行的都是), 一环一层; 按返回回上一环, 第一环按返回回到发起的那一行 (焦点照旧, 什么都没存)
            fileLayer = {
                chainSession.asking?.let { chain ->
                    TvSubscribeFileChainDialog(
                        chain,
                        inChain = listOfNotNull(episodes.firstOrNull { it.episodeId == chain.episodeId }) + chain.handovers,
                        busy = chainBusy,
                        onPick = { picked -> advance(chainSession.current()) { tvFileChainPick(chainReads(chain.media), chain, picked) } },
                        onBack = { if (!chainBusy) chainSession.asking = chain.back },
                    )
                }
            },
            // 这一集的资源, 详情里不读网盘文件夹里有哪几集
            folderEpisodes = false,
            // 「自动选择」(O10a): 以前挑的资源清掉、照订阅取; 本机已经有一份的 (下好的、在下的) 只能挑一条换, 没有这一项
            leading = if (change || replacing) emptyList() else listOf(
                TvSubscribeVersionLead(
                    "auto", stringResource(Lang.tv_subscribe_episode_auto), stringResource(Lang.tv_subscribe_episode_auto_desc),
                ) {
                    close()
                    tvSubscribeAutoPickEpisodeNow(subjectId, episodeId, sort, model, scope, toaster)
                },
            ),
        )
        // 一开始那一集的那份在网盘时的「更换文件？」: 确认了带删除再交一次, 取消什么都不动
        changing?.let { c ->
            TvSubscribeChangeFileConfirm(
                c,
                onConfirm = {
                    changing = null
                    scope.launch { submit(c.submit, deleteCopy = true) }
                },
                onCancel = { changing = null },
            )
        }
    }
}

/**
 * 一集的版本列表里定了 (下一条、换一条、「自动选择」、本机这份不用换、更改版本) 以后回哪 ([back] 是进来的那条路, 见 [tvSubscribeEpisodeReplace]):
 * 从下载弹窗长按一集、在详情里「更换资源…」进来的回到那个下载弹窗 (同一个 [TvSubscribeHeroDialog.Downloads], 筛选、勾选照旧, 焦点落回那一集);
 * 别处 (订阅详情里的单集、通知) 进来的关掉 (null).
 */
internal fun tvSubscribeAfterEpisodePick(back: TvSubscribeHeroDialog?): TvSubscribeHeroDialog? = when (back) {
    is TvSubscribeHeroDialog.Downloads -> back
    is TvSubscribeHeroDialog.EpisodeDetails -> tvSubscribeAfterEpisodePick(back.back)
    else -> null
}

/**
 * 删掉一集的缓存前问一下 (同下载管理里删除的确认: [TvSubscribeSummaryConfirmDialog], 一排靠右「取消」「删除下载」, 落「取消」): 「删除下载」就删
 * 这一集本机的各份 ([tvSubscribeDeleteEpisodeNow]) 并弹提示; 删了或「取消」都回这一集的详情 (它的 [back] 照旧).
 */
@Composable
internal fun TvSubscribeDeleteEpisodeDialog(
    episodeId: Int,
    back: TvSubscribeHeroDialog?,
    sort: String,
    subjectId: Int,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onDialogChange: (TvSubscribeHeroDialog?) -> Unit,
) {
    val toaster = LocalToaster.current
    TvSubscribeSummaryConfirmDialog(
        title = stringResource(Lang.tv_subscribe_delete_title, sort),
        body = stringResource(Lang.tv_subscribe_delete_desc),
        confirmLabel = stringResource(Lang.tv_subscribe_action_delete),
        onConfirm = {
            onDialogChange(tvSubscribeDeleteReturn(episodeId, back))
            tvSubscribeDeleteEpisodeNow(subjectId, episodeId, model, scope, toaster)
        },
        onCancel = { onDialogChange(tvSubscribeDeleteReturn(episodeId, back)) },
        danger = true,
    )
}

/**
 * 删除这一集本机的各份 (O12, 见 [TvSubscribeModel.deleteEpisodes]): 当场删 (同缓存页), 之后不再自动下; 删成了说已删除, 没删成照缓存页那样当场说
 * ([tvDeleteFailedText]).
 */
private fun tvSubscribeDeleteEpisodeNow(subjectId: Int, episodeId: Int, model: TvSubscribeModel, scope: CoroutineScope, toaster: Toaster) {
    scope.launch {
        val deleted = model.deleteEpisodes(subjectId, setOf(episodeId))
        toaster.toast(if (episodeId in deleted) getStringOffMain(Lang.tv_subscribe_toast_deleted) else tvDeleteFailedText(1))
    }
}


/** [version] 整部换成它时交给订阅的: 指定它 (同版本列表里选的, 见 [TvSubscribeVersionPicker]; 「已排除」里的也一样, 指定的不套偏好) */
internal fun tvSubscribePinnedChoiceOf(version: TvSubscribeVersion): VersionChoice.Pinned =
    VersionChoice.Pinned(version.lineage, version.label, tvSubscribeVersionLagMillis(version.delayHours))

/**
 * 通知里「更改版本」选了 [version]: 整部换成它 (O7, 已经在下、下好的集不动), 记下了提示换成了什么 ([downloads] = 这部开着自动下载, 提示照它写),
 * 没记下说暂时无法保存.
 */
private fun tvSubscribeChangeVersionNow(
    subjectId: Int,
    subscription: SubscribedSubject,
    version: TvSubscribeVersion,
    downloads: Boolean,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    toaster: Toaster,
) {
    val picked = tvSubscribePinnedChoiceOf(version)
    scope.launch {
        val changed = model.setVersion(subjectId, picked)
        toaster.toast(
            if (changed) getStringOffMain(tvSubscribeVersionSetToast(subscription.version.mode == VersionMode.PINNED, downloads), picked.label)
            else getStringOffMain(Lang.tv_subscribe_review_toast_failed),
        )
    }
}

/**
 * 资源列表里 [media] 这一条算这一集失效的 (R6.5; 调度记的, 不再自动用, 用户自己挑照样能下): 下不成的那几条 ([EpisodeStatus.deadMediaIds]),
 * 或别的站上同一个种子的 ([EpisodeStatus.deadHashes], 照 [torrentHashOf] 认)
 */
internal fun tvSubscribeVersionDead(episode: EpisodeStatus?, media: Media?): Boolean {
    if (episode == null || media == null) return false
    if (media.mediaId in episode.deadMediaIds) return true
    return episode.deadHashes.isNotEmpty() && torrentHashOf(media)?.let { it in episode.deadHashes } == true
}

/** 删除确认关掉 (删了或取消) 回到这一集的详情, 焦点落回开它的那一格 (详情的 [back] 照旧) */
internal fun tvSubscribeDeleteReturn(episodeId: Int, back: TvSubscribeHeroDialog?): TvSubscribeHeroDialog =
    TvSubscribeHeroDialog.EpisodeDetails(episodeId, back, landing = TV_EPISODE_DETAIL_TOGGLE)
