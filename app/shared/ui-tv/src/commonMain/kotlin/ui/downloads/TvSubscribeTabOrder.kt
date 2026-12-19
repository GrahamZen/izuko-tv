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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.data.models.preference.resolveSavedOrder
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_tab_order_subtitle
import me.him188.ani.app.ui.subject.collection.TvTabOrderPage
import org.jetbrains.compose.resources.stringResource

/**
 * 订阅页标签的先后 (同追番页: 长按一个标签或动作面板「自定义标签顺序」, 开 [TvSubscribeTabOrderPage]). 存在 [ThemeSettings.tvSubscribeTabOrder]
 * (存标签的名字); 没排过、存的认不全时照 [TvSubscribeTab] 的默认顺序补齐 ([tvSubscribeTabOrderOf]).
 */
@Composable
internal fun rememberTvSubscribeTabOrder(): List<TvSubscribeTab> {
    val saved = LocalThemeSettings.current.tvSubscribeTabOrder
    return remember(saved) { tvSubscribeTabOrderOf(saved) }
}

/** 存着的名字 [saved] 对齐到此刻的几格: 认不出的丢掉, 缺的按默认位置补回 (见 [resolveSavedOrder]) */
internal fun tvSubscribeTabOrderOf(saved: List<String>): List<TvSubscribeTab> =
    resolveSavedOrder(saved.mapNotNull { name -> TvSubscribeTab.entries.firstOrNull { it.name == name } }, TvSubscribeTab.entries)

/**
 * 订阅页标签排先后的编辑页 (盖在订阅页上的窗口, 见 TvAdjustWindows): 排法同追番页 ([TvTabOrderPage]); [initialFocus] 是长按的那一格,
 * 离开时与存着的不同才写一次.
 */
@Composable
internal fun TvSubscribeTabOrderPage(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialFocus: TvSubscribeTab? = null,
    onCommit: (List<TvSubscribeTab>) -> Unit = {},
) {
    val settings = remember { GlobalKoin.get<SettingsRepository>() }
    TvTabOrderPage(
        defaults = TvSubscribeTab.entries,
        saved = tvSubscribeTabOrderOf(LocalThemeSettings.current.tvSubscribeTabOrder),
        label = { stringResource(it.label) },
        subtitle = stringResource(Lang.tv_subscribe_tab_order_subtitle),
        save = { order -> settings.themeSettings.update { copy(tvSubscribeTabOrder = order.map { it.name }) } },
        onNavigateBack = onNavigateBack,
        modifier = modifier,
        initialFocus = initialFocus,
        onCommit = onCommit,
    )
}
