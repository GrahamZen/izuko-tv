/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TvOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.domain.tvremote.TvAppState
import me.him188.ani.app.domain.tvremote.TvFrontAction
import me.him188.ani.app.domain.tvremote.TvLaunchQrMode
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenu
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenuItem
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_remote_unreachable_short
import me.him188.ani.app.ui.lang.touch_phone_sheet_cancel
import me.him188.ani.app.ui.lang.touch_phone_tv_away_cache
import me.him188.ani.app.ui.lang.touch_phone_tv_away_cache_restricted
import me.him188.ani.app.ui.lang.touch_phone_tv_away_enable
import me.him188.ani.app.ui.lang.touch_phone_tv_away_grant
import me.him188.ani.app.ui.lang.touch_phone_tv_away_open
import me.him188.ani.app.ui.lang.touch_phone_tv_front_confirm
import me.him188.ani.app.ui.lang.touch_phone_tv_front_enable
import me.him188.ani.app.ui.lang.touch_phone_tv_front_followed
import me.him188.ani.app.ui.lang.touch_phone_tv_front_next_step
import me.him188.ani.app.ui.lang.touch_phone_tv_got_it
import me.him188.ani.app.ui.lang.touch_phone_tv_grant_steps
import me.him188.ani.app.ui.lang.touch_phone_tv_how_to_grant
import me.him188.ani.app.ui.lang.touch_phone_tv_open_izuko
import me.him188.ani.app.ui.lang.touch_phone_tv_qr_ask
import me.him188.ani.app.ui.lang.touch_phone_tv_qr_auto
import me.him188.ani.app.ui.lang.touch_phone_tv_qr_auto_closed
import me.him188.ani.app.ui.lang.touch_phone_tv_qr_close
import me.him188.ani.app.ui.lang.touch_phone_tv_qr_closed
import me.him188.ani.app.ui.lang.touch_phone_tv_qr_hide
import me.him188.ani.app.ui.lang.touch_phone_tv_qr_keep
import me.him188.ani.app.ui.lang.touch_phone_tv_qr_keep_toast
import me.him188.ani.app.ui.lang.touch_phone_tv_qr_next_time
import me.him188.ani.app.ui.lang.touch_phone_tv_qr_showing
import org.jetbrains.compose.resources.stringResource

/*
 * 电视上的 Izuko 在不在前台、启动二维码弹窗开着没有, 手机上照网页控制台的做法给 (见 docs/contributing/code/tv-remote.md「电视在不在前台」):
 * 数据是连着的那台电视的 [TvRemoteLink.appState]; 「打开 Izuko」按电视上「从手机打开 Izuko」开没开、授没授权分三态 ([TvFrontAction]).
 */

/** 连着的那台电视上 Izuko 的样子 (有界面在看才读, 退到后台不读); 没连电视、读不到时 null. */
@Composable
internal fun rememberTvAppState(): TvAppState? {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    return link.appState.collectAsStateWithLifecycle().value
}

/** 「电视当前没有显示 Izuko…」那句 (三态各一句, 有没下完的 BT 缓存停着时再补一句), 同网页控制台页顶那一条. */
@Composable
internal fun tvAwayText(state: TvAppState): String {
    val main = when (state.frontAction) {
        TvFrontAction.Open -> stringResource(Lang.touch_phone_tv_away_open)
        TvFrontAction.HowToGrant -> stringResource(Lang.touch_phone_tv_away_grant)
        TvFrontAction.Enable -> stringResource(Lang.touch_phone_tv_away_enable)
    }
    val cache = when {
        !state.cachePending -> ""
        state.bgRestricted -> stringResource(Lang.touch_phone_tv_away_cache_restricted)
        else -> stringResource(Lang.touch_phone_tv_away_cache)
    }
    return main + cache
}

/**
 * 「打开 Izuko」那颗按钮背后的事与它要弹的框 ([Dialogs] 画): 开了也授了权就直接切 (`api/tv/front`, 提示电视给的结果);
 * 开了没授权说怎么授权; 没开先问要不要开, 开了能切就切, 不能就说下一步 (电视给的那句, 或授权方法). 做完当场再读一次电视.
 * 手机上不关电视的「从手机打开 Izuko」(要关在网页控制台的设置里); 打开「播放到电视」时自动开它 (TvRemoteLink.followFront).
 */
