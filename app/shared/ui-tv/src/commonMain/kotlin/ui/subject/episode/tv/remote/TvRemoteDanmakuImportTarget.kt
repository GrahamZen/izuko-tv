/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.ui.subject.episode.tv.tablet.DanmakuImportTarget

/** 遥控模式的「导入弹幕」: 给电视正在播的这一集导入 (同网页版控制台), 文件从手机传过去, 链接由电视的弹幕服务器取; 提示是电视给的那句. */
internal class TvRemoteDanmakuImportTarget(
    private val console: TvRemoteConsole,
    private val unreachable: String,
) : DanmakuImportTarget {
    override suspend fun list(): DanmakuImportTarget.Imports? {
        val answer = console.getJson(TvRemoteConsole.PATH_DANMAKU_IMPORT_PREFIX + "list")?.takeIf { it.bool("ok") } ?: return null
        return DanmakuImportTarget.Imports(
            canLink = answer.bool("canLink"),
            batches = (answer["items"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map {
                DanmakuImportTarget.Batch(it.string("id"), it.string("label"), (it["count"] as? JsonPrimitive)?.intOrNull ?: 0)
            },
        )
    }

    override suspend fun importFile(name: String, bytes: ByteArray): DanmakuImportTarget.Outcome =
        outcome(console.postBytes(TvRemoteConsole.PATH_DANMAKU_IMPORT_PREFIX + "file", bytes, "name" to name))

    override suspend fun importLink(link: String): DanmakuImportTarget.Outcome =
        outcome(console.post(TvRemoteConsole.PATH_DANMAKU_IMPORT_PREFIX + "link", "url" to link, timeout = TvRemoteConsole.SLOW_TIMEOUT))

    override suspend fun delete(id: String): DanmakuImportTarget.Outcome =
        outcome(console.post(TvRemoteConsole.PATH_DANMAKU_IMPORT_PREFIX + "delete", "id" to id))

    private fun outcome(result: TvRemoteResult): DanmakuImportTarget.Outcome = when (result) {
        is TvRemoteResult.Ok -> DanmakuImportTarget.Outcome(true, result.body.string("message"))
        is TvRemoteResult.Rejected -> DanmakuImportTarget.Outcome(false, result.message.ifBlank { unreachable })
        TvRemoteResult.Unreachable -> DanmakuImportTarget.Outcome(false, unreachable)
    }
}
