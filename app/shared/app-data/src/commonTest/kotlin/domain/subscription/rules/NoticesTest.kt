/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.domain.episode.AiringProgress
import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.episode.EpisodeTimes
import me.him188.ani.app.domain.media.cache.location.SelectedCacheLocationState
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.subscription.NewEpisodeMark
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 通知的纯判法: 新剧集通知与整机挡着下载的那一条 */
class NoticesTest {
    private val start = Instant.fromEpochMilliseconds(100.days.inWholeMilliseconds)

    /** 每集照 [gaps] 隔开播出 (第 1 集在 [start]), 看过 [watched] 集 */
    private fun progress(watched: Int, gaps: List<Duration> = listOf(7.days, 7.days)): AiringProgress {
        val times = gaps.runningFold(start) { at, gap -> at + gap }
        val mains = times.indices.map { index ->
            val episode = EpisodeInfo(1001 + index, EpisodeType.MainStory, sort = EpisodeSort(index + 1), ep = EpisodeSort(index + 1))
            EpisodeCollectionInfo(episode, if (index < watched) UnifiedCollectionType.DONE else UnifiedCollectionType.WISH)
        }
        return AiringProgress(mains, times.map { EpisodeTimes(EpisodeAirTime(it, exact = true)) }, airedIndex = times.lastIndex, watchedIndex = watched - 1, now = times.last() + 1.hours)
    }

    /** [count] 集, 每集照 [gap] 隔开播出 (第 1 集在 [start]), 看过 [watched] 集, 播出到第 [aired] 集 (之后的还没播, 先行配信的可能已经能看) */
    private fun airing(count: Int, watched: Int, aired: Int, gap: Duration = 7.days): AiringProgress {
        val times = (0 until count).map { start + gap * it }
        val mains = times.indices.map { index ->
            val episode = EpisodeInfo(1001 + index, EpisodeType.MainStory, sort = EpisodeSort(index + 1), ep = EpisodeSort(index + 1))
            EpisodeCollectionInfo(episode, if (index < watched) UnifiedCollectionType.DONE else UnifiedCollectionType.WISH)
        }
        return AiringProgress(mains, times.map { EpisodeTimes(EpisodeAirTime(it, exact = true)) }, airedIndex = aired - 1, watchedIndex = watched - 1, now = times[aired - 1] + 1.hours)
    }

    private fun at(episode: Int) = start.toEpochMilliseconds() + (episode - 1) * 7.days.inWholeMilliseconds + 3.hours.inWholeMilliseconds
    private fun watchable(episode: Int, watched: Boolean = false, at: Long = at(episode)) = WatchableEpisode(1000 + episode, "$episode", at, watched)

    // 验收 B10 / B24
    @Test
    fun `a caught up subject gets a notice when the next episode can be watched`() {
        val notice = newEpisodeNoticeOf(1, progress(watched = 1), listOf(watchable(1, watched = true), watchable(2)), tracked = setOf(1002), mark = null)
        assertEquals(listOf(1002 to "2"), notice?.episodes)
        assertEquals(at(2), notice?.atMillis)
        assertEquals(NewEpisodeMark(listOf(1002), at(2)), notice?.mark)
    }

    // 验收 A223
    @Test
    fun `a finished subject not caught up gets the finished notice at once and it replaces a standing one`() {
        // 4 集都播完了, 只看过第 1 集, 第 2 集那一条还留着: 完结那一刻换成已完结通知, 写没看的全部正片, 时间是完结的时刻
        val progress = airing(count = 4, watched = 1, aired = 4)
        val finishedAt = at(4)
        val standing = NewEpisodeMark(listOf(1002), at(2))
        val notice = newEpisodeNoticeOf(1, progress, emptyList(), tracked = emptySet(), mark = standing, finishedAtMillis = finishedAt)!!
        assertEquals(true, notice.finished)
        assertEquals(listOf(1002 to "02", 1003 to "03", 1004 to "04"), notice.episodes)
        assertEquals(finishedAt, notice.atMillis)
        assertEquals(NewEpisodeMark(listOf(1002, 1003, 1004), finishedAt, finished = true), notice.mark)
    }

