package me.him188.ani.app.domain.subscription.coordinator

import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequest
import me.him188.ani.app.domain.media.download.supervisor.RequestStatus
import me.him188.ani.app.domain.subscription.rules.DeadMedia
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.SUBJECT
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.SameRelease
import me.him188.ani.app.domain.subscription.rules.lineKeyOf
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** J6.7 这台设备上被视频服务器拒了的在线线路: 应用挑的不再拿它试, 隔一天只放一集去试, 动起来了清掉 */
class DeniedLinesTest {
    private val key = "web::线路二"

    private fun online(line: String, episode: Int, kind: MediaSourceKind = MediaSourceKind.WEB): Media = createTestDefaultMedia(
        mediaId = "web.$line-$episode",
        mediaSourceId = "web",
        originalUrl = "https://example.com/web/$line/$episode",
        download = ResourceLocation.HttpStreamingFile("https://example.com/web/$line/$episode.m3u8"),
        originalTitle = "孤独摇滚 第${episode}集",
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = line),
        episodeRange = EpisodeRange.single(EpisodeSort(episode)),
        location = MediaSourceLocation.Online,
        kind = kind,
    )

    @Test
    fun `J6_7 only region denied and forbidden are about the line`() {
        assertTrue(DeniedLines.deniable(FailWhy.REGION_DENIED))
        assertTrue(DeniedLines.deniable(FailWhy.FORBIDDEN))
        assertFalse(DeniedLines.deniable(FailWhy.LINK_GONE))
        assertFalse(DeniedLines.deniable(FailWhy.FAILED))
        assertFalse(DeniedLines.deniable(FailWhy.NO_INFO))
    }

    @Test
    fun `J6_7 the picks leave out what is on a denied line and nothing else`() {
        val results = listOf(online("线路一", 2), online("线路二", 2), online("线路二", 3), online("线路二", 2, kind = MediaSourceKind.BitTorrent))
        assertEquals(key, lineKeyOf(results[1]))
        assertNull(lineKeyOf(results[3]))
        assertEquals(setOf("web.线路二-2", "web.线路二-3"), SameRelease.excludedMedia(DeadMedia(emptySet(), lines = setOf(key)), results.take(3)))
        assertEquals(emptySet(), SameRelease.excludedMedia(DeadMedia(emptySet(), lines = setOf(key)), results.drop(3)))
    }

    private fun request(episode: Int, line: String = "线路二", submittedAt: Long = now - hour, cacheId: String? = null, subject: Int = SUBJECT) = RequestStatus(
        request = DownloadRequest(DownloadOwner.Subscription(subject, 0), subject, id(episode), online(line, episode)),
        generation = submittedAt,
        cacheId = cacheId,
        attempts = 0,
        lastFailure = null,
        hold = null,
        copyGone = false,
        submittedAtMillis = submittedAt,
    )

    @Test
    fun `J6_7 a denied line waits a day and then only the episode trying it may download on it`() {
        val lines = DeniedLines.denied(emptyMap(), key, FailWhy.REGION_DENIED, now)
        assertEquals(setOf(key), DeniedLines.blockedFor(lines, emptyMap(), SUBJECT, id(2), now + hour))
        // 到了再试时刻、没有哪一集在试: 谁都能挑
        val due = now + day
        assertEquals(emptySet(), DeniedLines.blockedFor(lines, emptyMap(), SUBJECT, id(2), due))
        // 第 2 集的请求交给了下载那边 (在试): 只有它能下, 别的作品、别的集挡着
        val tries = DeniedLines.tries(lines, listOf(request(2, submittedAt = due)), emptyList(), due)
        assertEquals(mapOf(key to setOf(LineTry(SUBJECT, id(2)))), tries)
        assertEquals(emptySet(), DeniedLines.blockedFor(lines, tries, SUBJECT, id(2), due))
        assertEquals(setOf(key), DeniedLines.blockedFor(lines, tries, SUBJECT, id(3), due))
        assertEquals(setOf(key), DeniedLines.blockedFor(lines, tries, SUBJECT + 1, id(2), due))
    }

    @Test
    fun `J6_7 denied again waits another day from then and keeps when it began`() {
        val first = DeniedLines.denied(emptyMap(), key, FailWhy.REGION_DENIED, now)
        val again = DeniedLines.denied(first, key, FailWhy.FORBIDDEN, now + day + hour)
        assertEquals(now, again.getValue(key).sinceMillis)
        assertEquals(now + 2 * day + hour, again.getValue(key).retryAtMillis)
        assertEquals(FailWhy.FORBIDDEN, again.getValue(key).why)
    }

    @Test
    fun `J6_7 a try is only a request still handed over and one queued for a day without bytes no longer blocks`() {
        val lines = mapOf(key to DeniedLine(FailWhy.REGION_DENIED, now - 2 * day, now - hour))
        // 请求撤了 (取消、关下载、不订了、换了别的): 下载那边没有它, 就没有在试的
        assertEquals(emptyMap(), DeniedLines.tries(lines, emptyList(), emptyList(), now))
        // 别的线路上的、不是在线的不算
        assertEquals(emptyMap(), DeniedLines.tries(lines, listOf(request(2, line = "线路一")), emptyList(), now))
        // 交过去一天还排着、没建出来: 不再算在试
        assertEquals(emptyMap(), DeniedLines.tries(lines, listOf(request(2, submittedAt = now - day)), emptyList(), now))
        // 建出来了、下到了字节的照算 (同一轮就会因为能下把线路清掉)
        val moving = copy("c2", mediaId = "web.线路二-2").copy(progress = 0.1f)
        assertEquals(setOf(LineTry(SUBJECT, id(2))), DeniedLines.tries(lines, listOf(request(2, submittedAt = now - day, cacheId = "c2")), listOf(moving), now)[key])
    }

    @Test
    fun `J6_7 a copy that moves on a denied line clears the line`() {
        val lines = mapOf(key to DeniedLine(FailWhy.REGION_DENIED, now - 2 * day, now - hour))
        val requests = listOf(request(2, cacheId = "c2"))
        assertEquals(lines, DeniedLines.working(lines, requests, listOf(copy("c2", mediaId = "web.线路二-2").copy(progress = 0f))))
        assertEquals(emptyMap(), DeniedLines.working(lines, requests, listOf(copy("c2", mediaId = "web.线路二-2").copy(progress = 0.1f))))
        // 下载列表还没读出来: 不动
        assertEquals(lines, DeniedLines.working(lines, requests, null))
    }
}
