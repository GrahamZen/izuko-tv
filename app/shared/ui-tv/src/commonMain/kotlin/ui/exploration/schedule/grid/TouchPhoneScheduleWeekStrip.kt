/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.schedule.grid

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import me.him188.ani.app.ui.exploration.schedule.ScheduleDay
import me.him188.ani.app.ui.foundation.focus.TvFocusRailState
import me.him188.ani.app.ui.foundation.focus.tvFocusRailItem
import me.him188.ani.app.ui.foundation.tv.TvRailWallSelection
import me.him188.ani.app.ui.foundation.widgets.selectedSemantics
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.exploration_schedule_weekday_friday
import me.him188.ani.app.ui.lang.exploration_schedule_weekday_monday
import me.him188.ani.app.ui.lang.exploration_schedule_weekday_saturday
import me.him188.ani.app.ui.lang.exploration_schedule_weekday_sunday
import me.him188.ani.app.ui.lang.exploration_schedule_weekday_thursday
import me.him188.ani.app.ui.lang.exploration_schedule_weekday_tuesday
import me.him188.ani.app.ui.lang.exploration_schedule_weekday_wednesday
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

/**
 * 手机上新番时间表的日期行 (照 iOS「日历」顶上那条周条): 按日历周分页, 一页七天 (一周从哪天起跟系统设置, 见 [platformFirstDayOfWeek]),
 * 左右滑整周翻; 每格上面一个字的星期, 下面当月几号。选中的那天号数垫实心圆 (今天用主题色, 别的天用正文色配反色字), 没选中的今天号数用主题色,
 * 周六周日淡一档。时间表只有前后各一周的数据 ([days]), 头尾两页里超出的那几天照样排出日期, 但更淡、点不了。
 *
 * 选中与翻页互相跟: 选中换了 (点了某天、海报墙跨天) 就翻到它那一周; 用户用手指翻到别的一周, 选那一周里同一个星期几 (那天没有数据就选这一页
 * 离它最近的有数据的一天, 见 [touchPhoneScheduleWeekSwitchTarget]); 跟着选中翻过去的那次停稳不反过来改选中。焦点锚点与选中照电视那排胶囊 ([TvScheduleDateRail]) 的接法,
 * 几页一直都组合着, 页面送焦照旧落得到。
 */
@Composable
internal fun TouchPhoneScheduleWeekStrip(
    days: List<ScheduleDay>,
    selection: TvRailWallSelection<Int>,
    rail: TvFocusRailState,
    onAnyFocused: () -> Unit,
    /** 左右留白: 七格排在这中间. */
    sidePad: Dp,
    modifier: Modifier = Modifier,
) {
    val firstDay = remember { platformFirstDayOfWeek() }
    val weeks = remember(days, firstDay) { touchPhoneScheduleWeeks(days.map { it.date }, firstDay) }
    if (weeks.isEmpty()) {
        Box(modifier)
        return
    }
    val pager = rememberPagerState(initialPage = touchPhoneScheduleWeekOf(weeks, selection.selected).coerceAtLeast(0)) { weeks.size }
    LaunchedEffect(pager, weeks) {
        // 这次翻页有没有手指拖过: 只有用户自己翻的一周停稳了才改选中. 跟着选中翻过去 (动画、送焦带过去) 的停稳不算,
        // 不然动画途中选中又换了时两头互相改, 在两周之间来回跳
        var dragged = false
        launch {
            pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) dragged = true }
        }
        // 用户翻到别的一周 (停稳了): 选那一周里同一个星期几
        launch {
            snapshotFlow { pager.settledPage }.collect { page ->
                if (!dragged) return@collect
                dragged = false
                if (touchPhoneScheduleWeekOf(weeks, selection.selected) != page) {
                    val target = touchPhoneScheduleWeekSwitchTarget(weeks, selection.selected, page)
                    if (target >= 0) selection.select(target, fromRail = true)
                }
            }
        }
        // 选中换了 (点了某天、海报墙跨天) 就翻到它那一周; 翻的途中被手指拖动打断不算错, 接着等下一次换
        snapshotFlow { selection.selected }.collect { index ->
            val page = touchPhoneScheduleWeekOf(weeks, index)
            if (page >= 0 && page != pager.currentPage) {
                try {
                    pager.animateScrollToPage(page)
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive()
                }
            }
        }
    }
    HorizontalPager(
        state = pager,
        modifier = modifier,
        // 几页都组合着: 每天的焦点锚点一直在, 页面给选中的那天送焦不用等翻过去
        beyondViewportPageCount = weeks.size,
        verticalAlignment = Alignment.CenterVertically,
    ) { page ->
        val week = weeks[page]
        Row(Modifier.fillMaxSize().padding(horizontal = sidePad), verticalAlignment = Alignment.CenterVertically) {
            week.dates.forEachIndexed { column, date ->
                val index = week.indices[column]
                val cell = Modifier.weight(1f).fillMaxHeight()
                if (index >= 0) {
                    TouchPhoneScheduleDayCell(days[index], index, selection, rail, onAnyFocused, cell)
                } else {
                    TouchPhoneScheduleOutsideCell(date, cell)
                }
            }
        }
    }
}

