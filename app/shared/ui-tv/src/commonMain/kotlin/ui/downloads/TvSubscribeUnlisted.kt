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
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_notice_subscribe_unlisted_no_episodes
import me.him188.ani.app.ui.lang.tv_notice_subscribe_unlisted_undated
import me.him188.ani.app.ui.lang.tv_notice_subscribe_unlisted_unread
import me.him188.ani.app.ui.lang.tv_subscribe_unlisted_no_episodes
import me.him188.ani.app.ui.lang.tv_subscribe_unlisted_undated
import me.him188.ani.app.ui.lang.tv_subscribe_unlisted_unread
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 没有版本是因为还没有能查的集 (数据层 MissReason 后三种, 产品设计「选版本」) 时写的那句: 卡上那一行、订阅详情的版本行
 * (「暂时无法查找版本 · Bangumi 上还没有分集信息」)、确认弹窗的版本行; 「暂时没有版本」那一条通知右栏的一部一行前面接「已开播，」
 * ([tvSubscribeUnlistedNoticeText]: 进那一条的都是首播满两天还没有的).
 */

/** 没有能查的集时为什么 ([reason]) 的那句; 查完了没有满足偏好的 ([MissReason.NO_MATCH]) 为 null */
internal fun tvSubscribeUnlistedText(reason: MissReason): StringResource? = when (reason) {
    MissReason.NO_MATCH -> null
    MissReason.NO_EPISODES -> Lang.tv_subscribe_unlisted_no_episodes
    MissReason.UNDATED -> Lang.tv_subscribe_unlisted_undated
    MissReason.UNREAD -> Lang.tv_subscribe_unlisted_unread
}

/** 各个原因 ([tvSubscribeUnlistedText]) 的那句, 没有能查的集的几种才有 */
@Composable
internal fun rememberTvSubscribeUnlistedTexts(): Map<MissReason, String> =
    MissReason.entries.mapNotNull { reason -> tvSubscribeUnlistedText(reason)?.let { reason to stringResource(it) } }.toMap()

/** 「暂时没有版本」那一条右栏里没有能查的集的那一部写的 (「已开播，Bangumi 上还没有分集信息」); 查完了没有满足偏好的为 null */
internal fun tvSubscribeUnlistedNoticeText(reason: MissReason): StringResource? = when (reason) {
    MissReason.NO_MATCH -> null
    MissReason.NO_EPISODES -> Lang.tv_notice_subscribe_unlisted_no_episodes
    MissReason.UNDATED -> Lang.tv_notice_subscribe_unlisted_undated
    MissReason.UNREAD -> Lang.tv_notice_subscribe_unlisted_unread
}
