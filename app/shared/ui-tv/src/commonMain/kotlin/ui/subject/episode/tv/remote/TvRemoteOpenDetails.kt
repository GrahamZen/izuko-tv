/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tablet_player_open_full_details
import me.him188.ani.app.ui.lang.touch_phone_remote_open_details_on_tv
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import org.jetbrains.compose.resources.stringResource

/** 播放页「详情」面板底部那颗按钮: 写什么、点了做什么. */
internal class OpenFullDetails(val label: String, val open: () -> Unit)

/** 平时在这台设备上打开 [subjectId] 的详情页; 投屏时在电视上打开 (`api/player/details`, 盖在电视的播放页上面), 手机上弹电视回的那句. */
@Composable
internal fun rememberOpenFullDetails(vm: EpisodeViewModel, subjectId: Int, title: String): OpenFullDetails {
    val player = vm.player as? TvRemotePlayer
    val navigator = LocalNavigator.current
    val toaster = LocalToaster.current
    val label = stringResource(if (player != null) Lang.touch_phone_remote_open_details_on_tv else Lang.tablet_player_open_full_details)
    return remember(player, navigator, toaster, label, subjectId, title) {
        OpenFullDetails(label) {
            if (player == null) {
                navigator.navigateSubjectDetails(subjectId, placeholder = null)
                return@OpenFullDetails
            }
            player.launchRequest {
                val message = when (val result = player.console.post("api/player/details", "id" to subjectId.toString(), "title" to title)) {
                    is TvRemoteResult.Ok -> result.body.string("message")
                    is TvRemoteResult.Rejected -> result.message
                    TvRemoteResult.Unreachable -> ""
                }
                if (message.isNotBlank()) toaster.toast(message)
            }
        }
    }
}
