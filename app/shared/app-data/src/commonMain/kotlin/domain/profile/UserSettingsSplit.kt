/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.profile

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import me.him188.ani.app.data.persistent.setNamed
import me.him188.ani.app.data.repository.user.UserSettingKeys
import me.him188.ani.app.domain.media.continuation.SubjectSourceTable
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.moveTo
import me.him188.ani.utils.io.name
import me.him188.ani.utils.io.readBytes
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.resolveSibling
import me.him188.ani.utils.io.writeBytes
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import okio.Buffer

/**
 * 1.1.0-alpha03 及以前, 弹幕、播放习惯、选源偏好与每部番记住的选择整机一份, 都在 1 号用户现在用的位置. 升级后第一次启动给别的用户每人复制一份,
 * 每个人看到的与升级前一样, 之后各改各的 (docs/contributing/code/user-profiles.md).
 *
 * 要在打开设置的存储之前做: 直接改它们的文件. 新建的用户不复制, 从默认设置开始.
 */
class UserSettingsSplit(
    private val registry: UserProfileRegistry,
    /** 整机的设置 (Preferences 文件) */
    private val preferences: SystemPath,
    /** 每部番的偏好 (Preferences 文件) */
    private val subjectPreferences: SystemPath,
    /** 某个名字的 DataStore 文件在哪 */
    private val dataStoreFile: (name: String) -> SystemPath,
    private val dataDir: SystemPath,
) {
    /** 有用户还没有自己的那份; 多数设备只有一个用户, 是 false */
    val needed: Boolean get() = registry.state.value.let { save -> !save.settingsSplit && save.profiles.any { !it.isPrimary } }

    /** 不抛错 (在应用入口里调, 抛了每次启动都崩): 没成的下次启动再做, 已经有自己那份的不动 */
    suspend fun apply() {
        val others = registry.state.value.profiles.filter { !it.isPrimary }
        try {
            copyKeys(preferences, others) { it in UserSettingKeys.all }
            copyKeys(subjectPreferences, others) { true }
            for (profile in others) {
                for (name in SHARED_BEFORE) copyFile(dataStoreFile(name), dataStoreFile(profile.scopedFileName(name)))
                copyFile(dataDir.resolve(SubjectSourceTable.FILE_NAME), dataDir.resolve(profile.scopedFileName(SubjectSourceTable.FILE_NAME)))
            }
            registry.markSettingsSplit()
            logger.info { "Settings of user profiles ${others.map { it.id }} split from the shared ones" }
        } catch (e: Exception) {
            logger.warn(e) { "Failed to split the settings of user profiles, trying again on the next launch" }
        }
    }

    private suspend fun copyKeys(file: SystemPath, others: List<UserProfile>, accept: (key: String) -> Boolean) {
        if (!file.exists()) return
        val all = PreferencesSerializer.readFrom(Buffer().write(file.readBytes()))
        val shared = all.asMap().filterKeys { !UserProfile.isPrefixedKey(it.name) && accept(it.name) }
        val missing = others.filter { profile -> all.asMap().keys.none { it.name.startsWith(profile.keyPrefix) } }
        if (shared.isEmpty() || missing.isEmpty()) return
        val next: Preferences = all.toMutablePreferences().apply {
            for (profile in missing) for ((key, value) in shared) setNamed(profile.keyPrefix + key.name, value)
        }
        replace(file, Buffer().also { PreferencesSerializer.writeTo(next, it) }.readByteArray())
    }

    private fun copyFile(from: SystemPath, to: SystemPath) {
        if (from.exists() && !to.exists()) replace(to, from.readBytes())
    }

    /** 先写临时文件再挪过去: 写到一半进程被杀不留下半截 */
    private fun replace(file: SystemPath, bytes: ByteArray) {
        val temp = file.resolveSibling(file.name + ".tmp")
        temp.writeBytes(bytes)
        temp.moveTo(file)
    }

    private companion object {
        /** 按人的 DataStore ([UserProfile.SCOPED_DATASTORE_NAMES]) 里原来整机一份的 */
        val SHARED_BEFORE = listOf("danmakuFilter", "manualBrowseMemories")
        val logger = logger<UserSettingsSplit>()
    }
}
