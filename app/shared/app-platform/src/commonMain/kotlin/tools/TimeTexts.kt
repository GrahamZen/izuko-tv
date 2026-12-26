/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.tools

/**
 * [TimeFormatter] 写「多久以前」用的字, 随界面语言. 界面上由 `rememberTimeFormatter` 给. 除 [justNow] 外都是模板, `%1$d` 是数.
 */
data class TimeTexts(
    val justNow: String,
    val secondsAgo: String,
    val minutesAgo: String,
    val hoursAgo: String,
    val daysAgo: String,
    val inSeconds: String,
    val inMinutes: String,
    val inHours: String,
    val inDays: String,
) {
    /** [seconds] 秒以前 (负数是以后) 怎么写; 前后超过两天的返回 null, 由调用方写日期. */
    fun relative(seconds: Long): String? = when (seconds) {
        in 0..1L -> justNow
        in 0..59 -> secondsAgo.fill(seconds)
        in -60..0 -> inSeconds.fill(-seconds)
        in 60..<HOUR -> minutesAgo.fill(seconds / 60)
        in -HOUR..-60 -> inMinutes.fill(-seconds / 60)
        in HOUR..<DAY -> hoursAgo.fill(seconds / HOUR)
        in -DAY..<-HOUR -> inHours.fill(-seconds / HOUR)
        in DAY..<DAY * 2 -> daysAgo.fill(seconds / DAY)
        in -DAY * 2..<-DAY -> inDays.fill(-seconds / DAY)
        else -> null
    }

    private fun String.fill(count: Long): String = replace("%1\$d", count.toString())

    companion object {
        private const val HOUR = 3600L
        private const val DAY = 86400L

        val SimplifiedChinese = TimeTexts(
            justNow = "刚刚",
            secondsAgo = "%1\$d 秒前",
            minutesAgo = "%1\$d 分钟前",
            hoursAgo = "%1\$d 小时前",
            daysAgo = "%1\$d 天前",
            inSeconds = "%1\$d 秒后",
            inMinutes = "%1\$d 分钟后",
            inHours = "%1\$d 小时后",
            inDays = "%1\$d 天后",
        )
    }
}
