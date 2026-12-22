/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.ui

/**
 * 等数据卡死的计时 (iOS 的 IosDataStall 每次轮询喂一次): 播放器想播、在等数据, 而已缓冲的量 [STALL_MILLIS] 一点没长, 就该请求原地重开;
 * 请求了还卡着就再等一倍久再请求, 最多隔 [MAX_STALL_MILLIS]; 缓冲又长了回到头一次的等法。
 *
 * 长没长从上一次确认长过 (或少过) 的那个量算起, 长够 [GROWTH_SECONDS] 才算: 片源慢的时候每次轮询只长一点点, 攒起来照样算在长。
 * 少了也算变过 (拖动后旧的缓冲被丢掉), 从这里重新算。换了播放项调 [reset]。
 */
internal class BufferStallClock {
    private var loaded = 0.0
    private var stalledMillis = 0L

    // 这一回要卡多久才请求: 头一次 [STALL_MILLIS], 请求了还卡着就翻倍; 缓冲又长了回到头一次
    private var waitMillis = STALL_MILLIS

    /** 最近一次请求前卡了多久 */
    var stalledFor = 0L
        private set

    /** 换了播放项: 从头算 */
    fun reset() {
        loaded = 0.0
        stalledMillis = 0L
        waitMillis = STALL_MILLIS
    }

    /**
     * @param loadedSeconds 此刻已缓冲了多少秒
     * @param waiting 播放器想播、在等数据
     * @param pollMillis 距上一次调过了多久
     * @return 这一次要不要请求重开
     */
    fun check(loadedSeconds: Double, waiting: Boolean, pollMillis: Long): Boolean {
        // 比上一次确认变过的量长了, 或者少了 (拖动后旧的缓冲被丢掉): 都从这里重新算; 没变够的不挪基准, 一点点长的攒起来算
        val changed = loadedSeconds > loaded + GROWTH_SECONDS || loadedSeconds < loaded - GROWTH_SECONDS
        if (changed) {
            loaded = loadedSeconds
            waitMillis = STALL_MILLIS
        }
        if (!waiting || changed) {
            stalledMillis = 0L
            return false
        }
        stalledMillis += pollMillis
        if (stalledMillis < waitMillis) return false
        stalledFor = stalledMillis
        stalledMillis = 0L
        waitMillis = (waitMillis * 2).coerceAtMost(MAX_STALL_MILLIS)
        return true
    }

    companion object {
        /** 等数据时缓冲这么久一点没长就算卡死 */
        const val STALL_MILLIS = 8_000L

        /** 请求过还卡着时, 下一次请求前最多等这么久 */
        const val MAX_STALL_MILLIS = 64_000L

        /** 缓冲长了这么多秒以上才算在长 */
        const val GROWTH_SECONDS = 0.05
    }
}
