/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.web

/**
 * 源的视频地址规则匹配上以后再核一次, 是视频才算 (见 [SelectorMediaSourceEngine.matchWebVideo]); 不算的接着等下一个请求:
 * - 路径 (查询串、片段之前) 的扩展名是 .js、.css、.html、.htm、.json 的一律不算: 页面的脚本、样式、页面本身、接口数据, 不管源的规则怎么写
 *   (播放页常先加载名字里带 m3u8 的播放器脚本, 再由它请求真的播放列表);
 * - 源用的是默认的视频地址规则 ([SelectorSearchConfig.MatchVideoConfig.matchVideoUrl] 的默认值) 时, 那条规则里的 mp4 / mkv / m3u8 要是路径的扩展名;
 *   规则里另外两种 (akamaized、bilivideo.com 的地址) 照旧. 自己写了规则的源只套第一条.
 */
internal object VideoUrlCheck {
    private val NOT_VIDEO = setOf("js", "css", "html", "htm", "json")
    private val VIDEO = setOf("m3u8", "mp4", "mkv")
    private val DEFAULT_RULE = SelectorSearchConfig.MatchVideoConfig().matchVideoUrl

    /** 照规则 [rule] 匹配上的 [url] 是不是视频 */
    fun isVideo(url: String, rule: String): Boolean {
        val extension = pathExtensionOf(url)
        if (extension in NOT_VIDEO) return false
        if (rule != DEFAULT_RULE) return true
        return extension in VIDEO || "akamaized" in url || "bilivideo.com" in url
    }

    /** [url] 路径最后一段的扩展名 (小写; 查询串、片段之前); 没有为 null */
    fun pathExtensionOf(url: String): String? {
        val address = url.substringBefore('#').substringBefore('?')
        val path = address.substringAfter("://", address).substringAfter('/', "")
        val name = path.substringAfterLast('/')
        if ('.' !in name) return null
        return name.substringAfterLast('.').lowercase()
    }
}
