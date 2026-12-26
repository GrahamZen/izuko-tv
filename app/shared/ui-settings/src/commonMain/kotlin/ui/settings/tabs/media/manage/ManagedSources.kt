/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.runtime.Immutable
import androidx.compose.ui.state.ToggleableState
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAddedShareMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchMediaSource
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscription
import me.him188.ani.app.ui.settings.tabs.media.source.MediaSourcePresentation
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation

/** 列表里写的类型, 「按类型」分组也按它 */
internal enum class ManagedSourceType { ONLINE, DRIVE, BT, LAN, LOCAL }

/** 「列表」里的一个数据源 */
@Immutable
internal data class ManagedSource(
    val id: String,
    val info: MediaSourceInfo,
    val type: ManagedSourceType,
    val enabled: Boolean,
    /** 来自哪个订阅; 自己添加的为 null */
    val subscriptionId: String?,
    val subscriptionName: String?,
) {
    val name: String get() = info.displayName
    val tier: Int? get() = info.tier?.value?.toInt()
}

internal fun MediaSourcePresentation.toManagedSource(subscriptionNames: Map<String, String>) = ManagedSource(
    id = instanceId,
    info = info,
    type = managedSourceType(factoryId, instance.source.location, instance.source.kind),
    enabled = isEnabled,
    subscriptionId = ownerSubscriptionId,
    subscriptionName = ownerSubscriptionId?.let { subscriptionNames[it].orEmpty() },
)

/**
 * 订阅在这几页里的名字: 作者写了名称就用它, 没写时用链接. 放在 GitHub 上的链接只留「作者/仓库/文件」, 去掉每条都一样的域名与分支.
 */
internal val MediaSourceSubscription.shortName: String
    get() {
        metadata?.name?.ifBlank { null }?.let { return it }
        val path = url.substringAfter("://")
        val parts = path.removePrefix(GITHUB_RAW).split('/')
        // 作者/仓库/分支/…/文件
        return if (path.startsWith(GITHUB_RAW) && parts.size >= 4) "${parts[0]}/${parts[1]}/${parts.last()}" else path
    }

private const val GITHUB_RAW = "raw.githubusercontent.com/"

private val DriveFactories = setOf(
    CloudDriveMediaSource.FactoryId,
    CloudDriveShareSearchMediaSource.FactoryId,
    CloudDriveAddedShareMediaSource.FactoryId,
)

internal fun managedSourceType(factoryId: FactoryId, location: MediaSourceLocation, kind: MediaSourceKind): ManagedSourceType = when {
    // 自己加的本地文件夹与 WebDAV 也是网盘那一套, 照它们在哪写
    location == MediaSourceLocation.Local -> ManagedSourceType.LOCAL
    location == MediaSourceLocation.Lan -> ManagedSourceType.LAN
    factoryId in DriveFactories -> ManagedSourceType.DRIVE
    kind == MediaSourceKind.BitTorrent -> ManagedSourceType.BT
    kind == MediaSourceKind.LocalCache -> ManagedSourceType.LOCAL
    else -> ManagedSourceType.ONLINE
}

internal enum class ManagedSourceFilter { ALL, ENABLED, DISABLED }

internal enum class ManagedSourceGrouping { NONE, ORIGIN, TIER, TYPE }

/** 一组是什么: 哪个订阅 (null = 自己添加的)、哪个层级 (null = 没写层级)、哪种类型 */
@Immutable
internal sealed interface ManagedSourceGroupKey {
    /** 记收起了哪几组用 */
    val id: String

    data class Origin(val subscriptionId: String?, val name: String?) : ManagedSourceGroupKey {
        override val id: String get() = "origin:${subscriptionId.orEmpty()}"
    }

    data class Tier(val tier: Int?) : ManagedSourceGroupKey {
        override val id: String get() = "tier:${tier ?: ""}"
    }

    data class Type(val type: ManagedSourceType) : ManagedSourceGroupKey {
        override val id: String get() = "type:${type.name}"
    }
}

@Immutable
internal data class ManagedSourceGroup(val key: ManagedSourceGroupKey, val sources: List<ManagedSource>) {
    val enabledCount: Int get() = sources.count { it.enabled }
    val enabledState: ToggleableState get() = toggleStateOf(enabledCount)

    fun selectedState(selected: Set<String>): ToggleableState = toggleStateOf(sources.count { it.id in selected })

    private fun toggleStateOf(count: Int) = when (count) {
        0 -> ToggleableState.Off
        sources.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
}

/** 留下符合筛选、搜索 (名字、说明、来源里有这几个字) 的; [subscriptionId] 不为 null 时只留这个订阅的. 先后不变. */
internal fun List<ManagedSource>.filterSources(filter: ManagedSourceFilter, query: String, subscriptionId: String?): List<ManagedSource> {
    val keyword = query.trim()
    return filter { source ->
        when (filter) {
            ManagedSourceFilter.ALL -> true
            ManagedSourceFilter.ENABLED -> source.enabled
            ManagedSourceFilter.DISABLED -> !source.enabled
        } && (subscriptionId == null || source.subscriptionId == subscriptionId) &&
            (keyword.isEmpty() || listOfNotNull(source.name, source.info.description, source.subscriptionName).any { it.contains(keyword, ignoreCase = true) })
    }
}

/**
 * 分组, 组里的先后不变 (先后就是优先级). 按来源时自己添加的在最前, 订阅照各自第一个数据源的先后; 按层级时越优先的越前,
 * 没写层级的在最后; [ManagedSourceGrouping.NONE] 不分, 返回空.
 */
internal fun List<ManagedSource>.groupSources(grouping: ManagedSourceGrouping): List<ManagedSourceGroup> {
    val groups = when (grouping) {
        ManagedSourceGrouping.NONE -> return emptyList()
        ManagedSourceGrouping.ORIGIN -> groupBy { ManagedSourceGroupKey.Origin(it.subscriptionId, it.subscriptionName) }.toList()
            .sortedBy { (key, _) -> key.subscriptionId != null }

        ManagedSourceGrouping.TIER -> groupBy { ManagedSourceGroupKey.Tier(it.tier) }.toList()
            .sortedBy { (key, _) -> key.tier ?: Int.MAX_VALUE }

        ManagedSourceGrouping.TYPE -> groupBy { ManagedSourceGroupKey.Type(it.type) }.toList()
            .sortedBy { (key, _) -> key.type }
    }
    return groups.map { (key, sources) -> ManagedSourceGroup(key, sources) }
}
