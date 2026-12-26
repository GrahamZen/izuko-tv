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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_aired
import me.him188.ani.app.ui.lang.tv_subscribe_toast_subscribed_named

/*
 * 电视与安卓平板上的基础订阅 (产品设计 4a): 设置「订阅方式」是「播出提醒」时, 一按就订、不弹订阅弹窗 (平板上连同系列的新作通知一起,
 * 见 SubscriptionFollowSeries); 平板的订阅页换成 iPad 那一套 (见 TabletSubscriptionsPage); 电视的订阅详情只留播放、作品详情、取消订阅;
 * 单集详情不给下载、更换资源; 通知只列新剧集、已完结与系列新作 (另有收藏通知); 订阅的引导第 1 页选着「播出提醒」, 走它那四步
 * (设置里改成「跟踪版本」时接上跟踪版本的引导, 见 [tvSubscribeIntroAdvanced]).
 * 各处照 [basicSubscription] 判, 设置还没读出来时当高级 (只晚藏一下, 不先藏再出).
 */

/** 这份设置是基础订阅 (高级订阅关着); 还没读出来 (null) 时不算 */
internal fun SubscriptionSettings?.basicSubscription(): Boolean = this?.advancedOn == false

/** 此刻是基础订阅 (见 [basicSubscription]) */
@Composable
internal fun TvSubscribeModel.rememberBasicSubscription(): Boolean = config.collectAsState().value.basicSubscription()

/**
 * 基础订阅一按就订 (4a B0.2): 不弹订阅弹窗, 订上提示「已订阅「名字」。新集播出后会通知你。」, 写不进提示稍后重试. 是高级订阅时什么都不做、返回 false
 * (照常弹订阅弹窗); 设置读出来才判.
 */
internal suspend fun tvSubscribeBasicSubscribe(model: TvSubscribeModel, subjectId: Int, title: String, toaster: Toaster): Boolean {
    if (!model.config.filterNotNull().first().basicSubscription()) return false
    val name = title.ifEmpty { model.titleOf(subjectId) }
    val result = model.subscribe(subjectId, name)
    val message = when {
        result.subscribed -> getStringOffMain(Lang.tv_subscribe_toast_subscribed_named, name, getStringOffMain(Lang.tv_subscribe_toast_aired))
        else -> getStringOffMain(Lang.tv_subscribe_review_toast_failed)
    }
    toaster.toast(message)
    return true
}

/**
 * 基础订阅的单集详情只留「删除」(删本机已有的): 下载、更换资源会给这一集记「要」, 这一部就整部回到后台查资源那一套 (4a B0.3); 取消下载随之没有
 */
internal fun tvSubscribeBasicEpisodeActions(actions: List<TvEpisodeDownloadAction>, basic: Boolean): List<TvEpisodeDownloadAction> =
    if (basic) actions.filter { it == TvEpisodeDownloadAction.DELETE } else actions

/** 设置「订阅方式」刚改成「跟踪版本」(设置清单经 TvSettingsPlatform 调来): 主界面挂着时接上订阅的引导, 没走完过引导的才出 */
internal fun tvSubscribeIntroAdvanced() {
    TvSubscribeFlow.active?.first?.introOnAdvanced()
}
