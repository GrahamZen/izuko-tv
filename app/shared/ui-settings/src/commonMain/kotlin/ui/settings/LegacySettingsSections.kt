/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */


package me.him188.ani.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import me.him188.ani.app.ui.settings.tabs.log.PlatformLoggingItems
import me.him188.ani.app.ui.settings.tabs.media.BackupSettings

/**
 * 原来设置页里的几块内容, 给触屏设置页整块嵌进去用: 设置备份 (经剪贴板) 与这一端的日志项在清单里没有,
 * 没有 Web 控制台的端 (iOS) 只能在这里做. 每一块放在不自己滚动的容器里.
 */
enum class LegacySettingsSection {
    /** 「设置备份」: 经剪贴板导出、导入. */
    BACKUP,

    /** 「日志」里这一端的日志项 (分享或复制日志等); 不含原来那一行反馈链接. */
    LOG,
}

/** 画 [section] 那一块, 接线同原来的设置页. */
@Composable
fun LegacySettingsSectionContent(
    vm: SettingsViewModel,
    section: LegacySettingsSection,
    modifier: Modifier = Modifier,
) {
    when (section) {
        LegacySettingsSection.BACKUP -> SettingsTab(modifier) { BackupSettings(vm.cacheDirectoryGroupState) }
        LegacySettingsSection.LOG -> Column(modifier.fillMaxWidth()) {
            PlatformLoggingItems(ListItemDefaults.colors(containerColor = Color.Transparent))
        }
    }
}
