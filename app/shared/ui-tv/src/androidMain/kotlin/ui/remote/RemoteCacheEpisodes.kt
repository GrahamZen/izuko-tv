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

/*
 * 控制台缓存页只数集: 一集可以有几份下载 (换资源再下一份、旧的不动), 页上凡是写「N 集」的地方 (番名那一行的已完成几集、顶上几集缓存与几集下载中、
 * 整部删除与多选删除的确认、操作后的提示) 都照集数写, 不提份数; 删、停、继续照旧对选中 (或确认时列着) 的每一份做. 同电视「下载」页.
 */

/** 一集的身份: 哪部作品的哪一集 (同一集的几份资源不同、身份相同). 网页上每一份带着它 (`ep`), 多选时照它数集 */
internal fun remoteEpisodeId(key: MediaCacheKey): String = "${key.subjectId}/${key.episodeId}"

/** [items] (几份下载) 一共是几集 */
internal fun <T> remoteEpisodeCount(items: Collection<T>, keyOf: (T) -> MediaCacheKey): Int =
    items.mapTo(HashSet()) { remoteEpisodeId(keyOf(it)) }.size

/** 一部作品下载的集数: [episodes] 集, 其中 [done] 集有一份下好了 */
internal class RemoteEpisodeTally(val episodes: Int, val done: Int)

internal fun <T> remoteEpisodeTally(items: Collection<T>, keyOf: (T) -> MediaCacheKey, completed: (T) -> Boolean): RemoteEpisodeTally =
    RemoteEpisodeTally(
        episodes = remoteEpisodeCount(items, keyOf),
        done = remoteEpisodeCount(items.filter(completed), keyOf),
    )