    // 验收 A223
    @Test
    fun `a standing finished notice keeps its time and lists what is left until all is watched`() {
        val mark = NewEpisodeMark(listOf(1002, 1003, 1004), at(4), finished = true)
        // 又看了两集: 照旧是这一条, 时间不变, 只剩第 4 集; 完结判不出来时 (没对过进度) 也照记着的
        val left = newEpisodeNoticeOf(1, airing(count = 4, watched = 3, aired = 4), emptyList(), tracked = emptySet(), mark = mark)!!
        assertEquals(true, left.finished)
        assertEquals(listOf(1004 to "04"), left.episodes)
        assertEquals(at(4), left.atMillis)
        // 都看完: 没有
        assertNull(newEpisodeNoticeOf(1, airing(count = 4, watched = 4, aired = 4), emptyList(), tracked = emptySet(), mark = mark))
    }

    // 验收 A224
    @Test
    fun `a caught up subject gets the finished notice only once the last episode can be watched`() {
        val progress = airing(count = 4, watched = 3, aired = 4)
        // 最后一集播出了, 用的那一路上还没有: 不发
        assertNull(newEpisodeNoticeOf(1, progress, listOf(watchable(3, watched = true)), tracked = setOf(1004), mark = null, finishedAtMillis = at(4)))
        // 能看了: 发已完结通知 (不是「第 4 集已更新」), 时间是能看的时刻
        val ready = at(4) + 5.hours.inWholeMilliseconds
        val notice = newEpisodeNoticeOf(1, progress, listOf(watchable(3, watched = true), watchable(4, at = ready)), tracked = setOf(1004), mark = null, finishedAtMillis = at(4))!!
        assertEquals(true, notice.finished)
        assertEquals(listOf(1004 to "4"), notice.episodes)
        assertEquals(ready, notice.atMillis)
        // 大结局先行配信、完结前已经发了「第 4 集已更新」: 完结后还是这一条 (时间不变), 改写成已完结
        val early = newEpisodeNoticeOf(1, progress, listOf(watchable(3, watched = true), watchable(4, at = at(3))), tracked = setOf(1004), mark = NewEpisodeMark(listOf(1004), at(3)), finishedAtMillis = at(4))!!
        assertEquals(true, early.finished)
        assertEquals(at(3), early.atMillis)
    }

    @Test
    fun `nothing changes for a subject that is not finished`() {
        val notice = newEpisodeNoticeOf(1, progress(watched = 1), listOf(watchable(1, watched = true), watchable(2)), tracked = setOf(1002), mark = null, finishedAtMillis = null)
        assertEquals(false, notice?.finished)
    }

    // 验收 B12
    @Test
    fun `a subject not caught up gets no notice`() {
        assertNull(newEpisodeNoticeOf(1, progress(watched = 0), listOf(watchable(1), watchable(2)), tracked = emptySet(), mark = null))
    }

    @Test
    fun `nothing to watch yet gives no notice`() {
        assertNull(newEpisodeNoticeOf(1, progress(watched = 1), listOf(watchable(1, watched = true)), tracked = setOf(1002), mark = null))
    }

    // 验收 B11
    @Test
    fun `episodes of one batch go into one notice that keeps its time`() {
        // 第 2、3 集隔两天播出, 算一批
        val progress = progress(watched = 1, gaps = listOf(7.days, 2.days))
        val third = watchable(3, at = at(2) + 2.days.inWholeMilliseconds)
        val first = newEpisodeNoticeOf(1, progress, listOf(watchable(1, watched = true), watchable(2), third), tracked = setOf(1002, 1003), mark = null)
        assertEquals(listOf(1002 to "2", 1003 to "3"), first?.episodes)
        assertEquals(at(2), first?.atMillis)

        // 留着第 2 集那一条时第 3 集才出: 写进同一条, 时间不变
        val kept = newEpisodeNoticeOf(1, progress, listOf(watchable(1, watched = true), watchable(2), third), tracked = emptySet(), mark = NewEpisodeMark(listOf(1002), at(2)))
        assertEquals(listOf(1002 to "2", 1003 to "3"), kept?.episodes)
        assertEquals(at(2), kept?.atMillis)
    }

    // 验收 B10
    @Test
    fun `a notice is downloaded only when every episode in it is`() {
        val list = listOf(watchable(1, watched = true), watchable(2).copy(downloaded = true))
        assertEquals(true, newEpisodeNoticeOf(1, progress(watched = 1), list, tracked = setOf(1002), mark = null)?.downloaded)
    }

