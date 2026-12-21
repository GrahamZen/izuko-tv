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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.Flow
import me.him188.ani.app.domain.media.cache.engine.TorrentFilesState
import me.him188.ani.app.domain.media.cache.engine.TorrentVideoFile
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipRole
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGlassTab
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNote
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.media_selector_item_cache_not_ready
import me.him188.ani.app.ui.lang.media_selector_item_episode_mismatch
import me.him188.ani.app.ui.lang.media_selector_item_excluded_alliance
import me.him188.ani.app.ui.lang.media_selector_item_excluded_title
import me.him188.ani.app.ui.lang.media_selector_item_no_subtitle
import me.him188.ani.app.ui.lang.media_selector_item_published_before_airing
import me.him188.ani.app.ui.lang.media_selector_item_season_mismatch
import me.him188.ani.app.ui.lang.media_selector_item_single_episode_resource
import me.him188.ani.app.ui.lang.media_selector_item_subject_title_mismatch
import me.him188.ani.app.ui.lang.media_selector_item_unsupported_playback
import me.him188.ani.app.ui.lang.media_selector_item_volume_episodes_unknown
import me.him188.ani.app.ui.lang.tv_subscribe_episode
import me.him188.ani.app.ui.lang.tv_subscribe_kind_needs_login
import me.him188.ani.app.ui.lang.tv_subscribe_kind_unreachable_all
import me.him188.ani.app.ui.lang.tv_subscribe_kind_unreachable_some
import me.him188.ani.app.ui.lang.tv_subscribe_version_below
import me.him188.ani.app.ui.lang.tv_subscribe_version_outside_prefs
import me.him188.ani.app.ui.lang.tv_subscribe_version_tag_not_refreshed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_not_pinnable
import me.him188.ani.app.ui.lang.tv_subscribe_versions_by_pref
import me.him188.ani.app.ui.lang.tv_subscribe_versions_current_missing
import me.him188.ani.app.ui.lang.tv_subscribe_versions_edit_prefs
import me.him188.ani.app.ui.lang.tv_subscribe_works_chip
import me.him188.ani.utils.platform.currentTimeMillis
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** J1.4：普通行、详情和本机快捷行都在选中时核对行本身和整部清单，未列过的版本照行判断。 */
internal class TvSubscribePinGuard(
    private val whole: (String) -> Boolean?,
    private val onBlocked: () -> Unit,
) {
    fun pick(version: TvSubscribeVersion, onPick: (TvSubscribeVersion) -> Unit) {
        if (!version.pinnable || whole(version.key) == false) onBlocked() else onPick(version)
    }
}

@Composable
internal fun tvSubscribePinGuard(subjectId: Int, model: TvSubscribeModel): TvSubscribePinGuard {
    val toaster = LocalToaster.current
    val message = stringResource(Lang.tv_subscribe_toast_not_pinnable)
    return TvSubscribePinGuard({ model.pinnable(subjectId, it) }) { toaster.toast(message) }
}

