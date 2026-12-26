/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.tools

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.date_in_days
import me.him188.ani.app.ui.lang.date_in_hours
import me.him188.ani.app.ui.lang.date_in_minutes
import me.him188.ani.app.ui.lang.date_in_seconds
import me.him188.ani.app.ui.lang.date_seconds_ago
import me.him188.ani.app.ui.lang.tv_subscribe_ago_days
import me.him188.ani.app.ui.lang.tv_subscribe_ago_hours
import me.him188.ani.app.ui.lang.tv_subscribe_ago_minutes
import me.him188.ani.app.ui.lang.tv_subscribe_ago_now
import org.jetbrains.compose.resources.stringResource

/** 照界面语言写「N 分钟前」的 [TimeFormatter]. */
@Composable
fun rememberTimeFormatter(): TimeFormatter {
    val texts = TimeTexts(
        justNow = stringResource(Lang.tv_subscribe_ago_now),
        secondsAgo = stringResource(Lang.date_seconds_ago),
        minutesAgo = stringResource(Lang.tv_subscribe_ago_minutes),
        hoursAgo = stringResource(Lang.tv_subscribe_ago_hours),
        daysAgo = stringResource(Lang.tv_subscribe_ago_days),
        inSeconds = stringResource(Lang.date_in_seconds),
        inMinutes = stringResource(Lang.date_in_minutes),
        inHours = stringResource(Lang.date_in_hours),
        inDays = stringResource(Lang.date_in_days),
    )
    return remember(texts) { TimeFormatter(texts = texts) }
}
