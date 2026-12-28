/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertTrue

/**
 * 「从某某网盘挑」面板: 页面用到的文案都在, 都有译文; 每个网盘一个按钮, 请求都带着网盘 id.
 */
class RemoteCloudDrivePicksTest {
    private val page = renderRemoteControlPage(
        initialTab = "player",
        searchFormHtml = "",
        requestSectionHtml = "",
    )

    private val table = REMOTE_I18N_TABLE.associateBy { it.zh }

    private val webKeys = listOf(
        "从{0}选择…",
        "从{0}选择",
        "文件夹",
        "作为本集播放",
        "清除这个位置",
        "搜索网盘",
        "番名或文件夹名",
        "自动匹配不正确时在这里选择：点视频，作为本集播放；或打开存放这部作品的文件夹，点「设为作品文件夹」，之后每一集都从这里查找。点字幕文件（.ass、.srt 等），用于电视上正在播放的视频。选择的位置只用于这个网盘账号。",
        "用于正在播放的视频",
        "正在播放的视频的字幕",
        "暂无，点下面列表中的字幕文件即可添加",
        "移除这条字幕",
        "搜索",
        "浏览网盘根目录",
        "这部作品的搜索名，点一下直接搜索",
        "还没登录{0}",
        "先在「数据源」页登录{0}",
        "这部作品的网盘位置",
        "尚未设置",
        "网盘根目录",
        "设为作品文件夹",
        "搜索结果",
        "加载中…",
        "还有 {0} 项未列出",
        "先输入要搜的名字",
        "清除这个位置？{0}不再从这里查找这部作品",
    )

    private val serverKeys = listOf(
        "找不到这个网盘，请刷新",
        "{0}未登录或登录已失效，请在「数据源」页登录",
        "作为第 {0} 集",
        "先输入要搜的名字",
        "没有找到文件夹或视频",
        "第 {0} 季第 {1} 集",
        "第 {0} 集",
        "找不到这个文件，请重新搜索",
        "找不到这个文件夹，请重新搜索",
        "这个文件夹中没有识别出这部作品的剧集（文件名中没有集数）。可以打开文件夹，选择一个文件作为本集播放",
        "已将「{0}」设为作品文件夹，识别出第 {1} 集，没有第 {2} 集",
        "已将「{0}」设为作品文件夹，识别出第 {1} 集，正在电视上播放第 {2} 集",
        "。正在重新搜索，以加入「{0}」，电视上的视频会重新加载",
        "。没有找到「{0}」的数据源，请检查订阅",
        "已将此文件设为第 {0} 集，正在电视上播放",
        "正在电视上播放",
        "已删除",
        "电视上没有正在播放的视频",
        "只能为{0}中的视频添加字幕，电视上正在播放的视频不是",
        "已为正在播放的视频添加「{0}」，电视上的视频正在重新加载",
        "已移除这条字幕，电视上的视频正在重新加载",
    )

    @Test
    fun `web keys are used by the page and translated`() {
        for (key in webKeys) {
            assertContains(page, "T('$key'")
            assertTrue(key in table, "译文表里没有「$key」")
        }
        // 面板标题打开前是静态 HTML, 由 translateStatic 整段替换; 打开时换成这个网盘的名字
        assertContains(page, "id=\"drive-title\">从网盘选择<")
        assertTrue("从网盘选择" in table)
    }

    @Test
    fun `server keys are translated`() {
        for (key in serverKeys) assertTrue(key in table, "译文表里没有「$key」")
    }

    @Test
    fun `every drive gets its own button and requests carry the drive id`() {
        // 播放器页按服务端给的网盘列表画按钮, 打开面板时记下是哪个网盘
        assertContains(page, "data-src-drive=\"' + esc(d.id) + '\"")
        assertContains(page, "e.target.closest('[data-src-drive]')")
        // 读接口带在查询参数里, 写接口带在表单里
        assertContains(page, "var q = 'drive=' + encodeURIComponent(st.drive);")
        assertContains(page, "data.drive = st.drive;")
    }
}