/**
 * 版本列表弹窗, 订阅时「我来挑」、订阅详情的换版本、一集选一条下载都用它. 内容是原生的列表框 ([TvNativeListPanel]): 这里取数据、拼好字交过去,
 * 按了哪一行由 id 认回来.
 *
 * - 标题行: 标题 [title], 底下一行 [subtitle] 接列到哪了 (在列时前面转圈); 给了 [onEditPrefs] 时右边写按什么偏好排与「更改版本偏好」.
 * - 一打开就占满弹窗的最大高度 (版本是一个个源查完一批批进来的, 跟着内容长的话弹窗一直在变高), 列表撑满剩下的.
 * - 内容自上而下: [hint] (一句说明)、[leading] (不定版本的订法之类, 放在签上面, 哪一类都看得到)、类别签 (只列有版本的类别, 偏好里的类别在前、
 *   偏好以外的在后, 不止一类时才出; 写有几个; 焦点到哪就换到哪; 偏好以外那几类的版本照样列出、不折叠, 标「不在版本偏好里」)、一类源查不成时的说明 (几个源连不上, 提醒色; 见 [tvSubscribeUnreachableKinds]: 选着的那一类与没有签的那几类)、
 *   选着那一类的版本 (在线那一类一个源一行、一条线路一颗胶囊)、不满足偏好的折成一行、已排除的一行开关、列完了一个都没有时写没有
 *   (见 [tvSubscribeVersionListRows]).
 * - 名字下面那一行 [underOf]: 单集资源列表写标题里认出的集数 (见 TvSubscribeTitleEpisodes.kt), 别的用法不写.
 * - 单集资源列表的 BT 资源 (见 TvSubscribeEpisodeFiles.kt): 已经知道文件列表的 ([knownFiles]) 对得上这一集的文件不止一个时每个一行; 长按的详情里取种子写匹配的文件
 *   ([filesOf]), 「更换文件…」开这条资源的文件列表 (叠在详情上, 「选择文件 · 第 [fileSort] 集」), 挑了交 [onPickFile] (连同这条资源这一集本机缓存的是哪个文件);
 *   挑了不关. 下一步 ([fileLayer], 认集连环) 叠在最上面, 三个入口 (直接按的展开的那一行、详情里「选择」、文件列表里挑) 都是: 返回回到发起的那一层那一行,
 *   办完由调用方连整个列表一起关 (每选一行是新的一次, 上一次没交的由调用方作废, 见 TvFileChainSession).
 * - 选着哪一类: 用户在签上换过的照换的; 没换过的落在现在用的那个版本所在的类别, 没有时照偏好的先后第一个有版本的 (版本陆续进来,
 *   那一类先有版本时先落别的类, 有了再换过去; 用户换过签就不再跟).
 * - 按确定选一个 ([onPick]); 长按开详情 ([TvSubscribeVersionDetailsDialog], [folderEpisodes] 照传), 详情里「选择」同按确定.
 * - 落点: 此刻用的那一行 (签上面铺浅底的那一行, 如自动时的「自动」; 不然是现在订的那个版本), 没列着时第一个能选的那一行 (有 [leading] 是它的第一行,
 *   否则第一个版本; 还没有满足偏好的版本时是「不满足偏好」那一行); 指定了一个版本而清单还在读、在列时先落第一行 (签上面的「自动」), 挂着等那个版本列出来;
 *   列表还空着时先落选着的签 (没有签落「更改版本偏好」), 挂着等版本进来再落; 用户按了键就作废. 换类别不挪焦点 (焦点留在签上). 点开不满足偏好的、已排除的落到展开的第一行.
 * - 按键: 列表上下只在能选的行里走 (跳过节标题; 到一行几颗胶囊落横着最近的那颗), 按住只在列表里走、到头停住; 第一行按上到选着的签,
 *   签上按上到签上面的最后一行, 再按上到「更改版本偏好」; 一行几颗胶囊里左右在胶囊间走, 到头 (一行一项的就是本身) 按左右到左右相邻的签
 *   (停一下列表就换). 见 tvNativeChooseMove.
 * - 几部一部一页时给 [pager] (「暂时没有版本」的「选择版本…」): 列表下面正中一排翻页圆点 (只指示, 不能选中), 标题行右边「更改版本偏好 ›」
 *   后面一颗「N 部作品 ›」开这几部的列表; 左右键在一排里到头再按换部, 触屏点哪个点换到哪一部. 换了一部落第一行 (在「N 部作品 ›」上换的还落它),
 *   从这几部的列表回来落「N 部作品 ›」.
 * - 叠在它上面的 (长按开的版本详情) 画在它的面板里: 与它同宽同位置、它被压暗 (见 AniPanelStack.kt).
 */