@Stable
internal class TouchPhoneTvFront(
    private val link: TvRemoteLink,
    private val scope: CoroutineScope,
    private val toaster: Toaster,
    /** 连不上时提示的那句 (带着这台电视的地址) */
    private val unreachableText: String,
) {
    /** 要弹的框: 问要不要开、说一段话 (怎么授权 / 下一步) */
    var dialog by mutableStateOf<TvFrontDialog?>(null)

    private val console: TvRemoteConsole? get() = link.target.value?.root?.let(link::console)

    fun act(state: TvAppState) {
        when (state.frontAction) {
            TvFrontAction.Open -> open()
            TvFrontAction.HowToGrant -> dialog = TvFrontDialog.HowToGrant
            TvFrontAction.Enable -> dialog = TvFrontDialog.ConfirmEnable
        }
    }

    fun open() {
        val c = console ?: return
        scope.launch {
            report(c.bringToFront())
            link.refreshAppState()
        }
    }

    /** 开电视上的「从手机打开 Izuko」(问过了): 开了而且已经授权就顺手切过去, 还差授权就说下一步 */
    private fun enable() {
        val c = console ?: return
        scope.launch {
            when (val result = c.setBringToFront(true)) {
                is TvRemoteResult.Ok -> {
                    val granted = (result.body["granted"] as? JsonPrimitive)?.booleanOrNull == true
                    if (granted) report(c.bringToFront())
                    else dialog = TvFrontDialog.NextStep((result.body["message"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                }
                is TvRemoteResult.Rejected -> if (result.message.isNotBlank()) toaster.toast(result.message)
                TvRemoteResult.Unreachable -> toaster.toast(unreachableText)
            }
            link.refreshAppState()
        }
    }

    private fun report(result: TvRemoteResult) {
        when (result) {
            is TvRemoteResult.Ok -> (result.body["message"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let(toaster::toast)
            is TvRemoteResult.Rejected -> if (result.message.isNotBlank()) toaster.toast(result.message)
            TvRemoteResult.Unreachable -> toaster.toast(unreachableText)
        }
    }

    /** 这几样要弹的框; 放在用到 [TouchPhoneTvFront] 的那一页里画 */
    @Composable
    fun Dialogs() {
        when (val d = dialog) {
            null -> {}
            TvFrontDialog.ConfirmEnable -> AniAlertDialog(
                onDismissRequest = { dialog = null },
                text = { Text(stringResource(Lang.touch_phone_tv_front_confirm)) },
                dismissButton = { AniTextButton(onClick = { dialog = null }) { Text(stringResource(Lang.touch_phone_sheet_cancel)) } },
                confirmButton = {
                    AniTextButton(
                        onClick = {
                            dialog = null
                            enable()
                        },
                    ) { Text(stringResource(Lang.touch_phone_tv_front_enable)) }
                },
            )

            TvFrontDialog.HowToGrant -> MessageDialog(stringResource(Lang.touch_phone_tv_grant_steps))
            is TvFrontDialog.NextStep -> MessageDialog(
                d.message.ifBlank { stringResource(Lang.touch_phone_tv_front_next_step, stringResource(Lang.touch_phone_tv_grant_steps)) },
            )
        }
    }

    @Composable
    private fun MessageDialog(text: String) {
        AniAlertDialog(
            onDismissRequest = { dialog = null },
            text = { Text(text) },
            confirmButton = { AniTextButton(onClick = { dialog = null }) { Text(stringResource(Lang.touch_phone_tv_got_it)) } },
        )
    }
}

internal sealed interface TvFrontDialog {
    data object ConfirmEnable : TvFrontDialog
    data object HowToGrant : TvFrontDialog

    /** 开了还差授权: 电视给的那句 ([message], 空时写授权方法) */
    class NextStep(val message: String) : TvFrontDialog
}

@Composable
internal fun rememberTouchPhoneTvFront(): TouchPhoneTvFront {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val target by link.target.collectAsStateWithLifecycle()
    val unreachable = stringResource(Lang.touch_phone_remote_unreachable_short, target?.root?.let(SettingsBackupFromDevice::hostOf).orEmpty())
    return remember(link, scope, toaster, unreachable) { TouchPhoneTvFront(link, scope, toaster, unreachable) }
}

/** 「打开 Izuko」那颗按钮的字 (三态里的「查看授权方法」不一样) */
@Composable
internal fun tvFrontButtonLabel(state: TvAppState?): String =
    if (state?.frontAction == TvFrontAction.HowToGrant) stringResource(Lang.touch_phone_tv_how_to_grant) else stringResource(Lang.touch_phone_tv_open_izuko)

/**
 * 动作面板「播放到电视」上面那一行: 电视上没在显示 Izuko 时才有 ([state].away), 左边那句说明 ([tvAwayText]), 右边「打开 Izuko」(三态见 [TouchPhoneTvFront]).
 */
@Composable
internal fun TouchPhoneTvAwayRow(state: TvAppState, front: TouchPhoneTvFront, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.TvOff, contentDescription = null, tint = colors.error)
        Text(tvAwayText(state), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        FilledTonalButton(onClick = { front.act(state) }) { Text(tvFrontButtonLabel(state)) }
    }
    front.Dialogs()
}

/**
 * 连着的那台电视上启动时的二维码弹窗还开着时, 底栏上方浮的那一条 (同网页控制台那一条): 「电视上的二维码仍在显示」、收起 (这一次不再说)、
 * 「关闭电视上的二维码」、「以后:」每次询问 / 自动关闭 / 保持显示 (记在手机上, [TvRemoteLink.launchQrMode]; 「我的 → 电视」里也能改).
 * 选了自动关闭的, 看到开着就替电视关掉 (这次也顺手关), 不画这一条; 选了保持显示的不画.
 */
@Composable
fun TouchPhoneLaunchQrBanner(modifier: Modifier = Modifier) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val state = rememberTvAppState()
    val mode by link.launchQrMode.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val closedText = stringResource(Lang.touch_phone_tv_qr_closed)
    val autoClosedText = stringResource(Lang.touch_phone_tv_qr_auto_closed)
    val keepText = stringResource(Lang.touch_phone_tv_qr_keep_toast)
    val open = state?.launchDialog == true
    // 收起只管这一次打开: 电视上关了 (或换了一台) 再开就又说
    var dismissed by remember { mutableStateOf(false) }
    LaunchedEffect(open) { if (!open) dismissed = false }

    fun close(auto: Boolean) {
        val console = link.target.value?.root?.let(link::console) ?: return
        scope.launch {
            if (console.closeLaunchDialog(auto) == true) toaster.toast(if (auto) autoClosedText else closedText)
            link.refreshAppState()
        }
    }
    LaunchedEffect(open, mode) { if (open && mode == TvLaunchQrMode.Auto) close(auto = true) }

    if (!open || dismissed || mode != TvLaunchQrMode.Ask) return
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Lang.touch_phone_tv_qr_showing), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = { dismissed = true }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(Lang.touch_phone_tv_qr_hide))
                }
            }
            Row(
                Modifier.padding(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = { close(auto = false) }) { Text(stringResource(Lang.touch_phone_tv_qr_close)) }
                Text(stringResource(Lang.touch_phone_tv_qr_next_time), style = MaterialTheme.typography.bodySmall)
                TvLaunchQrModeChooser(mode) { picked ->
                    scope.launch { link.setLaunchQrMode(picked) }
                    when (picked) {
                        // 选自动关闭 = 这次也顺手关 (上面的 LaunchedEffect 跟着 mode 变就会关)
                        TvLaunchQrMode.Auto -> {}
                        TvLaunchQrMode.Keep -> toaster.toast(keepText)
                        TvLaunchQrMode.Ask -> {}
                    }
                }
            }
        }
    }
}

