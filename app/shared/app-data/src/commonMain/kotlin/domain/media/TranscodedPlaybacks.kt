/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 哪些网盘资源放的是网盘转码后的视频, 不是原文件: 界面在数据源名后面写「转码」, 「播放信息」里也写一行.
 *
 * 资源本身看不出来 —— 要看账号设的播放方式、这台设备放不放得了原文件, 还有网盘给不给转码流. 解析出播放地址时才定,
 * 解析器 (CloudDriveMediaResolver) 每次都按这次的结果 [record]; 换了设置再播同一条, 记录跟着变.
 * 播缓存时资源是缓存那一条 (编号不同), 不在这里. 只在内存里.
 */
object TranscodedPlaybacks {
    private val _mediaIds = MutableStateFlow(emptySet<String>())

    /** 最近一次解析给的是转码流的那些资源 */
    val mediaIds: StateFlow<Set<String>> = _mediaIds.asStateFlow()

    operator fun contains(mediaId: String): Boolean = mediaId in _mediaIds.value

    fun record(mediaId: String, transcoded: Boolean) = _mediaIds.update { if (transcoded) it + mediaId else it - mediaId }
}
