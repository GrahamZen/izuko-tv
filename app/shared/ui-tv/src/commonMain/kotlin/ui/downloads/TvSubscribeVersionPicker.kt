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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.emptyFlow
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.view.VersionDraft
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import me.him188.ani.app.domain.subscription.view.VersionInUse
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_subscribe_version_local_desc
import me.him188.ani.app.ui.lang.tv_subscribe_version_local_row
import me.him188.ani.app.ui.lang.tv_subscribe_versions_current_tag
import me.him188.ani.app.ui.lang.tv_subscribe_versions_faster_tag
import me.him188.ani.app.ui.lang.tv_subscribe_versions_former
import me.him188.ani.app.ui.lang.tv_subscribe_version_miss
import me.him188.ani.app.ui.lang.tv_subscribe_version_desc_download
import me.him188.ani.app.ui.lang.tv_subscribe_version_desc_download_notify
import me.him188.ani.app.ui.lang.tv_subscribe_version_desc_follow
import me.him188.ani.app.ui.lang.tv_subscribe_sentence_pair
import me.him188.ani.app.ui.lang.tv_subscribe_version_desc_aired
import me.him188.ani.app.ui.lang.tv_subscribe_version_desc_aired_auto
import me.him188.ani.app.ui.lang.tv_subscribe_version_local_row_count
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * 版本列表打开时的版本: 是哪一种 [choice] (自动 / 指定的那个), 此刻用的那一路 [picked] (还没有为 null); [draft] = 这是弹窗里还没保存的
 * (确认弹窗「指定版本」), 版本列表照它标当前版本; 不是的照订阅记录 (读模型自己读).
 */
@Immutable
internal data class TvVersionCurrent(val choice: VersionChoice, val picked: PickedVersion?, val draft: Boolean = false) {
    /** 交给读模型的弹窗里没保存的那一份 (照另一套偏好分满足 / 不满足时带上 [preferences]); 不是弹窗里的为 null */
    fun versionDraft(preferences: SelectionPreferences? = null): VersionDraft? = if (!draft) null else
        VersionDraft(picked?.let { VersionInUse(it, if (choice is VersionChoice.Pinned) VersionMode.PINNED else VersionMode.AUTO) }, preferences)
}

/**
 * 给一部作品 ([subjectId], 名字 [title]) 定版本 (产品设计「版本」): 订阅详情的「版本」、下载管理开的都是它 ([TvSubscribeVersionListDialog], 标题 [heading]).
 * - 最前面一行「自动（照版本偏好）」(写一句意思), 名字后面接照偏好此刻会挑哪个 ([tvSubscribeAutoPickLabel]; 照偏好挑, 不偏向本机那一路), 此刻是自动时铺浅底;
 *   选了交给 [onAuto].
 * - 本机有这部下好的正片、正在用的不是本机那一路时, 第二行「本机已下载 · 那一路的名字」([tvSubscribeLocalLead], 读模型给的 [TvSubscribeVersionChoices.local]):
 *   选了就是指定它, 同指定列表里的一行. 默认照旧是自动; 列表里同一路照常在原来的位置, 不另标.
 * - 下面是列出来的版本 (查询中心的结果经选源服务分的版本, 读模型分好组, 见 [TvSubscribeModel.versionsOf]): 此刻用的那一路排最前、标「当前版本」,
 *   比它出得快的标「更新更快」(调度照它的判法算好, 只在连载中标), 上次取消订阅前订的标「上次使用」.
 *   选了一个交给 [onPick] (指定它); 已经指定的就是它时交 null (不用改). 换了版本时没下完的改从新版本下、下好的留着 (引擎的规则, 这里不挑集).
 * - 一打开先画读模型手上存着的那一份 ([rememberTvSubscribeVersions]), 过期了或没列过才在后台重列; 一次打开只收一条 (见 TvSubscribeVersionsState.kt).
 * - 几部一部一页时给 [pager] (标题下的翻页圆点、左右到头换部, 见 [TvSubscribeVersionListDialog]).
 * - 照哪一套版本偏好 (上面写的偏好、「自动」会挑哪个、满足与否): 给了 [kind] 照它 (确认弹窗里切了下载 / 不下载还没保存时, 同弹窗「版本」那一颗),
 *   没给照这部作品此刻用的那一套.
 */
