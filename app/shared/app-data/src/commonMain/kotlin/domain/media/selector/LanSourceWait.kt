/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchResult
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.media.fetch.isFinal
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 自动选源等本机与局域网上的媒体库 (数据源的位置 `MediaSource.location` 不是在线的, 如 Emby、Jellyfin) 查完.
 *
 * 媒体库与在线源同时查. 在线源先给出能选的资源时, 媒体库还在查就先不选在线的 ([holds]), 从这次选源开始最多等 [CAP]:
 * 媒体库查完 (有没有这一集都一样)、查失败、或等够了就照常选. 媒体库上的资源本来就排在在线的前面 (见 [localFileCandidate]),
 * 查到了就选它, 不用等. 缓存与本机 / 局域网上的资源不拦.
 *
 * 最近 [FAILURE_MEMORY] 里查失败过的 (服务器关着、连不上) 不等, 免得每次开播都白等; 查成功一次就恢复.
 * 记的是数据源 id, 同一种媒体库的几个服务器共用一个 id, 也就一起记.
 *
 * 配对的设备 (见 TvDownloadsMediaSource) 平时就有来往, 在不在由那边告诉 ([setAway]): 不在的一直不等, 一有来往就恢复.
 *
 * 没有启用这样的数据源时什么都不影响.
 */
internal object LanSourceWait {
    /** 从这次选源开始, 最多为媒体库等这么久 */
    val CAP = 5.seconds

    /** 查失败过的媒体库这么久里不等 */
    val FAILURE_MEMORY = 10.minutes

    private val lock = SynchronizedObject()
    private val failedAt = HashMap<String, Long>()
    private val away = HashSet<String>()

    /** 配对的设备 [mediaSourceId] 此刻不在 ([away], 选源时不等它) / 在 (之前查失败过的也恢复) */
    fun setAway(mediaSourceId: String, away: Boolean): Unit = synchronized(lock) {
        if (away) {
            if (this.away.add(mediaSourceId)) logger.info { "LAN source $mediaSourceId is away, not waiting for it" }
        } else {
            if (this.away.remove(mediaSourceId)) logger.info { "LAN source $mediaSourceId is back" }
            failedAt.remove(mediaSourceId)
        }
    }

    fun isAway(mediaSourceId: String): Boolean = synchronized(lock) { mediaSourceId in away }

    /** 这一部的查询里有本机或局域网上的媒体库 */
    fun hasLanSources(sources: List<MediaSourceFetchResult>): Boolean = sources.any { it.isLanLibrary }

    private val MediaSourceFetchResult.isLanLibrary: Boolean
        get() = location != MediaSourceLocation.Online && kind != MediaSourceKind.LocalCache

    private val MediaSourceSelectionSnapshot.isLanLibrary: Boolean
        get() = location != MediaSourceLocation.Online && kind != MediaSourceKind.LocalCache

    /** 记下媒体库这次查的结果: 失败的 [FAILURE_MEMORY] 里不等, 成功的恢复 */
    fun observe(sources: List<MediaSourceSelectionSnapshot>, now: Long = currentTimeMillis()) {
        val lan = sources.filter { it.isLanLibrary }
        if (lan.isEmpty()) return
        synchronized(lock) {
            for (source in lan) {
                when (source.state) {
                    is MediaSourceFetchState.Failed -> if (failedAt.put(source.mediaSourceId, now) == null) {
                        logger.info { "LAN source ${source.mediaSourceId} failed, not waiting for it for $FAILURE_MEMORY" }
                    }

                    is MediaSourceFetchState.Succeed -> failedAt.remove(source.mediaSourceId)
                    else -> {}
                }
            }
        }
    }

    /** 还在查、要等的媒体库: 没查完 (暂停的不算, 它不会自己接着查), 最近没查失败过, 是配对的设备时此刻在 */
    fun pending(sources: List<MediaSourceSelectionSnapshot>, now: Long = currentTimeMillis()): List<MediaSourceSelectionSnapshot> =
        sources.filter { it.isLanLibrary && !it.state.isFinal && !recentlyFailed(it.mediaSourceId, now) }

    /** 要先不选 [media]: 它在线上, 而媒体库还在查 */
    fun holds(media: Media, sources: List<MediaSourceSelectionSnapshot>, now: Long = currentTimeMillis()): Boolean =
        media.location == MediaSourceLocation.Online && pending(sources, now).isNotEmpty()

    private fun recentlyFailed(mediaSourceId: String, now: Long): Boolean = synchronized(lock) {
        if (mediaSourceId in away) return true
        val at = failedAt[mediaSourceId] ?: return false
        if (now - at < FAILURE_MEMORY.inWholeMilliseconds) return true
        failedAt.remove(mediaSourceId)
        false
    }

    /** 测试用: 忘掉查失败过的 */
    internal fun reset() = synchronized(lock) {
        failedAt.clear()
        away.clear()
    }

    internal val logger = logger<LanSourceWait>()
}
