/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.avatar.AvatarImage
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_account
import me.him188.ani.app.ui.user.SelfInfoUiState
import org.jetbrains.compose.resources.stringResource

/**
 * 手机页面顶上那些玻璃按钮 (返回、首页顶栏的通知 / 搜索框 / 时间表、详情页的投屏、搜索页那一行…) 糊的页面那一层, 同底栏 (见 [touchPhoneGlass]):
 * 页面在自己的内容上挂 `hazeSource`, 顶上的按钮画在内容外面 (挂在内容里面的糊不到它自己所在的那一层)。
 * null = 按钮后面只有页面底色 (没有东西从下面滚过, 如搜索页、时间表顶上那一行): 不糊, 只垫玻璃那层淡色, 看起来同样透。
 */
internal val LocalTouchPhoneGlassHaze = staticCompositionLocalOf<HazeState?> { null }

/** 顶上玻璃按钮的那块玻璃: 同底栏的玻璃 ([touchPhoneGlass]), 糊 [LocalTouchPhoneGlassHaze]; 没有可糊的页面时只垫淡色。 */
@Composable
internal fun Modifier.touchPhoneTopGlass(shape: Shape, colors: TouchPhoneGlassColors = touchPhoneGlassColors()): Modifier =
    touchPhoneGlass(LocalTouchPhoneGlassHaze.current, shape, colors, noHaze = colors.tint)

/**
 * 顶上一颗圆形玻璃按钮 (直径 [size], 默认同首页顶栏那一行 [TOUCH_PHONE_HEADER_ITEM]; 点按区 [touchSize] 见方, 比圆大时多出的那圈落在留白里,
 * 如左上角的返回: 38 的圆、44 的点按区): 玻璃见 [touchPhoneTopGlass], 字形用玻璃上的内容色 (同底栏的图标); 按下时略放大 (iOS 的玻璃按钮按下是鼓起来, 不是变淡)。
 */
@Composable
internal fun TouchPhoneGlassCircle(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = TOUCH_PHONE_HEADER_ITEM,
    touchSize: Dp = size,
    onClickLabel: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = touchPhoneGlassColors()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) TOUCH_PHONE_GLASS_PRESSED_SCALE else 1f, spring(dampingRatio = 0.6f, stiffness = 600f))
    Box(
        modifier
            .size(touchSize)
            .clickable(interaction, indication = null, role = Role.Button, onClickLabel = onClickLabel, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .touchPhoneTopGlass(CircleShape, colors),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalContentColor provides colors.content) { content() }
        }
    }
}

/** 玻璃按钮按下时放大到多少 (同 iOS 26 的玻璃按钮按住时鼓起来那么多)。 */
internal const val TOUCH_PHONE_GLASS_PRESSED_SCALE = 1.15f

/**
 * 顶上一组玻璃按钮 (同 iOS 顶栏里并成一块的几颗): 一块胶囊玻璃 (高 [TOUCH_PHONE_HEADER_ITEM]), 里面一排 [TouchPhoneGlassGroupButton]。
 * 玻璃见 [touchPhoneTopGlass], 字形用玻璃上的内容色。
 */
@Composable
internal fun TouchPhoneGlassGroup(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val colors = touchPhoneGlassColors()
    Row(
        modifier.height(TOUCH_PHONE_HEADER_ITEM).touchPhoneTopGlass(CircleShape, colors).padding(horizontal = TOUCH_PHONE_GLASS_GROUP_PADDING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.content) { content() }
    }
}

/** [TouchPhoneGlassGroup] 里的一颗: 宽 [TOUCH_PHONE_GLASS_GROUP_ITEM]、高同那一行; [label] 给读屏。 */
@Composable
internal fun RowScope.TouchPhoneGlassGroupButton(
    onClick: () -> Unit,
    label: String,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.width(TOUCH_PHONE_GLASS_GROUP_ITEM).height(TOUCH_PHONE_HEADER_ITEM)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** 一组里每颗的宽, 与胶囊两头多留的空 (图标离胶囊边与离圆钮边差不多)。 */
private val TOUCH_PHONE_GLASS_GROUP_ITEM = 44.dp
private val TOUCH_PHONE_GLASS_GROUP_PADDING = 2.dp

/**
 * 顶上的头像 (各标签最上面一页的右上角, 点了开账户面板): 圆形玻璃里放头像; 没登录或没有头像时是人形图标 (照玻璃上的内容色)。
 */
@Composable
internal fun TouchPhoneAvatarButton(selfInfo: SelfInfoUiState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val loggedIn = selfInfo.selfInfo != null && selfInfo.isSessionValid != false
    val avatarUrl = selfInfo.selfInfo?.avatarUrl?.takeIf { loggedIn && it.isNotBlank() }
    TouchPhoneGlassCircle(onClick, modifier, onClickLabel = stringResource(Lang.touch_phone_account)) {
        AvatarImage(
            url = avatarUrl,
            modifier = Modifier.size(TOUCH_PHONE_AVATAR).clip(CircleShape)
                .then(if (avatarUrl == null) Modifier else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)),
            colorFilter = if (avatarUrl == null) ColorFilter.tint(LocalContentColor.current) else null,
        )
    }
}

/** 头像在玻璃圆钮里的直径 (圆钮 44, 四周留一圈玻璃)。 */
private val TOUCH_PHONE_AVATAR = 34.dp
