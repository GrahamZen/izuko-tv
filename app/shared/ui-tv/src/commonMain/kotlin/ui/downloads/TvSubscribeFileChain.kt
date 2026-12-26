/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.episode.displayName
import me.him188.ani.app.domain.media.download.DisplacedCopy
import me.him188.ani.app.domain.media.download.HandoverChoice
import me.him188.ani.app.domain.subscription.EpisodeFileChange
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListItem
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelContent
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.tv_continue_episode
import me.him188.ani.app.ui.lang.tv_subscribe_file_owner_cloud_tag
import me.him188.ani.app.ui.lang.tv_subscribe_file_owner_hint
import me.him188.ani.app.ui.lang.tv_subscribe_file_owner_in_chain_tag
import me.him188.ani.app.ui.lang.tv_subscribe_file_owner_library
import me.him188.ani.app.ui.lang.tv_subscribe_file_owner_named_tag
import me.him188.ani.app.ui.lang.tv_subscribe_file_owner_none
import me.him188.ani.app.ui.lang.tv_subscribe_file_owner_none_warning
import me.him188.ani.app.ui.lang.tv_subscribe_file_owner_same_file_tag
import me.him188.ani.app.ui.lang.tv_subscribe_file_owner_title
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_stage_done
import me.him188.ani.app.ui.lang.tv_subscribe_toast_file_changed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_file_dropped
import me.him188.ani.app.ui.lang.tv_subscribe_toast_file_handed_over
import me.him188.ani.app.ui.lang.tv_subscribe_toast_file_library_moving
import me.him188.ani.app.ui.lang.tv_subscribe_toast_file_playing
import me.him188.ani.app.ui.lang.tv_subscribe_toast_file_redownload
import me.him188.ani.app.ui.lang.tv_subscribe_toast_file_stale
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import org.jetbrains.compose.resources.stringResource

/*
 * 换文件连同认集 (订阅设计 O10b, 认集连环): 在「选择文件 · 第 N 集」里挑了种子里的另一个文件, 本机这一集这条资源下好的那一份被换下来
 * (领域层 displacedCopyOf), 叠一层问它是哪一集 ([TvSubscribeFileChainDialog]). 认给的那一集也有这条资源下好的一份时接着问那一份 (下一环),
 * 直到认给一集没有下好的、或选「不属于任何一集」(最后换下来的那一份删掉, 红字就是确认, 不另弹). 问完整串一次交给订阅
 * (TvSubscribeModel.changeEpisodeFile 带 handovers / deleteLast); 交之前什么都不存. 叠在文件列表上: 按返回回上一环, 第一环按返回回到文件列表 (焦点照旧);
 * 办成了连整个资源列表一起关, 办不成回到文件列表重挑.
 * 不用问的 (本机没有这条资源的一份、那一份没下完、取的就是挑的、还有别的集取着) 直接交; 一开始那一集的那份在网盘的交出去回 NEEDS_DELETE,
 * 照旧弹「更换文件？」.
 */

/**
 * 一环问的: 第 [ofSort] 集 ([ofEpisode]) 换下来的那个文件 [displaced] (写的名字 [name], 见 tvTorrentFileNames; 片库那份搬进片库时没记路径的认不出, 为 null,
 * 这时写它多大 [size]: 本机那一份的大小, 不知道为 null) 是哪一集; 能认给的 [choices] (领域层排好: 文件名像的在前, 链里的集不在里面)
 */
@Immutable
internal data class TvFileChainAsk(
    val ofEpisode: Int,
    val ofSort: String,
    val displaced: DisplacedCopy,
    val name: String?,
    val choices: List<HandoverChoice>,
    val size: Long? = null,
)

/**
 * 正在问的一串: 第 [episodeId] 集 (第 [sort] 集) 改取 [media] 种子里的 [newFile]; [firstInLibrary] 它原来那份在片库 (认给了别人, 这一集改下挑的文件);
 * 已经认过的 [handovers] (按先后); 链里已经有主的文件 [claimed] (一开始那一集挑的与往下认出去的种子目录里的文件, 见领域层 displacedCopyOf);
 * 这一环问的 [asking]; [back] 上一环 (第一环为 null)
 */
