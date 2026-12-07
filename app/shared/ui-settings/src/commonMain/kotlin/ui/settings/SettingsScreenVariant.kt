/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * 设置页的另一种画法 (电视的原生三栏、触屏版), 由 TV 包注入 ([LocalSettingsScreenVariant], 见 TvPageVariants): 整个替换 [SettingsScreen].
 * [vm] 是原来设置页的 ViewModel (状态照用), [loadOpenSourceLibrariesJsons] 给开源许可列表.
 */
fun interface SettingsScreenVariant {
    @Composable
    fun Content(
        vm: SettingsViewModel,
        initialTab: SettingsTab?,
        loadOpenSourceLibrariesJsons: suspend () -> List<ByteArray>,
        modifier: Modifier,
    )
}

val LocalSettingsScreenVariant = staticCompositionLocalOf<SettingsScreenVariant?> { null }

/** 注入了 [SettingsScreenVariant] 就画它, 返回 true ([SettingsScreen] 据此不再画自己). */
@Composable
internal fun settingsScreenVariantShown(
    vm: SettingsViewModel,
    loadOpenSourceLibrariesJsons: suspend () -> List<ByteArray>,
    modifier: Modifier,
    initialTab: SettingsTab?,
): Boolean {
    val variant = LocalSettingsScreenVariant.current ?: return false
    variant.Content(vm, initialTab, loadOpenSourceLibrariesJsons, modifier)
    return true
}
