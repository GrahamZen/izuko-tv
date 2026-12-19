/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.app.domain.media.continuation.PlaybackLineage

/*
 * 订阅命令的输入: 你定的版本 ([VersionChoice])、下载开关 ([DownloadChoice]). 照它们怎么改记录在规则里 (`rules/RecordDecisions.kt`).
 */

/** 你定的版本是哪一种 (O7: 版本列表、逐部查看、通知里「更改版本」选的) */
sealed interface VersionChoice {
    /** 自动: 用照版本偏好挑的那一路 */
    data object Auto : VersionChoice

    /**
     * 指定 [lineage] 那一路 (名字 [label]; 「已排除」里的也能选): [lagMillis] 是版本列表上写的它通常在播出后多久更新 (不知道为 0).
     * 指定的照它的身份查每一集, 不套偏好 (见 RuleInput.followsUnfiltered).
     */
    data class Pinned(val lineage: PlaybackLineage, val label: String, val lagMillis: Long = 0) : VersionChoice
}

/** 下载开关 (O3 / O4) */
sealed interface DownloadChoice {
    /** O4 关掉下载 */
    data object Off : DownloadChoice

    /**
     * O3 打开下载: 选集弹窗里你改过的勾 —— [chosen] 是勾上的、[unchosen] 是去掉勾的已播出集; 没交上来的集不动 (锁着的: 本机已有、在下的; 没碰过的).
     * 原来关着的: 一打开勾着的 (当前用户档没看过的, 「下载已看剧集」勾上时看过的也算, 跳过的不算) 加上 [chosen]、去掉 [unchosen];
     * 已经开着的只照这两样改. null 与空一样.
     * [newCopies] 是勾上的里本机下好的都是别的版本的那几集 (O5a): 照当前版本再下一份, 本机已有的各份不动.
     */
    data class Auto(val chosen: Set<Int>? = null, val unchosen: Set<Int> = emptySet(), val newCopies: Set<Int> = emptySet()) : DownloadChoice
}
