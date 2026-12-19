/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

/**
 * 进程起来时 (界面的 Activity 创建时、「后台保持连接」的常驻服务被系统重启时, 都经 TvRemoteControl.ensureStarted; 主线程) 接上通知中心:
 * 没有界面时订阅跟着状态的通知 (新剧集、已完结、要处理的事等, 见 TvSubscribeNoticeSources) 也照常算、记下发过的那一批、写判定的日志,
 * 控制台与手机遥控看到的是此刻的, 进了界面也不用等第一次算. 电视模式与平板模式都接 (平板模式在 [attachTabletSystemNotices] 里已先接上, 这里不重复).
 */
internal fun attachBackgroundNotices() {
    TvNotices.install()
}
