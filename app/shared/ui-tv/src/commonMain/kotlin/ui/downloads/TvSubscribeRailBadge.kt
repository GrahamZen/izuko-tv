/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

/**
 * 侧边栏「订阅」图标右上角的数字 (订阅页的卡 [cards], 见 [tvSubscribeCards]): 「连载中」那一格里各部作品能看而没看的集数加起来
 * (同卡片封面角上的数字); 0 = 不画. 要处理的事、自动下载暂停不在这里: 它们是通知 (侧边栏「通知」上的数字).
 */
internal fun tvSubscribeRailCount(cards: List<TvSubscribeCard>): Int =
    cards.sumOf { if (it.tab == TvSubscribeTab.Airing) it.newCount else 0 }
