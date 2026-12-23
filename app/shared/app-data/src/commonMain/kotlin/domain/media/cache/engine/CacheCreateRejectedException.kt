/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import me.him188.ani.app.domain.media.resolver.UnsupportedMediaException
import me.him188.ani.utils.httpdownloader.DownloadRejection

/**
 * 建在线源缓存时视频地址那边明确拒绝了 ([rejection]: 地区、权限、链接失效、证书, 见 [DownloadRejection]): 原样再建一次结果不变.
 * 缓存页、控制台照 [rejection] 写原因; [message] 带着下载层记的原话, 给日志看.
 */
class CacheCreateRejectedException(val rejection: DownloadRejection, message: String) : Exception(message)

/** [e] 或它的原因里的那一种明确的拒绝 (见 [CacheCreateRejectedException]); 没有为 null */
fun cacheCreateRejectionOf(e: Throwable?): DownloadRejection? =
    generateSequence(e) { it.cause }.take(MAX_CAUSES).firstNotNullOfOrNull { (it as? CacheCreateRejectedException)?.rejection }

/** [e] 或它的原因说这台设备放不了这种文件 (见 [UnsupportedMediaException], [CacheContainerCheck]) */
fun isUnsupportedMedia(e: Throwable?): Boolean = generateSequence(e) { it.cause }.take(MAX_CAUSES).any { it is UnsupportedMediaException }

private const val MAX_CAUSES = 8
