/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Immutable
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheck
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNote
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeNoteLook
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionItem

/*
 * 订阅弹窗 (产品设计「订阅弹窗」) 上选的与各行: 一种弹窗三种用法 (订阅 / 订阅详情的「订阅设置」/ 新作通知详情里的「编辑」), 几行:
 * - 「同系列作品」: 这个系列里除了这一部以外每一部一颗胶囊 (短名见 TvSubscribeSeriesNames.kt), 可多选, 选中 = 一起订; 订阅着的一打开就选中,
 *   去掉 = 取消订阅 (保留下载); 下面一行小字照焦点写: 在某一颗上写它的全名与几样, 不在这一排写提示;
 * - 「新作通知」: 一个勾选框「有新作时通知我」(这个系列开着的勾着; 订阅时没开过的系列默认勾着, 订阅设置、编辑照现在开没开), 下面一句写它是什么.
 * 现在的样子 [TvSubscribeBaseline]、弹窗上改了的 [TvSubscribePicks] 与按主按钮会怎样 [TvSubscribeOutcome] 都是纯的; 各行 ([tvSubscribeDialogRows])
 * 照它们与焦点拼, 按了哪一颗由 [TvSubscribePicks.click] 改.
 */

/** 「同系列作品」那一排的一部: 胶囊上写 [chip] (短名, [tvSeriesShortName]), 焦点在它上面时那一排下面写 [caption] (全名 · 类型 · 年份 · 集数 · 播到哪) */
@Immutable
internal data class TvSubscribePickWork(val subjectId: Int, val chip: String, val caption: String)

/**
 * 弹窗打开时 (与之后读到的) 现在的样子: 同系列作品 [works] (首播先后, 不含这一部; 还在读为 null)、这个用户档订阅着的作品 [subscribed]、
 * 这个系列的新作通知现在开着 [newWorks]、没开着时一打开勾不勾 [newWorksByDefault] (订阅时, 这个系列没开过也没被你关过 (没定过) 才勾)、按主按钮时这一部自己是不是新订上 [subscribesSelf]
 * (订阅时没订着的是; 订阅设置、新作通知的编辑不是).
 */
@Immutable
internal data class TvSubscribeBaseline(
    val works: List<TvSubscribePickWork>?,
    val subscribed: Set<Int>,
    val newWorks: Boolean,
    val newWorksByDefault: Boolean,
    val subscribesSelf: Boolean,
) {
    /** 同系列作品里订阅着的 */
    val subscribedWorks: Set<Int>
        get() = works.orEmpty().mapNotNullTo(HashSet()) { w -> w.subjectId.takeIf { it in subscribed } }
}

/**
 * 弹窗上改了的: 同系列作品里按过的那几部你希望它最终订着 (true) 还是没订 (false) [wanted]; 没按过的跟着此刻的订阅状态 (对着 [TvSubscribeBaseline] 算:
 * 同系列晚读出来、订阅着的晚读出来、弹窗开着时在别处订上或取消了的都照此刻的). 按主按钮只办按过的那几部里还没达成的 ([tvSubscribeOutcomeOf]),
 * 在别处 (那一部的详情页) 已经办成的不再办, 不会反着办. 新作通知勾不勾 [newWorks] (null = 照一打开的).
 */
@Immutable
internal data class TvSubscribePicks(
    val wanted: Map<Int, Boolean> = emptyMap(),
    val newWorks: Boolean? = null,
) {
    /** [subjectId] 此刻选中着没有: 按过的照你要的, 没按过的照此刻订阅着的 [subscribed] */
    fun isSelected(subjectId: Int, subscribed: Set<Int>): Boolean = wanted[subjectId] ?: (subjectId in subscribed)

    /** 同系列作品里此刻选中的 */
    fun selected(base: TvSubscribeBaseline): Set<Int> =
        base.works.orEmpty().mapNotNullTo(LinkedHashSet()) { w -> w.subjectId.takeIf { isSelected(it, base.subscribed) } }

    /** 新作通知此刻勾着 */
    fun newWorksOn(base: TvSubscribeBaseline): Boolean = newWorks ?: (base.newWorks || base.newWorksByDefault)

    /**
     * 同系列的 [subjectId] 那一部换选中 (这一排的胶囊、长按开的简介里的「选择」「取消选择」): 记成与此刻显示的相反; 换回到与此刻订阅状态
     * ([subscribed]) 一样的不记, 算没按过 (之后跟着订阅状态走)
     */
    fun toggle(subjectId: Int, subscribed: Set<Int>): TvSubscribePicks {
        val want = !isSelected(subjectId, subscribed)
        return copy(wanted = if (want == (subjectId in subscribed)) wanted - subjectId else wanted + (subjectId to want))
    }

    /** 按了 [id] 那一颗 (见 [tvSubscribeDialogRows] 的 id): 同系列的一颗换选中; 「有新作时通知我」勾上或去掉. 不是这几行的为 null. */
    fun click(id: String, base: TvSubscribeBaseline): TvSubscribePicks? {
        tvSubscribePickWorkOf(id)?.let { work ->
            return if (base.works.orEmpty().any { it.subjectId == work }) toggle(work, base.subscribed) else this
        }
        return if (id == TV_SUBSCRIBE_PICK_NEW_WORKS) copy(newWorks = !newWorksOn(base)) else null
    }
}

