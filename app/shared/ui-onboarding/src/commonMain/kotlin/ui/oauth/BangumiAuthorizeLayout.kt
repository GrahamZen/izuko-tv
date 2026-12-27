/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.oauth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.foundation.BangumiLoginPath
import me.him188.ani.app.domain.foundation.LoadError
import me.him188.ani.app.domain.session.auth.BangumiOAuthManager
import me.him188.ani.app.ui.foundation.animation.AniAnimatedVisibility
import me.him188.ani.app.ui.foundation.animation.AniMotionScheme
import me.him188.ani.app.ui.foundation.animation.AnimatedVisibilityMotionScheme
import me.him188.ani.app.ui.foundation.animation.LocalAniMotionScheme
import me.him188.ani.app.ui.foundation.icons.BangumiNext
import me.him188.ani.app.ui.foundation.icons.BangumiNextIconColor
import me.him188.ani.app.ui.foundation.tv.LocalTvLoginSidePanel
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.lang.*
import me.him188.ani.app.ui.foundation.widgets.HeroIcon
import me.him188.ani.app.ui.search.renderLoadErrorMessage
import me.him188.ani.app.ui.settings.SettingsTab
import me.him188.ani.app.ui.settings.framework.components.SettingsScope
import me.him188.ani.app.ui.settings.framework.components.TextItem
import org.jetbrains.compose.resources.*
import androidx.compose.material3.TextButton
import org.jetbrains.compose.resources.stringResource
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.oauth_bangumi_authorize_external_browser

sealed interface AuthState {
    data class LoggedInAni(val bound: Boolean) : Idle

    data object NoAniAccount : Idle

    sealed interface Idle : AuthState

    /** 授权进行中, [stage] 是走到哪一步了 (按钮上的字跟着换). */
    data class AwaitingResult(val stage: BangumiOAuthManager.Stage) : AuthState

    data object Success : AuthState
    class Failed(val error: LoadError, val loggedIn: Boolean) : AuthState
}

