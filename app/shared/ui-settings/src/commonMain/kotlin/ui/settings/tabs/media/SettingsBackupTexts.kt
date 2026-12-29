/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media

import androidx.compose.runtime.Composable
import me.him188.ani.app.domain.backup.OpenedSettingsBackup
import me.him188.ani.app.domain.backup.SettingsBackupImportResult
import me.him188.ani.app.domain.backup.SettingsBackupItem
import me.him188.ani.app.domain.backup.SettingsBackupSource
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_backup_bangumi_import_note
import me.him188.ani.app.ui.lang.settings_backup_bangumi_note
import me.him188.ani.app.ui.lang.settings_backup_danmaku_note
import me.him188.ani.app.ui.lang.settings_backup_drives_note
import me.him188.ani.app.ui.lang.settings_backup_group_login
import me.him188.ani.app.ui.lang.settings_backup_group_merge
import me.him188.ani.app.ui.lang.settings_backup_group_replace
import me.him188.ani.app.ui.lang.settings_backup_history_import_note
import me.him188.ani.app.ui.lang.settings_backup_history_note
import me.him188.ani.app.ui.lang.settings_backup_import_done
import me.him188.ani.app.ui.lang.settings_backup_import_login_rejected
import me.him188.ani.app.ui.lang.settings_backup_import_login_rejected_others
import me.him188.ani.app.ui.lang.settings_backup_import_partly
import me.him188.ani.app.ui.lang.settings_backup_other_user
import me.him188.ani.app.ui.lang.settings_backup_other_user_unnamed
import me.him188.ani.app.ui.lang.settings_backup_preference_note
import me.him188.ani.app.ui.lang.settings_backup_settings
import me.him188.ani.app.ui.lang.settings_backup_settings_note
import me.him188.ani.app.ui.lang.settings_backup_sources_custom
import me.him188.ani.app.ui.lang.settings_backup_sources_has_login
import me.him188.ani.app.ui.lang.settings_backup_sources_note
import me.him188.ani.app.ui.lang.settings_backup_sources_servers
import me.him188.ani.app.ui.lang.settings_backup_sources_shares
import me.him188.ani.app.ui.lang.settings_backup_sources_shares_note
import me.him188.ani.app.ui.lang.settings_backup_sources_subscription_note
import me.him188.ani.app.ui.lang.settings_backup_sources_subscriptions
import me.him188.ani.app.ui.lang.settings_backup_subjects_note
import me.him188.ani.app.ui.lang.settings_backup_subscriptions_import_note
import me.him188.ani.app.ui.lang.settings_backup_subscriptions_note
import me.him188.ani.app.ui.lang.touch_tv_sync_danmaku
import me.him188.ani.app.ui.lang.tv_settings_subscription_count
import me.him188.ani.app.ui.lang.touch_tv_sync_drives
import me.him188.ani.app.ui.lang.touch_tv_sync_history
import me.him188.ani.app.ui.lang.touch_tv_sync_login
import me.him188.ani.app.ui.lang.touch_tv_sync_playback
import me.him188.ani.app.ui.lang.touch_tv_sync_playback_note
import me.him188.ani.app.ui.lang.touch_tv_sync_preference
import me.him188.ani.app.ui.lang.touch_tv_sync_sources
import me.him188.ani.app.ui.lang.touch_tv_sync_subjects
import me.him188.ani.app.ui.lang.touch_tv_sync_subscriptions
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 导出、导入设置时勾选内容的那一页上写什么: 应用里 ([SettingsBackupPickContent]) 与 Web 控制台 (ui-tv 的 `RemoteSettingsBackup`) 用同一份。
 */

/** 一句文案与它的参数 */
class SettingsBackupText(private val resource: StringResource, private vararg val args: Any) {
    @Composable
    fun text(): String = stringResource(resource, *args)

    suspend fun load(): String = getStringOffMain(resource, *args)

    override fun toString(): String = "SettingsBackupText(${args.joinToString()})"
}

/** 导入完写的那一句; [failedTitles] 是没写成的几项的名字, 已经连成一串 */
fun SettingsBackupImportResult.message(failedTitles: String): SettingsBackupText = when {
    failed.isEmpty() -> SettingsBackupText(Lang.settings_backup_import_done)
    // 只有登录没写成, 而且知道是为什么
    loginRejected && failed.size == 1 ->
        SettingsBackupText(if (imported.isEmpty()) Lang.settings_backup_import_login_rejected else Lang.settings_backup_import_login_rejected_others)

    else -> SettingsBackupText(Lang.settings_backup_import_partly, failedTitles)
}

/** 一组: 标题 (没有为 null) 与里面的几项 */
class SettingsBackupSection(val title: SettingsBackupText?, val items: List<SettingsBackupItem>)

private val OpenedSettingsBackup.exporting: Boolean get() = origin == OpenedSettingsBackup.Origin.HERE

/** 怎么分组: 导出时只分开登录信息; 导入时照会发生什么分 */
fun OpenedSettingsBackup.sections(): List<SettingsBackupSection> {
    fun section(title: StringResource?, belongs: (SettingsBackupItem.Effect) -> Boolean) =
        SettingsBackupSection(title?.let { SettingsBackupText(it) }, items.filter { belongs(it.effect) })

    val rest = if (exporting) {
        listOf(section(null) { it != SettingsBackupItem.Effect.LOGIN })
    } else {
        listOf(
            section(Lang.settings_backup_group_merge) { it == SettingsBackupItem.Effect.MERGE },
            section(Lang.settings_backup_group_replace) { it == SettingsBackupItem.Effect.REPLACE },
        )
    }
    return (rest + section(Lang.settings_backup_group_login) { it == SettingsBackupItem.Effect.LOGIN }).filter { it.items.isNotEmpty() }
}

