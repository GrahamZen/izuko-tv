/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp

/*
 * 面板弹窗叠面板弹窗 ([AniCenteredPanelDialog]) 的规矩:
 * - 同一件事的下一步尽量在原面板里换内容, 不另开窗口 (调用方自己换).
 * - 实在要叠的 (版本列表上看一个版本的详情这类): 下面那层的面板给 `stackSameFrame`, 它把自己面板的框经 [LocalAniPanelFrame] 交给内容;
 *   内容里再开的面板弹窗照这个框定宽高 (同宽同位置, 像同一张卡翻到下一页), 再往上叠的照样同框.
 * - 确认框 (删除、取消订阅这类, `confirm`) 照自己的大小盖在最上面.
 * - 叠在面板里开的面板都是实底 (下面那个面板的字不透上来); 窗外压暗照常: 系统同一时刻只有一层压暗, 在最上面那个窗口下面, 下面那层面板跟着被压暗.
 */

/** 一层面板的框 (宽 [width]、高 [height]): 叠上来的面板照它定框 (见文件头) */
@Immutable
data class AniPanelFrame(val width: Dp, val height: Dp)

/** 这一层面板交给内容的框 (见文件头); 不在给了 `stackSameFrame` 的面板 (或照它定框的面板) 里为 null */
val LocalAniPanelFrame = staticCompositionLocalOf<AniPanelFrame?> { null }
