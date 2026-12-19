/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.repository.media.EpisodePreferencesRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.ui.foundation.lan.LanHttpRequest
import org.koin.mp.KoinPlatform
import java.net.URLDecoder

/**
 * 调试: 一部作品播放时记下的选源偏好 ([EpisodePreferencesRepository]: 手选资源时记的字幕组、分辨率、字幕语言、数据源) 与记住的在线源.
 * 只管下次播放这部作品时自动选哪条 (`SelectionPreferences.playbackOf`); 订阅挑版本不照它. 只有 debug 包能用 (经 [RemoteDebugActions]).
 *
 * - `GET api/debug/subject-preference?subject=<条目 id>`: 跟默认偏好不一样的那几项 (`remembered`, 空 = 没记) 与记住的在线源 (`webSource`).
 * - `POST api/debug/subject-preference subject=<条目 id> clear=1`: 都忘掉 (记的偏好与记住的在线源), 之后照默认偏好.
 * - `POST api/debug/subject-preference subject=<条目 id> [alliance=…] [resolution=…] [subtitleLanguageId=…] [mediaSourceId=…]`:
 *   在现在记的上面改这几项 (同播放时手选一次); 值为空的那一项去掉.
 * 两种 POST 都交回改完的样子 (同 GET).
 */
internal object RemoteDebugSubjectPreference {
    const val PATH = "api/debug/subject-preference"

    private val preferences: EpisodePreferencesRepository get() = KoinPlatform.getKoin().get()
    private val settings: SettingsRepository get() = KoinPlatform.getKoin().get()

    private val FIELDS = listOf("alliance", "resolution", "subtitleLanguageId", "mediaSourceId")

    fun handle(request: LanHttpRequest): JsonObject? = runBlocking {
        when (request.method) {
            "GET" -> request.queryParam("subject")?.toIntOrNull()?.let { read(it) } ?: failed("subject is missing")
            "POST" -> {
                val fields = request.formFields()
                val subjectId = fields["subject"]?.toIntOrNull() ?: return@runBlocking failed("subject is missing")
                if (fields["clear"] == "1") {
                    preferences.removeMediaPreference(subjectId)
                    preferences.removePreferredWebMediaSource(subjectId)
                } else {
                    val given = FIELDS.filter { it in fields }
                    if (given.isEmpty()) return@runBlocking failed("give clear=1 or one of $FIELDS")
                    var preference = preferences.mediaPreferenceFlow(subjectId).first()
                    for (name in given) preference = preference.with(name, fields.getValue(name).ifBlank { null })
                    preferences.setMediaPreference(subjectId, preference)
                }
                read(subjectId)
            }

            else -> null
        }
    }

    private suspend fun read(subjectId: Int): JsonObject {
        val current = preferences.mediaPreferenceFlow(subjectId).first()
        val default = settings.defaultMediaPreference.flow.first()
        return buildJsonObject {
            put("ok", true)
            put("subject", subjectId)
            putJsonObject("remembered") {
                for (name in FIELDS) {
                    val value = current.valueOf(name)
                    if (value != default.valueOf(name)) put(name, value)
                }
            }
            put("webSource", preferences.getPreferredWebMediaSource(subjectId).first())
        }
    }

    private fun MediaPreference.valueOf(name: String): String? = when (name) {
        "alliance" -> alliance
        "resolution" -> resolution
        "subtitleLanguageId" -> subtitleLanguageId
        else -> mediaSourceId
    }

    private fun MediaPreference.with(name: String, value: String?): MediaPreference = when (name) {
        "alliance" -> copy(alliance = value)
        "resolution" -> copy(resolution = value)
        "subtitleLanguageId" -> copy(subtitleLanguageId = value)
        else -> copy(mediaSourceId = value)
    }

    private fun failed(message: String) = buildJsonObject {
        put("ok", false)
        put("message", message)
    }

    private fun LanHttpRequest.queryParam(name: String): String? =
        query.split('&').firstOrNull { it.substringBefore('=') == name }
            ?.substringAfter('=', "")
            ?.let { URLDecoder.decode(it, "UTF-8") }
}
