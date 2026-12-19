/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Immutable
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.schedule.SubscriptionVersionPreferences
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.subscription.schedule.versionPreferenceKindOf
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.media_subtitle_language_chinese_cantonese
import me.him188.ani.app.ui.lang.media_subtitle_language_chinese_simplified
import me.him188.ani.app.ui.lang.media_subtitle_language_chinese_traditional
import me.him188.ani.app.ui.lang.media_subtitle_language_english
import me.him188.ani.app.ui.lang.media_subtitle_language_japanese
import me.him188.ani.datasources.api.topic.Resolution
import me.him188.ani.datasources.api.topic.SubtitleLanguage
import org.jetbrains.compose.resources.StringResource

/*
 * 订阅界面里「版本偏好」那几项: 改的是开播选源那一份偏好 (默认的 [MediaPreference] 与 [MediaSelectorSettings]), 播放与订阅同一份.
 * 版本偏好弹窗、版本列表标题行「按偏好排：…」、订阅详情的偏好那一行都读 [TvSubscribeMediaPrefs].
 */

/**
 * 版本偏好此刻的样子 (从开播选源那一份偏好读出来, 见 [tvSubscribeMediaPrefsOf]).
 *
 * @property kinds 资源类别的先后 (不在里面的不选); null = 不限 (三类照源的阶级)
 * @property minHeight 最低分辨率 (高): 偏好的分辨率先后里只留了这一档及以上; 0 = 不限
 * @property customResolutions 分辨率先后在设置的「数据源」里排成了别的样子 (不是「某一档及以上」), 最低分辨率那一行哪颗都不选
 * @property include 标题包含 (写了时一条都没匹配到的排除); 空 = 不限
 * @property exclude 标题排除
 * @property subtitles 字幕语言的先后 ([SubtitleLanguage] 的 id; 选上的依次优先); null = 不限
 */
@Immutable
internal data class TvSubscribeMediaPrefs(
    val kinds: List<SourceCategory>? = null,
    val minHeight: Int = 0,
    val customResolutions: Boolean = false,
    val include: List<String> = emptyList(),
    val exclude: List<String> = emptyList(),
    val subtitles: List<String>? = null,
)

/**
 * 版本偏好的两套 (产品设计设置表「版本偏好」): 播放 = 播放时选资源的那一份, 不下载的订阅也用它; 下载 = 订阅自己的那一份, 下载的订阅用, 播放时不用.
 * 版本偏好弹窗一套一个签.
 */
internal enum class TvSubscribePrefsTab(val kind: VersionPreferenceKind) {
    PLAYBACK(VersionPreferenceKind.PLAYBACK),
    DOWNLOAD(VersionPreferenceKind.DOWNLOAD),
}

/** 领域层的那一套 [kind] 在弹窗里是哪个签 */
internal fun tvSubscribePrefsTabOf(kind: VersionPreferenceKind): TvSubscribePrefsTab = TvSubscribePrefsTab.entries.first { it.kind == kind }

/**
 * [subjectId] 照哪一套 ([subscriptions] 是已经读出来的订阅): 开着下载照下载那套, 没开 (没订的也算) 照播放那套 (同领域层的
 * [SubscriptionVersionPreferences.kindOf], 照内存里的订阅当场答, 界面一打开就画得出偏好那一行).
 */
internal fun tvSubscribePrefsTabIn(subscriptions: Map<Int, SubscribedSubject>, subjectId: Int): TvSubscribePrefsTab =
    tvSubscribePrefsTabOf(versionPreferenceKindOf(downloading = subscriptions[subjectId]?.autoDownload == true))

/**
 * 下载那套此刻的样子: 读成界面的 [media]; [custom] = 在弹窗里改过、存了自己的 (有「恢复默认」); 没改过时同播放那套、BT、网盘在前.
 */
@Immutable
internal data class TvSubscribeDownloadPrefs(val media: TvSubscribeMediaPrefs, val custom: Boolean)

/** 出厂的分辨率先后 (同 [MediaPreference.fallbackResolutions] 的默认值): 改回「不限」时砍掉的照它的位置补回 */
private val TV_SUBSCRIBE_FACTORY_RESOLUTIONS: List<String> =
    MediaPreference.PlatformDefault.fallbackResolutions.orEmpty()

private fun heightOf(id: String): Int = Resolution.tryParse(id)?.size ?: 0

