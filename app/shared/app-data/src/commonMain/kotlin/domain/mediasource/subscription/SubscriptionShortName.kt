/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.subscription

/** 订阅的作者起的名字; 没起为 null */
val MediaSourceSubscription.givenName: String? get() = metadata?.name?.takeIf { it.isNotBlank() }

/** 没起名字的订阅照地址 [url] 叫什么: 去掉协议; 放在 GitHub 上的只留「作者/仓库/文件」, 去掉每条都一样的域名与分支 */
fun shortSubscriptionName(url: String): String {
    val path = url.substringAfter("://")
    val parts = path.removePrefix(GITHUB_RAW).split('/')
    // 作者/仓库/分支/…/文件
    return if (path.startsWith(GITHUB_RAW) && parts.size >= 4) "${parts[0]}/${parts[1]}/${parts.last()}" else path
}

private const val GITHUB_RAW = "raw.githubusercontent.com/"
