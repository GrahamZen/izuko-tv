/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(ExperimentalForeignApi::class)

package me.him188.ani.app.ui.debugconsole

import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.useContents
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIView
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.resolvedColorWithTraitCollection
import platform.objc.class_getName
import platform.objc.object_getClass
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 调试控制台的 `api/views`: 应用各个窗口的原生视图层级, 一行一个视图 (缩进 = 层级):
 * `类名 (图层的类, 不是 CALayer 时) [x,y 宽x高] bg=#RRGGBBAA alpha=… hidden style=dark|light`。
 * 底色按视图此刻的深浅色解成具体颜色; style 是这个视图自己设的强制深浅色 (overrideUserInterfaceStyle), 没设不写。
 * [coloredOnly] 时只列有底色的视图 (连同它们的上层, 看得出在哪), 查「哪一层露出来是白的」时用。主线程上调。
 */
internal fun iosViewTree(coloredOnly: Boolean): String = buildString {
    for (window in appWindows()) {
        appendView(window, depth = 0, coloredOnly)
    }
}

/**
 * 窗口大小变了 (转屏、分屏、拖窗口) 时把有底色的那几层记进日志: 变的那一刻与之后 0.1 / 0.25 / 0.5 / 1 秒各一次 (过渡途中谁被改了底色看得出来)。
 * 只在 debug 包里开 (调试控制台只在 debug 包起)。
 */
internal fun startIosViewTreeOnResize() {
    CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
        var last: Pair<Double, Double>? = null
        while (true) {
            delay(RESIZE_POLL_MILLIS)
            val size = UIApplication.sharedApplication.keyWindow?.bounds?.useContents { size.width to size.height } ?: continue
            if (last != null && size != last) {
                val label = "${size.first.roundToInt()}x${size.second.roundToInt()}"
                var elapsed = 0L
                for (at in RESIZE_DUMP_MILLIS) {
                    delay(at - elapsed)
                    elapsed = at
                    logger.info { "Window became $label, colored views at +${at}ms:\n${iosViewTree(coloredOnly = true)}" }
                }
            }
            last = size
        }
    }
}

private val logger = logger("DebugConsoleViews")

private const val RESIZE_POLL_MILLIS = 100L
private val RESIZE_DUMP_MILLIS = listOf(0L, 100L, 250L, 500L, 1000L)

internal fun appWindows(): List<UIWindow> =
    UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
        .flatMap { scene -> scene.windows.filterIsInstance<UIWindow>() }

/** 列 [view] 与它下面的; [coloredOnly] 时没有底色、下面也没有的整枝不列。返回这一枝列了没有 */
private fun StringBuilder.appendView(view: UIView, depth: Int, coloredOnly: Boolean): Boolean {
    val line = describe(view)
    if (!coloredOnly) {
        append("  ".repeat(depth)).append(line).append('\n')
        view.subviews.filterIsInstance<UIView>().forEach { appendView(it, depth + 1, coloredOnly = false) }
        return true
    }
    val children = StringBuilder()
    var any = false
    view.subviews.filterIsInstance<UIView>().forEach { if (children.appendView(it, depth + 1, coloredOnly = true)) any = true }
    if (!any && hexColor(view) == null) return false
    append("  ".repeat(depth)).append(line).append('\n').append(children)
    return true
}

private fun describe(view: UIView): String = buildString {
    append(className(view))
    val layerClass = className(view.layer)
    if (layerClass != "CALayer") append(" (").append(layerClass).append(')')
    view.frame.useContents {
        append(" [").append(origin.x.short()).append(',').append(origin.y.short()).append(' ')
            .append(size.width.short()).append('x').append(size.height.short()).append(']')
    }
    hexColor(view)?.let { append(" bg=").append(it) }
    if (view.alpha < 1.0) append(" alpha=").append(view.alpha.short())
    if (view.hidden) append(" hidden")
    when (view.overrideUserInterfaceStyle) {
        UIUserInterfaceStyle.UIUserInterfaceStyleDark -> append(" style=dark")
        UIUserInterfaceStyle.UIUserInterfaceStyleLight -> append(" style=light")
        else -> {}
    }
}

private fun className(obj: Any): String = object_getClass(obj)?.let { class_getName(it)?.toKString() } ?: "?"

/** 视图的底色 (按它此刻的深浅色解开), `#RRGGBBAA`; 没有底色或全透明时 null */
private fun hexColor(view: UIView): String? {
    val color: UIColor = view.backgroundColor?.resolvedColorWithTraitCollection(view.traitCollection) ?: return null
    return memScoped {
        val r = alloc<DoubleVar>()
        val g = alloc<DoubleVar>()
        val b = alloc<DoubleVar>()
        val a = alloc<DoubleVar>()
        if (!color.getRed(r.ptr, g.ptr, b.ptr, a.ptr)) return@memScoped "(pattern)"
        if (a.value <= 0.0) return@memScoped null
        listOf(r.value, g.value, b.value, a.value).joinToString("", prefix = "#") { channel ->
            (channel.coerceIn(0.0, 1.0) * 255).roundToInt().toString(16).padStart(2, '0').uppercase()
        }
    }
}

private fun Double.short(): String = if (this == floor(this)) toLong().toString() else ((this * 10).roundToInt() / 10.0).toString()