    // 验收 A118 (审查第九轮 #18)
    @Test
    fun `a notice already sent keeps its time and identity while its episode turns to downloading and then downloaded`() {
        val progress = progress(watched = 1)
        val mark = NewEpisodeMark(listOf(1002), at(2))
        // 在线能看时发了: 第 2 集
        val sent = newEpisodeNoticeOf(1, progress, listOf(watchable(1, watched = true), watchable(2)), tracked = setOf(1002), mark = null)
        assertEquals(mark, sent?.mark)
        // 打开下载以后在下 (暂时不算能看): 照旧是这一条, 时间不变, 记录不清
        val downloading = newEpisodeNoticeOf(1, progress, listOf(watchable(1, watched = true)), tracked = setOf(1002), mark = mark, sortText = { "第${it}" })
        assertEquals(listOf(1002 to "第02"), downloading?.episodes)
        assertEquals(at(2), downloading?.atMillis)
        assertEquals(false, downloading?.downloaded)
        assertEquals(emptyMap(), newEpisodeMarkChanges(mapOf(1 to mark), mapOf(1 to downloading!!)))
        // 下好了: 还是这一条, 时间不变 (不再弹), 写已下载
        val downloaded = newEpisodeNoticeOf(1, progress, listOf(watchable(1, watched = true), watchable(2, at = at(2) + 1.days.inWholeMilliseconds).copy(downloaded = true)), tracked = setOf(1002), mark = mark)
        assertEquals(mark, downloaded?.mark)
        assertEquals(true, downloaded?.downloaded)
        assertEquals(emptyMap(), newEpisodeMarkChanges(mapOf(1 to mark), mapOf(1 to downloaded!!)))
        // 看完了才清
        assertNull(newEpisodeNoticeOf(1, progress(watched = 2), listOf(watchable(1, watched = true), watchable(2, watched = true)), tracked = emptySet(), mark = mark))
    }

    @Test
    fun `marks are written for new notices and cleared when the batch is watched`() {
        val notice = NewEpisodeNotice(1, listOf(1002 to "2"), at(2), downloaded = false)
        // 新发的记下
        assertEquals(mapOf(1 to notice.mark), newEpisodeMarkChanges(mapOf(1 to null), mapOf(1 to notice)))
        // 留着的照旧没变: 不改
        assertEquals(emptyMap(), newEpisodeMarkChanges(mapOf(1 to notice.mark), mapOf(1 to notice)))
        // 同一批里并进一集: 照它包含的集改, 时间不变
        val more = notice.copy(episodes = listOf(1002 to "2", 1003 to "3"))
        assertEquals(mapOf(1 to NewEpisodeMark(listOf(1002, 1003), at(2))), newEpisodeMarkChanges(mapOf(1 to notice.mark), mapOf(1 to more)))
        // 那一批看完了: 清掉
        assertEquals(mapOf(1 to null), newEpisodeMarkChanges(mapOf(1 to notice.mark), emptyMap()))
    }

    @Test
    fun `the device pause says one reason and only while a subscription is held by it`() {
        val now = 10.days.inWholeMilliseconds
        val all: (DevicePause) -> Boolean = { true }
        // 盘没接上排在最前
        assertEquals(DevicePause.STORAGE_MISSING, devicePauseOf(SelectedCacheLocationState.NOT_CONNECTED, DeviceHold.LOW_SPACE, now, 0, now, all))
        assertEquals(DevicePause.LOW_SPACE, devicePauseOf(SelectedCacheLocationState.READY, DeviceHold.LOW_SPACE, now, 0, now, all))
        // BT 服务偶尔一次没连上不算, 连着 30 分钟才算
        assertNull(devicePauseOf(SelectedCacheLocationState.READY, DeviceHold.BT_SERVICE, now - 10.minutes.inWholeMilliseconds, 0, now, all))
        assertEquals(DevicePause.BT_SERVICE, devicePauseOf(SelectedCacheLocationState.READY, DeviceHold.BT_SERVICE, now - 31.minutes.inWholeMilliseconds, 0, now, all))
        // 数据源都查不成: 连着一小时
        assertNull(devicePauseOf(SelectedCacheLocationState.READY, null, 0, now - 30.minutes.inWholeMilliseconds, now, all))
        assertEquals(DevicePause.UNREACHABLE, devicePauseOf(SelectedCacheLocationState.READY, null, 0, now - 2.hours.inWholeMilliseconds, now, all))
        // 没有订阅被它挡着: 不说
        assertNull(devicePauseOf(SelectedCacheLocationState.READY, DeviceHold.LOW_SPACE, now, 0, now) { false })
        // 解决了: 没了
        assertNull(devicePauseOf(SelectedCacheLocationState.READY, null, 0, 0, now, all))
    }

