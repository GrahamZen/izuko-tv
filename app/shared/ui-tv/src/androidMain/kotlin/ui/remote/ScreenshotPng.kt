/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import android.graphics.Bitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.util.zip.Adler32
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * 控制台截图各层的 PNG 编码 (见 [RemoteScreenshot]): 无损, 比系统的 `Bitmap.compress(PNG)` 快一个数量级.
 *
 * 系统编码器每一行都试几种过滤方式挑最省的、zlib 6 级、单线程, Shield 上一张 4K 帧要 4~8 秒. 这里的 PNG 只是交给手机网页合成的
 * 中间件 (手机合成后按用户选的格式重新编码), 文件大一点无所谓, 要快:
 * - 每行都用 Up 过滤 (减上一行): 视频帧和大片透明的字幕、弹幕层都压得下去;
 * - zlib 1 级;
 * - 按行切成几段, 每段用独立的 raw deflate 并行压, 段尾 SYNC_FLUSH 对齐到字节, 首尾相接就是一条合法的 deflate 流 (pigz 的做法);
 *   Adler-32 各段算各自的再合并. 每段单独成一个 IDAT 块 (PNG 允许多个 IDAT, 解码时按顺序拼起来), 校验和单独占最后一个 IDAT.
 *
 * Shield 上 4K 帧分 4 段约 0.8 秒, 文件比系统编码器的大一成左右.
 */
internal object ScreenshotPng {
    /**
     * 编一张 [width]×[height] 的 PNG. [opaque] 为 true (视频画面) 时写 RGB, 否则 RGBA.
     *
     * [readRow] 把第 y 行的非预乘 ARGB 像素读进 dst (长 [width]); 各段在 [Dispatchers.Default] 上并行, 会被几个线程同时调用.
     * 取消时在行与行之间停下. [strips] 是切成几段 (测试用; 平时按核数与行数定).
     */
    suspend fun encode(
        width: Int,
        height: Int,
        opaque: Boolean,
        strips: Int = stripCount(height),
        readRow: (y: Int, dst: IntArray) -> Unit,
    ): ByteArray {
        require(width > 0 && height > 0) { "empty image: ${width}x$height" }
        val bytesPerPixel = if (opaque) 3 else 4
        val count = strips.coerceIn(1, height)
        val parts = coroutineScope {
            (0 until count).map { i ->
                async(Dispatchers.Default) {
                    encodeStrip(
                        width = width,
                        bytesPerPixel = bytesPerPixel,
                        fromRow = height * i / count,
                        toRow = height * (i + 1) / count,
                        first = i == 0,
                        last = i == count - 1,
                        readRow = readRow,
                    )
                }
            }.awaitAll()
        }

        var adler = parts[0].adler
        for (i in 1 until parts.size) adler = adler32Combine(adler, parts[i].adler, parts[i].rawLength)
        val trailer = byteArrayOf((adler ushr 24).toByte(), (adler ushr 16).toByte(), (adler ushr 8).toByte(), adler.toByte())

        val header = ByteArray(IHDR_LENGTH).also {
            putInt(it, 0, width)
            putInt(it, 4, height)
            it[8] = 8 // 每通道 8 位
            it[9] = if (opaque) COLOR_RGB else COLOR_RGBA
            // 压缩、过滤、隔行三项都是 0
        }
        val size = SIGNATURE.size + chunkSize(header.size) + parts.sumOf { chunkSize(it.data.size()) } +
                chunkSize(trailer.size) + chunkSize(0)
        val out = ByteArray(size)
        var at = SIGNATURE.size
        SIGNATURE.copyInto(out)
        at = writeChunk(out, at, IHDR, header, 0, header.size, crcOf(IHDR, header, 0, header.size))
        for (part in parts) at = writeChunk(out, at, IDAT, part.data.bytes, 0, part.data.size(), part.crc)
        at = writeChunk(out, at, IDAT, trailer, 0, trailer.size, crcOf(IDAT, trailer, 0, trailer.size))
        at = writeChunk(out, at, IEND, ByteArray(0), 0, 0, crcOf(IEND, ByteArray(0), 0, 0))
        check(at == size)
        return out
    }

    /** 段数: 每段至少 [MIN_ROWS_PER_STRIP] 行, 最多 [MAX_STRIPS] 段, 不超过核数. */
    internal fun stripCount(height: Int): Int =
        minOf(MAX_STRIPS, Runtime.getRuntime().availableProcessors(), height / MIN_ROWS_PER_STRIP).coerceAtLeast(1)

    private class Strip(
        /** 这一段的 deflate 输出 (第一段前面带 zlib 头). */
        val data: Bytes,
        /** 「IDAT」加上 [data] 的 CRC. */
        val crc: Int,
        /** 这一段过滤后的原始字节的 Adler-32. */
        val adler: Long,
        /** 这一段过滤后的原始字节数. */
        val rawLength: Long,
    )

