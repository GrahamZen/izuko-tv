/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.ui.foundation.consumeHeldConfirmKey
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenu
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenuItem
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.rememberTvBesideAnchorPositionProvider
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_edit
import me.him188.ani.app.ui.lang.tv_subscribe_new_works_turn_off
import org.jetbrains.compose.resources.stringResource

/**
 * 订阅页「等待开播」里新作通知的卡 ([TvSubscribeCard.newWorks]) 长按弹的菜单: 摆法同别的卡的收藏菜单 (摆在卡旁边, 打开后吞掉长按残余的确认键),
 * 只两项, 同它详情里那两颗按钮 ([TvSubscribeNewWorksHeroContent]) —— 「编辑」开那个系列的订阅弹窗 ([TvSubscribeFlow.openNewWorksSeries]),
 * 「关闭新作通知」不确认、弹提示 ([TvSubscribeFlow.turnOffNewWorks]). 它不是一部作品, 没有收藏状态与订阅那几项. 选了先动作再收起菜单.
 */
@Composable
internal fun TvSubscribeNewWorksMenu(watch: NewWorksWatch, expanded: Boolean, onDismissRequest: () -> Unit) {
    val flow = LocalTvSubscribeFlow.current
    val toaster = LocalToaster.current
    AniDropdownMenu(
        expanded,
        onDismissRequest = onDismissRequest,
        modifier = Modifier.consumeHeldConfirmKey(),
        offset = DpOffset(x = 0.dp, y = 4.dp),
        positionProvider = rememberTvBesideAnchorPositionProvider(),
    ) {
        AniDropdownMenuItem(
            text = { Text(stringResource(Lang.tv_subscribe_new_works_edit)) },
            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
            onClick = {
                flow?.openNewWorksSeries(watch)
                onDismissRequest()
            },
        )
        AniDropdownMenuItem(
            text = { Text(stringResource(Lang.tv_subscribe_new_works_turn_off)) },
            leadingIcon = { Icon(Icons.Rounded.NotificationsOff, null) },
            onClick = {
                flow?.turnOffNewWorks(watch, toaster)
                onDismissRequest()
            },
        )
    }
}
