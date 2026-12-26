/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.domain.tvremote.TvFrontAction
import me.him188.ani.app.domain.tvremote.TvRemoteNotice
import me.him188.ani.app.domain.tvremote.TvRemoteNoticeAction
import me.him188.ani.app.domain.tvremote.TvRemoteNotices
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.downloads.TvSubscribeNoticeSources
import me.him188.ani.app.ui.foundation.AniSelectionContainer
import me.him188.ani.app.ui.foundation.NsfwPolicy
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.notification_title
import me.him188.ani.app.ui.lang.touch_phone_details_play_on_tv
import me.him188.ani.app.ui.lang.touch_tv_notice_open_console
import me.him188.ani.app.ui.lang.touch_tv_notice_open_on_tv
import me.him188.ani.app.ui.lang.touch_tv_notices_all
import me.him188.ani.app.ui.notice.LocalTvNoticeOverlayHost
import me.him188.ani.app.ui.notice.TouchPhoneNoticeBlocks
import me.him188.ani.app.ui.notice.TouchPhoneNoticeChip
import me.him188.ani.app.ui.notice.TouchPhoneNoticeRow
import me.him188.ani.app.ui.notice.TvNoticeBlock
import me.him188.ani.app.ui.notice.TvNoticeCategory
import me.him188.ani.app.ui.notice.TvNoticeChip
import me.him188.ani.app.ui.notice.TvNoticeColumnItem
import me.him188.ani.app.ui.notice.TvNoticeCoverImage
import me.him188.ani.app.ui.notice.TvNoticeEpisodeIntro
import me.him188.ani.app.ui.notice.TvNoticeOverlayHost
import me.him188.ani.app.ui.notice.TvNoticeParagraph
import me.him188.ani.app.ui.notice.TvNoticeQr
import me.him188.ani.app.ui.notice.TvNoticeTone
import me.him188.ani.app.ui.notice.TvNotices
import me.him188.ani.app.ui.notice.TvUpdateNotice
import me.him188.ani.app.ui.notice.noticeTimeText
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/*
 * 「电视」面板 (见 TouchPhoneTvPage) 里电视的通知 (数据见 [TvRemoteNotices], 规则见 docs/contributing/code/notices.md「配对的手机与平板」):
 * 面板第一页列最近几条, 「全部通知」翻到整份列表, 点一条翻到它的说明. 行、签与正文同应用自己的通知页.
 */

/** 电视上的一条通知排成应用通知列表里的一行; 类别认不出时照种类找, 都没有按公告画 */
internal fun TvRemoteNotice.toColumnItem(categories: Map<TvNoticeCategory, String>, nsfw: NsfwPolicy): TvNoticeColumnItem {
    val category = category()
    val label = categories[category].orEmpty()
    return TvNoticeColumnItem(
        key = key,
        icon = category.icon,
        iconLabel = label,
        title = title,
        atMillis = atMillis.takeIf { it > 0 },
        summary = summary,
        fresh = !read,
        chips = listOf(TvNoticeChip(label)),
        subject = subject,
        blocks = blocks(),
        cover = coverImage(nsfw),
        tint = category.tint,
    )
}

/** [key] 这一条点了直接去的控制台页 ([TvRemoteNotice.opensConsole]), 去之前算读过; null = 翻到它的说明 */
internal fun TvRemoteNotices.consolePageOf(key: String): String? =
    items.value?.firstOrNull { it.key == key }?.takeIf { it.opensConsole }?.consoleHref?.also { markRead(key) }

internal fun TvRemoteNotice.category(): TvNoticeCategory =
    TvNoticeCategory.entries.firstOrNull { it.name == category } ?: TvNotices.kindOf(kind)?.category ?: TvNoticeCategory.Announcement

/** 封面: 用写全的地址 (应用自己的图片加载认得它, 国内也取得到), 没有才用电视转发的; 电视与这台设备有一边设了打码就打码 */
internal fun TvRemoteNotice.coverImage(nsfw: NsfwPolicy): TvNoticeCoverImage? {
    val url = covers.firstOrNull { "/api/img?" !in it } ?: covers.firstOrNull() ?: return null
    return TvNoticeCoverImage(url, obscure = blurCover || coverSubjectId?.let(nsfw::obscuresOwned) == true)
}

/** 说明: 旧版电视不给正文, 写摘要; 外部链接画成在浏览器里打开的按钮 */
private fun TvRemoteNotice.blocks(): List<TvNoticeBlock> = buildList {
    body.forEach { p ->
        add(TvNoticeParagraph(p.text, p.title, p.bullet, tone = TvNoticeTone.entries.firstOrNull { it.name == p.tone } ?: TvNoticeTone.Normal))
    }
    if (body.isEmpty()) summary?.let { add(TvNoticeParagraph(it)) }
    link?.let { add(TvNoticeQr(url = it.url, caption = it.text, openOnTouch = true)) }
}

