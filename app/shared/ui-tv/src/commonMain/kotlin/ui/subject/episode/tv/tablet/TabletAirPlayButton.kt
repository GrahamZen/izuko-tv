/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.runtime.Composable

/**
 * 播放器右上角的「隔空播放」(AirPlay, 只有 iPhone / iPad): 系统的选设备按钮, 点了出系统的设备列表, 选了 Apple TV 等设备画面就投过去,
 * 按钮跟着投没投换颜色 (都是系统管)。安卓没有, 不画。遥控电视时不放 (画面本来就在电视上, 见调用处)。
 *
 * 经本机代理播的资源 (网盘多连接、改写过的 HLS) 地址是这台设备上的 127.0.0.1, 投过去的设备取不到, 放不了; 系统不让应用挑哪些能投, 照样列。
 */
@Composable
internal expect fun TabletAirPlayButton(sizes: TabletControlSizes)
