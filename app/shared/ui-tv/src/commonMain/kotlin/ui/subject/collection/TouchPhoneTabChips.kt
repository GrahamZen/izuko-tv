/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.him188.ani.app.ui.foundation.widgets.selectedSemantics
import me.him188.ani.app.ui.main.touchPhoneGlassColors
import me.him188.ani.app.ui.main.touchPhoneTopGlass

/*
 * 手机上的一排分类胶囊 (追番页的分类、通知页与排序页的签; 照 iOS 上可横滑的筛选胶囊): 一颗颗独立的胶囊, 不再套一整条玻璃底;
 * 没选中的是同顶栏圆钮的玻璃 (见 touchPhoneTopGlass), 选中的垫正文色实底配反色字; 数量以小一号的淡字跟在名字后面.
 * 放不下时整行左右拖由调用方给 (见 touchPhoneTabRowScroll). 电视与平板照旧画 TvCollectionGlassTabBar / TvCollectionGlassTab.
 */

/** 胶囊那一排: 只管横排与间距, 高度由调用方给 (胶囊在里面竖向居中). */
@Composable
internal fun TouchPhoneTabChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(TOUCH_PHONE_TAB_CHIP_GAP),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 一颗胶囊. [dot] = 名字右上角一个红点 (有没看过的东西). 点按与焦点挂在 [modifier] 上. */
@Composable
internal fun TouchPhoneTabChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    detail: String? = null,
    dot: Boolean = false,
) {
    val glass = touchPhoneGlassColors()
    val colors = MaterialTheme.colorScheme
    // 实底只动透明度 (颜色定死是正文色): 按颜色插值的话「没有底」得写成透明黑, 淡入途中先暗一下
    val solid by animateFloatAsState(if (selected) 1f else 0f, tween(TOUCH_PHONE_TAB_CHIP_MILLIS), label = "tabChipSolid")
    val textColor by animateColorAsState(
        if (selected) colors.surface else glass.content,
        tween(TOUCH_PHONE_TAB_CHIP_MILLIS),
        label = "tabChipText",
    )
    val solidColor = colors.onSurface
    Row(
        modifier
            .selectedSemantics(selected)
            .height(TOUCH_PHONE_TAB_CHIP_HEIGHT)
            .touchPhoneTopGlass(CircleShape, glass)
            .drawBehind {
                if (solid > 0f) drawOutline(CircleShape.createOutline(size, layoutDirection, this), solidColor, alpha = solid)
            }
            .padding(horizontal = TOUCH_PHONE_TAB_CHIP_PADDING),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box {
            Text(label, color = textColor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            if (dot) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-1).dp).size(7.dp)
                        .background(colors.error, CircleShape),
                )
            }
        }
        detail?.let {
            Text(it, color = textColor.copy(alpha = textColor.alpha * 0.6f), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

private val TOUCH_PHONE_TAB_CHIP_HEIGHT = 34.dp
private val TOUCH_PHONE_TAB_CHIP_PADDING = 14.dp
private val TOUCH_PHONE_TAB_CHIP_GAP = 8.dp
private const val TOUCH_PHONE_TAB_CHIP_MILLIS = 180