@Composable
private fun rememberTvNoticeRows(notices: TvRemoteNotices): List<TvNoticeColumnItem> {
    val items by notices.items.collectAsStateWithLifecycle()
    val categories = TvNoticeCategory.entries.associateWith { stringResource(it.label) }
    val nsfw = rememberNsfwPolicy()
    return remember(items, categories, nsfw.snapshot) { items.orEmpty().map { it.toColumnItem(categories, nsfw) } }
}

/** 面板第一页里的一段: 最近 [RECENT] 条, 还有更多时底下一行「全部通知」. 一条都没有时整段不画. 列出来就算看过 (按钮上的数字没了). */
@Composable
internal fun TouchTvNoticesSection(onOpen: (key: String) -> Unit, onAll: () -> Unit) {
    val notices = remember { GlobalKoin.get<TvRemoteNotices>() }
    val rows = rememberTvNoticeRows(notices)
    LaunchedEffect(rows) { notices.markSeen() }
    if (rows.isEmpty()) return
    SectionLabel(stringResource(Lang.notification_title))
    Group {
        val more = rows.size > RECENT
        TouchTvNoticeRows(rows.take(RECENT), lastDivider = more, onOpen)
        if (more) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onAll).padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Lang.touch_tv_notices_all), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(rows.size.toString(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 「全部通知」那一页 */
@Composable
internal fun TouchTvNoticeList(onOpen: (key: String) -> Unit) {
    val notices = remember { GlobalKoin.get<TvRemoteNotices>() }
    val rows = rememberTvNoticeRows(notices)
    LaunchedEffect(rows) { notices.markSeen() }
    Group { TouchTvNoticeRows(rows, lastDivider = false, onOpen) }
}

@Composable
private fun TouchTvNoticeRows(rows: List<TvNoticeColumnItem>, lastDivider: Boolean, onOpen: (key: String) -> Unit) {
    val now = remember(rows) { Clock.System.now().toEpochMilliseconds() }
    rows.forEachIndexed { index, row ->
        key(row.key) {
            TouchPhoneNoticeRow(
                row,
                now = now,
                divider = lastDivider || index != rows.lastIndex,
                onClick = { onOpen(row.key) },
                onMarkRead = null,
                background = MaterialTheme.colorScheme.surfaceContainer,
            )
        }
    }
}

/**
 * 一条的说明: 签与时间、标题、是哪一个、正文, 与处理它的按钮. 打开就算读过.
 * - 电视上那几个操作里能在这台设备上做的 ([TvRemoteNoticeAction.how]), 先后同电视: 播放与详情页就在这台设备上打开 ([onNavigate]; 开着「播放到电视」时播在电视上,
 *   写「在电视上播放」), 单集介绍弹应用自己的那张 (这台设备上没订阅这一部时没有, 不列), 当场做完的由电视做, 做好翻回去 ([onDone]);
 * - 控制台里有这一页的「在 Web 控制台中处理」([onConsole]);
 * - 还有只能在电视上做的「在电视上打开」(电视打开通知弹窗停在这一条; Izuko 不在前台而还不能从手机打开时, 先照「打开 Izuko」那一套走).
 *   有新版本那一条没有这一颗, 最前面是「更新电视上的 Izuko」([TouchTvAppUpdate]): 就在手机上叫电视下载安装, 进度也在这里看, 装完那一条没有了还写着结果.
 * 在电视上处理掉了 (列表里没有了) 时还画着最后的样子, 两颗按钮撤掉.
 */
@Composable
internal fun TouchTvNoticeDetail(
    noticeKey: String,
    onConsole: (href: String) -> Unit,
    onNavigate: ((AniNavigator) -> Unit) -> Unit,
    onDone: () -> Unit,
) {
    val notices = remember { GlobalKoin.get<TvRemoteNotices>() }
    val items by notices.items.collectAsStateWithLifecycle()
    val listed = items?.firstOrNull { TvUpdateNotice.sameNotice(it.key, noticeKey) }
    val key = listed?.key ?: noticeKey
    val row = rememberTvNoticeRows(notices).firstOrNull { it.key == key }
    var last by remember { mutableStateOf(row) }
    if (row != null) last = row
    LaunchedEffect(key, row != null) { notices.markRead(key) }
    val item = last ?: return
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item.chips.forEach { TouchPhoneNoticeChip(it) }
            item.atMillis?.let {
                val now = remember(noticeKey) { Clock.System.now().toEpochMilliseconds() }
                Text(noticeTimeText(it, now), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
        AniSelectionContainer { Text(item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item.subject?.let { AniSelectionContainer { Text(it, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant) } }
        TouchPhoneNoticeBlocks(item.blocks)
        TvUpdateNotice.versionOf(noticeKey)?.let { TouchTvAppUpdate(it, canStart = listed != null) }
        listed?.let { TouchTvNoticeActions(it, notices, onConsole, onNavigate, onDone) }
    }
}

@Composable
private fun TouchTvNoticeActions(
    notice: TvRemoteNotice,
    notices: TvRemoteNotices,
    onConsole: (href: String) -> Unit,
    onNavigate: ((AniNavigator) -> Unit) -> Unit,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val appState = rememberTvAppState()
    val front = rememberTouchPhoneTvFront()
    val casting = rememberCastingToTv()
    var asking by remember { mutableStateOf(false) }
    var intro by remember { mutableStateOf<TvRemoteNoticeAction.How.EpisodeIntro?>(null) }
    val subscribed by TvSubscribeNoticeSources.model.snapshot.collectAsStateWithLifecycle()

    // 问电视一声: 回来以前几颗按钮都按不了
    fun ask(request: suspend () -> TvRemoteResult?, onOk: () -> Unit = {}) {
        asking = true
        scope.launch {
            val result = request()
            asking = false
            val said = when (result) {
                is TvRemoteResult.Ok -> (result.body["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                is TvRemoteResult.Rejected -> result.message
                TvRemoteResult.Unreachable, null -> front.unreachableText
            }
            if (said.isNotBlank()) toaster.toast(said)
            if (result is TvRemoteResult.Ok) onOk()
        }
    }

    val openOnTv: Pair<String, () -> Unit> = stringResource(Lang.touch_tv_notice_open_on_tv) to {
        // 不在前台而电视还不让手机打开它: 先问要不要开、说怎么授权; 让的话电视自己切回来
        val state = appState
        if (state != null && state.away && state.frontAction != TvFrontAction.Open) front.act(state) else ask({ notices.openOnTv(notice.key) })
    }
    val onConsoleText = stringResource(Lang.touch_tv_notice_open_console)
    val playOnTvText = stringResource(Lang.touch_phone_details_play_on_tv)
    val updating = notice.kind == TvUpdateNotice.id
    // 按钮上的字与按了做什么, 第一颗是主色 (「更新电视上的 Izuko」排在前面时是它): 先后同电视, 只能在电视上做的几个合成一颗、放在它们头一个的位置
    val buttons = buildList<Pair<String, () -> Unit>> {
        notice.consoleHref?.let { href -> add(onConsoleText to { onConsole(href) }) }
        for (action in notice.actions) when (val how = action.how) {
            is TvRemoteNoticeAction.How.Play ->
                add((if (casting) playOnTvText else action.label) to { onNavigate { it.navigateEpisodeDetails(how.subjectId, how.episodeId) } })

            is TvRemoteNoticeAction.How.Details ->
                add(action.label to { onNavigate { it.navigateSubjectDetails(how.subjectId, placeholder = null) } })

            is TvRemoteNoticeAction.How.EpisodeIntro -> if (subscribed?.of(how.subjectId) != null) add(action.label to { intro = how })

            TvRemoteNoticeAction.How.RunOnTv -> add(action.label to { ask({ notices.runOnTv(notice.key, action) }, onDone) })
            null -> if (!updating && openOnTv !in this) add(openOnTv)
        }
        // 旧版电视不说有哪些操作
        if (notice.opensOnTv && !updating && openOnTv !in this) add(openOnTv)
    }
    if (buttons.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        buttons.forEachIndexed { index, (label, onClick) ->
            if (index == 0 && !updating) Button(onClick, modifier, enabled = !asking) { Text(label) }
            else FilledTonalButton(onClick, modifier, enabled = !asking) { Text(label) }
        }
    }
    front.Dialogs()
    intro?.let { shown ->
        val close = { intro = null }
        val host = TvNoticeOverlayHost(scope, close, openPage = { page -> onNavigate(page.navigate) })
        CompositionLocalProvider(LocalTvNoticeOverlayHost provides host) {
            TvNoticeEpisodeIntro(shown.subjectId, shown.episodeId, notice.subject.orEmpty(), onDismiss = close)
        }
    }
}

/** 面板第一页列最近几条 */
private const val RECENT = 3
