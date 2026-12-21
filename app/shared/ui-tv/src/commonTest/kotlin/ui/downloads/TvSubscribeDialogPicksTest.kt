/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheck
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNote
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** 订阅弹窗的两行: 同系列作品选中与否、新作通知勾不勾, 与按主按钮会怎样 ([tvSubscribeOutcomeOf]) */
class TvSubscribeDialogPicksTest {
    private val works = listOf(
        TvSubscribePickWork(1, "S2", "Show S2 · TV · 2024"),
        TvSubscribePickWork(2, "Movie", "Show Movie · Movie · 2025"),
        TvSubscribePickWork(3, "S3", "Show S3 · TV · 2026 · Airing"),
    )

    private fun base(
        works: List<TvSubscribePickWork>? = this.works,
        subscribed: Set<Int> = setOf(3, 99),
        newWorks: Boolean = false,
        newWorksByDefault: Boolean = true,
        subscribesSelf: Boolean = true,
    ) = TvSubscribeBaseline(works, subscribed, newWorks, newWorksByDefault, subscribesSelf)

    private val texts = TvSubscribeDialogTexts(
        seriesRow = "Series", newWorksRow = "New works", reading = "Reading", seriesNone = "None",
        seriesHint = "Hint", newWorksCheck = "Tell me", newWorksCaption = "Caption",
    )

    private fun TvSubscribePicks.press(vararg ids: String, base: TvSubscribeBaseline = base()): TvSubscribePicks =
        ids.fold(this) { p, id -> checkNotNull(p.click(id, base)) { "不是弹窗里的一颗: $id" } }

    @Test
    fun `subscribed series works start selected and pressing one flips it`() {
        val base = base()
        assertEquals(setOf(3), TvSubscribePicks().selected(base), "订阅着的一打开就选中 (不在这一排里的不算)")
        val picks = TvSubscribePicks().press(tvSubscribePickWorkId(1), tvSubscribePickWorkId(3))
        assertEquals(setOf(1), picks.selected(base))
        assertEquals(setOf(1, 3), picks.press(tvSubscribePickWorkId(3)).selected(base))
    }

    @Test
    fun `works read later are selected by what is subscribed then`() {
        val picks = TvSubscribePicks()
        assertEquals(emptySet(), picks.selected(base(works = null)))
        assertEquals(setOf(2), picks.selected(base(subscribed = setOf(2))))
    }

    @Test
    fun `the outcome counts added and removed works and the dialog subject itself`() {
        val picks = TvSubscribePicks().press(tvSubscribePickWorkId(1), tvSubscribePickWorkId(2), tvSubscribePickWorkId(3))
        val outcome = tvSubscribeOutcomeOf(base(newWorksByDefault = false), picks)
        assertEquals(TvSubscribeOutcome(subscribesSelf = true, added = listOf(1, 2), removed = listOf(3), newWorks = TvNewWorksChange.NONE), outcome)
        assertEquals(3, outcome.subscribes)
        assertFalse(outcome.unchanged)
    }

    // ---- 审查第 42 条: 按过的那几部记的是你希望它最终怎样 (订着 / 没订), 弹窗开着时在别处 (那一部的详情页) 办成了同一件事,
    // 回来按主按钮不反着办; 只改勾、不经别处的两组照常办. 作品 3 一打开订着, 1 没订.

    @Test
    fun `unpicking a subscribed work that then gets unsubscribed elsewhere does not subscribe it again`() {
        val picks = TvSubscribePicks().press(tvSubscribePickWorkId(3))
        val later = base(subscribed = setOf(99))
        assertEquals(emptySet(), picks.selected(later))
        val outcome = tvSubscribeOutcomeOf(later, picks)
        assertEquals(emptyList(), outcome.added)
        assertEquals(emptyList(), outcome.removed)
    }

    @Test
    fun `picking an unsubscribed work that then gets subscribed elsewhere does not unsubscribe it`() {
        val picks = TvSubscribePicks().press(tvSubscribePickWorkId(1))
        val later = base(subscribed = setOf(1, 3, 99))
        assertEquals(setOf(1, 3), picks.selected(later))
        val outcome = tvSubscribeOutcomeOf(later, picks)
        assertEquals(emptyList(), outcome.added)
        assertEquals(emptyList(), outcome.removed)
    }

    @Test
    fun `unpicking a subscribed work with nothing done elsewhere unsubscribes it`() {
        val outcome = tvSubscribeOutcomeOf(base(), TvSubscribePicks().press(tvSubscribePickWorkId(3)))
        assertEquals(emptyList(), outcome.added)
        assertEquals(listOf(3), outcome.removed)
    }

