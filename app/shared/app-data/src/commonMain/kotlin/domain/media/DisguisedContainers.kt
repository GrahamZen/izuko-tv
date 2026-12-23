/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.io.IOException
import me.him188.ani.datasources.api.Media

/**
 * 名字看不出、读了开头才知道这台设备的播放器放不了的资源: 文件名写着 `.mp4`, 里面是 MKV (见 [isContainerUnplayableOnThisPlatform]).
 *
 * iOS 上网盘原文件经本机代理播, 代理开播前本来就读开头几个字节 (见 ParallelRangePlayback), 认出来时记在这里并抛 [DisguisedContainerException],
 * 播放会话重新解析一次, 解析器 (CloudDriveMediaResolver) 见它记着就取转码流. 转码后颜色会错的 (见 [isUnplayableDisguised]) 不取, 当作不支持的格式.
 * iOS 上缓存时也一样, 靠探范围那次请求认 (见 CacheContainerCheck).
 * 不为此多发请求, 所以查资源时认不出来, 点了才知道; 认出一集后, 同一个分享里同一套文件名的其他集也算 (见 [releaseOf]).
 * 只在内存里, 应用重启后再认一次.
 */
object DisguisedContainers {
    private class Known(val mediaIds: Set<String>, val releases: Set<String>)

    private val known = MutableStateFlow(Known(emptySet(), emptySet()))

    /** 记下的内容变了就发一次 (开始收集时也发), 选源据此重筛; 值只用来比是不是同一份 */
    val changes: Flow<Any> get() = known

    /** 此刻这一份 (见 [changes]) */
    val current: Any get() = known.value

    operator fun contains(mediaId: String): Boolean = known.value.let { known ->
        mediaId in known.mediaIds || known.releases.isNotEmpty() && releaseOf(mediaId)?.let { it in known.releases } == true
    }

    /** 记下 [mediaId]; 之前没记过它 (不算同一套文件里的别集) 时返回 true. */
    fun mark(mediaId: String): Boolean {
        val release = releaseOf(mediaId)
        val old = known.getAndUpdate { if (mediaId in it.mediaIds) it else Known(it.mediaIds + mediaId, it.releases + setOfNotNull(release)) }
        return mediaId !in old.mediaIds
    }

    /**
     * 这条网盘资源属于哪一套文件: 所在的分享加上去掉集号的文件名. 一季的各集是同一次压制出来的, 容器一样.
     * 只把一两位的数字当成集号 (季号、声道数跟着去掉不要紧), `1080p` `x265` 这些留着. 名字里没几个字的 (`01.mp4`) 认不出是哪一套, 返回 null.
     */
    private fun releaseOf(mediaId: String): String? {
        val name = ProbedMediaAvFeatures.fileNameOf(mediaId) ?: return null
        if (name.count { it.isLetter() } < MIN_RELEASE_LETTERS) return null
        return mediaId.substringBeforeLast('.', "") + "/" + name.replace(EPISODE_NUMBER, "#")
    }

    private val EPISODE_NUMBER = Regex("(?<![0-9])[0-9]{1,2}(?![0-9])")
    private const val MIN_RELEASE_LETTERS = 12
}

/** 记在 [DisguisedContainers] 里、转码流也放不了的: 只有杜比视界, 网盘转码不换颜色, 放出来发紫发绿 (见 [MediaAvFeatures.isDolbyVisionOnly]). */
internal fun Media.isUnplayableDisguised(): Boolean = mediaId in DisguisedContainers && MediaAvFeatures.isDolbyVisionOnly(this)

/** 第一次认出这个资源名不副实, 要重新解析 (见 [DisguisedContainers]). */
class DisguisedContainerException(mimeType: String) : IOException("the file is actually $mimeType, which this device cannot play")
