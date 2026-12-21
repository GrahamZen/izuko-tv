/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.onboarding

import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.checkIsDesktop

/** 存成数据目录里的一个标记文件 (同安卓存本机偏好: 启动时同步读). */
actual object TvOnboardingGate {
    private fun marker(context: Context) = context.checkIsDesktop().dataDir.resolve("tv_onboarding.done")

    actual fun isPending(context: Context): Boolean = !marker(context).exists()

    actual fun markDone(context: Context) {
        marker(context).run { parentFile?.mkdirs(); writeText("") }
    }

    actual fun markDoneNow(context: Context) = markDone(context)

    actual fun reset(context: Context) {
        marker(context).delete()
    }

    // 电脑版没有订阅界面, 也就没有要接上的订阅引导
    actual fun subscribeGuideDue(context: Context): Boolean = false

    actual fun clearSubscribeGuideDue(context: Context) {}
}
