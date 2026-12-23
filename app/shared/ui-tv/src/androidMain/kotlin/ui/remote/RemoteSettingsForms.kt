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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_settings_form_password_kept
import me.him188.ani.app.ui.settings.tv.TvFormField
import me.him188.ani.app.ui.settings.tv.TvFormResult
import me.him188.ani.app.ui.settings.tv.TvSettingItem
import me.him188.ani.app.ui.settings.tv.TvSettingsCatalogEntries
import me.him188.ani.app.ui.settings.tv.TvSettingsValues
import me.him188.ani.app.ui.settings.tv.flatten
import me.him188.ani.app.ui.settings.tv.resolveTvText
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * Web 控制台里要打字的设置: 照设置清单里的表单 ([TvSettingItem.Form], 见 ui-settings-catalog 的 TvSettingsForm) 画卡片 ——
 * 标题、说明、输入框、状态与按钮都由表单给, 读写与校验也是表单的, 网页上不另写. 加一项要打字的设置只写表单, 电视 (码)、
 * 触屏设置页 (弹表单) 与这里一起有.
 *
 * - `api/settings` 的 `forms`: 各张卡片 ([describe]), `page` 说放在哪 (设置的「播放与弹幕」「网络」组, 或数据源标签的 BT 页).
 * - `POST api/settings/form/save` (`form` = 表单的 key, 其余是各输入框; 密码框留空 = 不改): 存.
 * - `POST api/settings/form/action` (`form`, `action`): 按卡片上的按钮 (测试连接、立即更新).
 * - `POST api/settings/form/choose` (`form`, `value`): 选卡片上的单选 (代理方式, 见 [TvFormChoice][me.him188.ani.app.ui.settings.tv.TvFormChoice]).
 *
 * 存与按钮都回这张卡片现在的样子 (`card`), 网页只重画这一张; 字按电视的语言给, 不走网页的译文表.
 */
internal object RemoteSettingsForms {
    private val logger = logger<RemoteSettingsForms>()

    /** 清单里的表单 (按清单里的先后), 这台设备上有的. */
    private val items: List<TvSettingItem.Form>
        get() = TvSettingsCatalogEntries.asSequence().flatMap { it.items }.flatMap { it.flatten() }
            .filterIsInstance<TvSettingItem.Form>()
            .filter { it.form.available() }
            .toList()

    /** 给网页的全部卡片. */
    suspend fun describe(): JsonArray = JsonArray(items.map { card(it) })

    /** 处理 `api/settings/form/` 下的请求; 路径不认识返回 null. */
    fun handle(request: LanHttpRequest): JsonObject? {
        if (request.method != "POST") return null
        val fields = request.formFields()
        return when (request.path) {
            "api/settings/form/save" -> runBlocking { save(fields) }
            "api/settings/form/action" -> runBlocking { action(fields) }
            "api/settings/form/choose" -> runBlocking { choose(fields) }
            else -> null
        }
    }

    private suspend fun save(fields: Map<String, String>): JsonObject {
        val key = fields["form"].orEmpty()
        val item = items.firstOrNull { it.form.key == key } ?: return unknown(key)
        val result = item.form.save(item.form.fields.associate { it.id to fields[it.id].orEmpty() })
        logger.info { "Remote control saved form $key: ok=${result.ok}" }
        return reply(result, item)
    }

    private suspend fun action(fields: Map<String, String>): JsonObject {
        val key = fields["form"].orEmpty()
        val item = items.firstOrNull { it.form.key == key } ?: return unknown(key)
        val action = item.form.actions.firstOrNull { it.key == fields["action"] } ?: return unknown(key + "/" + fields["action"].orEmpty())
        val result = action.run()
        logger.info { "Remote control ran form action $key/${action.key}: ok=${result.ok}" }
        return reply(result, item)
    }

    private suspend fun choose(fields: Map<String, String>): JsonObject {
        val key = fields["form"].orEmpty()
        val value = fields["value"].orEmpty()
        val item = items.firstOrNull { it.form.key == key } ?: return unknown(key)
        val choice = item.form.choice?.takeIf { c -> c.options().any { it.first == value } } ?: return unknown("$key/$value")
        val result = choice.select(value)
        logger.info { "Remote control chose $value in form $key: ok=${result.ok}" }
        return reply(result, item)
    }

    /** 一张卡片: 输入框带着现在的值 (密码不给, 存过的写「已设置，留空则不改」). */
    private suspend fun card(item: TvSettingItem.Form): JsonObject {
        val form = item.form
        val data = form.load()
        val status = form.status?.invoke()?.let { resolveTvText(it) }
        val description = item.description(NO_VALUES)?.let { resolveTvText(it) }
        val title = resolveTvText(item.title)
        val fields = form.fields.map { field ->
            val label = field.label?.let { resolveTvText(it) }
            val placeholder = when (field) {
                is TvFormField.Password -> if (field.id in data.secretsSet) getStringOffMain(Lang.tv_settings_form_password_kept) else null
                else -> field.placeholder?.let { resolveTvText(it) }
            }
            Triple(field, label, placeholder)
        }
        val actions = form.actions.map { it.key to getStringOffMain(it.label) }
        val choice = form.choice?.let { c ->
            val label = resolveTvText(c.label)
            val current = c.current()
            val options = c.options().map { (value, name) -> value to resolveTvText(name) }
            buildJsonObject {
                put("label", label)
                put("value", current)
                putJsonArray("options") {
                    for ((value, name) in options) addJsonObject {
                        put("value", value)
                        put("label", name)
                    }
                }
            }
        }
        return buildJsonObject {
            put("key", form.key)
            put("page", form.page.id)
            put("title", title)
            description?.let { put("description", it) }
            choice?.let { put("choice", it) }
            putJsonArray("fields") {
                for ((field, label, placeholder) in fields) addJsonObject {
                    put("id", field.id)
                    put(
                        "kind",
                        when (field) {
                            is TvFormField.Text -> "text"
                            is TvFormField.Password -> "password"
                            is TvFormField.Lines -> "lines"
                        },
                    )
                    label?.let { put("label", it) }
                    placeholder?.let { put("placeholder", it) }
                    if (field is TvFormField.Text && field.url) put("url", true)
                    if (field !is TvFormField.Password) put("value", data.values[field.id].orEmpty())
                }
            }
            status?.let { put("status", it) }
            putJsonArray("actions") {
                for ((key, label) in actions) addJsonObject {
                    put("key", key)
                    put("label", label)
                }
            }
        }
    }

    private suspend fun reply(result: TvFormResult, item: TvSettingItem.Form): JsonObject {
        val message = result.message?.let { resolveTvText(it) }.orEmpty()
        val details = result.details.map { Triple(resolveTvText(it.name), resolveTvText(it.value), it.ok) }
        val card = card(item)
        return buildJsonObject {
            put("ok", result.ok)
            put("message", message)
            putJsonArray("items") {
                for ((name, text, ok) in details) addJsonObject {
                    put("name", name)
                    put("text", text)
                    put("ok", ok)
                }
            }
            put("card", card)
        }
    }

    private fun unknown(key: String): JsonObject = buildJsonObject {
        put("ok", false)
        put("message", tr("没有这一项设置：{0}", key))
    }

    /** 表单项的说明不看设置值 (清单里写的是固定的一句). */
    private val NO_VALUES = TvSettingsValues(emptyMap())
}
