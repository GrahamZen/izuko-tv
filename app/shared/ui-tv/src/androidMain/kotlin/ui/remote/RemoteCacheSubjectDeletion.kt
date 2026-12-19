/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import me.him188.ani.app.domain.media.cache.MediaCacheKey

/**
 * 整部删除 (`api/caches/delete-subject`) 删哪几份: 网页上确认框打开时这部番列着的那几份 ([ids]: 那几行的令牌, 见 [RemoteCacheIds]) 里此刻还在的;
 * 不是这部番 [subjectId] 的不算. 不重新列这部番此刻的全部: 确认框开着时新下好的、新开始下的那几集不删 (也就不会因此被记成跳过).
 */
internal fun <T> remoteSubjectDeletionTargets(subjectId: Int, ids: Set<String>, live: List<T>, key: (T) -> MediaCacheKey): List<T> =
    RemoteCacheIds.resolve(ids, live.filter { key(it).subjectId == subjectId.toString() }, key)
