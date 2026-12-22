/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.ui.unit.dp

/* 原生弹窗面板的尺寸与深浅: 视图照这些画, 订阅弹窗的 Compose 画法同用这几个值. */

/** 弹窗里次要的字 (说明、一行底下的小字): 正文色压到这么淡. 订阅弹窗的 Compose 画法同用这个值. */
internal const val TV_NATIVE_DIALOG_MUTED_ALPHA = 0.72f

/** 胶囊与列表行的圆角. */
internal val TV_NATIVE_CHIP_RADIUS = 10.dp

/** 胶囊左右留白. */
internal val TV_NATIVE_CHIP_PADDING = 14.dp

/** 胶囊字前带勾 / 先后 / 转圈时左边距收窄, 让勾贴近胶囊左缘. */
internal val TV_NATIVE_CHIP_MARKED_START = 10.dp

/** 胶囊字前的勾与转圈多大. */
internal val TV_NATIVE_CHIP_MARK_SIZE = 16.dp

/** 胶囊字前写第几的小圆多大. */
internal val TV_NATIVE_CHIP_BADGE_SIZE = 18.dp

/** 点开 / 当场做的胶囊的描边多深. */
internal const val TV_NATIVE_CHIP_OUTLINE_ALPHA = 0.45f

/** 选项胶囊没选中时的淡底多深. */
internal const val TV_NATIVE_CHIP_IDLE_ALPHA = 0.06f

/** 列表一行至少多高 (同弹窗按钮的高). */
internal val TV_NATIVE_CHOICE_ROW_MIN_HEIGHT = 44.dp

/** 一行几颗胶囊 (版本列表在线那一类一个源一行) 左边写名字那一栏多宽. */
internal val TV_NATIVE_CHIP_ROW_LABEL_COLUMN = 170.dp

/** 列表里铺浅底的那一行 (现在订的) 没聚焦时的底多深. */
internal const val TV_NATIVE_CHOICE_HIGHLIGHT_ALPHA = 0.1f

/** 列表里压淡的行 (不满足偏好的) 没聚焦时字压到这么淡. */
internal const val TV_NATIVE_CHOICE_DIM_ALPHA = 0.55f

/** 一行行聚焦才铺底的列表外面的内边距: 行自带左右 12, 外面少给 12, 行里的字跟别的弹窗的内容对齐. */
internal val TV_NATIVE_DIALOG_LIST_PADDING = 12.dp

/** 标题行右边那一排往里收多少: 同内容的左右内边距, 胶囊的右缘与内容的右缘齐. */
internal val TV_NATIVE_DIALOG_TRAILING_INSET = 24.dp

/** 标题行右边那段淡字最宽多宽 (两行, 再长省略). */
internal val TV_NATIVE_DIALOG_NOTE_MAX_WIDTH = 360.dp

/** 选项弹窗内容的左右内边距 (面板自己的内边距之外, 比标题缩进一截). 订阅弹窗的 Compose 画法同用这个值. */
internal val TV_NATIVE_DIALOG_PADDING_H = 24.dp

/** 选项弹窗内容的上下内边距. */
internal val TV_NATIVE_DIALOG_PADDING_V = 12.dp

/** 选项一行左边写这一项的那一栏多宽 (「同一集别处有缓存时」「取消订阅时的下载内容」放得下). */
internal val TV_NATIVE_OPTION_ROW_LABEL_WIDTH = 150.dp

/** 选项行与行之间. */
internal val TV_NATIVE_OPTION_ROW_GAP = 6.dp

/** 分隔线的深浅 (相对正文色). */
internal const val TV_NATIVE_DIVIDER_ALPHA = 0.12f

/** 一排按钮之间. */
internal val TV_NATIVE_BUTTON_GAP = 12.dp

/** 弹窗动作按钮左右内边距 (同 AniFocusActionButton). */
internal val TV_NATIVE_BUTTON_PADDING_H = 24.dp

/** 勾选框聚焦底色比框 (框 20dp, 四周自带 2dp) 多出的那圈. */
internal val TV_NATIVE_CHECK_FOCUS_PAD = 2.dp

/** 勾选框聚焦底色那圈的圆角 (与框同心). */
internal val TV_NATIVE_CHECK_FOCUS_RADIUS = 6.dp

/** 勾选网格一项的高: 一般的、紧凑的 (选项上百的)、两行的. */
internal val TV_NATIVE_CHECK_ITEM_HEIGHT = 46.dp
internal val TV_NATIVE_CHECK_ITEM_HEIGHT_DENSE = 32.dp
internal val TV_NATIVE_CHECK_ITEM_HEIGHT_TWO_LINES = 56.dp
