/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.storage

import me.him188.ani.app.data.persistent.database.dao.TorrentCacheEpisodeEntity
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata

/**
 * 认集时一集在 BT 存储里改成的样子 (见 [TorrentMediaCacheStorage.changeEpisodeRecords]): [origin] 这条资源 (它的种子文件夹) 的这一集照 [metadata],
 * 改成取 [record] 记的文件; [record] 为 null = 这一集这条资源在这个存储里不再有一份
 */
internal class EpisodeRecordChange(val origin: Media, val metadata: MediaCacheMetadata, val record: TorrentCacheEpisodeEntity?)
