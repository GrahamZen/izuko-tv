/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import me.him188.ani.app.domain.subscription.FollowSeriesMode
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.foundation.AniUiBehavior

/*
 * 形态适配接缝 (phone 变体): 每个 formFactor flavor 各提供一份同名实现,
 * MainActivity 只调用它, 因此不必知道自己跑在什么设备上. 见 src/izukoTv 下的对应文件.
 */

/** 没有后台运行. */
@Suppress("UNUSED_PARAMETER")
internal fun onFormFactorProcessStart(context: Context) {
    // no-op
}

/** 指针设备 (触屏/鼠标) 的界面行为. */
internal val formFactorUiBehavior: AniUiBehavior get() = AniUiBehavior.Default

/** 不自动定界面缩放. */
@Suppress("UNUSED_PARAMETER")
internal fun formFactorAutoUiScaleEligible(context: Context): Boolean = false

/** 只有电视包分平板模式与电视模式. */
@Suppress("UNUSED_PARAMETER")
internal fun formFactorTabletMode(context: Context): Boolean = false

/** 没有订阅的界面. */
@Suppress("UNUSED_PARAMETER")
internal fun formFactorFollowSeries(context: Context): FollowSeriesMode = FollowSeriesMode.Never

/** 无需安装任何界面变体, 原样组合 ([aniNavigator] 只有 TV 形态用得到). */
@Composable
internal fun InstallFormFactorUi(aniNavigator: AniNavigator, content: @Composable () -> Unit) = content()

/** 应用状态读出来之前什么都不画, 露出窗口底色. */
@Composable
internal fun FormFactorStartupPlaceholder() {
}

/** 无需额外初始化. */
internal fun onFormFactorActivityCreated(activity: ComponentActivity) {
    // no-op
}
