/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import android.net.http.X509TrustManagerExtensions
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
    /** 随包带了各 ABI 的原生库 (arm64 / v7a / x86 / x86_64). */
    actual val bundled: Boolean get() = true

    actual fun socketFactory(trustManager: X509TrustManager): SSLSocketFactory {
        check(Conscrypt.isAvailable()) { "Conscrypt native library is unavailable" }
        return SSLContext.getInstance("TLS", Conscrypt.newProvider())
            .apply { init(null, arrayOf(EchRequiredTrustManager(trustManager)), null) }
            .socketFactory
    }

    actual fun setEchConfigList(socket: SSLSocket, config: ByteArray) {
        Conscrypt.setEchConfigList(socket, config)
    }

    /** 安卓上 OkHttp 认得 Conscrypt 的套接字, 自己经 Conscrypt 设 ALPN, 这里不用设. */
    actual fun setApplicationProtocols(socket: SSLSocket, protocols: Array<String>) = Unit
}

/**
 * 让 Conscrypt 对这条连接**要求** ECH. Conscrypt 用不用 ECH 看信任管理器上的 `getNetworkSecurityPolicy()` (按方法名反射找),
 * 找不到时用的默认策略对所有域名都是「未知」= 不用 —— 光给 socket 设 ECH 配置不起作用.
 *
 * **只实现 [X509TrustManager], 不继承 `X509ExtendedTrustManager`**: Conscrypt 的套接字会把后者包一层 (把引擎版的校验回调转成套接字版),
 * 包过的那层上没有 `getNetworkSecurityPolicy()`, 策略就丢了, ECH 也就不发. 普通的 X509TrustManager 它原样用, 校验证书时按签名找
 * `checkServerTrusted(证书链, 认证类型, 主机名)` 调 (duck typing), 这里交给系统的 [X509TrustManagerExtensions] 按真实域名校验,
 * 与系统 TLS 一样走应用的网络安全配置.
 */
class EchRequiredTrustManager(private val delegate: X509TrustManager) : X509TrustManager {
    private val extensions = X509TrustManagerExtensions(delegate)

    /** 由 Conscrypt 反射调用; release 包的混淆规则里保留了它. */
    fun getNetworkSecurityPolicy(): NetworkSecurityPolicy = RequireEchPolicy

    /** 由 Conscrypt 按签名反射调用 (见类说明); release 包的混淆规则里保留了它. */
    fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, host: String) {
        extensions.checkServerTrusted(chain, authType, host)
    }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
        delegate.checkClientTrusted(chain, authType)

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) =
        delegate.checkServerTrusted(chain, authType)

    override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers

    private object RequireEchPolicy : NetworkSecurityPolicy {
        override fun isCertificateTransparencyVerificationRequired(hostname: String): Boolean = false
        override fun getCertificateTransparencyVerificationReason(hostname: String): CertificateTransparencyVerificationReason =
            CertificateTransparencyVerificationReason.UNKNOWN

        override fun getDomainEncryptionMode(hostname: String): DomainEncryptionMode = DomainEncryptionMode.REQUIRED
    }
}