@Composable
fun BangumiAuthorizeLayout(
    authorizeState: AuthState,
    /** 不是 [BangumiLoginPath.BROWSER] 时授权登录走不通, 不给授权按钮, 换成去手机控制台登录的指引. */
    loginPath: BangumiLoginPath,
    contactActions: @Composable () -> Unit,
    onClickAuthorize: () -> Unit,
    onClickAuthorizeExternally: () -> Unit,
    onCancelAuthorize: () -> Unit,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
) {
    SettingsTab(modifier) {
        val motionScheme = LocalAniMotionScheme.current
        Column(
            modifier,
            verticalArrangement = Arrangement.spacedBy(SettingsScope.itemVerticalSpacing),
        ) {
            HeroIcon {
                Icon(
                    imageVector = Icons.Default.BangumiNext,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    tint = BangumiNextIconColor,
                )
            }
            Column {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(),
                ) {
                    Text(
                        stringResource(Lang.oauth_bangumi_description),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                if (loginPath != BangumiLoginPath.BROWSER && LocalTvLoginSidePanel.current == null) {
                    // 右侧没有手机控制台的码 (平板模式等): 就在这页输入账号密码 / 个人令牌
                    BangumiDirectLoginForm(loginPath, Modifier.padding(top = 24.dp).widthIn(max = 720.dp))
                } else if (loginPath != BangumiLoginPath.BROWSER) {
                    Text(
                        stringResource(
                            if (loginPath == BangumiLoginPath.PERSONAL_TOKEN) Lang.oauth_bangumi_via_mirror else Lang.oauth_bangumi_via_ech,
                        ),
                        modifier = Modifier
                            .padding(top = 24.dp)
                            .widthIn(max = 720.dp),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else Column(
                    modifier = Modifier
                        .padding(top = 24.dp)
                        .fillMaxWidth(),
                ) {
                    AuthorizeButton(
                        authorizeState,
                        onClick = onClickAuthorize,
                        onClickCancel = onCancelAuthorize,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 720.dp),
                    )
                    PairedDeviceLoginButton(Modifier.padding(top = 8.dp).fillMaxWidth().widthIn(max = 720.dp))
                    // 次要入口: 手机上用系统浏览器更顺手 (密码管理器自动填充 + 复用已登录的
                    // bgm 会话). 放在这里而不是只在内嵌浏览器的顶栏 —— 那里得先进 WebView 才切得动.
                    //
                    // 电视上也给: 回调已经从自定义 scheme 换成回环 http 地址 (见
                    // OAuthLoopbackServer) —— 电视浏览器不把 `ani://` 交给系统, 但普通 http
                    // 它照常请求, 请求直接落进 app 自己的监听里.
                    TextButton(
                        onClick = onClickAuthorizeExternally,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text(stringResource(Lang.oauth_bangumi_authorize_external_browser))
                    }
                    // 触屏上发评论要网站的登录, 系统浏览器里登的应用拿不到 (见 TouchCommentWebLogin): 写明后果
                    if (LocalTvTouchInputEnabled.current) ExternalBrowserCommentNote(Modifier.align(Alignment.CenterHorizontally))
                    AuthorizeStateText(
                        authorizeState,
                        modifier = Modifier.padding(vertical = 8.dp),
                        animatedVisibilityMotionScheme = motionScheme.animatedVisibility,
                    )
                }
                // 授权登录走得通时在上面那一组按钮里
                if (loginPath == BangumiLoginPath.TV_WEB_LOGIN) {
                    PairedDeviceLoginButton(Modifier.padding(top = 16.dp).fillMaxWidth().widthIn(max = 720.dp))
                }
            }
            AuthorizeHelpQA(
                contactActions = contactActions,
                scrollState = scrollState,
                Modifier.padding(top = 36.dp),
            )
        }
    }
}


@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AuthorizeButton(
    authorizeState: AuthState,
    onClick: () -> Unit,
    onClickCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val content: @Composable RowScope.() -> Unit = remember(authorizeState) {
        {
            AnimatedContent(
                targetState = authorizeState,
                transitionSpec = LocalAniMotionScheme.current.animatedContent.standard,
            ) {
                when (it) {
                    is AuthState.LoggedInAni -> {
                        Text(stringResource(Lang.oauth_bangumi_bind_account))
                    }

                    is AuthState.Idle, is AuthState.Failed -> {
                        Text(stringResource(Lang.oauth_sign_in_or_sign_up))
                    }

                    is AuthState.AwaitingResult -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 3.dp,
                            )
                            // 打开登录页 / 等授权 / 换凭证三步分开说: 最后一步卡住 (换 token 请求挂着) 与
                            // 还没授权是两回事, 合成一句「正在等待结果」分不出来
                            Text(stringResource(renderAwaitingStage(it.stage)))
                        }
                    }

                    is AuthState.Success -> {
                        Text(stringResource(Lang.oauth_authorized))
                    }
                }
            }
        }
    }

    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val awaitingResult = authorizeState is AuthState.AwaitingResult
        if (authorizeState is AuthState.Success) {
            OutlinedButton(
                onClick = onClick,
                enabled = false,
                modifier = Modifier.weight(1f),
                content = content,
            )
        } else {
            Button(
                onClick = onClick,
                enabled = !awaitingResult,
                modifier = Modifier.weight(1f),
                content = content,
                shape = if (awaitingResult) SplitButtonDefaults.leadingButtonShapesFor(48.dp).shape else ButtonDefaults.shape,
            )
        }
        AniAnimatedVisibility(
            visible = awaitingResult,
            enter = LocalAniMotionScheme.current.animatedVisibility.rowEnter,
            exit = LocalAniMotionScheme.current.animatedVisibility.rowExit,
        ) {
            FilledTonalButton(
                onClick = onClickCancel,
                content = { Text(stringResource(Lang.oauth_cancel)) },
                shape = SplitButtonDefaults.trailingButtonShapesFor(48.dp).shape,
            )
        }
    }
}

private fun renderAwaitingStage(stage: BangumiOAuthManager.Stage): StringResource = when (stage) {
    BangumiOAuthManager.Stage.OpeningBrowser -> Lang.oauth_bangumi_stage_opening
    BangumiOAuthManager.Stage.AwaitingAuthorization -> Lang.oauth_bangumi_stage_authorizing
    BangumiOAuthManager.Stage.Exchanging -> Lang.oauth_bangumi_stage_exchanging
}

