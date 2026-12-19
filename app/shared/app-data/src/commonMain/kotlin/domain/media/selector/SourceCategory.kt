/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAddedShareMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchMediaSource
import me.him188.ani.datasources.api.source.MediaSource
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation

/**
 * 「数据源类型的先后」([KindOrder]) 里的资源类别.
 *
 * [MediaSourceKind] 只分 BT 与在线: 网盘类的源也是 [MediaSourceKind.WEB]. 这里从源上认 ([of]), 把网盘单独算一类.
 * 本机缓存与设备上的文件夹不归类 (为 null), 不受先后限制.
 */
@Serializable
enum class SourceCategory {
    BT,
    WEB,
    DRIVE;

    /** 选源器里等哪一类查完、在线源截止时间那几处按 [MediaSourceKind] 认: 网盘的源是 [MediaSourceKind.WEB] */
    val mediaSourceKind: MediaSourceKind
        get() = when (this) {
            BT -> MediaSourceKind.BitTorrent
            WEB, DRIVE -> MediaSourceKind.WEB
        }

    companion object {
        /**
         * [source] 的类别: 自己的网盘、加进网盘的分享、网盘分享搜索为 [DRIVE]; 其余按 [MediaSource.kind].
         * 设备上的文件夹 ([MediaSourceLocation.Local]) 与本机缓存为 null.
         */
        fun of(source: MediaSource): SourceCategory? {
            if (source.location == MediaSourceLocation.Local) return null
            return when (source) {
                is CloudDriveMediaSource, is CloudDriveAddedShareMediaSource, is CloudDriveShareSearchMediaSource -> DRIVE
                else -> when (source.kind) {
                    MediaSourceKind.BitTorrent -> BT
                    MediaSourceKind.WEB -> WEB
                    MediaSourceKind.LocalCache -> null
                }
            }
        }
    }
}

/** 各数据源 (按 mediaSourceId) 的类别, 不归类的不在里面 (见 [SourceCategory.of]); 给选源器的上下文 ([MediaSelectorContext.sourceCategories]) */
fun MediaSourceManager.sourceCategoriesFlow(): Flow<Map<String, SourceCategory>> =
    allInstances.map { instances ->
        buildMap {
            for (instance in instances) {
                SourceCategory.of(instance.source)?.let { put(instance.mediaSourceId, it) }
            }
        }
    }
