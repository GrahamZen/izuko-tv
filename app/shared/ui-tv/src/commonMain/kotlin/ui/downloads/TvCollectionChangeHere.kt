/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.CollectionBindings
import me.him188.ani.app.domain.subscription.SubscriptionBindingAction
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.widgets.Toaster

/**
 * 这台设备上改收藏 (各页的收藏菜单、详情页、播放页) 时接上收藏联动 (产品设计规则 12): [change] 改 [subjectId] 的收藏, 联动说该问时当场问 ——
 * 改成了提示订阅的状态而没订着: 弹订阅弹窗 ([TvSubscribeFlow.subscribe], 按返回不订); 改成了提示取消订阅的状态而订着: 弹取消订阅的确认
 * (不论「操作前确认」开没开, 按返回不取消). 当场问了就不进收藏通知 ([CollectionBindings.askHere]). [title] 是弹窗上的作品名 (空的照本地条目).
 * 没有订阅流程 ([this] 为 null: 不在主界面里) 或订阅关着时只改收藏, 联动照旧记进收藏通知.
 */
internal suspend fun <T> TvSubscribeFlow?.changeCollectionHere(subjectId: Int, title: String, toaster: Toaster, change: suspend () -> T): T {
    val flow = this
    val bindings = GlobalKoin.getOrNull<CollectionBindings>()
    if (flow == null || bindings == null || !flow.enabled.value) return change()
    val (result, ask) = bindings.askHere(subjectId, change)
    when (ask?.action) {
        SubscriptionBindingAction.SUBSCRIBE -> flow.subscribe(subjectId, title, toaster)
        SubscriptionBindingAction.UNSUBSCRIBE -> flow.unsubscribe(subjectId, title, toaster, alwaysConfirm = true)
        null -> {}
    }
    return result
}
