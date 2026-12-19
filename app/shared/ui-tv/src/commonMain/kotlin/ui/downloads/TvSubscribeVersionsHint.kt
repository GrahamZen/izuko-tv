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
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_sentence_pair
import me.him188.ani.app.ui.lang.tv_subscribe_version_change_hint
import me.him188.ani.app.ui.lang.tv_subscribe_versions_hint
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * 版本列表上面那一句: 给这一部选了版本会怎样 (产品设计 O7, 见 SubscriptionCommands.setVersion): 后续剧集用新版本; 开着自动下载的 ([downloads])
 * 接一句已下载和正在下载的剧集不受影响 (在下的照原来那一路下完, 行上标「其他版本」).
 */
internal fun tvSubscribeVersionsHint(downloads: Boolean): List<StringResource> =
    listOfNotNull(Lang.tv_subscribe_versions_hint, Lang.tv_subscribe_version_change_hint.takeIf { downloads })

/** [subscription] 的版本列表上面那一句 ([tvSubscribeVersionsHint]) */
@Composable
internal fun tvSubscribeVersionsHintText(subscription: SubscribedSubject): String {
    val parts = tvSubscribeVersionsHint(subscription.autoDownload).map { stringResource(it) }
    return if (parts.size == 1) parts.single() else stringResource(Lang.tv_subscribe_sentence_pair, parts[0], parts[1])
}
