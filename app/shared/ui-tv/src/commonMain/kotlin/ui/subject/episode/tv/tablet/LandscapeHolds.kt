/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

/**
 * 此刻有几处要横屏 (见 [TabletLandscapeLock]). 一个播放页换到另一个时新的那页先要、旧的那页后放, 所以按个数算:
 * 还有一处要就保持横屏, 一处都没有了才回到平时的方向. 只在主线程上用.
 */
internal class LandscapeHolds {
    private var count = 0

    /** 有没有哪一处要横屏. */
    val held: Boolean get() = count > 0

    /** 多一处要横屏; 返回 true = 之前没有, 该转过去了. */
    fun acquire(): Boolean = count++ == 0

    /** 一处不要了; 返回 true = 一处都没有了, 该转回来了. */
    fun release(): Boolean {
        check(count > 0) { "release without acquire" }
        return --count == 0
    }

    companion object {
        /** 整个应用一份: 屏幕方向只有一个. */
        val app = LandscapeHolds()
    }
}
