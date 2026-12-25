/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.comment.CommentSendResult
import me.him188.ani.app.domain.foundation.BangumiEndpointProvider
import me.him188.ani.app.domain.mediasource.web.captcha.CaptchaBrowser
import me.him188.ani.app.domain.mediasource.web.captcha.CaptchaBrowserFactory
import me.him188.ani.app.domain.session.auth.BangumiWebCookies
import me.him188.ani.app.domain.session.auth.webLoginSites
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.comment.CommentEditorState
import me.him188.ani.app.ui.foundation.tv.touchTextSelectionHost
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.episode_comment_web_login_back
import me.him188.ani.app.ui.lang.episode_comment_web_login_body
import me.him188.ani.app.ui.lang.episode_comment_web_login_in_page
import me.him188.ani.app.ui.lang.episode_comment_web_login_mismatch
import me.him188.ani.app.ui.lang.episode_comment_web_login_password
import me.him188.ani.app.ui.lang.episode_comment_web_login_password_note
import me.him188.ani.app.ui.lang.episode_comment_web_login_title
import me.him188.ani.app.ui.lang.episode_comment_web_sending
import me.him188.ani.app.ui.oauth.BangumiWebOnlyLoginForm
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentPlatform
import me.him188.ani.utils.platform.isIos
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.seconds

private enum class WebLoginStep { CHOOSE, IN_PAGE, PASSWORD, SENDING }

private val logger = logger("TouchCommentWebLogin")

/**
 * 发评论要先登录一次 Bangumi 网站时 ([editor] 发送回 [CommentSendResult.NeedWebLogin]) 弹出来的登录. 登录成功后接着发
 * ([CommentEditorState.send]), 发出去调 [onSent] (收起编辑框); 别的出错照常由编辑框写在输入框下面.
 *
 * 先说明为什么要登录 (评论走网站自己的评论框, 见 `BangumiWebCommentPoster`), 两种登法:
 * - 在网页中登录 ([TouchCommentLoginInPage]): 应用内网页打开网站的登录页. 线路里没有浏览器打得开的 (只开着加密直连与镜像)、
 *   或这个平台没有应用内网页时不给;
 * - 用邮箱和密码登录 ([BangumiWebOnlyLoginForm]): 这台设备替用户登录网站, 经加密直连也行.
 * 登录了仍发不出去 (网站上登的不是应用的账号), 再弹一次并写明.
 */
@Composable
internal fun TouchCommentWebLoginHost(editor: CommentEditorState, onSent: () -> Unit) {
    var step by remember(editor) { mutableStateOf<WebLoginStep?>(null) }
    var retried by remember(editor) { mutableStateOf(false) }
    val result = editor.sendResult
    // 每次发送回的是新的一个 (见 CommentSendResult.NeedWebLogin): 关掉之后再点发送照样会弹
    LaunchedEffect(result) {
        if (result is CommentSendResult.NeedWebLogin && step == null) step = WebLoginStep.CHOOSE
    }
    val sites by produceState(emptyList<String>()) {
        value = GlobalKoin.getOrNull<BangumiEndpointProvider>()?.routing?.first()?.webLoginSites().orEmpty()
    }
    val browserSupported = remember { GlobalKoin.getOrNull<CaptchaBrowserFactory>()?.isSupported == true }
    val scope = rememberCoroutineScope()
    val latestOnSent by rememberUpdatedState(onSent)
    val resend: () -> Unit = {
        step = WebLoginStep.SENDING
        scope.launch {
            val sent = editor.send()
            when {
                sent -> {
                    step = null
                    retried = false
                    latestOnSent()
                }

                editor.sendResult is CommentSendResult.NeedWebLogin -> {
                    retried = true
                    step = WebLoginStep.CHOOSE
                }

                else -> step = null
            }
        }
    }
    val dismiss: () -> Unit = {
        step = null
        retried = false
    }
    when (step) {
        null -> {}
        WebLoginStep.CHOOSE -> TouchCommentLoginChoice(
            inPage = browserSupported && sites.isNotEmpty(),
            retried = retried,
            onInPage = { step = WebLoginStep.IN_PAGE },
            onPassword = { step = WebLoginStep.PASSWORD },
            onDismiss = dismiss,
        )

        WebLoginStep.IN_PAGE -> TouchCommentLoginInPage(
            sites,
            onLoggedIn = resend,
            onUsePassword = { step = WebLoginStep.PASSWORD },
            onDismiss = dismiss,
        )

        WebLoginStep.PASSWORD -> TouchCommentLoginPassword(onLoggedIn = resend, onDismiss = dismiss)
        WebLoginStep.SENDING -> TouchCommentLoginSending()
    }
}

