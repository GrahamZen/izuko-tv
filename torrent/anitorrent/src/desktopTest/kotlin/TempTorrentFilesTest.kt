/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.torrent.anitorrent

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import me.him188.ani.app.torrent.anitorrent.test.TestAnitorrentTorrentDownloader
import me.him188.ani.app.torrent.anitorrent.test.TestTorrentAddInfo
import me.him188.ani.app.torrent.anitorrent.test.TestTorrentHandle
import me.him188.ani.app.torrent.anitorrent.test.TestTorrentManagerSession
import me.him188.ani.app.torrent.api.HttpFileDownloader
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.absolutePath
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.toKtPath
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 交给引擎的 .torrent 临时文件: 引擎读的时候在, 读完就删; 以前留下的一次清掉 */
class TempTorrentFilesTest {
    private object NoHttp : HttpFileDownloader {
        override suspend fun download(url: String): ByteArray = error("unexpected download $url")
        override fun close() {}
    }

    /** 记下引擎 startDownload 时从那个路径读到的内容; [succeeds] 为 false 时引擎说没加成 */
    private class ReadingEngine(private val succeeds: Boolean) : TestTorrentManagerSession({ _, _ -> }) {
        var path: String? = null
        var read: ByteArray? = null
        override fun startDownload(handle: TestTorrentHandle, addInfo: TestTorrentAddInfo, saveDir: Path): Boolean {
            path = addInfo.torrentFilePath
            read = File(addInfo.torrentFilePath).readBytes()
            return super.startDownload(handle, addInfo, saveDir) && succeeds
        }
    }

    private fun TestScope.downloader(engine: ReadingEngine) = object : TestAnitorrentTorrentDownloader(
        createTempDirectory("temp-torrent").toKtPath().inSystem, NoHttp, backgroundScope.coroutineContext,
    ) {
        override val native: TestTorrentManagerSession get() = engine
    }

    private val data = byteArrayOf(1, 2, 3)
    private val torrent = AnitorrentAddTorrentInfo.encode(AnitorrentAddTorrentInfo(AnitorrentTorrentData.TorrentFile(data)))

    @Test
    fun `the torrent file is deleted once the engine has read it`() = runTest {
        val engine = ReadingEngine(succeeds = true)
        downloader(engine).startDownload(torrent, backgroundScope.coroutineContext)
        assertContentEquals(data, engine.read)
        assertFalse(File(assertNotNull(engine.path)).exists())
    }

    @Test
    fun `the torrent file is deleted when the engine refuses the torrent`() = runTest {
        val engine = ReadingEngine(succeeds = false)
        assertFailsWith<IllegalStateException> { downloader(engine).startDownload(torrent, backgroundScope.coroutineContext) }
        assertFalse(File(assertNotNull(engine.path)).exists())
    }

    @Test
    fun `leftover torrent files are deleted while other files and the one in use stay`() {
        val inUse: SystemPath = TempTorrentFiles.write(data)
        val directory = File(inUse.absolutePath).parentFile
        val leftover = File(directory, "anitorrent${System.nanoTime()}.torrent").apply { writeBytes(data) }
        val others = listOf("other${System.nanoTime()}.torrent", "anitorrent${System.nanoTime()}.txt").map { File(directory, it).apply { writeBytes(data) } }
        try {
            assertTrue(TempTorrentFiles.deleteLeftovers() >= 1)
            assertFalse(leftover.exists())
            assertTrue(others.all { it.exists() })
            assertTrue(File(inUse.absolutePath).exists(), "正在交给引擎的那个不删")
            TempTorrentFiles.delete(inUse)
            assertFalse(File(inUse.absolutePath).exists())
        } finally {
            (others + leftover + File(inUse.absolutePath)).forEach { it.delete() }
        }
        assertEquals(0, TempTorrentFiles.deleteLeftovers(File(directory, "missing${System.nanoTime()}").toKtPathInSystem()))
    }

    private fun File.toKtPathInSystem(): SystemPath = toPath().toKtPath().inSystem
}