/** 名字同「与其他设备同步」那一页 */
val SettingsBackupItem.title: SettingsBackupText
    get() = SettingsBackupText(
        when (this) {
            SettingsBackupItem.HISTORY -> Lang.touch_tv_sync_history
            SettingsBackupItem.SUBSCRIPTIONS -> Lang.touch_tv_sync_subscriptions
            SettingsBackupItem.DANMAKU -> Lang.touch_tv_sync_danmaku
            SettingsBackupItem.MEDIA_SOURCES -> Lang.touch_tv_sync_sources
            SettingsBackupItem.SUBJECT_CHOICES -> Lang.touch_tv_sync_subjects
            SettingsBackupItem.SETTINGS -> Lang.settings_backup_settings
            SettingsBackupItem.MEDIA_PREFERENCE -> Lang.touch_tv_sync_preference
            SettingsBackupItem.PLAYBACK -> Lang.touch_tv_sync_playback
            SettingsBackupItem.DRIVE_ACCOUNTS -> Lang.touch_tv_sync_drives
            SettingsBackupItem.BANGUMI_LOGIN -> Lang.touch_tv_sync_login
        },
    )

/** [item] 里面是什么、有多少; 导入时再写怎么合并 */
fun OpenedSettingsBackup.noteOf(item: SettingsBackupItem): SettingsBackupText {
    val count = counts[item] ?: 0
    return when (item) {
        SettingsBackupItem.HISTORY -> SettingsBackupText(if (exporting) Lang.settings_backup_history_note else Lang.settings_backup_history_import_note, count)
        SettingsBackupItem.SUBSCRIPTIONS ->
            SettingsBackupText(if (exporting) Lang.settings_backup_subscriptions_note else Lang.settings_backup_subscriptions_import_note, count)

        SettingsBackupItem.DANMAKU -> SettingsBackupText(Lang.settings_backup_danmaku_note, count)
        SettingsBackupItem.MEDIA_SOURCES -> SettingsBackupText(Lang.settings_backup_sources_note)
        SettingsBackupItem.SUBJECT_CHOICES -> SettingsBackupText(Lang.settings_backup_subjects_note, count)
        SettingsBackupItem.SETTINGS -> SettingsBackupText(Lang.settings_backup_settings_note)
        SettingsBackupItem.MEDIA_PREFERENCE -> SettingsBackupText(Lang.settings_backup_preference_note)
        SettingsBackupItem.PLAYBACK -> SettingsBackupText(Lang.touch_tv_sync_playback_note)
        SettingsBackupItem.DRIVE_ACCOUNTS -> SettingsBackupText(Lang.settings_backup_drives_note, count)
        SettingsBackupItem.BANGUMI_LOGIN -> SettingsBackupText(if (exporting) Lang.settings_backup_bangumi_note else Lang.settings_backup_bangumi_import_note)
    }
}

/** [item] 要提醒的: 播放记录、订阅是另一个用户的 */
fun OpenedSettingsBackup.warningOf(item: SettingsBackupItem): SettingsBackupText? {
    if (!fromOtherUser || (item != SettingsBackupItem.HISTORY && item != SettingsBackupItem.SUBSCRIPTIONS)) return null
    val name = user?.name.orEmpty()
    return if (name.isBlank()) SettingsBackupText(Lang.settings_backup_other_user_unnamed) else SettingsBackupText(Lang.settings_backup_other_user, name)
}

/** 文件里没有的几项; 从别的设备取来的不写 (没有的就是那台设备上没有的) */
val OpenedSettingsBackup.missingItems: List<SettingsBackupItem>
    get() = if (origin == OpenedSettingsBackup.Origin.FILE) SettingsBackupItem.entries.filter { it !in items } else emptyList()

/** 展开后数据源怎么分组 */
fun OpenedSettingsBackup.sourceSections(): List<Pair<SettingsBackupText, List<SettingsBackupSource>>> = listOf(
    Lang.settings_backup_sources_subscriptions to setOf(SettingsBackupSource.Kind.SUBSCRIPTION),
    Lang.settings_backup_sources_custom to setOf(SettingsBackupSource.Kind.CUSTOM),
    Lang.settings_backup_sources_servers to setOf(SettingsBackupSource.Kind.DANMAKU_SERVER, SettingsBackupSource.Kind.SHARES),
).map { (title, kinds) -> SettingsBackupText(title) to sources.filter { it.kind in kinds } }.filter { it.second.isNotEmpty() }

/** 分享合成的那一条没有自己的名字, 用这句; 别的照 [SettingsBackupSource.name] */
val SettingsBackupSource.fixedTitle: SettingsBackupText?
    get() = if (kind == SettingsBackupSource.Kind.SHARES) SettingsBackupText(Lang.settings_backup_sources_shares) else null

val SettingsBackupSource.note: SettingsBackupText?
    get() = when (kind) {
        SettingsBackupSource.Kind.SUBSCRIPTION ->
            if (detail.isEmpty()) SettingsBackupText(Lang.tv_settings_subscription_count, count) else SettingsBackupText(Lang.settings_backup_sources_subscription_note, detail, count)

        SettingsBackupSource.Kind.CUSTOM, SettingsBackupSource.Kind.DANMAKU_SERVER -> if (hasLogin) SettingsBackupText(Lang.settings_backup_sources_has_login) else null
        SettingsBackupSource.Kind.SHARES -> SettingsBackupText(Lang.settings_backup_sources_shares_note, count)
    }
