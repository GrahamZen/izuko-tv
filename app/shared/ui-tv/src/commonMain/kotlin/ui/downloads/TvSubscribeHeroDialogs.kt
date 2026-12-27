/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.ui.exploration.TvEpisodeIntroDialog
import me.him188.ani.app.ui.foundation.dialogs.AniDialogSwitch
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_DIALOG_TRAILING_INSET
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_source_detail_status
import me.him188.ani.app.ui.lang.tv_subscribe_action_play
import me.him188.ani.app.ui.lang.tv_subscribe_dl_other_version_only
import me.him188.ani.app.ui.lang.tv_subscribe_change
import me.him188.ani.app.ui.lang.tv_subscribe_choose_version
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_apply_hint
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_download_follow
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_this_show_download
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_this_show_playback
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_changed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_download_version
import me.him188.ani.app.ui.lang.tv_subscribe_toast_download_version_all
import me.him188.ani.app.ui.subject.episode.tv.source.TvDetailsButton
import me.him188.ani.app.ui.subject.episode.tv.source.TvDetailsDialog
import me.him188.ani.app.ui.subject.episode.tv.source.TvSourceDetailField
import me.him188.ani.app.ui.subject.episode.tv.source.rememberTvSourceStrings
import me.him188.ani.app.ui.subject.episode.tv.source.mediaFields
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

/** hero 态按钮与列表打开的弹窗 */
internal sealed interface TvSubscribeHeroDialog {
    /** 换版本 (还没定版本时是选版本), 选了当场换; 按返回回 [back] (null = 回 hero) */
    data class Versions(val back: TvSubscribeHeroDialog? = null) : TvSubscribeHeroDialog

    /** 这一集选一条下, 或换一条 (详情里的「更换资源…」) */
    data class EpisodeVersions(val episodeId: Int, val back: TvSubscribeHeroDialog? = null) : TvSubscribeHeroDialog

    /** 出了问题的那一集「更改版本」(通知里): 有这一集的版本列表, 选了一个就整部换成它 */
    data class EpisodeVersionChange(val episodeId: Int, val back: TvSubscribeHeroDialog? = null) : TvSubscribeHeroDialog

    /** 版本偏好; 关掉回到 [back] (从换版本里点「版本偏好」来的), null = 回 hero */
    data class Prefs(val back: TvSubscribeHeroDialog?) : TvSubscribeHeroDialog

    /**
     * 一集的详情 (剧集列表上长按、下载弹窗里长按一集); 关掉回 [back] (从下载弹窗来的回到它, null = 回 hero).
     * [landing] = 打开时焦点落哪一格 ([TvDetailsButton.key]): 从它开的子弹窗 (更换资源、删除确认) 回来时是开它的那一格, 新打开为 null (见 [tvEpisodeDetailsLanding])
     */
    data class EpisodeDetails(val episodeId: Int, val back: TvSubscribeHeroDialog? = null, val landing: String? = null) : TvSubscribeHeroDialog

    /** 一集的介绍 (还没播出的集按确定, 见 [TvEpisodeIntroDialog]) */
    data class EpisodeIntro(val episodeId: Int) : TvSubscribeHeroDialog

    /** 删掉一集的缓存前问一下 (从详情里来, 取消回详情; 详情的 [back] 跟着带过去) */
    data class DeleteEpisode(val episodeId: Int, val back: TvSubscribeHeroDialog? = null) : TvSubscribeHeroDialog

    /** 「下载」弹窗 ([TvSubscribeDownloadsDialog]); 它的筛选、勾选记在 [state] 里, 长按一集看详情再回来都还在 */
    data class Downloads(val state: TvDownloadsState = TvDownloadsState()) : TvSubscribeHeroDialog
}

/**
 * 一串弹窗从 [closing] 那一层整个关掉时焦点回到哪一集那一行: 这一串是在剧集列表上那一行开的 (最底下一层是一集的详情或介绍) 时, 回到 [closing] 办的那一集
 * (详情里上下换过集的是换到的那一集); 从按钮开的 (下载弹窗、版本) 与别的为 null, 照平常回到开它的地方
 */
