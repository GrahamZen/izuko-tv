/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.session.TV_IOS_BACK_CIRCLE
import me.him188.ani.app.ui.foundation.session.TV_IOS_BACK_TOUCH
import me.him188.ani.app.ui.foundation.tv.TouchTopBarAction
import me.him188.ani.app.ui.foundation.tv.TouchTopBarStyle

/**
 * 手机上上游页面与触屏设置顶栏的按钮, 系统不画时 (安卓手机、iOS 26 以前的 iPhone) 的样子: 同底栏的玻璃圆钮,
 * 38 的圆、44 的点按区 (同详情页左上角的返回, 见 TvIosBackButton); 灰着的字形变淡、点不了。系统画的那一版见 TouchPhoneNativeTopBarHost。
 */
internal object TouchPhoneGlassTopBarStyle : TouchTopBarStyle {
    @Composable
    override fun Button(action: TouchTopBarAction, modifier: Modifier) {
        TouchPhoneGlassCircle(
            onClick = { if (action.enabled) action.onClick() },
            modifier = modifier,
            size = TV_IOS_BACK_CIRCLE,
            touchSize = TV_IOS_BACK_TOUCH,
            onClickLabel = action.label,
        ) {
            Icon(
                action.icon,
                contentDescription = action.label,
                // 返回的尖角视觉重心偏右, 往左挪一点才显得居中
                if (action.key == "back") Modifier.padding(end = 2.dp).size(18.dp) else Modifier.size(20.dp),
                tint = LocalContentColor.current.copy(alpha = if (action.enabled) 1f else 0.38f),
            )
        }
    }
}
