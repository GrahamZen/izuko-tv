/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.subscription.SubscriptionOrigin.User
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubscriptionBorrowedLineagesTest {
    private val files = TestRecordFiles()
    private val lineage = TorrentLineage("bt", null, "group", "1080P", listOf("CHS"))

    @Test
    fun `a subscribed work lends the version in use and others lend nothing`() = runTest {
        val store = files.store { 0L }
        val facts = SubscriptionAiring(local = { ids -> ids.associateWith { AiringState.AIRING } }, series = { null }, clock = { 0L })
        val commands = SubscriptionCommands(store, facts, airedFacts = { AiredFacts(emptyList(), emptySet()) }, supervisor = TestDownloads(this).supervisor)
        val borrowed = SubscriptionBorrowedLineages(SubscriptionReads(store, clock = { 0L }))

        commands.subscribe(1, User)
        assertNull(borrowed.lineageOf(1), "版本还没定")
        commands.setVersion(1, VersionChoice.Pinned(lineage, "group 1080P"), User)
        assertEquals(lineage, borrowed.lineageOf(1))
        assertNull(borrowed.lineageOf(2), "没订阅的不借")

        commands.updateSettings { it.copy(enabled = false) }
        assertNull(borrowed.lineageOf(1), "订阅关着时不借")
    }
}