internal fun tvSubscribeDialogReturnEpisode(closing: TvSubscribeHeroDialog?): Int? {
    val root = generateSequence(closing) { it.backLayer }.lastOrNull() ?: return null
    if (root !is TvSubscribeHeroDialog.EpisodeDetails && root !is TvSubscribeHeroDialog.EpisodeIntro) return null
    return closing?.layerEpisode ?: root.layerEpisode
}

/** 关掉回到的上一层 (见各类的 back); 没有为 null */
private val TvSubscribeHeroDialog.backLayer: TvSubscribeHeroDialog?
    get() = when (this) {
        is TvSubscribeHeroDialog.Versions -> back
        is TvSubscribeHeroDialog.EpisodeVersions -> back
        is TvSubscribeHeroDialog.EpisodeVersionChange -> back
        is TvSubscribeHeroDialog.Prefs -> back
        is TvSubscribeHeroDialog.EpisodeDetails -> back
        is TvSubscribeHeroDialog.DeleteEpisode -> back
        is TvSubscribeHeroDialog.EpisodeIntro, is TvSubscribeHeroDialog.Downloads -> null
    }

/** 这一层办的是哪一集; 不是一集的为 null */
private val TvSubscribeHeroDialog.layerEpisode: Int?
    get() = when (this) {
        is TvSubscribeHeroDialog.EpisodeVersions -> episodeId
        is TvSubscribeHeroDialog.EpisodeVersionChange -> episodeId
        is TvSubscribeHeroDialog.EpisodeDetails -> episodeId
        is TvSubscribeHeroDialog.EpisodeIntro -> episodeId
        is TvSubscribeHeroDialog.DeleteEpisode -> episodeId
        is TvSubscribeHeroDialog.Versions, is TvSubscribeHeroDialog.Prefs, is TvSubscribeHeroDialog.Downloads -> null
    }

/**
 * 版本列表列的版本, 读模型分好的几组 (见 [TvSubscribeVersions.choices]、`versionChoicesOf`): [current] = 正在用的那一路
 * (排最前; 这次没列到时是照订阅记的那一路补的一条, [currentMissing]), [matched] = 其余满足偏好的与偏好以外的类别的 (照列表的先后),
 * [below] = 其余不满足的, 折在最后; [excluded] = 已排除的 ([TvSubscribeVersion.excludedBy]), 收在「已排除」里;
 * [local] = 本机那一路 (整部的列表、本机有这部下好的正片、正在用的不是它时; 见 VersionListView.local): 版本列表顶上第二行, 不跟类别签走、不算进 [all],
 * 同一路照常还在列表里原来的位置.
 */
internal class TvSubscribeVersionChoices(
    val current: TvSubscribeVersion?,
    val matched: List<TvSubscribeVersion>,
    val below: List<TvSubscribeVersion>,
    val currentMissing: Boolean = false,
    val excluded: List<TvSubscribeVersion> = emptyList(),
    val local: TvSubscribeVersion? = null,
) {
    val isEmpty: Boolean get() = current == null && matched.isEmpty() && below.isEmpty()

    /** 全部 (现在订的、满足偏好的、折起来的; 已排除的不算): 类别筛选数各类有几个用 */
    val all: List<TvSubscribeVersion> get() = listOfNotNull(current) + matched + below

    /** 只留 [kind] 这一类 (类别筛选); null = 全部 */
    fun ofKind(kind: SourceCategory?): TvSubscribeVersionChoices =
        if (kind == null) this else TvSubscribeVersionChoices(
            current?.takeIf { it.kind == kind }, matched.filter { it.kind == kind }, below.filter { it.kind == kind }, currentMissing,
            excluded.filter { it.kind == kind }, local,
        )
}

/**
 * 版本列表按类别分的几节: 现在订的与满足偏好的, 同一类的放一节. 偏好排序头一条就是类别的先后, 所以各节照偏好的类别先后排;
 * 现在订的那一类排最前, 现在订的在那一节最前.
 */
