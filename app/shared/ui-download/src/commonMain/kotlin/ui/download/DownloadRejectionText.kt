/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.download

import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.download_rejection_certificate_untrusted
import me.him188.ani.app.ui.lang.download_rejection_forbidden
import me.him188.ani.app.ui.lang.download_rejection_not_found
import me.him188.ani.app.ui.lang.download_rejection_region_denied
import me.him188.ani.utils.httpdownloader.DownloadRejection
import org.jetbrains.compose.resources.StringResource

/** 建下载时视频地址那边明确拒绝的原因 ([rejection]) 写给用户的那句 */
fun rejectionText(rejection: DownloadRejection): StringResource = when (rejection) {
    DownloadRejection.REGION_DENIED -> Lang.download_rejection_region_denied
    DownloadRejection.FORBIDDEN -> Lang.download_rejection_forbidden
    DownloadRejection.NOT_FOUND -> Lang.download_rejection_not_found
    DownloadRejection.CERTIFICATE_UNTRUSTED -> Lang.download_rejection_certificate_untrusted
}
