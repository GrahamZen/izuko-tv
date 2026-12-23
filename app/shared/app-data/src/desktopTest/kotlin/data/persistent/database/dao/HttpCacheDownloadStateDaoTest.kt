/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.persistent.database.dao

import androidx.room.Room
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.utils.httpdownloader.DownloadId
import me.him188.ani.utils.httpdownloader.DownloadState
import me.him188.ani.utils.httpdownloader.DownloadStatus
import me.him188.ani.utils.httpdownloader.MediaType
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

class HttpCacheDownloadStateDaoTest {
    private val dir = Files.createTempDirectory("http-cache-dao")

    @AfterTest
    fun cleanup() {
        dir.toFile().deleteRecursively()
    }

    // 内存里的数据库只有一个连接, 分不出读写, 所以用文件
    @Test
    fun `listing all records does not wait for a write in progress`() = runBlocking {
        val database = Room.databaseBuilder<AniDatabase>(dir.resolve("test.db").toString())
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.Default)
            .build()
        try {
            val dao = database.httpCacheDownloadStateDao()
            dao.upsert(state("a"))

            val writing = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val writer = launch(Dispatchers.Default) {
                database.useWriterConnection { connection ->
                    connection.immediateTransaction {
                        writing.complete(Unit)
                        finish.await()
                    }
                }
            }
            writing.await()
            val listed = withTimeoutOrNull(5.seconds) { dao.listAll().map { it.downloadId.value } }
            finish.complete(Unit)
            writer.join()
            assertEquals(listOf("a"), listed)
        } finally {
            database.close()
        }
    }

    private fun state(id: String) = DownloadState(
        downloadId = DownloadId(id), url = "https://download.example.com/a.mp4", relativeOutputPath = "/a.mp4",
        segments = emptyList(), totalSegments = 0, downloadedBytes = 0, timestamp = 0, status = DownloadStatus.DOWNLOADING,
        relativeSegmentCacheDir = "/s", requestHeaders = emptyMap(), mediaType = MediaType.MP4,
    )
}
