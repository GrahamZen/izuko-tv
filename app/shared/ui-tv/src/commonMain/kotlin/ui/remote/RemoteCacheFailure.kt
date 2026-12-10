/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import me.him188.ani.app.domain.media.cache.engine.cacheCreateRejectionOf
import me.him188.ani.utils.httpdownloader.DownloadRejection

/**
 * 控制台里缓存建不成的原因 (接在「缓存失败：」后面): 视频地址那边明确拒绝的 (地区、权限、链接失效、证书; 见 [cacheCreateRejectionOf])
 * 写成一句话, 别的照异常原话.
 */
internal fun cacheFailureCause(e: Throwable): String = when (cacheCreateRejectionOf(e)) {
    DownloadRejection.REGION_DENIED -> tr("视频服务器拒绝了当前地区的访问")
    DownloadRejection.FORBIDDEN -> tr("视频服务器拒绝了访问")
    DownloadRejection.NOT_FOUND -> tr("视频链接已失效")
    DownloadRejection.CERTIFICATE_UNTRUSTED -> tr("这台设备不信任视频服务器的证书")
    null -> e.message ?: e::class.simpleName.orEmpty()
}
