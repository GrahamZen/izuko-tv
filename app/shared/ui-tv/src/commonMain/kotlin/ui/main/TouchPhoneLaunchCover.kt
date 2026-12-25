/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.animation.Animatable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.AniStartupProgress
import me.him188.ani.app.ui.foundation.Res
import me.him188.ani.app.ui.foundation.app_icon
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_BACKGROUND_DARK
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_BACKGROUND_LIGHT
import me.him188.ani.app.ui.foundation.tv.tvPosterWallBackground
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.painterResource
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/*
 * iPhone 冷启动的开屏: 整屏底色 + 正中的应用图标 (96, 圆角 22.4, 同电视的启动页 TvStartupLogo), 三段接成同一张画面:
 *
 * 1. 系统开屏页 (Info.plist 的 UILaunchScreen: 资源里的 LaunchBackground 底色与 LaunchIcon 图标), 点开图标就出来, 只能跟着系统深浅色;
 *    承载页面的那几层 UIKit 视图底色也是 LaunchBackground (开屏页撤掉到 Compose 画出第一帧之间露出的是它)。
 * 2. 应用状态 (主题等设置) 读出来之前 ([TouchPhoneLaunchPlaceholder], AniApp 的 loadingPlaceholder): 同样的底色 (照系统深浅色) 与图标。
 * 3. 读出来之后 ([TouchPhoneLaunchCover], 盖在页面最上层, 只在手机上): 先同第 2 段, 底色再过渡到应用主题的页面底色
 *    (应用设的深浅色与系统不同时才看得出), 首屏好了 ([TouchPhoneLaunch.contentReady]) 或首屏不是首页 (首次引导等) 就淡出;
 *    从开始盖算起最多 [TOUCH_PHONE_LAUNCH_MAX_COVER]。
 *
 * 盖着期间系统画的底栏、常驻条与顶上那一行按钮先不出来 (它们在 Compose 上面, 盖不住), 撤的那一刻再出来 ([TouchPhoneLaunch.covering])。
 * 只在冷启动有: 进程里只盖一次 (从后台回来时界面都在, 没有要等的)。
 */

/** iPhone 冷启动开屏盖没盖着、为什么撤 (见文件头)。进程里一份。 */
object TouchPhoneLaunch {
    private val logger = logger("TouchPhoneLaunch")

    /** 开屏盖着 (第 2、3 段): 系统画的底栏、顶栏据此先不出来。由 [begin] 置上, 只撤一次。 */
    var covering by mutableStateOf(false)
        private set

    /** 这个进程盖过开屏 (撤了以后淡出那一下还要画)。 */
    internal var began = false
        private set

    private var startedAt: TimeMark? = null

    /** 首屏好了的原因 (见 [contentReady]); null = 还没好。 */
    internal var readyReason by mutableStateOf<String?>(null)
        private set

    /** 入口在建界面之前调 (只在 iPhone 上): 开屏从这一刻起盖着。 */
    fun begin() {
        if (began) return
        began = true
        covering = true
        startedAt = TimeSource.Monotonic.markNow()
        logger.info { "Launch cover on" }
    }

    /**
     * 首屏好了 ([reason]: 首页轮播中间那张图画出来了 / 轮播取不到 / 初始页不是首页), 开屏可以撤了。没盖着时什么也不做。
     * 安卓手机的开屏是另一张 (TvStartupLogo), 撤的时机照这里。
     */
    fun contentReady(reason: String) {
        AniStartupProgress.firstScreenReady()
        if (covering && readyReason == null) readyReason = reason
    }

    /** 从开始盖到现在多久。 */
    internal fun elapsed(): Duration = startedAt?.elapsedNow() ?: Duration.ZERO

    internal fun end(reason: String) {
        if (!covering) return
        covering = false
        logger.info { "Launch cover off after ${elapsed().inWholeMilliseconds} ms: $reason" }
    }
}

/** 系统开屏页那一档底色 (同资源里的 LaunchBackground): 只看系统深浅色; iPhone ([phone]) 浅色白、深色纯黑 (同外壳默认的高对比度), iPad 同电视那两档。 */
private fun touchPhoneLaunchSystemBackground(dark: Boolean, phone: Boolean): Color = when {
    phone -> if (dark) Color.Black else Color.White
    dark -> TV_POSTER_WALL_BACKGROUND_DARK
    else -> TV_POSTER_WALL_BACKGROUND_LIGHT
}