@Composable
internal fun TvSubscribeVersionListDialog(
    title: String,
    subtitle: String,
    versions: TvSubscribeVersions,
    choices: TvSubscribeVersionChoices,
    prefs: TvSubscribeMediaPrefs,
    subjectId: Int,
    model: TvSubscribeModel,
    onPick: (TvSubscribeVersion) -> Unit,
    onDismiss: () -> Unit,
    titles: List<String> = emptyList(),
    hint: String? = null,
    onEditPrefs: (() -> Unit)? = null,
    tagOf: (TvSubscribeVersion) -> String = { "" },
    folderEpisodes: Boolean = true,
    leading: List<TvSubscribeVersionLead> = emptyList(),
    pager: TvSubscribeVersionPager? = null,
    pins: Boolean = false,
    episode: Boolean = false,
    underOf: (TvSubscribeVersion) -> String = { "" },
    knownFiles: Map<String, TorrentFilesState.Listed> = emptyMap(),
    filesOf: ((TvSubscribeVersion) -> Flow<TorrentFilesState>?)? = null,
    onPickFile: ((TvSubscribeVersion, TorrentVideoFile, String?) -> Unit)? = null,
    fileSort: String = "",
    fileLayer: @Composable () -> Unit = {},
) {
    val texts = rememberTvSubscribeVersionListTexts()
    val guard = tvSubscribePinGuard(subjectId, model)
    val pick = { version: TvSubscribeVersion -> if (pins) guard.pick(version, onPick) else onPick(version) }
    val heroTexts = rememberTvSubscribeHeroTexts()
    val byPref = stringResource(Lang.tv_subscribe_versions_by_pref, tvSubscribeRuleSummary(prefs, heroTexts))
    val editPrefs = stringResource(Lang.tv_subscribe_versions_edit_prefs)
    val worksLabel = pager?.let { pluralStringResource(Res.plurals.tv_subscribe_works_chip, it.dots.count, it.dots.count) }.orEmpty()
    val unreachableAll = tvCountText(Res.plurals.tv_subscribe_kind_unreachable_all, "%1\$s", "%2\$d")
    val unreachableSome = stringResource(Lang.tv_subscribe_kind_unreachable_some, "%1\$s", "%2\$d", "%3\$d")
    val needsLogin = tvCountText(Res.plurals.tv_subscribe_kind_needs_login, "%1\$s", "%2\$d")
    // 偏好以外那几类的版本 (选源服务分的, 见 TvSubscribeVersion.otherKind): 调用方没给标签的标「不在版本偏好里」
    val outsideTag = stringResource(Lang.tv_subscribe_version_outside_prefs)
    // 这次没答上来的站上一次的结果: 调用方没给标签的标「未刷新」
    val notRefreshedTag = stringResource(Lang.tv_subscribe_version_tag_not_refreshed)
    val tag = { version: TvSubscribeVersion ->
        tagOf(version).ifEmpty {
            when {
                version.notRefreshed -> notRefreshedTag
                version.otherKind -> outsideTag
                else -> ""
            }
        }
    }
    // 类别签: 只列有版本的类别 (照偏好的先后); 用户换过的照换的, 没换过的落现在用的那个版本所在的类别 (见函数注释)
    var kind by remember(subjectId) { mutableStateOf<SourceCategory?>(null) }
    val kinds = remember(choices, prefs) { tvSubscribeKindCounts(choices.all, prefs.kinds).filter { it.second > 0 } }
    val shownKind = tvSubscribeVersionListKind(kinds.map { it.first }, picked = kind, current = choices.current?.kind)
    val shown = remember(choices, shownKind) { choices.ofKind(shownKind) }
    // 一类源全连不上之类 (见 tvSubscribeUnreachableKinds): 选着的那一类与没有签的那几类写
    val unreachable = remember(versions, choices, prefs, shownKind) {
        tvSubscribeUnreachableKinds(versions, choices.all, prefs.kinds).filter { (k, _, _) -> k == shownKind || kinds.none { it.first == k } }
    }
    var showBelow by remember(subjectId) { mutableStateOf(false) }
    var showExcluded by remember(subjectId) { mutableStateOf(false) }
    // 落点: 打开时落第一行; 点开折起来的落展开的第一行 (换一次令牌落一次)
    var landingAt by remember(subjectId) { mutableStateOf(TvVersionListLanding.FIRST) }
    var landingSeq by remember(subjectId) { mutableIntStateOf(0) }
    // 长按一个版本开的详情
    var detailsOf by remember(subjectId) { mutableStateOf<TvSubscribeVersion?>(null) }
    // 详情里按了「更换文件…」: 那个版本与它种子里的文件 (叠在详情上)
    var filesFor by remember(subjectId) { mutableStateOf<Pair<TvSubscribeVersion, TorrentFilesState.Listed>?>(null) }
    // 焦点在「N 部作品 ›」上 (在它上面换了一部还落它; 从这几部的列表回来一打开就落它)
    var onWorks by remember { mutableStateOf(pager?.landOnList == true) }

    // 一个版本都没有、上面已经说了查不成时, 不再写没有版本
    val emptyNote = shown.isEmpty && !versions.listing && unreachable.isEmpty()
    val unlistedTexts = rememberTvSubscribeUnlistedTexts()
    val rows = tvSubscribeVersionListRows(
        shown, leading, showBelow, showExcluded, versions.listing, versions.notAired, emptyNote, titles, texts, tag,
        unanswered = versions.unanswered,
        episode = episode,
        unlistedNote = versions.unlisted?.let(unlistedTexts::get),
        underOf = underOf,
        knownFiles = knownFiles,
    )
    // 现在用的不是签上面那几行 (指定了一个版本) 而清单还在读、在列: 现在用的那一行还没列出来, 落点挂着等它
    val waitingForCurrent = rows.current == null && versions.listing && leading.none { it.highlighted }
    val tabs = if (kinds.size < 2) emptyList() else {
        kinds.map { (k, count) -> TvNativeGlassTab(tvSubscribeKindTabId(k), texts.kindLabels[k].orEmpty(), detail = count.toString()) }
    }
    val selectedTab = shownKind?.let(::tvSubscribeKindTabId)?.takeIf { tabs.isNotEmpty() }
    val content = TvNativeListPanelContent(
        header = TvNativeDialogHeader(
            title = title,
            subtitle = listOf(subtitle, tvSubscribeListingText(versions, texts.versions, currentTimeMillis())).filter { it.isNotEmpty() }.joinToString(" · "),
            loading = versions.listing,
            trailing = listOfNotNull(
                TvNativeNote(TV_VERSION_LIST_PREFS_NOTE, byPref).takeIf { onEditPrefs != null },
                TvNativeChip(TV_VERSION_LIST_EDIT_PREFS, editPrefs, role = TvNativeChipRole.OPENS).takeIf { onEditPrefs != null },
                pager?.let { TvNativeChip(TV_VERSION_LIST_WORKS, worksLabel, role = TvNativeChipRole.OPENS) },
            ),
        ),
        items = rows.items,
        hint = hint,
        pinned = rows.pinned,
        tabs = tabs,
        selectedTab = selectedTab,
        alerts = unreachable.map { (k, total, failed) ->
            // 查不成的都是要登录网盘的: 写要登录, 不写「未能完成搜索」
            val login = versions.needsLoginOf(k)
            if (login > 0 && login >= failed) tvFill(needsLogin.of(login), texts.kindLabels[k].orEmpty(), login)
            else if (failed >= total) tvFill(unreachableAll.of(total), texts.kindLabels[k].orEmpty(), total)
            else tvFill(unreachableSome, texts.kindLabels[k].orEmpty(), total, failed)
        },
        landing = TvNativeLanding(
            target = when {
                pager != null && onWorks -> TV_VERSION_LIST_WORKS
                landingAt == TvVersionListLanding.FIRST -> rows.current ?: TV_VERSION_LIST_CURRENT_PENDING.takeIf { waitingForCurrent } ?: rows.first
                landingAt == TvVersionListLanding.BELOW -> rows.firstBelow
                else -> rows.firstExcluded
            },
            // 等现在用的那一行列出来时先落第一行 (签上面的「自动」那一行一打开就在)
            fallback = listOfNotNull(rows.first, selectedTab, TV_VERSION_LIST_EDIT_PREFS.takeIf { onEditPrefs != null }),
            token = subjectId to landingSeq,
        ),
        dots = pager?.dots,
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            when (id) {
                TV_VERSION_LIST_WORKS -> pager?.onList?.invoke()
                TV_VERSION_LIST_EDIT_PREFS -> onEditPrefs?.invoke()
                TV_VERSION_LIST_MORE_KEY -> {
                    showBelow = true
                    landingAt = TvVersionListLanding.BELOW
                    landingSeq++
                }

                TV_VERSION_LIST_EXCLUDED_KEY -> {
                    showExcluded = !showExcluded
                    if (showExcluded) {
                        landingAt = TvVersionListLanding.EXCLUDED
                        landingSeq++
                    }
                }

                else -> {
                    leading.firstOrNull { tvSubscribeVersionLeadKey(it.key) == id }?.let { return it.onClick() }
                    rows.versions[id]?.let(pick)
                }
            }
        }

        override fun onLongClick(id: String) {
            rows.versions[id]?.let { detailsOf = it }
        }

        override fun onTabSelected(id: String) {
            kind = kinds.firstOrNull { tvSubscribeKindTabId(it.first) == id }?.first
        }

        override fun onPage(id: String, index: Int) {
            pager?.takeIf { id == it.dots.id }?.onPage(index)
        }

        override fun onFocused(id: String?) {
            onWorks = pager != null && id == TV_VERSION_LIST_WORKS
        }
    }

    // 叠在版本列表上的: 长按开的版本详情、文件列表, 最上面是调用方给的认集那一层 (都在列表的面板里开, 同框)
    val layers = @Composable {
        detailsOf?.let { version ->
            val missing = { v: TvSubscribeVersion -> v === shown.current && shown.currentMissing }
            TvSubscribeVersionDetailsDialog(
                rows.listed,
                version, subjectId, model,
                onPick = { picked ->
                    detailsOf = null
                    pick(picked)
                },
                onDismiss = { detailsOf = null },
                folderEpisodes = folderEpisodes,
                note = { if (missing(it)) texts.currentMissing else "" },
                filesOf = filesOf,
                onChangeFile = onPickFile?.let { { v, listed -> filesFor = v to listed } },
            )
        }
        filesFor?.let { (version, listed) ->
            TvSubscribeEpisodeFilesDialog(
                listed, fileSort,
                // 挑了不关: 后面还有一步 (认集) 时叠在它上面, 返回回到它、焦点照旧; 办完由调用方连整个列表一起关
                onPick = { file -> onPickFile?.invoke(version, file, listed.cachedPath) },
                onDismiss = { filesFor = null },
            )
        }
        // 认集那一层: 从文件列表挑的、直接按展开的那一行的都叠在最上面, 返回回到发起的那一层那一行
        fileLayer()
    }
    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        // 标题行在原生内容里 (右边的「更改版本偏好」同列表一起走焦点)
        title = null,
        maxWidth = TV_SUBSCRIBE_DIALOG_WIDE,
        stackSameFrame = true,
    ) {
        TvNativeListPanel(content, listener, Modifier.fillMaxHeight(), onStep = pager?.onStep)
        layers()
    }
}