@Immutable
internal data class TvFileChain(
    val media: Media,
    val episodeId: Int,
    val sort: String,
    val newFile: String,
    val firstInLibrary: Boolean,
    val handovers: List<EpisodeInfo>,
    val claimed: Set<String>,
    val asking: TvFileChainAsk,
    val back: TvFileChain?,
)

/**
 * 认集这一串在界面上的进行状态: 正在问的那一环 [asking] (没有为 null). 每选一行开新的一次 ([begin]): 上一次没交的询问与还在读的那一步都作废;
 * 三个入口 (直接按展开的那一行、详情里「选择」、「更换文件…」里挑) 都是新的一次. 读回来的那一步照它属于哪一次认 ([isCurrent]), 作废了的不弹、不交;
 * 一环里选了接着问下一环的照这一次的 ([current]). 详情、文件列表关掉不作废 (从详情「选择」时详情先关, 这一次照常问)
 */
@Stable
internal class TvFileChainSession {
    var asking: TvFileChain? by mutableStateOf(null)
    private var generation = 0

    /** 开新的一次, 交回它的令牌 */
    fun begin(): Int {
        generation++
        asking = null
        return generation
    }

    /** 这一次的令牌 (接着问下一环时用) */
    fun current(): Int = generation

    /** [token] 是不是还是这一次 */
    fun isCurrent(token: Int): Boolean = token == generation
}

/** 认集要读的几样 (领域层, 只读本机、不联网; 见 TvSubscribeModel) */
internal interface TvFileChainReads {
    /** 第 [episodeId] 集改取 [incoming] 时换下来、要问的那一份 ([claimed] 链里已经有主的文件); 不用问为 null */
    suspend fun displacedOf(episodeId: Int, incoming: String?, claimed: Set<String>): DisplacedCopy?

    /**
     * [displaced] 能认给的集 (去掉 [chain] 里的; [claimed] 同 [displacedOf]); 一开始那一集 [startEpisodeId] 挑了 [newFile]: 换下来的是片库里的一份、
     * 搬进片库时记下的路径就是这个文件时最前面多一项认回给它 ([HandoverChoice.backToStart])
     */
    suspend fun choicesOf(displaced: DisplacedCopy, chain: Set<Int>, claimed: Set<String>, startEpisodeId: Int, newFile: String): List<HandoverChoice>

    /** [displaced] 在种子里的全名 (片库那份照搬进片库时记下的路径; 没记的认不出, 为 null) */
    suspend fun nameOf(displaced: DisplacedCopy): String?

    /** 第 [episodeId] 集本机这条资源那一份多大 (片库那份认不出是哪个文件时照它写); 不知道为 null */
    suspend fun sizeOf(episodeId: Int): Long?
}

/** 挑了一步以后 */
internal sealed interface TvFileChainStep {
    /** 再问一环 */
    data class Ask(val chain: TvFileChain) : TvFileChainStep

    /**
     * 问完了, 整串交出去: 第 [episodeId] 集 (第 [sort] 集) 改取 [media] 的 [newFile], 换下来的依次认给 [handovers], [deleteLast] 最后换下来的删掉,
     * [lastToStart] 最后换下来的认回给第 [episodeId] 集 (片库里的一份认出就是 [newFile], 改名给它、不再下); [firstInLibrary] 一开始那一集原来那份在片库 (提示照它写)
     */
    data class Submit(
        val media: Media,
        val episodeId: Int,
        val sort: String,
        val newFile: String,
        val handovers: List<EpisodeInfo>,
        val deleteLast: Boolean,
        val firstInLibrary: Boolean,
        val lastToStart: Boolean = false,
    ) : TvFileChainStep
}

/** 第 [episodeId] 集 (第 [sort] 集) 挑了 [media] 种子里的 [newFile]: 有下好的一份被换下来就问 (第一环), 否则直接交 */
internal suspend fun tvFileChainStart(reads: TvFileChainReads, media: Media, episodeId: Int, sort: String, newFile: String): TvFileChainStep {
    val claimed = setOf(newFile)
    return when (val displaced = reads.displacedOf(episodeId, newFile, emptySet())) {
        is DisplacedCopy.InTorrent, is DisplacedCopy.InLibrary -> TvFileChainStep.Ask(
            TvFileChain(
                media, episodeId, sort, newFile,
                firstInLibrary = displaced is DisplacedCopy.InLibrary,
                handovers = emptyList(),
                claimed = claimed,
                asking = reads.askOf(episodeId, sort, displaced, setOf(episodeId), claimed, episodeId, newFile),
                back = null,
            ),
        )
        // 不用问; 网盘的那份交出去由订阅回 NEEDS_DELETE, 照旧弹「更换文件？」
        null, DisplacedCopy.CloudOnly -> TvFileChainStep.Submit(media, episodeId, sort, newFile, emptyList(), deleteLast = false, firstInLibrary = false)
    }
}

