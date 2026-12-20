/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.session

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.LocalPlatform
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.wall.cardMenuOccluder
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.main.TouchPhoneGlassCircle
import me.him188.ani.app.ui.lang.tv_rail_back
import me.him188.ani.utils.platform.isIos
import org.jetbrains.compose.resources.stringResource

/**
 * iOS 与手机上左上角的「返回」([TvTouchBackButton] 在这两处画成这个), 照 iOS 的写法: 向左的尖角「‹」放在圆形的半透明底上
 * (压在满幅的封面、轮播上也看得清), 按下时变淡; 手机上 (两个平台) 那个圆是同底栏的玻璃 (见 TouchPhoneGlassCircle, 按下时略放大); 点按区 [TV_IOS_BACK_TOUCH] 见方 (iOS 最小点按区 44pt)。
 * 圆心与安卓版的图标方块是同一点 (离屏幕左缘 [TV_TOUCH_BACK_START] 加半格、安全区之下 [TV_RAIL_BACK_TOP] 加半格),
 * 旁边按 [TV_TOUCH_BACK_END] 让开它的东西不用跟着挪 (圆只比方块大出去几点, 落在让开的留白里)。
 */
@Composable
internal fun TvIosBackButton(onBack: () -> Unit, modifier: Modifier = Modifier) {
    // 手机: 同底栏的玻璃圆钮 (糊页面那一层, 见 TouchPhoneGlassCircle), 位置与大小不变; 安卓上字形是向左的箭头
    if (isTouchPhone()) {
        val inset = (TV_IOS_BACK_TOUCH - TV_RAIL_ITEM_SIZE) / 2
        TouchPhoneGlassCircle(
            onClick = onBack,
            modifier = modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(start = TV_TOUCH_BACK_START - inset, top = TV_RAIL_BACK_TOP - inset)
                .focusProperties { canFocus = false },
            size = TV_IOS_BACK_CIRCLE,
            touchSize = TV_IOS_BACK_TOUCH,
            onClickLabel = stringResource(Lang.tv_rail_back),
        ) {
            if (LocalPlatform.current.isIos()) {
                Icon(Icons.Rounded.ArrowBackIosNew, contentDescription = null, Modifier.padding(end = 2.dp).size(TV_IOS_BACK_GLYPH))
            } else {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, Modifier.size(TV_TOUCH_BACK_ARROW_GLYPH))
            }
        }
        return
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val inset = (TV_IOS_BACK_TOUCH - TV_RAIL_ITEM_SIZE) / 2
    Box(
        modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(start = TV_TOUCH_BACK_START - inset, top = TV_RAIL_BACK_TOP - inset)
            .size(TV_IOS_BACK_TOUCH)
            .cardMenuOccluder()
            .focusProperties { canFocus = false }
            .clickable(interaction, indication = null, onClickLabel = stringResource(Lang.tv_rail_back), onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(TV_IOS_BACK_CIRCLE)
                .graphicsLayer { alpha = if (pressed) TV_IOS_BACK_PRESSED_ALPHA else 1f }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = TV_IOS_BACK_MATERIAL_ALPHA)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.ArrowBackIosNew,
                contentDescription = null,
                // 尖角的视觉重心偏右, 往左挪一点才显得居中
                Modifier.padding(end = 2.dp).size(TV_IOS_BACK_GLYPH),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** 点按区的边长 (iOS 最小点按区)。 */
internal val TV_IOS_BACK_TOUCH = 44.dp

/** 看得见的那个圆的直径。 */
internal val TV_IOS_BACK_CIRCLE = 38.dp

/** 尖角的大小。 */
private val TV_IOS_BACK_GLYPH = 18.dp

/** 手机上 (安卓) 玻璃圆钮里那个向左箭头的大小。 */
private val TV_TOUCH_BACK_ARROW_GLYPH = 20.dp

/** 圆底的不透明度: 透出一点底下的颜色, 深色浅色主题上都压得住字形。 */
internal const val TV_IOS_BACK_MATERIAL_ALPHA = 0.72f

/** 按下时整颗的不透明度 (iOS 按钮按下变淡)。 */
internal const val TV_IOS_BACK_PRESSED_ALPHA = 0.5f