/** 为什么要登录 + 两种登法 (按钮一排靠右, 主操作「在网页中登录」在最右); [retried] 时多一句登了也没成. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TouchCommentLoginChoice(
    inPage: Boolean,
    retried: Boolean,
    onInPage: () -> Unit,
    onPassword: () -> Unit,
    onDismiss: () -> Unit,
) {
    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Lang.episode_comment_web_login_title)) },
        heightFraction = null,
    ) {
        // 左右边距面板自己留了 (手机底部面板 20, 平板 24)
        Column(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(Lang.episode_comment_web_login_body), style = MaterialTheme.typography.bodyLarge)
            if (retried) {
                Text(
                    stringResource(Lang.episode_comment_web_login_mismatch),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (inPage) {
                    TextButton(onClick = onPassword) { Text(stringResource(Lang.episode_comment_web_login_password)) }
                    Button(onClick = onInPage) { Text(stringResource(Lang.episode_comment_web_login_in_page)) }
                } else {
                    Button(onClick = onPassword) { Text(stringResource(Lang.episode_comment_web_login_password)) }
                }
            }
        }
    }
}

/**
 * 应用内网页打开 Bangumi 网站的登录页 ([sites] 第一个的 `/login`), 整屏 (同应用内授权的网页). 打开前先清掉网页里原来的网站登录
 * (登着别的账号或已过期); 网站下发登录态 (`chii_auth`, 每秒看一次) 就算登好, 调 [onLoggedIn]. 栏顶右边可以改用邮箱和密码登录.
 */
@Composable
private fun TouchCommentLoginInPage(
    sites: List<String>,
    onLoggedIn: () -> Unit,
    onUsePassword: () -> Unit,
    onDismiss: () -> Unit,
) {
    val factory = remember { GlobalKoin.get<CaptchaBrowserFactory>() }
    var browser by remember { mutableStateOf<CaptchaBrowser?>(null) }
    val latestOnLoggedIn by rememberUpdatedState(onLoggedIn)
    val latestOnUsePassword by rememberUpdatedState(onUsePassword)
    LaunchedEffect(Unit) {
        // 网页起不来 (系统的 WebView 坏了之类): 改用邮箱和密码
        val created = try {
            factory.create(userAgent = null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.info { "Comment web login: in-app browser unavailable: ${e::class.simpleName}" }
            latestOnUsePassword()
            return@LaunchedEffect
        }
        browser = created
        created.clearCookies(sites)
        created.navigate(sites.first() + "/login")
        while (true) {
            delay(1.seconds)
            val cookies = created.collectCookies(sites).associate { it.name to it.value }
            if (BangumiWebCookies(cookies, created.userAgent).loggedIn) break
        }
        latestOnLoggedIn()
    }
    DisposableEffect(Unit) {
        onDispose { browser?.close() }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(Modifier.fillMaxSize().touchTextSelectionHost()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            if (currentPlatform().isIos()) Icons.Rounded.ArrowBackIosNew else Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(Lang.episode_comment_web_login_back),
                        )
                    }
                    Text(
                        stringResource(Lang.episode_comment_web_login_title),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = onUsePassword) { Text(stringResource(Lang.episode_comment_web_login_password)) }
                }
                Box(Modifier.fillMaxWidth().height(2.dp)) {
                    val loading = browser?.isLoading?.collectAsState()?.value == true
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                browser?.View(Modifier.fillMaxSize())
            }
        }
    }
}

/** 这台设备替用户登录网站 (邮箱、密码、验证码), 只登网站不改应用的登录; 写明邮箱密码不存、存下的是什么. */
@Composable
private fun TouchCommentLoginPassword(onLoggedIn: () -> Unit, onDismiss: () -> Unit) {
    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Lang.episode_comment_web_login_title)) },
        // 填到一半点到外面就丢了
        dismissOnClickOutside = false,
    ) {
        Column(
            // 键盘弹出来时面板跟着长高、输入框在键盘上面 (手机的底部面板已经让过, 这里只对平板的居中面板起作用); 放不下就在里面滚
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(Lang.episode_comment_web_login_password_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BangumiWebOnlyLoginForm(onLoggedIn = onLoggedIn, Modifier.fillMaxWidth())
        }
    }
}

/** 登好了, 接着发的那一下. */
@Composable
private fun TouchCommentLoginSending() {
    AniCenteredPanelDialog(onDismissRequest = {}, heightFraction = null, dismissOnClickOutside = false) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            Text(stringResource(Lang.episode_comment_web_sending), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
