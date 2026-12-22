/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.view.SubscriptionLiveView
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator

/**
 * 「出了问题」通知里的「播放第 N 集」(产品设计 J5.2): 不下载的作品断更, 存着的版本列表看得出别的版本 [other] 已经有第 [episodeId] 集时, 从那一路播这一集:
 * 记下这一集下一次开播先顺着那一路 ([SubscriptionLiveView.playOnceFrom]: 用一次就没了, 订阅的版本不变), 再进这一集的播放页.
 */
internal fun tvSubscribePlayOtherVersion(navigator: AniNavigator, subjectId: Int, episodeId: Int, other: OtherVersion) {
    GlobalKoin.getOrNull<SubscriptionLiveView>()?.playOnceFrom(subjectId, episodeId, other)
    navigator.navigateEpisodeDetails(subjectId, episodeId)
}
