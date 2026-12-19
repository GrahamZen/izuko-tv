/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.ui.download.rejectionText
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.tv_notice_subscribe_fail_no_info_hint
import me.him188.ani.app.ui.lang.tv_notice_subscribe_fail_stuck_hint
import me.him188.ani.app.ui.lang.tv_subscribe_fail_failed
import me.him188.ani.app.ui.lang.tv_subscribe_fail_release_gone
import me.him188.ani.app.ui.lang.tv_subscribe_fail_no_file
import me.him188.ani.app.ui.lang.tv_subscribe_fail_no_info
import me.him188.ani.app.ui.lang.tv_subscribe_fail_not_on_version
import me.him188.ani.app.ui.lang.tv_subscribe_fail_stuck_bt
import me.him188.ani.app.ui.lang.tv_subscribe_fail_stuck_other
import me.him188.ani.utils.httpdownloader.DownloadRejection

/**
 * 一集下不成的原因 (产品设计 §11 N3): 「出了问题」通知右栏这一集那一句与订阅详情这一集那一行 (「出了问题 · 原因」) 写同一句原因,
 * 通知里拿不到种子信息、BT 没进度的后面再接半句可能的缘故 ([tvFailReasonNoticeLine]).
 * 照调度记的 [FailWhy] 分: 拿不到种子信息 [NoInfo]、好一阵没进度 [Stalled]、种子里没有这一集 [NoFile]、你要的旧集当前版本没有 [NotOnVersion]、视频地址那边明确拒绝 [Rejected]、你挑的资源取不回来 [ReleaseGone]、别的 [Failed].
 */
internal sealed interface TvFailReason {
    /** 30 分钟内拿不到种子信息 */
    data object NoInfo : TvFailReason

    /** 没进度: 订阅的 BT 照判的那一刻的「BT 下载停滞时限」写几小时 [hours]; 网盘、在线照它们自己的 30 分钟 ([hours] 为 null) */
    data class Stalled(val hours: Int?) : TvFailReason

    /** BT 种子里没有这一集的文件 (没写集数的整包, 视频比正片集数少) */
    data object NoFile : TvFailReason

    /** 你要的旧集当前版本没有, 别的版本有而不满足偏好 (不替你挑): 写「当前版本没有本集」 */
    data object NotOnVersion : TvFailReason

    /** 建下载时视频地址那边明确拒绝 (地区、拒绝访问、链接失效、证书不受信任; 换了新地址还被拒): 照 [rejection] 写那一句 ([rejectionText]) */
    data class Rejected(val rejection: DownloadRejection) : TvFailReason

    /** 你挑的那条资源 (重启后) 取不回来: 源停用、删掉了, 或连着几次没取成 (产品设计 7.1b): 写「所选资源已无法获取」 */
    data object ReleaseGone : TvFailReason

    /** 别的 (建不成的、下到一半出错的, 分不出来: 写「下载出错」) */
    data object Failed : TvFailReason
}

/**
 * 这一集是哪一种原因: 调度记的 [why] (没记的算 [TvFailReason.Failed]); 没进度的照判的时限 [stalledAfterHours],
 * 没带时限的 BT ([bt]: 升级前的记录、那份不是订阅建的) 照 [TV_SUBSCRIBE_BT_STALL_HOURS_FALLBACK].
 */
internal fun tvSubscribeFailReason(why: FailWhy?, stalledAfterHours: Int?, bt: Boolean): TvFailReason = when (why) {
    FailWhy.NO_INFO -> TvFailReason.NoInfo
    FailWhy.STUCK -> TvFailReason.Stalled(stalledAfterHours ?: TV_SUBSCRIBE_BT_STALL_HOURS_FALLBACK.takeIf { bt })
    FailWhy.REGION_DENIED -> TvFailReason.Rejected(DownloadRejection.REGION_DENIED)
    FailWhy.FORBIDDEN -> TvFailReason.Rejected(DownloadRejection.FORBIDDEN)
    FailWhy.LINK_GONE -> TvFailReason.Rejected(DownloadRejection.NOT_FOUND)
    FailWhy.CERT_UNTRUSTED -> TvFailReason.Rejected(DownloadRejection.CERTIFICATE_UNTRUSTED)
    FailWhy.RELEASE_GONE -> TvFailReason.ReleaseGone
    FailWhy.NO_FILE -> TvFailReason.NoFile
    FailWhy.NOT_ON_VERSION -> TvFailReason.NotOnVersion
    FailWhy.FAILED, null -> TvFailReason.Failed
}

/** [reason] 那一句原因 (通知右栏与订阅详情那一行同一份文案, 见 [tvFailReasonNoticeLine]、[TvSubscribeHeroTexts.failReasonText]) */
internal fun tvFailReasonLine(reason: TvFailReason): TvAttentionLine = when (reason) {
    TvFailReason.NoInfo -> TvAttentionText(Lang.tv_subscribe_fail_no_info)
    is TvFailReason.Stalled -> reason.hours?.let { TvAttentionPlural(Res.plurals.tv_subscribe_fail_stuck_bt, it, listOf(it)) }
        ?: TvAttentionText(Lang.tv_subscribe_fail_stuck_other)

    is TvFailReason.Rejected -> TvAttentionText(rejectionText(reason.rejection))
    TvFailReason.ReleaseGone -> TvAttentionText(Lang.tv_subscribe_fail_release_gone)
    TvFailReason.NoFile -> TvAttentionText(Lang.tv_subscribe_fail_no_file)
    TvFailReason.NotOnVersion -> TvAttentionText(Lang.tv_subscribe_fail_not_on_version)
    TvFailReason.Failed -> TvAttentionText(Lang.tv_subscribe_fail_failed)
}

/**
 * [reason] 在通知右栏里写的: 原因 ([tvFailReasonLine]) 后面多半句可能的缘故 —— 拿不到种子信息的「，链接可能已失效」、
 * BT 没进度的「，可能没有人做种」; 网盘与在线没进度的、被拒的、资源取不回来的与种子里没有这一集的 (原因已经说清)、别的只写原因.
 */
internal fun tvFailReasonNoticeLine(reason: TvFailReason): TvAttentionLine {
    val line = tvFailReasonLine(reason)
    return when {
        reason == TvFailReason.NoInfo -> TvAttentionWrapped(Lang.tv_notice_subscribe_fail_no_info_hint, line)
        reason is TvFailReason.Stalled && reason.hours != null -> TvAttentionWrapped(Lang.tv_notice_subscribe_fail_stuck_hint, line)
        else -> line
    }
}

/** [reason] 在订阅详情这一集那一行里写的 (同通知右栏那一句原因, 不接后面那半句; 见 [tvFailReasonLine]) */
internal fun TvSubscribeHeroTexts.failReasonText(reason: TvFailReason): String = when (reason) {
    TvFailReason.NoInfo -> failNoInfo
    is TvFailReason.Stalled -> reason.hours?.let { tvFill(failStalledHours.of(it), it) } ?: failStalled
    is TvFailReason.Rejected -> failRejected[reason.rejection].orEmpty()
    TvFailReason.ReleaseGone -> failReleaseGone
    TvFailReason.NoFile -> failNoFile
    TvFailReason.NotOnVersion -> failNotOnVersion
    TvFailReason.Failed -> failFailed
}

/** 没带时限的 BT 停滞 (升级前的记录、那份不是订阅建的, 门槛都是这么多小时) 照这个写 */
internal const val TV_SUBSCRIBE_BT_STALL_HOURS_FALLBACK = 2