internal fun tvSubscribeVersionSections(choices: TvSubscribeVersionChoices): List<Pair<SourceCategory, List<TvSubscribeVersion>>> =
    (listOfNotNull(choices.current) + choices.matched).groupBy { it.kind }.toList()

/**
 * 版本那行底下的一句: 类别 (分节里不写, 给空) · 到第几集 (不知道不写) · 每集多大 ([episodeSizeBytes]: 合集照集数均摊, 同引擎判每集大得出格的那个数; 不知道不写) ·
 * 比电视早晚 (只在 [tvSubscribeVersionTimingShown] 时写).
 */
internal fun tvSubscribeVersionDetail(version: TvSubscribeVersion, texts: TvSubscribeVersionTexts, kindLabel: String): String =
    tvSubscribeVersionDetailLines(version, texts, kindLabel).filter { it.isNotEmpty() }.joinToString(" · ")

/**
 * 同 [tvSubscribeVersionDetail] 的几样, 分成上下两行 (版本列表单行排法的右边一栏, 见 TvNativeListItem.Choice.aside): 上一行 类别 · 到第几集,
 * 下一行 每集多大 · 比电视早晚; 下一行没有时只一行.
 */
internal fun tvSubscribeVersionAside(version: TvSubscribeVersion, texts: TvSubscribeVersionTexts, kindLabel: String): String =
    tvSubscribeVersionDetailLines(version, texts, kindLabel).filter { it.isNotEmpty() }.joinToString("\n")

/** 版本小字的两段: 类别 · 到第几集, 每集多大 · 比电视早晚 (没有的那段为空) */
private fun tvSubscribeVersionDetailLines(version: TvSubscribeVersion, texts: TvSubscribeVersionTexts, kindLabel: String): List<String> = listOf(
    // 不知道列到第几集 (latestSort 为空) 时这一段不写
    listOfNotNull(kindLabel.ifEmpty { null }, version.latestSort.ifEmpty { null }?.let { tvFill(texts.upTo, it) }).joinToString(" · "),
    listOfNotNull(
        version.episodeSizeBytes?.let { tvFill(texts.size, it.bytes.toString()) },
        version.delayHours?.takeIf { tvSubscribeVersionTimingShown(version) }?.let { tvSubscribeVersionTiming(it, texts).ifEmpty { null } },
    ).joinToString(" · "),
)

/**
 * 版本那行写不写「通常在电视播出后 N 天更新」: 列到的那一条是单集发布 (不是合集 [batch]: 合集的发布时刻是打包的时刻)、知道比电视早晚、
 * 而且在 [TV_SUBSCRIBE_TIMING_WINDOW_HOURS] 以内 (再早再晚的多半是完结很久以后才出的存档, 「通常…更新」没意义). 指定版本时记的晚到照旧用
 * [TvSubscribeVersion.delayHours] (见 [tvSubscribeVersionLagMillis]), 不看这里.
 */
internal fun tvSubscribeVersionTimingShown(version: TvSubscribeVersion): Boolean {
    val hours = version.delayHours ?: return false
    return !version.batch && abs(hours) <= TV_SUBSCRIBE_TIMING_WINDOW_HOURS
}

/** 「通常在电视播出后…更新」只写这么多小时以内的 (两周) */
private const val TV_SUBSCRIBE_TIMING_WINDOW_HOURS = 14 * 24.0

/**
 * hero 里开着的弹窗 ([dialog]; [onDialogChange] 换一个或关掉). 改订阅的动作在 [scope] (页面的) 里跑: 弹窗一关就离开组合, 自己的协程会被取消.
 * 一集的详情与单集选版本用 [episodes] (这部番列表用的数据, 还没读出来为 null) 与 [episodeOrder] (列表里各集的先后, 详情里上下键照它换),
 * 播放交给 [onPlay]. [downloads] = 这个档开着这部的自动下载 (换版本弹窗照它分两种, 见 [TvSubscribeChangeVersionDialog]).
 */
