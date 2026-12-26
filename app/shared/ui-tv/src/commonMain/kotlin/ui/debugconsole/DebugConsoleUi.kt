/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.debugconsole

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.him188.ani.app.ui.remote.socket.LanSocketRequest
import kotlin.math.abs

/** 平台把此刻屏上的元素列出来 (同读屏软件看到的: 最上面一层弹窗在前), 主线程上调 */
fun interface DebugConsoleUi {
    fun elements(): List<DebugUiElement>
}

/** 屏上的一个元素; 位置是窗口里的点 */
class DebugUiElement(
    val label: String,
    val value: String?,
    val button: Boolean,
    val selected: Boolean,
    val disabled: Boolean,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    /** 有一部分在屏幕里 */
    val onScreen: Boolean,
    /** 点它; false = 它说点不了 */
    val activate: () -> Boolean,
    /** 让它所在的那一块滚一页; false = 滚不动 */
    val scroll: (DebugScrollDirection) -> Boolean,
)

/** 往哪边看 (Down = 看下面的内容) */
enum class DebugScrollDirection { Up, Down, Left, Right }

/**
 * 调试接口里的界面操作 (不经触摸, 走读屏软件的那套接口, 所以被遮住的也点得到):
 * - `api/ui` (`all` = 1 时连屏幕外的也列): 屏上的元素
 * - `api/ui/tap` (`text`; `exact` = 1 整句一样才算; `nth` 第几个, 从 0 数): 点屏上字里带 `text` 的那个, 能点的在前
 * - `api/ui/scroll` (`dir` = up / down / left / right; `text` 可省): 让带 `text` 的那个 (省略 = 屏幕中间那个) 所在的一块滚一页
 */
internal object DebugConsoleUiRoutes {
    fun list(ui: DebugConsoleUi, request: LanSocketRequest): JsonObject {
        val all = request.params["all"] == "1"
        return buildJsonObject {
            putJsonArray("items") {
                for (e in ui.elements()) if (all || e.onScreen) addJsonObject {
                    put("t", e.label)
                    e.value?.let { put("v", it) }
                    if (e.button) put("button", true)
                    if (e.selected) put("selected", true)
                    if (e.disabled) put("disabled", true)
                    if (!e.onScreen) put("off", true)
                    put("at", "${e.x},${e.y} ${e.width}x${e.height}")
                }
            }
        }
    }

    /** 做不成时回原因 */
    fun tap(ui: DebugConsoleUi, request: LanSocketRequest): String? {
        val text = request.params["text"].orEmpty()
        if (text.isEmpty()) return "needs text"
        val found = matchDebugUi(ui.elements(), text, exact = request.params["exact"] == "1")
        val element = found.getOrNull(request.int("nth") ?: 0) ?: return "not on screen: $text (${found.size} found)"
        return if (element.activate()) null else "refused: ${element.label}"
    }

    fun scroll(ui: DebugConsoleUi, request: LanSocketRequest): String? {
        val direction = DebugScrollDirection.entries.firstOrNull { it.name.equals(request.params["dir"], ignoreCase = true) } ?: return "needs dir"
        val text = request.params["text"].orEmpty()
        val elements = ui.elements()
        val candidates = if (text.isNotEmpty()) {
            matchDebugUi(elements, text, exact = false)
        } else {
            // 从屏幕中间往外找第一个滚得动的
            val visible = elements.filter { it.onScreen }
            val middle = (visible.maxOfOrNull { it.y + it.height } ?: 0) / 2
            visible.sortedBy { abs(it.y + it.height / 2 - middle) }
        }
        return if (candidates.any { it.scroll(direction) }) null else "nothing scrolls $direction"
    }
}

/** 屏上字里带 [text] 的 ([exact] 时整句一样的): 能点的在前, 再按原来的先后 (上面一层在前) */
internal fun matchDebugUi(elements: List<DebugUiElement>, text: String, exact: Boolean): List<DebugUiElement> = elements
    .filter { it.onScreen && !it.disabled && if (exact) it.label == text || it.value == text else text in it.label || it.value?.contains(text) == true }
    .sortedByDescending { it.button }
