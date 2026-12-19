/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.schedule.grid

import kotlinx.datetime.DayOfWeek
import java.util.Calendar

/** 电脑: 系统区域设置的一周第一天 (同安卓, firstDayOfWeek 从周日 = 1 数起). */
internal actual fun platformFirstDayOfWeek(): DayOfWeek = dayOfWeekFromSundayBased(Calendar.getInstance().firstDayOfWeek)
