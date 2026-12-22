/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import platform.Foundation.NSBundle

/**
 * 编包时写进 Info.plist 的版本号与 git 信息 (app/ios 的 patchInfoPlist): iOS 上 [AniBuildConfig] 的这几样从这里读, 不编进 Kotlin ——
 * 同一份代码不管从哪个提交、按什么版本号编, 编出来的 framework 都一样, 发版打 tag 时全优化的链接 (要几个小时) 直接用之前编好的。
 * 键名同 patchInfoPlist 写的。
 */
internal object IosBundleInfo {
    /**
     * 完整版本号 (如 `1.0.9-alpha04`, 检查更新拿它比)。没有这一项时 (没经 patchInfoPlist 的包) 退回系统的版本号
     * (`CFBundleShortVersionString`, 去掉了「-」后面那段)。
     */
    val versionName: String
        get() = string(VERSION_NAME).ifEmpty { string("CFBundleShortVersionString") }

    /** Info.plist 里 [key] 那一项; 没有为空串 (同安卓与桌面上取不到 git 信息时) */
    fun string(key: String): String = NSBundle.mainBundle.objectForInfoDictionaryKey(key) as? String ?: ""

    const val VERSION_NAME = "AniVersionName"
    const val GIT_BRANCH = "AniGitBranch"
    const val GIT_COMMIT_SHA = "AniGitCommitSha"
    const val GIT_COMMIT_TIME = "AniGitCommitTime"
}