    private fun CoroutineScope.encodeStrip(
        width: Int,
        bytesPerPixel: Int,
        fromRow: Int,
        toRow: Int,
        first: Boolean,
        last: Boolean,
        readRow: (y: Int, dst: IntArray) -> Unit,
    ): Strip {
        val rowBytes = ByteArray(1 + width * bytesPerPixel)
        // 视频帧压到三成上下, 大片透明的层小得多
        val out = Bytes(rowBytes.size * (toRow - fromRow) / (if (bytesPerPixel == 3) 3 else 16))
        if (first) {
            out.write(0x78) // deflate, 32K 窗口
            out.write(0x01) // 最快一档, 没有预设字典; 两字节合起来是 31 的倍数
        }
        val adler = Adler32()
        val buffer = ByteArray(BUFFER_SIZE)
        var previous = IntArray(width) // 第一行的「上一行」按 PNG 规定当全 0
        var current = IntArray(width)
        if (fromRow > 0) readRow(fromRow - 1, previous)
        val deflater = Deflater(LEVEL, true)
        try {
            for (y in fromRow until toRow) {
                ensureActive()
                readRow(y, current)
                filterUp(current, previous, rowBytes, bytesPerPixel == 4)
                adler.update(rowBytes)
                deflater.setInput(rowBytes)
                while (!deflater.needsInput()) out.write(buffer, 0, deflater.deflate(buffer))
                val t = previous
                previous = current
                current = t
            }
            if (last) {
                deflater.finish()
                while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            } else {
                // 写满了缓冲说明还没刷完, 接着要
                do {
                    val n = deflater.deflate(buffer, 0, buffer.size, Deflater.SYNC_FLUSH)
                    out.write(buffer, 0, n)
                } while (n == buffer.size)
            }
        } finally {
            deflater.end()
        }
        return Strip(out, crcOf(IDAT, out.bytes, 0, out.size()), adler.value, rowBytes.size.toLong() * (toRow - fromRow))
    }

    /**
     * Up 过滤: 每个字节减去上一行同位置的字节 (按 256 取模). 低 8 位的差只取决于两边的低 8 位, 所以整数直接相减再截断.
     */
    private fun filterUp(current: IntArray, previous: IntArray, out: ByteArray, alpha: Boolean) {
        out[0] = FILTER_UP
        var j = 1
        for (x in current.indices) {
            val c = current[x]
            val p = previous[x]
            out[j] = ((c shr 16) - (p shr 16)).toByte()
            out[j + 1] = ((c shr 8) - (p shr 8)).toByte()
            out[j + 2] = (c - p).toByte()
            if (alpha) {
                out[j + 3] = ((c ushr 24) - (p ushr 24)).toByte()
                j += 4
            } else {
                j += 3
            }
        }
    }

    /**
     * 两段字节接起来的 Adler-32: [adler1] 是前一段的, [adler2] 是后一段 (长 [length2]) 从初值算起的. 同 zlib 的 `adler32_combine`.
     */
    internal fun adler32Combine(adler1: Long, adler2: Long, length2: Long): Long {
        val rem = length2 % ADLER_BASE
        var sum1 = adler1 and 0xffff
        var sum2 = rem * sum1 % ADLER_BASE
        sum1 += (adler2 and 0xffff) + ADLER_BASE - 1
        sum2 += ((adler1 shr 16) and 0xffff) + ((adler2 shr 16) and 0xffff) + ADLER_BASE - rem
        if (sum1 >= ADLER_BASE) sum1 -= ADLER_BASE
        if (sum1 >= ADLER_BASE) sum1 -= ADLER_BASE
        if (sum2 >= ADLER_BASE * 2) sum2 -= ADLER_BASE * 2
        if (sum2 >= ADLER_BASE) sum2 -= ADLER_BASE
        return sum1 or (sum2 shl 16)
    }

    private fun chunkSize(dataLength: Int) = 12 + dataLength

    private fun crcOf(type: ByteArray, data: ByteArray, offset: Int, length: Int): Int =
        CRC32().run {
            update(type)
            update(data, offset, length)
            value.toInt()
        }

    /** 写一个块 (长度、类型、数据、CRC), 返回写完后的位置. */
    private fun writeChunk(out: ByteArray, at: Int, type: ByteArray, data: ByteArray, offset: Int, length: Int, crc: Int): Int {
        putInt(out, at, length)
        type.copyInto(out, at + 4)
        data.copyInto(out, at + 8, offset, offset + length)
        putInt(out, at + 8 + length, crc)
        return at + 12 + length
    }

    private fun putInt(out: ByteArray, at: Int, value: Int) {
        out[at] = (value ushr 24).toByte()
        out[at + 1] = (value ushr 16).toByte()
        out[at + 2] = (value ushr 8).toByte()
        out[at + 3] = value.toByte()
    }

    /** 能直接拿到内部数组的 [ByteArrayOutputStream]: 拼最终文件时少拷一遍. */
    private class Bytes(initialSize: Int) : ByteArrayOutputStream(initialSize.coerceAtLeast(64)) {
        val bytes: ByteArray get() = buf
    }

    private val SIGNATURE = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0d, 0x0a, 0x1a, 0x0a)
    private val IHDR = "IHDR".encodeToByteArray()
    private val IDAT = "IDAT".encodeToByteArray()
    private val IEND = "IEND".encodeToByteArray()
    private const val IHDR_LENGTH = 13
    private const val COLOR_RGB: Byte = 2
    private const val COLOR_RGBA: Byte = 6
    private const val FILTER_UP: Byte = 2
    private const val LEVEL = 1
    private const val ADLER_BASE = 65521L
    private const val BUFFER_SIZE = 64 * 1024
    private const val MAX_STRIPS = 4
    private const val MIN_ROWS_PER_STRIP = 64
}

/** 把位图编成 PNG (见 [ScreenshotPng]). 编完之前位图不能被回收. [opaque] 为 true 时不写透明通道. */
internal suspend fun Bitmap.encodeScreenshotPng(opaque: Boolean): ByteArray {
    val w = width
    return ScreenshotPng.encode(w, height, opaque) { y, dst -> getPixels(dst, 0, w, 0, y, w, 1) }
}
