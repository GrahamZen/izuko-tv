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
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import me.him188.ani.app.ui.foundation.focus.TvFocusKey
import me.him188.ani.app.ui.foundation.focus.TvFocusScope
import me.him188.ani.app.ui.foundation.focus.tvFocusAnchor
import me.him188.ani.app.ui.foundation.tv.TvCapsuleButton
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_detail_entry
import org.jetbrains.compose.resources.stringResource

/**
 * 电视详情页圆钮行里的「订阅详情」(产品设计「入口」; 收藏、选集之后, 反馈之前): 这部作品 [subjectId] 订阅着时出, 按了进它的订阅详情
 * (单独一页, 见 TvSubscriptionDetailPage; [TvSubscribeFlow.openDetail]). 「订阅」总开关关着、订阅还没读出来时不出 ([tvSubscribeDetailCapsuleShown]).
 * 在收藏钮的菜单里订上 / 取消订阅时它跟着出现 / 消失, 不抢焦点 (焦点照旧在收藏钮上). 平板、iPad 的详情页没有它.
 * 按了先记下 ([back], 见 [TvSubscribeDetailReturn]), 从订阅详情回到详情页时焦点回到这颗圆钮 (它不在了时落「反馈」).
 */
@Composable
internal fun TvSubscribeDetailCapsule(subjectId: Int, back: TvSubscribeDetailReturn? = null) {
    val flow = LocalTvSubscribeFlow.current ?: return
    val enabled by flow.enabled.collectAsState()
    // 订阅文件里的条目变了都重看一次
    val entries by flow.model.subscriptions.collectAsState()
    val subscribed = remember(subjectId, entries) { flow.model.subscribedNow(subjectId) }
    if (!tvSubscribeDetailCapsuleShown(enabled, subscribed)) return
    TvCapsuleButton(
        onClick = {
            back?.left()
            flow.openDetail(subjectId)
        },
        icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
        label = { Text(stringResource(Lang.tv_subscribe_detail_entry), softWrap = false) },
        modifier = back?.anchor() ?: Modifier,
    )
}

/** 「订阅详情」圆钮出不出: 「订阅」开着 ([enabled]) 且这部订阅着 ([subscribed]; 还没读出来为 null, 不出) */
internal fun tvSubscribeDetailCapsuleShown(enabled: Boolean, subscribed: Boolean?): Boolean = enabled && subscribed == true

/**
 * 详情页上「订阅详情」圆钮的回程落点: 按它进了订阅详情, 回到详情页时焦点还给这颗圆钮, 不落「开始观看」.
 * 「是从它离开的」([left]) 跨详情页的组合销毁记着 ([rememberTvSubscribeDetailReturn] 用 rememberSaveable); 回来时只给一次 ([landing]):
 * 圆钮已经不在 ([shown] 为 false: 在订阅详情里取消了订阅、「订阅」关了) 时落在圆钮行里接替它那个位置的那一颗 (它后面的「反馈」), 同样不落「开始观看」.
 * 圆钮与接替它的那一颗挂在详情页自己的焦点调度器 [focus] 上 ([anchor] / [successorAnchor]), 落点经同一个调度器送 (详情页进页与返回本页两处都先问 [landing]).
 */
@Stable
internal class TvSubscribeDetailReturn(
    private val pending: MutableState<Boolean>,
    private val focus: TvFocusScope?,
    private val shown: () -> Boolean,
) {
    /** 圆钮在详情页焦点调度器里的键 */
    val key: TvFocusKey get() = TV_SUBSCRIBE_DETAIL_ENTRY

    /** 圆钮不在了时接替它那个位置的那一颗 (圆钮行里它后面的「反馈」) 在详情页焦点调度器里的键 */
    val successorKey: TvFocusKey get() = TV_SUBSCRIBE_DETAIL_SUCCESSOR

    /** 按了圆钮、要离开详情页去订阅详情 */
    fun left() {
        pending.value = true
    }

    /**
     * 回到详情页时的落点, 只给一次: 是从圆钮离开的、圆钮还在时给它的键; 圆钮已经不在 (在订阅详情里取消了订阅、「订阅」关了) 时给接替它位置的那一颗
     * ([successorKey]); 不是从圆钮离开的为 null (详情页照原来的落点)
     */
    fun landing(): TvFocusKey? {
        if (!pending.value) return null
        pending.value = false
        return if (shown()) key else successorKey
    }

    /** 圆钮挂到详情页的焦点调度器上 (没给调度器时什么都不挂) */
    @Composable
    fun anchor(): Modifier = focus?.let { Modifier.tvFocusAnchor(it, key) } ?: Modifier

    /** 接替圆钮位置的那一颗 (「反馈」) 挂到详情页的焦点调度器上 (没给调度器时什么都不挂) */
    @Composable
    fun successorAnchor(): Modifier = focus?.let { Modifier.tvFocusAnchor(it, successorKey) } ?: Modifier
}

/** 详情页的「订阅详情」回程落点 (见 [TvSubscribeDetailReturn]): [subjectId] 那部的圆钮, 挂在详情页的焦点调度器 [focus] 上 */
@Composable
internal fun rememberTvSubscribeDetailReturn(subjectId: Int, focus: TvFocusScope): TvSubscribeDetailReturn {
    val pending = rememberSaveable { mutableStateOf(false) }
    val flow = LocalTvSubscribeFlow.current
    return remember(subjectId, focus, flow) {
        TvSubscribeDetailReturn(pending, focus) {
            flow != null && tvSubscribeDetailCapsuleShown(flow.enabled.value, flow.model.subscribedNow(subjectId))
        }
    }
}

private val TV_SUBSCRIBE_DETAIL_ENTRY = TvFocusKey("subscribe-detail-entry")
private val TV_SUBSCRIBE_DETAIL_SUCCESSOR = TvFocusKey("subscribe-detail-successor")
