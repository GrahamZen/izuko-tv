/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.createDirectories
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.readText
import me.him188.ani.utils.io.writeText

/**
 * 清掉这台设备上应用存的全部东西, 回到刚安装时的样子. 只有系统自己不提供「清除数据」的平台 (iOS) 登记, 用的地方拿不到就不列入口.
 */
interface AppDataEraser {
    /**
     * 记下来, 下次启动时先清空再起来, 并请用户重开应用 (见 [ManualRelaunchRestarter]).
     * 这个进程里数据库与各处配置都开着, 边用边删会被重新写回去.
     */
    fun eraseOnNextLaunch()
}

/** 做 [erase], 它会连 [file] 一起删掉; 之后把 [file] 原样放回去. 所在的文件夹多半也被删了, 一并建回来. 放不回去就算了, 不挡着启动. */
fun keepingFile(file: SystemPath, erase: () -> Unit) {
    val content = runCatching { if (file.exists()) file.readText() else null }.getOrNull()
    erase()
    if (content == null) return
    runCatching {
        file.path.parent?.inSystem?.createDirectories()
        file.writeText(content)
    }
}