    // 验收 A131 (第十轮审查 #13): 留着的通知只说它实际通知过的集
    @Test
    fun `a standing notice keeps only the episodes it notified and takes in later ones of the batch that can be watched`() {
        // 同一批一起播出 4 集, 只有第 1 集能看
        val batch = airing(count = 4, watched = 0, aired = 4, gap = Duration.ZERO)
        val tracked = setOf(1001, 1002, 1003, 1004)
        val first = assertNotNull(newEpisodeNoticeOf(1, batch, listOf(watchable(1, at = at(1))), tracked, mark = null))
        assertEquals(listOf(1001 to "1"), first.episodes)
        // 下一次算: 还是只有第 1 集 (不照放送表把没通知过的第 2-4 集补出来)
        val again = assertNotNull(newEpisodeNoticeOf(1, batch, listOf(watchable(1, at = at(1))), tracked, first.mark))
        assertEquals(listOf(1001 to "1"), again.episodes)
        assertEquals(first.atMillis, again.atMillis)
        // 同一批的第 2 集也能看了: 并进来, 时间不变
        val more = assertNotNull(newEpisodeNoticeOf(1, batch, listOf(watchable(1, at = at(1)), watchable(2, at = at(1) + 60_000)), tracked, again.mark))
        assertEquals(listOf(1001 to "1", 1002 to "2"), more.episodes)
        assertEquals(first.atMillis, more.atMillis)
        assertEquals(mapOf(1 to more.mark), newEpisodeMarkChanges(mapOf(1 to again.mark), mapOf(1 to more)))
        // 看完第 1 集: 去掉它, 第 2 集还在
        val watchedOne = airing(count = 4, watched = 1, aired = 4, gap = Duration.ZERO)
        val left = assertNotNull(newEpisodeNoticeOf(1, watchedOne, listOf(watchable(1, watched = true), watchable(2, at = at(1) + 60_000)), tracked, more.mark))
        assertEquals(listOf(1002 to "2"), left.episodes)
        assertEquals(first.atMillis, left.atMillis)
        // 只通知过第 1 集、看完了它: 不拿还不能看的第 2 集当通知
        assertNull(newEpisodeNoticeOf(1, watchedOne, listOf(watchable(1, watched = true)), tracked, first.mark))
    }

    @Test
    fun `a notice for an episode streamed before it airs stays while it downloads and does not pop again`() {
        // 第 8 集先行配信: 正式播出 (第 8 周) 前在线就能看, 发了通知
        val before = airing(count = 8, watched = 7, aired = 7)
        val early = at(8) - 2.days.inWholeMilliseconds
        val watched = (1..7).map { watchable(it, watched = true) }
        val sent = assertNotNull(newEpisodeNoticeOf(1, before, watched + watchable(8, at = early), tracked = setOf(1008), mark = null))
        assertEquals(listOf(1008 to "8"), sent.episodes)
        // 正式播出前打开下载, 这一集在下 (暂时不算能看): 还是这一条, 时间不变
        val downloading = assertNotNull(newEpisodeNoticeOf(1, before, watched, tracked = setOf(1008), mark = sent.mark))
        assertEquals(listOf(1008 to "08"), downloading.episodes)
        assertEquals(early, downloading.atMillis)
        assertEquals(emptyMap(), newEpisodeMarkChanges(mapOf(1 to sent.mark), mapOf(1 to downloading)))
        // 下好了: 时间不变, 不再弹
        val done = assertNotNull(newEpisodeNoticeOf(1, before, watched + watchable(8, at = early + 1.days.inWholeMilliseconds).copy(downloaded = true), tracked = setOf(1008), mark = sent.mark))
        assertEquals(early, done.atMillis)
        assertEquals(true, done.downloaded)
        assertEquals(emptyMap(), newEpisodeMarkChanges(mapOf(1 to sent.mark), mapOf(1 to done)))
    }

