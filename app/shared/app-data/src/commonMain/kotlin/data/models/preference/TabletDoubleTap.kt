/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.models.preference

import kotlinx.serialization.Serializable

/**
 * 平板模式的播放页双击画面做什么. 电视上不起作用.
 *
 * @see VideoScaffoldConfig.tabletDoubleTap
 */
@Serializable
enum class TabletDoubleTap {
    /** 画面横分三列 (同 YouTube): 双击左边后退、右边快进, 中间播放 / 暂停; 时长未知时两侧也是播放 / 暂停. */
    SIDE_SEEK,

    /** 双击哪里都是播放 / 暂停 (同哔哩哔哩), 不跳进度. */
    PLAY_PAUSE,
}