@Composable
internal fun TvSubscribeHeroDialogs(
    dialog: TvSubscribeHeroDialog?,
    onDialogChange: (TvSubscribeHeroDialog?) -> Unit,
    subjectId: Int,
    title: String,
    subscription: SubscribedSubject,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    downloads: Boolean,
    episodes: TvSubscribeHeroInput?,
    episodeOrder: List<Int>,
    onPlay: (episodeId: Int) -> Unit,
) {
    val window = @Composable { shown: TvSubscribeHeroDialog? ->
        TvSubscribeHeroDialogWindow(shown, onDialogChange, subjectId, title, subscription, model, scope, downloads, episodes, episodeOrder, onPlay)
    }
    // 下载管理与它开的版本列表、「更改版本」的版本列表各是一个窗口: 换的时候经 AniDialogSwitch 两边都不播动画、不空一下
    if (dialog is TvSubscribeHeroDialog.Downloads || dialog is TvSubscribeHeroDialog.Versions && dialog.back is TvSubscribeHeroDialog.Downloads ||
        dialog is TvSubscribeHeroDialog.EpisodeVersionChange
    ) {
        AniDialogSwitch(dialog) { shown -> window(shown) }
    } else {
        window(dialog)
    }
}

/** hero 里开着的那一个弹窗 [dialog] 的窗口 (见 [TvSubscribeHeroDialogs]) */
@Composable
private fun TvSubscribeHeroDialogWindow(
    dialog: TvSubscribeHeroDialog?,
    onDialogChange: (TvSubscribeHeroDialog?) -> Unit,
    subjectId: Int,
    title: String,
    subscription: SubscribedSubject,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    downloads: Boolean,
    episodes: TvSubscribeHeroInput?,
    episodeOrder: List<Int>,
    onPlay: (episodeId: Int) -> Unit,
) {
    when (dialog) {
        null -> Unit
        is TvSubscribeHeroDialog.Versions -> TvSubscribeChangeVersionDialog(subjectId, title, subscription, downloads, dialog, model, scope, onDialogChange)
        is TvSubscribeHeroDialog.EpisodeVersions -> if (episodes != null) {
            TvSubscribeEpisodeVersionsDialog(subjectId, title, subscription, dialog, dialog.episodeId, dialog.back, episodes, model, scope, onDialogChange)
        }

        is TvSubscribeHeroDialog.EpisodeVersionChange -> if (episodes != null) {
            TvSubscribeEpisodeVersionsDialog(subjectId, title, subscription, dialog, dialog.episodeId, dialog.back, episodes, model, scope, onDialogChange)
        }

        is TvSubscribeHeroDialog.Prefs -> TvSubscribeEditPrefsDialog(subjectId, model, scope, onDismiss = { onDialogChange(dialog.back) })
        is TvSubscribeHeroDialog.EpisodeDetails -> if (episodes != null) {
            // 从下载弹窗长按进来的: 上下键照下载弹窗里列的先后 (按集号、照筛选), 回去时焦点落在详情里最后看的那一集
            val downloads = dialog.back as? TvSubscribeHeroDialog.Downloads
            val order = downloads?.let { tvDownloadsOrder(episodes, it.state) } ?: episodeOrder
            if (downloads != null) SideEffect { downloads.state.landing = dialog.episodeId }
            TvSubscribeEpisodeDetailsDialog(dialog.episodeId, dialog.back, dialog.landing, order, episodes, subjectId, model, scope, onDialogChange, onPlay)
        }

        // 介绍卡上不放「查看详情」: 订阅详情上就有「详情」那一颗
        is TvSubscribeHeroDialog.EpisodeIntro -> episodes?.info?.let { info ->
            TvEpisodeIntroDialog(info, dialog.episodeId, scope, onOpenDetails = null, onDismiss = { onDialogChange(null) })
        }

        // 集号先看引擎记的, 没有 (没有自动下载的、订阅以前播出的) 照本地条目
        is TvSubscribeHeroDialog.DeleteEpisode -> TvSubscribeDeleteEpisodeDialog(
            dialog.episodeId, dialog.back, episodes?.let { tvSubscribeEpisodeSort(it, dialog.episodeId) }.orEmpty(), subjectId, model, scope, onDialogChange,
        )

        is TvSubscribeHeroDialog.Downloads -> if (episodes != null) {
            TvSubscribeDownloadsDialog(dialog, episodes, subjectId, title, model, scope, onDialogChange)
        }
    }
}