/** 周条的一格 (有数据的一天). 选没选中在本组合里判断: 换天时只有两格重组. */
@Composable
private fun TouchPhoneScheduleDayCell(
    day: ScheduleDay,
    index: Int,
    selection: TvRailWallSelection<Int>,
    rail: TvFocusRailState,
    onAnyFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selected by remember(selection, index) { derivedStateOf { selection.selected == index } }
    val today = day.kind == ScheduleDay.Kind.TODAY
    val colors = MaterialTheme.colorScheme
    val idle = if (day.dayOfWeek.isWeekend()) colors.onSurface.copy(alpha = WEEKEND_ALPHA) else colors.onSurface
    // 圆片只动透明度 (颜色按今天 / 别的天定死): 按颜色插值的话「没有圆」得写成透明黑, 淡入途中先经过一层灰
    val circleAlpha by animateFloatAsState(if (selected) 1f else 0f, tween(SELECT_MILLIS), label = "weekStripCircle")
    val numberColor by animateColorAsState(
        when {
            selected -> if (today) colors.onPrimary else colors.surface
            today -> colors.primary
            else -> idle
        },
        tween(SELECT_MILLIS),
        label = "weekStripNumber",
    )
    WeekStripCell(
        weekday = touchPhoneScheduleWeekday(day.dayOfWeek),
        number = day.date.day.toString(),
        weekdayColor = if (today) colors.primary else idle,
        numberColor = numberColor,
        circleColor = if (today) colors.primary else colors.onSurface,
        circleAlpha = { circleAlpha },
        bold = selected || today,
        modifier = modifier
            .selectedSemantics(selected)
            .tvFocusRailItem(
                state = rail,
                index = index,
                onFocusChanged = { f -> if (f) onAnyFocused() },
                onSelectByFocus = { selection.moveTo(index) },
            )
            .clickable(interactionSource = null, indication = null) { selection.select(index, fromRail = true) },
    )
}

/** 头尾两页里超出数据范围的一天: 照样排出星期与号数, 更淡, 点不了. */
@Composable
private fun TouchPhoneScheduleOutsideCell(date: LocalDate, modifier: Modifier = Modifier) {
    val faded = MaterialTheme.colorScheme.onSurface.copy(alpha = OUTSIDE_ALPHA)
    WeekStripCell(
        weekday = touchPhoneScheduleWeekday(date.dayOfWeek),
        number = date.day.toString(),
        weekdayColor = faded,
        numberColor = faded,
        circleColor = Color.Transparent,
        circleAlpha = { 0f },
        bold = false,
        modifier = modifier,
    )
}

/** 一格的排法: 上面星期, 下面号数 (圆片垫在号数底下, 透明度在绘制里读). */
@Composable
private fun WeekStripCell(
    weekday: String,
    number: String,
    weekdayColor: Color,
    numberColor: Color,
    circleColor: Color,
    circleAlpha: () -> Float,
    bold: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(WEEKDAY_TO_CIRCLE, Alignment.CenterVertically),
    ) {
        Text(weekday, color = weekdayColor, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Box(
            Modifier.size(CIRCLE_SIZE).drawBehind {
                val alpha = circleAlpha()
                if (alpha > 0f) drawCircle(circleColor, alpha = alpha)
            },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                number,
                color = numberColor,
                fontSize = 20.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
        }
    }
}

