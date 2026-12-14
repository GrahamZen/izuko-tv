package me.him188.ani.app.torrent.anitorrent

import kotlinx.io.files.Path
import me.him188.ani.app.torrent.anitorrent.session.SwigTorrentAddInfo
import me.him188.ani.app.torrent.anitorrent.session.SwigTorrentHandle
import me.him188.ani.app.torrent.anitorrent.session.SwigTorrentManagerSession
import me.him188.ani.app.torrent.anitorrent.session.TorrentHandleReleasedException
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.openani.anitorrent.binding.session_settings_t
import org.openani.anitorrent.binding.session_t
import org.openani.anitorrent.binding.torrent_add_info_t
import org.openani.anitorrent.binding.torrent_handle_t
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.Test

/**
 * 用真的原生库: 句柄释放 (libtorrent 移除种子) 的同时别的线程还在调它. 不经 [SwigTorrentHandle] 的门直接调原生层,
 * 调用落在「看过有效」与「libtorrent 真正释放种子」之间时 libtorrent 抛的 C++ 异常没人接, 整个测试进程 abort.
 */
class NativeHandleReleaseRaceTest {
    @Test
    @EnabledOnOs(OS.WINDOWS)
    fun `calls on a torrent handle while it is released do not abort the process`() {
        AnitorrentLibraryLoader.loadLibraries()
        val native = session_t()
        val settings = session_settings_t()
        native.start(settings)
        val session = SwigTorrentManagerSession(native)
        val saveDir = Path(Files.createTempDirectory("handle-race").toString())
        repeat(20) {
            val handle = SwigTorrentHandle(torrent_handle_t())
            val info = SwigTorrentAddInfo(torrent_add_info_t())
            val hash = (1..40).joinToString("") { Random.nextInt(16).toString(16) }
            info.setMagnetUri("magnet:?xt=urn:btih:$hash&tr=udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce")
            check(session.startDownload(handle, info, saveDir))
            val stop = AtomicBoolean(false)
            val callers = (1..4).map {
                thread {
                    while (!stop.get()) {
                        handle.postStatusUpdates()
                        handle.getState()
                        handle.getPeers()
                        try {
                            handle.reloadFile()
                        } catch (_: IllegalStateException) {
                            // 还没有种子信息, 或已经释放 (TorrentHandleReleasedException)
                        }
                    }
                }
            }
            Thread.sleep(100)
            session.releaseHandle(handle)
            Thread.sleep(600)
            stop.set(true)
            callers.forEach { it.join() }
            check(!handle.isValid)
            check(runCatching { handle.reloadFile() }.exceptionOrNull() is TorrentHandleReleasedException)
        }
    }
}
