/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.foundation.navigation.BackHandlerWithGesture
import me.him188.ani.app.ui.foundation.theme.LocalAniSurfacePalette
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.widgets.platformBackIcon
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_details_tv_feedback
import me.him188.ani.app.ui.lang.touch_phone_remote_not_connected
import me.him188.ani.app.ui.lang.touch_phone_web_console
import me.him188.ani.app.ui.lang.touch_phone_web_console_help
import me.him188.ani.app.ui.lang.touch_phone_web_console_reload
import me.him188.ani.app.ui.lang.tv_rail_back
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds

/**
 * 手机里打开当前连着的那台电视的 Web 控制台 (页面导航里的 `NavRoutes.TvWebConsole`): 网页由电视提供 (同手机浏览器扫码打开的那一份,
 * 永远跟那台电视的版本一致), 地址与 token 取自手机记着的那台 ([TvRemoteLink.target]), 带上 `embed=app` 与这一页的配色 ([webConsoleUrl]):
 * 网页里的标题行与「电视上的二维码仍在显示」那一条由这一页与应用自己的横幅代替, 颜色、深浅照应用画, 看着是应用里的一页 (网页那边见 ui-tv 的 RemoteEmbed)。
 *
 * 顶上一行同新番时间表那一页: 返回、标题 (下面一行是电视的 IP:端口)、反馈 (点开网页「设置」里的反馈, 有新回复时带红点)、使用说明 (点开网页自己的说明)、重新加载; 网页里能后退时 (进了某一组设置之类)
 * 返回先在网页里后退, 退到头才离开这一页。网页视图的平台差异 (文件选择、下载、外链) 见 [TvWebConsoleView]。没连电视时只写一句怎么连。
 */
@Composable
fun TouchPhoneWebConsolePage(navigator: AniNavigator, modifier: Modifier = Modifier, page: String? = null) {
    // 配色同「电视」面板与「我的」页 (浅色下是海报墙那套灰阶); 网页照这一层的颜色画 (见 webConsoleUrl)
    TvDetailsTheme { TouchPhoneWebConsoleContent(navigator, modifier, page) }
}

