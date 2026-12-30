/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.him188.ani.app.domain.backup.OpenedSettingsBackup
import me.him188.ani.app.domain.backup.SettingsBackup
import me.him188.ani.app.domain.backup.SettingsBackupItem
import me.him188.ani.app.domain.backup.SettingsBackupPick
import me.him188.ani.app.domain.backup.SettingsBackupSource
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.settings_backup_export_warning
import me.him188.ani.app.ui.lang.settings_backup_import_warning
import me.him188.ani.app.ui.lang.settings_backup_missing
import me.him188.ani.app.ui.lang.settings_backup_missing_folders
import me.him188.ani.app.ui.lang.settings_backup_sources_chosen
import me.him188.ani.app.ui.lang.settings_backup_sources_delete_others
import me.him188.ani.app.ui.lang.settings_backup_sources_deletes
import me.him188.ani.app.ui.lang.settings_backup_sources_others
import me.him188.ani.app.ui.lang.settings_storage_backup_op_import_file_invalid
import me.him188.ani.app.ui.settings.tabs.media.SettingsBackupText
import me.him188.ani.app.ui.settings.tabs.media.fixedTitle
import me.him188.ani.app.ui.settings.tabs.media.message
import me.him188.ani.app.ui.settings.tabs.media.missingItems
import me.him188.ani.app.ui.settings.tabs.media.note
import me.him188.ani.app.ui.settings.tabs.media.noteOf
import me.him188.ani.app.ui.settings.tabs.media.sections
import me.him188.ani.app.ui.settings.tabs.media.sourceSections
import me.him188.ani.app.ui.settings.tabs.media.title
import me.him188.ani.app.ui.settings.tabs.media.warningOf
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.jetbrains.compose.resources.StringResource
import org.koin.mp.KoinPlatform

/**
 * Web 控制台「设置 → 维护 → 设置备份」(docs/contributing/code/settings-backup.md): 勾选内容导出成文件存在手机上, 或选一个文件、勾选其中的内容导入。
 * 列出来的内容与文案同应用里的那一页 (见 `SettingsBackupTexts.kt`), 网页只管画与勾选:
 * - [LIST_PATH] (GET) 这台设备上能导出的内容; [EXPORT_PATH] (POST, 表单 `pick`) 照勾选给出文件内容;
 * - [OPEN_PATH] (POST, 请求体是文件原文) 文件里有的内容; [IMPORT_PATH] (POST, `{"pick": …, "content": 文件原文}`) 照勾选写进来。
 *
 * [EXPORT_PATH] 用 GET 是给扫了二维码的别的设备 ([SettingsBackup.exportForOtherDevice])。
 */
internal object RemoteSettingsBackup {
    private val logger = logger<RemoteSettingsBackup>()

    const val LIST_PATH = "api/settings/backup/list"
    const val EXPORT_PATH = "api/settings/backup/export"
    const val OPEN_PATH = "api/settings/backup/open"
    const val IMPORT_PATH = "api/settings/backup/import"

    /** 收文件的两个接口的请求体上限: 几千条播放记录、上百个数据源的配置各有一两 MB */
    private const val MAX_FILE_BYTES = 16L * 1024 * 1024

    /** 给 LanHttpServer 的按路径请求体上限: 收文件的两个接口放宽, 其余不管 (null). */
    fun maxBodyBytes(path: String): Long? = if (path == IMPORT_PATH || path == OPEN_PATH) MAX_FILE_BYTES else null

    /** 读一句文案; 本机测试里没有安卓的系统资源, 换掉它 */
    internal var readText: suspend (SettingsBackupText) -> String = { it.load() }

    private val backup: SettingsBackup get() = KoinPlatform.getKoin().get()

    /** 处理 `api/settings/backup/` 下的请求; 路径或方法不认识返回 null. */
    fun handle(request: LanHttpRequest): JsonObject? {
        val get = request.method == "GET" || request.method == "HEAD"
        val post = request.method == "POST"
        return runBlocking {
            when {
                request.path == LIST_PATH && get -> list(backup.read())
                request.path == EXPORT_PATH && get -> content(backup.exportForOtherDevice())
                request.path == EXPORT_PATH && post -> content(export(pickOf(Json.parseToJsonElement(request.formFields()["pick"].orEmpty()).jsonObject)))
                request.path == OPEN_PATH && post -> open(request.body.toString(Charsets.UTF_8)) { list(it) }
                request.path == IMPORT_PATH && post -> {
                    val data = Json.parseToJsonElement(request.body.toString(Charsets.UTF_8)).jsonObject
                    open(data.getValue("content").jsonPrimitive.content) { import(it, pickOf(data.getValue("pick").jsonObject)) }
                }

                else -> null
            }
        }
    }

    private fun content(text: String): JsonObject = jsonOf("ok" to true, "content" to text)

    private suspend fun export(pick: SettingsBackupPick): String = backup.let { it.export(it.read(), pick) }

