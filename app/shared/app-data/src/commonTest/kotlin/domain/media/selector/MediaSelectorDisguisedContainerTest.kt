/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import me.him188.ani.app.domain.media.DisguisedContainers
import me.him188.ani.app.domain.media.ProbedMediaAvFeatures
import me.him188.ani.app.domain.media.MediaAvFeatures
import me.him188.ani.app.domain.media.selector.testFramework.assertMedias
import me.him188.ani.app.domain.media.selector.testFramework.runSimpleMediaSelectorTestSuite
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.test.DisabledOnNative
import me.him188.ani.test.TestContainer
import kotlin.test.Test

/** 点开才认出放不了的资源 ([DisguisedContainers]): 当场排除, 不用重新搜索. */
@TestContainer
@DisabledOnNative // TODO: ContextParameters crashes on Native
class MediaSelectorDisguisedContainerTest {
    @Test
    fun `a file found to be unplayable is excluded in the list already shown`() = runSimpleMediaSelectorTestSuite(
        buildTest = {
            initSubject("孤独摇滚")
            for (id in listOf("selector.dv", "selector.plain")) {
                ProbedMediaAvFeatures.recordDriveFile(id, if (id.endsWith("dv")) "Show 01 DV.mp4" else "Show 01.mp4", MediaAvFeatures.NONE)
                mediaApi.addMedia(media(kind = MediaSourceKind.WEB, subjectName = "孤独摇滚", mediaId = id))
            }
        },
    ) {
        assertMedias { onSingle(mediaId = "selector.dv").assert(included = true) }
        DisguisedContainers.mark("selector.dv")
        DisguisedContainers.mark("selector.plain")
        assertMedias {
            onSingle(mediaId = "selector.dv").assert(included = false, exclusionReason = MediaExclusionReason.UnsupportedByPlatformPlayer)
            onSingle(mediaId = "selector.plain").assert(included = true)
        }
    }
}
