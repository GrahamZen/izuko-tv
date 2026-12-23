/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.SubscriptionSettings

/**
 * 下载那套版本偏好里存下的 (产品设计「版本偏好」): 在弹窗里改过一次才有, 之后不跟着播放的那套走.
 * 只有挑版本的几样; 别的 (字幕组偏好之类) 照播放的那套. 字段同 [MediaPreference] / [MediaSelectorSettings] 里的同名项.
 *
 * @property kindOrder 类别先后 (不在里面的不选); 空的或 null 为不限
 */
@Serializable
data class DownloadVersionPreference(
    val kindOrder: List<SourceCategory>? = null,
    val fallbackResolutions: List<String>? = null,
    val fallbackSubtitleLanguageIds: List<String>? = null,
    val excludedTitlePatterns: List<String>? = null,
    val requiredTitlePatterns: List<String>? = null,
)

/**
 * 一套版本偏好此刻的值, 形状同播放的那一份: 默认偏好 [preference] 与选源设置 [settings].
 * [custom]: 下载那套存了自己的值 (在弹窗里改过); 为 false 时跟着播放的那套现算 (见 [downloadPreferenceOf]).
 */
data class VersionPreferenceSet(
    val preference: MediaPreference,
    val settings: MediaSelectorSettings,
    val custom: Boolean = false,
)

/** 两套版本偏好: 播放 (设置里的数据源偏好, 同播放时选资源) 与下载 (订阅自己的那一份) */
enum class VersionPreferenceKind { PLAYBACK, DOWNLOAD }

/** 下载那套没改过时的类别先后 */
val DOWNLOAD_KIND_ORDER: List<SourceCategory> = listOf(SourceCategory.BT, SourceCategory.DRIVE, SourceCategory.WEB)

/**
 * 下载那套此刻的值: 存了 ([stored]) 照存的那几样, 别的照播放的那套 ([playback] / [playbackSettings]); 没存时同播放的那套,
 * 只是类别先后换成 BT、网盘、在线 ([DOWNLOAD_KIND_ORDER]).
 */
internal fun downloadPreferenceOf(
    stored: DownloadVersionPreference?,
    playback: MediaPreference,
    playbackSettings: MediaSelectorSettings,
): VersionPreferenceSet {
    if (stored == null) return VersionPreferenceSet(playback, playbackSettings.withKindOrder(DOWNLOAD_KIND_ORDER), custom = false)
    return VersionPreferenceSet(
        preference = playback.copy(
            fallbackResolutions = stored.fallbackResolutions,
            fallbackSubtitleLanguageIds = stored.fallbackSubtitleLanguageIds,
            excludedTitlePatterns = stored.excludedTitlePatterns,
            requiredTitlePatterns = stored.requiredTitlePatterns,
        ),
        settings = playbackSettings.withKindOrder(stored.kindOrder.orEmpty()),
        custom = true,
    )
}

/** 一套的值里下载那套要存的那几样 */
internal fun VersionPreferenceSet.toStored(): DownloadVersionPreference = DownloadVersionPreference(
    kindOrder = settings.effectiveKindOrder,
    fallbackResolutions = preference.fallbackResolutions,
    fallbackSubtitleLanguageIds = preference.fallbackSubtitleLanguageIds,
    excludedTitlePatterns = preference.excludedTitlePatterns,
    requiredTitlePatterns = preference.requiredTitlePatterns,
)

/** 一部订阅此刻用哪一套 (T7、J1.1): 下载开着 ([downloading], R5) 用下载那套, 没开用播放那套 */
fun versionPreferenceKindOf(downloading: Boolean): VersionPreferenceKind =
    if (downloading) VersionPreferenceKind.DOWNLOAD else VersionPreferenceKind.PLAYBACK

