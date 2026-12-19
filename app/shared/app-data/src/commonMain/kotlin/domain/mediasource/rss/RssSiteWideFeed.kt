/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.rss

/**
 * RSS 源的全站最新列表地址 (见 [RssMediaSource.siteWideFeedUrl]): 搜索地址 [searchUrl] 去掉关键词, BT 站的搜索 RSS 不带关键词多半就是全站最新.
 * 关键词单独占一个查询参数的 (`?q={keyword}`) 整个参数去掉: 有的站不认空的搜索词 (`q=` 回 400 「Invalid search」), 不带这个参数才给全站列表;
 * 关键词在路径里或夹在别的值里的换成空串. 分页填第一页. 搜索地址里没有关键词为 null.
 */
internal fun rssSiteWideFeedUrlOf(searchUrl: String): String? {
    if (KEYWORD !in searchUrl) return null
    val filled = searchUrl.replace("{page}", "1")
    val query = filled.indexOf('?')
    if (query >= 0) {
        val params = filled.substring(query + 1).split('&')
        val kept = params.filterNot { it.substringAfter('=', "") == KEYWORD }
        if (kept.size < params.size) {
            val rest = kept.joinToString("&") { it.replace(KEYWORD, "") }
            val base = filled.substring(0, query)
            return if (rest.isEmpty()) base else "$base?$rest"
        }
    }
    return filled.replace(KEYWORD, "")
}

private const val KEYWORD = "{keyword}"
