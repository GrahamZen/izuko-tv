/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/*
 * 原生弹窗面板挂进 Compose 弹窗的入口: 公共代码拼好内容 (见 TvNativePanelContents.kt) 交给这几个, 安卓那边建原生视图.
 */

/**
 * 确认框 ([TvNativeConfirmPanelView]) 挂进 Compose 弹窗: 样子在这里按主题取 ([rememberTvNativeDialogStyle], 要在弹窗面板里调),
 * 视图只建一次, 内容 [content] 与样子的变化都走 update (焦点不丢). 事件报给 [listener] (取的是最新那一份). 高随内容.
 */
@Composable
internal expect fun TvNativeConfirmPanel(
    content: TvNativeConfirmPanelContent,
    listener: TvNativeDialogListener,
    modifier: Modifier = Modifier,
)

/**
 * 只有一个标题行的弹窗内容 ([TvNativeDialogHeaderView], 如还在读数据的那个转圈的小框): 同别的原生弹窗的标题行一个画法、在内容顶上,
 * 接着弹出的那个弹窗的标题就在同一处. 没有能聚焦的东西 (按返回由弹窗关掉). 要在弹窗面板里调.
 */
@Composable
internal expect fun TvNativeDialogHeaderBar(header: TvNativeDialogHeader, modifier: Modifier = Modifier)

/**
 * 列表框 ([TvNativeListPanelView]) 挂进 Compose 弹窗: 样子在这里按主题取 ([rememberTvNativeDialogStyle], 要在弹窗面板里调),
 * 视图只建一次, 内容 [content] 与样子的变化都走 update (焦点与滚动位置不丢). 事件报给 [listener] (取的是最新那一份).
 * 内容撑满弹窗高度的 (版本列表) 给 [modifier] 加 fillMaxHeight; 勾选网格 ([TvNativeListNav.PICK]) 高随内容, 不加.
 * 几部作品一部一页时给 [onStep]: 外面那一层 ([TvNativeEdgeStepView]) 左右键在一排里到头再按换部 (forward = 下一部, held = 按住的连发).
 */
@Composable
internal expect fun TvNativeListPanel(
    content: TvNativeListPanelContent,
    listener: TvNativeDialogListener,
    modifier: Modifier = Modifier,
    onStep: ((forward: Boolean, held: Boolean) -> Unit)? = null,
)

/**
 * 选项框 ([TvNativeOptionPanelView]) 挂进 Compose 弹窗: 样子在这里按主题取 ([rememberTvNativeDialogStyle], 要在弹窗面板里调),
 * 视图只建一次, 内容 [content] 与样子的变化都走 update (焦点与滚动位置不丢). 事件报给 [listener] (取的是最新那一份; 聚焦的那颗也报,
 * 见 [TvNativeDialogListener.onFocused]).
 * 高随内容, 最高照弹窗给的高 (放不下时只有行区滚).
 */
@Composable
internal expect fun TvNativeOptionPanel(
    content: TvNativeOptionPanelContent,
    listener: TvNativeDialogListener,
    modifier: Modifier = Modifier,
)