/**
 * 从开播选源那一份偏好读出版本偏好: 类别先后照 [MediaSelectorSettings.effectiveKindOrder] (空列表为不限, 这里写成 null); 最低分辨率照分辨率先后 —— 出厂的那几档都在为不限, 只留了某一档及以上为那一档,
 * 别的样子 (少了中间的、多了出厂没有的、没写) 算 [TvSubscribeMediaPrefs.customResolutions]; 标题包含 / 排除、字幕语言的先后照存的 (空列表为不限, 写成 null).
 */
internal fun tvSubscribeMediaPrefsOf(preference: MediaPreference, settings: MediaSelectorSettings): TvSubscribeMediaPrefs {
    val stored = preference.fallbackResolutions
    val heights = stored?.map(::heightOf)?.toSet()
    val factory = TV_SUBSCRIBE_FACTORY_RESOLUTIONS.map(::heightOf)
    val minHeight = when {
        heights == null -> null
        heights == factory.toSet() -> 0
        else -> TV_SUBSCRIBE_PREFS_HEIGHTS.filter { it > 0 }.firstOrNull { h -> heights == factory.filter { it >= h }.toSet() }
    }
    return TvSubscribeMediaPrefs(
        kinds = settings.effectiveKindOrder.ifEmpty { null },
        minHeight = minHeight ?: 0,
        customResolutions = minHeight == null,
        include = preference.requiredTitlePatterns.orEmpty(),
        exclude = preference.excludedTitlePatterns.orEmpty(),
        subtitles = preference.fallbackSubtitleLanguageIds?.ifEmpty { null },
    )
}

/**
 * 字幕语言的先后 (见 [MediaPreference.fallbackSubtitleLanguageIds]) 里选上 ([on]) 或去掉 [id]: 选上的加在最后, 去掉的从先后里拿掉, 都去掉了为不限 (null);
 * 不认得的 id 照留. 电视的版本偏好弹窗与 Web 控制台都照它改.
 */
internal fun List<String>?.withSubtitle(id: String, on: Boolean): List<String>? {
    val current = orEmpty()
    val next = when {
        !on -> current - id
        id in current -> current
        else -> current + id
    }
    return next.ifEmpty { null }
}

/** 版本偏好里能选的字幕语言 ([SubtitleLanguage.matchableEntries] 的 id) 与名字, 照这个先后列 */
internal val TV_SUBSCRIBE_SUBTITLE_LANGUAGES: List<Pair<String, StringResource>> = listOf(
    SubtitleLanguage.ChineseSimplified.id to Lang.media_subtitle_language_chinese_simplified,
    SubtitleLanguage.ChineseTraditional.id to Lang.media_subtitle_language_chinese_traditional,
    SubtitleLanguage.ChineseCantonese.id to Lang.media_subtitle_language_chinese_cantonese,
    SubtitleLanguage.Japanese.id to Lang.media_subtitle_language_japanese,
    SubtitleLanguage.English.id to Lang.media_subtitle_language_english,
)

/** 类别先后改成 [kinds] (null = 不限): 照 [MediaSelectorSettings.withKindOrder] 写 (空列表为不限) */
internal fun MediaSelectorSettings.withSubscribeKinds(kinds: List<SourceCategory>?): MediaSelectorSettings = withKindOrder(kinds.orEmpty())

/**
 * 最低分辨率改成 [minHeight] (0 = 不限): 照此刻的分辨率先后, 砍掉低于它的; 先把以前砍掉的出厂那几档照出厂的位置补回来 (改回不限就是补全),
 * 再砍. 用户在设置里排的先后不动.
 */
internal fun MediaPreference.withSubscribeMinHeight(minHeight: Int): MediaPreference {
    val full = tvSubscribeWithFactoryResolutions(fallbackResolutions.orEmpty())
    return copy(fallbackResolutions = full.filter { minHeight <= 0 || heightOf(it) >= minHeight })
}

/** [stored] 里缺的出厂那几档照出厂的位置补回: 插在出厂顺序里排在它后面的第一档之前, 没有就放最后 */
internal fun tvSubscribeWithFactoryResolutions(stored: List<String>): List<String> {
    val result = stored.toMutableList()
    val factory = TV_SUBSCRIBE_FACTORY_RESOLUTIONS
    for ((index, id) in factory.withIndex()) {
        if (id in result) continue
        val later = factory.drop(index + 1).toSet()
        val at = result.indexOfFirst { it in later }
        if (at < 0) result += id else result.add(at, id)
    }
    return result
}
