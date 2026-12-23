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

/**
 * 首次启动引导要不要出现: 没做过就出现, 做完 (登录或跳过) 记一个标记, 之后不再出现. 设置里「重新走一遍首次引导」把标记清掉再重启应用.
 *
 * 只看标记, 不看是不是全新安装: 从旧包名迁移过来的用户是先装落地版 1.0.0 (没有引导页)、再被它强制更新上来的,
 * 按安装时间判会被当成「升级」漏掉 —— 而他们正需要引导 (检测网络、确认登录). 本包名在 1.0.0 之前没有别的版本,
 * 所以「没有标记」就等于「还没做过引导」.
 */
expect object TvOnboardingGate {
    fun isPending(context: Context): Boolean

    fun markDone(context: Context)

    /** 同 [markDone], 同步写盘: 换电视搬完设置后紧接着重启进程. */
    fun markDoneNow(context: Context)

    /** 下次启动重新走引导. 紧接着要重启进程, 所以同步写盘. */
    fun reset(context: Context)

    /**
     * 首次引导走完以后还没接上订阅的引导 ([markDone] 时记下, 接上的那一次关掉、或用不着接时 [clearSubscribeGuideDue]):
     * 登录那一步改成本地用户要重启应用, 重启以后照它接上. 换电视搬过来的 ([markDoneNow]) 不记.
     */
    fun subscribeGuideDue(context: Context): Boolean

    fun clearSubscribeGuideDue(context: Context)
}
