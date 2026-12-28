/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 一方没登录时用另一方的账号帮忙登录: 手机 ([TvSyncLogins]) 与对面 ([TvSyncLoginResponder]) 直接对着跑, 请求照样经 JSON */
class TvSyncLoginTest {
    /** 一台设备上的登录; 生成的令牌写成「给谁的」 */
    private class Device(var status: TvLoginStatus, val name: String, var account: String = "", var canGive: Boolean = true, var canTake: Boolean = true) :
        TvSyncLoginAccount {
        var works = true
        var token: String? = null

        override suspend fun side() = TvLoginSide(status, account, "Izuko TV · $name", canGive, canTake)
        override suspend fun issue(tokenName: String): String? = "$account for $tokenName".takeIf { works }
        override suspend fun signIn(token: String): Boolean {
            if (!works) return false
            this.token = token
            status = TvLoginStatus.SIGNED_IN
            account = token.substringBefore(" for ")
            return true
        }
    }

    private val signedIn get() = Device(TvLoginStatus.SIGNED_IN, "A", "Tester")
    private val signedOut get() = Device(TvLoginStatus.SIGNED_OUT, "B")

    private class Pair(val phone: Device, val tv: Device) {
        val responder = TvSyncLoginResponder { tv }
        var reachable = true
        val logins = TvSyncLogins({ phone }, { root, json, _ -> if (reachable && root == "tv") responder.answer(json).toString() else null })

        suspend fun offer(): TvLoginOffer? {
            logins.check("tv")
            return logins.offers.value["tv"]
        }
    }

    @Test
    fun `the account on the phone signs the TV in with a token of its own`() = runTest {
        val pair = Pair(signedIn, signedOut)
        val offer = pair.offer()
        assertEquals(TvLoginOffer("tv", toPeer = true, "Tester"), offer)
        assertTrue(pair.logins.signIn(listOf(offer!!)))
        assertEquals("Tester for Izuko TV · B", pair.tv.token)
        assertNull(pair.phone.token)
        assertNull(pair.logins.progress.value)
        assertTrue(pair.logins.offers.value.isEmpty())
    }

    @Test
    fun `the account on the TV signs the phone in right away`() = runTest {
        val pair = Pair(signedOut, signedIn)
        val offer = pair.offer()
        assertEquals(TvLoginOffer("tv", toPeer = false, "Tester"), offer)
        assertTrue(pair.logins.signIn(listOf(offer!!)))
        assertEquals("Tester for Izuko TV · B", pair.phone.token)
        assertNull(pair.tv.token)
        assertNull(pair.logins.progress.value)
        assertTrue(pair.logins.offers.value.isEmpty())
    }

    @Test
    fun `a TV that is no longer signed in gives nothing away`() = runTest {
        val pair = Pair(signedOut, signedIn)
        val offer = pair.offer()!!
        pair.tv.status = TvLoginStatus.SIGNED_OUT
        assertFalse(pair.logins.signIn(listOf(offer)))
        assertNull(pair.phone.token)
        assertEquals(TvLoginProgress.FAILED, pair.logins.progress.value)
    }

    @Test
    fun `nothing is offered when it cannot work`() = runTest {
        suspend fun offer(phone: Device, tv: Device, reachable: Boolean = true) = Pair(phone, tv).also { it.reachable = reachable }.offer()
        assertNull(offer(signedIn, signedIn))
        assertNull(offer(signedOut, signedOut))
        assertNull(offer(Device(TvLoginStatus.LOCAL, "A"), signedOut))
        assertNull(offer(signedIn, Device(TvLoginStatus.LOCAL, "B")))
        // 只有社区镜像: 生成不了, 或收下也用不了
        assertNull(offer(signedIn.apply { canGive = false }, signedOut))
        assertNull(offer(signedIn, signedOut.apply { canTake = false }))
        assertNull(offer(signedOut, signedIn.apply { canGive = false }))
        // 连不上
        assertNull(offer(signedIn, signedOut, reachable = false))
        // 那台删掉了
        val removed = Pair(signedIn, signedOut)
        assertEquals("tv", removed.offer()?.root)
        removed.logins.keepOnly(setOf("another"))
        assertTrue(removed.logins.offers.value.isEmpty())
    }

    @Test
    fun `a token that cannot be made or used is a failure`() = runTest {
        val noToken = Pair(signedIn.apply { works = false }, signedOut)
        assertFalse(noToken.logins.signIn(listOf(TvLoginOffer("tv", toPeer = true, "Tester"))))
        assertEquals(TvLoginProgress.FAILED, noToken.logins.progress.value)
        noToken.logins.clearFailure()
        assertNull(noToken.logins.progress.value)

        val noTokenThere = Pair(signedOut, signedIn.apply { works = false })
        assertFalse(noTokenThere.logins.signIn(listOf(TvLoginOffer("tv", toPeer = false, "Tester"))))
        assertEquals(TvLoginProgress.FAILED, noTokenThere.logins.progress.value)

        val refused = Pair(signedIn, signedOut.apply { works = false })
        assertFalse(refused.logins.signIn(listOf(TvLoginOffer("tv", toPeer = true, "Tester"))))
        assertEquals(TvLoginProgress.FAILED, refused.logins.progress.value)
    }

    @Test
    fun `a TV that signed in by itself in the meantime keeps its login`() = runTest {
        val pair = Pair(signedIn, signedOut)
        val offer = pair.offer()!!
        pair.tv.status = TvLoginStatus.SIGNED_IN
        assertTrue(pair.logins.signIn(listOf(offer)))
        assertNull(pair.tv.token)
    }

    @Test
    fun `the row names one TV for this device or every TV that needs it`() {
        val a = TvLoginOffer("a", toPeer = false, "Tester")
        val b = TvLoginOffer("b", toPeer = false, "Other")
        assertEquals(listOf(b), tvLoginOffersToShow(mapOf("a" to a, "b" to b), target = "b"))
        assertEquals(listOf(a), tvLoginOffersToShow(mapOf("a" to a, "b" to b), target = null))
        val out = listOf(a.copy(toPeer = true), b.copy(toPeer = true))
        assertEquals(out, tvLoginOffersToShow(out.associateBy { it.root }, target = "b"))
        assertTrue(tvLoginOffersToShow(emptyMap(), target = "b").isEmpty())
    }
}
