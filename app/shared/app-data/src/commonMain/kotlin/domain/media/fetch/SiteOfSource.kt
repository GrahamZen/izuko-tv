/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAddedShareMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchArguments
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchMediaSource
import me.him188.ani.app.domain.mediasource.directapi.DirectApiMediaSource
import me.him188.ani.app.domain.mediasource.directapi.DirectApiMediaSourceArguments
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.app.domain.mediasource.jsonapi.JsonApiMediaSource
import me.him188.ani.app.domain.mediasource.jsonapi.JsonApiMediaSourceArguments
import me.him188.ani.app.domain.mediasource.rss.RssMediaSource
import me.him188.ani.app.domain.mediasource.rss.RssMediaSourceArguments
import me.him188.ani.app.domain.mediasource.rule.RuleMediaSource
import me.him188.ani.app.domain.mediasource.rule.RuleMediaSourceArguments
import me.him188.ani.app.domain.mediasource.web.SelectorMediaSource
import me.him188.ani.app.domain.mediasource.web.SelectorMediaSourceArguments
import me.him188.ani.app.domain.tvremote.TvDownloadsMediaSource
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.deserializeArgumentsOrNull
import me.him188.ani.datasources.ikaros.IkarosMediaSource
import me.him188.ani.datasources.jellyfin.BaseJellyfinMediaSource

/**
 * [instance] 查的是哪个站 (冷却按站记, 见 [SiteCooling]): 两个源配的是同一个站时是同一个. 照源的配置里请求的地址认 host:
 * RSS / 网页抓取 / 网盘分享搜索的搜索地址, 规则源 / JSON 接口 / 直链接口的根地址; 内置的源 (蜜柑、动漫花园) 照它的站点地址
 * ([me.him188.ani.datasources.api.source.MediaSourceInfo.websiteUrl]). 认不出 host 的 (配置不全的第三方源) 就是这个源自己
 * ([MediaSourceInstance.mediaSourceId]).
 *
 * 没有站的为 null: 不冷却、不记每站的额度, 查询中心里一个源排一队.
 * - 用用户账号查的源 (自己的网盘、加进网盘的分享、自己的媒体服务器 Jellyfin / Emby / Ikaros、配对的电视): 拒绝访问是账号的事, 不是站点在拦人;
 * - 只查固定分享、不搜站点的网盘分享搜索源 (搜索地址空): 查的是网盘;
 * - 本地缓存 ([MediaSourceKind.LocalCache]): 不联网.
 */
fun siteOf(instance: MediaSourceInstance): String? {
    val source = instance.source
    if (source is CloudDriveMediaSource || source is CloudDriveAddedShareMediaSource) return null
    if (source is BaseJellyfinMediaSource || source is IkarosMediaSource || source is TvDownloadsMediaSource) return null
    if (source.kind == MediaSourceKind.LocalCache) return null
    val config = instance.config
    val urls = when (instance.factoryId) {
        RssMediaSource.FactoryId -> listOfNotNull(config.deserializeArgumentsOrNull(RssMediaSourceArguments.serializer())?.searchConfig?.searchUrl)
        SelectorMediaSource.FactoryId -> config.deserializeArgumentsOrNull(SelectorMediaSourceArguments.serializer())?.searchConfig
            ?.let { listOf(it.searchUrl, it.rawBaseUrl) }.orEmpty()

        RuleMediaSource.FactoryId -> listOfNotNull(config.deserializeArgumentsOrNull(RuleMediaSourceArguments.serializer())?.rule?.baseUrl)
        JsonApiMediaSource.FactoryId -> listOfNotNull(config.deserializeArgumentsOrNull(JsonApiMediaSourceArguments.serializer())?.searchConfig?.baseUrl)
        DirectApiMediaSource.FactoryId -> listOfNotNull(config.deserializeArgumentsOrNull(DirectApiMediaSourceArguments.serializer())?.config?.baseUrl)
        CloudDriveShareSearchMediaSource.FactoryId -> {
            val searchUrl = config.deserializeArgumentsOrNull(CloudDriveShareSearchArguments.serializer())?.config?.searchUrl
            if (searchUrl?.isBlank() == true) return null
            listOfNotNull(searchUrl)
        }

        else -> listOfNotNull(source.info.websiteUrl)
    }
    return urls.firstNotNullOfOrNull(::hostOf) ?: instance.mediaSourceId
}

/** 地址里的 host (小写); 搜索地址里的 `{keyword}` 一类占位不影响 */
internal fun hostOf(url: String): String? = HOST.find(url.trim())?.groupValues?.get(1)?.lowercase()?.takeIf { it.isNotBlank() }

private val HOST = Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*://(?:[^@/?#{}]*@)?([^/:?#{}\s]+)""")
