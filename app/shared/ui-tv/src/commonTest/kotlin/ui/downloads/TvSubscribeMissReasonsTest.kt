/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.selection.VersionMismatch
import me.him188.ani.app.domain.subscription.MissExclusion
import me.him188.ani.app.domain.subscription.VersionMiss
import kotlin.test.Test
import kotlin.test.assertEquals

/** 没有版本时那一句写清楚是哪一种 ([tvSubscribeMissLine]); 模板用好认的占位, 只看拼法 */
class TvSubscribeMissReasonsTest {
    private val texts = TvSubscribeMissTexts(
        tracking = "跟踪：%1\$s",
        others = TvCountText("%1\$d 个不合"),
        excluded = "%1\$d 个排除",
        none = "没有",
        reason = "%1\$s（%2\$s）",
        mismatch = mapOf(VersionMismatch.KIND to "类别", VersionMismatch.RESOLUTION to "分辨率", VersionMismatch.LANGUAGE to "语言"),
        resolutionFound = "分辨率%1\$s",
        exclusion = mapOf(MissExclusion.NO_SUBTITLE to "无字幕", MissExclusion.TITLE to "标题"),
    )

    private fun miss(
        others: Int = 0,
        mismatches: Set<VersionMismatch> = emptySet(),
        found: List<String> = emptyList(),
        excluded: Int = 0,
        excludedBy: Set<MissExclusion> = emptySet(),
        waiting: Boolean = false,
    ) = VersionMiss(1, found, waiting, others = others, mismatches = mismatches, excluded = excluded, excludedBy = excludedBy)

    @Test
    fun `versions that do not fit say where they miss`() {
        assertEquals("13 个不合（类别）", tvSubscribeMissLine(texts, miss(others = 13, mismatches = setOf(VersionMismatch.KIND))))
        assertEquals("2 个不合", tvSubscribeMissLine(texts, miss(others = 2)))
    }

    @Test
    fun `a resolution that does not fit is written out`() {
        assertEquals(
            "3 个不合（分辨率720P、类别）",
            tvSubscribeMissLine(texts, miss(others = 3, mismatches = setOf(VersionMismatch.KIND, VersionMismatch.RESOLUTION), found = listOf("720P", "线路1"))),
        )
    }

    @Test
    fun `only excluded versions say why they were excluded`() {
        assertEquals("1 个排除（无字幕）", tvSubscribeMissLine(texts, miss(excluded = 1, excludedBy = setOf(MissExclusion.NO_SUBTITLE))))
    }

    @Test
    fun `version summary keeps context for exclusions and falls back without a reason`() {
        val fallback = "暂无符合偏好的版本"
        val excluded = miss(excluded = 1, excludedBy = setOf(MissExclusion.NO_SUBTITLE))
        assertEquals("$fallback · 1 个排除（无字幕）", tvSubscribeMissSummary(texts, excluded, fallback))
        assertEquals("2 个不合", tvSubscribeMissSummary(texts, excluded.copy(others = 2), fallback))
        assertEquals(fallback, tvSubscribeMissSummary(texts, null, fallback))
        assertEquals(fallback, tvSubscribeMissSummary(texts.copy(none = ""), miss(), fallback))
    }

    @Test
    fun `nothing at all is said plainly and tracking shows go first`() {
        assertEquals("没有", tvSubscribeMissLine(texts, miss()))
        assertEquals("跟踪：没有", tvSubscribeMissLine(texts, miss(waiting = true)))
    }
}
