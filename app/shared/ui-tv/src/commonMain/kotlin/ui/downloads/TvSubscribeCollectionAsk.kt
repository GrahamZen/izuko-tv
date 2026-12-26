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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.subscription.CollectionAsk
import me.him188.ani.app.domain.subscription.CollectionBindings
import me.him188.ani.app.domain.subscription.SubscriptionBindingAction
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_import_confirm
import me.him188.ani.app.ui.lang.tv_subscribe_leave_pick_confirm
import me.him188.ani.app.ui.lang.tv_subscribe_leave_pick_description
import me.him188.ani.app.ui.lang.tv_subscribe_leave_pick_footer
import me.him188.ani.app.ui.lang.tv_subscribe_leave_pick_title
import me.him188.ani.app.ui.lang.tv_subscribe_collection_uncollected
import me.him188.ani.app.ui.lang.tv_subscribe_leave_toast
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.subject.collection.isHiddenNsfw
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.jetbrains.compose.resources.stringResource

/*
 * 收藏通知 (产品设计基本规则 2、12, 「通知」): 收藏改成收藏联动清单里的状态的几部, 这个用户档一条通知 (TvSubscribeCollectionNotice), 两侧:
 * - 订阅那一侧: 「订阅这 N 部作品」当场照导入收藏订上 ([tvSubscribeSubscribeAsked]), 或「订阅…」开导入收藏 ([TvSubscribeImportFromNotice]), 这几部预先勾好, 照导入收藏订上;
 * - 取消那一侧: 「取消订阅…」开勾选弹窗 ([TvSubscribeLeavePickDialog]), 或「取消这 N 部作品的订阅」([tvSubscribeUnsubscribeAsked]); 都保留下载、不再确认.
 * 弹窗按确定后没勾的那几部当成不处理 ([tvCollectionAskOutcome]); 通知里的「忽略」对列着的全部不处理 ([tvSubscribeDismissAsked]).
 * 命令只回记没记下: 没记下提示稍后重试 (不处理的那一份没记下时只记日志, 那几部留在通知里).
 */

private val logger = logger("TvSubscribeCollectionAsk")

/** 收藏通知里的一部: 名字 [title], 收藏在 [atMillis] 改成了 [state], 照设置该 [action] (订阅 / 取消订阅) */
@Immutable
internal data class TvSubscribeCollectionAskItem(
    val subjectId: Int,
    val title: String,
    val state: UnifiedCollectionType,
    val action: SubscriptionBindingAction,
    val atMillis: Long,
)

/**
 * 收藏通知的各部 ([TvSubscribeCollectionAskItem]), 改得晚的在前. 已经不用问的由数据层拿掉 (见 [me.him188.ani.app.domain.subscription.SubscriptionReads.collectionAsksFlow]).
 * - 订阅那一侧: 还没订, 名字照收藏通知里记着的 ([CollectionAsk.name]), 还没有名字的先不列; NSFW 同导入收藏, 不藏.
 * - 取消那一侧: 订阅着的才列, 名字照订阅的条目 (没读到照记着的); NSFW 设为隐藏的、名字都没有的不列.
 */
internal fun tvSubscribeCollectionAskItems(snapshot: TvSubscribeSnapshot): List<TvSubscribeCollectionAskItem> =
    snapshot.asks.mapNotNull { (subjectId, ask) ->
        val title = when (ask.action) {
            SubscriptionBindingAction.SUBSCRIBE -> ask.name.ifBlank { null }
            SubscriptionBindingAction.UNSUBSCRIBE -> {
                val subscribed = snapshot.of(subjectId)?.takeIf { it.follow } ?: return@mapNotNull null
                if (subscribed.info?.isHiddenNsfw() == true) return@mapNotNull null
                snapshot.titleOf(subjectId) ?: ask.name.ifBlank { null }
            }
        } ?: return@mapNotNull null
        TvSubscribeCollectionAskItem(subjectId, title, ask.type, ask.action, ask.atMillis)
    }.sortedByDescending { it.atMillis }

/** 弹窗按确定交出的: 要办的 [act] (勾着的) 与不处理的 [dismissed] (通知里列着、弹窗里看得到、没勾的) */
@Immutable
internal data class TvCollectionAskOutcome(val act: Set<Int>, val dismissed: Set<Int>)

/**
 * 收藏通知打开的弹窗按确定: 勾着的 [picked] 照办; 通知里列着的 [asked] 里弹窗看得到 ([shown]) 而没勾的当成决定不处理. 通知里没有、用户另勾的只办, 不算不处理;
 * 弹窗里没列出来的 (导入收藏的列表里没有) 照旧留在通知里.
 */
