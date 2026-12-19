/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.datasources.api.Media

/**
 * [SourceSelectionService.pickOnLineage] / [SourceSelectionService.pickOnPinned] / [SourceSelectionService.pickPreferred] 的结果:
 * 选源器的上下文在时限内没准备好 ([NotReady]: 还说不准有没有, 准备好再判), 或挑完了 ([Done], 挑不出时 [Done.media] 为 null).
 */
sealed interface LineagePick {
    data object NotReady : LineagePick

    /** [outsidePreference]: 没挑出来, 而有没被排除的、只是不满足偏好 (只有 [SourceSelectionService.pickPreferred] 给) */
    data class Done(val media: Media?, val outsidePreference: Boolean = false) : LineagePick
}
