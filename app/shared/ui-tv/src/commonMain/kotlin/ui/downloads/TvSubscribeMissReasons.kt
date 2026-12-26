/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import me.him188.ani.app.domain.media.selection.VersionMismatch
import me.him188.ani.app.domain.subscription.MissExclusion
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.tv_subscribe_miss_excluded
import me.him188.ani.app.ui.lang.tv_subscribe_miss_excluded_group
import me.him188.ani.app.ui.lang.tv_subscribe_miss_excluded_no_subtitle
import me.him188.ani.app.ui.lang.tv_subscribe_miss_excluded_other
import me.him188.ani.app.ui.lang.tv_subscribe_miss_excluded_other_work
import me.him188.ani.app.ui.lang.tv_subscribe_miss_excluded_title
import me.him188.ani.app.ui.lang.tv_subscribe_miss_mismatch_kind
import me.him188.ani.app.ui.lang.tv_subscribe_miss_mismatch_language
import me.him188.ani.app.ui.lang.tv_subscribe_miss_mismatch_resolution
import me.him188.ani.app.ui.lang.tv_subscribe_miss_mismatch_resolution_found
import me.him188.ani.app.ui.lang.tv_subscribe_miss_none
import me.him188.ani.app.ui.lang.tv_subscribe_miss_others
import me.him188.ani.app.ui.lang.tv_subscribe_miss_reason
import me.him188.ani.app.ui.lang.tv_subscribe_miss_tracking
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 查完了没有满足偏好的版本时写清楚为什么 (产品设计「暂时没有版本」): 「暂时没有版本」那一条里一部一行、订阅详情的版本行、确认弹窗的版本行、
 * 「选择版本…」作品列表底下那一行都照 [tvSubscribeMissLine]. 连载中的上一集有、这一集还没发的版本会被挑上 (见数据层 VersionRules),
 * 所以到这里的是最新一集与上一集都没有满足偏好的, 照数据层记下的 [VersionMiss] 写;
 * 没有能查的集的另写 (见 TvSubscribeUnlisted.kt). 有不符合偏好的版本时写数量和原因，只有排除项时写排除原因，
 * 没有任何结果时写「暂未找到版本」。
 * 刚开播还在等资源的 ([VersionMiss.waiting]) 前面加「已开播，正在跟踪：」.
 */

/** [tvSubscribeMissLine] 用的几句: 模板, 照 [tvFill] 填 */
@Immutable
internal data class TvSubscribeMissTexts(
    val tracking: String = "%1\$s",
    val others: TvCountText = TvCountText("%1\$d"),
    val excluded: String = "%1\$d",
    val none: String = "",
    val reason: String = "%1\$s (%2\$s)",
    val mismatch: Map<VersionMismatch, String> = emptyMap(),
    val resolutionFound: String = "%1\$s",
    val exclusion: Map<MissExclusion, String> = emptyMap(),
    val listSeparator: String = "、",
)

private val MISMATCH_TEXTS = mapOf(
    VersionMismatch.RESOLUTION to Lang.tv_subscribe_miss_mismatch_resolution,
    VersionMismatch.LANGUAGE to Lang.tv_subscribe_miss_mismatch_language,
    VersionMismatch.KIND to Lang.tv_subscribe_miss_mismatch_kind,
)

private val EXCLUSION_TEXTS = mapOf(
    MissExclusion.NO_SUBTITLE to Lang.tv_subscribe_miss_excluded_no_subtitle,
    MissExclusion.GROUP to Lang.tv_subscribe_miss_excluded_group,
    MissExclusion.TITLE to Lang.tv_subscribe_miss_excluded_title,
    MissExclusion.OTHER_WORK to Lang.tv_subscribe_miss_excluded_other_work,
    MissExclusion.OTHER to Lang.tv_subscribe_miss_excluded_other,
)

private const val S1 = "%1\$s"
private const val S2 = "%2\$s"
private const val D1 = "%1\$d"

