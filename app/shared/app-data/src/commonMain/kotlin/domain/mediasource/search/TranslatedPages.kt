/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.search

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.xml.Document
import me.him188.ani.utils.xml.Html

/**
 * 条目服务上只有原名 (日文、英文, 没有中文名) 的一部, 在只给中文译名的站点上的页.
 *
 * 认部 ([SubjectSearchPlan.identify]) 拿页名比这一部的名字, 译名怎么比都对不上, 会被当成别的作品不打开
 * (条目只叫「椎葉さんのウラの顔 with イモートリップ」, 站上的搜索结果叫「椎葉小姐的另一面。」). 这种站的条目页标题常带原名, 所以:
 * - 判「不是」只因名字对不上的中文页名 ([SubjectSearchPlan.isTranslatedPage]), 每次搜索按站点的顺序最多开 [MAX_PAGES_PER_SEARCH] 个
 *   ([SubjectSearchPlan.pagesToOpen] 的 `openTranslated`): 条目有中文名时不开, 大多数番不多开页;
 * - 打开后按页面自己的标题 (`<title>`、`og:title`, [titlesOf]) 再认一次 ([nameAfterPageTitles]): 标题点名这一部的, 资源与搜索缓存用这一部的名字
 *   ([nameForSiteConfirmed]), 选择器按资源的条目名再认时算精确; 标题认不出的这一页不用.
 *
 * 只给打开条目页时读得到页面标题的数据源用 (网页选择器、规则源). 条目页的标题经 [remember] 按地址记下 (站点回应的记忆 `SiteSearchMemory` 只记剧集),
 * 读回记忆里的页时用 [titlesOf] 取.
 */
object TranslatedPages {
    /** 每次搜索最多为认中文译名多开几页 */
    const val MAX_PAGES_PER_SEARCH = 1

    /** 中文的名字: 有汉字, 没有假名. 只有汉字的日文名 (「銀魂」) 也算中文, 这样的条目不多开页. */
    fun isChineseTitle(text: String): Boolean = text.any { it.isHan() } && text.none { it.isKana() }

    private fun Char.isHan(): Boolean = this in '㐀'..'䶿' || this in '一'..'鿿' || this in '豈'..'﫿'

    private fun Char.isKana(): Boolean = this in 'ぁ'..'ヿ' || this in 'ㇰ'..'ㇿ' || this in 'ｦ'..'ﾟ'

    /** 页面 [document] 的标题: `<title>` 与 `og:title`, 去掉空白与重复. */
    fun titlesOf(document: Document): List<String> = listOfNotNull(
        document.select("title").firstOrNull()?.text(),
        document.select("meta[property=og:title]").firstOrNull()?.attr("content"),
    ).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** 页面源码 [html] 的标题 (同 [titlesOf]), 只解析 `<head>` 一段; 没有 `<head>` 时为空. */
    fun titlesOfHtml(html: String): List<String> {
        val start = html.indexOf("<head", ignoreCase = true).takeIf { it >= 0 } ?: return emptyList()
        val end = html.indexOf("</head>", start, ignoreCase = true).takeIf { it >= 0 } ?: return emptyList()
        return runCatching { titlesOf(Html.parse(html.substring(start, end + "</head>".length))) }.getOrDefault(emptyList())
    }

    private val lock = SynchronizedObject()

    /** 最近用过的在最后 (读写时挪到最后), 超过 [MAX_REMEMBERED] 条丢最前面的; LinkedHashMap 在 iOS 上不能继承, 不用 removeEldestEntry */
    private val titlesByUrl = LinkedHashMap<String, List<String>>()

    /** 记下地址 [url] 的条目页标题 */
    fun remember(url: String, titles: List<String>) {
        if (titles.isEmpty()) return
        synchronized(lock) {
            titlesByUrl.remove(url)
            titlesByUrl[url] = titles
            while (titlesByUrl.size > MAX_REMEMBERED) titlesByUrl.remove(titlesByUrl.keys.first())
        }
    }

    /** 记下的地址 [url] 的条目页标题; 没记过为 `null` */
    fun titlesOf(url: String): List<String>? = synchronized(lock) {
        titlesByUrl.remove(url)?.also { titlesByUrl[url] = it }
    }

    private const val MAX_REMEMBERED = 256

    internal val logger = logger<TranslatedPages>()
}

/**
 * 打开的条目页 (页名 [pageName], 地址 [pageUrl]) 用的条目名: 不是认中文译名才开的页 ([SubjectSearchPlan.isTranslatedPage]) 时就是 [pageName];
 * 是的时候按页面标题 [pageTitles] (没给时取 [TranslatedPages.remember] 记下的) 再认, 点名这一部的换成这一部的名字 ([nameForSiteConfirmed]),
 * 认不出 (或读不到标题) 时为 `null`: 这一页不用.
 */
fun SubjectSearchPlan.nameAfterPageTitles(pageName: String, pageUrl: String, pageTitles: List<String>? = null): String? {
    if (!isTranslatedPage(pageName)) return pageName
    val titles = pageTitles ?: TranslatedPages.titlesOf(pageUrl).orEmpty()
    val confirmed = titles.firstOrNull(::pageTitleNamesThisSubject)
    TranslatedPages.logger.info {
        if (confirmed != null) "Page '$pageName' is ${ownNames.firstOrNull()} by its title '$confirmed'"
        else "Page '$pageName' is not ${ownNames.firstOrNull()}: titles $titles"
    }
    return confirmed?.let(::nameForSiteConfirmed)
}
