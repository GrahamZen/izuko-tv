/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind

/**
 * 「数据源类型的先后」([MediaSelectorSettings.kindOrder]): 自动选源只选列表里的类别, 按先后一类一类挑; 空列表为不限.
 * 本机缓存与设备上的文件夹不归类 ([SourceCategory.of] 为 null), 不受限制.
 */
object KindOrder {
    /** 新用户的先后, 同已发布版本「优先的源类型」默认的在线 */
    val DEFAULT: List<SourceCategory> = listOf(SourceCategory.WEB, SourceCategory.BT, SourceCategory.DRIVE)

    /**
     * 已发布版本只存了「优先的源类型」([MediaSelectorSettings.legacyPreferKind]) 时的先后:
     * 选了的那一类在前, 其余照 [DEFAULT] 的相对顺序; 没选 (「不偏好」) 为不限.
     */
    fun fromLegacy(preferKind: MediaSourceKind?): List<SourceCategory> {
        val first = when (preferKind) {
            MediaSourceKind.WEB -> SourceCategory.WEB
            MediaSourceKind.BitTorrent -> SourceCategory.BT
            MediaSourceKind.LocalCache, null -> return emptyList()
        }
        return listOf(first) + (DEFAULT - first)
    }

    /** 把 [category] 挪到 [order] 最前, 其余先后不变; 不限时照 [DEFAULT] 补全 (只说「先 X」的地方用, 如 PikPak 建议 BT 优先) */
    fun movedFirst(order: List<SourceCategory>, category: SourceCategory): List<SourceCategory> =
        listOf(category) + (order.ifEmpty { DEFAULT } - category)

    /**
     * [media] 的类别: 上下文里有各源的类别时照它 ([MediaSelectorContext.sourceCategories]), 还不知道时按 [Media.kind] 认 (网盘的源是在线);
     * 本机缓存、上下文里没有的源 (设备上的文件夹) 为 null.
     */
    fun categoryOf(media: Media, context: MediaSelectorContext): SourceCategory? {
        if (media.kind == MediaSourceKind.LocalCache) return null
        val categories = context.sourceCategories ?: return when (media.kind) {
            MediaSourceKind.BitTorrent -> SourceCategory.BT
            else -> SourceCategory.WEB
        }
        return categories[media.mediaSourceId]
    }

    /** [media] 的类别在不在 [settings] 的先后里 (不限、不归类的都算在) */
    fun allows(media: Media, settings: MediaSelectorSettings, context: MediaSelectorContext): Boolean {
        val order = settings.effectiveKindOrder.ifEmpty { return true }
        val category = categoryOf(media, context) ?: return true
        return category in order
    }

    /**
     * 在 [category] 这一类里用 [select] 挑; 这一类没有或挑不出为 null.
     * 在线一类先在条目名相似度高的里挑 (#1521: 快速选择时别选了高阶级源里的错的、放过低阶级源里对的).
     * 几类之间、与季度全集的先后见 [MediaSelectionDecider].
     */
    fun selectFrom(
        category: SourceCategory,
        candidates: List<MaybeExcludedMedia.Included>,
        context: MediaSelectorContext,
        select: (List<MaybeExcludedMedia.Included>) -> Media?,
    ): Media? {
        val ofCategory = candidates.filter { categoryOf(it.result, context) == category }
        if (ofCategory.isEmpty()) return null
        if (category == SourceCategory.WEB) select(ofCategory.filter { it.similarity > 80 })?.let { return it }
        return select(ofCategory)
    }
}
