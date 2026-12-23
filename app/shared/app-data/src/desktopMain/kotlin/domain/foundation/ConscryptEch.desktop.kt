/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import org.conscrypt.Conscrypt
import org.conscrypt.DomainEncryptionMode
import org.conscrypt.NetworkSecurityPolicy
import org.conscrypt.metrics.CertificateTransparencyVerificationReason
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

internal actual object ConscryptEch {
    /**
     * conscrypt-openjdk-uber 带了 Windows x64、macOS (x64 / arm64)、Linux (x64 / arm64) 的原生库, 没有 Windows ARM64 的:
     * 那里加密直连不可用 (设置里不列, 调度不选它).
     */
    actual val bundled: Boolean = run {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val arch = System.getProperty("os.arch").orEmpty().lowercase()
        val x64 = arch == "amd64" || arch == "x86_64"
        val arm64 = arch == "aarch64" || arch == "arm64"
        when {
            os.startsWith("windows") -> x64
            os.startsWith("mac") || os.startsWith("linux") -> x64 || arm64
            else -> false
        }
    }

    actual fun socketFactory(trustManager: X509TrustManager): SSLSocketFactory {
        check(Conscrypt.isAvailable()) { "Conscrypt native library is unavailable" }
        return SSLContext.getInstance("TLS", Conscrypt.newProvider())
            .apply { init(null, arrayOf(EchRequiredTrustManager(trustManager)), null) }
            .socketFactory
    }

    actual fun setEchConfigList(socket: SSLSocket, config: ByteArray) {
        Conscrypt.setEchConfigList(socket, config)
    }

    /**
     * OkHttp 在 JDK 上经 `SSLParameters.applicationProtocols` 设 ALPN, Conscrypt 在这里给的套接字 (`Java8EngineSocket`) 不接这一项:
     * 设了读回来是空的, 握手不谈 ALPN. 经 Conscrypt 自己的接口先设好; OkHttp 之后那一步不会清掉, 握手后它照常读出谈成的协议.
     */
    actual fun setApplicationProtocols(socket: SSLSocket, protocols: Array<String>) {
        Conscrypt.setApplicationProtocols(socket, protocols)
    }
}

/**
 * 让 Conscrypt 对这条连接**要求** ECH: Conscrypt 用不用 ECH 看信任管理器上的 `getNetworkSecurityPolicy()` (按方法名反射找),
 * 找不到时对所有域名都不用.
 *
 * **只实现 [X509TrustManager], 不继承 `X509ExtendedTrustManager`**: Conscrypt 会把后者包一层, 包过的那层上没有 `getNetworkSecurityPolicy()`,
 * ECH 就不发. 证书链交给 JDK 默认的信任管理器校验; 域名由 OkHttp 在握手后按真实域名校验 (它对每条 TLS 连接都校验).
 *
 * TLS 1.3 握手里 Conscrypt 传的认证类型是 `GENERIC`, JDK 的信任管理器不认 (报 `Unknown authType`); JDK 自己的 TLS 1.3 传 `UNKNOWN`,
 * 按它校验 (要求证书可用于数字签名), 所以交给 JDK 前换成 `UNKNOWN`. TLS 1.2 的认证类型两边一样, 原样交.
 */
class EchRequiredTrustManager(private val delegate: X509TrustManager) : X509TrustManager {
    /** 由 Conscrypt 反射调用; 混淆规则里保留了它. */
    fun getNetworkSecurityPolicy(): NetworkSecurityPolicy = RequireEchPolicy

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
        delegate.checkClientTrusted(chain, jdkAuthType(authType))

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) =
        delegate.checkServerTrusted(chain, jdkAuthType(authType))

    private fun jdkAuthType(authType: String): String = if (authType == "GENERIC") "UNKNOWN" else authType

    override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers

    private object RequireEchPolicy : NetworkSecurityPolicy {
        override fun isCertificateTransparencyVerificationRequired(hostname: String): Boolean = false
        override fun getCertificateTransparencyVerificationReason(hostname: String): CertificateTransparencyVerificationReason =
            CertificateTransparencyVerificationReason.UNKNOWN

        override fun getDomainEncryptionMode(hostname: String): DomainEncryptionMode = DomainEncryptionMode.REQUIRED
    }
}
