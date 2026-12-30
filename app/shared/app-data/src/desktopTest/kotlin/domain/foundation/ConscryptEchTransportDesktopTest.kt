/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import me.him188.ani.app.data.models.preference.RepoHostedListCache
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 在电脑上走一遍加密直连 (conscrypt-openjdk), 要联网; 同 ConscryptEchTransportDeviceTest. 判据是 Cloudflare 的 `/cdn-cgi/trace`: 握手用上 ECH 时回 `sni=encrypted`,
 * 没用上 (比如 Conscrypt 没认到要求 ECH 的策略, 退回明文的域名) 时回 `sni=plaintext` —— 后者请求照样成功, 只看成功与否测不出来.
 */
class ConscryptEchTransportDesktopTest {
    private val scope = CoroutineScope(SupervisorJob())

    @AfterTest
    fun tearDown() = scope.cancel()

    private object MemoryCache : Settings<RepoHostedListCache> {
        override val flow = MutableStateFlow(RepoHostedListCache.Default)
        override suspend fun set(value: RepoHostedListCache) {
            flow.value = value
        }
    }

    private val dohClient = HttpClient(OkHttp)

    @AfterTest
    fun closeDohClient() = dohClient.close()

    /**
     * 地址用包里那份 (不拉远程清单). ECH 配置先经 DoH 拉一份当前的: 包里那份 Cloudflare 隔几个小时就轮换掉 (见 [BangumiEchConfig.BUNDLED]),
     * 拿它握手会被拒; 应用里是被拒后再拉, 用例里直接先拉.
     */
    private suspend fun transport(): ConscryptEchTransport {
        val config = BangumiEchConfig({ dohClient.asScopedHttpClient() }, scope)
        config.refresh()
        assertFalse(config.state().bundled, "没从 DoH 拉到 ECH 配置")
        return ConscryptEchTransport(
            config,
            lazy { BangumiEchAddressList(MemoryCache, RepoHostedListFile.endpoints(RepoFileUpdates(emptyList(), { error("not used in this test") }), scope)) },
        )
    }

    @Test
    fun `the handshake hides the bangumi host name`() = runBlocking {
        val transport = transport()
        val client = HttpClient(OkHttp) { transport.install(this) }
        val host = checkNotNull(BangumiRoute.Ech.hostFor("api.bgm.tv"))
        val trace = client.use { it.get("https://$host/cdn-cgi/trace").bodyAsText() }
        // 转过去时换回了真实域名, Cloudflare 才交给 bangumi
        assertTrue("h=api.bgm.tv" in trace, trace)
        assertTrue("sni=encrypted" in trace, trace)
    }

    @Test
    fun `the subdomains are served over http 2`() = runBlocking {
        val transport = transport()
        val client = HttpClient(OkHttp) { transport.install(this) }
        client.use {
            for (sub in listOf("api", "next", "lain")) {
                val host = checkNotNull(BangumiRoute.Ech.hostFor("$sub.bgm.tv"))
                val trace = it.get("https://$host/cdn-cgi/trace").bodyAsText()
                assertTrue("http=http/2" in trace, trace)
            }
        }
    }

    @Test
    fun `other hosts keep the system tls`() = runBlocking {
        val transport = transport()
        val client = HttpClient(OkHttp) { transport.install(this) }
        val trace = client.use { it.get("https://api.bgm.tv/cdn-cgi/trace").bodyAsText() }
        assertTrue("sni=plaintext" in trace, trace)
    }
}