/** 版本列表这一次的落点落到哪: 第一个能选的那一行、展开的第一个不满足偏好的、展开的第一个已排除的 */
private enum class TvVersionListLanding { FIRST, BELOW, EXCLUDED }

/** 「更改版本偏好」与它左边那一句的 id */
private const val TV_VERSION_LIST_EDIT_PREFS = "edit-prefs"

/** 落点要等现在用的那一行列出来时给的目标 (列表里没有这一项: 先落后备、挂着, 等它换成那一行的键) */
private const val TV_VERSION_LIST_CURRENT_PENDING = "current-pending"

/** 几部一部一页时标题行右边「N 部作品 ›」的 id */
private const val TV_VERSION_LIST_WORKS = "version-list-works"
private const val TV_VERSION_LIST_PREFS_NOTE = "prefs-note"

/** 类别签的 id */
private fun tvSubscribeKindTabId(kind: SourceCategory): String = "kind-${kind.name}"

/**
 * 版本列表选着哪一类 (有版本的类别 [kinds], 照偏好的先后): 用户在签上换过的 [picked] 还在就是它; 不然是现在用的那个版本的类别 [current]
 * (它有版本时); 再不然是第一类. 一个版本都没有为 null.
 */
internal fun tvSubscribeVersionListKind(kinds: List<SourceCategory>, picked: SourceCategory?, current: SourceCategory?): SourceCategory? =
    picked?.takeIf { it in kinds } ?: current?.takeIf { it in kinds } ?: kinds.firstOrNull()

