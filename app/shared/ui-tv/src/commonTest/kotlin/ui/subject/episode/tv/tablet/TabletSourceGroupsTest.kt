/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.media.selector.MaybeExcludedMedia
import me.him188.ani.app.domain.media.selector.TestMatchMetadata
import me.him188.ani.app.ui.mediafetch.MediaSourceResultPresentation
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals

class TabletSourceGroupsTest {
    private fun candidate(id: String, source: String) = MaybeExcludedMedia.Included(
        createTestDefaultMedia(
            mediaId = id,
            mediaSourceId = source,
            originalUrl = "https://example.com/$id",
            download = ResourceLocation.HttpStreamingFile("https://example.com/$id.mkv"),
            originalTitle = "Title $id",
            publishedTime = 0,
            properties = createTestMediaProperties(),
            episodeRange = EpisodeRange.single(EpisodeSort(1)),
            location = MediaSourceLocation.Lan,
            kind = MediaSourceKind.WEB,
        ),
        TestMatchMetadata,
    )

    private fun source(instance: String, id: String) = MediaSourceResultPresentation(
        instanceId = instance,
        mediaSourceId = id,
        state = MediaSourceFetchState.Succeed(1),
        info = MediaSourceInfo(displayName = instance),
        kind = MediaSourceKind.WEB,
        totalCount = 1,
        isPreferred = false,
    )

    @Test
    fun `two instances reporting the same source id give one group`() {
        // 两台媒体服务器 (同一种源的两个实例) 报同一个来源编号, 只有一台搜到了
        val groups = tabletSourceGroups(
            candidates = listOf(candidate("m1", "jellyfin")),
            sources = listOf(source("home", "jellyfin"), source("office", "jellyfin")),
            only = null,
        )
        assertEquals(listOf("jellyfin"), groups.map { it.sourceId })
        // 列表的行键 (分组用来源编号) 不能重复, 不然列表一画就抛异常
        val keys = tabletSourceRows(groups, sectioned = true, collapsed = emptyMap(), webSimple = false).map { it.key }
        assertEquals(keys.distinct(), keys)
    }
}
