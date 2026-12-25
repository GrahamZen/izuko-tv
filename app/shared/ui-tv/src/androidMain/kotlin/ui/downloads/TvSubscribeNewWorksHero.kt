/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.app.domain.subscription.estimateAiring
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.SubjectDetailPlaceholder
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeIcon
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_card_title
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_date
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_date_year
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_edit
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_label_scope
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_list_count
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_list_empty
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_list_header
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_scope
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_since_none
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_since_some
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_turn_off
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_work_subscribed
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_work_unsubscribed
import me.him188.ani.app.ui.lang.tv_subscribe_state_airing
import me.him188.ani.app.ui.lang.tv_subscribe_state_finished
import me.him188.ani.app.ui.lang.tv_subscribe_state_not_aired
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Instant
import me.him188.ani.app.ui.lang.Res
import org.jetbrains.compose.resources.pluralStringResource

@Composable
internal actual fun TvSubscribeNewWorksHeroContent(
    extension: TvSubscribePanel,
    card: TvSubscribeCard,
    cardWatch: NewWorksWatch,
    model: TvSubscribeModel,
    onClosed: () -> Unit,
) = TvSubscribeNewWorksPanelContent(extension as TvSubscribePanelExtension, card, cardWatch, model, onClosed)

@Composable
private fun TvSubscribeNewWorksPanelContent(
    extension: TvSubscribePanelExtension,
    card: TvSubscribeCard,
    cardWatch: NewWorksWatch,
    model: TvSubscribeModel,
    onClosed: () -> Unit,
) {
    // 卡片墙在详情里停在进去那一刻 (见 TvSubscribeWall), 卡上带的那份是旧的: 照模型里这一份现在的样子写 (刚「编辑」过的当场变)
    val watches by model.newWorks.collectAsState()
    val watch = watches?.firstOrNull { it.seriesId == cardWatch.seriesId } ?: cardWatch
    // 这一份关了 (编辑里去掉勾、按了关闭): 离开详情, 只离开一次
    val left = remember(cardWatch.seriesId) { mutableStateOf(false) }
    val gone = watches?.none { it.seriesId == cardWatch.seriesId } == true
    LaunchedEffect(gone) {
        if (gone && !left.value) {
            left.value = true
            onClosed()
        }
    }
    val toaster = LocalToaster.current
    val subscribeFlow = LocalTvSubscribeFlow.current
    val navigator = LocalNavigator.current
    val zone = remember { TimeZone.currentSystemDefault() }
    val today = remember(zone) { Clock.System.todayIn(zone) }
    val profile by model.subscriptions.collectAsState()
    val subscribedNow = profile?.keys.orEmpty()
    // 系列关系表里没有的作品照本地条目写名字与播到哪
    val subjects by model.subjects.collectAsState()

    val title = stringResource(Lang.tv_subscribe_new_works_card_title, watch.name)
    val scopeLine = TvSubscribeLine(stringResource(Lang.tv_subscribe_new_works_scope), label = stringResource(Lang.tv_subscribe_new_works_label_scope))

    // 哪天开的: 同一年只写月日, 跨年了带年份 (不写星期)
    val since = Instant.fromEpochMilliseconds(watch.sinceMillis).toLocalDateTime(zone).date
    val date = if (since.year == today.year) stringResource(Lang.tv_subscribe_new_works_date, since.month.number, since.day)
    else stringResource(Lang.tv_subscribe_new_works_date_year, since.year, since.month.number, since.day)
    val sinceLine = if (watch.found.isEmpty()) stringResource(Lang.tv_subscribe_new_works_since_none, date)
    else pluralStringResource(Res.plurals.tv_subscribe_new_works_since_some, watch.found.size, date, watch.found.size)

    val states = mapOf(
        AiringState.NOT_AIRED to stringResource(Lang.tv_subscribe_state_not_aired),
        AiringState.AIRING to stringResource(Lang.tv_subscribe_state_airing),
        AiringState.FINISHED to stringResource(Lang.tv_subscribe_state_finished),
    )
    val subscribedTag = stringResource(Lang.tv_subscribe_new_works_work_subscribed)
    val unsubscribedTag = stringResource(Lang.tv_subscribe_new_works_work_unsubscribed)
    val emptyText = stringResource(Lang.tv_subscribe_new_works_list_empty)
    val rows = remember(watch.found, subscribedNow, subjects, states, subscribedTag, unsubscribedTag, emptyText, today) {
        watch.found.asReversed().map { work ->
            val id = work.subjectId
            val node = model.seriesNode(id)
            val local = subjects?.get(id)
            val name = node?.let { it.nameCn.ifBlank { it.name } } ?: local?.title?.ifBlank { null } ?: work.name
            val state = node?.estimateAiring(today) ?: local?.info?.airing(Clock.System.now(), today)?.state
            val subscribed = id in subscribedNow
            TvSubscribePanelRow.Line(
                key = "work-$id",
                cells = listOfNotNull(
                    TvPanelCell(name, TvPanelCellWidth.FILL, strong = true, tone = TvPanelTone.Normal),
                    state?.let { TvPanelCell(states[it].orEmpty()) },
                ),
                action = TvSubscribePanelAction.OpenWork(id, name),
                tag = TvPanelCell(if (subscribed) subscribedTag else unsubscribedTag, tone = if (subscribed) TvPanelTone.Muted else TvPanelTone.Faint),
            )
        }.ifEmpty { listOf(TvSubscribePanelRow.Message("empty", emptyText, loading = false, focusable = true)) }
    }
    val header = stringResource(Lang.tv_subscribe_new_works_list_header)
    val count = if (watch.found.isEmpty()) "" else stringResource(Lang.tv_subscribe_new_works_list_count, watch.found.size)

    val editLabel = stringResource(Lang.tv_subscribe_new_works_edit)
    val turnOffLabel = stringResource(Lang.tv_subscribe_new_works_turn_off)
    val editIcon = rememberTvNativeIcon(Icons.Rounded.Edit, TV_SUBSCRIBE_PLAY_ICON)
    val turnOffIcon = rememberTvNativeIcon(Icons.Rounded.NotificationsOff, TV_SUBSCRIBE_ICON)
    // 上一次给列表的是哪一份 (换卡时列表滚回顶)
    val pushed = remember { TvNewWorksPanelPushed() }

    SideEffect {
        val buttons = extension.buttons
        extension.setInfo(title, airing = "", version = scopeLine, detail = TvSubscribeLine("", label = sinceLine))
        // 第一颗带字的那颗当「编辑」; 订阅详情的别的几颗藏起来
        buttons.setIcon(TvSubscribeButton.PLAY, editIcon)
        buttons.setLabel(TvSubscribeButton.PLAY, editLabel)
        buttons.setEnabled(TvSubscribeButton.PLAY, true)
        buttons.setNote("")
        // 同系列作品也在「编辑」开的那个弹窗里: 不另给一颗
        for (hidden in listOf(TvSubscribeButton.VERSION, TvSubscribeButton.DOWNLOAD, TvSubscribeButton.DETAILS, TvSubscribeButton.SETTINGS)) {
            buttons.setShown(hidden, false)
        }
        buttons.setDot(TvSubscribeButton.VERSION, false)
        buttons.setIcon(TvSubscribeButton.UNSUBSCRIBE, turnOffIcon)
        buttons.setLabel(TvSubscribeButton.UNSUBSCRIBE, turnOffLabel)
        buttons.setShown(TvSubscribeButton.UNSUBSCRIBE, true)
        buttons.onClick = { button ->
            when (button) {
                TvSubscribeButton.PLAY -> subscribeFlow?.openNewWorksSeries(watch)
                TvSubscribeButton.UNSUBSCRIBE -> subscribeFlow?.turnOffNewWorks(watch, toaster)
                else -> Unit
            }
        }
        extension.setHeader(header, count)
        val reset = pushed.seriesId != watch.seriesId
        pushed.seriesId = watch.seriesId
        extension.panel.setContent(rows, reset = reset)
        extension.landPendingRow()
        extension.panel.onAction = { action ->
            if (action is TvSubscribePanelAction.OpenWork) {
                if (action.subjectId in subscribedNow) {
                    extension.leaveFromRow("work-${action.subjectId}")
                    navigator.navigateSubjectDetails(action.subjectId, SubjectDetailPlaceholder(action.subjectId, name = action.title))
                } else {
                    subscribeFlow?.subscribe(action.subjectId, action.title, toaster)
                }
            }
        }
    }
}

/** [TvSubscribeNewWorksHeroContent] 上一次推给列表的那一份 (只在 SideEffect 里读写) */
private class TvNewWorksPanelPushed {
    var seriesId: Int? = null
}
