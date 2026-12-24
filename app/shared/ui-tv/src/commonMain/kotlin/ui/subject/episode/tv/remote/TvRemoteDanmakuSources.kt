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
import kotlinx.serialization.json.longOrNull
import me.him188.ani.app.domain.tvremote.TvRemoteConsole
import me.him188.ani.app.domain.tvremote.TvRemoteResult
import me.him188.ani.app.ui.episode.danmaku.DanmakuSourceItem
import me.him188.ani.danmaku.api.DanmakuServiceId
import me.him188.ani.danmaku.api.provider.DanmakuEpisode
import me.him188.ani.danmaku.api.provider.DanmakuFetchRequest
import me.him188.ani.danmaku.api.provider.DanmakuFetchResult
import me.him188.ani.danmaku.api.provider.DanmakuMatchMethod
import me.him188.ani.danmaku.api.provider.DanmakuProviderId
import me.him188.ani.danmaku.api.provider.DanmakuSubject
import me.him188.ani.danmaku.api.provider.MatchingDanmakuProvider

/** 电视上的一个弹幕源: [item] 照本机的胶囊画, [name] 是电视给的名字, [provider] 是重新匹配时交回给电视的来源. */
internal class TvDanmakuSource(val item: DanmakuSourceItem, val name: String, val provider: DanmakuProviderId)

/** 电视这一集的弹幕 (`api/player` 的 `danmaku`). */
internal class TvDanmakuState(val loading: Boolean, val sources: List<TvDanmakuSource>) {
    companion object {
        /** 电视不在播放页、还没给弹幕时为 null. */
        fun parse(content: JsonObject?): TvDanmakuState? {
            val danmaku = content?.get("danmaku") as? JsonObject ?: return null
            val sources = (danmaku["sources"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull(::parseSource)
            return TvDanmakuState(danmaku.bool("loading"), sources)
        }

        private fun parseSource(o: JsonObject): TvDanmakuSource? {
            val service = o.string("service").ifEmpty { return null }
            val count = (o["count"] as? JsonPrimitive)?.intOrNull ?: 0
            return TvDanmakuSource(
                DanmakuSourceItem(
                    serviceId = DanmakuServiceId(service),
                    enabled = o.bool("on"),
                    matchMethod = matchMethod(o.string("kind"), count),
                    shiftMillis = (o["shift"] as? JsonPrimitive)?.longOrNull ?: 0L,
                    count = count,
                ),
                name = o.string("name").ifEmpty { service },
                // 旧版电视不给来源: 那时能重新匹配的只有弹弹play
                provider = o.string("provider").ifEmpty { null }?.let(::DanmakuProviderId) ?: DanmakuProviderId.Dandanplay,
            )
        }

        /** 只用来区分胶囊的颜色 (精确 / 不精确), 匹配到的作品名与集名不在这里. 旧版电视不给 [kind]: 有弹幕就当精确. */
        private fun matchMethod(kind: String, count: Int): DanmakuMatchMethod = when (kind) {
            "exact" -> DanmakuMatchMethod.Exact("", "")
            "id" -> DanmakuMatchMethod.ExactId(0, 0)
            "episode" -> DanmakuMatchMethod.ExactSubjectFuzzyEpisode("", "")
            "fuzzy" -> DanmakuMatchMethod.Fuzzy("", "")
            "none" -> DanmakuMatchMethod.NoMatch
            else -> if (count > 0) DanmakuMatchMethod.Exact("", "") else DanmakuMatchMethod.NoMatch
        }
    }
}

/**
 * 给「重新匹配」弹窗 (同本机那个) 用的来源: 搜作品、列剧集都由电视去查, 选定一集后电视当场换上那一集的弹幕,
 * 换好时把电视那句话交给 [onApplied]. 电视没做成时抛出带原因的异常, 弹窗把它写出来; 连不上时原因是 [unreachable].
 */
internal class TvRemoteDanmakuMatcher(
    private val console: TvRemoteConsole,
    override val providerId: DanmakuProviderId,
    override val mainServiceId: DanmakuServiceId,
    private val unreachable: String,
    private val onApplied: (String) -> Unit,
) : MatchingDanmakuProvider {
    override suspend fun fetchAutomatic(request: DanmakuFetchRequest): List<DanmakuFetchResult> = emptyList()

    override suspend fun fetchSubjectList(name: String): List<DanmakuSubject> =
        items(ask(TvRemoteConsole.PATH_DANMAKU_SEARCH, "q" to name)).map { DanmakuSubject(it.string("id"), it.string("name")) }

    override suspend fun fetchEpisodeList(subject: DanmakuSubject): List<DanmakuEpisode> =
        items(ask(TvRemoteConsole.PATH_DANMAKU_EPISODES, "sid" to subject.id, "sname" to subject.name))
            .map { DanmakuEpisode(it.string("id"), it.string("name")) }

    override suspend fun fetchDanmakuList(subject: DanmakuSubject, episode: DanmakuEpisode): List<DanmakuFetchResult> {
        val answer = ask(
            TvRemoteConsole.PATH_DANMAKU_APPLY,
            "sid" to subject.id, "sname" to subject.name, "eid" to episode.id, "ename" to episode.name,
        )
        onApplied(answer.string("message"))
        // 弹幕在电视上, 手机不用拿
        return emptyList()
    }

    private suspend fun ask(path: String, vararg fields: Pair<String, String>): JsonObject =
        when (val result = console.post(path, "provider" to providerId.id, *fields, timeout = TvRemoteConsole.SLOW_TIMEOUT)) {
            is TvRemoteResult.Ok -> result.body
            is TvRemoteResult.Rejected -> throw TvRemoteDanmakuException(result.message.ifBlank { unreachable })
            TvRemoteResult.Unreachable -> throw TvRemoteDanmakuException(unreachable)
        }

    private fun items(answer: JsonObject): List<JsonObject> = (answer["items"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
}

internal class TvRemoteDanmakuException(message: String) : Exception(message)