@Composable
internal fun TvSubscribeVersionPicker(
    subjectId: Int,
    title: String,
    current: TvVersionCurrent,
    model: TvSubscribeModel,
    heading: String,
    onPick: (VersionChoice.Pinned?) -> Unit,
    onAuto: () -> Unit,
    onDismiss: () -> Unit,
    onEditPrefs: () -> Unit,
    hint: String? = null,
    pager: TvSubscribeVersionPager? = null,
    kind: VersionPreferenceKind? = null,
) {
    // 这一部照的那一套 (已完结的照已完结那套; 给了 kind 照它): 一打开照手上的画, 之后跟着变
    val prefs = key(subjectId, kind) {
        remember { model.mediaPrefsFor(subjectId, kind) }.collectAsState(remember { model.mediaPrefsNow(subjectId, kind) }).value
    }
    // 弹窗里没保存的照给的那一套分满足 / 不满足: 那一套与列表接在同一条流里 (见 tvSubscribeVersionsFlow), 一打开先画存着的旧行;
    // 跟着那一套的内容变: 从这里开偏好弹窗改了再回来, 分组照新的
    val draft = current.versionDraft()
    val versions = rememberTvSubscribeVersions(model, subjectId, draft = draft, extra = kind) {
        tvSubscribeVersionsFlow(current, kind?.let(model::selectionPreferencesFlow)) { model.versionsOf(subjectId, draft = it) }
    }
    val choices = versions.choices
    val texts = rememberTvSubscribeVersionTexts()
    val currentTag = stringResource(Lang.tv_subscribe_versions_current_tag)
    val formerTag = stringResource(Lang.tv_subscribe_versions_former)
    val fasterTag = stringResource(Lang.tv_subscribe_versions_faster_tag)
    // 选「自动」照偏好此刻会挑哪个: 照这一部用的那一套 (给了 kind 照它; 照已经读出来的订阅当场认), 在存着的版本里算 (不联网)
    val autoKind = kind ?: rememberTvSubscribePrefsTab(model, subjectId)?.kind
    // 一打开照上一次挑好的写 (见 TvSubscribeModel.versionPreviewNow), 没有的先只写「自动」, 算好了接上
    val preview = key(subjectId, autoKind) {
        remember { autoKind?.let { model.versionPreview(subjectId, it) } ?: emptyFlow() }
            .collectAsState(remember { autoKind?.let { model.versionPreviewNow(subjectId, it) } ?: VersionPreviewState.Pending }).value
    }
    // 这一部照「播出后」通知、不在后台选版本 (见 TvSubscribed.airedOnly): 「自动」那一行不写会挑哪个, 说明写不在后台选; 别的行接「不提醒更新延迟」
    val airedOnly = model.snapshot.collectAsState().value?.of(subjectId)?.airedOnly == true
    val autoLabel = if (airedOnly) texts.auto else tvSubscribeAutoPickLabel(texts.auto, preview, stringResource(Lang.tv_subscribe_version_miss)) { tvSubscribeShortVersionLabel(it.label, listOf(title)) }
    val download = autoKind?.let { it == VersionPreferenceKind.DOWNLOAD }
    val lateNotifyOnly = model.config.collectAsState().value?.lateAction == LateAction.NOTIFY
    val autoDesc = if (airedOnly) stringResource(Lang.tv_subscribe_version_desc_aired_auto) else tvSubscribeVersionDesc(texts.autoDesc, download, lateNotifyOnly = lateNotifyOnly)
    // 写下了几集: 下了一集与下齐了选法不同
    val localRow = versions.localEpisodes.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.tv_subscribe_version_local_row_count, it, it) }
        ?: stringResource(Lang.tv_subscribe_version_local_row)
    val localDesc = tvSubscribeVersionDesc(stringResource(Lang.tv_subscribe_version_local_desc), download, airedOnly, lateNotifyOnly)

    TvSubscribeVersionListDialog(
        title = heading,
        subtitle = title,
        versions = versions,
        choices = choices,
        prefs = prefs ?: TvSubscribeMediaPrefs(),
        subjectId = subjectId,
        model = model,
        onPick = { version ->
            when {
                version === choices.current && current.choice is VersionChoice.Pinned -> onPick(null)
                // 列表里写的「通常在电视播出后多久更新」一起记下: 调度照它算这个版本什么时候算晚了
                // 从「已排除」里选的: 顺着它取时不再照排除规则筛
                else -> onPick(tvSubscribePinnedChoiceOf(version))
            }
        },
        onDismiss = onDismiss,
        titles = listOf(title),
        hint = hint,
        onEditPrefs = onEditPrefs,
        tagOf = {
            when {
                it === choices.current -> currentTag
                // 这次没刷新的: 标「未刷新」(列表里的默认标签), 不标照旧数据算的上次使用、更新更快
                it.notRefreshed -> ""
                it.former -> formerTag
                it.faster && !choices.currentMissing && it in choices.matched -> fasterTag
                else -> ""
            }
        },
        leading = listOfNotNull(
            TvSubscribeVersionLead(
                "auto", autoLabel, autoDesc, highlighted = current.choice !is VersionChoice.Pinned,
                onClick = onAuto,
            ),
            tvSubscribeLocalLead(choices.local, localRow, localDesc, listOf(title), tvSubscribePinGuard(subjectId, model)) { onPick(tvSubscribePinnedChoiceOf(it)) },
        ),
        pager = pager,
        // 选了就是指定: 不能指定的 (不是这部、别的季、开播前很早就发了) 不选, 提示为什么
        pins = true,
    )
}