@Composable
private fun AuthorizeStateText(
    authorizeState: AuthState,
    modifier: Modifier = Modifier,
    animatedVisibilityMotionScheme: AnimatedVisibilityMotionScheme = LocalAniMotionScheme.current.animatedVisibility,
) {

    AnimatedVisibility(
        visible = authorizeState is AuthState.Success || authorizeState is AuthState.Failed,
        enter = animatedVisibilityMotionScheme.columnEnter,
        exit = animatedVisibilityMotionScheme.columnExit,
        modifier = modifier,
    ) {
        Text(
            when (authorizeState) {
                is AuthState.Failed -> renderLoadErrorMessage(authorizeState.error)
                else -> ""
            },
            style = MaterialTheme.typography.bodyMedium,
            color = when (authorizeState) {
                is AuthState.Success -> MaterialTheme.colorScheme.primary
                is AuthState.Failed -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

@Stable
private enum class HelpOption {
    BANGUMI_DESC,
    WEBSITE_BLOCKED,
    BANGUMI_REGISTER_CHOOSE,
    REGISTER_TYPE_WRONG_CAPTCHA,
    CANT_RECEIVE_REGISTER_EMAIL,
    REGISTER_ACTIVATION_FAILED,
    OTHERS,
}

@Composable
private fun renderHelpOptionTitle(option: HelpOption): String {
    return when (option) {
        HelpOption.BANGUMI_DESC -> stringResource(Lang.oauth_bangumi_help_bangumi_desc)
        HelpOption.WEBSITE_BLOCKED -> stringResource(Lang.oauth_bangumi_help_website_blocked)
        HelpOption.BANGUMI_REGISTER_CHOOSE -> stringResource(Lang.oauth_bangumi_help_register_choose)
        HelpOption.REGISTER_TYPE_WRONG_CAPTCHA -> stringResource(Lang.oauth_bangumi_help_wrong_captcha)
        HelpOption.CANT_RECEIVE_REGISTER_EMAIL -> stringResource(Lang.oauth_bangumi_help_cant_receive_email)
        HelpOption.REGISTER_ACTIVATION_FAILED -> stringResource(Lang.oauth_bangumi_help_activation_failed)
        HelpOption.OTHERS -> stringResource(Lang.oauth_bangumi_help_others)
    }
}

@Composable
private fun RenderHelpOptionContent(
    option: HelpOption,
    contactActions: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        when (option) {
            HelpOption.BANGUMI_DESC -> {
                Text(stringResource(Lang.oauth_bangumi_help_bangumi_desc_content))
            }

            HelpOption.WEBSITE_BLOCKED -> {
                Text(stringResource(Lang.oauth_bangumi_help_website_blocked_content))
            }

            HelpOption.BANGUMI_REGISTER_CHOOSE -> {
                Text(stringResource(Lang.oauth_bangumi_help_register_choose_content))
            }

            HelpOption.REGISTER_TYPE_WRONG_CAPTCHA -> {
                Text(stringResource(Lang.oauth_bangumi_help_wrong_captcha_content))
            }


            HelpOption.CANT_RECEIVE_REGISTER_EMAIL -> {
                Text(stringResource(Lang.oauth_bangumi_help_cant_receive_email_content))
            }


            HelpOption.REGISTER_ACTIVATION_FAILED -> {
                Text(stringResource(Lang.oauth_bangumi_help_activation_failed_content))
            }

            HelpOption.OTHERS -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Lang.oauth_bangumi_help_others_content))
                    contactActions()
                }
            }
        }
    }
}

@Composable
private fun SettingsScope.AuthorizeHelpQA(
    contactActions: @Composable () -> Unit,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
) {
    var currentSelected by rememberSaveable { mutableStateOf<HelpOption?>(null) }
    val scope = rememberCoroutineScope()

    Column(modifier = modifier) {
        Column(
            modifier = Modifier.padding(top = 8.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                stringResource(Lang.oauth_bangumi_help_title),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            HelpOption.entries.forEachIndexed { index, option ->
                ExpandableHelpItem(
                    title = {
                        Text(
                            renderHelpOptionTitle(option),
                            fontWeight = if (currentSelected == option) FontWeight.SemiBold else null,
                        )
                    },
                    content = { RenderHelpOptionContent(option, contactActions) },
                    expanded = currentSelected == option,
                    showDivider = index != HelpOption.entries.lastIndex,
                    onClick = { 
                        val wasExpanded = currentSelected == option
                        currentSelected = if (wasExpanded) null else option
                        if (!wasExpanded) {
                            scope.launch {
                                // 帮助栏展开自动下拉以展示内容
                                delay(100)
                                scrollState.animateScrollBy(300f)
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
fun SettingsScope.ExpandableHelpItem(
    title: @Composable () -> Unit,
    content: @Composable () -> Unit,
    expanded: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    motionScheme: AniMotionScheme = LocalAniMotionScheme.current,
) {
    Column(modifier) {
        TextItem(
            title = {
                ProvideTextStyle(MaterialTheme.typography.titleMedium, title)
            },
            action = {
                Icon(
                    Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.rotate(if (expanded) 180f else 0f),
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onClick() },
        )
        AnimatedVisibility(
            expanded,
            modifier = Modifier.fillMaxWidth(),
            enter = motionScheme.animatedVisibility.columnEnter,
            exit = motionScheme.animatedVisibility.columnExit,
        ) {
            ProvideTextStyle(MaterialTheme.typography.bodyMedium, content)
        }
        if (showDivider) {
            HorizontalDivider()
        }
    }
}