/**
 * 这一环选了 [picked] (null = 「不属于任何一集」: 最后换下来的删掉): 选的是认回给一开始那一集的那一项 ([HandoverChoice.backToStart]) 时整串交出去
 * (这一环问的那一份认回给它); 认给的那一集有这条资源下好的一份 ([HandoverChoice.asksNext]) 时接着问那一份 (改取的是这一环问的那个文件,
 * 片库那份没有路径时为 null; 这一环问的种子目录里的文件算有主了), 否则整串交出去
 */
internal suspend fun tvFileChainPick(reads: TvFileChainReads, chain: TvFileChain, picked: HandoverChoice?): TvFileChainStep {
    if (picked == null) return chain.submit(chain.handovers, deleteLast = true)
    if (picked.backToStart) return chain.submit(chain.handovers, deleteLast = false, lastToStart = true)
    val handovers = chain.handovers + picked.episode
    if (picked.asksNext) {
        val incoming = (chain.asking.displaced as? DisplacedCopy.InTorrent)?.path
        val claimed = if (incoming == null) chain.claimed else chain.claimed + incoming
        val next = reads.displacedOf(picked.episode.episodeId, incoming, claimed)
        if (next is DisplacedCopy.InTorrent || next is DisplacedCopy.InLibrary) {
            val inChain = setOf(chain.episodeId) + handovers.map { it.episodeId }
            val asking = reads.askOf(picked.episode.episodeId, picked.episode.sort.toString(), next, inChain, claimed, chain.episodeId, chain.newFile)
            return TvFileChainStep.Ask(chain.copy(handovers = handovers, claimed = claimed, asking = asking, back = chain))
        }
    }
    return chain.submit(handovers, deleteLast = false)
}

private fun TvFileChain.submit(handovers: List<EpisodeInfo>, deleteLast: Boolean, lastToStart: Boolean = false) =
    TvFileChainStep.Submit(media, episodeId, sort, newFile, handovers, deleteLast, firstInLibrary, lastToStart)

private suspend fun TvFileChainReads.askOf(
    episodeId: Int,
    sort: String,
    displaced: DisplacedCopy,
    chain: Set<Int>,
    claimed: Set<String>,
    startEpisodeId: Int,
    newFile: String,
) = TvFileChainAsk(
    episodeId, sort, displaced, nameOf(displaced), choicesOf(displaced, chain, claimed, startEpisodeId, newFile),
    size = if (displaced is DisplacedCopy.InLibrary && displaced.path == null) sizeOf(episodeId) else null,
)

/** 一环里各行的字 */
@Immutable
internal class TvFileChainTexts(
    val label: (EpisodeInfo) -> String,
    val named: String,
    val downloaded: String,
    val cloud: String,
    val inChain: String,
    val sameFile: String,
    val none: String = "",
)

/**
 * 一环的各行: 最前面「不属于任何一集」(选了最后换下来的这一份删掉, 见 [tvFileChainPickOf]; 上面那行红字说明跟着它), 接着能认给的 (领域层的先后; 认回给一开始那一集的那一项 ([HandoverChoice.backToStart]: 搬进片库时记下的路径就是它挑的文件) 排最前,
 * 标「就是所选文件」; 别的标签: 文件名像这一集、已下载 (选了接着问)、在网盘的灰掉写「已有网盘下载」),
 * 后面是链里已有的集 ([inChain], 灰掉写「已在本次更换中」; 已经作为认回的那一项列着的不再重复). 灰掉的选不了 (见 [tvFileChainPicked])
 */
