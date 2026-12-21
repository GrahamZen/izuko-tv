/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeaderBar
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.CENTERED_PANEL_TITLE_GAP

/**
 * 弹窗要的数据读好了才画弹窗: 弹出来就是定好的样子, 不先空着、出一半再撑开 (Compose 的弹窗是单独的窗口, 换一次尺寸整个窗口重新量、重新画,
 * 看着就是弹窗一抖). 还没读好时弹窗那里画这个 (再提前返回): 先什么都不画, 过了 [TV_SUBSCRIBE_SPINNER_DELAY] 还没好才出只有标题 [title]、
 * 一行 [subtitle] 与转圈的小弹窗 ([TvSubscribeWaitingDialog], 宽 [maxWidth] 同读好后那个), 按返回 [onDismiss].
 * 读得快的不闪.
 */
@Composable
internal fun TvSubscribeWaiting(title: String, subtitle: String, maxWidth: Dp, onDismiss: () -> Unit) {
    if (rememberTvSubscribeSlowReading(true)) TvSubscribeWaitingDialog(title, subtitle, maxWidth, onDismiss)
}

/**
 * 还在读 ([reading]) 已经过了 [TV_SUBSCRIBE_SPINNER_DELAY]: 读得慢, 该出转圈的弹窗了 (同 [TvSubscribeWaiting] 的判法); 读好了为 false.
 * 读好前后换窗口的弹窗 (经 AniDialogSwitch) 照它定转圈那一个窗口开不开: 交进去的每一个都要当场开窗口, 还没到这个时候交 null
 * (换走的照旧留着, 直到新的画出来).
 */
@Composable
internal fun rememberTvSubscribeSlowReading(reading: Boolean): Boolean {
    val slow by produceState(false, reading) {
        value = false
        if (reading) {
            delay(TV_SUBSCRIBE_SPINNER_DELAY)
            value = true
        }
    }
    return reading && slow
}

/**
 * 还在读的弹窗 (见 [TvSubscribeWaiting]): 标题 [title], 下面一行转圈写 [subtitle], 没有别的, 不能聚焦; 按返回 [onDismiss].
 * 标题行是原生的 ([TvNativeDialogHeaderBar]), 同读好后弹出的那个 (原生内容的标题行在内容顶上): 标题在同一处、一样的字.
 * 下面留出标题与内容之间那一截.
 */
@Composable
internal fun TvSubscribeWaitingDialog(title: String, subtitle: String, maxWidth: Dp, onDismiss: () -> Unit) {
    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        title = null,
        heightFraction = null,
        maxWidth = maxWidth,
    ) {
        TvNativeDialogHeaderBar(
            TvNativeDialogHeader(title, subtitle, loading = true),
            Modifier.padding(bottom = CENTERED_PANEL_TITLE_GAP),
        )
    }
}
