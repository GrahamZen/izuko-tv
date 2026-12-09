/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.search_tv_filter
import me.him188.ani.app.ui.lang.search_tv_results_all
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_GAP
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_PILL_ICON
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_PILL_ICON_GAP
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_PILL_PADDING
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_SIDE_PADDING
import me.him188.ani.app.ui.main.TouchPhoneHeaderCircle
import org.jetbrains.compose.resources.stringResource

/**
 * 手机 (isTouchPhone) 上搜索结果态的顶栏: 同输入态那一行 (照首页顶栏: 左边让出返回圆钮, 实色胶囊的搜索框, 右边筛选圆钮), 同尺寸同位置同颜色,
 * 不用电视那一行的小号玻璃胶囊 ([TvSearchTopRow]). 搜索框里写这次搜的词 (没有词、只按筛选浏览时写「搜索结果」), 点了回输入态改词
 * ([onEditQuery]); 筛选钮有筛选生效时带角标, 点了展开筛选面板 ([onOpenFilter]).
 *
 * 占的高度仍是电视那一行 ([TV_SEARCH_TOP_ROW_HEIGHT]: 网格与已选筛选行的位置照它算), 顶栏比它高的那一截上下各溢出一半,
 * 正好落在输入态那一行的位置.
 */
@Composable
internal fun TouchPhoneSearchResultsHeader(
    keywords: String,
    hasFilters: Boolean,
    titleFocusRequester: FocusRequester,
    onEditQuery: () -> Unit,
    onOpenFilter: () -> Unit,
    onFallbackFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pill = MaterialTheme.colorScheme.surfaceContainerHigh
    val content = MaterialTheme.colorScheme.onSurface
    Box(modifier.height(TV_SEARCH_TOP_ROW_HEIGHT).wrapContentHeight(unbounded = true)) {
        Row(
            Modifier.fillMaxWidth().height(TOUCH_PHONE_HEADER_ITEM).padding(end = TOUCH_PHONE_HEADER_SIDE_PADDING),
            horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_HEADER_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).fillMaxHeight()
                    .clip(CircleShape)
                    .background(pill)
                    // 页面别处 (筛选行、网格往上) 照旧把焦点送回搜索词
                    .focusRequester(titleFocusRequester)
                    .onFocusChanged { if (it.isFocused) onFallbackFocused() }
                    .clickable(onClick = onEditQuery)
                    .padding(horizontal = TOUCH_PHONE_HEADER_PILL_PADDING),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_HEADER_PILL_ICON_GAP),
            ) {
                Icon(Icons.Default.Search, contentDescription = null, Modifier.size(TOUCH_PHONE_HEADER_PILL_ICON), tint = content)
                Text(
                    keywords.ifBlank { stringResource(Lang.search_tv_results_all) },
                    color = content,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TouchPhoneHeaderCircle(onClick = onOpenFilter, color = pill, contentColor = content) {
                BadgedBox(badge = { if (hasFilters) Badge() }) {
                    Icon(Icons.Rounded.Tune, contentDescription = stringResource(Lang.search_tv_filter))
                }
            }
        }
    }
}
