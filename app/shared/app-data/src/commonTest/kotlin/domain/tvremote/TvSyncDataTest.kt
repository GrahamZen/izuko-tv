/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.domain.subscription.SyncedSubscription
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvSyncDataTest {
    @Test
    fun `downloading subjects are the subscribed ones with automatic downloads on`() {
        val tv = SyncedSubscriptions(
            subjects = listOf(
                SyncedSubscription(1, atMillis = 10, downloading = true),
                SyncedSubscription(2, atMillis = 10),
                SyncedSubscription(3, atMillis = 10, subscribed = false, downloading = true),
            ),
        )
        assertEquals(setOf(1), tv.downloadingSubjects())
    }

    @Test
    fun `response of a tv that does not sync subscriptions has none`() {
        val response = TvSyncJson.decodeFromString(TvSyncResponse.serializer(), """{"ok":true,"cursor":5,"history":[]}""")
        assertNull(response.subscriptions)
    }

    private fun record(episode: Int, subject: Int = 1, updated: Long = 0, deleted: Long? = null, position: Long = 1000) =
        EpisodeHistory(episodeId = episode, positionMillis = position, subjectId = subject, updatedAtMillis = updated, deletedAtMillis = deleted)

    private fun bangumi(id: Int?) = TvSyncIdentity(local = false, bangumiId = id, profileId = 1)
    private fun local(name: String, profile: Int = 1) = TvSyncIdentity(local = true, name = name, profileId = profile)

    @Test
    fun `same bangumi account matches`() {
        assertNull(tvSyncMismatch(bangumi(42), bangumi(42)))
    }

    @Test
    fun `different bangumi account or local user on tv does not match`() {
        assertEquals(TvSyncMismatch.MISMATCH, tvSyncMismatch(bangumi(42), bangumi(7)))
        assertEquals(TvSyncMismatch.MISMATCH, tvSyncMismatch(bangumi(42), local("Ann")))
        assertEquals(TvSyncMismatch.MISMATCH, tvSyncMismatch(local("Ann"), bangumi(42)))
    }

    @Test
    fun `signed out tv user is reported as such for bangumi phone user`() {
        assertEquals(TvSyncMismatch.TV_SIGNED_OUT, tvSyncMismatch(bangumi(42), null))
        assertEquals(TvSyncMismatch.MISMATCH, tvSyncMismatch(local("Ann"), null))
    }

    @Test
    fun `local users match by trimmed name and by profile id when both unnamed`() {
        assertNull(tvSyncMismatch(local("Ann"), local(" Ann ", profile = 3)))
        assertEquals(TvSyncMismatch.MISMATCH, tvSyncMismatch(local("Ann"), local("Bob")))
        assertNull(tvSyncMismatch(local("", profile = 2), local("", profile = 2)))
        assertEquals(TvSyncMismatch.MISMATCH, tvSyncMismatch(local("", profile = 2), local("", profile = 1)))
        assertEquals(TvSyncMismatch.MISMATCH, tvSyncMismatch(local("Ann"), local("")))
    }

    @Test
    fun `history takes records missing locally or with a later version`() {
        val local = listOf(record(1, updated = 100), record(2, updated = 300), record(3, updated = 200))
        val incoming = listOf(record(1, updated = 150), record(2, updated = 250), record(3, updated = 200, position = 9), record(4, updated = 50))
        assertEquals(listOf(1, 4), newerHistory(local, incoming).map { it.episodeId })
    }

    @Test
    fun `history deletion wins when it is later than the local update`() {
        val local = listOf(record(1, updated = 100))
        val newer = newerHistory(local, listOf(record(1, updated = 100, deleted = 200)))
        assertEquals(listOf(200L), newer.map { it.deletedAtMillis })
        assertTrue(newerHistory(local, listOf(record(1, updated = 50, deleted = 90))).isEmpty())
    }

    @Test
    fun `history keeps the latest of duplicated incoming records`() {
        val newer = newerHistory(emptyList(), listOf(record(1, updated = 10), record(1, updated = 30), record(1, updated = 20)))
        assertEquals(listOf(30L), newer.map { it.updatedAtMillis })
    }

    @Test
    fun `collections replace the whole subject when the incoming one is later`() {
        val mine = TvSyncCollection(1, UnifiedCollectionType.DOING, lastUpdated = 100, episodes = mapOf(10 to UnifiedCollectionType.DONE))
        val theirs = TvSyncCollection(1, UnifiedCollectionType.DONE, lastUpdated = 200, score = 8)
        val older = TvSyncCollection(1, UnifiedCollectionType.WISH, lastUpdated = 50)
        val tie = TvSyncCollection(1, UnifiedCollectionType.DROPPED, lastUpdated = 100)
        val unseen = TvSyncCollection(2, UnifiedCollectionType.WISH, lastUpdated = 1)
        assertEquals(listOf(theirs), newerCollections(listOf(mine), listOf(theirs)))
        assertTrue(newerCollections(listOf(mine), listOf(older, tie)).isEmpty())
        assertEquals(listOf(unseen), newerCollections(listOf(mine), listOf(unseen)))
    }

    @Test
    fun `subject counts as deleted only when the merge left all its records deleted`() {
        val applied = listOf(record(1, subject = 5, updated = 10, deleted = 300), record(3, subject = 6, updated = 10, deleted = 400))
        val after = listOf(
            record(1, subject = 5, updated = 10, deleted = 300),
            record(2, subject = 5, updated = 20, deleted = 250),
            record(3, subject = 6, updated = 10, deleted = 400),
            record(4, subject = 6, updated = 500),
            record(7, subject = 8, updated = 1, deleted = 2),
        )
        assertEquals(mapOf(5 to 300L), subjectsDeletedBySync(applied, after))
        assertTrue(subjectsDeletedBySync(listOf(record(4, subject = 6, updated = 500)), after).isEmpty())
    }

    @Test
    fun `request survives a json round trip`() {
        val request = TvSyncRequest(
            identity = local("Ann", profile = 2),
            history = listOf(record(1, updated = 10, deleted = 20)),
            collections = listOf(TvSyncCollection(1, UnifiedCollectionType.DONE, 5, tags = listOf("a"), episodes = mapOf(3 to UnifiedCollectionType.DONE))),
        )
        val text = TvSyncJson.encodeToString(TvSyncRequest.serializer(), request)
        assertEquals(request, TvSyncJson.decodeFromString(TvSyncRequest.serializer(), text))
    }

    @Test
    fun `changed since takes own updates and records merged in after the cursor`() {
        val records = listOf(
            record(1, updated = 100),
            record(2, updated = 300),
            record(3, updated = 50),
            record(4, updated = 60, deleted = 400),
        )
        // 3 was merged in from another device at 250 (its own time 50 is older than the cursor)
        assertEquals(listOf(2, 3, 4), changedSince(records, mergedAt = mapOf(3 to 250L, 1 to 150L), since = 200).map { it.episodeId })
    }

    @Test
    fun `response with cursor survives a json round trip`() {
        val response = TvSyncResponse(ok = true, history = listOf(record(9, updated = 1)), cursor = 1234, tvProfileId = 2, marker = 99, received = 1)
        val text = TvSyncJson.encodeToString(TvSyncResponse.serializer(), response)
        assertEquals(response, TvSyncJson.decodeFromString(TvSyncResponse.serializer(), text))
    }
}
