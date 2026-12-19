/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.os.Build

/**
 * 后台运行时「这一刻要不要起服务」的两件判断 (纯函数; 起服务的那一半在 app 模块 izukoTv 的 `SubscriptionWakeReceiver`、`AndroidTorrentServiceRevive`):
 * 订阅的唤醒闹钟把应用叫起来时要不要补起常驻服务; 订阅要着 BT 服务却一直没连上时, 能不能用 `startService` 再起一次 BT 服务.
 */
object TvBackgroundServices {
    /**
     * 订阅的唤醒闹钟响了 (进程可能是它刚叫起来的) 时要不要起常驻服务: 开着后台运行 ([TvRemoteControl.keepAliveEnabled]), 而且是安卓 11 及以下
     * (12 起后台起不了前台服务, 常驻服务只在界面在前台时起, 见 [TvRemoteControl]). 常驻服务已经在跑时再起一次没有副作用.
     */
    fun startsKeepAliveOnWake(keepAliveEnabled: Boolean, sdkInt: Int): Boolean =
        keepAliveEnabled && sdkInt < Build.VERSION_CODES.S

    /**
     * 开机后要不要起常驻服务: 开着后台运行就起. 重启会清掉唤醒闹钟, 不起的话订阅、Web 控制台都停到用户打开应用; 开机广播里系统允许起前台服务, 不分安卓版本
     */
    fun startsKeepAliveOnBoot(keepAliveEnabled: Boolean): Boolean = keepAliveEnabled

    /**
     * 这一刻能不能用 `startService` 再起 BT 服务 (没有「10 秒内要变成前台服务」的死线): 界面在前台, 或安卓 11 及以下而常驻服务在跑
     * (应用有前台服务时不算在后台, 系统允许). 安卓 12 起在后台不起, 等回到前台.
     */
    fun startsBtServiceNow(sdkInt: Int, keepAliveRunning: Boolean, inForeground: Boolean): Boolean =
        inForeground || (sdkInt < Build.VERSION_CODES.S && keepAliveRunning)
}