/**
 * 版本列表顶上第二行: 本机那一路 [local] (见 [TvSubscribeVersionChoices.local]; 没有为 null, 不出这一行), 名字「[row] · 那一路的名字 (去掉番名 [titles])」,
 * 说明 [desc]; 选了交给 [onPick] (指定它). 正在用的不会是它 (那时读模型不给), 不铺浅底.
 */
internal fun tvSubscribeLocalLead(
    local: TvSubscribeVersion?,
    row: String,
    desc: String,
    titles: List<String>,
    guard: TvSubscribePinGuard,
    onPick: (TvSubscribeVersion) -> Unit,
): TvSubscribeVersionLead? = local?.let {
    TvSubscribeVersionLead(TV_SUBSCRIBE_VERSION_LOCAL_LEAD, row + " · " + tvSubscribeShortVersionLabel(it.label, titles), desc) {
        guard.pick(it, onPick)
    }
}

/** 版本列表顶上「本机已下载」那一行的键 */
internal const val TV_SUBSCRIBE_VERSION_LOCAL_LEAD = "local"

/**
 * 版本的说明 ([base]: 「按当前偏好选择版本。」「使用你指定的版本。」) 后面照下不下接一句: 开着自动下载 ([download] 为 true) 接
 * 「某集更新延迟或下载失败时，会尝试为该集查找其他版本。」(「当前版本断更时」选了「只通知」([lateNotifyOnly]) 时接「更新延迟时会通知你；下载失败时，会尝试为该集查找其他版本。」), 不下载接「更新延迟时会通知你。」(这一部照「播出后」通知、不判断更 ([aired],
 * 见 TvSubscribed.airedOnly) 时接「按播出时间通知，不提醒更新延迟。」); 不知道下不下只写 [base].
 */
@Composable
internal fun tvSubscribeVersionDesc(base: String, download: Boolean?, aired: Boolean = false, lateNotifyOnly: Boolean = false): String {
    val followUp = when (download) {
        true -> stringResource(if (lateNotifyOnly) Lang.tv_subscribe_version_desc_download_notify else Lang.tv_subscribe_version_desc_download)
        false -> stringResource(if (aired) Lang.tv_subscribe_version_desc_aired else Lang.tv_subscribe_version_desc_follow)
        null -> return base
    }
    return stringResource(Lang.tv_subscribe_sentence_pair, base, followUp)
}

/**
 * 版本列表最上面「自动」那一行的名字: [auto] 后面接照偏好此刻会挑哪个 ([preview] 算好了、挑得出: 那一路的名字 [name]; 挑不出: [none]「暂无符合偏好的版本」);
 * 还在算、这一集没有能挑的只写 [auto].
 */
internal fun tvSubscribeAutoPickLabel(auto: String, preview: VersionPreviewState, none: String, name: (PickedVersion) -> String): String {
    val ready = preview as? VersionPreviewState.Ready ?: return auto
    return auto + " · " + (ready.preview.picked?.let(name) ?: none)
}
