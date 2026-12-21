/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.search_tv_filter
import me.him188.ani.app.ui.lang.search_tv_results_all
import me.him188.ani.app.ui.lang.touch_phone_search_clear
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_GAP
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_PILL_ICON
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_PILL_ICON_GAP
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_PILL_PADDING
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_SIDE_PADDING
import me.him188.ani.app.ui.main.TouchPhoneGlassCircle
import me.him188.ani.app.ui.main.touchPhoneGlassColors
import me.him188.ani.app.ui.main.touchPhoneTopGlass
import org.jetbrains.compose.resources.stringResource

/**
 * 手机 (isTouchPhone) 上搜索结果态的顶栏: 同输入态那一行 (照首页顶栏: 左边让出返回圆钮, 实色胶囊的搜索框, 右边筛选圆钮), 同尺寸同位置同颜色,
 * 不用电视那一行的小号玻璃胶囊 ([TvSearchTopRow]). 搜索框里写这次搜的词 (没有词、只按筛选浏览时写「搜索结果」), 点了回输入态改词
 * ([onEditQuery]); 有词时最右是清除钮 ([TouchPhoneSearchClearButton]), 点了清空回输入态并直接打字 ([onClearQuery]);
 * 筛选钮有筛选生效时带角标, 点了展开筛选面板 ([onOpenFilter]).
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
    onClearQuery: () -> Unit,
    onOpenFilter: () -> Unit,
    onFallbackFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 同首页顶栏: 搜索词胶囊与筛选钮是同底栏的玻璃 (见 touchPhoneTopGlass), 放大镜次一级、搜索词用玻璃上的内容色
    val glass = touchPhoneGlassColors()
    Box(modifier.height(TV_SEARCH_TOP_ROW_HEIGHT).wrapContentHeight(unbounded = true)) {
        Row(
            Modifier.fillMaxWidth().height(TOUCH_PHONE_HEADER_ITEM).padding(end = TOUCH_PHONE_HEADER_SIDE_PADDING),
            horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_HEADER_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).fillMaxHeight()
                    .touchPhoneTopGlass(CircleShape, glass)
                    // 页面别处 (筛选行、网格往上) 照旧把焦点送回搜索词
                    .focusRequester(titleFocusRequester)
                    .onFocusChanged { if (it.isFocused) onFallbackFocused() }
                    .clickable(onClick = onEditQuery)
                    .padding(horizontal = TOUCH_PHONE_HEADER_PILL_PADDING),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_HEADER_PILL_ICON_GAP),
            ) {
                Icon(Icons.Default.Search, contentDescription = null, Modifier.size(TOUCH_PHONE_HEADER_PILL_ICON), tint = glass.contentSecondary)
                Text(
                    keywords.ifBlank { stringResource(Lang.search_tv_results_all) },
                    Modifier.weight(1f),
                    color = glass.content,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (keywords.isNotBlank()) TouchPhoneSearchClearButton(onClear = onClearQuery, tint = glass.contentSecondary)
            }
            TouchPhoneGlassCircle(onClick = onOpenFilter) {
                BadgedBox(badge = { if (hasFilters) Badge() }) {
                    Icon(Icons.Rounded.Tune, contentDescription = stringResource(Lang.search_tv_filter))
                }
            }
        }
    }
}

/**
 * 手机搜索框最右的清除钮 (照 iOS 搜索框: 框里有字时出现的实心圆叉, 次一级的灰): 输入态与结果态的搜索词胶囊共用.
 * 点按区 [TOUCH_PHONE_SEARCH_CLEAR_TOUCH] 见方, 往右挪进胶囊的内边距, 叉的右缘与左边放大镜的左缘离胶囊边一样远. 不拿焦点.
 */
@Composable
internal fun TouchPhoneSearchClearButton(onClear: () -> Unit, tint: Color, modifier: Modifier = Modifier) {
    val label = stringResource(Lang.touch_phone_search_clear)
    Box(
        modifier
            .offset(x = (TOUCH_PHONE_SEARCH_CLEAR_TOUCH - TOUCH_PHONE_SEARCH_CLEAR_GLYPH) / 2)
            .size(TOUCH_PHONE_SEARCH_CLEAR_TOUCH)
            .focusProperties { canFocus = false }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClear),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Cancel, contentDescription = label, Modifier.size(TOUCH_PHONE_SEARCH_CLEAR_GLYPH), tint = tint)
    }
}

private val TOUCH_PHONE_SEARCH_CLEAR_GLYPH = 18.dp
private val TOUCH_PHONE_SEARCH_CLEAR_TOUCH = 32.dp