internal fun tvCollectionAskOutcome(asked: Collection<Int>, shown: Set<Int>, picked: Set<Int>): TvCollectionAskOutcome =
    TvCollectionAskOutcome(act = picked, dismissed = asked.filterTo(LinkedHashSet()) { it in shown && it !in picked })

/**
 * 取消订阅这几部 [subjectIds] (收藏通知取消那一侧; 保留下载、不再确认, 见 [CollectionBindings.unsubscribeAsked]): 记下了提示取消了几部 (照给的部数),
 * 没记下提示稍后重试. 返回记下了没有.
 */
internal suspend fun tvSubscribeUnsubscribeAsked(model: TvSubscribeModel, subjectIds: Collection<Int>, toaster: Toaster): Boolean {
    if (!model.unsubscribeAsked(subjectIds)) {
        logger.warn { "Collection asks: unsubscribing $subjectIds was not recorded" }
        toaster.toast(getStringOffMain(Lang.tv_subscribe_review_toast_failed))
        return false
    }
    if (subjectIds.isNotEmpty()) toaster.toast(getStringOffMain(Lang.tv_subscribe_leave_toast, subjectIds.size))
    return true
}

/**
 * 订阅那一侧的「订阅这 N 部作品」: 照导入收藏当场订上这几部 [works] (作品 → 名字; 同「订阅…」里不改勾选按「订阅 N 部」), 提示同导入收藏
 * ([tvSubscribeImportToast]); 新作通知只在订阅连同系列一起跟的地方开 (手机、iPad 与选着「播出提醒」的平板, 见 [TvSubscribeModel.subscribeAsked]).
 * 订上的由数据层从通知里拿掉. 订不进提示稍后重试, 那几部留在通知里.
 */
internal suspend fun tvSubscribeSubscribeAsked(model: TvSubscribeModel, works: Map<Int, String>, toaster: Toaster) {
    val result = try {
        model.subscribeAsked(works)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.warn(e) { "Collection asks: subscribing ${works.keys} failed" }
        toaster.toast(getStringOffMain(Lang.tv_subscribe_review_toast_failed))
        return
    }
    toaster.toast(tvSubscribeImportToast(result, model.nothingToLookForAmong(result.subjectIds), model.airedOnlyCount(result.subjectIds)))
}

/** 「忽略」: 列着的这几部 [subjectIds] (两侧都算) 都不处理, 从收藏通知里拿掉 (见 [CollectionBindings.dismissAsked]); 没记下提示稍后重试 */
internal suspend fun tvSubscribeDismissAsked(model: TvSubscribeModel, subjectIds: Collection<Int>, toaster: Toaster) {
    if (!model.dismissAsked(subjectIds)) {
        logger.warn { "Collection asks: dismissing $subjectIds was not recorded" }
        toaster.toast(getStringOffMain(Lang.tv_subscribe_review_toast_failed))
    }
}

/** 弹窗里没勾的那几部 [subjectIds] 不处理; 没记下只记日志, 那几部留在通知里下次再处理 */
private suspend fun dismissUnpicked(model: TvSubscribeModel, subjectIds: Set<Int>) {
    if (subjectIds.isEmpty()) return
    if (model.dismissAsked(subjectIds)) logger.info { "Collection asks: $subjectIds left unpicked, dismissed" }
    else logger.warn { "Collection asks: dismissing unpicked $subjectIds was not recorded, they stay in the notice" }
}

/**
 * 订阅那一侧的「订阅…」: 导入收藏 ([TvSubscribeImportDialog]), 通知里列着的几部 [items] 预先勾好 (只勾这几部), 标签、全选、底下那句同设置里的导入收藏.
 * 按「订阅 N 部」照导入收藏订上勾着的 ([TvSubscribeModel.importCollections]), 提示同设置里的 ([tvSubscribeImportToast]); 订上的由数据层从通知里拿掉,
 * 列着而没勾的不处理 ([tvCollectionAskOutcome]). 订不进提示稍后重试, 弹窗留着. 按返回什么都不动.
 * 在订阅流程那一层跑 (途中关掉弹窗也办完); 流程不在时直接关掉.
 */