@Composable
private fun TouchPhoneWebConsoleContent(navigator: AniNavigator, modifier: Modifier, page: String?) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    val controller = remember { TvWebConsoleController() }
    val close = { navigator.popBackStack() }
    BackHandlerWithGesture(enabled = controller.canGoBack) { controller.goBack() }
    // 网页里的后退记录 (单页应用自己压的) 没有回调可接, 隔一会儿问一次
    LaunchedEffect(controller) {
        while (true) {
            controller.refreshCanGoBack()
            delay(BACK_POLL_INTERVAL)
        }
    }
    // 有没有没看过的回复由网页自己问电视, 这里跟着读网页那颗「反馈」
    LaunchedEffect(controller) {
        while (true) {
            controller.refreshNewReplies()
            delay(REPLY_POLL_INTERVAL)
        }
    }
    val root = target?.root
    val palette = rememberWebConsolePalette()
    Column(modifier.background(palette.background)) {
        TouchPhoneHeaderRow(Modifier.windowInsetsPadding(touchPhoneTopInsets)) {
            TouchPhoneGlassCircle(onClick = { if (controller.canGoBack) controller.goBack() else close() }) {
                Icon(
                    platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack),
                    contentDescription = stringResource(Lang.tv_rail_back),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(Lang.touch_phone_web_console), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                if (root != null) {
                    Text(
                        SettingsBackupFromDevice.hostOf(root),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (root != null) {
                TouchPhoneGlassCircle(onClick = { controller.evaluate(OPEN_FEEDBACK_SCRIPT) }) {
                    BadgedBox(badge = { if (controller.hasNewReplies) Badge() }) {
                        Icon(Icons.Rounded.Feedback, contentDescription = stringResource(Lang.subject_details_tv_feedback))
                    }
                }
                TouchPhoneGlassCircle(onClick = { controller.evaluate(OPEN_HELP_SCRIPT) }) {
                    Icon(Icons.AutoMirrored.Rounded.HelpOutline, contentDescription = stringResource(Lang.touch_phone_web_console_help))
                }
                TouchPhoneGlassCircle(onClick = { controller.reload() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(Lang.touch_phone_web_console_reload))
                }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (root == null) {
                Text(
                    stringResource(Lang.touch_phone_remote_not_connected),
                    Modifier.align(Alignment.Center).padding(32.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                // 换了电视 (或电视换了 IP 被找回来) 就按新地址重开
                val url = webConsoleUrl(root, palette, page)
                key(url) {
                    TvWebConsoleView(url, controller, Modifier.fillMaxSize())
                }
                if (controller.loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                }
            }
        }
    }
}

/**
 * 内嵌打开的地址: 控制台首页加 `embed=app` (网页据此不画自己的标题行等) 与这一页的配色 [palette] (见 [rememberWebConsolePalette]),
 * 网页那边见 ui-tv 的 RemoteEmbed。配色变了 (切了深浅色、换了主题色) 地址跟着变, 网页按新的重开。
 * [page] = 打开就停在网页的哪一页 (如 `settings/maintain`)。
 */
internal fun webConsoleUrl(root: String, palette: WebConsolePalette, page: String? = null): String =
    root + "?embed=app&scheme=" + (if (palette.dark) "dark" else "light") + "&palette=" + palette.entries.joinToString(",") { (name, color) -> name + ":" + color.toHex() } +
            page?.let { "#$it" }.orEmpty()

/** 网页用的配色: 深浅 [dark] 与一组 (网页里的颜色变量名, 颜色), 变量名同网页 STYLE 里那组 (不带 `--`); 页面底 [background] 同网页的 bg。 */
@Immutable
internal data class WebConsolePalette(val dark: Boolean, val entries: List<Pair<String, Color>>) {
    val background: Color get() = entries.first { it.first == "bg" }.second
}

/**
 * 照这一页此刻的配色 (MaterialTheme, 同「电视」面板) 给网页那组颜色变量: 页面底、卡片与输入框、字与次要字、胶囊 (没选中的同应用里的胶囊, 选中的同 secondaryContainer)、
 * 主题色与它上面的字、分隔线。成功 / 警告 / 出错的颜色与阴影照网页自己的。
 * 手机上照 iOS 的分组列表 (同设置): 底 systemGroupedBackground (深色跟外壳)、卡片白 (深色 #1C1C1E), 卡片里的输入框与浅色块、胶囊、分段选中那格
 * 比卡片深 / 亮一档 (见 [AniSurfaceTones])。
 */
@Composable
internal fun rememberWebConsolePalette(): WebConsolePalette {
    val c = MaterialTheme.colorScheme
    val palette = LocalAniSurfacePalette.current
    val phone = isTouchPhone()
    return remember(c, palette, phone) {
        val dark = c.background.luminance() < 0.5f
        val tones = palette.tones(dark)
        // 卡片里的块: 浅色 systemGray6 (白卡片上), 深色 #2C2C2E (#1C1C1E 卡片上)
        val inner = if (dark) tones.pressed else tones.platter
        WebConsolePalette(
            dark = dark,
            entries = listOf(
                "bg" to if (phone) tones.groupedPage ?: c.background else c.background,
                "card" to if (phone) tones.groupedRow else c.surfaceContainer,
                "raised" to if (phone) tones.groupedRow else c.surfaceContainerHigh,
                "field" to if (phone) inner else c.surfaceContainerHigh,
                "soft" to if (phone) inner else c.surfaceContainerLow,
                "soft2" to if (phone) inner else c.surfaceContainerLow,
                "disabled" to if (phone) inner else c.surfaceContainerLow,
                "fg" to c.onSurface,
                "sub" to c.onSurfaceVariant,
                "mute" to c.outline,
                "chip" to if (phone) tones.pressed else c.surfaceContainerHighest,
                "on-chip" to c.onSurface,
                "p" to c.primary,
                "on-p" to c.onPrimary,
                "p-soft" to c.secondaryContainer,
                "seg-on" to if (phone) (if (dark) inner else tones.groupedRow) else c.surfaceContainerLowest,
                "outline" to c.outlineVariant,
                "line" to c.outlineVariant,
                "line2" to c.outlineVariant,
            ),
        )
    }
}

/** `RRGGBB` (不带 `#`, 不要透明度)。 */
private fun Color.toHex(): String = (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0')

/**
 * 网页视图 ([TvWebConsoleView]) 与这一页之间的把手: 页面问能不能后退、发后退 / 重新加载 / 跑一段脚本; 视图装上时接上 ([attach]),
 * 撤下时断开。[loading] 由视图报。
 */
@Stable
internal class TvWebConsoleController {
    /** 视图那边的实现。 */
    interface Host {
        fun canGoBack(): Boolean
        fun goBack()
        fun reload()

        /** 跑一段脚本; [onResult] 在主线程收到它的值 (安卓给的是 JSON, 字符串带引号), 没跑成时是 null */
        fun evaluate(script: String, onResult: ((String?) -> Unit)? = null)
    }

    private var host: Host? = null

    var canGoBack by mutableStateOf(false)
        private set

    /** 反馈有没看过的回复 (网页自己那颗「反馈」亮着红点)。 */
    var hasNewReplies by mutableStateOf(false)
        private set

    /** 网页在加载 (顶上一条进度)。 */
    var loading by mutableStateOf(false)

    fun attach(host: Host) {
        this.host = host
    }

    fun detach(host: Host) {
        if (this.host === host) this.host = null
        canGoBack = false
        hasNewReplies = false
        loading = false
    }

    fun refreshCanGoBack() {
        canGoBack = host?.canGoBack() == true
    }

    fun refreshNewReplies() {
        val asked = host ?: return
        asked.evaluate(HAS_NEW_REPLIES_SCRIPT) { result -> if (host === asked) hasNewReplies = result?.trim('"') == "1" }
    }

    fun goBack() {
        host?.goBack()
    }

    fun reload() {
        host?.reload()
    }

    fun evaluate(script: String) {
        host?.evaluate(script)
    }
}

/**
 * 一个网页视图, 打开 [url] (电视的 Web 控制台), 经 [controller] 报加载状态、接后退等。平台各自实现 (安卓 WebView, iOS WKWebView), 规则一样:
 * - 同一台电视 (同主机) 的地址在视图里开, 包括网页要另开窗口的链接; 别的地址 (Bangumi、项目主页等) 交给系统浏览器;
 * - 要下载的 (导出日志这类附件) 交给系统浏览器下载;
 * - 网页里的选文件 (导入设置、导入弹幕等) 用系统的文件选择; 视频在页面里播 (同步播放)。
 */
@Composable
internal expect fun TvWebConsoleView(url: String, controller: TvWebConsoleController, modifier: Modifier = Modifier)

/** 点开网页自己的「使用说明」(标题行藏起来了, 那颗按钮还在, 照样点得到)。 */
internal const val OPEN_HELP_SCRIPT = "var b = document.getElementById('help-btn'); if (b) b.click();"

/** 进网页「设置」里的反馈 (那颗按钮同样藏在标题行里), 返回回到原来的标签。 */
internal const val OPEN_FEEDBACK_SCRIPT = "var b = document.getElementById('feedback-btn'); if (b) b.click();"

/** 网页那颗「反馈」亮着红点时得 `1` (网页那边见 RemoteFeedback 的 FEEDBACK_SCRIPT)。 */
internal const val HAS_NEW_REPLIES_SCRIPT = "(function () { var d = document.querySelector('#feedback-btn .head-dot'); return d && !d.hidden ? '1' : '0'; })()"

private val BACK_POLL_INTERVAL = 300.milliseconds
private val REPLY_POLL_INTERVAL = 1000.milliseconds
