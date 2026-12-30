/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.AppDataEraser
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.profile_clear_records_confirm
import me.him188.ani.app.ui.lang.settings_debug_erase_all
import me.him188.ani.app.ui.lang.settings_debug_erase_all_confirm
import me.him188.ani.app.ui.lang.settings_debug_erase_all_description

/** 「调试」里的「清除所有数据」, 只有登记了 [AppDataEraser] 的端 (iOS) 列: 安卓在系统的应用信息里就能清. */
internal fun TvSettingsItemsBuilder.eraseAllDataItem() {
    val eraser = runCatching { GlobalKoin.getOrNull<AppDataEraser>() }.getOrNull() ?: return
    run(
        Lang.settings_debug_erase_all, Lang.settings_debug_erase_all_description,
        confirm = TvSettingsConfirm(
            title = tvText(Lang.settings_debug_erase_all),
            text = tvText(Lang.settings_debug_erase_all_confirm),
            confirmLabel = tvText(Lang.profile_clear_records_confirm),
            destructive = true,
        ),
    ) {
        // 同删掉应用: 不撤 Bangumi 那边的令牌, 之前导出的设置备份还能登录回来。同一台再用账号密码登录时会撤掉这份旧的
        eraser.eraseOnNextLaunch()
    }
}
