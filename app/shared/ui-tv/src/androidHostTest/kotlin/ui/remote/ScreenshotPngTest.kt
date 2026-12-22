/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.test.runTest
import java.io.ByteArrayInputStream
import java.util.zip.Adler32
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ScreenshotPngTest {
    /** 有渐变、有噪点的 ARGB 图: 过滤后的差值正负都有, 各段的边界落在不同内容上. */
    private fun image(width: Int, height: Int, alpha: Boolean, seed: Int = 1): IntArray {
        val random = Random(seed)
        return IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val a = if (!alpha) 0xff else if ((x + y) % 7 == 0) 0 else (x * 3 + y) and 0xff
            val r = (x * 255 / width + random.nextInt(-8, 9)).coerceIn(0, 255)
            val g = (y * 255 / height + random.nextInt(-8, 9)).coerceIn(0, 255)
            val b = random.nextInt(256)
            (a shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private suspend fun encode(pixels: IntArray, width: Int, height: Int, opaque: Boolean, strips: Int): ByteArray =
        ScreenshotPng.encode(width, height, opaque, strips) { y, dst -> pixels.copyInto(dst, 0, y * width, (y + 1) * width) }

    private fun assertDecodesTo(png: ByteArray, pixels: IntArray, width: Int, height: Int) {
        val decoded = assertNotNull(ImageIO.read(ByteArrayInputStream(png)), "PNG does not decode")
        assertEquals(width, decoded.width)
        assertEquals(height, decoded.height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                assertEquals(pixels[y * width + x], decoded.getRGB(x, y), "pixel $x $y")
            }
        }
    }

    @Test
    fun `opaque image split into strips decodes to the same pixels`() = runTest {
        val w = 173
        val h = 301
        val pixels = image(w, h, alpha = false)
        assertDecodesTo(encode(pixels, w, h, opaque = true, strips = 4), pixels, w, h)
    }

    @Test
    fun `image with transparency keeps every channel`() = runTest {
        val w = 120
        val h = 257
        val pixels = image(w, h, alpha = true, seed = 2)
        assertDecodesTo(encode(pixels, w, h, opaque = false, strips = 3), pixels, w, h)
    }

    @Test
    fun `one strip and more strips than rows both work`() = runTest {
        val w = 9
        val h = 5
        val pixels = image(w, h, alpha = true, seed = 3)
        assertDecodesTo(encode(pixels, w, h, opaque = false, strips = 1), pixels, w, h)
        assertDecodesTo(encode(pixels, w, h, opaque = false, strips = 16), pixels, w, h)
    }

    @Test
    fun `adler of two parts combines to the adler of the whole`() {
        val random = Random(4)
        val data = ByteArray(200_000) { random.nextInt().toByte() }
        for (split in listOf(0, 1, 65_521, 100_000, data.size)) {
            val whole = Adler32().apply { update(data) }.value
            val first = Adler32().apply { update(data, 0, split) }.value
            val second = Adler32().apply { update(data, split, data.size - split) }.value
            assertEquals(whole, ScreenshotPng.adler32Combine(first, second, (data.size - split).toLong()), "split at $split")
        }
    }

    @Test
    fun `short images are not split`() {
        assertEquals(1, ScreenshotPng.stripCount(1))
        assertEquals(1, ScreenshotPng.stripCount(127))
    }
}