    @Test
    fun `picking an unsubscribed work with nothing done elsewhere subscribes it`() {
        val outcome = tvSubscribeOutcomeOf(base(), TvSubscribePicks().press(tvSubscribePickWorkId(1)))
        assertEquals(listOf(1), outcome.added)
        assertEquals(emptyList(), outcome.removed)
    }

    @Test
    fun `works not pressed follow what is subscribed now`() {
        val picks = TvSubscribePicks().press(tvSubscribePickWorkId(1))
        // 弹窗开着时 2 在别处订上了、3 在别处取消了: 没按过的两部照此刻的, 不办
        val later = base(subscribed = setOf(2, 99))
        assertEquals(setOf(1, 2), picks.selected(later))
        val outcome = tvSubscribeOutcomeOf(later, picks)
        assertEquals(listOf(1), outcome.added)
        assertEquals(emptyList(), outcome.removed)
    }

    @Test
    fun `the dialog subject and the picked series works are handed over as one batch`() {
        // 审查第 34 条: 勾了这一部与同系列三部, 一次整批交出去 (先都排进队, 中途切档重启也都在队里), 不在关窗以后一部一部等着订
        val outcome = TvSubscribeOutcome(subscribesSelf = true, added = listOf(11, 12, 13), removed = emptyList(), newWorks = TvNewWorksChange.NONE)
        assertEquals(listOf(10, 11, 12, 13), outcome.subscribing(10))
        // 这一部本来订着: 只交勾上的同系列
        assertEquals(listOf(11, 12, 13), outcome.copy(subscribesSelf = false).subscribing(10))
        assertEquals(emptyList(), outcome.copy(subscribesSelf = false, added = emptyList()).subscribing(10))
    }

    // 验收 B4
    @Test
    fun `picking a work in its intro comes back with that chip selected and focused`() {
        // 第 2 部没订着: 简介里按「选择」(同按那一颗), 按返回回到订阅弹窗, 落点登记成看的那一部 (TvSubscribeFlow 的 landIntro)
        val row = seriesRow(tvSubscribeDialogRows(base(), TvSubscribePicks().toggle(2, base().subscribed), tvSubscribePickWorkId(2), texts, chipMaxWidthPx = 100, seriesAnchor = 2))
        assertEquals(listOf(false, true, true), row.controls.map { (it as TvNativeChip).selected })
        assertEquals(tvSubscribePickWorkId(2), row.anchor)
    }

    // 验收 B4
    @Test
    fun `toggling from the intro flips the same work as pressing its chip`() {
        val base = base()
        assertEquals(TvSubscribePicks().press(tvSubscribePickWorkId(2)), TvSubscribePicks().toggle(2, base.subscribed))
        assertEquals(TvSubscribePicks(), TvSubscribePicks().toggle(3, base.subscribed).toggle(3, base.subscribed), "按两下回到原样 (之后跟着订阅状态走)")
        assertEquals(emptySet(), TvSubscribePicks().toggle(3, base.subscribed).selected(base))
    }

    @Test
    fun `settings with nothing pressed change nothing`() {
        val outcome = tvSubscribeOutcomeOf(base(subscribesSelf = false, newWorks = true, newWorksByDefault = false), TvSubscribePicks())
        assertTrue(outcome.unchanged, "$outcome")
        assertEquals(0, outcome.subscribes)
    }

    @Test
    fun `new works start checked when on or when subscribing a series not yet watched`() {
        assertTrue(TvSubscribePicks().newWorksOn(base()), "订阅时没开过的系列默认勾上")
        assertEquals(TvNewWorksChange.TURN_ON, tvSubscribeOutcomeOf(base(), TvSubscribePicks()).newWorks)
        assertFalse(TvSubscribePicks().newWorksOn(base(newWorksByDefault = false)), "订阅设置里没开着的照没开")
        assertTrue(TvSubscribePicks().newWorksOn(base(newWorks = true, newWorksByDefault = false)), "开着的照开着")
    }

    @Test
    fun `the new works outcome tells turning on and off apart`() {
        val off = base(newWorksByDefault = false)
        assertEquals(TvNewWorksChange.TURN_ON, tvSubscribeOutcomeOf(off, TvSubscribePicks().press(TV_SUBSCRIBE_PICK_NEW_WORKS, base = off)).newWorks)
        val on = base(newWorks = true, newWorksByDefault = false)
        assertEquals(TvNewWorksChange.TURN_OFF, tvSubscribeOutcomeOf(on, TvSubscribePicks().press(TV_SUBSCRIBE_PICK_NEW_WORKS, base = on)).newWorks)
        val back = TvSubscribePicks().press(TV_SUBSCRIBE_PICK_NEW_WORKS, TV_SUBSCRIBE_PICK_NEW_WORKS, base = on)
        assertEquals(TvNewWorksChange.NONE, tvSubscribeOutcomeOf(on, back).newWorks, "改回原样算不变")
        // 订阅时默认勾上的, 去掉勾不开, 记成你关的 (下次不再预勾)
        val unchecked = TvSubscribePicks().press(TV_SUBSCRIBE_PICK_NEW_WORKS)
        assertFalse(unchecked.newWorksOn(base()))
        assertEquals(TvNewWorksChange.DECLINE, tvSubscribeOutcomeOf(base(), unchecked).newWorks)
    }

