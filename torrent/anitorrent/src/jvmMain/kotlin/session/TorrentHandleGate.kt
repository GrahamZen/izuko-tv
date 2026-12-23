package me.him188.ani.app.torrent.anitorrent.session

import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * 一个原生句柄进出原生层的门: 调用 ([call]) 拿读锁, 释放 ([release]) 拿写锁.
 *
 * 释放句柄让 libtorrent 移除种子以后, 种子对象在 libtorrent 自己的线程上、在不定的时刻才真正释放; 包装层每个调用都是「先看句柄有效, 再调 libtorrent」,
 * 恰好落在这两步之间的调用会让 libtorrent 抛 `invalid_torrent_handle`, 这个 C++ 异常没人接, 整个进程 abort. 所以释放要等在途的调用做完,
 * 释放以后的调用一律不进原生层, 返回调用方给的「句柄已无效」时的值.
 *
 * 写锁的持有者可以再拿读锁 (释放时同一线程回调进来也不会卡住); 拿着读锁时不能释放 (读锁不能升级成写锁).
 */
internal class TorrentHandleGate {
    private val lock = ReentrantReadWriteLock()

    @Volatile
    var released: Boolean = false
        private set

    /** 没释放时在读锁里跑 [block]; 释放了返回 [ifReleased], 不进原生层 */
    fun <R> call(ifReleased: R, block: () -> R): R = lock.read { if (released) ifReleased else block() }

    /** 没释放时在读锁里跑 [block]; 释放了跑 [ifReleased] (抛出「句柄已释放」之类) */
    fun <R> callOrElse(ifReleased: () -> R, block: () -> R): R = lock.read { if (released) ifReleased() else block() }

    /** 等在途的调用做完, 记成已释放, 再跑 [block] (让原生层移除种子); 已经释放过的不再跑. 返回这一次有没有跑 */
    fun release(block: () -> Unit): Boolean = lock.write {
        if (released) return@write false
        released = true
        block()
        true
    }
}
