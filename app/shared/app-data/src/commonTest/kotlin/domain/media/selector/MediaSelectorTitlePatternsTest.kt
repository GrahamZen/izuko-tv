/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import me.him188.ani.app.domain.media.selector.testFramework.assertMedias
import me.him188.ani.app.domain.media.selector.testFramework.runSimpleMediaSelectorTestSuite
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.test.DisabledOnNative
import me.him188.ani.test.TestContainer
import kotlin.test.Test

/**
 * 选源过滤里的标题规则: 用户写的标题排除 / 包含 ([me.him188.ani.app.data.models.preference.MediaPreference.excludedTitlePatterns]),
 * 光盘原盘 ([isDiscImageTitle]).
 */
@TestContainer
@DisabledOnNative // TODO: ContextParameters crashes on Native
class MediaSelectorTitlePatternsTest {
    @Test
    fun `titles with an excluded keyword are filtered out with their own reason`() = runSimpleMediaSelectorTestSuite(
        buildTest = {
            initSubject("孤独摇滚")
            preferenceApi.savedDefaultPreference.value =
                preferenceApi.savedDefaultPreference.value.copy(excludedTitlePatterns = listOf("繁"))
            mediaApi.addMedia(
                media(kind = MediaSourceKind.WEB, subjectName = "孤独摇滚", originalTitle = "[组] 孤独摇滚 01 [繁體]", mediaId = "dmhy.cht"),
                media(kind = MediaSourceKind.WEB, subjectName = "孤独摇滚", originalTitle = "[组] 孤独摇滚 01 [简体]", mediaId = "dmhy.chs"),
            )
        },
    ) {
        assertMedias {
            // 繁简都认: 写的是「繁」, 标题里是「繁」
            onSingle(mediaId = "dmhy.cht").assert(included = false, exclusionReason = MediaExclusionReason.ExcludedTitle)
            onSingle(mediaId = "dmhy.chs").assert(included = true)
        }
    }

    @Test
    fun `when keywords are required titles matching none of them are filtered out`() = runSimpleMediaSelectorTestSuite(
        buildTest = {
            initSubject("孤独摇滚")
            preferenceApi.savedDefaultPreference.value =
                preferenceApi.savedDefaultPreference.value.copy(requiredTitlePatterns = listOf("1080P", "ANi"))
            mediaApi.addMedia(
                media(kind = MediaSourceKind.WEB, subjectName = "孤独摇滚", originalTitle = "孤独摇滚 01 [1080P]", mediaId = "web.hd"),
                media(kind = MediaSourceKind.WEB, subjectName = "孤独摇滚", originalTitle = "孤独摇滚 01 [720P]", mediaId = "web.sd"),
                // 在线源的线路名在字幕组那一栏
                media(kind = MediaSourceKind.WEB, subjectName = "孤独摇滚", originalTitle = "孤独摇滚 01", alliance = "ANi", mediaId = "web.ani"),
            )
        },
    ) {
        assertMedias {
            onSingle(mediaId = "web.hd").assert(included = true)
            onSingle(mediaId = "web.sd").assert(included = false, exclusionReason = MediaExclusionReason.ExcludedTitle)
            onSingle(mediaId = "web.ani").assert(included = true)
        }
    }

    @Test
    fun `cached media is not filtered by title keywords`() = runSimpleMediaSelectorTestSuite(
        buildTest = {
            initSubject("孤独摇滚")
            preferenceApi.savedDefaultPreference.value =
                preferenceApi.savedDefaultPreference.value.copy(excludedTitlePatterns = listOf("繁"))
            mediaApi.addMedia(
                media(
                    kind = MediaSourceKind.LocalCache,
                    location = MediaSourceLocation.Local,
                    subjectName = "孤独摇滚",
                    originalTitle = "[组] 孤独摇滚 01 [繁體]",
                ),
            )
        },
    ) {
        assertMedias {
            single().assert(included = true)
        }
    }

    @Test
    fun `disc images are not playable by episode`() = runSimpleMediaSelectorTestSuite(
        buildTest = {
            initSubject("孤独摇滚")
            mediaApi.addMedia(
                media(kind = MediaSourceKind.BitTorrent, subjectName = "孤独摇滚", originalTitle = "[BDMV] 孤独摇滚 Vol.1", mediaId = "dmhy.bdmv"),
                // 完结番的 BT 单集另有规则藏掉, 这里用在线源比
                media(kind = MediaSourceKind.WEB, subjectName = "孤独摇滚", originalTitle = "[组] 孤独摇滚 01 [1080P]", mediaId = "web.ep"),
            )
        },
    ) {
        assertMedias {
            onSingle(mediaId = "dmhy.bdmv").assert(included = false, exclusionReason = MediaExclusionReason.UnsupportedByPlatformPlayer)
            onSingle(mediaId = "web.ep").assert(included = true)
        }
    }
}
