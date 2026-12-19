/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelContent

// 订阅的界面 (订阅页的 hero 扩展、弹窗、引导) 照电视做, 只在安卓上: iOS 与电脑版没有订阅入口 (LocalTvSubscribeFlow 为 null), 走不到这里.

@Composable
internal actual fun rememberTvSubscribePanel(
    lastButton: () -> TvSubscribeButton,
    onButtonFocused: (TvSubscribeButton) -> Unit,
    onLeaveFromRow: (String) -> Unit,
): TvSubscribePanel = NoTvSubscribePanel

private object NoTvSubscribePanel : TvSubscribePanel {
    override var onFlipPastEnd: ((Int) -> Unit)? = null
    override fun focusLanding(row: String?): Boolean = false
}

@Composable
internal actual fun TvSubscribeHeroContent(
    extension: TvSubscribePanel,
    card: TvSubscribeCard?,
    snapshot: TvSubscribeSnapshot?,
    model: TvSubscribeModel,
    scope: CoroutineScope,
    onUnsubscribed: () -> Unit,
    onOpenDetails: () -> Unit,
) {
}

@Composable
internal actual fun TvSubscribeNewWorksHeroContent(
    extension: TvSubscribePanel,
    card: TvSubscribeCard,
    cardWatch: NewWorksWatch,
    model: TvSubscribeModel,
    onClosed: () -> Unit,
) {
}

@Composable
internal actual fun TvSubscribeOnboardingShownEffect(onShown: () -> Unit) {
    LaunchedEffect(Unit) { onShown() }
}

@Composable
internal actual fun TvSubscribeReviewPanel(
    content: TvNativeOptionPanelContent,
    pages: List<TvNativeOptionPanelContent>,
    listener: TvNativeDialogListener,
    onStep: (forward: Boolean, held: Boolean) -> Unit,
    modifier: Modifier,
) {
}