/** 界面上读的 [TvSubscribeMissTexts] */
@Composable
internal fun rememberTvSubscribeMissTexts(): TvSubscribeMissTexts = TvSubscribeMissTexts(
    tracking = stringResource(Lang.tv_subscribe_miss_tracking, S1),
    others = tvCountText(Res.plurals.tv_subscribe_miss_others, D1),
    excluded = stringResource(Lang.tv_subscribe_miss_excluded, D1),
    none = stringResource(Lang.tv_subscribe_miss_none),
    reason = stringResource(Lang.tv_subscribe_miss_reason, S1, S2),
    mismatch = MISMATCH_TEXTS.mapValues { (_, resource) -> stringResource(resource) },
    resolutionFound = stringResource(Lang.tv_subscribe_miss_mismatch_resolution_found, S1),
    exclusion = EXCLUSION_TEXTS.mapValues { (_, resource) -> stringResource(resource) },
    listSeparator = stringResource(Lang.list_separator),
)

/** 主线程外读的 [TvSubscribeMissTexts] (通知右栏) */
internal suspend fun tvSubscribeMissTextsOffMain(): TvSubscribeMissTexts {
    suspend fun s(resource: StringResource, vararg args: Any) = getStringOffMain(resource, *args)
    return TvSubscribeMissTexts(
        tracking = s(Lang.tv_subscribe_miss_tracking, S1),
        others = tvCountTextOffMain(Res.plurals.tv_subscribe_miss_others, D1),
        excluded = s(Lang.tv_subscribe_miss_excluded, D1),
        none = s(Lang.tv_subscribe_miss_none),
        reason = s(Lang.tv_subscribe_miss_reason, S1, S2),
        mismatch = MISMATCH_TEXTS.mapValues { (_, resource) -> s(resource) },
        resolutionFound = s(Lang.tv_subscribe_miss_mismatch_resolution_found, S1),
        exclusion = EXCLUSION_TEXTS.mapValues { (_, resource) -> s(resource) },
        listSeparator = s(Lang.list_separator),
    )
}

/** 至多写几样「差在哪」「为什么被排除」 */
private const val MAX_REASONS = 2

/** 订阅详情和逐部查看的版本行。只有排除项时，单说排除了几项无法说明有没有可用版本，需保留总述。 */
internal fun tvSubscribeMissSummary(texts: TvSubscribeMissTexts, miss: VersionMiss?, fallback: String): String {
    if (miss == null) return fallback
    val detail = tvSubscribeMissLine(texts, miss)
    return when {
        detail.isBlank() -> fallback
        miss.others == 0 && miss.excluded > 0 && fallback.isNotBlank() -> "$fallback · $detail"
        else -> detail
    }
}

/**
 * 查完了没有满足偏好的版本 ([miss]) 那一句 (见文件头). 没有能查的集的不归这里.
 */
internal fun tvSubscribeMissLine(texts: TvSubscribeMissTexts, miss: VersionMiss): String {
    fun withReason(text: String, reason: String) = if (reason.isEmpty()) text else tvFill(texts.reason, text, reason)
    val line = when {
        miss.others > 0 -> withReason(tvFill(texts.others.of(miss.others), miss.others), mismatchText(texts, miss))
        miss.excluded > 0 -> {
            val reason = MissExclusion.entries.filter { it in miss.excludedBy }.mapNotNull { texts.exclusion[it] }.take(MAX_REASONS).joinToString(texts.listSeparator)
            withReason(tvFill(texts.excluded, miss.excluded), reason)
        }

        else -> texts.none
    }
    return if (miss.waiting) tvFill(texts.tracking, line) else line
}

/** 不满足偏好的版本差在哪: 分辨率 (写出是哪几种: 找到的那几个简短写法里像分辨率的)、字幕语言、类别 */
private fun mismatchText(texts: TvSubscribeMissTexts, miss: VersionMiss): String {
    val order = listOf(VersionMismatch.RESOLUTION, VersionMismatch.LANGUAGE, VersionMismatch.KIND)
    return order.filter { it in miss.mismatches }.take(MAX_REASONS).mapNotNull { mismatch ->
        if (mismatch == VersionMismatch.RESOLUTION) {
            val resolutions = miss.found.filter { RESOLUTION_LIKE.matches(it) }
            if (resolutions.isNotEmpty()) return@mapNotNull tvFill(texts.resolutionFound, resolutions.joinToString(texts.listSeparator))
        }
        texts.mismatch[mismatch]
    }.joinToString(texts.listSeparator)
}

/** 像分辨率的写法: 1080P、720p、4K */
private val RESOLUTION_LIKE = Regex("""(?i)\d{3,4}[pi]|[248]k""")
