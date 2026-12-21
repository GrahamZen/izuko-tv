/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.devicemigration

import me.him188.ani.app.data.repository.subject.SubjectRewatch
import me.him188.ani.app.domain.media.continuation.SubjectSourceTable
import me.him188.ani.app.domain.media.continuation.SubjectSourcesState
import me.him188.ani.app.domain.notice.ProfileNoticeLog
import me.him188.ani.app.domain.profile.PendingLocalCollections
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.profile.UserProfileRegistry
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

/**
 * 一个功能放在数据目录顶层的一个文件换电视时怎么搬 (见 [DeviceMigrationDataFiles]). 没登记的照默认: 整机的照搬, 名字带用户后缀的跟着那个用户.
 * [name] 都是不带用户后缀的名字 (见 [UserProfile.scopedFileName]).
 */
sealed interface DataFileRule {
    val name: String

    /** 不搬: 缓存、下载来的表、跟着这台的盘或这台设备的、另有搬法的 */
    data class Excluded(override val name: String) : DataFileRule

    /**
     * 按人的: 跟着用户走, 到新电视上按新编号改名. 带用户后缀的不登记也认得出是谁的; 1 号用户那份不带后缀, 别的用户都还没有这个文件时
     * 只有靠登记才认得出它是按人的.
     */
    data class PerProfile(override val name: String) : DataFileRule

    /**
     * 整机的, 在新电视上并进这台的那份: [merge] 收旧电视交出的内容与搬来的用户的编号对照 (旧电视上的 → 这台上的), 返回要写成的内容. 这台现有的数据从功能自己的存储读 (它开着时内存里有一份,
     * 不直接读文件). 返回的内容先进暂存, 重启后、各处读文件之前换上 ([DeviceMigrationDataFiles.applyStaged]).
     * 返回 null = 旧电视那份读不懂, 这台的文件不动. [export] 不为 null 时旧电视交出前照它改一下内容 (带上只有导出那一刻才知道的, 如订阅自己下好、此刻还在的那几集);
     * 改不了时交出原样.
     */
    class Merged(
        override val name: String,
        val export: (suspend (content: ByteArray) -> ByteArray?)? = null,
        val merge: suspend (incoming: ByteArray, profileIds: Map<Int, Int>) -> ByteArray?,
    ) : DataFileRule
}

/**
 * 一组 [DataFileRule]. 每个功能在依赖注入里登记自己的一份 (`single<DeviceMigrationFileRules>(named("<功能>")) { … }`), 换电视收齐全部
 * ([of]): 加一个功能的文件只加它自己的那份登记, 不改别处的表. 一个文件只能登记一条.
 */
class DeviceMigrationFileRules(val rules: List<DataFileRule>) {
    init {
        val repeated = rules.groupBy { it.name }.filterValues { it.size > 1 }.keys
        require(repeated.isEmpty()) { "Data files registered more than once: $repeated" }
    }

    internal val excluded: Set<String> = rules.filterIsInstance<DataFileRule.Excluded>().mapTo(HashSet()) { it.name }
    internal val perProfile: Set<String> = rules.filterIsInstance<DataFileRule.PerProfile>().mapTo(HashSet()) { it.name }
    internal val merged: Map<String, DataFileRule.Merged> = rules.filterIsInstance<DataFileRule.Merged>().associateBy { it.name }

    companion object {
        /** 各功能登记的几份合成一份 */
        fun of(all: Collection<DeviceMigrationFileRules>): DeviceMigrationFileRules = DeviceMigrationFileRules(all.flatMap { it.rules })
    }
}

/**
 * 应用自带的功能放在数据目录里的文件. [subjectSources] 是这台的番 × 源的表 (搬来的并进去, 两边都有的番线索取最近播过的那边,
 * 见 [DeviceMigrationMerge.subjectSources]).
 */
fun builtInDataFileRules(subjectSources: suspend () -> SubjectSourcesState): DeviceMigrationFileRules = DeviceMigrationFileRules(
    listOf(
        // 用户列表: 换电视自己排编号
        DataFileRule.Excluded(UserProfileRegistry.FILE_NAME),
        // 重温: 库的快照里按开始时的看过算, 重温不跟去
        DataFileRule.Excluded(SubjectRewatch.FILE_NAME),
        // 下载来的表与推荐缓存: 新电视自己下
        DataFileRule.Excluded("bgm-series-graph.tsv"),
        DataFileRule.Excluded("bgm-sequel-seasons.tsv"),
        DataFileRule.Excluded("tmdb-subject-map.tsv"),
        DataFileRule.Excluded("subject-recs.json"),
        // 本地片库的索引、搬缓存的进度: 跟着这台的盘
        DataFileRule.Excluded("media-library-index.json"),
        DataFileRule.Excluded("cache-move-waiting.json"),
        DataFileRule.Excluded("profileInstalled"),
        DataFileRule.PerProfile(PendingLocalCollections.FILE_NAME),
        DataFileRule.PerProfile(ProfileNoticeLog.FILE_NAME),
        DataFileRule.Merged(SubjectSourceTable.FILE_NAME) { incoming, _ -> mergedSubjectSources(incoming, subjectSources()) },
    ),
)

private fun mergedSubjectSources(incoming: ByteArray, existing: SubjectSourcesState): ByteArray? {
    val moved = try {
        DeviceMigrationJson.decodeFromString(SubjectSourcesState.serializer(), incoming.decodeToString())
    } catch (e: Exception) {
        logger.warn { "Device migration: failed to read ${SubjectSourceTable.FILE_NAME}: ${e::class.simpleName}" }
        return null
    }
    val merged = DeviceMigrationMerge.subjectSources(moved, existing)
    return DeviceMigrationJson.encodeToString(SubjectSourcesState.serializer(), merged).encodeToByteArray()
}

private val logger = logger<DeviceMigrationFileRules>()