    private suspend fun open(text: String, then: suspend (OpenedSettingsBackup) -> JsonObject): JsonObject {
        val opened = try {
            backup.open(text)
        } catch (e: IllegalArgumentException) {
            // 异常信息里会带一段文件原文 (可能有登录信息), 不进日志
            logger.warn { "Remote control: not a settings backup (${e::class.simpleName})" }
            return result(false, Lang.settings_storage_backup_op_import_file_invalid.load())
        }
        return then(opened)
    }

    private suspend fun import(opened: OpenedSettingsBackup, pick: SettingsBackupPick): JsonObject {
        val imported = backup.import(opened, pick)
        val failedTitles = imported.failed.map { it.title.read() }.joinToString(Lang.list_separator.load())
        return result(ok = imported.failed.isEmpty(), imported.message(failedTitles).read())
    }

    /** [opened] 里有的内容, 照网页上画的样子: 几组, 每组几项; 数据源另列 (展开后逐条勾) */
    private suspend fun list(opened: OpenedSettingsBackup): JsonObject {
        val separator = Lang.list_separator.load()
        val exporting = opened.origin == OpenedSettingsBackup.Origin.HERE
        val missing = opened.missingItems.map { it.title.read() }
        val missingFolders = opened.missingFolders.map { it.displayName() }
        return jsonOf(
            "ok" to true,
            "device" to opened.device,
            "at" to opened.exportedAtMillis,
            "sections" to opened.sections().map { section ->
                jsonOf("title" to section.title?.read(), "items" to section.items.map { itemJson(opened, it) })
            },
            "sources" to jsonOf(
                "sections" to opened.sourceSections().map { (title, sources) -> jsonOf("title" to title.read(), "rows" to sources.map { sourceJson(it) }) },
                "others" to othersJson(opened.othersHere, separator),
                "chosen" to Lang.settings_backup_sources_chosen.load("{0}", "{1}"),
            ),
            "missing" to if (missing.isEmpty()) null else Lang.settings_backup_missing.load(missing.joinToString(separator)),
            "missingFolders" to if (missingFolders.isEmpty()) null else Lang.settings_backup_missing_folders.load(missingFolders.joinToString(separator)),
            "warning" to (if (exporting) Lang.settings_backup_export_warning else Lang.settings_backup_import_warning).load(),
            // 勾了哪几项文件里就有登录信息 (数据源照勾选的每一条看)
            "login" to if (!exporting) null else {
                opened.items.filter { it != SettingsBackupItem.MEDIA_SOURCES && opened.hasLogin(SettingsBackupPick(setOf(it))) }.map { JsonPrimitive(it.code) }
            },
        )
    }

    private suspend fun itemJson(opened: OpenedSettingsBackup, item: SettingsBackupItem): JsonObject = jsonOf(
        "id" to item.code,
        "title" to item.title.read(),
        "note" to opened.noteOf(item).read(),
        "warning" to opened.warningOf(item)?.read(),
        "on" to (item in opened.defaultItems),
    )

    private suspend fun sourceJson(source: SettingsBackupSource): JsonObject =
        jsonOf("id" to source.id, "name" to source.displayName(), "note" to source.note?.read(), "login" to true.takeIf { source.hasLogin })

    /** 只在这台设备上有的那几条, 勾一下全删; 没有就不列 */
    private suspend fun othersJson(others: List<SettingsBackupSource>, separator: String): JsonObject? = if (others.isEmpty()) null else jsonOf(
        "title" to Lang.settings_backup_sources_others.load(),
        "name" to Lang.settings_backup_sources_delete_others.load(),
        "note" to others.map { it.displayName() }.joinToString(separator),
        "deletes" to Lang.settings_backup_sources_deletes.load(others.size),
    )

    private suspend fun SettingsBackupSource.displayName(): String = fixedTitle?.read() ?: name

    private fun result(ok: Boolean, message: String): JsonObject = jsonOf("ok" to ok, "message" to message)

    private suspend fun SettingsBackupText.read(): String = readText(this)

    private suspend fun StringResource.load(vararg args: Any): String = readText(SettingsBackupText(this, *args))

    /** 网页上勾了哪些, 同 [SettingsBackupPick]; `sources` 没有或为 null = 全部 */
    private fun pickOf(json: JsonObject) = SettingsBackupPick(
        items = SettingsBackupItem.ofCodes(json.getValue("items").jsonArray.map { it.jsonPrimitive.content }),
        sources = (json["sources"] as? JsonArray)?.mapTo(LinkedHashSet()) { it.jsonPrimitive.content },
        deleteOtherSources = json["deleteOthers"]?.jsonPrimitive?.booleanOrNull ?: false,
    )

    /** 值是 null 的不写 */
    private fun jsonOf(vararg fields: Pair<String, Any?>): JsonObject = buildJsonObject {
        for ((key, value) in fields) when (value) {
            null -> {}
            is JsonElement -> put(key, value)
            is List<*> -> put(key, JsonArray(value.map { it as JsonElement }))
            is Boolean -> put(key, value)
            is Number -> put(key, value)
            else -> put(key, value.toString())
        }
    }
}
