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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.tvremote.TvLoginOffer
import me.him188.ani.app.domain.tvremote.TvLoginProgress
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.tvLoginOffersToShow
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_tv_sync_login
import me.him188.ani.app.ui.lang.touch_tv_sync_login_failed
import me.him188.ani.app.ui.lang.touch_tv_sync_login_from
import me.him188.ani.app.ui.lang.touch_tv_sync_login_to
import me.him188.ani.app.ui.lang.touch_tv_sync_login_working
import org.jetbrains.compose.resources.stringResource

/**
 * 「与其他设备同步」那一页的「Bangumi 登录」一行要写的: 一方没登录、而且能用另一方的账号帮忙登录时才有 (见 TvSyncLogins).
 *
 * @property offers 帮哪几处; 用对方的账号登录这台时只有一处
 * @property devices 与 [offers] 对应的设备名
 */
internal data class TvSyncLoginOption(
    val offers: List<TvLoginOffer>,
    val devices: List<String>,
    val progress: TvLoginProgress? = null,
) {
    val busy: Boolean get() = progress == TvLoginProgress.WORKING
}

/** 帮不上时为 null */
@Composable
internal fun rememberTvSyncLoginOption(): TvSyncLoginOption? {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val logins = remember { GlobalKoin.get<TvRemoteSync>().logins }
    val all by logins.offers.collectAsState()
    val target by link.target.collectAsState()
    val progress by logins.progress.collectAsState()
    val offers = tvLoginOffersToShow(all, target?.root).ifEmpty { return null }
    return TvSyncLoginOption(offers, offers.map { link.nameOf(it.root) }, progress)
}

/** 「Bangumi 登录」那一行: 勾上、点「保存并同步」就登录, 登上以后这一行就没有了; 正在登时勾选框换成转圈, 点不了 */
@Composable
internal fun TvSyncLoginRow(option: TvSyncLoginOption, checked: Boolean, onToggle: () -> Unit) {
    val offer = option.offers.first()
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = !option.busy, role = Role.Checkbox) { onToggle() }.padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (option.busy) CircularProgressIndicator(Modifier.padding(2.dp).size(20.dp), strokeWidth = 2.dp) else Checkbox(checked = checked, onCheckedChange = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Lang.touch_tv_sync_login), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(if (offer.toPeer) Lang.touch_tv_sync_login_to else Lang.touch_tv_sync_login_from, option.devices.joinToString(), offer.account),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            option.progress?.let {
                Text(
                    stringResource(if (option.busy) Lang.touch_tv_sync_login_working else Lang.touch_tv_sync_login_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (option.busy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
