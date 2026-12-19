/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.view

import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.rules.sameRoute
import me.him188.ani.app.domain.subscription.schedule.VersionRow
import me.him188.ani.app.domain.subscription.schedule.sameLocalRoute

/**
 * 版本列表一行对偏好的结论. 照选源服务分的组 ([Version.standing]、[Version.kindListed]) 换过来, 这里不再判偏好;
 * 换一套偏好看 (确认弹窗里改了还没保存的) 时由选源服务照那套重分.
 */
enum class VersionFit {
    /** 满足偏好 */
    PREFERRED,

    /** 没被排除, 类别不在「数据源类型的先后」里 */
    OTHER_KIND,

    /** 没被排除, 类别在先后里, 别的 (分辨率、字幕语言) 对不上 */
    NOT_PREFERRED,

    /** 这一集在这一路上的资源都被排除了 (原因见 [Version.excludedBy]) */
    EXCLUDED;

    companion object {
        fun of(version: Version): VersionFit = when (version.standing) {
            VersionStanding.PREFERRED -> PREFERRED
            VersionStanding.EXCLUDED -> EXCLUDED
            VersionStanding.NOT_PREFERRED -> if (version.kindListed) NOT_PREFERRED else OTHER_KIND
        }
    }
}

/** 正在用的那一路是怎么定的 (照订阅记录, 或弹窗里还没保存的那一份) */
enum class VersionUse {
    /** 自动: 照版本偏好挑的 */
    AUTO,

    /** 指定: 亲手选的 */
    PINNED,
}

/** 正在用的那一路 [version] 与它是怎么定的 [mode] */
data class VersionInUse(val version: PickedVersion, val mode: VersionMode)

/**
 * 版本列表的一行: 列到的那一行 [row]; 正在用的那一路这次没列到时照记录补一行 ([recorded], [row] 为 null).
 *
 * @property use 正在用的那一行是怎么定的; 别的行为 null
 * @property former 上次取消订阅前用的那一路 (订阅时标「上次使用」)
 */
data class ListedVersion(
    val row: VersionRow?,
    val recorded: PickedVersion? = null,
    val use: VersionUse? = null,
    val former: Boolean = false,
) {
    init {
        require(row != null || recorded != null) { "a listed version needs a row or the recorded version" }
    }

    /** 线索的键 (同 [PickedVersion.key]) */
    val key: String get() = row?.version?.key ?: recorded!!.key

    /** 类别 */
    val category: SourceCategory get() = row?.version?.category ?: recorded!!.kind

    /** 正在用的那一路这次没列到: 这一行是照记录补的, 对偏好的结论不知道 */
    val missing: Boolean get() = row == null

    /** 对偏好的结论; 照记录补的那一行为 null */
    val fit: VersionFit? get() = row?.version?.let(VersionFit::of)

    /** 比正在用的那一路更新更快 (只在连载中标, 见 [VersionRow.faster]) */
    val faster: Boolean get() = row?.faster == true
}

/**
 * 版本列表分好的几组: [current] = 正在用的那一路 (排最前; 这次没列到时照记录补的, 见 [ListedVersion.missing]; 不管满不满足偏好、排没排除);
 * [matched] = 直接展示的其余行: 满足偏好的、偏好以外的类别; [below] = 折起来的不满足偏好的; [excluded] = 已排除的. 每组里照版本列表的先后.
 * [local] = J1.7 本机那一路 (整部的列表、本机有这部下好的正片时, 见 [VersionListView.local]): 界面放在「自动」下面那一行, 选了就是指定它;
 * 它照常也在上面几组里自己的位置. 正在用的就是这一路时 (同组同规格在别的站上的也是, T4) 为 null.
 */
data class VersionChoices(
    val current: ListedVersion? = null,
    val matched: List<ListedVersion> = emptyList(),
    val below: List<ListedVersion> = emptyList(),
    val excluded: List<ListedVersion> = emptyList(),
    val local: ListedVersion? = null,
) {
    /** 没有能选的 (已排除的不算) */
    val isEmpty: Boolean get() = current == null && local == null && matched.isEmpty() && below.isEmpty()

    /** 类别签可见的各行; 折在「已排除」里的、顶上的本机那一路 ([local]) 不算 */
    val all: List<ListedVersion> get() = listOfNotNull(current) + matched + below

    /** 只留 [category] 这一类; null = 全部. 顶上的本机那一路 ([local]) 不跟类别走, 照留 */
    fun ofCategory(category: SourceCategory?): VersionChoices =
        if (category == null) this else VersionChoices(
            current?.takeIf { it.category == category },
            matched.filter { it.category == category },
            below.filter { it.category == category },
            excluded.filter { it.category == category },
            local,
        )

    companion object {
        val Empty = VersionChoices()
    }
}

/**
 * 把版本列表的行 [rows] (照列表的先后) 分组 (见 [VersionChoices]). 对偏好的结论照选源服务的 ([VersionFit.of]);
 * 这里只加跟订阅记录有关的: 正在用的 [inUse] 是哪一行、怎么定的, 哪一行是上次使用的 ([formerKey]; 只标, 不挪位置).
 * [inUse] 这次没列到时, [addMissing] 为 true (整部的版本列表) 照记录补一行排最前, 免得列表里看不到正在用的是哪个;
 * 单集选资源不补 (那一集上没有就是没有). [local] 是 J1.7 本机那一路 ([VersionListView.local]), 单集的为 null.
 */
fun versionChoicesOf(
    rows: List<VersionRow>,
    inUse: VersionInUse?,
    formerKey: String? = null,
    addMissing: Boolean = true,
    local: VersionRow? = null,
): VersionChoices {
    val currentKey = inUse?.version?.key
    val use = when (inUse?.mode) {
        VersionMode.AUTO -> VersionUse.AUTO
        VersionMode.PINNED -> VersionUse.PINNED
        null -> null
    }
    // 跨站并成一行的同一路照它并进来的各站的版本键认当前版本与上次使用的版本
    fun VersionRow.represents(key: String?) = key != null && (version.key == key || key in version.mergedKeys)
    fun listed(row: VersionRow) = ListedVersion(row, former = row.represents(formerKey))
    val others = rows.filterNot { it.represents(currentKey) }
    val current = rows.firstOrNull { it.represents(currentKey) }?.let { ListedVersion(it, inUse?.version, use, former = it.represents(formerKey)) }
        ?: inUse?.takeIf { addMissing }?.let { ListedVersion(row = null, recorded = it.version, use = use, former = it.version.key == formerKey) }
    // 本机那几份可能是从别的站下的: 列到了正在用的那一行就连同一个种子一起认, 没列到照记录的那一路认
    val inUseRoute = inUse?.version?.lineage as? TorrentLineage
    fun isInUse(row: VersionRow) = row.represents(currentKey) || current?.row?.let { row.version.sameLocalRoute(it.version) } == true ||
            inUseRoute != null && sameRoute(row.version.lineage, inUseRoute)
    val byFit = others.groupBy { VersionFit.of(it.version) }
    return VersionChoices(
        current = current,
        matched = (byFit[VersionFit.PREFERRED].orEmpty() + byFit[VersionFit.OTHER_KIND].orEmpty()).map(::listed),
        below = byFit[VersionFit.NOT_PREFERRED].orEmpty().map(::listed),
        excluded = byFit[VersionFit.EXCLUDED].orEmpty().map(::listed),
        local = local?.takeUnless(::isInUse)?.let(::listed),
    )
}
