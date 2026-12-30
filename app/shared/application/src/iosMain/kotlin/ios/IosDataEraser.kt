/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ios

import kotlinx.cinterop.ExperimentalForeignApi
import me.him188.ani.app.platform.AppDataEraser
import me.him188.ani.app.platform.ManualRelaunchRestarter
import me.him188.ani.app.platform.keepingFile
import me.him188.ani.app.ui.debugconsole.debugConsoleStateFile
import me.him188.ani.utils.io.SystemSupportDir
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSUserDefaults
import platform.UserNotifications.UNUserNotificationCenter

/**
 * iOS 没有「清除数据」, 应用自己清 (见 [AppDataEraser]): 沙盒里放东西的几个目录、本机偏好、排好的系统通知.
 * 只留调试控制台的地址 (只有 debug 包有这个文件), 清完之后电脑上原来的地址照样能用.
 */
internal object IosDataEraser : AppDataEraser {
    override fun eraseOnNextLaunch() {
        NSUserDefaults.standardUserDefaults.run {
            setBool(true, forKey = KEY_ERASE)
            synchronize() // 用户接着就从后台关掉应用
        }
        ManualRelaunchRestarter.restart()
    }

    /** 应用启动时最先调: 日志、数据库、配置都还没打开. */
    @OptIn(ExperimentalForeignApi::class)
    fun eraseIfRequested() {
        val defaults = NSUserDefaults.standardUserDefaults
        if (!defaults.boolForKey(KEY_ERASE)) return
        UNUserNotificationCenter.currentNotificationCenter().run {
            removeAllPendingNotificationRequests()
            removeAllDeliveredNotifications()
        }
        keepingFile(debugConsoleStateFile(SystemSupportDir)) {
            val files = NSFileManager.defaultManager
            for (directory in DIRECTORIES) {
                val path = "${NSHomeDirectory()}/$directory"
                files.contentsOfDirectoryAtPath(path, error = null)?.forEach { files.removeItemAtPath("$path/$it", error = null) }
            }
        }
        // 「要清空」的记号也在本机偏好里, 放最后: 中途退出的话下次启动接着清
        NSBundle.mainBundle.bundleIdentifier?.let { defaults.removePersistentDomainForName(it) }
    }

    private const val KEY_ERASE = "izuko.erase_on_launch"

    /** 沙盒里存东西的目录 (目录本身是系统建的, 只删里面的) */
    private val DIRECTORIES = listOf(
        "Documents",
        "Library/Application Support",
        "Library/Caches",
        "Library/Cookies",
        "Library/HTTPStorages",
        "Library/WebKit",
        "tmp",
    )
}
