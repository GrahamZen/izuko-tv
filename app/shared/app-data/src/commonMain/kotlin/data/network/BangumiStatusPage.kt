/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network

import io.ktor.http.isSuccess
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import me.him188.ani.app.data.models.preference.RepoHostedListCache
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.app.domain.foundation.RemoteFetch
import me.him188.ani.app.domain.foundation.RepoHostedList
import me.him188.ani.app.domain.foundation.RepoHostedListFile
import me.him188.ani.utils.ktor.ScopedHttpClient

/**
 * Bangumi 的服务状态站: `status.bgm.tv` 跳转到的那一个, 由社区成员在多个地区探测 bgm.tv、api.bgm.tv、next.bgm.tv, 公开 `/api/status`.
 * 地址是清单文件 ([RepoHostedListFile.endpoints]) 里的 `bangumi-status` 一节 (字段 `hosts`, 按顺序试): 站点改名、换域名改清单;
 * 从没拉到过用 [BUNDLED].
 *
 * 只在应用自己连不上 Bangumi 时才问 (见 `BangumiOutageWatch`).
 */
class BangumiStatusPage(
    cache: Settings<RepoHostedListCache>,
    file: RepoHostedListFile,
    private val client: () -> ScopedHttpClient,
) : RepoHostedList(SPEC, cache, file) {
    /** 按清单的顺序取当前状态; 都取不到、或状态站自己停了 (数据比 [now] 早 [MAX_AGE_MILLIS] 以上) 返回 `null`. */
    suspend fun fetch(now: Long): BangumiStatusReport? {
        val hosts = entries.first()
        return RemoteFetch.first("bangumi status", hosts.map { it + STATUS_PATH }, client) { source, status, body ->
            if (!status.isSuccess()) return@first null
            val report = BangumiStatusReport.parse(body, page = source.removeSuffix(STATUS_PATH)) ?: RemoteFetch.reject("not a status report")
            if (now - report.updatedAtMillis > MAX_AGE_MILLIS) RemoteFetch.reject("stale since ${report.updatedAtMillis}")
            report
        }?.value
    }

    companion object {
        const val STATUS_PATH = "/api/status"

        /** 状态站自己每分钟左右探测一轮; 比这更久没更新 = 它自己停了, 说的不算. */
        const val MAX_AGE_MILLIS = 15 * 60_000L

        val BUNDLED = listOf("https://bgmstat.us", "https://bgm-status.ry.mk")

        private val SPEC = Spec(
            name = "bangumi-status",
            field = "hosts",
            bundled = BUNDLED,
            normalize = FeedbackTicketEndpoints::normalizeEndpoint,
        )
    }
}

/**
 * 状态站的一份当前状态: 各项 (域名 + 游客 / 登录) 通不通、这个状态从什么时候起; [page] 是状态页的地址 (通知里给手机扫).
 * 状态站把一项记成 `down` 要在线的探测点里至少 2/3 (最少 2 个) 都连不上; 只算 `down`, 不算 `degraded` (慢、部分地区不通).
 */
class BangumiStatusReport(
    val updatedAtMillis: Long,
    val components: List<Component>,
    val page: String,
) {
    /** 一项: [domain] 如 `api.bgm.tv`、`next.bgm.tv/p1`; [kind] 是 `guest` 或 `auth`. */
    class Component(val domain: String, val kind: String?, val down: Boolean, val sinceMillis: Long?) {
        /** [domain] 的域名部分 (`next.bgm.tv/p1` → `next.bgm.tv`), 同应用请求的域名比. */
        val host: String get() = domain.substringBefore('/')
    }

    /** [hosts] 里在状态站上挂着的: 哪几个域名、最早从什么时候起. */
    class Down(val hosts: Set<String>, val sinceMillis: Long?)

    /** [hosts] 里有哪些在状态站上挂着 (游客或登录哪一项挂了都算); 一个都没有返回 `null`. */
    fun downAmong(hosts: Set<String>): Down? {
        val down = components.filter { it.down && it.host in hosts }
        if (down.isEmpty()) return null
        return Down(down.mapTo(mutableSetOf()) { it.host }, down.mapNotNull { it.sinceMillis }.minOrNull())
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** 解析 `/api/status`; 认不出返回 `null`. 时间在接口里是秒. */
        fun parse(body: String, page: String): BangumiStatusReport? {
            val parsed = try {
                json.decodeFromString(StatusJson.serializer(), body)
            } catch (_: SerializationException) {
                return null
            } catch (_: IllegalArgumentException) {
                return null
            }
            val updatedAt = parsed.updatedAt ?: return null
            if (parsed.components.isEmpty()) return null
            return BangumiStatusReport(
                updatedAtMillis = updatedAt * 1000,
                components = parsed.components.map { Component(it.domain, it.kind, it.status == "down", it.since?.times(1000)) },
                page = page,
            )
        }
    }

    @Serializable
    private class StatusJson(
        @SerialName("updated_at") val updatedAt: Long? = null,
        val components: List<ComponentJson> = emptyList(),
    )

    @Serializable
    private class ComponentJson(
        val domain: String,
        val kind: String? = null,
        val status: String? = null,
        val since: Long? = null,
    )
}