    // 验收 A245: 每集播出就提醒, 不要求追平
    @Test
    fun `every episode mode notices a new episode even when earlier ones are unwatched`() {
        val progress = airing(count = 12, watched = 6, aired = 8)
        val notice = newEpisodeNoticeOf(1, progress, listOf(watchable(7), watchable(8)), tracked = setOf(1008, 1009), mark = null, everyEpisode = true)
        assertEquals(listOf(1008 to "8"), notice?.episodes)
        assertEquals(at(8), notice?.atMillis)
        // 对照: 追平才发的判法同一情况不发
        assertEquals(null, newEpisodeNoticeOf(1, progress, listOf(watchable(7), watchable(8)), tracked = emptySet(), mark = null))
    }

    // 验收 A246: 下一批播出了换成它, 时间是它的; 这一批看过了就没有
    @Test
    fun `every episode mode replaces the standing notice when the next batch airs and clears it once watched`() {
        val progress = airing(count = 12, watched = 6, aired = 9)
        val standing = NewEpisodeMark(listOf(1008), at(8))
        val replaced = newEpisodeNoticeOf(1, progress, listOf(watchable(8), watchable(9)), tracked = setOf(1009, 1010), mark = standing, everyEpisode = true)
        assertEquals(listOf(1009 to "9"), replaced?.episodes)
        assertEquals(at(9), replaced?.atMillis)
        // 同一批的那一条: 时间不变
        val same = newEpisodeNoticeOf(1, progress, listOf(watchable(9)), tracked = setOf(1009, 1010), mark = NewEpisodeMark(listOf(1009), at(9) - 1), everyEpisode = true)
        assertEquals(at(9) - 1, same?.atMillis)
        // 第 9 集看过了: 第 8 集没看也没有
        assertEquals(null, newEpisodeNoticeOf(1, progress, listOf(watchable(8), watchable(9, watched = true)), tracked = setOf(1009, 1010), mark = NewEpisodeMark(listOf(1009), at(9)), everyEpisode = true))
    }

    // 验收 A273: 重启后还没对过进度 (不交该盯的集)、下一批首发了还不能看时, 留着的那一条不消失、时间不变
    @Test
    fun `every episode mode keeps the standing notice until a newer episode can be watched`() {
        val progress = airing(count = 12, watched = 6, aired = 9)
        val standing = NewEpisodeMark(listOf(1008), at(8) + 1)
        for (tracked in listOf(emptySet(), setOf(1009, 1010))) {
            val kept = newEpisodeNoticeOf(1, progress, listOf(watchable(7), watchable(8)), tracked = tracked, mark = standing, everyEpisode = true)
            assertEquals(standing, kept?.mark)
        }
        // 看过了就没有; 没有留着的不发新的
        assertEquals(null, newEpisodeNoticeOf(1, progress, listOf(watchable(8, watched = true)), tracked = emptySet(), mark = standing, everyEpisode = true))
        assertEquals(null, newEpisodeNoticeOf(1, progress, listOf(watchable(8)), tracked = emptySet(), mark = null, everyEpisode = true))
    }

    // 验收 A247、A248: 隔了几批只发最晚那一批; 那一批别处先看过了不发
    @Test
    fun `every episode mode only tells the latest batch and skips one already watched`() {
        val progress = airing(count = 12, watched = 7, aired = 9)
        val late = newEpisodeNoticeOf(1, progress, listOf(watchable(8), watchable(9)), tracked = setOf(1009, 1010), mark = null, everyEpisode = true)
        assertEquals(listOf(1009 to "9"), late?.episodes)
        assertEquals(null, newEpisodeNoticeOf(1, progress, listOf(watchable(8), watchable(9, watched = true)), tracked = setOf(1009, 1010), mark = null, everyEpisode = true))
    }

    // 验收 A255: 最后一批播出时换成已完结通知, 没追平也是
    @Test
    fun `every episode mode still turns into the finished notice when the last episode airs`() {
        val progress = airing(count = 4, watched = 1, aired = 4)
        val notice = newEpisodeNoticeOf(1, progress, listOf(watchable(4)), tracked = setOf(1004), mark = null, finishedAtMillis = at(4), everyEpisode = true)!!
        assertEquals(true, notice.finished)
        assertEquals(listOf(1002 to "02", 1003 to "03", 1004 to "4"), notice.episodes)
    }
}