/** 周条上的星期: 中文一个字 (「一」…「日」), 英文缩写. */
@Composable
private fun touchPhoneScheduleWeekday(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> stringResource(Lang.exploration_schedule_weekday_monday)
    DayOfWeek.TUESDAY -> stringResource(Lang.exploration_schedule_weekday_tuesday)
    DayOfWeek.WEDNESDAY -> stringResource(Lang.exploration_schedule_weekday_wednesday)
    DayOfWeek.THURSDAY -> stringResource(Lang.exploration_schedule_weekday_thursday)
    DayOfWeek.FRIDAY -> stringResource(Lang.exploration_schedule_weekday_friday)
    DayOfWeek.SATURDAY -> stringResource(Lang.exploration_schedule_weekday_saturday)
    else -> stringResource(Lang.exploration_schedule_weekday_sunday)
}

private fun DayOfWeek.isWeekend(): Boolean = this == DayOfWeek.SATURDAY || this == DayOfWeek.SUNDAY

/** 系统设置里一周从哪天起 (iOS 的日历、安卓的区域): 周条每页从这天排起. */
internal expect fun platformFirstDayOfWeek(): DayOfWeek

/** 从周日 = 1 数起的星期几 (iOS 的 firstWeekday、安卓的 Calendar 都这么数) 换成 [DayOfWeek]; 超出 1~7 的按周一. */
internal fun dayOfWeekFromSundayBased(number: Int): DayOfWeek = when (number) {
    1 -> DayOfWeek.SUNDAY
    in 2..7 -> DayOfWeek(number - 1)
    else -> DayOfWeek.MONDAY
}

/** 周条的一页: 七天 [dates] (从一周的第一天起), 每天在时间表里的下标 [indices] (不在数据范围里为 -1). */
internal class TouchPhoneScheduleWeek(val dates: List<LocalDate>, val indices: List<Int>)

/**
 * 把时间表的日子 [dates] (下标即时间表里的下标) 按日历周分页, 一周从 [firstDayOfWeek] 起: 第一页从第一天所在那一周的头起,
 * 最后一页到最后一天所在那一周的尾止, 超出的几天下标记 -1.
 */
internal fun touchPhoneScheduleWeeks(dates: List<LocalDate>, firstDayOfWeek: DayOfWeek): List<TouchPhoneScheduleWeek> {
    if (dates.isEmpty()) return emptyList()
    val indexOf = dates.withIndex().associate { (index, date) -> date to index }
    val first = dates.min()
    val last = dates.max()
    var start = first.minus((first.dayOfWeek.isoDayNumber - firstDayOfWeek.isoDayNumber + 7) % 7, DateTimeUnit.DAY)
    val weeks = mutableListOf<TouchPhoneScheduleWeek>()
    while (start <= last) {
        val week = (0 until 7).map { start.plus(it, DateTimeUnit.DAY) }
        weeks += TouchPhoneScheduleWeek(week, week.map { indexOf[it] ?: -1 })
        start = start.plus(7, DateTimeUnit.DAY)
    }
    return weeks
}

/** 第 [index] 天在哪一页; 不在任何一页为 -1. */
internal fun touchPhoneScheduleWeekOf(weeks: List<TouchPhoneScheduleWeek>, index: Int): Int =
    if (index < 0) -1 else weeks.indexOfFirst { index in it.indices }

/**
 * 翻到第 [page] 页时选哪天: 与选着的 [selected] 同一个星期几 (同一列); 那天不在数据范围里, 就选这一页离那一列最近的、有数据的一天
 * (一样近取靠前的). 这一页一天数据都没有为 -1.
 */
internal fun touchPhoneScheduleWeekSwitchTarget(weeks: List<TouchPhoneScheduleWeek>, selected: Int, page: Int): Int {
    val column = weeks.firstNotNullOfOrNull { week -> week.indices.indexOf(selected).takeIf { it >= 0 } } ?: 0
    return weeks[page].indices.withIndex()
        .filter { it.value >= 0 }
        .minByOrNull { abs(it.index - column) }
        ?.value ?: -1
}

/** 周条的高: 星期一行 + 间距 + 号数的圆. 页面按它让出海报墙的顶线. */
internal val TOUCH_PHONE_SCHEDULE_WEEK_STRIP_HEIGHT = 60.dp

private val CIRCLE_SIZE = 36.dp
private val WEEKDAY_TO_CIRCLE = 4.dp
private const val WEEKEND_ALPHA = 0.5f
private const val OUTSIDE_ALPHA = 0.22f
private const val SELECT_MILLIS = 180