/** 版本列表各行要的字 (见 [TvSubscribeVersionListTexts]) */
@Composable
private fun rememberTvSubscribeVersionListTexts(): TvSubscribeVersionListTexts {
    val versions = rememberTvSubscribeVersionTexts()
    val kindLabels = rememberTvSubscribeKindLabels()
    val below = stringResource(Lang.tv_subscribe_version_below)
    val currentMissing = stringResource(Lang.tv_subscribe_versions_current_missing)
    val titleMismatch = stringResource(Lang.media_selector_item_subject_title_mismatch)
    val seasonMismatch = stringResource(Lang.media_selector_item_season_mismatch)
    val beforeAiring = stringResource(Lang.media_selector_item_published_before_airing)
    val alliance = stringResource(Lang.media_selector_item_excluded_alliance)
    val excludedTitle = stringResource(Lang.media_selector_item_excluded_title)
    val noSubtitle = stringResource(Lang.media_selector_item_no_subtitle)
    val singleEpisode = stringResource(Lang.media_selector_item_single_episode_resource)
    val unsupported = stringResource(Lang.media_selector_item_unsupported_playback)
    val episodeMismatch = stringResource(Lang.media_selector_item_episode_mismatch)
    val cacheNotReady = stringResource(Lang.media_selector_item_cache_not_ready)
    val volumeEpisodes = stringResource(Lang.media_selector_item_volume_episodes_unknown)
    val episode = stringResource(Lang.tv_subscribe_episode, "%1\$s")
    val exclusion = remember(titleMismatch, seasonMismatch, beforeAiring, alliance, excludedTitle, noSubtitle, singleEpisode, unsupported, episodeMismatch, cacheNotReady, volumeEpisodes) {
        TvSubscribeExclusionTexts(
            titleMismatch, seasonMismatch, beforeAiring, alliance, excludedTitle, noSubtitle, singleEpisode, unsupported, episodeMismatch, cacheNotReady, volumeEpisodes,
        )
    }
    return remember(versions, kindLabels, below, currentMissing, exclusion, episode) {
        TvSubscribeVersionListTexts(
            versions = versions,
            kindLabels = kindLabels,
            belowTag = below,
            currentMissing = currentMissing,
            // 排除的版本右边写的原因, 同开播时选源面板的「已排除」
            exclusion = { reason -> tvSubscribeExclusionText(reason, exclusion) },
            episode = episode,
        )
    }
}
