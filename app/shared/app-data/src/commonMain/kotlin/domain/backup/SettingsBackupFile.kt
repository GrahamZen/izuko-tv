/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.domain.backup

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.data.models.danmaku.DanmakuRegexFilter
import me.him188.ani.app.data.models.player.EpisodeHistory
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
import me.him188.ani.app.domain.mediasource.clouddrive.DriveLibraryConfig
import me.him188.ani.app.domain.mediasource.subscription.shortSubscriptionName
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.app.domain.tvremote.TvSyncJson
import me.him188.ani.app.domain.tvremote.sync.TvSyncAddedShares
import me.him188.ani.app.domain.tvremote.sync.TvSyncDanmakuServers
import me.him188.ani.app.domain.tvremote.sync.TvSyncEntry
import me.him188.ani.app.domain.tvremote.sync.TvSyncMediaSourcesPart
import me.him188.ani.app.domain.tvremote.sync.TvSyncSourceKeys

/**
 * 备份文件的内容 (一段 JSON)。导出时先读出这台设备上的全部 ([SettingsBackup]), 再照勾选留下几项 ([only]); 导入同样: 先照勾选留下, 再写。
 *
 * @property format 总是写出来: 靠它与别的导出文件 (如用户档) 分开
 * @property device 哪台设备导出的
 * @property user 播放记录与订阅是哪个用户的
 * @property items 里面有哪几项 ([SettingsBackupItem.code])
 * @property settings 设置名 → 内容 (见 [SettingsBackupSettings])
 * @property sources 数据源、弹幕服务器、分享, 键与内容同 [TvSyncMediaSourcesPart.readWhole]
 * @property sourceNames 数据源的键 → 界面上叫什么
 * @property subjectChoices 键与内容同 `TvSyncSubjectChoicesPart`
 * @property driveAccounts 键与内容同 `TvSyncDriveAccountsPart`
 */