/** 新作通知按主按钮后怎样 */
internal enum class TvNewWorksChange {
    /** 不变 */
    NONE,

    /** 打开 */
    TURN_ON,

    /** 关掉 */
    TURN_OFF,

    /** 没开过、去掉了订阅时的预勾: 记成你关的 (下次订这个系列不再预勾), 不提示 */
    DECLINE,
}

/**
 * 按主按钮会怎样 (底部那句、按了以后的提示与流程照它办): 这一部自己新订上 [subscribesSelf]、同系列新订上的 [added]、取消订阅的 [removed]
 * (保留下载)、新作通知 [newWorks]. 订上的下载照这一类的默认设置、版本自动; 查到版本后进「已查到版本」, 在通知里逐部查看.
 */
@Immutable
internal data class TvSubscribeOutcome(
    val subscribesSelf: Boolean,
    val added: List<Int>,
    val removed: List<Int>,
    val newWorks: TvNewWorksChange,
) {
    /** 新订上的部数 (这一部自己算一部) */
    val subscribes: Int get() = added.size + if (subscribesSelf) 1 else 0

    /**
     * 要订的这一批: 弹窗这一部 [subjectId] (要订时) 在前, 再是勾上的同系列. 一次整批交给订阅 (`SubscriptionCommands.subscribeAll`, 先都排进队再一部一部办),
     * 关窗以后中途切档重启的, 没办完的都还在队里接着办
     */
    fun subscribing(subjectId: Int): List<Int> = (listOfNotNull(subjectId.takeIf { subscribesSelf }) + added).distinct()

    /** 按了什么都不变 */
    val unchanged: Boolean get() = subscribes == 0 && removed.isEmpty() && newWorks == TvNewWorksChange.NONE
}

/** 照现在的样子 [base] 与弹窗上改了的 [picks] 算按主按钮会怎样 */
internal fun tvSubscribeOutcomeOf(base: TvSubscribeBaseline, picks: TvSubscribePicks): TvSubscribeOutcome {
    val selected = picks.selected(base)
    val subscribed = base.subscribedWorks
    val on = picks.newWorksOn(base)
    return TvSubscribeOutcome(
        subscribesSelf = base.subscribesSelf,
        added = selected.filter { it !in subscribed },
        removed = base.works.orEmpty().map { it.subjectId }.filter { it in subscribed && it !in selected },
        newWorks = when {
            on && !base.newWorks -> TvNewWorksChange.TURN_ON
            !on && base.newWorks -> TvNewWorksChange.TURN_OFF
            !on && base.newWorksByDefault -> TvNewWorksChange.DECLINE
            else -> TvNewWorksChange.NONE
        },
    )
}

/**
 * 各行的字 (宿主取好): 行名 [seriesRow]「同系列作品」、[newWorksRow]「新作通知」; 同系列还在读时写 [reading], 一部都没有时写 [seriesNone];
 * 焦点不在同系列那一排时它下面写 [seriesHint]; [newWorksCheck]「有新作时通知我」(新作通知那一行的勾选框), 它下面写 [newWorksCaption].
 */
internal class TvSubscribeDialogTexts(
    val seriesRow: String,
    val newWorksRow: String,
    val reading: String,
    val seriesNone: String,
    val seriesHint: String,
    val newWorksCheck: String,
    val newWorksCaption: String,
)

