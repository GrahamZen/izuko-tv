/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import me.him188.ani.app.data.models.preference.recognizesCopiedLinks
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_recognize_copied_links
import me.him188.ani.app.ui.lang.settings_recognize_copied_links_description
import me.him188.ani.app.ui.lang.settings_recognize_copied_links_description_ios
import me.him188.ani.utils.platform.currentPlatform
import me.him188.ani.utils.platform.isDesktop
import me.him188.ani.utils.platform.isIos

/** 设置「识别复制的 Bangumi 链接」: 只有触屏版设置页列, 电脑上不读剪贴板所以没有. 默认值与说明分平台: iOS 上读剪贴板时系统会先问, 默认关 (见 ThemeSettings.recognizeCopiedLinks). */
internal fun TvSettingsItemsBuilder.copiedLinksItem() {
    val theme = TvSettingKeys.theme
    toggleOf(
        listOf(theme, TvSettingKeys.touchPage), Lang.settings_recognize_copied_links,
        description = {
            tvText(
                if (currentPlatform().isIos()) Lang.settings_recognize_copied_links_description_ios
                else Lang.settings_recognize_copied_links_description,
            )
        },
        visible = { it[TvSettingKeys.touchPage] == true && !currentPlatform().isDesktop() },
        read = { it[theme]?.recognizesCopiedLinks ?: false },
        write = { on -> listOf(TvSettingsEdit.Update(theme) { it.copy(recognizeCopiedLinks = on) }) },
    )
}
