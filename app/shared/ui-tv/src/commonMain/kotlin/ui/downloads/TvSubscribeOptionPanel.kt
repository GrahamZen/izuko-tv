/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.ui.foundation.tv.nativeview.TV_NATIVE_CHIP_BADGE_SIZE
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionInfo
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionInfoItem
import me.him188.ani.app.ui.foundation.widgets.aniFocusContainerColor
import me.him188.ani.app.ui.foundation.widgets.aniFocusContentColor
import org.koin.mp.KoinPlatformTools

/*
 * 订阅里选项的共用件: 一行的说明 ([TvOptionInfo], 交给原生选项框)、胶囊里类别先后的小圆 ([TvOptionOrderBadge], Compose 的 [TvSubscribeChip] 用)、
 * 各档详细说明显不显示 ([TvOptionHelpStore]).
 */

/** 一行的说明 (与原生选项框同一份数据, 见 [TvNativeOptionInfo]) */
internal typealias TvOptionInfo = TvNativeOptionInfo

/** 一档的名字与说明 */
internal typealias TvOptionInfoItem = TvNativeOptionInfoItem

/** 胶囊里类别的先后: 一个小圆里写第几 (聚焦时反过来, 圆是聚焦的字色) */
@Composable
internal fun TvOptionOrderBadge(order: Int, focused: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(TV_OPTION_BADGE_SIZE)
            .background(if (focused) aniFocusContentColor() else scheme.primary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$order",
            color = if (focused) aniFocusContainerColor() else scheme.onPrimary,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

private val TV_OPTION_BADGE_SIZE = TV_NATIVE_CHIP_BADGE_SIZE

/**
 * 选项弹窗里各档的详细说明 (「说明」那一颗开的对比卡) 显不显示: 默认不显示 (弹窗只有选项, 不被说明撑大),
 * 整机一份 ([me.him188.ani.app.domain.subscription.SubscriptionSettings.optionHelp]), 各个弹窗共用.
 * 整个进程一份: 读在自己的作用域里常开着, 弹窗打开的第一帧就是存着的值 (打开后才去读的话, 开着说明的弹窗会先按收着画、
 * 下一帧再撑大). 主界面起来后先读一次 ([warmUp], 见 TvSubscribeFlowEffects), 第一个弹窗打开时已经读好.
 */
internal object TvOptionHelpStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** 应用没起来 (界面测试里) 时为 null: 说明照收着 */
    private val reads by lazy { KoinPlatformTools.defaultContext().getOrNull()?.getOrNull<SubscriptionReads>() }
    private val commands by lazy { KoinPlatformTools.defaultContext().getOrNull()?.getOrNull<SubscriptionCommands>() }

    val shown: StateFlow<Boolean> by lazy {
        (reads?.optionHelpFlow ?: flowOf(false)).stateIn(scope, SharingStarted.Eagerly, false)
    }

    /** 开始读 (不等谁来用) */
    fun warmUp() {
        shown
    }

    /** 写在自己的作用域里: 切完马上关弹窗也存得下 */
    fun set(on: Boolean) {
        scope.launch { commands?.setOptionHelp(on) }
    }
}
