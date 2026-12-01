/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

/*
 * 一条的操作开的弹窗 (TvNoticeDestination.Dialog) 换掉通知弹窗 (同一时刻只有一层面板, 换窗口不播动画, 见 TvNoticeHost); 关掉它以后照这里换回通知弹窗.
 */

/** 一条的操作开的弹窗是从哪开的: 列表里第 [index] 条、键 [key]、它的第 [action] 颗操作 (-1 = 不知道) */
internal data class TvNoticeOverlayFrom(val index: Int, val key: String, val action: Int)

/** 重新打开通知弹窗: 停在键为 [focusKey] (没有时第 [focusIndex] 条) 的那一条, 焦点在它的第 [focusAction] 颗操作上 (null = 照常), 签 [tab], 「新」照 [fresh] */
internal data class TvNoticeReopen(val focusKey: String?, val focusIndex: Int, val focusAction: Int?, val fresh: Set<String>, val tab: String)

/**
 * 一条的操作开的弹窗关掉了, 通知弹窗怎么重新打开 (照收起前的 [before]): 停在开它的那一条 [from]、焦点回到那颗操作上; 那一条已经不在了 ([listed] 里没有它: 刚处理掉)
 * 落回原来的位置, 焦点照常. 刚处理掉的是最后一条通知时不再打开一个空列表 (null; 别的签照开).
 */
internal fun tvNoticeReopenOf(from: TvNoticeOverlayFrom?, before: TvNoticeDialogState, listed: List<String>): TvNoticeReopen? {
    if (before.tab == TvNoticeTab.NOTICES && listed.isEmpty()) return null
    val still = from != null && from.key in listed
    return TvNoticeReopen(
        focusKey = from?.key,
        focusIndex = from?.index ?: 0,
        focusAction = from?.action?.takeIf { still && it >= 0 },
        fresh = before.fresh,
        tab = before.tab,
    )
}

/** 一条的操作开的弹窗关掉了: 照 [tvNoticeReopenOf] 重新打开通知弹窗, 或关掉 */
internal fun tvNoticeReopenAt(from: TvNoticeOverlayFrom?, before: TvNoticeDialogState) {
    val reopen = tvNoticeReopenOf(from, before, TvNotices.shown.value.orEmpty().map { it.key }) ?: return TvNotices.close()
    TvNotices.open(reopen.focusKey, reopen.focusIndex, reopen.fresh, reopen.focusAction, reopen.tab)
}
