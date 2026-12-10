/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import io.ktor.client.plugins.ResponseException

/**
 * 建任务时视频地址那边明确拒绝的几种 (见 [HttpDownloader.creationRejectionOf]): 原样再请求一次结果不变. 网络断、超时、5xx、解析不出播放列表不在这里.
 * 只在内存里用, 不进持久化的下载状态.
 */
enum class DownloadRejection {
    /** 403, 回的页面写明拒绝这个地区 (资源站的服务器按地区屏蔽) */
    REGION_DENIED,

    /** 401, 或没写明原因的 403 */
    FORBIDDEN,

    /** 404 / 410: 链接已失效 */
    NOT_FOUND,

    /** TLS 证书不受这台设备信任 (系统证书库里没有它的根证书) */
    CERTIFICATE_UNTRUSTED,
}

/** 建分段时抛的 [e] 是哪一种明确的拒绝; 不是为 null */
internal fun rejectionOf(e: Throwable): DownloadRejection? {
    val chain = generateSequence(e) { it.cause }.take(MAX_CAUSES).toList()
    val response = chain.firstNotNullOfOrNull { it as? ResponseException }
    if (response != null) {
        return when (response.response.status.value) {
            401 -> DownloadRejection.FORBIDDEN
            // ClientRequestException 的消息里带着回的页面
            403 -> if (chain.any { it.message.orEmpty().contains(REGION_DENIED_TEXT, ignoreCase = true) }) DownloadRejection.REGION_DENIED
            else DownloadRejection.FORBIDDEN

            404, 410 -> DownloadRejection.NOT_FOUND
            else -> null
        }
    }
    return if (chain.any { it.isUntrustedCertificate() }) DownloadRejection.CERTIFICATE_UNTRUSTED else null
}

/** 证书链验不过 (Android: Trust anchor for certification path not found; JVM: unable to find valid certification path) */
private fun Throwable.isUntrustedCertificate(): Boolean {
    val name = this::class.simpleName.orEmpty()
    val text = message.orEmpty()
    return name == "CertPathValidatorException" || UNTRUSTED_CERTIFICATE_TEXTS.any { it in text }
}

/** 资源站按地区屏蔽时回的页面里那句 */
private const val REGION_DENIED_TEXT = "region has been denied"

private val UNTRUSTED_CERTIFICATE_TEXTS = listOf(
    "CertPathValidatorException",
    "Trust anchor for certification path not found",
    "unable to find valid certification path",
)

private const val MAX_CAUSES = 8