@Serializable
internal data class SettingsBackupFile(
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault
    val format: String = FORMAT,
    val exportedAt: Long = 0,
    val device: String = "",
    val user: SettingsBackupUser? = null,
    val items: List<String> = emptyList(),
    val settings: Map<String, JsonElement> = emptyMap(),
    val danmakuRules: List<DanmakuRegexFilter> = emptyList(),
    val sources: Map<String, TvSyncEntry> = emptyMap(),
    val sourceNames: Map<String, String> = emptyMap(),
    val subjectChoices: Map<String, TvSyncEntry> = emptyMap(),
    val driveAccounts: Map<String, TvSyncEntry> = emptyMap(),
    val history: List<EpisodeHistory> = emptyList(),
    val subscriptions: SyncedSubscriptions = SyncedSubscriptions(),
    @SerialName("bangumi") val bangumiLogin: TokenSave? = null,
) {
    val content: Set<SettingsBackupItem> get() = SettingsBackupItem.ofCodes(items)

    /** 只留下勾选的 [pick] */
    fun only(pick: SettingsBackupPick, table: SettingsBackupSettings): SettingsBackupFile {
        val chosen = content intersect pick.items
        val keptSources = if (MEDIA_SOURCES in chosen) sourcesOf(pick.sources) else emptyMap()
        return copy(
            items = chosen.map { it.code },
            user = user.takeIf { HISTORY in chosen || SUBSCRIPTIONS in chosen },
            settings = table.only(settings, chosen),
            danmakuRules = if (DANMAKU in chosen) danmakuRules else emptyList(),
            sources = keptSources,
            sourceNames = sourceNames.filterKeys { it in keptSources },
            subjectChoices = if (SUBJECT_CHOICES in chosen) subjectChoices else emptyMap(),
            driveAccounts = if (DRIVE_ACCOUNTS in chosen) driveAccounts else emptyMap(),
            history = if (HISTORY in chosen) history else emptyList(),
            subscriptions = if (SUBSCRIPTIONS in chosen) subscriptions else SyncedSubscriptions(),
            bangumiLogin = bangumiLogin.takeIf { BANGUMI_LOGIN in chosen },
        )
    }

    /** 里面的本地文件夹: [SettingsBackupSource.id] → 指着哪些媒体文件夹 */
    fun localFolders(): Map<String, DriveLibraryConfig> = buildMap {
        for ((key, entry) in sources) {
            if (!key.startsWith(TvSyncSourceKeys.OWN)) continue
            val protocol = TvSyncSourceKeys.localFolderOf((entry.value as? JsonObject)?.get("serializedArguments") as? JsonObject) ?: continue
            put(key, protocol["library"]?.let { TvSyncJson.decodeFromJsonElement(DriveLibraryConfig.serializer(), it) } ?: DriveLibraryConfig())
        }
    }

    /** 去掉 [ids] 这几条数据源 */
    fun withoutSources(ids: Set<String>): SettingsBackupFile =
        if (ids.isEmpty()) this else copy(sources = sourcesOf(listSources().mapTo(LinkedHashSet()) { it.id } - ids))

    private fun sourcesOf(ids: Set<String>?): Map<String, TvSyncEntry> {
        if (ids == null) return sources
        val index = SourceIndex(sources.keys)
        val kept = sources.filterKeys { key -> index.idOf(key)?.let { it in ids } ?: true }
        return kept.mapValues { (key, entry) ->
            // 先后里没勾选的去掉, 不然它们在那台设备上的位置也会变
            if (key == TvSyncMediaSourcesPart.ORDER) {
                entry.copy(value = JsonArray((entry.value as? JsonArray).orEmpty().filter { (it as? JsonPrimitive)?.contentOrNull in kept }))
            } else {
                entry
            }
        }
    }

    /** 里面各条数据源 (见 [SettingsBackupSource]), 照列出来的先后 */
    fun listSources(): List<SettingsBackupSource> {
        val index = SourceIndex(sources.keys)
        val counts = sources.keys.groupingBy { index.idOf(it) }.eachCount()
        return sources.entries.mapNotNull { (key, entry) ->
            when {
                key.startsWith(TvSyncMediaSourcesPart.SUBSCRIPTION) -> {
                    val url = key.removePrefix(TvSyncMediaSourcesPart.SUBSCRIPTION)
                    val name = sourceNames[key]
                    SettingsBackupSource(
                        key, SettingsBackupSource.Kind.SUBSCRIPTION,
                        name ?: shortSubscriptionName(url),
                        // 没起名字的, 名字就是地址
                        detail = if (name == null) "" else hostOf(url),
                        count = counts.getValue(key) - 1,
                    )
                }

                key.startsWith(TvSyncSourceKeys.OWN) -> SettingsBackupSource(
                    key, SettingsBackupSource.Kind.CUSTOM,
                    sourceNames[key] ?: key.substringAfterLast('|'),
                    hasLogin = entry.value.hasSecret(),
                )

                key.startsWith(TvSyncDanmakuServers.SERVER) -> {
                    val url = key.removePrefix(TvSyncDanmakuServers.SERVER)
                    val name = ((entry.value as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
                    SettingsBackupSource(
                        key, SettingsBackupSource.Kind.DANMAKU_SERVER,
                        name?.takeIf { it.isNotBlank() } ?: hostOf(url),
                        // 自己搭的弹幕服务器把访问令牌写在域名后面
                        hasLogin = url.substringAfter("://").substringAfter('/', "").isNotEmpty(),
                    )
                }

                else -> null
            }
        }.sortedBy { it.kind } + listOfNotNull(
            counts[TvSyncAddedShares.SHARE]?.let { SettingsBackupSource(TvSyncAddedShares.SHARE, SettingsBackupSource.Kind.SHARES, name = "", count = it) },
        )
    }

    /** 各项有多少: 播放记录几集、订阅几部、屏蔽词几条、记住了选择的几部作品、网盘几个; 别的项没有 */
    fun counts(): Map<SettingsBackupItem, Int> = mapOf(
        HISTORY to history.size,
        SUBSCRIPTIONS to subscriptions.subjects.size,
        DANMAKU to danmakuRules.size,
        SUBJECT_CHOICES to subjectChoices.keys.mapTo(HashSet()) { it.substringAfterLast(':') }.size,
        DRIVE_ACCOUNTS to driveAccounts.size,
    ).filterKeys { it in content }

    /** 「应用设置」里填着代理的账号密码 */
    val settingsHaveLogin: Boolean get() = settings["proxySettings"]?.hasSecret() == true

    /** 数据源的键归哪一条 [SettingsBackupSource.id]; 不归哪一条的 (先后、订阅带来的弹幕服务器的开关) 为 null, 总是带着 */
    private class SourceIndex(private val keys: Set<String>) {
        private val subscriptions = keys.filter { it.startsWith(TvSyncMediaSourcesPart.SUBSCRIPTION) }

        fun idOf(key: String): String? = when {
            key.startsWith(TvSyncSourceKeys.FROM_SUBSCRIPTION) -> subscriptions.firstOrNull {
                key.startsWith(TvSyncSourceKeys.FROM_SUBSCRIPTION + it.removePrefix(TvSyncMediaSourcesPart.SUBSCRIPTION) + "|")
            }

            key.startsWith(TvSyncDanmakuServers.SERVER_OFF) ->
                (TvSyncDanmakuServers.SERVER + key.removePrefix(TvSyncDanmakuServers.SERVER_OFF)).takeIf { it in keys }

            key.startsWith(TvSyncAddedShares.SHARE) -> TvSyncAddedShares.SHARE
            key == TvSyncMediaSourcesPart.ORDER || key == TvSyncMediaSourcesPart.RESTORE_ORDER -> null
            else -> key
        }
    }

    companion object {
        const val FORMAT = "izuko-settings-backup"

        /** 1.0 各版本导出的那种 (设置直接放在最外层) 里, 弹幕屏蔽词与 Bangumi 登录的字段 */
        private const val PLAIN_RULES = "danmakuRegexFilters"
        private const val PLAIN_LOGIN = "tokenStore"

        fun encode(file: SettingsBackupFile): String = json.encodeToString(serializer(), file)

        /**
         * 读一份备份; 1.0 各版本导出的也认。
         *
         * @throws IllegalArgumentException [text] 不是设置备份, 或者坏了
         */
        fun decode(text: String, table: SettingsBackupSettings): SettingsBackupFile {
            val root = json.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException("not an object")
            val file = if ((root["format"] as? JsonPrimitive)?.contentOrNull == FORMAT) json.decodeFromJsonElement(serializer(), root) else plain(root, table)
            table.check(file.settings)
            return file
        }

        private fun plain(root: JsonObject, table: SettingsBackupSettings): SettingsBackupFile {
            val settings = root.filter { (name, value) -> name in table.names && value !is JsonNull }
            require(settings.isNotEmpty()) { "no settings" }
            val rules = root[PLAIN_RULES]?.takeIf { it !is JsonNull }?.let { json.decodeFromJsonElement(rulesSerializer, it) }
            val login = root[PLAIN_LOGIN]?.takeIf { it !is JsonNull }?.let { json.decodeFromJsonElement(TokenSave.serializer(), it) }?.takeIf { it.isLogin }
            return SettingsBackupFile(
                items = listOfNotNull(DANMAKU, SETTINGS, MEDIA_PREFERENCE, PLAYBACK, BANGUMI_LOGIN.takeIf { login != null }).map { it.code },
                settings = settings,
                danmakuRules = rules.orEmpty(),
                bangumiLogin = login,
            )
        }

        private val rulesSerializer = ListSerializer(DanmakuRegexFilter.serializer())

        private val json = Json(TvSyncJson) { allowSpecialFloatingPointValues = true }

        private fun hostOf(url: String): String = url.substringAfter("://").substringBefore('/').substringAfterLast('@')

        private val SECRET_NAME = Regex("password|passwd|api_?key|access_?token|secret", RegexOption.IGNORE_CASE)

        /** 里面填着密码、密钥一类的 (网盘规则里的 `shareToken`、`Cookie` 是写法, 不是登录) */
        private fun JsonElement.hasSecret(): Boolean = when (this) {
            is JsonObject -> any { (key, value) ->
                if (value is JsonPrimitive) SECRET_NAME.containsMatchIn(key) && !value.contentOrNull.isNullOrBlank() else value.hasSecret()
            }

            is JsonArray -> any { it.hasSecret() }
            else -> false
        }
    }
}

/** 真的登录着 (没登录时存的是一份空的) */
internal val TokenSave.isLogin: Boolean
    get() = !refreshToken.isNullOrBlank() || !accessTokens?.bangumiAccessToken.isNullOrBlank()