/**
 * 订阅弹窗的几行 (见文件头): 同系列还在读时两行都写在读 (同胶囊一样高的一句, 读出来换上胶囊时行不变高; 新作通知要认得是哪个系列, 也等它);
 * 一部都没有时同系列那一行写一句, 新作通知照常. 同系列每颗最宽 [chipMaxWidthPx] (放不下截断、聚焦时走马灯), 一排放不下时整行横着滚,
 * 长按开那一部的简介; 上下走进这一行落 [seriesAnchor] 那一部 (刚按过的那颗; 不在这一排里时落第一颗).
 * 焦点 [focused] (选项框报的 id) 在同系列的一颗上时那一排下面写它的 [TvSubscribePickWork.caption], 不在时写 [TvSubscribeDialogTexts.seriesHint].
 */
internal fun tvSubscribeDialogRows(
    base: TvSubscribeBaseline,
    picks: TvSubscribePicks,
    focused: String?,
    texts: TvSubscribeDialogTexts,
    chipMaxWidthPx: Int,
    seriesAnchor: Int? = null,
): List<TvNativeOptionItem> {
    val works = base.works ?: return listOf(
        tvSubscribePickNoteRow(TV_SUBSCRIBE_PICK_ROW_SERIES, texts.seriesRow, texts.reading, loading = true),
        tvSubscribePickNoteRow(TV_SUBSCRIBE_PICK_ROW_NEW_WORKS, texts.newWorksRow, texts.reading, loading = true),
    )
    return buildList {
        if (works.isEmpty()) {
            add(tvSubscribePickNoteRow(TV_SUBSCRIBE_PICK_ROW_SERIES, texts.seriesRow, texts.seriesNone))
        } else {
            val selected = picks.selected(base)
            val focusedWork = focused?.let(::tvSubscribePickWorkOf)?.let { id -> works.firstOrNull { it.subjectId == id } }
            val anchor = seriesAnchor?.takeIf { id -> works.any { it.subjectId == id } } ?: works.first().subjectId
            add(
                TvNativeOptionItem.Row(
                    id = TV_SUBSCRIBE_PICK_ROW_SERIES,
                    label = texts.seriesRow,
                    controls = works.map { w ->
                        TvNativeChip(
                            tvSubscribePickWorkId(w.subjectId), w.chip, selected = w.subjectId in selected,
                            maxWidthPx = chipMaxWidthPx, longClickable = true,
                        )
                    },
                    anchor = tvSubscribePickWorkId(anchor),
                    scrollable = true,
                    caption = focusedWork?.caption ?: texts.seriesHint,
                ),
            )
        }
        add(
            TvNativeOptionItem.Row(
                id = TV_SUBSCRIBE_PICK_ROW_NEW_WORKS,
                label = texts.newWorksRow,
                controls = listOf(TvNativeCheck(TV_SUBSCRIBE_PICK_NEW_WORKS, texts.newWorksCheck, checked = picks.newWorksOn(base))),
                anchor = TV_SUBSCRIBE_PICK_NEW_WORKS,
                caption = texts.newWorksCaption,
            ),
        )
    }
}

/** 同系列、新作通知两行还没有控件时写的一句 [text], 同胶囊一样高; [loading] 时字前转圈. 不能聚焦. */
private fun tvSubscribePickNoteRow(id: String, label: String, text: String, loading: Boolean = false): TvNativeOptionItem.Row =
    TvNativeOptionItem.Row(id, label, listOf(TvNativeNote("$id-note", text, look = TvNativeNoteLook.CHIP, loading = loading)))

/*
 * 订阅弹窗里各行与各颗的 id (原生选项框按 id 报回按了哪一颗、焦点在哪一颗).
 */
internal const val TV_SUBSCRIBE_PICK_ROW_SERIES = "pick-row-series"
internal const val TV_SUBSCRIBE_PICK_ROW_NEW_WORKS = "pick-row-new-works"

/** 新作通知那一行的勾选框「有新作时通知我」 */
internal const val TV_SUBSCRIBE_PICK_NEW_WORKS = "pick-new-works"

private const val TV_SUBSCRIBE_PICK_WORK_PREFIX = "pick-work-"

/** 同系列那一排里 [subjectId] 那一颗的 id */
internal fun tvSubscribePickWorkId(subjectId: Int): String = "$TV_SUBSCRIBE_PICK_WORK_PREFIX$subjectId"

/** [tvSubscribePickWorkId] 反过来; 不是同系列那一排的为 null (长按时认是哪一部) */
internal fun tvSubscribePickWorkOf(id: String): Int? =
    if (id.startsWith(TV_SUBSCRIBE_PICK_WORK_PREFIX)) id.removePrefix(TV_SUBSCRIBE_PICK_WORK_PREFIX).toIntOrNull() else null
