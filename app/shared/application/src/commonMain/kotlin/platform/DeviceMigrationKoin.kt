/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import me.him188.ani.app.data.persistent.dataStores
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.app.data.persistent.database.databaseFile
import me.him188.ani.app.domain.devicemigration.DeviceMigrationExporter
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.app.domain.devicemigration.DeviceMigrationImporter
import me.him188.ani.app.domain.devicemigration.DeviceMigrationStores
import me.him188.ani.app.domain.devicemigration.builtInDataFileRules
import me.him188.ani.app.domain.profile.UserProfiles
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import me.him188.ani.app.data.repository.subjectRewatchFile
import me.him188.ani.app.domain.media.continuation.SubjectSourceTable

/**
 * 换电视 (Web 控制台「维护 → 换电视」) 的两侧: 旧电视交出数据 ([DeviceMigrationExporter]), 新电视写进来 ([DeviceMigrationImporter]).
 * 数据目录里的文件怎么搬照各功能登记的 [DeviceMigrationFileRules] (应用自带的那份在这里登记, 别的功能在自己的依赖注入里各登记一份).
 *
 * @param openDatabase 按文件名打开一个用户库 (与当前用户的库同样的建法)
 */
internal fun Module.deviceMigration(getContext: () -> Context, openDatabase: (fileName: String) -> AniDatabase) {
    single<DeviceMigrationFileRules>(named("builtIn")) { builtInDataFileRules(subjectSources = { get<SubjectSourceTable>().state() }) }
    single<DeviceMigrationExporter> {
        val subjectSources = get<SubjectSourceTable>()
        DeviceMigrationExporter(
            registry = get(),
            currentProfileId = { UserProfiles.currentId },
            currentDatabase = get(),
            deviceDatabase = get(),
            openDatabase = openDatabase,
            stores = DeviceMigrationStores.of(getContext().dataStores),
            appVersion = currentAniBuildConfig.versionName,
            rewatchFile = { profile -> subjectRewatchFile(getContext(), profile) },
            playedLineages = subjectSources::exportedLineages,
            fileRules = DeviceMigrationFileRules.of(getAll<DeviceMigrationFileRules>()),
            dataDir = getContext().files.dataDir,
        )
    }
    single<DeviceMigrationImporter> {
        DeviceMigrationImporter(
            registry = get(),
            currentProfileId = { UserProfiles.currentId },
            currentDatabase = get(),
            openDatabase = openDatabase,
            databaseFile = { fileName -> getContext().databaseFile(fileName) },
            stores = DeviceMigrationStores.of(getContext().dataStores),
            fileRules = DeviceMigrationFileRules.of(getAll<DeviceMigrationFileRules>()),
            dataDir = getContext().files.dataDir,
        )
    }
}
