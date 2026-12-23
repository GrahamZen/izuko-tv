/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground

/*
 * 手机上页面顶栏的按钮照 iOS 画 (上游的页面与触屏设置这类不是电视版的页): 左边一颗 (返回, 或多选时的「退出」) 与右边几颗。
 * 页面把它们当数据交上来 ([TouchTopBarLeading] / [TouchTopBarActions], 原来的写法留作不是手机时的画法):
 * - iPhone iOS 26 起交给系统画成液态玻璃 (同详情页、时间表; ui-tv 的 TouchPhoneNativeTopBarHost 照 [TouchTopBarItems] 推过去),
 *   图标照 Material 图标的名字换成 SF Symbols ([sfSymbolOf]); 表里没有的那颗照旧在 Compose 里画;
 * - 别处 (安卓手机、更早的 iPhone) 画同底栏的玻璃圆钮 (ui-tv 经 [LocalTouchTopBarStyle] 交进来);
 * - 不是手机时照原来的画。
 * 只有前台那一页 (LocalPageIsForeground) 登记得上; 同一页里后登记的 (单栏里进了右边那一栏) 盖过先登记的, 撤掉后露出先前那份。
 */

/** 顶栏上一颗按钮: [key] 认这一颗, [icon] 图标 (交给系统画时照它的名字换成 SF Symbols), [label] 读屏名, 灰着时 [enabled] 为 false。 */
class TouchTopBarAction(
    val key: String,
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** 此刻前台那一页登记着的顶栏按钮 (见文件开头); ui-tv 的系统顶栏照它画, 画了就把 [native] 设成 true, Compose 那边在原位只留空。 */
object TouchTopBarItems {
    internal class Entry(val leading: TouchTopBarAction?, val actions: List<TouchTopBarAction>)

    internal val entries = mutableStateListOf<Entry>()

    /** 系统顶栏正照这里画着 (只有 ui-tv 写) */
    var native: Boolean by mutableStateOf(false)

    /** 左边那一颗 (最后登记的那份) */
    val leading: TouchTopBarAction? get() = entries.lastOrNull { it.leading != null }?.leading

    /** 右边几颗 (最后登记的那份), 从左到右 */
    val actions: List<TouchTopBarAction> get() = entries.lastOrNull { it.actions.isNotEmpty() }?.actions.orEmpty()
}

/** 不是系统画时顶栏按钮的样子 (ui-tv 交进来同底栏的玻璃圆钮); 没有时画 Material 的图标按钮 */
interface TouchTopBarStyle {
    @Composable
    fun Button(action: TouchTopBarAction, modifier: Modifier)
}

val LocalTouchTopBarStyle: ProvidableCompositionLocal<TouchTopBarStyle?> = staticCompositionLocalOf { null }

/** 这里的顶栏按钮照 iOS 画 (手机上, 由 [TouchTopBarLeading] / [TouchTopBarActions] 接管); 页面里另放的按钮 (如挪进右边那一组的那颗) 照它决定画不画原来那份 */
@Composable
fun touchTopBarActive(): Boolean = isTouchPhone() && LocalTouchTopBarStyle.current != null

/**
 * 顶栏左边那一颗 ([action]: 返回, 或多选时的「退出」): 手机上照 iOS 画 (系统画时原位留空); 不是手机时画 [fallback] (原来的写法)。
 */
@Composable
fun TouchTopBarLeading(action: TouchTopBarAction, fallback: @Composable () -> Unit) {
    val style = LocalTouchTopBarStyle.current
    if (!touchTopBarActive() || style == null) return fallback()
    RegisterTouchTopBar(action, emptyList())
    if (TouchTopBarItems.native && sfSymbolOf(action.icon) != null) {
        Spacer(Modifier.size(TOUCH_TOP_BAR_NATIVE_LEADING_WIDTH, TOUCH_TOP_BAR_ITEM))
    } else {
        style.Button(action, Modifier)
    }
}

/**
 * 顶栏右边几颗 ([actions], 从左到右): 手机上照 iOS 画 (系统画的那几颗原位不画); 不是手机时画 [fallback] (原来的写法)。
 */
@Composable
fun RowScope.TouchTopBarActions(actions: List<TouchTopBarAction>, fallback: @Composable RowScope.() -> Unit) {
    val style = LocalTouchTopBarStyle.current
    if (!touchTopBarActive() || style == null) return fallback()
    RegisterTouchTopBar(null, actions)
    for (action in actions) {
        if (TouchTopBarItems.native && sfSymbolOf(action.icon) != null) continue
        style.Button(action, Modifier)
    }
}

/** 前台时把 [leading] 与 [actions] 登记进 [TouchTopBarItems], 离开前台或离开组合时撤掉。点按经最新的那份转过去 (重组换了 lambda 不用重登记)。 */
@Composable
private fun RegisterTouchTopBar(leading: TouchTopBarAction?, actions: List<TouchTopBarAction>) {
    val foreground by LocalPageIsForeground.current
    val currentLeading by rememberUpdatedState(leading)
    val currentActions by rememberUpdatedState(actions)
    val signature = listOfNotNull(leading).plus(actions).map { "${it.key}|${it.icon.name}|${it.label}|${it.enabled}" }
    DisposableEffect(foreground, signature) {
        if (!foreground) return@DisposableEffect onDispose {}
        val entry = TouchTopBarItems.Entry(
            leading = leading?.let { l -> TouchTopBarAction(l.key, l.icon, l.label, l.enabled) { currentLeading?.onClick?.invoke() } },
            actions = actions.map { a ->
                TouchTopBarAction(a.key, a.icon, a.label, a.enabled) { currentActions.firstOrNull { it.key == a.key }?.onClick?.invoke() }
            },
        )
        TouchTopBarItems.entries += entry
        onDispose { TouchTopBarItems.entries -= entry }
    }
}

/**
 * Material 图标对应的 SF Symbols (按图标名字的最后一段, 如 `Rounded.Close`、`Filled.SelectAll`): 系统顶栏只认 SF Symbols;
 * 表里没有的返回 null, 那一颗照旧由 Compose 画。
 */
fun sfSymbolOf(icon: ImageVector): String? = SF_SYMBOLS[icon.name.substringAfterLast('.')]

private val SF_SYMBOLS = mapOf(
    "ArrowBack" to "chevron.backward",
    "ArrowBackIosNew" to "chevron.backward",
    "ArrowBackIos" to "chevron.backward",
    "Close" to "xmark",
    "Check" to "checkmark",
    "Checklist" to "checkmark.circle",
    "SelectAll" to "checkmark.circle.fill",
    "Deselect" to "circle.dashed",
    "Delete" to "trash",
    "NotificationsOff" to "bell.slash",
    "DeleteOutline" to "trash",
    "MoreVert" to "ellipsis",
    "MoreHoriz" to "ellipsis",
    "Search" to "magnifyingglass",
    "Share" to "square.and.arrow.up",
    "IosShare" to "square.and.arrow.up",
    "Download" to "arrow.down.circle",
    "Refresh" to "arrow.clockwise",
    "Add" to "plus",
    "Edit" to "pencil",
    "Settings" to "gearshape",
    "FilterList" to "line.3.horizontal.decrease",
    "Sort" to "arrow.up.arrow.down",
    "Save" to "square.and.arrow.down",
    "Info" to "info.circle",
    "History" to "clock.arrow.circlepath",
    "ContentCopy" to "doc.on.doc",
    "OpenInNew" to "arrow.up.right.square",
    "OpenInBrowser" to "safari",
    "HelpOutline" to "questionmark.circle",
    "Help" to "questionmark.circle",
)

/**
 * 左边那一颗交给系统画时 Compose 在原位留的宽: 系统那颗离屏幕左边约 16pt、宽 44pt, 右边缘在 60pt 左右; 页面的顶栏 (Material 的) 左边那格从 4 起、
 * 标题紧跟在它后面, 留 64 才让开系统那颗、标题不被压住。高同一颗按钮 (iOS 最小点按区 44)。
 */
private val TOUCH_TOP_BAR_NATIVE_LEADING_WIDTH = 64.dp
private val TOUCH_TOP_BAR_ITEM = 44.dp
