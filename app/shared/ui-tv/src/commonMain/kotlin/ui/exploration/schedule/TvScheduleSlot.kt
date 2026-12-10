/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.schedule

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.exploration.schedule.grid.TvScheduleGridPage
import me.him188.ani.app.ui.foundation.LocalPlatform
import me.him188.ani.app.ui.foundation.session.TvTouchBackButton
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.ProvideTvScrollActivity
import me.him188.ani.app.ui.foundation.tv.TvPosterWallTheme
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.exploration_schedule
import me.him188.ani.app.ui.lang.tv_rail_back
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_ITEM
import me.him188.ani.app.ui.main.TOUCH_PHONE_HEADER_VERTICAL_PADDING
import me.him188.ani.app.ui.main.TouchPhoneGlassCircle
import me.him188.ani.app.ui.main.touchPhoneNativeTopBar
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import me.him188.ani.app.ui.main.TouchPhoneHeaderRow
import me.him188.ani.app.ui.main.touchPhoneTopInset
import me.him188.ani.app.ui.main.touchPhoneTopInsets
import me.him188.ani.utils.platform.isIos
import org.jetbrains.compose.resources.stringResource

/**
 * 新番时间表插槽 ([SchedulePageVariant]) 的电视版, 电视包与 iPad 两套外壳共用: 海报墙版式, 换上海报墙那套灰阶底色.
 *
 * 时间表是单独一页 (从探索页、手机首页顶栏的日历进来), 电视版没有侧边栏也没有返回. 触屏上 ([LocalTvTouchInputEnabled]) 补一颗返回 ([onBack]):
 * 平板上在左上角 (同侧边栏上的返回), 日期行从它右边排起; 手机上 ([isTouchPhone]) 顶上一行是返回与标题 (同首页顶栏那一行的位置与尺寸,
 * 返回同搜索页左上那颗), 日期行在它下面, 都固定不动, 海报墙在下面滚.
 */
@Composable
fun TvScheduleSlot(presentation: SchedulePagePresentation, onRetry: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val phone = isTouchPhone()
    // 手机: 让开安全区与标题那一行
    val topInset = if (phone) touchPhoneTopInset() + TOUCH_PHONE_HEADER_ITEM + TOUCH_PHONE_HEADER_VERTICAL_PADDING * 2 else 0.dp
    Box(modifier) {
        ProvideTvScrollActivity {
            TvPosterWallTheme {
                TvScheduleGridPage(presentation, onRetry, Modifier.fillMaxSize(), topInset = topInset)
                // 在海报墙那套配色里画, 字色与日期行一致
                if (phone) TouchPhoneScheduleTitle(onBack)
            }
        }
        if (!phone && LocalTvTouchInputEnabled.current) TvTouchBackButton(onBack)
    }
}

/** 手机上时间表顶上那一行: 返回 (同搜索页左上那颗) 与「新番时间表」。 */
@Composable
private fun TouchPhoneScheduleTitle(onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TouchPhoneHeaderRow(Modifier.windowInsetsPadding(touchPhoneTopInsets)) {
        // 同搜索页左上那颗: 同底栏的玻璃圆钮 (见 TouchPhoneGlassCircle); 交给系统画时 (iPhone iOS 26 起, 见 TouchPhoneNativeTopBarHost) 只留它的位置
        if (touchPhoneNativeTopBar()) {
            Spacer(Modifier.size(TOUCH_PHONE_HEADER_ITEM))
        } else {
            TouchPhoneGlassCircle(onClick = onBack) {
                Icon(
                    if (LocalPlatform.current.isIos()) Icons.Rounded.ArrowBackIosNew else Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(Lang.tv_rail_back),
                )
            }
        }
        Text(stringResource(Lang.exploration_schedule), style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
    }
}
