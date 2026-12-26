/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import me.him188.ani.app.domain.tvremote.TvPairingBook
import me.him188.ani.app.domain.tvremote.TvSyncStore
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.focus.tvWindowInitialFocus
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.widgets.AniFocusActionButton
import me.him188.ani.app.ui.foundation.widgets.AniFullScreenDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_remote_pair_cancel
import me.him188.ani.app.ui.lang.tv_remote_pair_other_account
import me.him188.ani.app.ui.lang.tv_remote_pair_same_account
import me.him188.ani.app.ui.lang.tv_remote_pair_title
import org.jetbrains.compose.resources.stringResource

/**
 * 有设备请求第一次连接时 ([request], 见 [TvPairingBook]) 整屏 ([AniFullScreenDialog]) 显示配对码, 同 AirPlay: 上面是谁在请求连接,
 * 中间是大号的 4 位码 (每分钟换一个, 换的时候淡入), 下面 [codeHint] 说在哪输入, 对方报了 Bangumi 账号时写一行是不是跟这台设备同一个账号 (只是提示),
 * [message] 说连上后它能做什么, 只有「取消」(焦点在它上面, 按返回也算取消). 对方输对了、撤回了、5 分钟没配上, 这一屏自己收起.
 */
@Composable
internal fun PairingCodeDialog(
    book: TvPairingBook,
    request: TvPairingBook.Request,
    codeHint: String,
    message: String,
    onCancel: () -> Unit,
) {
    // 到点换码、到点收起
    LaunchedEffect(request.id) {
        while (true) {
            val next = book.tick() ?: break
            delay(next.coerceAtLeast(1))
        }
    }
    // 这台设备登着哪个 Bangumi 账号 (本地用户、没登录为 null)
    val selfAccount by produceState<Int?>(null) {
        value = GlobalKoin.getOrNull<TvSyncStore>()?.identity()?.bangumiId
    }
    // 手机竖着放不下电视上那么大的四个字
    val phone = isTouchPhone()
    AniFullScreenDialog(onDismissRequest = onCancel) {
        val scheme = MaterialTheme.colorScheme
        Column(
            Modifier.fillMaxSize().padding(if (phone) 24.dp else 48.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(Lang.tv_remote_pair_title, request.device),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(36.dp))
            Crossfade(request.code, label = "pairing code") { code ->
                Row(horizontalArrangement = Arrangement.spacedBy(if (phone) 18.dp else 28.dp)) {
                    for (digit in code) {
                        Text(
                            digit.toString(),
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontSize = if (phone) 80.sp else 112.sp,
                                lineHeight = if (phone) 88.sp else 120.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                            ),
                        )
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
            Text(
                codeHint,
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onBackground.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
            )
            val accountName = request.accountName
            val accountLine = when {
                request.accountId != null && request.accountId == selfAccount -> stringResource(Lang.tv_remote_pair_same_account)
                accountName != null -> stringResource(Lang.tv_remote_pair_other_account, accountName)
                else -> null
            }
            if (accountLine != null) {
                Spacer(Modifier.height(10.dp))
                Text(accountLine, style = MaterialTheme.typography.titleSmall, color = scheme.primary, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                message,
                Modifier.widthIn(max = 640.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onBackground.copy(alpha = 0.6f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(40.dp))
            // 弹窗是独立窗口, 不指定的话遥控器上焦点不在任何按钮上
            AniFocusActionButton(onClick = onCancel, modifier = Modifier.tvWindowInitialFocus()) {
                Text(stringResource(Lang.tv_remote_pair_cancel), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
