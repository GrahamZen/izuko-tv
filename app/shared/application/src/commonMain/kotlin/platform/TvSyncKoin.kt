/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.tvremote.TvSyncLedger
import me.him188.ani.app.domain.tvremote.TvSyncStore
import me.him188.ani.utils.io.resolve
import org.koin.core.module.Module

/**
 * 手机与电视同步观看数据 (docs/contributing/code/tv-sync.md), 两边都要的那一份: 读写本机这个用户的数据 ([TvSyncStore]);
 * 账本按用户一份, 存在数据目录的 `tv-sync.json` (多用户时文件名按用户另起, 见 [TvSyncLedger])。
 */
internal fun Module.tvSync(getContext: () -> Context) {
    single<TvSyncStore> {
        val dir = getContext().files.dataDir
        TvSyncStore(
            database = get(),
            history = get(),
            subjects = get(),
            users = get(),
            ledger = TvSyncLedger(dir.resolve(UserProfiles.current.scopedFileName("tv-sync.json"))),
        )
    }
}
