/*
 * Copyright (C) 2024 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.torrent.anitorrent.session

import me.him188.ani.app.torrent.anitorrent.HandleId
import me.him188.ani.app.torrent.api.TorrentHandleState
import me.him188.ani.app.torrent.api.files.FilePriority
import me.him188.ani.app.torrent.api.peer.PeerInfo
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.openani.anitorrent.binding.PeerInfoList
import org.openani.anitorrent.binding.torrent_handle_t
import org.openani.anitorrent.binding.torrent_info_t

/**
 * 原生句柄. 进原生层的调用都过 [gate]: 释放 ([release], 见 [TorrentHandleGate]) 以后一律不进原生层,
 * [isValid] 为 false, [getState] 为 null, [getPeers] 为空, [reloadFile] 抛 [TorrentHandleReleasedException], 其余什么都不做.
 */
class SwigTorrentHandle(
    internal val native: torrent_handle_t,
) : TorrentHandle {
    private val gate = TorrentHandleGate()

    override val id: HandleId get() = native.id
    override val isValid: Boolean get() = gate.call(false) { native.is_valid }

    /** 等在途的调用做完再交给 [block] (让原生层移除种子); 之后的调用都不进原生层 */
    internal fun release(block: (torrent_handle_t) -> Unit) {
        gate.release { block(native) }
    }

    override fun postStatusUpdates() = gate.call(Unit) {
        native.post_status_updates()
    }

    override fun postSaveResume() = gate.call(Unit) {
        native.post_save_resume()
    }

    override fun resume() = gate.call(Unit) {
        native.resume()
    }

    override fun setFilePriority(index: Int, priority: FilePriority) = gate.call(Unit) {
        native.set_file_priority(index, priority.toLibtorrentValue())
    }

    // 桌面端的原生库是上游 0.2.0, 没有这个函数
    override fun discardFile(index: Int, fastResumePath: String): Boolean {
        val result = try {
            gate.call(null) { native.discard_file(index, fastResumePath) } ?: return false
        } catch (_: UnsatisfiedLinkError) {
            return false
        }
        when {
            result == 0 -> return true
            result >= 1000 -> {
                logger.warn { "[$id] discard_file($index) forgot the pieces but kept the space: errno ${result - 1000}" }
                return true
            }

            else -> {
                logger.warn { "[$id] discard_file($index) left the file as it was: $result (errno, or -1 invalid / -2 unsupported)" }
                return false
            }
        }
    }

    override fun hasDiscardableData(index: Int): Boolean = try {
        gate.call(false) { native.has_discardable_data(index) }
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    // 桌面端的原生库是上游 0.2.0, 没有这个函数
    override fun reconnectPeers(): Boolean = try {
        gate.call(false) {
            native.reconnect_peers()
            true
        }
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    override fun getState(): TorrentHandleState? {
        val state = gate.call(-1) { native._state }
        if (state == -1) {
            // 当关闭 session 时, 还会 set 文件优先级为 IGNORE, 导致 libtorrent 认为任务已经完成, 触发 [onTorrentFinished]. 
            // 但是此时 session 已经关闭, 调用 native get session 就会出错.
            // 示例日志:
            /*
2024-11-20 22:47:38,170 [DEBUG] AnitorrentDownloadSession: [5768824][TorrentDownloadControl] Prioritizing pieces: [5, 6, 8, 9, 10, 11, 12, 14, 15, 16, 17, 18, 19, 20, 21, 22, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42]
2024-11-20 22:47:40,486 [INFO ] EpisodePlayHistoryRepository: save or update play progress EpisodeHistory(episodeId=1353857, positionMillis=6355)
2024-11-20 22:47:40,488 [INFO ] VlcjVideoPlayerState: clearVideoSource: Cleaning up player
2024-11-20 22:47:40,488 [INFO ] AnitorrentEntry: [5768824] Close handle [Up to 21°C] Re：從零開始的異世界生活 第三季 - 08 (Baha 1920x1080 AVC AAC MP4) [CE8CEA36].mp4, remove priority request
2024-11-20 22:47:40,488 [INFO ] AnitorrentEntry: [5768824] Set file priority to IGNORE: [Up to 21°C] Re：從零開始的異世界生活 第三季 - 08 (Baha 1920x1080 AVC AAC MP4) [CE8CEA36].mp4
2024-11-20 22:47:40,488 [DEBUG] SeekableInputCallbackMedia: Closing CallbackMedia me.him188.ani.app.videoplayer.io.SeekableInputCallbackMedia@17ac9432
2024-11-20 22:47:40,489 [INFO ] AnitorrentDownloadSession: [5768824] closing
2024-11-20 22:47:41,028 [INFO ] AnitorrentDownloadSession: [5768824] onTorrentFinished
             */
            // 所以返回 null 表示 session 已经关闭
            return null
//            error("Failed to get state, native returned -1 (session is invalid)")
        }
        return TorrentHandleState.entries[state]
    }

    override fun reloadFile(): TorrentDescriptor = gate.callOrElse({ throw TorrentHandleReleasedException(id) }) {
        val res = native.reload_file()
        if (res != torrent_handle_t.reload_file_result_t.kReloadFileSuccess) {
            throw IllegalStateException("Failed to reload file, native returned $res")
        }
        val info = native.get_info_view()
        SwigTorrentDescriptor(
            info ?: throw IllegalStateException("Failed to get info view, native get_info_view returned null"),
        )
    }

    override fun getPeers(): List<PeerInfo> = gate.call(emptyList()) {
        val peerInfoList = PeerInfoList()
        native.get_peers(peerInfoList)
        peerInfoList.map { SwigPeerInfo(it) }
    }

    override fun setPieceDeadline(index: Int, deadline: Int) = gate.call(Unit) {
        native.set_piece_deadline(index, deadline)
    }

    override fun clearPieceDeadlines() = gate.call(Unit) {
        native.clear_piece_deadlines()
    }

    override fun addTracker(tracker: String, tier: Short, failLimit: Short) = gate.call(Unit) {
        native.add_tracker(tracker, tier, failLimit)
    }

    override fun getMagnetUri(): String? = gate.call(null) { native.make_magnet_uri() }?.takeIf { it.isNotBlank() }
}

class SwigTorrentDescriptor(
    private val native: torrent_info_t,
) : TorrentDescriptor {
    override val name: String
        get() = native.name
    override val fileCount: Int
        get() {
            val count = native.file_count()
            if (count > Int.MAX_VALUE.toLong()) {
                error("File count is too large to fit into Int: $count")
            }
            return count.toInt()
        }

    override fun fileAtOrNull(index: Int): TorrentFileInfo? = native.file_at(index)?.let(::SwigTorrentFileInfo)

    override val numPieces: Int
        get() = native.num_pieces
    override val lastPieceSize: Long
        get() = native.last_piece_size.toUInt().toLong()
    override val pieceLength: Long
        get() = native.piece_length.toUInt().toLong()
}

private val logger = logger<SwigTorrentHandle>()

private fun FilePriority.toLibtorrentValue(): Short = when (this) {
    FilePriority.IGNORE -> 0
    FilePriority.LOW -> 1
    FilePriority.NORMAL -> 4
    FilePriority.HIGH -> 7
}