/** 「每次询问 / 自动关闭 / 保持显示」: 点了贴着按钮弹一个下拉菜单, 当前那项打勾 */
@Composable
internal fun TvLaunchQrModeChooser(mode: TvLaunchQrMode, onPick: (TvLaunchQrMode) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text(tvLaunchQrModeLabel(mode)) }
        AniDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (m in TvLaunchQrMode.entries) {
                AniDropdownMenuItem(
                    text = { Text(tvLaunchQrModeLabel(m)) },
                    selected = m == mode,
                    onClick = {
                        expanded = false
                        if (m != mode) onPick(m)
                    },
                )
            }
        }
    }
}

@Composable
internal fun tvLaunchQrModeLabel(mode: TvLaunchQrMode): String = when (mode) {
    TvLaunchQrMode.Ask -> stringResource(Lang.touch_phone_tv_qr_ask)
    TvLaunchQrMode.Auto -> stringResource(Lang.touch_phone_tv_qr_auto)
    TvLaunchQrMode.Keep -> stringResource(Lang.touch_phone_tv_qr_keep)
}

/** 名字右边那颗「打开 Izuko」: 电视上在显示 Izuko 时变灰 (不用切); 三态同 [TouchPhoneTvAwayRow]. */
@Composable
internal fun TouchPhoneTvFrontButton(state: TvAppState?, front: TouchPhoneTvFront) {
    FilledTonalButton(onClick = { state?.let(front::act) }, enabled = state?.away == true) {
        Text(tvFrontButtonLabel(state))
    }
    front.Dialogs()
}

/**
 * 打开「播放到电视」时顺手开了电视上的「从手机打开 Izuko」([TvRemoteLink.frontFollowed]): 提示一句, 还差授权时接上电视说的下一步.
 * 放在手机外壳里 (面板关了也收得到).
 */
@Composable
fun TouchPhoneTvFrontFollowedToast() {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val toaster = LocalToaster.current
    val followed = stringResource(Lang.touch_phone_tv_front_followed)
    LaunchedEffect(link) {
        link.frontFollowed.collect { f ->
            toaster.toast(if (f.granted || f.message.isBlank()) followed else followed + f.message)
        }
    }
}
