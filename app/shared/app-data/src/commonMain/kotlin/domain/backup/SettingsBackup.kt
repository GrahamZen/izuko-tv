/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.domain.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.data.repository.user.TokenRepository
import me.him188.ani.app.data.repository.user.TokenSave
import me.him188.ani.app.domain.backup.SettingsBackupItem.BANGUMI_LOGIN
import me.him188.ani.app.domain.backup.SettingsBackupItem.DANMAKU
import me.him188.ani.app.domain.backup.SettingsBackupItem.DRIVE_ACCOUNTS
import me.him188.ani.app.domain.backup.SettingsBackupItem.HISTORY
import me.him188.ani.app.domain.backup.SettingsBackupItem.MEDIA_PREFERENCE
import me.him188.ani.app.domain.backup.SettingsBackupItem.MEDIA_SOURCES
import me.him188.ani.app.domain.backup.SettingsBackupItem.PLAYBACK
import me.him188.ani.app.domain.backup.SettingsBackupItem.SETTINGS
import me.him188.ani.app.domain.backup.SettingsBackupItem.SUBJECT_CHOICES
import me.him188.ani.app.domain.backup.SettingsBackupItem.SUBSCRIPTIONS
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderRoots
import me.him188.ani.app.domain.mediasource.clouddrive.contains
import me.him188.ani.app.domain.mediasource.subscription.givenName
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.app.domain.tvremote.sync.TvSyncAddedShares
import me.him188.ani.app.domain.tvremote.sync.TvSyncEntry
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.domain.tvremote.sync.TvSyncLocal
import me.him188.ani.app.domain.tvremote.sync.TvSyncMediaSourcesPart
import me.him188.ani.app.domain.tvremote.sync.TvSyncSourceKeys
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis

/**
 * 导入的结果。
 *
 * @property imported 写进去了的几项
 * @property failed 没写成的几项
 * @property loginRejected [failed] 里的 Bangumi 登录是 Bangumi 不认的 (已失效), 要重新登录
 */
class SettingsBackupImportResult(
    val imported: Set<SettingsBackupItem>,
    val failed: Set<SettingsBackupItem>,
    val loginRejected: Boolean = false,
)

/**
 * 读出来的一份备份, 或这台设备上此刻能导出的全部 ([SettingsBackup.read])。界面照它列勾选的内容。
 *
 * @property origin 从哪来的
 * @property othersHere 这台设备上有、文件里没有的数据源: 勾了 [SettingsBackupPick.deleteOtherSources] 就删它们
 * @property missingFolders 文件里有、这台设备上没有对应目录的本地文件夹: 不在 [sources] 里, 不导入
 * @property fromOtherUser 播放记录与订阅是另一个用户的 (名字见 [user]): 默认不勾
 */
class OpenedSettingsBackup internal constructor(
    internal val file: SettingsBackupFile,
    val origin: Origin,
    val othersHere: List<SettingsBackupSource>,
    val missingFolders: List<SettingsBackupSource>,
    val fromOtherUser: Boolean,
) {
    /** 里面有哪几项 */
    val items: Set<SettingsBackupItem> = file.content

    /** 各项有多少, 见 [SettingsBackupFile.counts] */
    val counts: Map<SettingsBackupItem, Int> = file.counts()
    val sources: List<SettingsBackupSource> = file.listSources()

    /** 什么时候导出的; 1.0 各版本导出的没有, 为 null */
    val exportedAtMillis: Long? = file.exportedAt.takeIf { it > 0 }

    /** 哪台设备导出的; 没有为空 */
    val device: String = file.device
    val user: SettingsBackupUser? = file.user

    /**
     * 打开勾选那一页时勾着哪几项: 登录信息不勾; 另一个用户的播放记录与订阅不勾; 从别的设备取来的「应用设置」不勾
     * (那是为那台设备调的外观与缩放, 如电视上的)
     */
    val defaultItems: Set<SettingsBackupItem> = items.filterTo(LinkedHashSet()) {
        when (it) {
            HISTORY, SUBSCRIPTIONS -> !fromOtherUser
            SETTINGS -> origin != Origin.OTHER_DEVICE
            else -> it.effect != SettingsBackupItem.Effect.LOGIN
        }
    }

    enum class Origin {
        /** 这台设备上的, 用来导出 */
        HERE,
        FILE,

        /** 扫码从别的设备取来的 */
        OTHER_DEVICE,
    }

    /** 照 [pick] 导出的文件里有没有账号密码: 有就提醒别发给他人 */
    fun hasLogin(pick: SettingsBackupPick): Boolean =
        pick.items.any { it.effect == SettingsBackupItem.Effect.LOGIN && it in items } ||
                SETTINGS in pick.items && file.settingsHaveLogin ||
                MEDIA_SOURCES in pick.items && sources.any { it.hasLogin && (pick.sources == null || it.id in pick.sources) }
}

