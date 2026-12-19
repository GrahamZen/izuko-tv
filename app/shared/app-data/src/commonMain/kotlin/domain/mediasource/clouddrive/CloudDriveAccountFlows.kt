/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.clouddrive

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import me.him188.ani.app.data.models.preference.CloudDriveAccount

/** 网盘 [driveId] 的账号 (见 [CloudDriveService.account]); 没有配置这个网盘为 null. 保存的数据源读出来以前不发 */
@OptIn(ExperimentalCoroutinesApi::class)
fun CloudDriveRegistry.accountFlow(driveId: String): Flow<CloudDriveAccount?> =
    drives.filterNotNull().flatMapLatest { all -> all.firstOrNull { it.driveId == driveId }?.account ?: flowOf(null) }.distinctUntilChanged()
