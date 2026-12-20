/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.TouchTextSelection

/**
 * 可选文本容器: 长按 (鼠标划) 选中、复制里面的字. 正文、标题这类会有人想复制的字都套它; 电视遥控器形态上退化成普通容器.
 *
 * [SelectionContainer] 自己就是一个焦点落点 (见 `SelectionManager.modifier`), 于是**每一块可选文本都要停一下**. 遥控器上没有指针,
 * 选文本这件事在那里做不到, 一屏十几处说明文字却全要停一下, 夹在中间的按钮就很难摸到, 所以那里不建这个容器.
 * 触屏上 ([LocalTvTouchInputEnabled]) 用 [TouchTextSelection]: 点别处收掉选中, 接着键盘时不在字上停.
 *
 * 字本身能点的照旧挂 clickable: 长按是选中, 点一下是点它. 里面放多块字时自己排 (这里像 Box 一样叠着放); 「全选」选的是整个容器里的字.
 */
@Composable
fun AniSelectionContainer(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    when {
        LocalTvTouchInputEnabled.current -> TouchTextSelection(modifier) { content() }
        LocalAniUiBehavior.current.focusDrivenNavigation -> Box(modifier) { content() }
        else -> SelectionContainer(modifier) { content() }
    }
}
