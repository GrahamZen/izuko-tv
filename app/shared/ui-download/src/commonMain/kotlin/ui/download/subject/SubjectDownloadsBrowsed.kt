/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.download.subject

import kotlinx.coroutines.flow.first
import me.him188.ani.app.domain.media.fetch.MediaFetchSession
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowsePick

/**
 * 手动查找点了一集 [pick], 当作 [episodeId] 要下载的资源: 条目的其他集按在同一线路里的位置生成资源一并交给会话, 选集时可以勾选.
 * 下载页自己的手动查找与手机投屏时从手机上点的 (RemotePhoneDownloads) 共用.
 */
suspend fun SubjectDownloadsPresenter.selectBrowsed(episodeId: Int, fetchSession: MediaFetchSession, pick: ManualBrowsePick) {
    val others = fetchSession.request.first().episodes
        .filter { it.episodeId != episodeId.toString() }
        .mapNotNull { pick.createMediaFor(it.sort) }
    selectMedia(episodeId, pick.media, others)
}
