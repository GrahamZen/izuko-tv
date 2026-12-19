/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

/** O10b 换文件 ([SubscriptionCommands.changeEpisodeFile]) 办得怎么样 */
enum class EpisodeFileChange {
    /** 办成了: 这一集记下你挑的文件 (本机那一份改用了它, 或照它另下), 换下来的照你认的配给了那几集 */
    CHANGED,

    /** 办成了: 认集时本机已下好的所选文件转给了起点, 不另下 */
    DELIVERED,

    /**
     * 这一集本机这条资源的那一份不认就要删 (在网盘、在片库而你没把它认给哪一集): 什么都没记.
     * 界面弹红字确认 (写明会删掉那一份再照你挑的文件下), 点了再带 `deleteCopy = true` 调一次
     */
    NEEDS_DELETE,

    /** 带着 `deleteCopy` 时那一份删不成 (BT 服务没连上之类): 什么都没记、不建 */
    NOT_DELETED,

    /** 问完以后本机变了 (这一串里哪一集的那一份变了): 什么都没动, 界面照此刻重新问 */
    STALE,

    /** 这一串里有文件在播: 什么都没动 */
    PLAYING,

    /** 这一串里片库那几份正在搬: 什么都没动 */
    LIBRARY_MOVING,

    /** 没存下: 办到一半出错 (已原样还原), 或记录写不进 */
    NOT_SAVED,
}
