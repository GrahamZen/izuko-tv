/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_remote_screenshot_taking
import me.him188.ani.app.ui.lang.touch_phone_remote_unreachable_short
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * 遥控模式的截图键: 截电视此刻的画面与字幕 (`api/player/screenshot`, 同网页版控制台, 弹幕不叠), 在手机上叠成一张.
 * 电视截好、编码、传过来要几秒, 先提示一声. 没截到时提示电视给的原因, 返回 null.
 */
internal suspend fun takeTvScreenshot(player: TvRemotePlayer, toaster: Toaster): ImageBitmap? {
    val console = player.console
    toaster.toast(getStringOffMain(Lang.touch_phone_remote_screenshot_taking))
    val layers = when (val result = console.post(PATH_SCREENSHOT, timeout = TvRemoteConsole.SLOW_TIMEOUT)) {
        is TvRemoteResult.Ok -> result.body["layers"] as? JsonObject
        is TvRemoteResult.Rejected -> {
            if (result.message.isNotBlank()) toaster.toast(result.message)
            return null
        }

        TvRemoteResult.Unreachable -> null
    }
    val image = layers?.let { fetchLayers(console, it) }
    if (image == null) toaster.toast(getStringOffMain(Lang.touch_phone_remote_unreachable_short, console.host))
    return image
}

private suspend fun fetchLayers(console: TvRemoteConsole, layers: JsonObject): ImageBitmap? = coroutineScope {
    suspend fun fetch(name: String): ImageBitmap? {
        val path = layers.string(name).ifEmpty { return null }
        val bytes = console.image(path, timeout = TvRemoteConsole.SLOW_TIMEOUT) ?: return null
        return withContext(Dispatchers.Default) { runCatching { bytes.decodeToImageBitmap() }.getOrNull() }
    }

    val subtitles = async { fetch("subtitles") }
    val frame = fetch("frame")
    // 字幕层取不到时照样给画面
    val overlay = subtitles.await()
    if (frame == null) return@coroutineScope null
    withContext(Dispatchers.Default) { overlay?.let { frame.withOverlay(it) } ?: frame }
}

/** 把 [overlay] (同一画面的字幕层, 尺寸可能不一样) 铺满叠在上面, 得到一张新图. */
internal fun ImageBitmap.withOverlay(overlay: ImageBitmap): ImageBitmap {
    val size = IntSize(width, height)
    val merged = ImageBitmap(width, height)
    val canvas = Canvas(merged)
    val paint = Paint().apply { filterQuality = FilterQuality.Medium }
    canvas.drawImageRect(this, dstSize = size, paint = paint)
    canvas.drawImageRect(overlay, dstSize = size, paint = paint)
    return merged
}

private const val PATH_SCREENSHOT = "api/player/screenshot"
