/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.clouddrive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.models.preference.CloudDriveAccount
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.media.continuation.LineageResolution
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.mediasource.instance.createTestMediaSourceInstance
import me.him188.ani.app.platform.PlaybackRequestHints
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 分享里的资源顺着播放线索 ([DriveShareLineage]) 往下找: 记下播的那一集所在的分享文件夹, 之后查询先只列它、切集时直接从它取.
 */
class CloudDriveShareLineageTest {
    private val episode1 = video("f1", "Smoking.S01E01.mp4", parent = "d1", size = 300_000_000, token = "t1")
    private val episode3 = video("f3", "Smoking.S01E03.mp4", parent = "d1", size = 300_000_000, token = "t3")

    private var siteSearches = 0
    private var shareGone = false
    private val folderListings = mutableListOf<String>()

    private val client = mockClient { request ->
        val path = request.url.encodedPath
        when {
            request.url.host == "site.test" -> {
                siteSearches++
                reply("""{"list":[{"vod_name":"在超市后门吸烟的二人","vod_down_url":"https://share.drive.test/s/s1"}]}""")
            }

            path == "/api/share/open" -> if (shareGone) {
                reply("""{"code":404,"message":"分享已取消"}""")
            } else {
                reply("""{"code":0,"data":{"token":"st1","title":"超市后门"}}""")
            }

            path == "/api/share/list" -> {
                val folder = request.url.parameters["parent"].orEmpty()
                folderListings += folder
                when {
                    shareGone -> reply("""{"code":404,"message":"分享已取消"}""")
                    folder == TestDrive.SHARE_ROOT -> reply(listJson(dir("d1", "S01")))
                    folder == "d1" -> reply(listJson(episode1, episode3))
                    else -> reply(listJson())
                }
            }

            // 转存文件夹里已经有这一集的副本 (同名同大小), 播放时不再转存
            path == "/api/files/list" && request.url.parameters["parent"] == "save1" ->
                reply(listJson(DriveFile("saved1", fileName = "Smoking.S01E01.mp4", size = 300_000_000)))

            path == "/api/files/download" -> reply(downloadJson(request.jsonBody().strings("ids")))
            else -> error("unexpected request ${request.method.value} ${request.url}")
        }
    }

    private fun request(episode: Int) = MediaFetchRequest(
        subjectId = "571784",
        episodeId = "$episode",
        subjectNames = listOf("在超市后门吸烟的二人"),
        episodeSort = EpisodeSort(episode),
        episodeName = "",
    )

    @Test
    fun `the played share folder becomes the lineage - queried first and resolved directly`() = runTest {
        var lineage: PlaybackLineage? = null
        val test = testRegistry(
            accounts = accountsOf(CloudDriveAccount(cookie = "sid=p1", shareSaveFolderId = "save1")),
            client = { client },
            playbackLineages = { lineage },
        )
        val source = CloudDriveShareSearchMediaSource(
            "share-site",
            CloudDriveShareSearchArguments(
                name = "站点",
                drive = TestDrive.ID,
                config = DriveShareSearchConfig(
                    searchUrl = "https://site.test/search?wd={keyword}",
                    itemsPath = "list",
                    titlePath = "vod_name",
                    linkPaths = listOf("vod_down_url"),
                    maxKeywords = 1,
                    userAgent = "test",
                ),
            ),
            client.asScopedHttpClient(),
            test.registry,
        )
        val continuation = DriveEpisodeContinuation(test.registry, flowOf(listOf(createTestMediaSourceInstance(source))))
        val service = assertNotNull(test.registry.awaitService(TestDrive.ID))

        // 找字幕有超时上限, 模拟的 HTTP 跑在真线程上: 这一段用真实时间
        withContext(Dispatchers.Default) {
            suspend fun fetch(episode: Int) = source.fetch(request(episode)).results.toList().map { it.media }

            // 第一集: 没有线索, 照常搜; 线索按搜到时的位置记 (剧名与路径用来认季)
            val first = fetch(1)
            assertEquals(listOf("share-site.s1.f1", "share-site.s1.f3"), first.map { it.mediaId })
            assertEquals(1, siteSearches)
            lineage = continuation.lineageOf(first.first())
            assertEquals(
                DriveShareLineage("share-site", TestDrive.ID, DriveShareLocation("s1", "", "在超市后门吸烟的二人", "d1", listOf("S01"))),
                lineage,
            )
            assertTrue(continuation.continues(lineage!!, first.last()))
            // 能列这个分享的源启用着就打得开 (不联网); 一个都没有时打不开
            assertTrue(continuation.canOpen(lineage!!))
            assertFalse(DriveEpisodeContinuation(test.registry, flowOf(emptyList())).canOpen(lineage!!))
            val ref = assertNotNull(service.placeholders.parseShareFile(first.first().download.uri))
            val playback = service.resolveSharePlayback(ref)
            assertEquals("https://dl.drive.test/saved1", playback.url)
            // 本机数据按分享里的文件存: 转存的副本被删了重新转存, 内容还是同一个
            assertEquals("testdrive-share:s1/f1", playback.headers[PlaybackRequestHints.CACHE_KEY_HEADER])

            // 第三集在线索的文件夹里: 不去站点搜索, 也只列那一个文件夹
            folderListings.clear()
            assertEquals(listOf("share-site.s1.f1", "share-site.s1.f3"), fetch(3).map { it.mediaId })
            assertEquals(1, siteSearches)
            assertEquals(listOf("d1"), folderListings)

            // 切集时候选里没有: 直接从线索的文件夹取
            val resolved = assertIs<LineageResolution.Found>(continuation.resolve(lineage!!, request(3)))
            assertEquals("share-site.s1.f3", resolved.media.mediaId)
            assertEquals(LineageResolution.NotFound, continuation.resolve(lineage!!, request(2)))

            // 第二集文件夹里没有: 照常搜
            fetch(2)
            assertEquals(2, siteSearches)

            // 分享被取消: 线索作废, 查询照常搜
            shareGone = true
            assertEquals(LineageResolution.Gone, continuation.resolve(lineage!!, request(3)))
            assertEquals(emptyList(), fetch(3))
            assertEquals(3, siteSearches)
        }
    }

    @Test
    fun `asks to log in without login and gives nothing when the drive is not configured`() = runTest {
        val test = testRegistry(client = { client })
        fun source(drive: String) = CloudDriveShareSearchMediaSource(
            "share-site",
            CloudDriveShareSearchArguments(
                name = "站点",
                drive = drive,
                config = DriveShareSearchConfig(searchUrl = "https://site.test/search?wd={keyword}", itemsPath = "list", userAgent = "test"),
            ),
            client.asScopedHttpClient(),
            test.registry,
        )
        val notLoggedIn = assertFailsWith<CloudDriveAuthException> { source(TestDrive.ID).fetch(request(1)).results.toList() }
        assertEquals(TestDrive.ID, notLoggedIn.driveId)
        assertEquals(emptyList(), source("otherdrive").fetch(request(1)).results.toList())
        assertEquals(0, siteSearches)
    }
}
