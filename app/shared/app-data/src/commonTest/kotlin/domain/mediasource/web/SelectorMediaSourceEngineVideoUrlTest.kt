/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.web

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import me.him188.ani.datasources.api.matcher.WebVideoMatcher
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * [SelectorMediaSourceEngine.matchWebVideo] 只把视频当视频: 路径 (查询串前) 是脚本、样式、页面、接口数据的不算 (不管源的规则怎么写),
 * 默认规则里的 mp4 / mkv / m3u8 要是路径的扩展名. 不算的接着等下一个请求 ([WebVideoMatcher.MatchResult.Continue])
 */
class SelectorMediaSourceEngineVideoUrlTest {
    // matchWebVideo 不发请求, client 只是构造 engine 用
    private val engine = DefaultSelectorMediaSourceEngine(
        HttpClient(MockEngine { respond("") }).asScopedHttpClient(),
    )
    private val defaults = SelectorSearchConfig.MatchVideoConfig()

    private fun matched(url: String, config: SelectorSearchConfig.MatchVideoConfig = defaults): String? =
        (engine.matchWebVideo(url, config, userAgent = null) as? WebVideoMatcher.MatchResult.Matched)?.video?.m3u8Url

    @Test
    fun `a player script whose name has m3u8 is not the video and the real playlist after it is`() {
        // 播放页先加载播放器脚本, 再由它请求真的播放列表
        assertIs<WebVideoMatcher.MatchResult.Continue>(engine.matchWebVideo("https://www.example.com/static/player/dyttm3u8.js", defaults, userAgent = null))
        val real = "https://cdn.example.com/20250117/4740_0f304edd/index.m3u8"
        assertEquals(real, matched(real))
    }

    @Test
    fun `with the default rule m3u8 mp4 and mkv count only as the extension of the path`() {
        assertEquals(null, matched("https://cdn.example.com/api/m3u8?id=1"))
        assertEquals(null, matched("https://cdn.example.com/a/b.mp4.part"))
        // 对照: 带查询串的、mp4、mkv 照算; 默认规则里的另外两种照旧
        for (url in listOf(
            "https://cdn.example.com/a/index.m3u8?sign=abc&t=1",
            "https://cdn.example.com/a/video.mp4",
            "https://cdn.example.com/a/video.mkv?x=1",
            "https://upos-sz-mirror.bilivideo.com/upgcxcode/1/2/3-1-30080.m4s?e=x",
        )) assertEquals(url, matched(url), url)
    }

    @Test
    fun `scripts styles pages and data are never videos whatever the rule says`() {
        val anything = SelectorSearchConfig.MatchVideoConfig(enableNestedUrl = false, matchVideoUrl = "^https://.+")
        for (url in listOf(
            "https://example.com/static/player.js?v=m3u8",
            "https://example.com/app.css",
            "https://example.com/play/1-2.html?url=a.m3u8",
            "https://example.com/api/source.json",
        )) assertEquals(null, matched(url, anything), url)
        // 对照: 自己写了规则的源, 没有扩展名的照它的规则算
        assertEquals("https://example.com/play/12345", matched("https://example.com/play/12345", anything))
    }
}
