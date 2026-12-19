/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.app.domain.subscription.rules.RequestRef
import me.him188.ani.app.domain.subscription.rules.RuleFixtures
import me.him188.ani.app.domain.subscription.rules.withEpisodes
import me.him188.ani.app.domain.subscription.rules.withSubject

/**
 * 测试里拼的一条 R6.4 资源: 你挑的 ([byUser]) 或替你挑的. 放进 [episodeRecord] 时你挑的是当前请求的目标, 替你挑的是它另找到的
 */
internal data class TestPick(val mediaId: String, val sourceId: String, val atMillis: Long, val byUser: Boolean) {
    val media: EpisodeMedia get() = EpisodeMedia(mediaId, sourceId, atMillis)
}

/**
 * 照记录各项拼一集 (测试用, 产品设计 7.1b): 你挑的、替你挑的 ([media])、查到的、问题、另找、要换掉的都放进当前请求.
 * 当前请求开的时候用的那一路这一次选定在 [chosenAt] (默认规则测试的那一路); 编号 [id] 默认: 你挑的是挑的时刻, 别的为 0 (引擎记下的照版本取)
 */
internal fun episodeRecord(
    state: EpisodeState? = null,
    media: TestPick? = null,
    dead: Set<String> = emptySet(),
    deadHashes: Set<String> = emptySet(),
    found: FoundMedia? = null,
    trouble: EpisodeTrouble? = null,
    search: EpisodeSearch? = null,
    chosenAt: Long = RuleFixtures.meow.pickedAtMillis,
    id: Long? = null,
    refetch: Refetch? = null,
): EpisodeRecord {
    val pick = media?.takeIf { it.byUser }?.media
    val request = EpisodeRequest(
        id = id ?: pick?.atMillis ?: 0,
        chosenAt = chosenAt,
        pick = pick,
        found = found,
        appPick = media?.takeUnless { it.byUser }?.media,
        search = search,
        trouble = trouble,
        refetch = refetch,
    )
    return EpisodeRecord(state, dead, deadHashes).withRequest(request)
}

/** 当前请求的资源 (你挑的、替你挑的), 照 [TestPick] 读 */
internal val EpisodeRecord.media: TestPick?
    get() {
        val request = request ?: return null
        request.pick?.let { return TestPick(it.mediaId, it.sourceId, it.atMillis, byUser = true) }
        return request.appPick?.let { TestPick(it.mediaId, it.sourceId, it.atMillis, byUser = false) }
    }

/** 当前请求查到的 */
internal val EpisodeRecord.found: FoundMedia? get() = request?.found

/** 当前请求的问题 */
internal val EpisodeRecord.trouble: EpisodeTrouble? get() = request?.trouble

/** 当前请求的另找进度 */
internal val EpisodeRecord.search: EpisodeSearch? get() = request?.search

/** 第 [subjectId] 部第 [episodeId] 集此刻的当前请求 (存着的; 没存的当作此刻用的那一路这一次选定的照版本取, 产品设计 7.1b): 测试里给引擎的改动认 */
internal suspend fun SubscriptionRecordStore.refOf(subjectId: Int, episodeId: Int): RequestRef {
    val state = state()
    val stored = state.subjects[subjectId]?.subscription?.episode(episodeId)?.request
    return stored?.let { RequestRef(it.id, it.chosenAt) } ?: RequestRef(0, state.selectionOf(subjectId).version.inUse?.pickedAtMillis ?: 0)
}

/** 测试里直接改第 [subjectId] 部第 [episodeId] 集的记录 (摆出命令、引擎一步写不出来的样子) */
internal suspend fun SubscriptionRecordStore.editEpisode(subjectId: Int, episodeId: Int, change: (EpisodeRecord) -> EpisodeRecord) {
    write(SubscriptionOrigin.User) { state, _ -> state.withSubject(subjectId) { it.withEpisodes(listOf(episodeId), change) } }
}

/** 这一集的当前请求换成你挑的 [mediaId] (在 [atMillis] 挑的, 编号同), 带上 [trouble] */
internal fun EpisodeRecord.withPick(mediaId: String, atMillis: Long, trouble: EpisodeTrouble? = null, sourceId: String = "s"): EpisodeRecord =
    withRequest(EpisodeRequest(id = atMillis, pick = EpisodeMedia(mediaId, sourceId, atMillis), trouble = trouble))

/** 照记录各项改一集 (测试用, 同 [episodeRecord]): 没给的照原来的; 当前请求的编号与那一次选定照原来的 */
internal fun EpisodeRecord.copyWith(
    state: EpisodeState? = this.state,
    media: TestPick? = this.media,
    dead: Set<String> = this.dead,
    found: FoundMedia? = this.found,
    trouble: EpisodeTrouble? = this.trouble,
    search: EpisodeSearch? = this.search,
): EpisodeRecord = episodeRecord(
    state, media, dead, deadHashes, found, trouble, search,
    chosenAt = request?.chosenAt ?: RuleFixtures.meow.pickedAtMillis,
    id = request?.id?.takeIf { it != 0L },
)
