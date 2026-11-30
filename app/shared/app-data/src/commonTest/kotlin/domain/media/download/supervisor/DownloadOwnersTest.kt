/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadOwnersTest {
    internal class MemoryStore : DownloadOwners.Store {
        var saved: DownloadOwnersState? = null
        override suspend fun read(): DownloadOwnersState? = saved
        override suspend fun write(state: DownloadOwnersState): Boolean {
            saved = state
            return true
        }
    }

    private val owner = DownloadOwner.Subscription(subjectId = 1, subscribedAtMillis = 100)
    private fun copy(episodeId: Int = 2, mediaId: String = "m", at: Long = 0) = OwnedCopy(owner, 1, episodeId, mediaId, at)
    private val day = KEEP_DAY

    @Test
    fun `owners are kept across a restart and unknown copies belong to others`() = runTest {
        val store = MemoryStore()
        DownloadOwners(store).recorded("c1", copy())
        val restarted = DownloadOwners(store)
        assertEquals(owner, restarted.ownerOf("c1"))
        assertEquals(DownloadOwner.Other, restarted.ownerOf("c2"))
    }

    @Test
    fun `gone copies are kept for thirty days and come back if they reappear`() = runTest {
        val owners = DownloadOwners(MemoryStore())
        owners.recorded("c1", copy())
        owners.reconcile(gone = setOf("c1"), now = 0)
        assertEquals(0L, owners.state.first().copies.getValue("c1").goneSinceMillis)
        // 又读得到了: 不算没了
        owners.reconcile(gone = emptySet(), now = day)
        assertEquals(null, owners.state.first().copies.getValue("c1").goneSinceMillis)

        owners.reconcile(gone = setOf("c1"), now = day)
        owners.reconcile(gone = setOf("c1"), now = day + DownloadOwners.KEEP_GONE.inWholeMilliseconds - 1)
        assertEquals(setOf("c1"), owners.state.first().copies.keys)
        owners.reconcile(gone = setOf("c1"), now = day + DownloadOwners.KEEP_GONE.inWholeMilliseconds)
        assertEquals(emptySet(), owners.state.first().copies.keys)
    }

    @Test
    fun `a new copy for the same episode replaces the gone ones and clears the failed attempts`() = runTest {
        val owners = DownloadOwners(MemoryStore())
        owners.recorded("old", copy(mediaId = "m1"))
        owners.recorded("other-episode", copy(episodeId = 3, mediaId = "m3"))
        owners.reconcile(gone = setOf("old", "other-episode"), now = 0)
        assertEquals(1, owners.failedAttempt(owner, 1, 2, "m2", now = 0))
        assertEquals(2, owners.failedAttempt(owner, 1, 2, "m2", now = 1))

        owners.recorded("new", copy(mediaId = "m2", at = 2))
        val state = owners.state.first()
        // 同一集没了的那条清掉, 别的集的照留
        assertEquals(setOf("other-episode", "new"), state.copies.keys)
        assertEquals(1, owners.failedAttempt(owner, 1, 2, "m2", now = 3))
    }

    @Test
    fun `an unreadable owners file counts as no owners and is written again`() = runTest {
        val directory = SystemPaths.createTempDirectory("download-owners-test")
        try {
            val file = directory.resolve(DownloadOwners.FILE_NAME)
            file.writeText("not json")
            val owners = DownloadOwners.inFile(file)
            assertEquals(DownloadOwner.Other, owners.ownerOf("c1"))
            owners.recorded("c1", copy())
            assertEquals(owner, DownloadOwners.inFile(file).ownerOf("c1"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `forgotten copies are cleared at once`() = runTest {
        val owners = DownloadOwners(MemoryStore())
        owners.recorded("c1", copy())
        owners.forget("c1")
        assertEquals(DownloadOwner.Other, owners.ownerOf("c1"))
    }

    private companion object {
        val KEEP_DAY = 24 * 60 * 60 * 1000L
    }
}