@Composable
internal fun TvSubscribeImportFromNotice(items: List<TvSubscribeCollectionAskItem>, onDismiss: () -> Unit) {
    val flow = LocalTvSubscribeFlow.current
    if (flow == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val model = flow.model
    val toaster = LocalToaster.current
    var busy by remember { mutableStateOf(false) }
    val defaults by model.subscribeDefaults.collectAsState()
    val asked = remember(items) { items.mapTo(LinkedHashSet()) { it.subjectId } }
    TvSubscribeImportDialog(
        model,
        defaults = defaults ?: return,
        defaultTypes = emptySet(),
        initial = asked,
        confirmLabel = { stringResource(Lang.tv_subscribe_import_confirm, it) },
        busy = busy,
        onConfirm = { picked, shown, newWorks, names ->
            busy = true
            flow.scope.launch {
                val outcome = tvCollectionAskOutcome(asked, shown, picked)
                val result = try {
                    model.importCollections(outcome.act, newWorks, names)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "Collection asks: importing ${outcome.act} failed" }
                    toaster.toast(getStringOffMain(Lang.tv_subscribe_review_toast_failed))
                    busy = false
                    return@launch
                }
                toaster.toast(tvSubscribeImportToast(result, model.nothingToLookForAmong(result.subjectIds), model.airedOnlyCount(result.subjectIds)))
                dismissUnpicked(model, outcome.dismissed)
                onDismiss()
            }
        },
        onDismiss = onDismiss,
    )
}

/**
 * 取消那一侧的「取消订阅…」开的勾选弹窗 ([TvSubscribeBatchPickDialog]): 这几部 [items] 一部一格 (名字, 下面写改成了什么收藏状态), 一打开全勾着;
 * 按「取消订阅 N 部」取消勾着的几部 ([tvSubscribeUnsubscribeAsked]), 没勾的不处理 ([tvCollectionAskOutcome]), 记下了关掉; 按返回什么都不改.
 */
@Composable
internal fun TvSubscribeLeavePickDialog(items: List<TvSubscribeCollectionAskItem>, onDismiss: () -> Unit) {
    val model = TvSubscribeNoticeSources.model
    var picked by remember(items) { mutableStateOf(items.map { it.subjectId }.toSet()) }
    var busy by remember { mutableStateOf(false) }
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    // 取消收藏的写「已取消收藏」, 别的写那个收藏状态
    val uncollected = stringResource(Lang.tv_subscribe_collection_uncollected)
    val stateLabels = UnifiedCollectionType.entries.associateWith { if (it == UnifiedCollectionType.NOT_COLLECTED) uncollected else stringResource(importTypeLabel(it)) }
    TvSubscribeBatchPickDialog(
        title = stringResource(Lang.tv_subscribe_leave_pick_title),
        description = stringResource(Lang.tv_subscribe_leave_pick_description),
        loading = false,
        tabs = listOf(TvBatchPickTab(TV_SUBSCRIBE_LEAVE_TAB, "", items)),
        key = { it.subjectId },
        isPicked = { it.subjectId in picked },
        onToggle = { item -> picked = if (item.subjectId in picked) picked - item.subjectId else picked + item.subjectId },
        onPickAll = { shown, pick -> picked = if (pick) picked + shown.map { it.subjectId } else picked - shown.map { it.subjectId }.toSet() },
        label = { it.title },
        detail = { stateLabels[it.state].orEmpty() },
        empty = null,
        confirmLabel = stringResource(Lang.tv_subscribe_leave_pick_confirm, picked.size),
        confirmEnabled = picked.isNotEmpty(),
        onConfirm = {
            if (!busy && picked.isNotEmpty()) {
                busy = true
                val asked = items.map { it.subjectId }
                val outcome = tvCollectionAskOutcome(asked, asked.toSet(), picked)
                scope.launch {
                    val recorded = tvSubscribeUnsubscribeAsked(model, outcome.act, toaster)
                    if (recorded) dismissUnpicked(model, outcome.dismissed)
                    busy = false
                    if (recorded) onDismiss()
                }
            }
        },
        onDismiss = onDismiss,
        columns = TV_SUBSCRIBE_LEAVE_COLUMNS,
        maxWidth = TV_SUBSCRIBE_DIALOG_WIDE,
        footer = stringResource(Lang.tv_subscribe_leave_pick_footer),
        dense = true,
        busy = busy,
    )
}

/** 勾选弹窗只有一个标签 (不画标签那一行) */
private const val TV_SUBSCRIBE_LEAVE_TAB = "leaving"

/** 一排几格 (同导入收藏) */
private const val TV_SUBSCRIBE_LEAVE_COLUMNS = 3
