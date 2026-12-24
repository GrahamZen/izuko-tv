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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.ui.foundation.avatar.AvatarImage
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.setClipEntryText
import me.him188.ani.app.ui.foundation.theme.AppleSystemColor
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenu
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenuItem
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.platformBackIcon
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.login_sign_in
import me.him188.ani.app.ui.lang.playback_history_title
import me.him188.ani.app.ui.lang.settings
import me.him188.ani.app.ui.lang.settings_account_local_title
import me.him188.ani.app.ui.lang.settings_build_info_copied
import me.him188.ani.app.ui.lang.touch_phone_account
import me.him188.ani.app.ui.lang.touch_phone_account_copy_uid
import me.him188.ani.app.ui.lang.touch_phone_account_copy_username
import me.him188.ani.app.ui.lang.touch_phone_account_sign_in_subtitle
import me.him188.ani.app.ui.lang.touch_phone_network_title
import me.him188.ani.app.ui.lang.touch_phone_remote_not_connected
import me.him188.ani.app.ui.lang.touch_phone_tv_title
import me.him188.ani.app.ui.lang.touch_phone_web_console
import me.him188.ani.app.ui.lang.tv_rail_back
import me.him188.ani.app.ui.lang.watch_together_title
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme
import me.him188.ani.app.ui.subject.episode.tv.remote.openTogether
import me.him188.ani.app.ui.user.SelfInfoUiState
import org.jetbrains.compose.resources.stringResource

/**
 * 手机的账户面板: 各标签最上面一页右上角的头像点开 (从底下升起, 盖住底栏; 同 App Store、Apple Music 的账户), 依次是
 * - 账号: 头像, 昵称与下面一行「@用户名 · UID」, 点了进设置的账号页, 长按复制用户名或 UID; 没登录时这一行是「登录」(见 [AccountHeaderRow]);
 * - 播放记录: 看过的各集 (推进来那一页);
 * - 电视: 当前电视的名字 (没连时写没连接), 点了在这个面板里翻到「电视」那一页 ([TouchPhoneTvPanelContent], 左上返回回到账户);
 *   连着电视时下面一行 Web 控制台 (在应用里打开它的 Web 控制台);
 * - 一起看、网络 (各项服务的延迟与后台任务, 点了在这个面板里翻到「网络」那一页, 见 [TouchPhoneNetworkPanelContent]); 设置 (「关于」在设置最底下)。
 * 去别的页 (设置、播放记录、Web 控制台) 或开别的面板时先关掉自己。
 */
@Composable
internal fun TouchPhoneAccountPanel(
    selfInfo: SelfInfoUiState,
    navigator: AniNavigator,
    onNavigateToSettings: (tab: SettingsTab?) -> Unit,
    onDismiss: () -> Unit,
) {
    // 在这个面板里翻到的那一页 (电视、网络; null = 账户那一页), 左上返回回到账户
    var page by remember { mutableStateOf<AccountSubPage?>(null) }
    // 配色同设置页: 分组列表 (浅色下 #F2F2F7 底加白色分组, 同 iOS 设置, 见 TouchPhoneGroupedTheme)
    TvDetailsTheme {
        TouchPhoneGroupedTheme { AniCenteredPanelDialog(
            onDismissRequest = onDismiss,
            title = {
                val sub = page
                if (sub != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { page = null }) {
                            Icon(platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack), contentDescription = stringResource(Lang.tv_rail_back))
                        }
                        Text(
                            stringResource(
                                when (sub) {
                                    AccountSubPage.Tv -> Lang.touch_phone_tv_title
                                    AccountSubPage.Network -> Lang.touch_phone_network_title
                                },
                            ),
                        )
                    }
                } else {
                    Text(stringResource(Lang.touch_phone_account))
                }
            },
        ) {
            when (page) {
                AccountSubPage.Tv -> {
                    BackHandler { page = null }
                    TouchPhoneTvPanelContent(onDismiss)
                }

                AccountSubPage.Network -> {
                    BackHandler { page = null }
                    TouchPhoneNetworkPanelContent(navigator, onDismiss)
                }

                null -> TouchPhoneAccountRows(
                    selfInfo,
                    onAccount = {
                        onDismiss()
                        onNavigateToSettings(SettingsTab.PROFILE)
                    },
                    onHistory = {
                        onDismiss()
                        navigator.navigatePlaybackHistory()
                    },
                    onTv = { page = AccountSubPage.Tv },
                    onWebConsole = {
                        onDismiss()
                        navigator.navigate(NavRoutes.TvWebConsole)
                    },
                    onTogether = {
                        onDismiss()
                        openTogether()
                    },
                    onNetwork = { page = AccountSubPage.Network },
                    onSettings = {
                        onDismiss()
                        onNavigateToSettings(null)
                    },
                )
            }
        } }
    }
}

/** 头像面板里能翻到的页。 */
private enum class AccountSubPage { Tv, Network }

