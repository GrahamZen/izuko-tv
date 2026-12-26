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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.him188.ani.app.domain.tvremote.TvAppUpdateProgress
import me.him188.ani.app.domain.tvremote.TvRemoteAppUpdate
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_remote_unreachable_short
import me.him188.ani.app.ui.lang.touch_tv_update
import me.him188.ani.app.ui.lang.touch_tv_update_checking
import me.him188.ani.app.ui.lang.touch_tv_update_closed
import me.him188.ani.app.ui.lang.touch_tv_update_none
import org.jetbrains.compose.resources.stringResource

/**
 * 「电视」面板里「新版本」那一条说明底下的「更新电视上的 Izuko」: 电视自己下载安装 ([TvRemoteAppUpdate]), 做到哪一步、没成的原因写在按钮上面.
 * 别处 (网页控制台、另一台手机) 已经让它在装的, 打开就看得到.
 *
 * @param version 通知说的那一版
 * @param canStart 电视上还列着这一条 (还没更新); 更新完它就没了, 这时只写结果
 */
@Composable
internal fun TouchTvAppUpdate(version: String, canStart: Boolean) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsStateWithLifecycle()
    val root = target?.root ?: return
    // 电视换了 IP 时控制台还是同一个, 进度接着显示
    val console = link.console(root)
    val update = remember(console, version) { TvRemoteAppUpdate(console, version) }
    LaunchedEffect(update) { update.run() }
    val progress by update.progress.collectAsStateWithLifecycle()
    TouchTvAppUpdateContent(progress, tvName = remember(root) { link.nameOf(root) }, canStart = canStart, onUpdate = update::update)
}

@Composable
internal fun TouchTvAppUpdateContent(progress: TvAppUpdateProgress, tvName: String, canStart: Boolean, onUpdate: () -> Unit) {
    val text = when (val it = progress.text) {
        is TvAppUpdateProgress.Text.FromTv -> it.text
        TvAppUpdateProgress.Text.Checking -> stringResource(Lang.touch_tv_update_checking)
        TvAppUpdateProgress.Text.UpToDate -> stringResource(Lang.touch_tv_update_none)
        TvAppUpdateProgress.Text.TvClosed -> stringResource(Lang.touch_tv_update_closed)
        TvAppUpdateProgress.Text.Unreachable -> stringResource(Lang.touch_phone_remote_unreachable_short, tvName)
        null -> null
    }
    if (text == null && !canStart) return
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        text?.let {
            val scheme = MaterialTheme.colorScheme
            Text(it, style = MaterialTheme.typography.bodyMedium, color = if (progress.failed) scheme.error else scheme.onSurfaceVariant)
        }
        progress.progress?.let { value -> LinearProgressIndicator(progress = { value }, Modifier.fillMaxWidth()) }
        if (canStart) {
            Button(onUpdate, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !progress.working) {
                Text(stringResource(Lang.touch_tv_update))
            }
        }
    }
}