/** 弹窗标题: 大字一行, 底下一行小字 (番名或说明, [loading] 时前面转圈), 右边可以再放点东西 (换版本的偏好). */
@Composable
internal fun TvSubscribeDialogTitle(title: String, subtitle: String, loading: Boolean = false, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title)
            if (subtitle.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (loading) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tvSubscribeMutedColor(),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        // 右缘与下面的内容 (各行、主操作) 对齐: 内容比标题左右各缩进一截 (见 TV_SUBSCRIBE_DIALOG_PADDING)
        Box(Modifier.padding(end = TV_SUBSCRIBE_TITLE_TRAILING_INSET)) { trailing() }
    }
}

/** 标题右边那一排往里收多少: 同内容的左右内边距, 胶囊的右缘与内容的右缘齐 */
private val TV_SUBSCRIBE_TITLE_TRAILING_INSET = TV_NATIVE_DIALOG_TRAILING_INSET

@Composable
internal fun TvSubscribeMutedText(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier,
        style = MaterialTheme.typography.bodyMedium,
        color = tvSubscribeMutedColor(),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 在版本列表里定了版本的提示 ([TvSubscribeChangeVersionDialog]; 占位符是版本名): 换版本 ([change]) 写改成了哪个; 原来没定版本的写定了哪个 ——
 * 这个档在自动下载的 ([autoDownload]) 接一句之后照它下.
 */
internal fun tvSubscribeVersionSetToast(change: Boolean, autoDownload: Boolean): StringResource = when {
    change -> Lang.tv_subscribe_toast_changed
    autoDownload -> Lang.tv_subscribe_toast_download_version
    else -> Lang.tv_subscribe_toast_download_version_all
}

/**
 * 订阅详情的「订阅版本」: 换版本 (还没定版本时是选版本), 见 [TvSubscribeVersionPicker]. 选了当场生效, 弹提示.
 * 版本整机一份、跟下不下载无关 ([TvSubscribeModel.setVersion]): 选一个版本就是指定它; 选最上面「自动」改回自动, 自动挑的那一路不动.
 * 用的那一路换了时, 版本列表里挑的改用新版本的集一起交给引擎 (没挑过照引擎的默认).
 */
@Composable
private fun TvSubscribeChangeVersionDialog(
    subjectId: Int,
    title: String,
    subscription: SubscribedSubject,
    downloads: Boolean,
    dialog: TvSubscribeHeroDialog.Versions,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onDialogChange: (TvSubscribeHeroDialog?) -> Unit,
) {
    val toaster = LocalToaster.current
    val version = subscription.version
    val change = version.decided
    val current = version.tvSubscribeChoice()
    // 选了就关掉, 回到开它的那一个 (下载管理开的回下载管理)
    val close = { onDialogChange(dialog.back) }
    TvSubscribeVersionPicker(
        subjectId, title,
        TvVersionCurrent(current, version.inUse),
        model,
        heading = stringResource(if (change) Lang.tv_subscribe_change else Lang.tv_subscribe_choose_version),
        hint = tvSubscribeVersionsHintText(subscription),
        onPick = { picked ->
            // 选的就是已经指定的 (null): 不用改, 直接关. 整机一份: 所有用户都照它
            if (picked == null) close()
            else scope.launch {
                // 存上了才关; 没存上 (写不进、这一部已经不订了) 停在版本列表, 照实说
                if (model.setVersion(subjectId, picked)) {
                    close()
                    toaster.toast(getStringOffMain(tvSubscribeVersionSetToast(version.mode == VersionMode.PINNED, downloads), picked.label))
                } else {
                    toaster.toast(getStringOffMain(Lang.tv_subscribe_review_toast_failed))
                }
            }
        },
        onAuto = {
            // 同「暂时没有版本」通知里的 (见 tvSubscribeAutoAgain): 已经是自动的 (有版本、还没有版本、查完没有) 照此刻的偏好重挑, 先关掉再说结果;
            // 指定的改回自动, 存上了才关, 没存上停在版本列表
            val pinned = current is VersionChoice.Pinned
            if (!pinned) close()
            scope.launch {
                val done = tvSubscribeAutoAgain(subjectId, title, pinned, model)
                if (pinned && done.saved) close()
                toaster.toast(done.message)
            }
        },
        onDismiss = { onDialogChange(dialog.back) },
        onEditPrefs = { onDialogChange(TvSubscribeHeroDialog.Prefs(back = dialog)) },
    )
}

/**
 * 改了当场存的版本偏好 ([TvSubscribeVersionPrefsDialog]): 版本列表里的「更改版本偏好」(换版本、单集选资源)、通知里的「更改版本偏好」([subjectId] = 那部番,
 * 停在它那一套、底下写它有几个版本满足), 设置里的「版本偏好」([subjectId] = null, 停在播放). 两套各改各的: 类别与分辨率稍等一下再存 (连着按几下只存一次),
 * 别的当场存; 关掉时还没来得及存的当场存上. 下载那栏没改过时写跟着播放那套、BT、网盘在前, 改过的有「恢复默认」.
 * 给了 [workKind] 时那部番算照这一套 (确认弹窗里切了下载 / 不下载还没保存时), 停在它那一栏.
 */
@Composable
internal fun TvSubscribeEditPrefsDialog(
    subjectId: Int?,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
    workKind: VersionPreferenceKind? = null,
) {
    val config by model.config.collectAsState()
    val playback by model.mediaPrefs.collectAsState()
    val download by model.downloadPrefs.collectAsState()
    // 这部作品此刻用的那一套 (给了 workKind 照它, 不然照已经读出来的订阅当场认; 底下「符合 N 个」只在这一套的签上写: 数的是照它列的版本)
    val subjectTab = subjectId?.let { rememberTvSubscribePrefsTab(model, it) }
    val saved = config ?: return
    val workTab = workKind?.let(::tvSubscribePrefsTabOf) ?: subjectTab
    // 停在哪一栏: 用户换过的照换的; 没换过的从一部作品打开的停在它那一套 (订阅读出来之前先不画), 不然播放
    var tab by remember(subjectId, workKind) { mutableStateOf<TvSubscribePrefsTab?>(null) }
    val shownTab = tab ?: workTab ?: (if (subjectId == null) TvSubscribePrefsTab.PLAYBACK else null) ?: return
    val stored = when (shownTab) {
        TvSubscribePrefsTab.PLAYBACK -> playback
        TvSubscribePrefsTab.DOWNLOAD -> download?.media
    } ?: return
    // 弹窗里各套改的类别、最低分辨率与字幕语言 (没改的套不在里面, 照存着的); 别的几项照存着的, 开着的时候在 Web 控制台里改了关键字, 这里跟着它
    var edited by remember { mutableStateOf(mapOf<TvSubscribePrefsTab, TvSubscribeMediaPrefs>()) }
    val shown = edited[shownTab]?.let { stored.copy(kinds = it.kinds, minHeight = it.minHeight, customResolutions = it.customResolutions, subtitles = it.subtitles) } ?: stored
    TvSubscribeMediaPrefsAutosave(model, edited)
    val dismiss = {
        val pending = edited
        if (pending.isNotEmpty()) scope.launch { for ((t, media) in pending) tvSubscribeSaveMediaPrefs(model, t, media) }
        onDismiss()
    }
    // 「更多选源偏好」: 关掉弹窗, 开设置的「观看偏好」(订阅流程那一层有主界面的导航时)
    val navigator = LocalTvSubscribeFlow.current?.navigator
    val moreSources = navigator?.let {
        {
            dismiss()
            it.navigateSettings(TV_SUBSCRIBE_MORE_SOURCES_TAB)
        }
    }
    // 下载那栏: 没改过时跟着播放那套、BT、网盘在前; 改过的「恢复默认」
    val downloadCustom = download?.custom == true
    val follow = stringResource(Lang.tv_subscribe_prefs_download_follow)
    // 底下那一句: 从一部作品打开、看着它此刻用的那一套时写它有几个版本满足、哪一套 (在列时前面转圈; 照存着的偏好列的), 都接改了自动保存
    val applyHint = stringResource(Lang.tv_subscribe_prefs_apply_hint)
    var status = applyHint
    var listing = false
    if (subjectId != null) {
        // 一打开照读模型手上存着的那一份数 (见 rememberTvSubscribeVersions); 手上什么都没有时只转圈, 不写「0 个」
        val versions = rememberTvSubscribeVersions(model, subjectId) { model.versionsOf(subjectId) }
        if (workTab == shownTab) {
            val counts = if (shownTab == TvSubscribePrefsTab.DOWNLOAD) Lang.tv_subscribe_prefs_this_show_download else Lang.tv_subscribe_prefs_this_show_playback
            tvSubscribePrefsCountsOf(versions)?.let { (preferred, others) -> status = stringResource(counts, preferred, others) + " · " + applyHint }
            listing = versions.listing
        }
    }
    TvSubscribeVersionPrefsDialog(
        prefs = tvSubscribePrefsOf(saved, shown),
        tab = shownTab,
        onTab = { tab = it },
        onChange = { next ->
            if (next.media != shown) edited = edited + (shownTab to next.media)
            scope.launch {
                if (next.maxActiveDownloads != saved.maxActiveDownloads) model.setMaxActiveDownloads(next.maxActiveDownloads)
                if (next.downloadWatched != saved.downloadWatched) model.setDownloadWatched(next.downloadWatched)
            }
        },
        onDismiss = dismiss,
        downloadFollow = follow.takeIf { !downloadCustom },
        onResetDownload = if (downloadCustom) {
            {
                // 弹窗里还没存的下载那栏的改动作废, 又跟着播放那套
                edited = edited - TvSubscribePrefsTab.DOWNLOAD
                scope.launch { model.resetDownloadPrefs() }
            }
        } else {
            null
        },
        status = status,
        statusLoading = listing,
        onMoreSources = moreSources,
    )
}

/**
 * 一集的详情 (剧集列表上长按; 同播放器选源面板里条目的详情, 见 [TvDetailsDialog]): 标题是下的那条资源 (没有资源的写第几集), 底下第几集 · 集标题;
 * 到了哪一步 (订的版本那个站这会儿不让查的, 下面多一行为什么、几点继续) 与资源的各项. 底下按钮从左到右: 播放 (本机有的、已播出的), 后面是「下」的那几颗
 * (更换资源…、最右那一格的删除下载 / 取消下载 / 下载; 挂载位置 4, 见 [tvSubscribeDownloadEpisodeButtons]).
 * 打开时焦点落第一颗不是删除的 (红色的「删除下载」不当默认); 从它开的子弹窗 (更换资源、删除确认) 回来落回开它的那一格 ([landing], 见 [tvEpisodeDetailsLanding]).
 * 最右那一格按了弹窗不关, 跟着换字、照三种字里最长的留宽.
 * 上下键换上一集 / 下一集 (照列表里的先后, [order]; 首尾循环, 按住接着换、到头停住, 见 [tvCarouselTarget]), 焦点留在同一格.
 * 关掉回 [back] (从下载弹窗长按进来的回到它).
 */
@Composable
private fun TvSubscribeEpisodeDetailsDialog(
    episodeId: Int,
    back: TvSubscribeHeroDialog?,
    landing: String?,
    order: List<Int>,
    input: TvSubscribeHeroInput,
    subjectId: Int,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onDialogChange: (TvSubscribeHeroDialog?) -> Unit,
    onPlay: (episodeId: Int) -> Unit,
) {
    val texts = rememberTvSubscribeHeroTexts()
    val sourceStrings = rememberTvSourceStrings()
    val statusLabel = stringResource(Lang.tv_source_detail_status)
    val playLabel = stringResource(Lang.tv_subscribe_action_play)
    // 这一集到了哪一步同列表里它那一行 ([tvSubscribeEpisodeStatus])
    val episode = remember(input, episodeId) { tvSubscribeEpisodes(input).firstOrNull { it.id == episodeId } } ?: return
    val status = tvSubscribeEpisodeStatus(input, episode, texts)
    // 本机有一份 (删了、取消了而下载那边还在办的已经不列)
    val local = episode.copy != null
    // 下的那条资源: 本机那份记着的 (缓存管理器里的那一份, 卡住、没下成的也在)
    val media = episode.copy?.media
    val episodeLabel = tvFill(texts.episode, episode.sort)
    val shownStatus = if (status.kind == TvEpisodeRowKind.DONE && episode.state?.otherVersionOnly == true &&
        episode.state.unplugged != true && episode.copy?.unreadable != true
    ) stringResource(Lang.tv_subscribe_dl_other_version_only) else status.text
    val fields = buildList {
        // 到了哪一步; 还有一整句要说的 (为什么等着、几点继续) 接在下面一行, 这一项就单独占一行
        if (shownStatus.isNotEmpty()) {
            add(TvSourceDetailField(statusLabel, if (status.note.isEmpty()) shownStatus else shownStatus + "\n" + status.note, short = status.note.isEmpty()))
        }
        media?.let { addAll(mediaFields(it, sourceStrings, emptyList())) }
    }
    // 更换资源… / 选择资源…、下载 / 取消下载 / 删除下载: 「下」的那一份 (挂载位置 4, 见 TvSubscribeDownloadEpisodeActions.kt);
    // 开资源列表那一颗照手上有没有一份写 (同资源列表的标题)
    val downloadButtons = tvSubscribeDownloadEpisodeButtons(
        episode, status, back, subjectId, model, scope, onDialogChange, holding = tvSubscribeHeldMedia(input, episodeId).isNotEmpty(),
    )
    val buttons = buildList {
        // 本机有的 (卡住、没下成的手上那份也算)、已经播出的与资源早出而能看了的能播
        if (local || tvSubscribeEpisodePlays(status.kind, episode, tvSubscribeEarlyIds(input))) {
            add(
                TvDetailsButton(playLabel, key = TV_EPISODE_DETAIL_PLAY) {
                    onDialogChange(null)
                    onPlay(episodeId)
                },
            )
        }
        addAll(downloadButtons)
    }
    val index = order.indexOf(episodeId)
    TvDetailsDialog(
        title = media?.originalTitle ?: episodeLabel,
        subtitle = listOfNotNull(episodeLabel, episode.name.ifBlank { null }).joinToString(" · "),
        badges = emptyList(),
        fields = fields,
        // 下不成的原因写在「到了哪一步」那一项底下 (见 tvSubscribeEpisodeStatus)
        note = "",
        buttons = buttons,
        position = "${index + 1} / ${order.size}",
        onNavigate = { delta, held ->
            tvCarouselTarget(index, order.size, delta, held)?.let { onDialogChange(TvSubscribeHeroDialog.EpisodeDetails(order[it], back)) }
        },
        onDismiss = { onDialogChange(back) },
        landingKey = tvEpisodeDetailsLanding(buttons, landing),
    )
}

/** 一集的详情里「播放」那一格 ([TvDetailsButton.key]): 上下键换一集时焦点留在同一格 (下载那几格见 TvSubscribeDownloadEpisodeActions.kt) */
internal const val TV_EPISODE_DETAIL_PLAY = "play"

/**
 * 一集的详情打开时焦点落哪一格 ([TvDetailsButton.key]): 从子弹窗回来的落回开它的那一格 ([requested], 那一格还在时); 新打开 (或那一格没了)
 * 落第一颗不是删除的 (红色的「删除下载」不当默认), 只有删除那一颗时落它. 没有按钮为 null.
 */
internal fun tvEpisodeDetailsLanding(buttons: List<TvDetailsButton>, requested: String?): String? =
    buttons.firstOrNull { it.key == requested }?.key
        ?: buttons.firstOrNull { !it.danger }?.key
        ?: buttons.lastOrNull()?.key

