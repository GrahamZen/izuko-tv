/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.subscription.CollectionAsk
import me.him188.ani.app.domain.subscription.SubscriptionBindingAction
import me.him188.ani.app.ui.notice.TvCollectionAskAction.DISMISS
import me.him188.ani.app.ui.notice.TvCollectionAskAction.SUBSCRIBE
import me.him188.ani.app.ui.notice.TvCollectionAskAction.SUBSCRIBE_ALL
import me.him188.ani.app.ui.notice.TvCollectionAskAction.UNSUBSCRIBE
import me.him188.ani.app.ui.notice.TvCollectionAskAction.UNSUBSCRIBE_ALL
import me.him188.ani.app.ui.notice.TvSubscribeCollectionNotice
import me.him188.ani.app.ui.notice.tvCollectionAskPlanOf
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/** 收藏通知 (TvSubscribeCollectionAsk.kt、TvSubscribeCollectionNotice): 两侧列哪几部、标题、右栏几行与操作、弹窗按确定后要办的与不处理的. */
class TvSubscribeCollectionAskTest {
    private val subscribe = SubscriptionBindingAction.SUBSCRIBE
    private val unsubscribe = SubscriptionBindingAction.UNSUBSCRIBE

    private fun ask(action: SubscriptionBindingAction, atMillis: Long, name: String = "", type: UnifiedCollectionType = typeOf(action)) =
        CollectionAsk(type, action, atMillis, name, subscribedAtMillis = if (action == unsubscribe) 0 else null)

    private fun typeOf(action: SubscriptionBindingAction) =
        if (action == SubscriptionBindingAction.SUBSCRIBE) UnifiedCollectionType.DOING else UnifiedCollectionType.DROPPED

    /** 本地条目 [subjectId]; [hidden] = NSFW 而设置里隐藏 */
    private fun info(subjectId: Int, hidden: Boolean = false): SubjectCollectionInfo {
        val info = createTestSubjectCollection(subjectId, emptyList(), UnifiedCollectionType.DOING, if (hidden) NsfwMode.HIDE else NsfwMode.DISPLAY)
        return info.copy(subjectInfo = info.subjectInfo.copy(nsfw = hidden))
    }

    private fun item(subjectId: Int, action: SubscriptionBindingAction, atMillis: Long = subjectId.toLong(), state: UnifiedCollectionType = typeOf(action)) =
        TvSubscribeCollectionAskItem(subjectId, "t$subjectId", state, action, atMillis)

    @Test
    fun `the subscribe side lists works by the names the asks carry`() {
        val snapshot = TvSubscribeSnapshot(
            emptyMap(), testStatus(),
            asks = mapOf(1 to ask(subscribe, 10, "One"), 2 to ask(subscribe, 20)),
        )
        // 还没有名字的先不列
        assertEquals(listOf(TvSubscribeCollectionAskItem(1, "One", UnifiedCollectionType.DOING, subscribe, 10)), tvSubscribeCollectionAskItems(snapshot))
    }

    @Test
    fun `the unsubscribe side lists subscribed works that are not hidden`() {
        val snapshot = TvSubscribeSnapshot(
            mapOf(1 to testSubscription(subjectId = 1), 2 to testSubscription(subjectId = 2), 4 to testSubscription(subjectId = 4)),
            testStatus(),
            subjects = mapOf(
                1 to TvSubscribeSubject("Local One", null, info(1)),
                2 to TvSubscribeSubject("Two", null, info(2, hidden = true)),
                4 to TvSubscribeSubject("", null, null),
            ),
            asks = mapOf(
                1 to ask(unsubscribe, 10, "One"),
                2 to ask(unsubscribe, 20, "Two"),
                3 to ask(unsubscribe, 30, "Three"),
                4 to ask(unsubscribe, 40, "Four"),
            ),
        )
        // 1 照订阅的条目名; 2 是隐藏的 NSFW; 3 没订着; 4 条目名还没读到, 照记着的
        assertEquals(listOf(4 to "Four", 1 to "Local One"), tvSubscribeCollectionAskItems(snapshot).map { it.subjectId to it.title })
    }