/**
 * 设置备份 (docs/contributing/code/settings-backup.md): 照勾选把这台设备上的内容编成一段 JSON, 或把一段 JSON 里勾选的写进来。
 * 手机、平板与电脑的设置页、扫码从别的设备导入、Web 控制台都用它。
 *
 * 数据源、弹幕、各作品记住的选择、网盘登录的读写与手机电视之间的同步同一套 ([items]); 播放记录与订阅的合并也是 ([watching])。
 */
class SettingsBackup(
    settings: SettingsRepository,
    private val danmakuRules: DanmakuRegexFilterRepository,
    private val tokens: TokenRepository,
    private val items: TvSyncItems,
    private val watching: SettingsBackupWatching,
    private val subscriptions: MediaSourceSubscriptionRepository,
    /** 此刻的用户; 没登录时是播放记录与订阅归的那个账号 (最后同步过的). 登录着但还不知道是谁、没登录也没同步过时为 null */
    private val currentUser: suspend () -> SettingsBackupUser?,
    private val deviceName: () -> String,
    private val localFolders: LocalFolderRoots,
    /** 用备份里的 Bangumi 登录来登录 ([SettingsBackupLogin.signIn]); Bangumi 不认时返回 false */
    private val signIn: suspend (TokenSave) -> Boolean,
    private val clock: () -> Long = { currentTimeMillis() },
) {
    private val logger = logger<SettingsBackup>()
    private val table = SettingsBackupSettings(settings)

    /** 这台设备上此刻能导出的全部 */
    suspend fun read(): OpenedSettingsBackup = OpenedSettingsBackup(
        readHere(), OpenedSettingsBackup.Origin.HERE, othersHere = emptyList(), missingFolders = emptyList(), fromOtherUser = false,
    )

    /** [read] 出来的照 [pick] 编成文件内容 */
    fun export(here: OpenedSettingsBackup, pick: SettingsBackupPick): String =
        SettingsBackupFile.encode(here.file.only(pick, table)).also { logger.info { "Settings backup: exported ${pick.items.map { it.code }}, ${it.length} chars" } }

    /** 给扫了控制台二维码的设备: 除 Bangumi 登录以外的全部 (同一份登录两台一起用会互相挤掉) */
    suspend fun exportForOtherDevice(): String = read().let { here -> export(here, SettingsBackupPick(here.items - BANGUMI_LOGIN)) }

    /**
     * 读一份备份 [text], 什么都不写。
     *
     * @param fromOtherDevice 扫码从别的设备取来的: 里面的 Bangumi 登录不列 (理由同 [exportForOtherDevice])
     * @throws IllegalArgumentException [text] 不是设置备份, 或者坏了
     */
    suspend fun open(text: String, fromOtherDevice: Boolean = false): OpenedSettingsBackup {
        // 记事本存的文件可能带 BOM
        val all = SettingsBackupFile.decode(text.removePrefix("\uFEFF").trim(), table)
        val file = if (fromOtherDevice) all.only(SettingsBackupPick(all.content - BANGUMI_LOGIN), table) else all
        val sources = file.listSources()
        val ids = sources.mapTo(HashSet()) { it.id }
        val others = if (MEDIA_SOURCES in file.content) readSources().listSources().filter { it.id !in ids } else emptyList()
        val missing = file.localFolders().filterValues { !localFolders.contains(it) }.keys
        val user = file.user
        val here = if (user != null) currentUser() else null
        val origin = if (fromOtherDevice) OpenedSettingsBackup.Origin.OTHER_DEVICE else OpenedSettingsBackup.Origin.FILE
        return OpenedSettingsBackup(
            file.withoutSources(missing), origin, others,
            missingFolders = sources.filter { it.id in missing },
            fromOtherUser = user != null && here != null && !here.isSameAs(user),
        )
    }

    /** 把 [opened] 里勾选的 [pick] 写进这台设备 */
    suspend fun import(opened: OpenedSettingsBackup, pick: SettingsBackupPick): SettingsBackupImportResult = withContext(NonCancellable) {
        val file = opened.file.only(pick, table)
        val failed = LinkedHashSet<SettingsBackupItem>()
        suspend fun write(item: SettingsBackupItem, block: suspend () -> Unit) {
            if (item !in file.content) return
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "Settings backup: importing ${item.code} failed" }
                failed += item
            }
        }

        // 先登录, 后面写的才算这个账号的: 换账号时上一个账号的播放记录与订阅整个收起来 (见 TvSyncWatchingOwner)
        var loginRejected = false
        // 播放记录与订阅是另一个账号的, 而那个账号没登录成: 不写进此刻这个账号
        var wrongAccount = false
        write(BANGUMI_LOGIN) {
            wrongAccount = opened.fromOtherUser
            loginRejected = file.bangumiLogin?.let { !signIn(it) } ?: false
            if (loginRejected) {
                failed += BANGUMI_LOGIN
            } else {
                wrongAccount = file.user?.bangumiId?.let { !watching.switchAccount(it) } ?: false
            }
        }
        write(MEDIA_SOURCES) { writeSources(file, if (pick.deleteOtherSources) opened.othersHere else emptyList()) }
        // 里面记的数据源要先有
        write(SUBJECT_CHOICES) { items.writeDirectly(TvSyncItem.SUBJECT_CHOICES, file.subjectChoices) }
        write(DANMAKU) { mergeDanmakuRules(file.danmakuRules) }
        for (item in listOf(SETTINGS, MEDIA_PREFERENCE, PLAYBACK, DANMAKU)) write(item) { table.write(file.settings, setOf(item)) }
        write(DRIVE_ACCOUNTS) { items.writeDirectly(TvSyncItem.DRIVE_ACCOUNTS, file.driveAccounts) }
        write(HISTORY) {
            check(!wrongAccount) { "history belongs to another account" }
            watching.mergeHistory(file.history)
        }
        write(SUBSCRIPTIONS) {
            check(!wrongAccount) { "subscriptions belong to another account" }
            check(watching.addSubscriptions(file.subscriptions)) { "subscriptions could not be stored" }
        }
        logger.info { "Settings backup: imported ${file.items}${if (failed.isEmpty()) "" else ", failed ${failed.map { it.code }}"}" }
        SettingsBackupImportResult(imported = file.content - failed, failed, loginRejected)
    }

    private suspend fun readHere(): SettingsBackupFile {
        val rules = danmakuRules.flow.first()
        val sources = readSources()
        val choices = items.readDirectly(TvSyncItem.SUBJECT_CHOICES).toEntries()
        val drives = items.readDirectly(TvSyncItem.DRIVE_ACCOUNTS).toEntries()
        // 删掉的不带
        val history = watching.readHistory().filter { !it.isDeleted }
        val subscriptions = watching.readSubscriptions()?.let { it.copy(first = false, subjects = it.subjects.filter { subject -> subject.subscribed }) }
            ?: SyncedSubscriptions()
        val login = tokens.getTokenSaveSnapshot().takeIf { it.isLogin }
        return sources.copy(
            exportedAt = clock(),
            device = deviceName(),
            user = currentUser(),
            items = buildList {
                if (history.isNotEmpty()) add(HISTORY)
                if (subscriptions.subjects.isNotEmpty()) add(SUBSCRIPTIONS)
                add(DANMAKU)
                if (sources.listSources().isNotEmpty()) add(MEDIA_SOURCES)
                if (choices.isNotEmpty()) add(SUBJECT_CHOICES)
                add(SETTINGS)
                add(MEDIA_PREFERENCE)
                add(PLAYBACK)
                if (drives.isNotEmpty()) add(DRIVE_ACCOUNTS)
                if (login != null) add(BANGUMI_LOGIN)
            }.map { it.code },
            settings = table.read(),
            danmakuRules = rules,
            subjectChoices = choices,
            driveAccounts = drives,
            history = history,
            subscriptions = subscriptions,
            bangumiLogin = login,
        )
    }

    /** 只有数据源那一项 */
    private suspend fun readSources() = SettingsBackupFile(
        items = listOf(MEDIA_SOURCES.code),
        sources = items.readDirectly(TvSyncItem.MEDIA_SOURCES).toEntries(),
        sourceNames = items.partOf(TvSyncItem.MEDIA_SOURCES)?.names().orEmpty().filterKeys { it.startsWith(TvSyncSourceKeys.OWN) } +
                subscriptions.flow.first().mapNotNull { TvSyncMediaSourcesPart.SUBSCRIPTION + it.url to (it.givenName ?: return@mapNotNull null) },
    )

    private suspend fun writeSources(file: SettingsBackupFile, delete: List<SettingsBackupSource>) {
        val gone = if (delete.isEmpty()) emptyMap() else {
            val here = items.readDirectly(TvSyncItem.MEDIA_SOURCES).keys
            // 订阅带来的数据源跟着订阅一起删
            delete.flatMap { source -> if (source.kind == SettingsBackupSource.Kind.SHARES) here.filter { it.startsWith(TvSyncAddedShares.SHARE) } else listOf(source.id) }
                .associateWith { TvSyncEntry() }
        }
        // 先删再排先后
        if (gone.isNotEmpty()) items.writeDirectly(TvSyncItem.MEDIA_SOURCES, gone)
        items.writeDirectly(TvSyncItem.MEDIA_SOURCES, file.sources)
    }

    /** 同一条正则的换成 [incoming] 里的, 没有的加在后面 */
    private suspend fun mergeDanmakuRules(incoming: List<DanmakuRegexFilter>) {
        val current = danmakuRules.flow.first()
        val byRegex = incoming.associateBy { it.regex }
        val known = current.mapTo(HashSet()) { it.regex }
        val merged = current.map { rule -> byRegex[rule.regex]?.let { rule.copy(name = it.name, enabled = it.enabled) } ?: rule } +
                byRegex.values.filter { it.regex !in known }
        if (merged != current) danmakuRules.replaceAll(merged)
    }

    private fun Map<String, TvSyncLocal>.toEntries(): Map<String, TvSyncEntry> =
        mapValues { (_, local) -> TvSyncEntry(local.value, at = local.at ?: TvSyncEntry.NEVER_SYNCED, extra = local.extra) }
}