    @Test
    fun `ids outside the dialog rows are not handled and unknown works are ignored`() {
        assertNull(TvSubscribePicks().click("confirm", base()))
        val picks = TvSubscribePicks()
        assertSame(picks, picks.click(tvSubscribePickWorkId(42), base()), "不在这一排里的不改")
        assertEquals(7, tvSubscribePickWorkOf(tvSubscribePickWorkId(7)))
        assertNull(tvSubscribePickWorkOf(TV_SUBSCRIBE_PICK_NEW_WORKS))
    }

    @Test
    fun `while the series is read both rows show a loading note`() {
        val rows = tvSubscribeDialogRows(base(works = null), TvSubscribePicks(), null, texts, chipMaxWidthPx = 100)
        assertEquals(listOf(TV_SUBSCRIBE_PICK_ROW_SERIES, TV_SUBSCRIBE_PICK_ROW_NEW_WORKS), rows.map { it.id })
        assertTrue(rows.all { row -> (row as TvNativeOptionItem.Row).controls.single().let { it is TvNativeNote && it.loading } })
    }

    @Test
    fun `a series without other works shows a note and still offers new works`() {
        val rows = tvSubscribeDialogRows(base(works = emptyList()), TvSubscribePicks(), null, texts, chipMaxWidthPx = 100)
        assertEquals(listOf(TV_SUBSCRIBE_PICK_ROW_SERIES, TV_SUBSCRIBE_PICK_ROW_NEW_WORKS), rows.map { it.id })
        assertEquals("None", ((rows[0] as TvNativeOptionItem.Row).controls.single() as TvNativeNote).text)
        assertEquals(true, newWorksCheck(rows).checked)
    }

    @Test
    fun `the series row shows short names selection and the caption of the focused work`() {
        val base = base()
        val row = seriesRow(tvSubscribeDialogRows(base, TvSubscribePicks(), tvSubscribePickWorkId(2), texts, chipMaxWidthPx = 100, seriesAnchor = 3))
        val chips = row.controls.map { it as TvNativeChip }
        assertEquals(listOf("S2", "Movie", "S3"), chips.map { it.label })
        assertEquals(listOf(false, false, true), chips.map { it.selected })
        assertTrue(chips.all { it.longClickable && it.maxWidthPx == 100 })
        assertTrue(row.scrollable)
        assertEquals(tvSubscribePickWorkId(3), row.anchor)
        assertEquals("Show Movie · Movie · 2025", row.caption)
        val away = seriesRow(tvSubscribeDialogRows(base, TvSubscribePicks(), TV_SUBSCRIBE_PICK_NEW_WORKS, texts, chipMaxWidthPx = 100, seriesAnchor = 42))
        assertEquals("Hint", away.caption, "焦点不在这一排时写提示")
        assertEquals(tvSubscribePickWorkId(1), away.anchor, "登记的那颗不在这一排里时落第一颗")
    }

    @Test
    fun `the new works row is one checkbox with its caption`() {
        val rows = tvSubscribeDialogRows(base(), TvSubscribePicks(), null, texts, chipMaxWidthPx = 100)
        val row = rows.single { it.id == TV_SUBSCRIBE_PICK_ROW_NEW_WORKS } as TvNativeOptionItem.Row
        assertEquals(TV_SUBSCRIBE_PICK_NEW_WORKS, row.anchor)
        assertEquals("Tell me", newWorksCheck(rows).label)
        assertEquals("Caption", row.caption)
        assertTrue(newWorksCheck(rows).checked)
        val unchecked = tvSubscribeDialogRows(base(), TvSubscribePicks().press(TV_SUBSCRIBE_PICK_NEW_WORKS), null, texts, chipMaxWidthPx = 100)
        assertFalse(newWorksCheck(unchecked).checked)
    }

    private fun seriesRow(rows: List<TvNativeOptionItem>): TvNativeOptionItem.Row =
        rows.first { it.id == TV_SUBSCRIBE_PICK_ROW_SERIES } as TvNativeOptionItem.Row

    private fun newWorksCheck(rows: List<TvNativeOptionItem>): TvNativeCheck =
        (rows.first { it.id == TV_SUBSCRIBE_PICK_ROW_NEW_WORKS } as TvNativeOptionItem.Row).controls.single() as TvNativeCheck
}