internal fun tvFileChainItems(ask: TvFileChainAsk, inChain: List<EpisodeInfo>, texts: TvFileChainTexts): List<TvNativeListItem.Choice> {
    val listed = ask.choices.mapTo(HashSet()) { it.episode.episodeId }
    return listOf(TvNativeListItem.Choice(key = TV_FILE_CHAIN_NONE, label = texts.none)) + ask.choices.sortedByDescending { it.backToStart }.map { choice ->
        TvNativeListItem.Choice(
            key = tvFileChainKey(choice.episode.episodeId),
            label = texts.label(choice.episode),
            tag = when {
                choice.backToStart -> texts.sameFile
                choice.blocked -> texts.cloud
                else -> listOfNotNull(texts.named.takeIf { choice.namedLikeIt }, texts.downloaded.takeIf { choice.asksNext }).joinToString(" · ")
            },
            dim = choice.blocked,
        )
    } + inChain.filter { it.episodeId !in listed }.map { episode ->
        TvNativeListItem.Choice(key = TV_FILE_CHAIN_IN_CHAIN + episode.episodeId, label = texts.label(episode), tag = texts.inChain, dim = true)
    }
}

/** 按了 [key] 那一行选的是哪一集; 灰掉的 (在网盘、链里已有) 与「不属于任何一集」为 null (后者见 [tvFileChainPickOf]) */
internal fun tvFileChainPicked(ask: TvFileChainAsk, key: String): HandoverChoice? =
    ask.choices.firstOrNull { tvFileChainKey(it.episode.episodeId) == key }?.takeUnless { it.blocked }

/** 一环里按了 [key] 那一行: 「不属于任何一集」([TvFileChainPick.None]: 删掉这一份)、认给一集 ([TvFileChainPick.Episode])、灰掉的不理 (null) */
internal fun tvFileChainPickOf(ask: TvFileChainAsk, key: String): TvFileChainPick? =
    if (key == TV_FILE_CHAIN_NONE) TvFileChainPick.None else tvFileChainPicked(ask, key)?.let(TvFileChainPick::Episode)

/** 一环里选了什么 (见 [tvFileChainPickOf]) */
internal sealed interface TvFileChainPick {
    data object None : TvFileChainPick

    data class Episode(val choice: HandoverChoice) : TvFileChainPick
}

/** 一环一打开焦点落哪一行: 第一集那一行 (领域层的先后, 文件名像的在前; 不落最前面的「不属于任何一集」, 不预选); 没有能认给的落「不属于任何一集」 */
internal fun tvFileChainLanding(items: List<TvNativeListItem.Choice>): String? =
    items.firstOrNull { it.key != TV_FILE_CHAIN_NONE }?.key ?: items.firstOrNull()?.key

private fun tvFileChainKey(episodeId: Int) = "ep-$episodeId"
private const val TV_FILE_CHAIN_IN_CHAIN = "chain-"
internal const val TV_FILE_CHAIN_NONE = "none"

/**
 * 一环的弹窗 (叠在文件列表上, 同框): 标题「第 N 集原来的文件属于哪一集？」, 下面一行是这个文件 (文件名, 见 tvTorrentFileNames; 片库那份搬进片库时没记路径、认不出时写「片库中的文件 · 大小」, 大小照本机那一份);
 * 下面一句说明、一行红字 (选「不属于任何一集」会删掉这个文件), 接着各行 ([tvFileChainItems]): 第一行「不属于任何一集」, 后面是各集; 列表照弹窗剩下的高, 多了在里面滚.
 * 一打开落第一集那一行 ([tvFileChainLanding], 不预选、不落「不属于任何一集」).
 * 按一集交 [onPick] (灰掉的不理), 按「不属于任何一集」交 [onPick] (null); [busy] 读下一环 / 交出去时标题行转圈、按了不理. 按返回 [onBack].
 */
