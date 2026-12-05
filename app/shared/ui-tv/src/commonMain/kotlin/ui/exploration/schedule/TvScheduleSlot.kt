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
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.SubjectDetailPlaceholder
import me.him188.ani.app.ui.exploration.schedule.grid.TvScheduleGridPage
import me.him188.ani.app.ui.foundation.session.TvTouchBackButton
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.ProvideTvScrollActivity
import me.him188.ani.app.ui.foundation.tv.TvPosterWallTheme
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.main.TouchPhoneTab
import me.him188.ani.app.ui.main.TouchPhoneTabBarOnPage
import me.him188.ani.app.ui.main.touchPhoneTabBarInset

/**
 * 新番时间表插槽 ([SchedulePageVariant]) 的电视版, 电视包与 iPad 两套外壳共用: 海报墙版式, 换上海报墙那套灰阶底色.
 *
 * 时间表是单独一页 (从探索页进来), 电视版没有侧边栏也没有返回: 触屏上 ([LocalTvTouchInputEnabled]) 左上角补一颗 ([onBack], 同侧边栏上的返回).
 * 手机上 ([isTouchPhone]) 它是底部标签栏的一项: 用上游的手机时间表 ([ScheduleScreen]: 日期一行横滑, 下面一天一列、一行一部),
 * 不放返回, 底部照主页画标签栏.
 */
@Composable
fun TvScheduleSlot(presentation: SchedulePagePresentation, onRetry: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    if (isTouchPhone()) {
        val navigator = LocalNavigator.current
        Box(modifier) {
            // 不再转回本插槽
            CompositionLocalProvider(LocalSchedulePageVariant provides null) {
                ScheduleScreen(
                    presentation,
                    onRetry,
                    onClickItem = {
                        navigator.navigateSubjectDetails(
                            it.subjectId,
                            placeholder = SubjectDetailPlaceholder(
                                id = it.subjectId,
                                name = it.subjectOriginalTitle,
                                nameCN = it.subjectTitle,
                                coverUrl = it.imageUrl,
                            ),
                        )
                    },
                    Modifier.fillMaxSize().padding(bottom = touchPhoneTabBarInset()),
                )
            }
            TouchPhoneTabBarOnPage(TouchPhoneTab.Schedule, onBack)
        }
        return
    }
    Box(modifier) {
        ProvideTvScrollActivity {
            TvPosterWallTheme {
                TvScheduleGridPage(presentation, onRetry, Modifier.fillMaxSize())
            }
        }
        if (LocalTvTouchInputEnabled.current) {
            TvTouchBackButton(onBack)
        }
    }
}
