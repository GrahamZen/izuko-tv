/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 一集的资源列表顶上那一句末尾说长按: 更换资源的多一句合集能看、能换匹配的文件; 更改版本的列的是整部的版本, 只说长按查看详情.
 */
class TvSubscribeEpisodeVersionsHintTest {
    private val texts = TvEpisodeVersionsHintTexts(
        scope = "更改适用于整部作品。",
        change = "已下载的剧集会保留，正常进行的下载不受影响。",
        decided = "仅更换本集资源。订阅版本保持不变。",
        ask = "仅用于本集。订阅的版本设置不变。",
        stop = "当前下载将停止，未完成的文件将删除。",
        longPress = "长按查看详情；合集可查看并更换匹配的文件。",
        changeLongPress = "长按查看详情。",
        pair = "%1\$s%2\$s",
    )

    @Test
    fun `the replace list ends with the long press sentence about batch files`() {
        assertEquals(
            "仅更换本集资源。订阅版本保持不变。长按查看详情；合集可查看并更换匹配的文件。",
            tvSubscribeEpisodeVersionsHint(change = false, decided = true, stops = false, texts),
        )
        assertEquals(
            "仅用于本集。订阅的版本设置不变。长按查看详情；合集可查看并更换匹配的文件。",
            tvSubscribeEpisodeVersionsHint(change = false, decided = false, stops = false, texts),
        )
    }

    @Test
    fun `the stop sentence comes before the long press sentence`() {
        assertEquals(
            "仅更换本集资源。订阅版本保持不变。当前下载将停止，未完成的文件将删除。长按查看详情；合集可查看并更换匹配的文件。",
            tvSubscribeEpisodeVersionsHint(change = false, decided = true, stops = true, texts),
        )
    }

    @Test
    fun `changing the subscription version explains the scope before the download impact`() {
        assertEquals(
            "更改适用于整部作品。已下载的剧集会保留，正常进行的下载不受影响。长按查看详情。",
            tvSubscribeEpisodeVersionsHint(change = true, decided = true, stops = true, texts),
        )
    }

    @Test
    fun `english sentences are joined with a space`() {
        val english = TvEpisodeVersionsHintTexts(
            scope = "This change applies to the entire title.",
            change = "Downloaded and downloading episodes aren’t affected.",
            decided = "Only this episode’s release changes. The subscribed version stays.",
            ask = "Only for this episode. The subscription’s version setting stays.",
            stop = "The current download stops and the chosen release is used.",
            longPress = "Long-press for details; for a batch, you can also see and change the matched file.",
            changeLongPress = "Long-press for details.",
            pair = "%1\$s %2\$s",
        )
        assertEquals(
            "This change applies to the entire title. Downloaded and downloading episodes aren’t affected. Long-press for details.",
            tvSubscribeEpisodeVersionsHint(change = true, decided = true, stops = false, english),
        )
    }
}