    @Test
    fun `both sides are listed with the latest change first`() {
        val snapshot = TvSubscribeSnapshot(
            mapOf(2 to testSubscription(subjectId = 2)), testStatus(),
            subjects = mapOf(2 to TvSubscribeSubject("Two", null, info(2))),
            asks = mapOf(1 to ask(subscribe, 10, "One"), 2 to ask(unsubscribe, 30, "Two"), 3 to ask(subscribe, 20, "Three")),
        )
        assertEquals(listOf(2, 3, 1), tvSubscribeCollectionAskItems(snapshot).map { it.subjectId })
    }

    @Test
    fun `the title names the state only when every work shares it`() {
        val same = TvSubscribeCollectionNotice.noticesOf(listOf(item(1, subscribe, 10), item(2, subscribe, 30))).single()
        assertEquals(mapOf("count" to "2", "state" to "DOING"), same.args)
        assertEquals(30, same.atMillis)
        // 状态不一样 (两侧都有时也是): 不写状态
        val mixed = TvSubscribeCollectionNotice.noticesOf(listOf(item(1, subscribe), item(2, unsubscribe)))
        assertEquals(mapOf("count" to "2"), mixed.single().args)
        val wishAndDoing = TvSubscribeCollectionNotice.noticesOf(listOf(item(1, subscribe), item(2, subscribe, state = UnifiedCollectionType.WISH)))
        assertEquals(mapOf("count" to "2"), wishAndDoing.single().args)
        assertEquals(emptyList(), TvSubscribeCollectionNotice.noticesOf(emptyList()))
    }

    @Test
    fun `actions follow the sides in the notice and ignore comes last`() {
        assertEquals(listOf(SUBSCRIBE_ALL, SUBSCRIBE, DISMISS), tvCollectionAskPlanOf(listOf(item(1, subscribe))).actions)
        assertEquals(listOf(UNSUBSCRIBE, UNSUBSCRIBE_ALL, DISMISS), tvCollectionAskPlanOf(listOf(item(1, unsubscribe))).actions)
        assertEquals(
            // 两侧都有: 没有「订阅这 N 部作品」「取消这 N 部作品的订阅」(一排放不下), 全部订上、全部取消在两边的弹窗里
            listOf(SUBSCRIBE, UNSUBSCRIBE, DISMISS),
            tvCollectionAskPlanOf(listOf(item(1, unsubscribe), item(2, subscribe))).actions,
        )
        assertEquals(emptyList(), tvCollectionAskPlanOf(emptyList()).actions)
    }

    @Test
    fun `the two sides share the rows`() {
        fun rows(subscribing: Int, leaving: Int): Pair<Int, Int> {
            val items = (1..subscribing).map { item(it, subscribe) } + (1..leaving).map { item(100 + it, unsubscribe) }
            return tvCollectionAskPlanOf(items, maxRows = 8).let { it.subscribingRows to it.leavingRows }
        }
        assertEquals(3 to 3, rows(3, 3))
        assertEquals(6 to 2, rows(10, 2))
        assertEquals(2 to 6, rows(2, 10))
        assertEquals(4 to 4, rows(10, 10))
        assertEquals(8 to 0, rows(12, 0))
    }

    @Test
    fun `ignore covers every listed work including those past the rows`() {
        val items = (1..7).map { item(it, subscribe) } + (11..15).map { item(it, unsubscribe) }
        val plan = tvCollectionAskPlanOf(items, maxRows = 8)
        assertEquals((1..7).toList() + (11..15).toList(), plan.dismissing)
    }

    @Test
    fun `unticked works are dismissed and extra picks are only acted on`() {
        // 通知里列着 1、2、3; 弹窗里看得到 1、2、3 与另一部 9; 勾了 1 与 9
        assertEquals(TvCollectionAskOutcome(act = setOf(1, 9), dismissed = setOf(2, 3)), tvCollectionAskOutcome(listOf(1, 2, 3), setOf(1, 2, 3, 9), setOf(1, 9)))
        // 导入收藏的列表里没有 3: 用户没看到, 留在通知里
        assertEquals(setOf(2), tvCollectionAskOutcome(listOf(1, 2, 3), setOf(1, 2, 9), setOf(1, 9)).dismissed)
        // 全勾: 没有不处理的
        assertEquals(emptySet(), tvCollectionAskOutcome(listOf(1, 2), setOf(1, 2), setOf(1, 2)).dismissed)
    }
}