@Composable
private fun TouchPhoneAccountRows(
    selfInfo: SelfInfoUiState,
    onAccount: () -> Unit,
    onHistory: () -> Unit,
    onTv: () -> Unit,
    onWebConsole: () -> Unit,
    onTogether: () -> Unit,
    onNetwork: () -> Unit,
    onSettings: () -> Unit,
) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    val known by link.known.collectAsState()
    val loggedIn = selfInfo.selfInfo != null && selfInfo.isSessionValid != false
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AccountGroup {
            AccountHeaderRow(selfInfo, loggedIn, onAccount)
        }
        AccountGroup {
            AccountRow(Icons.Rounded.History, HISTORY_INDIGO, stringResource(Lang.playback_history_title), null, onHistory)
        }
        AccountGroup {
            val tvName = target?.let { t -> known.firstOrNull { it.root == t.root }?.let { it.name.ifBlank { it.host } } ?: t.root }
            AccountRow(Icons.Rounded.Tv, TV_BLUE, stringResource(Lang.touch_phone_tv_title), tvName ?: stringResource(Lang.touch_phone_remote_not_connected), onTv)
            if (target != null) {
                AccountDivider()
                AccountRow(Icons.Rounded.Language, CONSOLE_TEAL, stringResource(Lang.touch_phone_web_console), null, onWebConsole)
            }
        }
        AccountGroup {
            AccountRow(Icons.Rounded.Groups, TOGETHER_ORANGE, stringResource(Lang.watch_together_title), null, onTogether)
            AccountDivider()
            // 网络: 各项服务的延迟、后台任务 (在这个面板里翻到那一页, 见 TouchPhoneNetworkPanelContent)
            AccountRow(Icons.Rounded.Wifi, NETWORK_GREEN, stringResource(Lang.touch_phone_network_title), null, onNetwork)
        }
        AccountGroup {
            AccountRow(Icons.Rounded.Settings, SETTINGS_GRAY, stringResource(Lang.settings), null, onSettings)
        }
    }
}

/**
 * 账号那一行 (同 iOS 设置最上面的账户): 头像, 右边两行 —— 昵称, 下面灰字 Bangumi 的「@用户名 · UID 数字」(用户名就是那串数字时只写 UID;
 * 本地用户写「本地用户」, 没登录时是「登录」与一句登录了能做什么)。点了进设置的账号页; 登录着 Bangumi 时长按出菜单复制用户名或 UID。
 */
@Composable
private fun AccountHeaderRow(selfInfo: SelfInfoUiState, loggedIn: Boolean, onAccount: () -> Unit) {
    val info = selfInfo.selfInfo?.takeIf { loggedIn }
    val bangumi = info?.takeIf { !selfInfo.isLocalProfile }
    val username = bangumi?.bangumiUsername?.takeIf { it.isNotBlank() && it != bangumi.id.toString() }
    val uid = bangumi?.id?.takeIf { it > 0 }?.toString()
    val subtitle = when {
        info == null -> stringResource(Lang.touch_phone_account_sign_in_subtitle)
        selfInfo.isLocalProfile -> stringResource(Lang.settings_account_local_title)
        else -> listOfNotNull(username?.let { "@$it" }, uid?.let { "UID $it" }).joinToString(" · ")
    }
    val clipboard = LocalClipboard.current
    val toaster = LocalToaster.current
    val copied = stringResource(Lang.settings_build_info_copied)
    val scope = rememberCoroutineScope()
    fun copy(text: String) {
        scope.launch {
            clipboard.setClipEntryText(text)
            toaster.toast(copied)
        }
    }
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(
                    onClick = onAccount,
                    onLongClick = if (username != null || uid != null) ({ menuOpen = true }) else null,
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val avatarUrl = info?.avatarUrl?.takeIf { it.isNotBlank() }
            AvatarImage(
                url = avatarUrl,
                modifier = Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                // 没有头像时画的人形图标默认是黑的, 照字色着色
                colorFilter = if (avatarUrl == null) ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant) else null,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (info == null) stringResource(Lang.login_sign_in) else info.nickname.ifBlank { username ?: uid.orEmpty() },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Chevron()
        }
        AniDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, offset = DpOffset(76.dp, 0.dp)) {
            if (username != null) {
                AniDropdownMenuItem(
                    text = { Text(stringResource(Lang.touch_phone_account_copy_username)) },
                    onClick = {
                        menuOpen = false
                        copy(username)
                    },
                    leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                )
            }
            if (uid != null) {
                AniDropdownMenuItem(
                    text = { Text(stringResource(Lang.touch_phone_account_copy_uid)) },
                    onClick = {
                        menuOpen = false
                        copy(uid)
                    },
                    leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                )
            }
        }
    }
}

/** 一组圆角底板 (同设置页的分组)。 */
@Composable
internal fun AccountGroup(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

/** 一行: 左边彩色圆角方块里的白图标 (同 iOS 设置), 名字, 右边灰字 [value] 与 ›。 */
@Composable
private fun AccountRow(icon: ImageVector, iconBackground: Color, title: String, value: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp).background(iconBackground, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, Modifier.size(18.dp), tint = Color.White)
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // 值靠右贴着 › (同 iOS 设置), 太长截断, 不挤掉名字
        if (value != null) {
            Text(
                value,
                Modifier.widthIn(max = ACCOUNT_ROW_VALUE_MAX_WIDTH),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Chevron()
    }
}

@Composable
private fun Chevron() {
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** 两行之间的分隔线, 从字的左边起 (让开图标那一列)。 */
@Composable
internal fun AccountDivider() {
    HorizontalDivider(Modifier.padding(start = 54.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

/** 一行右边那段灰字最宽多少 (名字占剩下的宽度)。 */
private val ACCOUNT_ROW_VALUE_MAX_WIDTH = 160.dp

/** 各行图标底色 (同 iOS 设置里各项的色块: 深浅两套界面上白图标都看得清)。 */
private val HISTORY_INDIGO = Color(0xFF5E5CE6)
private val TV_BLUE = AppleSystemColor.Blue.dark
private val CONSOLE_TEAL = Color(0xFF0071A4)
private val TOGETHER_ORANGE = Color(0xFFC2410C)
private val NETWORK_GREEN = Color(0xFF1F7A3A)
private val SETTINGS_GRAY = Color(0xFF636366)