/** 开屏的图标: 位置、大小、圆角同系统开屏页的 LaunchIcon (整屏正中)。 */
@Composable
private fun TouchPhoneLaunchIcon() {
    Image(
        painterResource(Res.drawable.app_icon),
        contentDescription = null,
        Modifier.size(TOUCH_PHONE_LAUNCH_ICON_SIZE).clip(RoundedCornerShape(TOUCH_PHONE_LAUNCH_ICON_CORNER)),
    )
}

/** 第 2 段: 应用状态读出来之前 (主题还不知道), 照系统深浅色画系统开屏页那一张。iPad 也用 (接住同一张系统开屏页); [phone] = iPhone。 */
@Composable
fun TouchPhoneLaunchPlaceholder(phone: Boolean) {
    Box(
        Modifier.fillMaxSize().background(touchPhoneLaunchSystemBackground(isSystemInDarkTheme(), phone)),
        contentAlignment = Alignment.Center,
    ) {
        TouchPhoneLaunchIcon()
    }
}

/**
 * 第 3 段: 盖在页面最上层 (见文件头); 盖着期间吞掉触摸。没开始盖 ([TouchPhoneLaunch.begin] 没调过, 如 iPad) 时什么也不画。
 * 撤的时机: 首屏好了, 或导航栈最上面不是主页 (首次引导等), 或盖满 [TOUCH_PHONE_LAUNCH_MAX_COVER]。
 */
@Composable
internal fun TouchPhoneLaunchCover(navigator: AniNavigator) {
    if (!TouchPhoneLaunch.began) return
    // 只在 iPhone 上盖 (见 TouchPhoneLaunch.begin)
    val systemColor = touchPhoneLaunchSystemBackground(isSystemInDarkTheme(), phone = true)
    val appColor = tvPosterWallBackground()
    // 从系统那一档接上, 再过渡到应用主题的底色
    val background = remember { Animatable(systemColor) }
    LaunchedEffect(appColor) { background.animateTo(appColor, tween(TOUCH_PHONE_LAUNCH_RECOLOR_MILLIS)) }
    LaunchedEffect(Unit) {
        if (!TouchPhoneLaunch.covering) return@LaunchedEffect
        val reason = withTimeoutOrNull(TOUCH_PHONE_LAUNCH_MAX_COVER - TouchPhoneLaunch.elapsed()) {
            val backStack = navigator.awaitBackStack()
            snapshotFlow {
                TouchPhoneLaunch.readyReason
                    ?: backStack.lastOrNull()?.takeIf { it !is NavRoutes.Main }?.let { "first screen is ${it::class.simpleName}" }
            }.filterNotNull().first()
        } ?: "timed out after $TOUCH_PHONE_LAUNCH_MAX_COVER"
        TouchPhoneLaunch.end(reason)
    }
    AnimatedVisibility(
        TouchPhoneLaunch.covering,
        enter = EnterTransition.None,
        exit = fadeOut(tween(TOUCH_PHONE_LAUNCH_FADE_OUT_MILLIS)),
    ) {
        Box(
            Modifier.fillMaxSize()
                .drawBehind { drawRect(background.value) }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            TouchPhoneLaunchIcon()
        }
    }
}

/** 同系统开屏页的 LaunchIcon (Assets.xcassets 里按这两个数生成的) 与电视启动页的图标。 */
private val TOUCH_PHONE_LAUNCH_ICON_SIZE = 96.dp
private val TOUCH_PHONE_LAUNCH_ICON_CORNER = 22.4.dp

/** 从开始盖算起最多盖这么久, 首屏还没好也撤 (照常看到占位)。 */
internal val TOUCH_PHONE_LAUNCH_MAX_COVER = 3.seconds

private const val TOUCH_PHONE_LAUNCH_RECOLOR_MILLIS = 300
private const val TOUCH_PHONE_LAUNCH_FADE_OUT_MILLIS = 250

