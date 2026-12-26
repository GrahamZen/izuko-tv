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
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.date_day_after_tomorrow
import me.him188.ani.app.ui.lang.date_month_day
import me.him188.ani.app.ui.lang.date_next_week
import me.him188.ani.app.ui.lang.date_today
import me.him188.ani.app.ui.lang.date_tomorrow
import me.him188.ani.app.ui.lang.date_year_month_day
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_1
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_2
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_3
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_4
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_5
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_6
import me.him188.ani.app.ui.lang.tv_subscribe_weekday_7
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** 界面语言的 [WeekTexts]. */
@Composable
fun rememberWeekTexts(): WeekTexts {
    val texts = weekTextsOf { stringResource(it) }
    return remember(texts) { texts }
}

/** 同 [rememberWeekTexts], 给不在 Compose 里的用. */
suspend fun loadWeekTexts(): WeekTexts = weekTextsOf { getStringOffMain(it) }

private inline fun weekTextsOf(get: (StringResource) -> String): WeekTexts = WeekTexts(
    today = get(Lang.date_today),
    tomorrow = get(Lang.date_tomorrow),
    dayAfterTomorrow = get(Lang.date_day_after_tomorrow),
    weekdays = listOf(
        get(Lang.tv_subscribe_weekday_1),
        get(Lang.tv_subscribe_weekday_2),
        get(Lang.tv_subscribe_weekday_3),
        get(Lang.tv_subscribe_weekday_4),
        get(Lang.tv_subscribe_weekday_5),
        get(Lang.tv_subscribe_weekday_6),
        get(Lang.tv_subscribe_weekday_7),
    ),
    nextWeek = get(Lang.date_next_week),
    monthDay = get(Lang.date_month_day),
    yearMonthDay = get(Lang.date_year_month_day),
)