/**
 * 两套版本偏好 (产品设计「版本偏好」): 播放的那套是设置里的数据源偏好 (main 的默认偏好与选源设置, 播放时选资源也照它, 界面直接改它们);
 * 下载的那套是订阅自己的 ([download]), 只在订阅里用, 整机一份存在 [SubscriptionSettings.downloadPreference].
 * 两套都只照整机的偏好, 不叠这部作品播放时手选记下的 (那一份只管下次播放).
 *
 * 一部用哪一套照它此刻下不下载 ([kindOf], 见 [versionPreferenceKindOf]); 选版本、顺着版本找、列版本都照它交给选源服务 ([selectionPreferencesFor]).
 * 改了哪一套, 用那一套、还没有版本或「已查到版本」里还没看过的自动的作品当场重挑 (J1.3, 协调器盯着两套); 看过的、指定的不动.
 */
class SubscriptionVersionPreferences internal constructor(
    private val reads: () -> SubscriptionReads,
    private val commands: () -> SubscriptionCommands,
    private val playbackPreference: Flow<MediaPreference>,
    private val playbackSettings: Flow<MediaSelectorSettings>,
) {
    /** 播放那套此刻的值 (设置里的数据源偏好) */
    val playback: Flow<VersionPreferenceSet> = combine(playbackPreference, playbackSettings) { preference, settings ->
        VersionPreferenceSet(preference, settings)
    }

    /** 下载那套此刻的值; 订阅设置、播放的那套变了都发新值 */
    val download: Flow<VersionPreferenceSet> = flow {
        emitAll(
            combine(reads().settingsFlow, playbackPreference, playbackSettings) { settings, preference, selector ->
                downloadPreferenceOf(settings.downloadPreference, preference, selector)
            },
        )
    }

    /** [kind] 那一套此刻的值 */
    suspend fun setOf(kind: VersionPreferenceKind): VersionPreferenceSet = when (kind) {
        VersionPreferenceKind.PLAYBACK -> playback.first()
        VersionPreferenceKind.DOWNLOAD -> download.first()
    }

    /**
     * 改下载那套: 照此刻的值改 ([preference] 改默认偏好, [settings] 改选源设置; 同改播放的那一份的写法), 改完存下那几样
     * ([DownloadVersionPreference]), 之后不跟着播放的那套.
     */
    suspend fun updateDownload(
        preference: (MediaPreference) -> MediaPreference = { it },
        settings: (MediaSelectorSettings) -> MediaSelectorSettings = { it },
    ): Boolean {
        val playbackNow = playbackPreference.first()
        val playbackSettingsNow = playbackSettings.first()
        return commands().updateSettings { current ->
            val set = downloadPreferenceOf(current.downloadPreference, playbackNow, playbackSettingsNow)
            current.copy(downloadPreference = VersionPreferenceSet(preference(set.preference), settings(set.settings)).toStored())
        }
    }

    /** 恢复默认: 清掉下载那套存的, 又跟着播放的那套走 */
    suspend fun resetDownload(): Boolean = commands().updateSettings { it.copy(downloadPreference = null) }

    /** [subjectId] 此刻用哪一套 (见 [versionPreferenceKindOf]) */
    suspend fun kindOf(subjectId: Int): VersionPreferenceKind =
        versionPreferenceKindOf(downloading = reads().subscriptions()[subjectId]?.autoDownload == true)

    /** [kind] 那一套交给选源服务的样子 (两套都不叠这部作品记下的), 跟着那一套的内容变 (一样的不再发) */
    fun selectionPreferencesFlow(kind: VersionPreferenceKind): Flow<SelectionPreferences> = when (kind) {
        VersionPreferenceKind.PLAYBACK -> playback
        VersionPreferenceKind.DOWNLOAD -> download
    }.map { set -> SelectionPreferences(subject = MediaPreference.Empty, default = set.preference, settings = set.settings) }.distinctUntilChanged()

    /** [kind] 那一套此刻交给选源服务的样子 (见 [selectionPreferencesFlow]) */
    suspend fun selectionPreferencesOf(kind: VersionPreferenceKind): SelectionPreferences = selectionPreferencesFlow(kind).first()

    /** [subjectId] 选版本、顺着版本找、列版本时交给选源服务的那一套 (此刻用的那套, 见 [kindOf]) */
    suspend fun selectionPreferencesFor(subjectId: Int): SelectionPreferences = selectionPreferencesOf(kindOf(subjectId))
}