@Composable
internal fun TvSubscribeFileChainDialog(
    chain: TvFileChain,
    inChain: List<EpisodeInfo>,
    busy: Boolean,
    onPick: (HandoverChoice?) -> Unit,
    onBack: () -> Unit,
) {
    val ask = chain.asking
    val labels = (ask.choices.map { it.episode } + inChain).associate { it.episodeId to stringResource(Lang.tv_continue_episode, it.sort.toString(), it.displayName) }
    val texts = TvFileChainTexts(
        label = { labels[it.episodeId].orEmpty() },
        named = stringResource(Lang.tv_subscribe_file_owner_named_tag),
        downloaded = stringResource(Lang.tv_subscribe_stage_done),
        cloud = stringResource(Lang.tv_subscribe_file_owner_cloud_tag),
        inChain = stringResource(Lang.tv_subscribe_file_owner_in_chain_tag),
        sameFile = stringResource(Lang.tv_subscribe_file_owner_same_file_tag),
        none = stringResource(Lang.tv_subscribe_file_owner_none),
    )
    val items = tvFileChainItems(ask, inChain, texts)
    val file = ask.name ?: (ask.displaced as? DisplacedCopy.InLibrary)?.let {
        stringResource(Lang.tv_subscribe_file_owner_library, ask.size?.bytes?.toString().orEmpty())
    }.orEmpty()
    val content = TvNativeListPanelContent(
        header = TvNativeDialogHeader(stringResource(Lang.tv_subscribe_file_owner_title, ask.ofSort), subtitle = file, loading = busy),
        items = items,
        hint = stringResource(Lang.tv_subscribe_file_owner_hint),
        alerts = listOf(stringResource(Lang.tv_subscribe_file_owner_none_warning)),
        landing = TvNativeLanding(target = tvFileChainLanding(items), token = ask),
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            if (busy) return
            when (val pick = tvFileChainPickOf(ask, id)) {
                TvFileChainPick.None -> onPick(null)
                is TvFileChainPick.Episode -> onPick(pick.choice)
                null -> Unit
            }
        }
    }
    AniCenteredPanelDialog(onDismissRequest = onBack, title = null, maxWidth = TV_SUBSCRIBE_DIALOG_WIDE, stackSameFrame = true) {
        TvNativeListPanel(content, listener, Modifier.fillMaxHeight())
    }
}

/** 交完以后提示什么 (见 [tvFileChainToastOf]) */
internal sealed interface TvFileChainToast {
    /**
     * 办成了: 第 [sort] 集已改用所选文件 ([redownload]: 原来那份在片库、认给了别人, 改写「将下载所选文件」);
     * 换下来的认给了 [handedTo] (按集数排); [dropped] 最后换下来的删掉了
     */
    data class Done(val sort: String, val redownload: Boolean, val handedTo: List<EpisodeSort>, val dropped: Boolean) : TvFileChainToast

    /** 没办成 ([outcome]: 本机变了、在播放、片库正在移动、没存下、没删掉) */
    data class Problem(val outcome: EpisodeFileChange) : TvFileChainToast
}

/** [submit] 交出去得了 [result] 以后提示什么 (NEEDS_DELETE 不提示, 由调用方弹「更换文件？」或带删除再办一次) */
internal fun tvFileChainToastOf(result: EpisodeFileChange, submit: TvFileChainStep.Submit): TvFileChainToast = when (result) {
    EpisodeFileChange.CHANGED, EpisodeFileChange.DELIVERED -> TvFileChainToast.Done(
        sort = submit.sort,
        redownload = result == EpisodeFileChange.CHANGED && submit.firstInLibrary && submit.handovers.isNotEmpty(),
        handedTo = submit.handovers.map { it.sort }.sortedBy { it.number ?: Float.MAX_VALUE },
        dropped = submit.deleteLast,
    )

    else -> TvFileChainToast.Problem(result)
}

internal suspend fun tvFileChainToastText(toast: TvFileChainToast): String = when (toast) {
    is TvFileChainToast.Done -> {
        var text = getStringOffMain(if (toast.redownload) Lang.tv_subscribe_toast_file_redownload else Lang.tv_subscribe_toast_file_changed, toast.sort)
        if (toast.handedTo.isNotEmpty()) {
            val episodes = tvEpisodeRuns(toast.handedTo, getStringOffMain(Lang.list_separator))
            text = tvJoinedToast(text, getStringOffMain(Lang.tv_subscribe_toast_file_handed_over, episodes))
        }
        if (toast.dropped) text = tvJoinedToast(text, getStringOffMain(Lang.tv_subscribe_toast_file_dropped))
        text
    }

    is TvFileChainToast.Problem -> when (toast.outcome) {
        EpisodeFileChange.STALE -> getStringOffMain(Lang.tv_subscribe_toast_file_stale)
        EpisodeFileChange.PLAYING -> getStringOffMain(Lang.tv_subscribe_toast_file_playing)
        EpisodeFileChange.LIBRARY_MOVING -> getStringOffMain(Lang.tv_subscribe_toast_file_library_moving)
        EpisodeFileChange.NOT_DELETED -> tvDeleteFailedText(1)
        else -> getStringOffMain(Lang.tv_subscribe_review_toast_failed)
    }
}
