/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.download.isSameResource
import me.him188.ani.datasources.api.Media

/**
 * 更换资源列表里这一集本机的每一份都到得了 ([locals]: 照本机记录建的行, 一份一行). 同一条 (同一个编号或同一个种子, 见 [isSameResource]) 只列一行:
 * - 到得了的行 (现在订的、满足偏好的、折起来的: [TvSubscribeVersionChoices.all]) 里有它: 不另列, 那一行照按种子认标「当前下载」;
 * - 只有「已排除」里的一行是它: 那一行挪进它那一类那一节 —— 「已排除」只在有签的类别里看得到, 那一类别的都排除了时没有签, 那一行到不了;
 *   排除原因留着 ([TvSubscribeVersion.excludedBy], 行上跟在标签后面, 见 tvSubscribeVersionListRows);
 * - 都没有: 照本机记录补一行 (标 [TvSubscribeVersion.localCopy]: 同一条线索上查到的是别的种子时两行凭它分开).
 * 挪进来、补的行放进它那一类那一节: 订阅版本那一行之后、这一类别的行之前 (这一类一行都没有时排在最后, 自成一节); 不折进「不满足偏好」.
 */
internal fun tvSubscribeWithLocalCopies(choices: TvSubscribeVersionChoices, locals: List<TvSubscribeVersion>): TvSubscribeVersionChoices {
    val reachable = choices.all.mapNotNull { it.item }
    var excluded = choices.excluded
    val added = ArrayList<TvSubscribeVersion>()
    fun TvSubscribeVersion.isSameAs(media: Media) = item?.let { isSameResource(it, media) } == true
    for (local in locals) {
        val media = local.item ?: continue
        if (reachable.any { isSameResource(it, media) } || added.any { it.isSameAs(media) }) continue
        val hidden = excluded.firstOrNull { it.isSameAs(media) }
        if (hidden != null) {
            excluded = excluded - hidden
            added += hidden
        } else {
            added += local.copy(localCopy = true)
        }
    }
    if (added.isEmpty()) return choices
    val matched = choices.matched.toMutableList()
    for (row in added) {
        // 同一类的第一行之前 (前面放进来的同一类照先后排在它前面); 这一类没有行的接在最后
        val at = matched.indexOfFirst { it.kind == row.kind && it !in added }
        if (at < 0) matched += row else matched.add(at, row)
    }
    return TvSubscribeVersionChoices(choices.current, matched, choices.below, choices.currentMissing, excluded, choices.local)
}
