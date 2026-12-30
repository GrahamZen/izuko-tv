/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.source

import androidx.compose.runtime.Immutable
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.app.domain.media.fetch.SiteCoolingException
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.app.domain.media.selector.MatchMetadata
import me.him188.ani.app.domain.media.selector.MaybeExcludedMedia
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.UnsafeOriginalMediaAccess
import me.him188.ani.app.domain.media.selector.isPerfectMatch
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAddedShareMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.DriveVideoBitrates
import me.him188.ani.app.domain.mediasource.clouddrive.cloudDriveLoginRequired
import me.him188.ani.app.domain.mediasource.directapi.DirectApiMediaSource
import me.him188.ani.app.domain.mediasource.jsonapi.JsonApiMediaSource
import me.him188.ani.app.domain.mediasource.rss.RssMediaSource
import me.him188.ani.app.domain.mediasource.rule.RuleMediaSource
import me.him188.ani.app.domain.mediasource.web.SelectorMediaSource
import me.him188.ani.app.domain.tvremote.TvDownloadedMedia
import me.him188.ani.app.ui.foundation.tv.tvFormat
import me.him188.ani.app.ui.media.MediaDetailsRenderer
import me.him188.ani.app.ui.media.MediaDetailsStrings
import me.him188.ani.app.ui.media.renderSubtitleLanguage
import me.him188.ani.app.ui.mediafetch.MediaSelectorState
import me.him188.ani.app.ui.mediafetch.MediaSourceResultListPresentation
import me.him188.ani.app.ui.mediafetch.MediaSourceResultPresentation
import me.him188.ani.app.ui.mediaselect.bt.BtListPresentation
import me.him188.ani.app.ui.mediaselect.bt.BtRow
import me.him188.ani.app.ui.mediaselect.bt.BtRowExclusion
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowsePresentation
import me.him188.ani.app.ui.mediaselect.manual.ManualLoadState
import me.him188.ani.app.ui.mediaselect.selector.WebSource
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.BrowseSubject
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.datasources.api.topic.isSingleEpisode
import kotlin.time.Clock
import kotlin.time.Instant

/*
 * TV 选源面板 (TvSourcePanelView) 的数据模型: 上游选源状态 (MediaSelectorState / BT 列表投影 / 数据源状态 / 手动查找) 加上面板自己的
 * 导航状态 ([TvSourceNav]), 由 [buildTvSourcePanel] 拼成面板要画的行. 纯函数, 不碰 Compose 与视图.
 *
 * 分工: [TvSourcePanelContent.rail] = 去哪里找 (下载、BT 与缓存、在线源按类型分的组、查询失败的源、手动查找, 视图排成胶囊行) 加上表头的命令
 * (「筛选」与几个操作, 见 isCommandKey); 选中的是一组在线源时 [TvSourcePanelContent.sources] 是组里的各个源 (视图竖排成源那一栏);
 * [TvSourcePanelContent.right] = 选中的那一项 / 那个源里有什么 (视图排在胶囊行下面, 或源那一栏右边).
 * 在线源按类型分组 (见 [tvSourceGroupKey]), 组里按数据源设置里的顺序排, 不随结果变; 只有一个源的组没有源那一栏.
 * 内容还能「进去一层」(筛选的取值、资源的长按菜单、资源详情、手动查找的数据源与线路), 见 [TvSourceDrill]; 整块面板最多三层.
 */

/**
 * rail 各项的键. 在线源是 `web:` + 数据源实例 id (源那一栏的行与右边那一屏的 key), 在线源的组是 `group:` + 类型;
 * 操作都以 [ACTION_PREFIX] 开头.
 */
internal object TvSourceRailKeys {
    const val WEB_PREFIX = "web:"
    const val GROUP_PREFIX = "group:"

    /** 「本地」「网盘」「在线」「直链」四组, 各组收哪些源见 [TV_SOURCE_GROUPS]. */
    const val GROUP_LOCAL = GROUP_PREFIX + "local"
    const val GROUP_DRIVE = GROUP_PREFIX + "drive"
    const val GROUP_ONLINE = GROUP_PREFIX + "online"
    const val GROUP_DIRECT = GROUP_PREFIX + "direct"
    const val BT = "bt"
    const val MANUAL = "manual"
    const val FAILED = "failed"
    const val DOWNLOADS = "downloads"
    const val FILTER = "filter"

    /** 表头上的「正在播放」(见 [TvSourceNowPlaying]). */
    const val NOW_PLAYING = "now-playing"

    /** 源那一栏最后那一行「没有结果的 N 个」(确定展开 / 收起, 不是一个源). */
    const val EMPTY_SOURCES = "empty-sources"
    const val ACTION_PREFIX = "action:"
    const val ACTION_REFRESH = ACTION_PREFIX + "refresh"
    const val ACTION_FULL_SEARCH = ACTION_PREFIX + "full-search"
    const val ACTION_KEYWORDS = ACTION_PREFIX + "keywords"
    const val ACTION_SETTINGS = ACTION_PREFIX + "settings"

    fun web(instanceId: String) = WEB_PREFIX + instanceId
}

/** 一行的版式 (原生视图按它选行视图与行高). */
enum class TvSourceRowStyle {
    /** 左栏: 图标 + 一行名字 + 右端状态. */
    Rail,

    /** 右栏两行: 名字一行 + 信息一行 (在线源的线路、失败的源、手动查找的条目). */
    Line,

    /** 右栏多行: 标题三行 + 信息一行 (BT 资源). */
    Resource,

    /**
     * 右栏: 标题至多两行 + 信息一行, 高度按内容 (网盘这类一个文件一行的在线源, 见 webFileRow).
     * 文件名多半一行, 照 [Resource] 的固定三行高会在上下空出一大块.
     */
    File,

    /** 右栏一行: 操作 / 筛选取值. */
    Option,

    /** 不可聚焦的说明 (正在查询、没有结果). */
    Status,

    /** 右栏顶上那排筛选胶囊. */
    Pill,

    /** 手动查找的剧集方块. */
    Cell,
}

/** 行首图标. 原生视图把每种画成一张位图, [Source] 画数据源图标 ([TvSourceRow.iconUrl]). */
enum class TvSourceRowIcon {
    None,
    Source,
    Playing,
    Check,
    Refresh,
    Search,
    Edit,
    Warning,
    Download,
    Block,
    Info,
    Torrent,

    /** 去缓存页 (下载其他集). */
    Downloads,

    /** 左栏的「筛选」. */
    Filter,

    /** 表头最右边的「数据源设置」. */
    Settings,

    /** 「本地」那一组. */
    Local,

    /** 配对的手机、平板 (见 TvDownloadsMediaSource). */
    Device,

    /** 「网盘」那一组. */
    Drive,

    /** 「直链」那一组. */
    Link,

    /** 被暂停、还没查完的源 (胶囊与源那一栏右端, 见 [TvSourceRow.trailingIcon]). */
    Pause,
}

/** 右端字的强调: [Error] 红 (失败 / 排除原因), [Attention] 主要文字色 (要验证 / 正在播放), 其余次要色. */
enum class TvSourceAccent { None, Attention, Error }

/**
 * 面板里的一行 (两栏、筛选胶囊、剧集方块都是它). [id] 在所在列表里唯一且稳定 —— 列表按它做差异更新、记焦点.
 *
 * @property selected 当前生效的那一项 (正在播放的资源 / 筛选的当前值): 进列表时的落点; 不是 [playing] 的未聚焦时底色深一档、描细白边.
 * @property playing 正在播放的 (资源、它所在的源与组): 资源那一行行首画正在播放的图标、右端写「正在播放」; 它所在的源与组只标这个,
 *   不换图标 (在播的是哪一条看表头的「正在播放」). 都不描边 —— 描边留给「下面 / 右边显示的是它」(胶囊行与源那一栏选中的那一项).
 * @property dimmed 被排除的资源、查询失败的源: 未聚焦时文字压暗.
 * @property loading 右端画转圈 (数据源还在查).
 * @property action 确定键做什么; null = 只能看.
 * @property longAction 长按确定键做什么; null = 有 [details] 就开详情弹窗, 否则什么都不做.
 * @property details 长按弹出的详情 (见 [TvSourceDetails]); null = 这一行没有详情 (操作、筛选取值、说明).
 */
@Immutable
data class TvSourceRow(
    val id: String,
    val style: TvSourceRowStyle,
    val title: String,
    val meta: String = "",
    val trailing: String = "",
    val icon: TvSourceRowIcon = TvSourceRowIcon.None,
    val iconUrl: String? = null,
    val selected: Boolean = false,
    val playing: Boolean = false,
    val dimmed: Boolean = false,
    val loading: Boolean = false,
    val accent: TvSourceAccent = TvSourceAccent.None,
    val metaAccent: TvSourceAccent = TvSourceAccent.None,
    val dividerAbove: Boolean = false,
    val action: TvSourceAction? = null,
    val longAction: TvSourceAction? = null,
    val details: TvSourceDetails? = null,
    /** 资源的特性标签 (HDR、杜比视界、全景声…, 见 [tvSourceBadgesOf]); 画在靠右的信息前面. */
    val badges: List<TvSourceBadge> = emptyList(),
    /** 右端画的图标, 颜色同右端的字; 只在没有右端的字、也不在转圈时画 (被暂停的源画 [TvSourceRowIcon.Pause]). */
    val trailingIcon: TvSourceRowIcon? = null,
) {
    val focusable: Boolean get() = style != TvSourceRowStyle.Status
}

/**
 * 长按一行弹出的详情 (TvSourceDetailsDialog): 完整标题、能列的信息都列上, 底下一排按钮 —— [primary] 是「选择」那一个 (在最右, 弹窗打开时焦点就在它上面,
 * 直接按确定 = 选), [secondary] 是其余操作 (缓存这一条、排除字幕组; 依次往左排). 上下键切到同一栏的上一条 / 下一条.
 *
 * @property note 一句要强调的话 (排除原因), 红字.
 */
@Immutable
data class TvSourceDetails(
    val title: String,
    val subtitle: String = "",
    val fields: List<TvSourceDetailField> = emptyList(),
    val note: String = "",
    val primary: TvSourceButton? = null,
    val secondary: List<TvSourceButton> = emptyList(),
    /** 同条目上的特性标签, 排在副标题上面. */
    val badges: List<TvSourceBadge> = emptyList(),
)

/**
 * 详情里的一项. [short] = 取值只有几个字 (类型、分辨率、字幕、大小、日期、集数、状态…): 弹窗里排进上面的表格; 其余的 (字幕组、数据源、
 * 链接、线路列表…) 长短不定, 一项一行排在下面, 最多 [maxLines] 行 (链接只占一行).
 */
@Immutable
data class TvSourceDetailField(
    val label: String,
    val value: String,
    val short: Boolean = false,
    val maxLines: Int = Int.MAX_VALUE,
)

@Immutable
data class TvSourceButton(val label: String, val action: TvSourceAction, val icon: TvSourceRowIcon = TvSourceRowIcon.None)

/**
 * 筛选维度: 分辨率 / 字幕在表头「筛选」的弹窗里 (见 TvSourcePanelFilters), 对网盘类的在线源也生效; 字幕组 / 来源只管 BT 与缓存,
 * 是那一栏顶上的胶囊 (见 [TvSourceDrill.Filter]). 集号是同一排的开关, 不在这里.
 */
enum class TvSourceFilter { Resolution, Subtitle, Alliance, Source }

/** 右栏「进去的那一层」. */
sealed interface TvSourceDrill {
    /** BT 与缓存那一栏顶上的字幕组 / 来源胶囊: 它的取值, 确定就选、退回 BT 列表. */
    data class Filter(val filter: TvSourceFilter) : TvSourceDrill

    /** 手动查找: 换数据源. */
    data object ManualSources : TvSourceDrill

    /** 手动查找: 换线路. */
    data object ManualChannels : TvSourceDrill
}

/** 确定键 / 长按确定键的动作, 由面板状态 (TvSourcePanelState) 执行. */
sealed interface TvSourceAction {
    /** 播放这一条 (选源). */
    data class Play(val media: Media) : TvSourceAction

    data class RestartSource(val instanceId: String) : TvSourceAction
    data class ResolveCaptcha(val instanceId: String) : TvSourceAction

    /** 扫码登录网盘 [driveId] (没登录网盘的数据源, 见 cloudDriveLoginRequired). */
    data class LoginDrive(val driveId: String) : TvSourceAction
    data object Refresh : TvSourceAction
    data class SetFullSearch(val enabled: Boolean) : TvSourceAction
    data object EditKeywords : TvSourceAction

    /** 去这部番的缓存页 (原来播放器图标行上的「下载」). */
    data object OpenDownloads : TvSourceAction

    /** 去设置里的数据源那一页 (更新订阅、启停数据源). */
    data object OpenSettings : TvSourceAction

    data object ToggleEpisodeFilter : TvSourceAction
    data object ToggleExcluded : TvSourceAction

    /** 源那一栏: 展开 / 收起查完没结果的源 (见 [TvSourceNav.showEmptySources]). */
    data object ToggleEmptySources : TvSourceAction

    /** 进入一层 (筛选取值 / 手动查找的数据源与线路). */
    data class Open(val drill: TvSourceDrill) : TvSourceAction

    /** 打开筛选弹窗 (表头的「筛选」, 取值见 [TvSourcePanelContent.filter]). */
    data object OpenFilter : TvSourceAction

    /**
     * 打开 [rowId] 那一行的详情弹窗; [inRail] = 那一行在左栏. [railKey] = 右栏的行属于左栏哪一项 (不同在线源的线路 id 会重),
     * 左栏的行为 null. 弹窗里上下键换行就是换成序列里的另一条 (见 [buildTvSourceDetailsSequence]). [followFocus] = 背后面板的焦点跟着弹窗里
     * 看的那一条走 (关掉后落在最后看的那一条); 从表头「正在播放」长按开的不跟, 焦点留在「正在播放」上.
     */
    data class ShowDetails(
        val rowId: String,
        val inRail: Boolean,
        val railKey: String? = null,
        val followFocus: Boolean = true,
    ) : TvSourceAction

    /** 选一个筛选取值; [value] = null 是「全部」. */
    data class PickFilter(val filter: TvSourceFilter, val value: String?) : TvSourceAction

    data class Cache(val media: Media) : TvSourceAction
    data class ExcludeAlliance(val alliance: String) : TvSourceAction

    data class ManualSelectSource(val instanceId: String) : TvSourceAction
    data object ManualEditKeyword : TvSourceAction
    data object ManualRetry : TvSourceAction
    data class ManualOpenSubject(val subject: BrowseSubject) : TvSourceAction
    data object ManualCloseSubject : TvSourceAction

    /** 退出右栏进去的那一层 ([TvSourceDrill]), 同在里面按返回键; 只有触屏上的「返回」胶囊用 (见 [TvSourcePanelInput.drillBack]). */
    data object CloseDrill : TvSourceAction
    data class ManualSelectChannel(val index: Int) : TvSourceAction
    data class ManualSetRemember(val remember: Boolean) : TvSourceAction
    data class ManualPlay(val episodeIndex: Int) : TvSourceAction
}

/**
 * 面板自己的导航状态.
 *
 * @property railKey 胶囊行选中的那一项 (内容跟着它); null = 还没定, 按正在播放的资源落. 也可以是一个在线源 (`web:`), 落到它所在的组与它.
 * @property sourceKey 源那一栏选中的源 (`web:` + 实例 id); null = 按落点规则 (这一组上次停的 → 正在播的 → 第一个有结果的).
 * @property groupSources 各组上次停的源 (组 → 源).
 * @property drill 右栏进去的那一层; null = 右栏本身.
 * @property frozenOrder 用户正在右栏里按键时钉住的行序 (见 [applyFrozenOrder]); null = 不钉.
 */
@Immutable
data class TvSourceNav(
    val railKey: String? = null,
    val sourceKey: String? = null,
    val groupSources: Map<String, String> = emptyMap(),
    val drill: TvSourceDrill? = null,
    val showExcluded: Boolean = false,
    /** 源那一栏里查完没结果的源展开着 (默认折成最后一行「没有结果的 N 个」). */
    val showEmptySources: Boolean = false,
    /**
     * 刚按了「继续查」的源 (`web:` + 实例 id): 焦点多半就在它上面, 它查完没结果也留在原处, 不折; 换到别的源 / 别的组、开关「没有结果」就不留了.
     */
    val keepInPlace: String? = null,
    val frozenOrder: List<String>? = null,
)

/**
 * 拼面板用的上游状态快照.
 *
 * @property manual 手动查找; null = 宿主没有手动查找 (左栏没有这一项).
 * @property fullSearch 「完整搜索」开关的值; null = 不显示 (设置里开了始终完整搜索, 或宿主没有这个开关).
 * @property canEditKeywords 宿主能改搜索词.
 * @property canCache 资源菜单里给不给「缓存这一条」.
 * @property canOpenDownloads 左栏给不给「下载」(这一集的缓存 + 去缓存页); 缓存页自己开的面板不给.
 * @property canOpenSettings 表头最右边给不给「数据源设置」(齿轮, 去设置里的数据源那一页).
 * @property downloads 这一集的缓存 (已下完的和正在下的), 「下载」那一项的分支列的就是它们.
 * @property playbackDiskCache 设置里「边下边播」开着 (在线播放时看过的部分存在本机, 不是下载).
 * @property sourceTypes 各数据源实例 (按实例 id) 的类型与在数据源设置里的顺序; 没有的归「在线」、排在最后.
 * @property playback 在播的那一条眼下的状态, 见 [TvSourcePlayback].
 * @property drillBack 右栏进了一层 ([TvSourceNav.drill]) 时顶上多一颗「返回」胶囊: 平板模式 (触屏) 下的缓存页选源没有返回键可按.
 */
@Immutable
data class TvSourcePanelInput(
    val selector: MediaSelectorState.Presentation,
    val bt: BtListPresentation,
    val sources: MediaSourceResultListPresentation,
    val manual: ManualBrowsePresentation?,
    val fullSearch: Boolean?,
    val canEditKeywords: Boolean,
    val canCache: Boolean,
    val nowMillis: Long,
    val canOpenDownloads: Boolean = false,
    val canOpenSettings: Boolean = false,
    val downloads: List<TvSourceCacheItem> = emptyList(),
    val playbackDiskCache: Boolean = false,
    val sourceTypes: Map<String, TvSourceType> = emptyMap(),
    val playback: TvSourcePlayback = TvSourcePlayback.Normal,
    val drillBack: Boolean = false,
    /** 在播的那一条放的是网盘转码后的视频 (见 TranscodedPlaybacks) */
    val transcoded: Boolean = false,
)

/**
 * 在播的那一条眼下怎么样 (表头「正在播放」的右端): 出错了 / 卡着缓冲 (挂了一阵) 时写出来, 让人知道为什么要换.
 * [Pending] = 还说不准: 面板打开时正在缓冲, 缓冲要挂满一阵才算数, 这之前右端空着 (标题照写、照常能按).
 */
enum class TvSourcePlayback { Pending, Normal, Buffering, Failed }

/**
 * 一个数据源实例的类型 ([factoryId], 类型名 [factoryName]) 与它在数据源设置里排第几 ([order]).
 * [local]: 资源在本机或局域网 (本地文件夹、局域网里的 WebDAV), 不论类型都归「本地」那一组.
 */
@Immutable
data class TvSourceType(val factoryId: String, val factoryName: String, val order: Int, val local: Boolean = false)

/**
 * 在线源的一组 (胶囊行的一颗): [factoryIds] 是归进这一组的数据源类型, [title] 取组名.
 */
internal class TvSourceGroupSpec(
    val key: String,
    val factoryIds: Set<FactoryId>,
    val icon: TvSourceRowIcon,
    val title: (TvSourceStrings) -> String,
)

/**
 * 在线源按类型怎么分组, 按表里的顺序排在胶囊行上. 新的数据源类型要归进已有的组就把它加进那一组的 [TvSourceGroupSpec.factoryIds];
 * 表里没有的类型各成一组 (名字用类型名, 排在表里这几组后面). 「本地」那一组不按类型, 收 [TvSourceType.local] 的源,
 * 能去缓存页时「下载」也在它的源那一栏里 (排第一), 整组排在胶囊行最前面 (见 buildTvSourcePanel).
 */
internal val TV_SOURCE_GROUPS: List<TvSourceGroupSpec> = listOf(
    TvSourceGroupSpec(TvSourceRailKeys.GROUP_LOCAL, emptySet(), TvSourceRowIcon.Local) { it.groupLocal },
    TvSourceGroupSpec(
        TvSourceRailKeys.GROUP_DRIVE,
        setOf(CloudDriveMediaSource.FactoryId, CloudDriveShareSearchMediaSource.FactoryId, CloudDriveAddedShareMediaSource.FactoryId),
        TvSourceRowIcon.Drive,
    ) { it.groupDrive },
    TvSourceGroupSpec(
        TvSourceRailKeys.GROUP_ONLINE,
        setOf(RuleMediaSource.FactoryId, SelectorMediaSource.FactoryId, JsonApiMediaSource.FactoryId),
        TvSourceRowIcon.Source,
    ) { it.groupOnline },
    TvSourceGroupSpec(
        TvSourceRailKeys.GROUP_DIRECT,
        setOf(RssMediaSource.FactoryId, DirectApiMediaSource.FactoryId),
        TvSourceRowIcon.Link,
    ) { it.groupDirect },
)

/** 在线源归哪一组 (见 [TV_SOURCE_GROUPS]); 本机、局域网的归「本地」, 不知道类型的归「在线」. */
internal fun tvSourceGroupKey(type: TvSourceType?): String {
    if (type?.local == true) return TvSourceRailKeys.GROUP_LOCAL
    val factoryId = type?.factoryId ?: return TvSourceRailKeys.GROUP_ONLINE
    return TV_SOURCE_GROUPS.firstOrNull { spec -> spec.factoryIds.any { it.value == factoryId } }?.key
        ?: (TvSourceRailKeys.GROUP_PREFIX + factoryId)
}

/**
 * 这一集的一条缓存 (见 [TvSourcePanelInput.downloads]): [origin] 是缓存的来源资源, [percent] 下了多少 (0..100), [finished] 下完了没有.
 * 要播的是选择器里对应的那条本地缓存资源, 按 [cacheId] / 来源资源对上 (见 [downloadsPane]).
 */
@Immutable
data class TvSourceCacheItem(val cacheId: String, val origin: Media, val percent: Int, val finished: Boolean)

/** 面板里的一个位置: 胶囊 [railKey]; 源那一栏的 [sourceKey] (焦点在胶囊上时为 null); 列表里的 [rowId] (不在列表里时为 null). */
@Immutable
data class TvSourceFocusPosition(val railKey: String, val sourceKey: String?, val rowId: String?)

/**
 * 按返回关面板时停的地方, 再打开时原样回去: 胶囊行选中 [railKey] 那一项, 焦点在它的胶囊上 ([headerId] 非 null 时在表头那一颗上), 下面收着;
 * [content] 是那一项内容里最后停的, 从胶囊进去时落回那里 (没进过为 null).
 */
@Immutable
data class TvSourceResumePoint(val railKey: String?, val headerId: String?, val content: TvSourceFocusPosition?)

/**
 * 表头上的「正在播放」: [row] 写着在播的是哪个源的哪一条 (行首是正在播放的图标, 右端是分辨率), 确定跳到 [target] —— 那一组、那个源、那一行.
 * 在播的那条在面板里找不到 (手动查找播的…) 时 [target] 为 null. [failed] = 播不了了 (右端红字写着), 打开面板直接落在胶囊行上 —— 反正要换.
 */
@Immutable
data class TvSourceNowPlaying(val row: TvSourceRow, val target: TvSourceFocusPosition?, val failed: Boolean = false)

/** 右栏: [key] 变了就是换了一屏内容 (视图据此复位滚动与焦点), 同一屏里只是行变了. */
@Immutable
data class TvSourceRight(
    val key: String,
    val title: String? = null,
    val pills: List<TvSourceRow> = emptyList(),
    val rows: List<TvSourceRow> = emptyList(),
    val columns: Int = 1,
    /** 进列表时的落点 (选项列表的当前值); null = 第一条可聚焦的. 资源列表 (在线源、BT、下载) 不给: 在播的那一条按表头的「正在播放」回. */
    val focusId: String? = null,
    /** 标题普遍很长 (BT 资源、下载、一个文件一行的在线源): 列表占满宽度 (有源那一栏时占满它右边); 其余按内容定宽. */
    val wide: Boolean = false,
)

@Immutable
data class TvSourcePanelContent(
    val status: String,
    val rail: List<TvSourceRow>,
    /** 胶囊行选中的那一项 ([TvSourceNav.railKey] 生效后的值; 选的是一个在线源时是它所在的组). */
    val railKey: String?,
    /** 选中的组里的各个源 (源那一栏); 空 = 没有这一栏 (BT、下载、只有一个源的组…), 内容直接在胶囊行下面. */
    val sources: List<TvSourceRow> = emptyList(),
    /** [right] 是哪个在线源的 (源那一栏选中的, 或只有一个源的组里的那个); 选的不是在线源的组为 null. */
    val sourceKey: String? = null,
    /** 各在线源 (`web:` + 实例 id) 在哪一组 (详情弹窗换到别的源时, 视图据此连胶囊行一起换). */
    val sourceGroups: Map<String, String> = emptyMap(),
    /**
     * [sources] 里进得去的源 (条目里有能选的行): 条目里上下走到头跨到相邻的源时跳过别的, 源那一栏按右进不去就到右边的胶囊.
     */
    val enterableSources: Set<String> = emptySet(),
    val right: TvSourceRight,
    /** 筛选弹窗的内容 (分组小标题 + 取值, 见 [filterOptions]); 空 = 没东西可筛 (表头没有「筛选」). */
    val filter: List<TvSourceRow> = emptyList(),
    /** 表头上的「正在播放」; null = 还没有在播的. */
    val nowPlaying: TvSourceNowPlaying? = null,
)

/**
 * 面板上的全部文案, 由 Compose 一次解析好传进来. 带 `%1$d` / `%1$s` 的是格式串.
 */
@Immutable
data class TvSourceStrings(
    val searching: String,
    val searched: String,
    val bt: String,
    val manual: String,
    val failed: String,
    val refresh: String,
    val fullSearch: String,
    val on: String,
    val off: String,
    val keywords: String,
    val playing: String,
    val line: String,
    val loading: String,
    val noResult: String,
    val captchaRequired: String,
    val captchaAction: String,
    val captchaHint: String,
    val captchaUnsupported: String,
    val resolvingCaptcha: String,
    val rateLimited: String,
    val rateLimitedHint: String,
    /** 限流倒计时走完、自动重试也没过: 不再自动重试, 等用户按重试. */
    val rateLimitedExpired: String,
    val rateLimitedExpiredHint: String,
    val failedState: String,
    val retry: String,
    val retryHint: String,
    val disabled: String,
    val episodeFilter: String,
    val allEpisodes: String,
    val resolution: String,
    val subtitle: String,
    val alliance: String,
    val source: String,
    val all: String,
    val showExcluded: String,
    val hideExcluded: String,
    val hiddenByFilter: String,
    val sourcesCount: String,
    val cached: String,
    val pack: String,
    val noSubtitle: String,
    val btLoading: String,
    val btEmpty: String,
    val menuCache: String,
    val menuExclude: String,
    val pick: String,
    val open: String,
    val navHint: String,
    val labelStatus: String,
    val labelLines: String,
    val labelSource: String,
    val labelSize: String,
    val labelDate: String,
    val labelEpisodes: String,
    val labelSources: String,
    val labelKind: String,
    val labelLink: String,
    val labelError: String,
    val labelEpisode: String,
    val statusDone: String,
    val statusSearching: String,
    val kindWeb: String,
    val kindBt: String,
    val kindCache: String,
    val manualSource: String,
    val manualKeyword: String,
    val manualSearching: String,
    val manualFailed: String,
    val manualEmpty: String,
    val manualNoSources: String,
    val manualChannel: String,
    val manualRemember: String,
    val manualBack: String,
    val manualLoadingEpisodes: String,
    val manualNoEpisodes: String,
    val reasonEpisodeMismatch: String,
    val reasonBelowPreference: String,
    val reasonNoSubtitle: String,
    val reasonSingleEpisode: String,
    val reasonUnsupported: String,
    val reasonSeasonMismatch: String,
    val reasonTitleMismatch: String,
    val reasonCacheNotReady: String,
    val reasonExcludedAlliance: String,
    val reasonExcludedTitle: String,
    val reasonPublishedBeforeAiring: String,
    val reasonVolumeEpisodesUnknown: String,
    val downloads: String,
    val downloadsOpen: String,
    val downloadCaching: String,
    val downloadsEmpty: String,
    val downloadsEmptyDiskCache: String,
    val reasonFuzzyTitle: String,
    val reasonEpisodeUnknown: String,
    val showOthers: String,
    val hideOthers: String,
    val railOthers: String,
    val webNoExact: String,
    val episodesSeason: String,
    val episodesWholeSeason: String,
    val filter: String,
    /** 没登录网盘的数据源胶囊右端. */
    val driveNotLoggedIn: String,
    val driveLoginAction: String,
    val driveLoginHint: String,
    /** 站点在拦请求、冷却中 (查询失败那一组, 见 SiteCoolingException), 参数是冷却到的时刻: 「网站在拦请求，%1$s 前先不查；按确定照查」 */
    val siteCooling: String,
    /** 在线源各组的名字 (见 [tvSourceGroupKey]; 其余类型用类型名). */
    val groupLocal: String,
    val groupDrive: String,
    val groupOnline: String,
    val groupDirect: String,
    /** 源那一栏最后一行: 「没有结果的 %1$d 个」/ 展开后「收起没有结果的 %1$d 个」. */
    val emptySources: String,
    val hideEmptySources: String,
    /** 「正在播放」右端: 播不了了 / 卡着缓冲. */
    val playbackFailed: String,
    val playbackBuffering: String,
    /** 表头最右边齿轮的名字 (只画图标, 名字给无障碍与详情用). */
    val settings: String,
    /** 有数据源被暂停时 (见设置「完整搜索」) 表头状态卡片「已暂停 · 已查 %1$d/%2$d」与「完整搜索」右端的「已暂停」. */
    val searchPaused: String,
    val fullSearchPaused: String,
    /** 选中被暂停、还没结果的源时右边那一行: 「继续查这个源」与说明「开播后为了不卡画面暂停了…」. */
    val resumeSource: String,
    val pausedHint: String,
    /** 并列几项之间的分隔 (「、」「, 」). */
    val listSeparator: String,
    /** 「正在播放」的源名后面: 放的是网盘转码后的视频. */
    val transcoded: String,
    val details: MediaDetailsStrings,
    val timeZone: TimeZone,
    /** 发布日期是这一年的只写月日 ([formatPublishedDate]). */
    val currentYear: Int = Clock.System.now().toLocalDateTime(timeZone).year,
) {
    fun exclusion(exclusion: BtRowExclusion): String = when (exclusion) {
        BtRowExclusion.BelowPreference -> reasonBelowPreference
        is BtRowExclusion.Reason -> when (exclusion.reason) {
            is MediaExclusionReason.EpisodeMismatch -> reasonEpisodeMismatch
            MediaExclusionReason.MediaWithoutSubtitle -> reasonNoSubtitle
            is MediaExclusionReason.SingleEpisodeForCompleteSubject -> reasonSingleEpisode
            MediaExclusionReason.UnsupportedByPlatformPlayer -> reasonUnsupported
            MediaExclusionReason.FromSequelSeason, MediaExclusionReason.FromSeriesSeason -> reasonSeasonMismatch
            MediaExclusionReason.SubjectNameMismatch -> reasonTitleMismatch
            MediaExclusionReason.CacheNotReady -> reasonCacheNotReady
            MediaExclusionReason.ExcludedAlliance -> reasonExcludedAlliance
            MediaExclusionReason.ExcludedTitle -> reasonExcludedTitle
            MediaExclusionReason.PublishedBeforeAiring -> reasonPublishedBeforeAiring
            MediaExclusionReason.UnknownVolumeEpisodes -> reasonVolumeEpisodesUnknown
        }
    }
}

/**
 * BT 与缓存里的一行: 同一个种子 (infohash 相同, 同一个发布被几个站点收录) 合成一组, 播放组里第一条 (排序最靠前的).
 * 下载速度只看种子的做种情况, 与从哪个站点拿到链接无关. 认不出种子的不合并: 标题相同的也可能是重新压制后用原标题再发的另一个种子.
 */
@Immutable
data class TvBtGroup(
    val key: String,
    val rows: List<BtRow>,
) {
    val first: BtRow get() = rows.first()
    val isSelected: Boolean get() = rows.any { it.isSelected }
    val sourceIds: List<String> get() = rows.map { it.media.mediaSourceId }.distinct()
}

/** 按种子合并 [rows] (保持首次出现的顺序). */
fun groupBtRows(rows: List<BtRow>): List<TvBtGroup> {
    val groups = LinkedHashMap<String, MutableList<BtRow>>()
    for (row in rows) {
        groups.getOrPut(btGroupKey(row.media)) { ArrayList(2) }.add(row)
    }
    return groups.map { (key, list) -> TvBtGroup(key, list) }
}

/** 合并用的键: 本地缓存按资源 id (每条缓存都是单独的一份), 其余按种子 ([torrentHashOf]), 认不出种子的按资源 id. */
internal fun btGroupKey(media: Media): String =
    if (media.kind == MediaSourceKind.LocalCache) "cache:" + media.mediaId
    else torrentHashOf(media)?.let { "btih:$it" } ?: ("media:" + media.mediaId)

/**
 * 用户正在右栏里按键时钉住行序: [frozen] 里有的按它的顺序排, 新来的追加在后面 (保持 [rows] 里的先后), 没了的去掉.
 * 不钉的话搜索途中结果一到列表就重排, 正要按的那一行被挤到别处 (焦点按 id 跟着它走, 但用户看到的是整页在跳).
 */
fun applyFrozenOrder(rows: List<TvSourceRow>, frozen: List<String>?): List<TvSourceRow> {
    if (frozen == null) return rows
    val byId = rows.associateBy { it.id }
    val result = ArrayList<TvSourceRow>(rows.size)
    val placed = HashSet<String>()
    for (id in frozen) {
        val row = byId[id] ?: continue
        result.add(row)
        placed.add(id)
    }
    for (row in rows) {
        if (row.id !in placed) result.add(row)
    }
    return result
}

/** 拼出整个面板. 见文件头. */
fun buildTvSourcePanel(input: TvSourcePanelInput, nav: TvSourceNav, strings: TvSourceStrings): TvSourcePanelContent {
    val selected = input.selector.selected
    val webSources = input.selector.webSources
    val groups = webGroupsOf(input, strings)
    val liveWebSources = groups.flatMap { it.sources }
    val failedSources = failedSourcesOf(input)
    val hasBt = input.sources.btSources.isNotEmpty() || input.bt.totalCount > 0
    val manual = input.manual?.takeIf { it.isPlaceholder || it.sources.isNotEmpty() }

    val playingWebSource = webSources.firstOrNull { source -> source.channels.any { it.original == selected } }
        ?: liveWebSources.firstOrNull { source ->
            selected != null && selected.kind == MediaSourceKind.WEB && selected.mediaSourceId == source.mediaSourceId
        }
    val playingInBt = selected != null &&
            (selected.kind == MediaSourceKind.BitTorrent || selected.kind == MediaSourceKind.LocalCache)
    // 分辨率 / 字幕筛选对 BT 与一个文件一行的在线源生效 (见 TvSourcePanelFilters); 只有线路式的在线源时没东西可筛, 左栏不列「筛选」
    val fileSources = liveWebSources.mapNotNull { webFilesOf(it, input, strings) }
    val filterable = hasBt || fileSources.isNotEmpty()

    // 「本地」那一组 (本机、局域网上的文件) 有源时排第一个, 能去缓存页时「下载」是它源那一栏的第一行 (都是不用从网上找的)
    val localGroup = groups.firstOrNull { it.key == TvSourceRailKeys.GROUP_LOCAL }
    val downloadsInLocal = localGroup != null && input.canOpenDownloads

    val rail = buildList {
        // 「下载」排第一个, 挨着「BT 与缓存」: 这一集的缓存在它下面一眼看全 (不用逐个数据源翻), 去缓存页下别的集也从这儿走
        if (localGroup != null) {
            val playing = playingWebSource != null && localGroup.contains(playingWebSource)
            add(groupRailRow(localGroup, playing, input, strings, downloads = if (downloadsInLocal) input.downloads.count { it.finished } else 0))
        } else if (input.canOpenDownloads) {
            add(downloadsRow(input, strings))
        }
        if (hasBt) {
            val btWorking = input.sources.btSources.any { it.isWorking }
            add(
                TvSourceRow(
                    id = TvSourceRailKeys.BT,
                    style = TvSourceRowStyle.Rail,
                    title = strings.bt,
                    icon = TvSourceRowIcon.Torrent,
                    selected = playingInBt,
                    playing = playingInBt,
                    trailing = if (btWorking && input.bt.included.isEmpty()) "" else countWithBest(input.bt.included.size, input.bt.included.map { it.media }),
                    loading = btWorking && input.bt.included.isEmpty(),
                    badges = tvSourceBestPictureBadges(input.bt.included.map { it.media }),
                ),
            )
        }
        val topGroup = hasBt || input.canOpenDownloads || localGroup != null
        groups.filter { it !== localGroup }.forEachIndexed { index, group ->
            val row = groupRailRow(group, playing = playingWebSource != null && group.contains(playingWebSource), input, strings)
            add(if (index == 0 && topGroup) row.copy(dividerAbove = true) else row)
        }
        if (failedSources.isNotEmpty()) {
            add(
                TvSourceRow(
                    id = TvSourceRailKeys.FAILED,
                    style = TvSourceRowStyle.Rail,
                    title = strings.failed,
                    icon = TvSourceRowIcon.Warning,
                    trailing = failedSources.size.toString(),
                    dimmed = true,
                    dividerAbove = true,
                ),
            )
        }
        // 手动查找在查询失败下面: 往下跨数据源时 (BT → 下载 → 各在线源 → 查询失败) 一路都是有右栏的, 它与几个操作挨着
        if (manual != null) {
            add(
                TvSourceRow(
                    id = TvSourceRailKeys.MANUAL,
                    style = TvSourceRowStyle.Rail,
                    title = strings.manual,
                    icon = TvSourceRowIcon.Search,
                    dividerAbove = failedSources.isEmpty() && (topGroup || groups.isNotEmpty()),
                ),
            )
        }
        add(
            TvSourceRow(
                id = TvSourceRailKeys.ACTION_REFRESH,
                style = TvSourceRowStyle.Rail,
                title = strings.refresh,
                icon = TvSourceRowIcon.Refresh,
                dividerAbove = true,
                action = TvSourceAction.Refresh,
            ),
        )
        input.fullSearch?.let { full ->
            add(
                TvSourceRow(
                    id = TvSourceRailKeys.ACTION_FULL_SEARCH,
                    style = TvSourceRowStyle.Rail,
                    title = strings.fullSearch,
                    icon = TvSourceRowIcon.Search,
                    // 没开、又有被暂停的源: 写「已暂停」, 按它继续查完
                    trailing = when {
                        full -> strings.on
                        input.sources.pausedSourceCount > 0 -> strings.fullSearchPaused
                        else -> strings.off
                    },
                    accent = if (full) TvSourceAccent.Attention else TvSourceAccent.None,
                    action = TvSourceAction.SetFullSearch(!full),
                ),
            )
        }
        if (input.canEditKeywords) {
            add(
                TvSourceRow(
                    id = TvSourceRailKeys.ACTION_KEYWORDS,
                    style = TvSourceRowStyle.Rail,
                    title = strings.keywords,
                    icon = TvSourceRowIcon.Edit,
                    action = TvSourceAction.EditKeywords,
                ),
            )
        }
        // 表头最右边: 去设置里的数据源那一页 (更新订阅之类)
        if (input.canOpenSettings) {
            add(
                TvSourceRow(
                    id = TvSourceRailKeys.ACTION_SETTINGS,
                    style = TvSourceRowStyle.Rail,
                    title = strings.settings,
                    icon = TvSourceRowIcon.Settings,
                    action = TvSourceAction.OpenSettings,
                ),
            )
        }
    }.let { if (filterable) it.withFilterRow(filterRailRow(input, strings)) else it }

    // 落点: 用户选过的 (还在) → 正在播放的资源所在的组 → 第一项 (不按有没有结果跳: 跳过的那几颗用户会翻回去看为什么). 表头的命令 (「筛选」与几个操作) 不当落点
    val playingGroup = playingWebSource?.takeIf { !it.isError }?.let { playing -> groups.firstOrNull { it.contains(playing) } }
    val playingKey = when {
        playingGroup != null -> playingGroup.key
        playingInBt && hasBt -> TvSourceRailKeys.BT
        else -> null
    }
    // 要落到某个在线源 (落回上次停的源、详情弹窗换到别的源): 落它所在的组与它
    val navSource = nav.railKey?.takeIf { it.startsWith(TvSourceRailKeys.WEB_PREFIX) }
        ?.let { key -> liveWebSources.firstOrNull { TvSourceRailKeys.web(it.instanceId) == key } }
    // 要落到「下载」(详情弹窗跟过去、上次停在那儿) 而它在「本地」那一组里: 落那一组
    val navRailKey = navSource?.let { source -> groups.first { it.contains(source) }.key }
        ?: nav.railKey?.let { if (it == TvSourceRailKeys.DOWNLOADS && downloadsInLocal) TvSourceRailKeys.GROUP_LOCAL else it }
    val railKey = navRailKey?.takeIf { key -> !isCommandKey(key) && rail.any { it.id == key } }
        ?: playingKey
        ?: rail.firstOrNull { !isCommandKey(it.id) }?.id

    // 组里的源: 指定的 → 这一组上次停的 (回到上次到过的地方) → 源那一栏的第一行 (「本地」组里是「下载」, 否则没折进「没有结果」的第一个;
    // 还在查、被暂停的也不跳过, 跳过一个用户会翻回去看为什么) → 第一个. 在播的组也一样: 要回在播的那一条按表头的「正在播放」(落到那个源与那一行)
    val group = groups.firstOrNull { it.key == railKey }
    val withDownloads = group != null && group === localGroup && downloadsInLocal
    val explicit = navSource?.let { TvSourceRailKeys.web(it.instanceId) } ?: nav.sourceKey ?: nav.railKey?.takeIf { it == TvSourceRailKeys.DOWNLOADS }
    val remembered = group?.let { nav.groupSources[it.key] }
    val sourceKey = when {
        group == null -> null
        withDownloads && explicit == TvSourceRailKeys.DOWNLOADS -> TvSourceRailKeys.DOWNLOADS
        group.find(explicit) != null -> explicit
        withDownloads && remembered == TvSourceRailKeys.DOWNLOADS -> TvSourceRailKeys.DOWNLOADS
        group.find(remembered) != null -> remembered
        withDownloads -> TvSourceRailKeys.DOWNLOADS
        else -> TvSourceRailKeys.web((group.sources.firstOrNull { !input.isEmptySource(it, strings) } ?: group.sources.first()).instanceId)
    }
    val source = group?.find(sourceKey)
    // 源那一栏: 有结果的 (与还在查、要处理的) 按设置里的顺序在前, 查完没结果的折成最后一行, 展开了跟在它后面.
    // 刚按了「继续查」的那个 (焦点多半就在它上面) 查完没结果也留在原处, 换到别的源后再折 —— 不在焦点底下抽走一行 (见 [TvSourceNav.keepInPlace]).
    // 只留这一种: 在展开的那段里选中没结果的源再收起, 它照常折回去, 不挪到上面
    val keep = sourceKey?.takeIf { it == nav.keepInPlace && !nav.showEmptySources }
    val sources = if (group != null && (group.sources.size > 1 || withDownloads)) {
        val (empty, rest) = group.sources.partition { input.isEmptySource(it, strings) && TvSourceRailKeys.web(it.instanceId) != keep }
        fun row(source: WebSource) = webRailRow(source, playing = playingWebSource?.instanceId == source.instanceId, input, strings)
        buildList {
            if (withDownloads) add(downloadsRow(input, strings))
            rest.forEach { add(row(it)) }
            if (empty.isNotEmpty()) {
                add(
                    TvSourceRow(
                        id = TvSourceRailKeys.EMPTY_SOURCES,
                        style = TvSourceRowStyle.Rail,
                        title = (if (nav.showEmptySources) strings.hideEmptySources else strings.emptySources).tvFormat(empty.size),
                        dimmed = true,
                        action = TvSourceAction.ToggleEmptySources,
                    ),
                )
                if (nav.showEmptySources) empty.forEach { add(row(it)) }
            }
        }
    } else {
        emptyList()
    }

    // 选中的源折进了「没有结果的 N 个」、源那一栏里看不见它 (在展开的那段里选中再收起): 右边空着, 不把它的「没有找到资源」挂在顶上
    val sourceHidden = sources.isNotEmpty() && sources.none { it.id == sourceKey }
    val right = when {
        railKey == null -> TvSourceRight(key = "empty")
        sourceKey == TvSourceRailKeys.DOWNLOADS -> downloadsPane(input, strings)
        source != null && sourceKey != null -> if (sourceHidden) TvSourceRight(key = sourceKey) else webPane(sourceKey, source, input, strings, nav)
        group != null -> TvSourceRight(key = railKey)
        railKey == TvSourceRailKeys.BT -> btPane(input, nav, strings)
        railKey == TvSourceRailKeys.DOWNLOADS -> downloadsPane(input, strings)
        railKey == TvSourceRailKeys.MANUAL -> manualPane(manual ?: ManualBrowsePresentation.Empty, nav, strings)
        railKey == TvSourceRailKeys.FAILED -> failedPane(failedSources, strings)
        else -> TvSourceRight(key = railKey)
    }

    val nowPlaying = selected?.let { media ->
        // 在播的那一条在哪一屏、哪一行: 眼前就是那一屏时直接取它的行, 否则按刚切过去时的样子拼
        val (target, sourceLabel, playingRow) = when {
            playingGroup != null && playingWebSource != null -> {
                val key = TvSourceRailKeys.web(playingWebSource.instanceId)
                val rows = if (key == sourceKey) right.rows else playingGroup.find(key)?.let { webPane(key, it, input, strings).rows }.orEmpty()
                val row = rows.firstOrNull { it.playing }
                Triple(TvSourceFocusPosition(playingGroup.key, key, row?.id), playingWebSource.name, row)
            }

            playingInBt && hasBt -> {
                val rows = if (right.key == TvSourceRailKeys.BT) right.rows else btPane(input, TvSourceNav(railKey = TvSourceRailKeys.BT), strings).rows
                val row = rows.firstOrNull { it.playing }
                val label = if (media.kind == MediaSourceKind.LocalCache) strings.kindCache else sourceName(media.mediaSourceId, input.sources)
                Triple(TvSourceFocusPosition(TvSourceRailKeys.BT, null, row?.id), label, row)
            }

            else -> Triple(null, sourceName(media.mediaSourceId, input.sources), null)
        }
        TvSourceNowPlaying(
            row = TvSourceRow(
                id = TvSourceRailKeys.NOW_PLAYING,
                style = TvSourceRowStyle.Rail,
                title = listOf(sourceLabel, if (input.transcoded) strings.transcoded else "", playingRow?.title ?: media.originalTitle).filter { it.isNotBlank() }.joinToString(" · "),
                trailing = when (input.playback) {
                    TvSourcePlayback.Failed -> strings.playbackFailed
                    TvSourcePlayback.Buffering -> strings.playbackBuffering
                    TvSourcePlayback.Normal -> media.properties.resolution.let { resolutionOf(it)?.displayName ?: it }
                    TvSourcePlayback.Pending -> ""
                },
                accent = when (input.playback) {
                    TvSourcePlayback.Failed -> TvSourceAccent.Error
                    TvSourcePlayback.Buffering -> TvSourceAccent.Attention
                    TvSourcePlayback.Normal, TvSourcePlayback.Pending -> TvSourceAccent.None
                },
                icon = TvSourceRowIcon.Playing,
                // 长按: 那一条的详情 (同在它那一屏里长按), 只开弹窗, 焦点不跳过去
                longAction = if (playingRow?.details != null && target != null) {
                    TvSourceAction.ShowDetails(playingRow.id, inRail = false, railKey = target.sourceKey ?: target.railKey, followFocus = false)
                } else {
                    null
                },
            ),
            target = target,
            failed = input.playback == TvSourcePlayback.Failed,
        )
    }

    val status = when {
        input.sources.anyLoading -> strings.searching.tvFormat(input.sources.finishedSourceCount, input.sources.enabledSourceCount)
        // 开播后暂停的 (设置「完整搜索」不是始终): 别写成「已查询」, 看着像全查完了
        input.sources.pausedSourceCount > 0 -> strings.searchPaused.tvFormat(input.sources.finishedSourceCount, input.sources.enabledSourceCount)
        else -> strings.searched.tvFormat(input.sources.enabledSourceCount)
    }
    return TvSourcePanelContent(
        status = status,
        rail = rail,
        railKey = railKey,
        sources = sources,
        sourceKey = sourceKey,
        sourceGroups = groups.flatMap { g -> g.sources.map { TvSourceRailKeys.web(it.instanceId) to g.key } }.toMap() +
            (if (downloadsInLocal) mapOf(TvSourceRailKeys.DOWNLOADS to TvSourceRailKeys.GROUP_LOCAL) else emptyMap()),
        enterableSources = if (sources.isEmpty() || group == null) {
            emptySet()
        } else {
            group.sources.mapNotNullTo(HashSet()) { s ->
                val key = TvSourceRailKeys.web(s.instanceId)
                val rows = if (key == sourceKey) right.rows else webPane(key, s, input, strings).rows
                key.takeIf { rows.any { it.focusable } }
            }.apply { if (withDownloads) add(TvSourceRailKeys.DOWNLOADS) }
        },
        right = right.copy(
            rows = applyFrozenOrder(right.rows, nav.frozenOrder),
            pills = if (input.drillBack && nav.drill != null) listOf(drillBackPill(strings)) + right.pills else right.pills,
        ),
        filter = if (filterable) filterOptions(input, fileSources.flatMap { it.matched }, strings) else emptyList(),
        nowPlaying = nowPlaying,
    )
}

/** 右栏里层顶上的「返回」胶囊 (见 [TvSourcePanelInput.drillBack]), 样子同手动查找条目页的「返回」. */
private fun drillBackPill(strings: TvSourceStrings) = TvSourceRow(
    id = "pill:drill-back",
    style = TvSourceRowStyle.Pill,
    title = strings.manualBack,
    action = TvSourceAction.CloseDrill,
)

/**
 * 查询失败的源 (本地缓存除外): 收进左栏「查询失败」那一项. 没登录网盘的不算 (胶囊照常列, 见 [driveLoginOf]);
 * 配对的手机、平板不在 (没开 Izuko、不在家) 是平常事, 也不算.
 */
private fun failedSourcesOf(input: TvSourcePanelInput): List<MediaSourceResultPresentation> =
    input.sources.list.filter {
        it.isFailedOrAbandoned && it.kind != MediaSourceKind.LocalCache && it.state.cloudDriveLoginRequired == null && !TvDownloadedMedia.isSource(it.mediaSourceId)
    }

/** [instanceId] 这个数据源因为没登录网盘查不了: 那个异常 (带着是哪个网盘); 不是为 null. */
private fun TvSourcePanelInput.driveLoginOf(instanceId: String): CloudDriveAuthException? =
    sources.list.firstOrNull { it.instanceId == instanceId }?.state?.cloudDriveLoginRequired

/** [instanceId] 这个数据源被暂停了 (开播后暂停、还没放开, 见设置「完整搜索」). */
private fun TvSourcePanelInput.isPausedSource(instanceId: String): Boolean =
    sources.list.firstOrNull { it.instanceId == instanceId }?.isPaused == true

/** [source] 被暂停、还没有结果: 源那一栏与胶囊画暂停图标, 不当成「没有结果」. */
private fun TvSourcePanelInput.isPausedWithoutResults(source: WebSource): Boolean =
    source.channels.isEmpty() && isPausedSource(source.instanceId)

/** [source] 查完没有结果 (对不上的结果也没有; 还在查、被暂停、要验证、限流、没登录网盘的不算): 源那一栏把它折到最后. */
private fun TvSourcePanelInput.isEmptySource(source: WebSource, strings: TvSourceStrings): Boolean =
    source.channels.isEmpty() && !source.isLoading && !source.isRateLimited && !source.isCaptchaRequired && !source.isResolvingCaptcha &&
        driveLoginOf(source.instanceId) == null && !isPausedSource(source.instanceId) && webOthersOf(source, this, strings).isEmpty()

/** 胶囊行上的一组在线源 (见 [tvSourceGroupKey]): [sources] 按数据源设置里的顺序. */
private class TvWebGroup(val key: String, val title: String, val icon: TvSourceRowIcon, val sources: List<WebSource>) {
    fun contains(source: WebSource): Boolean = sources.any { it.instanceId == source.instanceId }
    fun find(key: String?): WebSource? = key?.let { k -> sources.firstOrNull { TvSourceRailKeys.web(it.instanceId) == k } }
}

/**
 * 在线源分组: [TV_SOURCE_GROUPS] 里的组按表的顺序, 其后是表里没有的类型 (按设置里第一个源的先后). 查询失败的不在组里 (在「查询失败」那一项),
 * 没登录网盘的照常列, 写「未登录」, 确定就扫码登录. 没有源的组不出.
 */
private fun webGroupsOf(input: TvSourcePanelInput, strings: TvSourceStrings): List<TvWebGroup> {
    val byKey = LinkedHashMap<String, MutableList<WebSource>>()
    allWebSources(input)
        .filterNot { it.isError && input.driveLoginOf(it.instanceId) == null }
        .sortedBy { input.sourceTypes[it.instanceId]?.order ?: Int.MAX_VALUE }
        .forEach { source -> byKey.getOrPut(tvSourceGroupKey(input.sourceTypes[source.instanceId])) { ArrayList() }.add(source) }
    val listed = TV_SOURCE_GROUPS.mapNotNull { spec -> byKey[spec.key]?.let { TvWebGroup(spec.key, spec.title(strings), spec.icon, it) } }
    val others = byKey.filterKeys { key -> TV_SOURCE_GROUPS.none { it.key == key } }.map { (key, sources) ->
        val title = input.sourceTypes[sources.first().instanceId]?.factoryName ?: key.removePrefix(TvSourceRailKeys.GROUP_PREFIX)
        TvWebGroup(key, title, TvSourceRowIcon.Source, sources)
    }
    return listed + others
}

/**
 * 一组的胶囊: 右端是组里有结果的源有几个, 后面跟着一个文件一行的源 (网盘类) 里最高的分辨率 (见 [countWithBest]); 一个都还没有、还有源在查时转圈.
 * 正在播的资源在这一组里时标 [TvSourceRow.playing] (不换图标).
 */
private fun groupRailRow(
    group: TvWebGroup,
    playing: Boolean,
    input: TvSourcePanelInput,
    strings: TvSourceStrings,
    /** 「本地」组里的「下载」: 这一集下完的缓存几条, 算进右端的数目 */
    downloads: Int = 0,
): TvSourceRow {
    val withResults = group.sources.count { it.channels.isNotEmpty() } + downloads
    val loading = withResults == 0 && group.sources.any { it.isLoading }
    // 一条结果都没有、又有源被暂停: 画暂停, 不写「0」(查完没有与还没查完分得开)
    val paused = withResults == 0 && !loading && group.sources.any { input.isPausedSource(it.instanceId) }
    val files = group.sources.flatMap { webFilesOf(it, input, strings)?.matched.orEmpty() }
    return TvSourceRow(
        id = group.key,
        style = TvSourceRowStyle.Rail,
        title = group.title,
        icon = group.icon,
        selected = playing,
        playing = playing,
        trailing = if (loading || paused) "" else countWithBest(withResults, files),
        loading = loading,
        badges = tvSourceBestPictureBadges(files),
        trailingIcon = if (paused) TvSourceRowIcon.Pause else null,
    )
}

/**
 * 胶囊 / 源那一栏右端: 数目, 后面跟着 [media] 里最高的分辨率 (「3 · 4K」), 让人不进去也看得出值不值得换过去. 只看每个文件自己的分辨率
 * (BT、一个文件一行的源); 线路式的在线源的分辨率是数据源配置里写死的默认值, 不算.
 */
private fun countWithBest(count: Int, media: List<Media>): String =
    listOfNotNull(count.toString(), bestResolutionLabel(media)).joinToString(" · ")

/** 详情弹窗里上下键能走到的一条: [railKey] 同 [TvSourceAction.ShowDetails.railKey]. */
@Immutable
data class TvSourceDetailsEntry(val railKey: String?, val rowId: String, val details: TvSourceDetails)

/** [entries] 是按 [inRail] 那一栏拼的 (弹窗刚打开、换栏时要等它跟上). */
@Immutable
data class TvSourceDetailsSequence(val inRail: Boolean, val entries: List<TvSourceDetailsEntry>) {
    /** [target] 在序列里的位置; 不在 (那一行没了 / 序列是另一栏的) 为 -1. */
    fun indexOf(target: TvSourceAction.ShowDetails): Int =
        if (target.inRail != inRail) -1 else entries.indexOfFirst { it.rowId == target.rowId && (inRail || it.railKey == target.railKey) }
}

/**
 * 详情弹窗上下键走的那一串. 源那一栏开的 ([inRail]): 这一组的各个源. 右边开的: **跨数据源连成一串**, 按胶囊行的顺序、组里按源的顺序 ——
 * 这一集的缓存 → BT 与缓存 → 各组各个在线源的条目 → 查询失败的源, 每一屏里的顺序与显示的一致 (眼前这一屏直接取 [content] 的行,
 * 钉住的行序也算; 别的按刚切过去时的样子拼). 手动查找是另一条路 (查的是别的源的条目), 只在它自己那一屏里走.
 */
fun buildTvSourceDetailsSequence(
    input: TvSourcePanelInput,
    strings: TvSourceStrings,
    content: TvSourcePanelContent,
    inRail: Boolean,
): TvSourceDetailsSequence {
    fun entries(railKey: String?, rows: List<TvSourceRow>) =
        rows.mapNotNull { row -> row.details?.let { TvSourceDetailsEntry(railKey, row.id, it) } }
    if (inRail) return TvSourceDetailsSequence(true, entries(null, content.sources))
    if (content.railKey == TvSourceRailKeys.MANUAL) {
        return TvSourceDetailsSequence(false, entries(TvSourceRailKeys.MANUAL, content.right.rows))
    }
    val paneKey = content.sourceKey ?: content.railKey
    val groups = webGroupsOf(input, strings)
    val list = content.rail.filterNot { isCommandKey(it.id) }.flatMap { railRow ->
        val group = groups.firstOrNull { it.key == railRow.id }
        // 「本地」组里排第一的「下载」(见 buildTvSourcePanel)
        val downloads = if (group?.key == TvSourceRailKeys.GROUP_LOCAL && input.canOpenDownloads) listOf(TvSourceRailKeys.DOWNLOADS) else emptyList()
        val keys = group?.sources?.map { TvSourceRailKeys.web(it.instanceId) }?.let { downloads + it } ?: listOf(railRow.id)
        keys.flatMap { key ->
            val rows = when {
                key == paneKey && content.right.key == key -> content.right.rows
                key == TvSourceRailKeys.DOWNLOADS -> downloadsPane(input, strings).rows
                group != null -> group.find(key)?.let { webPane(key, it, input, strings).rows }.orEmpty()
                key == TvSourceRailKeys.BT -> btPane(input, TvSourceNav(railKey = key), strings).rows
                key == TvSourceRailKeys.FAILED -> failedPane(failedSourcesOf(input), strings).rows
                else -> emptyList()
            }
            entries(key, rows)
        }
    }
    return TvSourceDetailsSequence(false, list)
}

private fun webRailRow(source: WebSource, playing: Boolean, input: TvSourcePanelInput, strings: TvSourceStrings): TvSourceRow {
    val nowMillis = input.nowMillis
    val loadingEmpty = source.isLoading && source.channels.isEmpty()
    val driveLogin = input.driveLoginOf(source.instanceId)
    val others = webOthersOf(source, input, strings)
    // 被暂停、还没结果 (连对不上的也没有): 画暂停图标, 不调暗, 不当成没有结果
    val paused = input.isPausedWithoutResults(source) && others.isEmpty()
    var badges = emptyList<TvSourceBadge>()
    val (trailing, accent) = when {
        driveLogin != null -> strings.driveNotLoggedIn to TvSourceAccent.Attention
        source.isCaptchaRequired -> strings.captchaRequired to TvSourceAccent.Attention
        paused -> "" to TvSourceAccent.None
        source.channels.isEmpty() && !source.isLoading && !source.isRateLimited ->
            others.size.takeIf { it > 0 }?.let { strings.railOthers.tvFormat(it) to TvSourceAccent.None }
                ?: (MISSING_VALUE to TvSourceAccent.None)
        source.isRateLimitExpired(nowMillis) -> strings.rateLimitedExpired to TvSourceAccent.None
        source.isRateLimited -> strings.rateLimited.tvFormat(rateLimitSeconds(source.rateLimitedUntilMillis, nowMillis)) to TvSourceAccent.None
        loadingEmpty -> "" to TvSourceAccent.None
        else -> webFilesOf(source, input, strings)
            ?.let {
                badges = tvSourceBestPictureBadges(it.matched)
                countWithBest(partitionByFilters(it.matched, input).first.size, it.matched) to TvSourceAccent.None
            }
            ?: (source.channels.size.toString() to TvSourceAccent.None)
    }
    return TvSourceRow(
        id = TvSourceRailKeys.web(source.instanceId),
        style = TvSourceRowStyle.Rail,
        title = source.name,
        icon = if (TvDownloadedMedia.isSource(source.mediaSourceId)) TvSourceRowIcon.Device else TvSourceRowIcon.Source,
        iconUrl = source.iconUrl.takeIf { it.isNotBlank() },
        selected = playing,
        playing = playing,
        trailing = trailing,
        accent = accent,
        // 查完没有对得上的结果: 调暗 (要验证、限流、没登录的还等着用户处理, 被暂停的还没查完, 不算)
        dimmed = source.channels.isEmpty() && !source.isLoading && !source.isRateLimited && !source.isCaptchaRequired && driveLogin == null && !paused,
        loading = loadingEmpty || source.isResolvingCaptcha,
        // 没登录网盘的胶囊: 确定直接弹扫码登录
        action = driveLogin?.driveId?.let { TvSourceAction.LoginDrive(it) },
        details = webSourceDetails(source, input, strings),
        badges = badges,
        trailingIcon = if (paused) TvSourceRowIcon.Pause else null,
    )
}

/** 在线源的详情: 状态、线路一一列出; 「选择」= 播排在最前的那条线路 (要验证时是「完成验证」), 「下载」= 下那条线路. */
private fun webSourceDetails(source: WebSource, input: TvSourcePanelInput, strings: TvSourceStrings): TvSourceDetails {
    val driveLogin = input.driveLoginOf(source.instanceId)
    val loginDriveId = driveLogin?.driveId
    val status = when {
        driveLogin != null -> strings.driveLoginHint
        source.isCaptchaRequired -> strings.captchaRequired
        source.isRateLimitExpired(input.nowMillis) -> strings.rateLimitedExpiredHint
        source.isRateLimited -> strings.rateLimitedHint.tvFormat(rateLimitSeconds(source.rateLimitedUntilMillis, input.nowMillis))
        source.isLoading -> strings.statusSearching
        else -> strings.statusDone
    }
    val lines = source.channels.mapIndexed { index, channel ->
        val name = channel.name.ifBlank { strings.line.tvFormat(index + 1) }
        val meta = channel.original?.let { lineMeta(it, strings) }.orEmpty()
        if (meta.isEmpty()) name else "$name ($meta)"
    }
    val primary = when {
        loginDriveId != null -> TvSourceButton(strings.driveLoginAction, TvSourceAction.LoginDrive(loginDriveId), TvSourceRowIcon.Info)

        source.isCaptchaRequired && source.isCaptchaSupported ->
            TvSourceButton(strings.captchaAction, TvSourceAction.ResolveCaptcha(source.instanceId), TvSourceRowIcon.Warning)

        source.channels.isEmpty() && source.isRateLimitExpired(input.nowMillis) ->
            TvSourceButton(strings.retry, TvSourceAction.RestartSource(source.instanceId), TvSourceRowIcon.Refresh)

        else -> source.channels.firstNotNullOfOrNull { it.original }?.let {
            TvSourceButton(strings.pick, TvSourceAction.Play(it), TvSourceRowIcon.Playing)
        }
    }
    return TvSourceDetails(
        title = source.name,
        subtitle = strings.kindWeb,
        fields = buildList {
            add(TvSourceDetailField(strings.labelStatus, status, short = true))
            if (lines.isNotEmpty()) add(TvSourceDetailField(strings.labelLines, lines.joinToString("\n")))
        },
        primary = primary,
        secondary = listOfNotNull(source.channels.firstNotNullOfOrNull { it.original }?.let { downloadButton(it, input, strings) }),
    )
}

/**
 * 详情里的「下载」: 点了直接开始下 (宿主的 cache, 同 Web 控制台的「缓存」). 宿主不让缓存 (缓存页自己的面板)、本身就是本地缓存
 * 或本机上的文件 (本地文件夹)、这一集已经有缓存 (下完的或正在下的, 含播 BT 时边下边播建的那份, 见 [TvSourcePanelInput.downloads])
 * 时不给 —— 一集只缓存一份, 点了也只会被拒 (「这一集已经在下载了」).
 */
private fun downloadButton(media: Media, input: TvSourcePanelInput, strings: TvSourceStrings): TvSourceButton? {
    if (!input.canCache || media.kind == MediaSourceKind.LocalCache || media.location == MediaSourceLocation.Local) return null
    if (input.downloads.isNotEmpty()) return null
    return TvSourceButton(strings.menuCache, TvSourceAction.Cache(media), TvSourceRowIcon.Download)
}

private fun rateLimitSeconds(untilMillis: Long?, nowMillis: Long): Long =
    (((untilMillis ?: nowMillis) - nowMillis + 999) / 1000).coerceAtLeast(0)

/** 限流倒计时已走完: 到点的那次自动重试也被限流时停在这里, 不会再自动重试 (见 `MediaFetcher` 的自动重试次数). */
private fun WebSource.isRateLimitExpired(nowMillis: Long): Boolean =
    isRateLimited && rateLimitSeconds(rateLimitedUntilMillis, nowMillis) == 0L

private fun webPane(
    key: String,
    source: WebSource,
    input: TvSourcePanelInput,
    strings: TvSourceStrings,
    nav: TvSourceNav = TvSourceNav(railKey = key),
): TvSourceRight {
    val selected = input.selector.selected
    val nowMillis = input.nowMillis
    val driveLogin = input.driveLoginOf(source.instanceId)
    // 被暂停、还没结果: 不说「没有找到资源」, 给一行「继续查这个源」(只放开这一个)
    val paused = input.isPausedWithoutResults(source)
    val rows = buildList {
        when {
            driveLogin != null -> {
                // 没查, 也就没有「没有结果」可说: 只给登录这一行
                add(
                    TvSourceRow(
                        id = "drive-login",
                        style = TvSourceRowStyle.Line,
                        title = strings.driveLoginAction,
                        meta = strings.driveLoginHint,
                        icon = TvSourceRowIcon.Info,
                        action = driveLogin.driveId?.let { TvSourceAction.LoginDrive(it) },
                    ),
                )
                return@buildList
            }

            source.isCaptchaRequired && !source.isCaptchaSupported -> add(status("captcha", strings.captchaUnsupported))
            source.isResolvingCaptcha -> add(status("captcha", strings.resolvingCaptcha))
            source.isCaptchaRequired -> add(
                TvSourceRow(
                    id = "captcha",
                    style = TvSourceRowStyle.Line,
                    title = strings.captchaAction,
                    meta = strings.captchaHint,
                    icon = TvSourceRowIcon.Warning,
                    action = TvSourceAction.ResolveCaptcha(source.instanceId),
                ),
            )

            source.isRateLimitExpired(nowMillis) -> add(
                TvSourceRow(
                    id = "rate-limited",
                    style = TvSourceRowStyle.Line,
                    title = strings.retry,
                    meta = strings.rateLimitedExpiredHint,
                    icon = TvSourceRowIcon.Refresh,
                    action = TvSourceAction.RestartSource(source.instanceId),
                ),
            )

            source.isRateLimited -> add(
                status("rate-limited", strings.rateLimitedHint.tvFormat(rateLimitSeconds(source.rateLimitedUntilMillis, nowMillis))),
            )

            paused -> add(
                TvSourceRow(
                    id = "paused",
                    style = TvSourceRowStyle.Line,
                    title = strings.resumeSource,
                    meta = strings.pausedHint,
                    icon = TvSourceRowIcon.Search,
                    action = TvSourceAction.RestartSource(source.instanceId),
                ),
            )
        }
        val files = webFilesOf(source, input, strings)
        if (files != null) {
            // 一个文件一行 (同 BT): 对得上又符合筛选的在前; 低于偏好的、被排除的、名字对不上的直接跟在后面, 调暗并写上原因
            val (preferred, below) = partitionByFilters(files.matched, input)
            for (media in preferred) add(webFileRow(source, media, other = null, input, strings))
            for (media in below) add(webFileRow(source, media, TvWebOther(media, strings.reasonBelowPreference, excluded = false), input, strings))
            for (other in files.others) add(webFileRow(source, other.media, other, input, strings))
            if (files.matched.isEmpty() && files.others.isEmpty() && !source.isCaptchaRequired && !source.isRateLimited && !paused) {
                add(status("empty", if (source.isLoading) strings.loading else strings.noResult))
            }
            return@buildList
        }
        source.channels.forEachIndexed { index, channel ->
            val media = channel.original
            val playing = media != null && media == selected
            add(
                TvSourceRow(
                    id = "line:$index:${channel.name}",
                    style = TvSourceRowStyle.Line,
                    title = channel.name.ifBlank { strings.line.tvFormat(index + 1) },
                    meta = media?.let { lineMeta(it, strings) }.orEmpty(),
                    trailing = if (playing) strings.playing else "",
                    accent = if (playing) TvSourceAccent.Attention else TvSourceAccent.None,
                    icon = if (playing) TvSourceRowIcon.Playing else TvSourceRowIcon.None,
                    selected = playing,
                    playing = playing,
                    action = media?.let { TvSourceAction.Play(it) },
                    details = media?.let { lineDetails(source, channel.name.ifBlank { strings.line.tvFormat(index + 1) }, it, input, strings) },
                ),
            )
        }
        val others = webOthersOf(source, input, strings)
        if (source.channels.isEmpty() && !source.isCaptchaRequired && !source.isRateLimited && !(paused && others.isEmpty())) {
            add(
                status(
                    "empty",
                    when {
                        source.isLoading -> strings.loading
                        others.isNotEmpty() -> strings.webNoExact
                        else -> strings.noResult
                    },
                ),
            )
        }
        if (others.isNotEmpty()) {
            // 有对得上的线路时其余的收在开关后面; 一条都没有时直接列出来
            val expanded = source.channels.isEmpty() || nav.showExcluded
            if (source.channels.isNotEmpty()) {
                add(
                    TvSourceRow(
                        id = "web:others-toggle",
                        style = TvSourceRowStyle.Option,
                        title = (if (nav.showExcluded) strings.hideOthers else strings.showOthers).tvFormat(others.size),
                        dividerAbove = true,
                        action = TvSourceAction.ToggleExcluded,
                    ),
                )
            }
            if (expanded) for (other in others) add(webOtherRow(source, other, input, strings))
        }
    }
    return TvSourceRight(
        key = key,
        rows = rows,
        // 一个文件一行的源标题是文件名 (常带文件夹路径), 同 BT 占满宽度
        wide = webFilesOf(source, input, strings) != null,
    )
}

/** 一个文件一行的在线源的结果: [matched] = 条目名与集数都对得上的 (按选择器的排序), [others] = 其余的 (同 [webOthersOf]). */
private class TvWebFiles(val matched: List<Media>, val others: List<TvWebOther>)

/**
 * 一个文件一行的在线源 (网盘、网盘分享搜索、添加的分享) 的结果; 线路式的源返回 null.
 *
 * 选择器给在线源的是「每条线路一个」(WebSource.channels, 按线路名去重), 线路名取资源的字幕组字段. 网盘类的源在这个字段写的是
 * 数据源名, 一个源的十几个文件撞同一个线路名 —— 去重后只剩一行, 行上也只有数据源名. 认法: 有结果的线路名就是数据源名,
 * 或对得上的结果里有两条线路名相同.
 */
@OptIn(UnsafeOriginalMediaAccess::class)
private fun webFilesOf(source: WebSource, input: TvSourcePanelInput, strings: TvSourceStrings): TvWebFiles? {
    val matched = input.selector.filteredCandidates.mapNotNull { candidate ->
        candidate.original.takeIf {
            it.kind == MediaSourceKind.WEB && it.mediaSourceId == source.mediaSourceId && candidate.isPerfectMatch()
        }
    }
    val others = webOthersOf(source, input, strings)
    val lineIsSourceName = (matched.asSequence() + others.asSequence().map { it.media }).any { it.properties.alliance == source.name }
    val sharedLine = matched.distinctBy { it.properties.alliance }.size < matched.size
    return if (lineIsSourceName || sharedLine) TvWebFiles(matched, others) else null
}

/**
 * 一个文件一行的在线源的一行 (同 BT 的资源行): 标题是文件名, 信息行是分辨率、大小、码率 (网盘文件, 见 [DriveVideoBitrates])、日期、字幕;
 * [other] 非空 = 没列进对得上的那些, 调暗并在信息行最前面写原因 (被选择器排除的红字).
 */
private fun webFileRow(source: WebSource, media: Media, other: TvWebOther?, input: TvSourcePanelInput, strings: TvSourceStrings): TvSourceRow {
    val playing = media == input.selector.selected
    val line = media.properties.alliance.takeIf { it.isNotBlank() && it != source.name }
    val reason = other?.reason?.takeIf { it.isNotEmpty() }
    val meta = buildList {
        reason?.let { add(it) }
        media.properties.resolution.takeIf { it.isNotBlank() }?.let { add(it) }
        formatSize(media.properties.size).takeIf { it.isNotEmpty() }?.let { add(it) }
        DriveVideoBitrates.label(media.mediaId)?.let { add(it) }
        formatPublishedDate(media.publishedTime, strings.timeZone, strings.currentYear).takeIf { it.isNotEmpty() }?.let { add(it) }
        line?.let { add(it) }
        val subtitles = media.properties.subtitleLanguageIds.map { renderSubtitleLanguage(it, strings.details) }
        if (subtitles.isNotEmpty()) add(subtitles.joinToString("/"))
    }.joinToString(" · ")
    val badges = tvSourceBadgesOf(media)
    return TvSourceRow(
        id = "file:" + media.mediaId,
        style = TvSourceRowStyle.File,
        title = media.originalTitle,
        meta = meta,
        metaAccent = if (other?.excluded == true) TvSourceAccent.Error else TvSourceAccent.None,
        icon = if (playing) TvSourceRowIcon.Playing else TvSourceRowIcon.None,
        selected = playing,
        playing = playing,
        dimmed = other != null && !playing,
        trailing = if (playing) strings.playing else "",
        accent = if (playing) TvSourceAccent.Attention else TvSourceAccent.None,
        action = TvSourceAction.Play(media),
        badges = badges,
        details = TvSourceDetails(
            title = media.originalTitle,
            subtitle = listOfNotNull(source.name, line).joinToString(" · "),
            fields = mediaFields(media, strings, sourceNames = listOf(source.name)),
            note = reason.orEmpty(),
            primary = TvSourceButton(strings.pick, TvSourceAction.Play(media), TvSourceRowIcon.Playing),
            secondary = listOfNotNull(downloadButton(media, input, strings)),
            badges = badges,
        ),
    )
}

/**
 * 在线源里没列成线路的一条结果 (同旧版选源「详细模式」能看到的): 条目名不完全一致的、被排除的 (属于别的集的不算).
 * [reason] 是给人看的原因, [excluded] = 选择器排除了它 (不只是名字对不上).
 */
@Immutable
data class TvWebOther(val media: Media, val reason: String, val excluded: Boolean)

/**
 * [source] 里没列成线路的结果. 线路只收条目名、集数都对得上的 (见 MediaSelectorState 的 isPerfectMatch), 网站换了个叫法、繁简不同、
 * 多了「第二季」之类的就进不了线路 —— 这里把它们找回来, 写上原因, 照样能选.
 */
@OptIn(UnsafeOriginalMediaAccess::class)
internal fun webOthersOf(source: WebSource, input: TvSourcePanelInput, strings: TvSourceStrings): List<TvWebOther> =
    input.selector.filteredCandidates.mapNotNull { candidate ->
        val media = candidate.original
        if (media.kind != MediaSourceKind.WEB || media.mediaSourceId != source.mediaSourceId) return@mapNotNull null
        if (candidate.exclusionReason is MediaExclusionReason.EpisodeMismatch || candidate.isPerfectMatch()) return@mapNotNull null
        when (candidate) {
            is MaybeExcludedMedia.Excluded ->
                TvWebOther(media, strings.exclusion(BtRowExclusion.Reason(candidate.exclusionReason)), excluded = true)

            is MaybeExcludedMedia.Included -> {
                val reason = buildList {
                    if (candidate.metadata.subjectMatchKind != MatchMetadata.SubjectMatchKind.EXACT) add(strings.reasonFuzzyTitle)
                    if (candidate.metadata.episodeMatchKind < MatchMetadata.EpisodeMatchKind.EP) add(strings.reasonEpisodeUnknown)
                }.joinToString(strings.listSeparator)
                TvWebOther(media, reason, excluded = false)
            }
        }
    }

/**
 * 要列的在线源: 选择器给的 (至少有一条对得上的线路, 或还在查 / 要验证 / 限流) + 选择器藏起来的查完了的 (0 条, 或结果全都对不上 ——
 * 以「其余 N」列出, 右边直接列那些结果; 源那一栏按设置里的顺序把查过的源都列上) + 开播后被暂停、还没结果的 (源那一栏画暂停图标,
 * 右边可以只放开它, 见 [webRailRow] / [webPane]). 配对的手机、平板不是用户加的数据源, 有下好的这一集时才列.
 */
private fun allWebSources(input: TvSourcePanelInput): List<WebSource> {
    val shown = input.selector.webSources
    val hidden = input.sources.list.asSequence()
        .filter { it.kind == MediaSourceKind.WEB && (it.state is MediaSourceFetchState.Succeed || it.isPaused) }
        .filter { result -> shown.none { web -> web.instanceId == result.instanceId } }
        .mapNotNull { result ->
            WebSource(
                instanceId = result.instanceId,
                mediaSourceId = result.mediaSourceId,
                iconUrl = result.info.iconUrl.orEmpty(),
                name = result.info.displayName,
                channels = emptyList(),
                isLoading = false,
                isError = false,
                isPreferred = false,
            )
        }
        .toList()
    return (shown + hidden).filterNot { it.channels.isEmpty() && TvDownloadedMedia.isSource(it.mediaSourceId) }
}

private fun webOtherRow(source: WebSource, other: TvWebOther, input: TvSourcePanelInput, strings: TvSourceStrings): TvSourceRow {
    val media = other.media
    val playing = media == input.selector.selected
    val line = media.properties.alliance
    val meta = buildList {
        if (other.reason.isNotEmpty()) add(other.reason)
        line.takeIf { it.isNotBlank() }?.let { add(it) }
        lineMeta(media, strings).takeIf { it.isNotEmpty() }?.let { add(it) }
    }.joinToString(" · ")
    return TvSourceRow(
        id = "other:" + media.mediaId,
        style = TvSourceRowStyle.Line,
        title = media.originalTitle.ifBlank { line },
        meta = meta,
        metaAccent = if (other.excluded) TvSourceAccent.Error else TvSourceAccent.None,
        icon = if (playing) TvSourceRowIcon.Playing else TvSourceRowIcon.None,
        selected = playing,
        playing = playing,
        dimmed = !playing,
        trailing = if (playing) strings.playing else "",
        accent = if (playing) TvSourceAccent.Attention else TvSourceAccent.None,
        action = TvSourceAction.Play(media),
        details = TvSourceDetails(
            title = media.originalTitle.ifBlank { line },
            subtitle = listOf(source.name, line).filter { it.isNotBlank() }.joinToString(" · "),
            fields = mediaFields(media, strings, sourceNames = listOf(source.name)),
            note = other.reason,
            primary = TvSourceButton(strings.pick, TvSourceAction.Play(media), TvSourceRowIcon.Playing),
            secondary = listOfNotNull(downloadButton(media, input, strings)),
        ),
    )
}

/** 在线源一条线路的详情. */
private fun lineDetails(source: WebSource, line: String, media: Media, input: TvSourcePanelInput, strings: TvSourceStrings): TvSourceDetails =
    TvSourceDetails(
        title = media.originalTitle.ifBlank { line },
        subtitle = source.name + " · " + line,
        fields = mediaFields(media, strings, sourceNames = listOf(source.name)),
        primary = TvSourceButton(strings.pick, TvSourceAction.Play(media), TvSourceRowIcon.Playing),
        secondary = listOfNotNull(downloadButton(media, input, strings)),
    )

/**
 * 一个资源能列的都列上: 类型、分辨率、字幕 (形式 + 语言)、字幕组、大小、发布日期、集数、来源、链接. 空的项不列.
 */
/**
 * 一条资源的各项信息. 取值只有几个字的六项 (类型、分辨率、字幕、大小、日期、集数) 总是都给, 缺的写「—」占住格子 —— 弹窗里排成固定的
 * 两行表格, 左右换一条时形状不变, 高度基本不跳; 字幕组、数据源、链接长短不定, 排在下面.
 */
internal fun mediaFields(media: Media, strings: TvSourceStrings, sourceNames: List<String>): List<TvSourceDetailField> = buildList {
    fun cell(label: String, value: String?) = add(TvSourceDetailField(label, value?.takeIf { it.isNotBlank() } ?: MISSING_VALUE, short = true))
    val kind = when (media.kind) {
        MediaSourceKind.WEB -> strings.kindWeb
        MediaSourceKind.BitTorrent -> strings.kindBt
        MediaSourceKind.LocalCache -> strings.kindCache
    }
    val subtitle = buildList {
        media.properties.subtitleKind?.let { add(MediaDetailsRenderer.renderSubtitleKind(it, strings.details)) }
        for (id in media.properties.subtitleLanguageIds) add(renderSubtitleLanguage(id, strings.details))
    }
    cell(strings.labelKind, kind)
    cell(strings.resolution, media.properties.resolution)
    cell(strings.subtitle, subtitle.joinToString(" · "))
    cell(strings.labelSize, listOfNotNull(formatSize(media.properties.size).ifEmpty { null }, DriveVideoBitrates.label(media.mediaId)).joinToString(" · "))
    cell(strings.labelDate, formatPublishedDate(media.publishedTime, strings.timeZone, strings.currentYear))
    cell(strings.labelEpisodes, media.episodeRange?.let { renderEpisodeRange(it, strings) })
    media.properties.alliance.takeIf { it.isNotBlank() }?.let { add(TvSourceDetailField(strings.alliance, it)) }
    if (sourceNames.isNotEmpty()) add(TvSourceDetailField(strings.labelSources, sourceNames.joinToString(strings.listSeparator)))
    media.originalUrl.takeIf { it.isNotBlank() }?.let { add(TvSourceDetailField(strings.labelLink, it, maxLines = 1)) }
}

/** 详情表格里没有的那一格. */
private const val MISSING_VALUE = "—"

/**
 * 集数给人看: 单集「05」, 连续的「01–12」, 不连续的用 [TvSourceStrings.listSeparator] 连起来; 整季的合集 (标题里只有 BD / 全集 / 剧场版这类字样, 不知道具体哪几集)
 * 写「第 N 季」, 连第几季都不知道写「整季」. EpisodeRange.toString 是调试写法 (「5..5」「S?」), 不直接显示.
 */
internal fun renderEpisodeRange(range: EpisodeRange, strings: TvSourceStrings): String = when {
    range.isEmpty() -> ""
    range is EpisodeRange.Season -> range.numberOrNull?.let { strings.episodesSeason.tvFormat(it) } ?: strings.episodesWholeSeason
    range.isSingleEpisode() -> range.knownSorts.first().toString()
    range is EpisodeRange.Combined ->
        listOf(range.first, range.second).map { renderEpisodeRange(it, strings) }.filter { it.isNotEmpty() }.joinToString(strings.listSeparator)

    else -> range.knownSorts.toList().let { sorts -> "${sorts.first()}–${sorts.last()}" }
}


private fun lineMeta(media: Media, strings: TvSourceStrings): String = buildList {
    media.properties.resolution.takeIf { it.isNotBlank() }?.let { add(it) }
    for (id in media.properties.subtitleLanguageIds) add(renderSubtitleLanguage(id, strings.details))
}.joinToString(" · ")

private fun status(id: String, text: String) =
    TvSourceRow(id = "status:$id", style = TvSourceRowStyle.Status, title = text)

private fun btPane(input: TvSourcePanelInput, nav: TvSourceNav, strings: TvSourceStrings): TvSourceRight {
    val bt = input.bt
    val drill = nav.drill
    if (drill is TvSourceDrill.Filter) return filterOptionsPane(drill.filter, input, strings)
    val pills = listOf(
        TvSourceRow(
            id = "pill:episode",
            style = TvSourceRowStyle.Pill,
            title = if (bt.episodeFilterEnabled) strings.episodeFilter else strings.allEpisodes,
            selected = bt.episodeFilterEnabled,
            action = TvSourceAction.ToggleEpisodeFilter,
        ),
        // 分辨率 / 字幕在表头的「筛选」里, 对网盘类的在线源也生效 (见 TvSourcePanelFilters); 字幕组 / 来源只有 BT 用得上
        filterPill(TvSourceFilter.Alliance, strings.alliance, bt.alliance),
        filterPill(TvSourceFilter.Source, strings.source, bt.sourceFilter?.let { sourceName(it, input.sources) }),
    )
    val included = groupBtRows(bt.included)
    // 只是不合筛选 (分辨率 / 字幕 / 字幕组) 的单写一行条数, 确定去改筛选; 真被排除的 (季度不符、没字幕…) 收在下面的开关里
    val (hidden, excluded) = groupBtRows(bt.excluded).partition { group ->
        group.rows.any { it.exclusion == BtRowExclusion.BelowPreference }
    }
    val rows = buildList {
        for (group in included) add(btRow(group, input, strings))
        if (hidden.isNotEmpty()) {
            add(
                TvSourceRow(
                    id = "bt:hidden-by-filter",
                    style = TvSourceRowStyle.Option,
                    title = strings.hiddenByFilter.tvFormat(hidden.size),
                    dividerAbove = included.isNotEmpty(),
                    // 只有字幕组在筛: 它的胶囊在本页顶上; 分辨率 / 字幕在筛选弹窗里
                    action = if (bt.resolution == null && bt.subtitleLanguageId == null && bt.alliance != null) {
                        TvSourceAction.Open(TvSourceDrill.Filter(TvSourceFilter.Alliance))
                    } else {
                        TvSourceAction.OpenFilter
                    },
                ),
            )
        }
        if (excluded.isNotEmpty()) {
            add(
                TvSourceRow(
                    id = "bt:excluded-toggle",
                    style = TvSourceRowStyle.Option,
                    title = (if (nav.showExcluded) strings.hideExcluded else strings.showExcluded).tvFormat(excluded.size),
                    dividerAbove = included.isNotEmpty() && hidden.isEmpty(),
                    action = TvSourceAction.ToggleExcluded,
                ),
            )
            if (nav.showExcluded) {
                for (group in excluded) add(btRow(group, input, strings))
            }
        }
        if (included.isEmpty() && hidden.isEmpty() && excluded.isEmpty()) {
            val working = input.sources.btSources.any { it.isWorking }
            add(status("bt-empty", if (working || bt.isPlaceholder) strings.btLoading else strings.btEmpty))
        }
    }
    return TvSourceRight(
        key = TvSourceRailKeys.BT,
        pills = pills,
        rows = rows,
        wide = true,
    )
}

/** 「下载」那一行: 胶囊行的第一个, 有「本地」那一组时是它源那一栏的第一行. 右端是这一集有几条缓存. */
private fun downloadsRow(input: TvSourcePanelInput, strings: TvSourceStrings) = TvSourceRow(
    id = TvSourceRailKeys.DOWNLOADS,
    style = TvSourceRowStyle.Rail,
    title = strings.downloads,
    icon = TvSourceRowIcon.Downloads,
    trailing = input.downloads.size.takeIf { it > 0 }?.toString().orEmpty(),
)

/**
 * 「下载」的分支: 第一行去缓存页 (下别的集), 下面是这一集的每一条缓存 —— 来自哪个源、下完了没有 / 下了多少. 下完且选择器里有对应的本地缓存
 * 资源的, 确定就是播它; 还在下的确定开详情 (同 BT 里「缓存未完成」). 不受 BT 那排筛选影响.
 */
private fun downloadsPane(input: TvSourcePanelInput, strings: TvSourceStrings): TvSourceRight {
    val rows = buildList {
        add(optionRow("downloads-open", strings.downloadsOpen, TvSourceRowIcon.Downloads, TvSourceAction.OpenDownloads))
        if (input.downloads.isEmpty()) {
            // 正在播在线源且开着边下边播: 说一句看过的部分存在本机 (那不是下载, 列不成条目)
            val diskCaching = input.playbackDiskCache && input.selector.selected?.kind == MediaSourceKind.WEB
            add(status("downloads-empty", if (diskCaching) strings.downloadsEmptyDiskCache else strings.downloadsEmpty))
        }
        for (item in input.downloads) add(downloadRow(item, input, strings))
    }
    return TvSourceRight(
        key = TvSourceRailKeys.DOWNLOADS,
        rows = rows,
        wide = true,
    )
}

private fun downloadRow(item: TvSourceCacheItem, input: TvSourcePanelInput, strings: TvSourceStrings): TvSourceRow {
    val origin = item.origin
    // 选择器里能选的 (没被排除的) 本地缓存资源: 先按缓存 id 认 (同一资源两个引擎各存一份时 mediaId 一样), 认不出再按来源资源
    val cachedCandidates = input.selector.filteredCandidates.mapNotNull { it.result as? CachedMedia }
    val playable = if (!item.finished) {
        null
    } else {
        cachedCandidates.firstOrNull { it.cacheProperties?.cacheId == item.cacheId }
            ?: cachedCandidates.firstOrNull { it.origin.mediaId == origin.mediaId }
    }
    val selected = playable != null && input.selector.selected?.mediaId == playable.mediaId
    val source = sourceName(origin.mediaSourceId, input.sources)
    val status = if (item.finished) strings.cached else strings.downloadCaching.tvFormat("${item.percent}%")
    val meta = buildList {
        add(status)
        origin.properties.resolution.takeIf { it.isNotBlank() }?.let { add(it) }
        formatSize(origin.properties.size).takeIf { it.isNotEmpty() }?.let { add(it) }
        add(source)
    }.joinToString(" · ")
    val id = "dl:" + item.cacheId
    val badges = tvSourceBadgesOf(origin)
    return TvSourceRow(
        id = id,
        style = TvSourceRowStyle.Resource,
        title = origin.originalTitle,
        meta = meta,
        icon = if (selected) TvSourceRowIcon.Playing else TvSourceRowIcon.Download,
        selected = selected,
        playing = selected,
        dimmed = !item.finished,
        trailing = if (selected) strings.playing else "",
        accent = if (selected) TvSourceAccent.Attention else TvSourceAccent.None,
        action = playable?.let { TvSourceAction.Play(it) } ?: TvSourceAction.ShowDetails(id, inRail = false, railKey = TvSourceRailKeys.DOWNLOADS),
        badges = badges,
        details = TvSourceDetails(
            title = origin.originalTitle,
            subtitle = status,
            fields = mediaFields(origin, strings, sourceNames = listOf(source)),
            primary = playable?.let { TvSourceButton(strings.pick, TvSourceAction.Play(it), TvSourceRowIcon.Playing) },
            badges = badges,
        ),
    )
}

private fun btRow(group: TvBtGroup, input: TvSourcePanelInput, strings: TvSourceStrings): TvSourceRow {
    val row = group.first
    val media = row.media
    val exclusion = group.rows.firstOrNull { it.exclusion != null }?.exclusion?.takeIf { group.rows.all { r -> r.isExcluded } }
    // 一行放不下时尾巴被省略: 短而有用的 (分辨率、大小、合集、来源) 排前面, 字幕语言名字长 (英文界面尤其), 放后面
    val meta = buildList {
        if (row.isCached) add(strings.cached)
        media.properties.resolution.takeIf { it.isNotBlank() }?.let { add(it) }
        formatSize(media.properties.size).takeIf { it.isNotEmpty() }?.let { add(it) }
        if (media.episodeRange?.isSingleEpisode() == false) add(strings.pack)
        val sources = group.sourceIds
        if (sources.size > 1) {
            add(strings.sourcesCount.tvFormat(sources.size))
        } else if (media.kind != MediaSourceKind.LocalCache) {
            add(sourceName(media.mediaSourceId, input.sources))
        }
        formatPublishedDate(media.publishedTime, strings.timeZone, strings.currentYear).takeIf { it.isNotEmpty() }?.let { add(it) }
        val subtitles = media.properties.subtitleLanguageIds.map { renderSubtitleLanguage(it, strings.details) }
        if (subtitles.isNotEmpty()) add(subtitles.joinToString("/"))
        MediaDetailsRenderer.renderSubtitleKind(media.properties.subtitleKind, strings.details)?.let { add(it) }
    }.joinToString(" · ")
    val selected = group.isSelected
    val id = "bt:" + group.key
    val cacheNotReady = exclusion is BtRowExclusion.Reason && exclusion.reason == MediaExclusionReason.CacheNotReady
    // 筛选的取值这一集能放的里没有 (筛 4K、BT 只有 1080P) 时不筛, 照样列在主列表, 不合的仍标「低于偏好」(见 TvSourcePanelFilters)
    val reason = exclusion?.let { strings.exclusion(it) }
        ?: strings.reasonBelowPreference.takeUnless { row.isCached || input.matchesFilters(media) }
    val badges = tvSourceBadgesOf(media)
    return TvSourceRow(
        id = id,
        style = TvSourceRowStyle.Resource,
        title = media.originalTitle,
        meta = if (reason != null) "$reason · $meta" else meta,
        metaAccent = if (reason != null) TvSourceAccent.Error else TvSourceAccent.None,
        icon = when {
            selected -> TvSourceRowIcon.Playing
            row.isCached -> TvSourceRowIcon.Download
            else -> TvSourceRowIcon.None
        },
        selected = selected,
        playing = selected,
        dimmed = exclusion != null,
        trailing = if (selected) strings.playing else "",
        accent = if (selected) TvSourceAccent.Attention else TvSourceAccent.None,
        // 「缓存未完成」的资源选不了 (播放器拿不到完整文件), 确定也是开详情
        action = if (cacheNotReady) TvSourceAction.ShowDetails(id, inRail = false, railKey = TvSourceRailKeys.BT) else TvSourceAction.Play(media),
        badges = badges,
        details = TvSourceDetails(
            title = media.originalTitle,
            subtitle = if (row.isCached) strings.cached else "",
            fields = mediaFields(media, strings, sourceNames = group.rows.map { sourceName(it.media.mediaSourceId, input.sources) }.distinct()),
            note = reason.orEmpty(),
            primary = if (cacheNotReady) null else TvSourceButton(strings.pick, TvSourceAction.Play(media), TvSourceRowIcon.Playing),
            secondary = buildList {
                if (!row.isCached) downloadButton(media, input, strings)?.let { add(it) }
                media.properties.alliance.takeIf { it.isNotBlank() }?.let { alliance ->
                    add(TvSourceButton(strings.menuExclude.tvFormat(alliance), TvSourceAction.ExcludeAlliance(alliance), TvSourceRowIcon.Block))
                }
            },
            badges = badges,
        ),
    )
}

private fun sourceName(mediaSourceId: String, sources: MediaSourceResultListPresentation): String =
    sources.list.firstOrNull { it.mediaSourceId == mediaSourceId }?.info?.displayName ?: mediaSourceId

/** BT 那一栏顶上的字幕组 / 来源胶囊: 选了的写在后面, 确定进去选 ([filterOptionsPane]). */
private fun filterPill(filter: TvSourceFilter, label: String, value: String?) = TvSourceRow(
    id = "pill:" + filter.name,
    style = TvSourceRowStyle.Pill,
    title = if (value == null) label else "$label · $value",
    selected = value != null,
    action = TvSourceAction.Open(TvSourceDrill.Filter(filter)),
)

/** 字幕组 / 来源胶囊进去的那一层: 「全部」+ 各个取值, 选中的打勾; 来源行后面写条数 / 状态. */
private fun filterOptionsPane(filter: TvSourceFilter, input: TvSourcePanelInput, strings: TvSourceStrings): TvSourceRight {
    val bt = input.bt
    val (title, current, values) = when (filter) {
        TvSourceFilter.Resolution -> Triple(strings.resolution, bt.resolution, bt.availableResolutions.map { it to it })
        TvSourceFilter.Subtitle -> Triple(
            strings.subtitle,
            bt.subtitleLanguageId,
            bt.availableSubtitleLanguageIds.map { it to renderSubtitleLanguage(it, strings.details) },
        )

        TvSourceFilter.Alliance -> Triple(strings.alliance, bt.alliance, bt.availableAlliances.map { it to it })
        TvSourceFilter.Source -> Triple(
            strings.source,
            bt.sourceFilter,
            input.sources.btSources.map { it.mediaSourceId to it.info.displayName },
        )
    }
    val rows = buildList {
        add(
            TvSourceRow(
                id = "opt:all",
                style = TvSourceRowStyle.Option,
                title = strings.all,
                trailing = if (filter == TvSourceFilter.Source) bt.totalCount.toString() else "",
                icon = if (current == null) TvSourceRowIcon.Check else TvSourceRowIcon.None,
                selected = current == null,
                action = TvSourceAction.PickFilter(filter, null),
            ),
        )
        for ((value, label) in values) {
            val source = if (filter == TvSourceFilter.Source) input.sources.btSources.firstOrNull { it.mediaSourceId == value } else null
            add(
                TvSourceRow(
                    id = "opt:$value",
                    style = TvSourceRowStyle.Option,
                    title = label,
                    trailing = source?.let { sourceStatus(it, bt.sourceCounts[value] ?: 0, strings) }.orEmpty(),
                    loading = source?.isWorking == true,
                    dimmed = source != null && (source.isDisabled || source.isFailedOrAbandoned),
                    icon = if (value == current) TvSourceRowIcon.Check else TvSourceRowIcon.None,
                    selected = value == current,
                    action = TvSourceAction.PickFilter(filter, value),
                ),
            )
        }
    }
    return TvSourceRight(
        key = TvSourceRailKeys.BT + "/filter/" + filter.name,
        title = title,
        rows = rows,
        focusId = rows.firstOrNull { it.selected }?.id,
    )
}

private fun sourceStatus(source: MediaSourceResultPresentation, count: Int, strings: TvSourceStrings): String = when {
    source.isDisabled -> strings.disabled
    source.isFailedOrAbandoned -> strings.failedState
    source.isWorking -> ""
    else -> count.toString()
}

/** 启用的源里被暂停的个数 (开播后暂停、还没放开的; 本地缓存不算). */
private val MediaSourceResultListPresentation.pausedSourceCount: Int
    get() = list.count { !it.isDisabled && it.kind != MediaSourceKind.LocalCache && it.isPaused }

private fun failedPane(failed: List<MediaSourceResultPresentation>, strings: TvSourceStrings): TvSourceRight = TvSourceRight(
    key = TvSourceRailKeys.FAILED,
    rows = failed.map { source ->
        // 站点在拦请求: 写明几点前先不查 (按确定照查), 不只写「按确定重试」
        val cooling = ((source.state as? MediaSourceFetchState.Failed)?.cause as? SiteCoolingException)
            ?.let { strings.siteCooling.tvFormat(formatClock(it.untilMillis, strings.timeZone)) }
        TvSourceRow(
            id = "failed:" + source.instanceId,
            style = TvSourceRowStyle.Line,
            title = source.info.displayName,
            meta = cooling ?: strings.retryHint,
            icon = TvSourceRowIcon.Source,
            iconUrl = source.info.iconUrl,
            loading = source.isWorking,
            dimmed = true,
            action = TvSourceAction.RestartSource(source.instanceId),
            details = TvSourceDetails(
                title = source.info.displayName,
                fields = buildList {
                    add(TvSourceDetailField(strings.labelStatus, strings.failedState, short = true))
                    (source.state as? MediaSourceFetchState.Failed)?.cause?.let { cause ->
                        add(TvSourceDetailField(strings.labelError, cooling ?: cause.message?.takeIf { it.isNotBlank() } ?: cause::class.simpleName.orEmpty()))
                    }
                    source.info.websiteUrl?.takeIf { it.isNotBlank() }?.let { add(TvSourceDetailField(strings.labelLink, it, maxLines = 1)) }
                },
                primary = TvSourceButton(strings.retry, TvSourceAction.RestartSource(source.instanceId), TvSourceRowIcon.Refresh),
            ),
        )
    },
)

private fun manualPane(manual: ManualBrowsePresentation, nav: TvSourceNav, strings: TvSourceStrings): TvSourceRight {
    if (!manual.isPlaceholder && manual.sources.isEmpty()) {
        return TvSourceRight(key = TvSourceRailKeys.MANUAL, rows = listOf(status("no-sources", strings.manualNoSources)))
    }
    when (nav.drill) {
        TvSourceDrill.ManualSources -> {
            val rows = manual.sources.map { source ->
                val current = source.instanceId == manual.selectedSourceId
                TvSourceRow(
                    id = "msrc:" + source.instanceId,
                    style = TvSourceRowStyle.Option,
                    title = source.info.displayName,
                    icon = if (current) TvSourceRowIcon.Check else TvSourceRowIcon.None,
                    selected = current,
                    action = TvSourceAction.ManualSelectSource(source.instanceId),
                )
            }
            return TvSourceRight(
                key = TvSourceRailKeys.MANUAL + "/sources",
                title = strings.manualSource.tvFormat("").trimEnd(' ', '·', ':', '：'),
                rows = rows,
                focusId = rows.firstOrNull { it.selected }?.id,
            )
        }

        TvSourceDrill.ManualChannels -> {
            val channels = (manual.channels as? ManualLoadState.Success)?.value.orEmpty()
            val rows = channels.mapIndexed { index, channel ->
                val current = index == manual.selectedChannelIndex
                TvSourceRow(
                    id = "mch:$index",
                    style = TvSourceRowStyle.Option,
                    title = channel.label?.takeIf { it.isNotBlank() } ?: strings.line.tvFormat(index + 1),
                    trailing = channel.episodes.size.toString(),
                    icon = if (current) TvSourceRowIcon.Check else TvSourceRowIcon.None,
                    selected = current,
                    action = TvSourceAction.ManualSelectChannel(index),
                )
            }
            return TvSourceRight(
                key = TvSourceRailKeys.MANUAL + "/channels",
                title = strings.manualChannel.tvFormat("").trimEnd(' ', '·', ':', '：'),
                rows = rows,
                focusId = rows.firstOrNull { it.selected }?.id,
            )
        }

        else -> {}
    }
    val opened = manual.openedSubject
    if (opened == null) {
        val pills = listOf(
            TvSourceRow(
                id = "mpill:source",
                style = TvSourceRowStyle.Pill,
                title = strings.manualSource.tvFormat(manual.selectedSource?.info?.displayName.orEmpty()),
                action = TvSourceAction.Open(TvSourceDrill.ManualSources),
            ),
            TvSourceRow(
                id = "mpill:keyword",
                style = TvSourceRowStyle.Pill,
                title = strings.manualKeyword.tvFormat(manual.keyword),
                action = TvSourceAction.ManualEditKeyword,
            ),
        )
        val rows = when (val results = manual.results) {
            ManualLoadState.Idle, ManualLoadState.Loading -> listOf(status("searching", strings.manualSearching))
            is ManualLoadState.Failed -> if (results.captchaUnsupported) {
                listOf(status("failed", strings.captchaUnsupported))
            } else {
                listOf(
                    status("failed", strings.manualFailed),
                    optionRow("retry", strings.retry, TvSourceRowIcon.Refresh, TvSourceAction.ManualRetry),
                )
            }

            is ManualLoadState.Success -> if (results.value.isEmpty()) {
                listOf(status("empty", strings.manualEmpty))
            } else {
                results.value.mapIndexed { index, subject ->
                    TvSourceRow(
                        id = "msub:$index:${subject.name}",
                        style = TvSourceRowStyle.Option,
                        title = subject.name,
                        action = TvSourceAction.ManualOpenSubject(subject),
                        details = TvSourceDetails(
                            title = subject.name,
                            fields = buildList {
                                manual.selectedSource?.info?.displayName?.let { add(TvSourceDetailField(strings.labelSource, it, short = true)) }
                                add(TvSourceDetailField(strings.labelLink, subject.url, maxLines = 1))
                            },
                            primary = TvSourceButton(strings.open, TvSourceAction.ManualOpenSubject(subject), TvSourceRowIcon.Search),
                        ),
                    )
                }
            }
        }
        return TvSourceRight(key = TvSourceRailKeys.MANUAL + "/search/" + manual.selectedSourceId, pills = pills, rows = rows)
    }

    val channels = manual.channels
    val channel = manual.selectedChannel
    val pills = buildList {
        add(
            TvSourceRow(
                id = "mpill:back",
                style = TvSourceRowStyle.Pill,
                title = strings.manualBack,
                action = TvSourceAction.ManualCloseSubject,
            ),
        )
        if (channels is ManualLoadState.Success && channels.value.size > 1) {
            add(
                TvSourceRow(
                    id = "mpill:channel",
                    style = TvSourceRowStyle.Pill,
                    title = strings.manualChannel.tvFormat(channel?.label?.takeIf { it.isNotBlank() } ?: strings.line.tvFormat(manual.selectedChannelIndex + 1)),
                    action = TvSourceAction.Open(TvSourceDrill.ManualChannels),
                ),
            )
        }
        add(
            TvSourceRow(
                id = "mpill:remember",
                style = TvSourceRowStyle.Pill,
                title = strings.manualRemember + " · " + (if (manual.rememberSelection) strings.on else strings.off),
                selected = manual.rememberSelection,
                action = TvSourceAction.ManualSetRemember(!manual.rememberSelection),
            ),
        )
    }
    val rows = when (channels) {
        ManualLoadState.Idle, ManualLoadState.Loading -> listOf(status("loading", strings.manualLoadingEpisodes))
        is ManualLoadState.Failed -> listOf(
            status("failed", if (channels.captchaUnsupported) strings.captchaUnsupported else strings.manualFailed),
            optionRow("retry", strings.retry, TvSourceRowIcon.Refresh, TvSourceAction.ManualRetry),
        )

        is ManualLoadState.Success -> {
            val episodes = channel?.episodes.orEmpty()
            if (episodes.isEmpty()) {
                listOf(status("empty", strings.manualNoEpisodes))
            } else {
                episodes.mapIndexed { index, episode ->
                    val current = index == manual.selectedEpisodeIndex
                    TvSourceRow(
                        id = "mep:$index",
                        style = TvSourceRowStyle.Cell,
                        title = episode.name.ifBlank { (index + 1).toString() },
                        selected = current,
                        icon = if (current) TvSourceRowIcon.Check else TvSourceRowIcon.None,
                        action = TvSourceAction.ManualPlay(index),
                        details = TvSourceDetails(
                            title = episode.name.ifBlank { (index + 1).toString() },
                            subtitle = opened.name,
                            fields = buildList {
                                val line = channel?.label?.takeIf { it.isNotBlank() } ?: strings.line.tvFormat(manual.selectedChannelIndex + 1)
                                add(TvSourceDetailField(strings.labelLines, line, short = true))
                                episode.episodeSort?.let { add(TvSourceDetailField(strings.labelEpisode, it.toString(), short = true)) }
                                add(TvSourceDetailField(strings.labelLink, episode.url, maxLines = 1))
                            },
                            primary = TvSourceButton(strings.pick, TvSourceAction.ManualPlay(index), TvSourceRowIcon.Playing),
                        ),
                    )
                }
            }
        }
    }
    val cells = rows.all { it.style == TvSourceRowStyle.Cell }
    return TvSourceRight(
        key = TvSourceRailKeys.MANUAL + "/subject/" + opened.url + "/" + manual.selectedChannelIndex,
        title = opened.name,
        pills = pills,
        rows = rows,
        columns = if (cells) TV_SOURCE_EPISODE_COLUMNS else 1,
        focusId = rows.firstOrNull { it.selected }?.id,
    )
}

/** 手动查找的剧集方块一行几个. */
internal const val TV_SOURCE_EPISODE_COLUMNS = 4

private fun formatSize(size: FileSize): String =
    if (size == FileSize.Zero || size == FileSize.Unspecified) "" else size.toString()

/** 时刻 `HH:mm`. */
private fun formatClock(millis: Long, timeZone: TimeZone): String {
    val time = Instant.fromEpochMilliseconds(millis).toLocalDateTime(timeZone)
    return "%02d:%02d".tvFormat(time.hour, time.minute)
}

/**
 * 发布日期: [currentYear] 这一年的写 `MM-dd`, 别的年份写 `yyyy-MM-dd` (搜出同名前作的资源时, 只写月日看不出早了一两年); 不知道 (0) 为空.
 */
internal fun formatPublishedDate(millis: Long, timeZone: TimeZone, currentYear: Int): String {
    if (millis == 0L) return ""
    val date = Instant.fromEpochMilliseconds(millis).toLocalDateTime(timeZone)
    val monthDay = "%02d-%02d".tvFormat(date.month.ordinal + 1, date.day)
    return if (date.year == currentYear) monthDay else "${date.year}-$monthDay"
}

private fun optionRow(id: String, title: String, icon: TvSourceRowIcon, action: TvSourceAction) =
    TvSourceRow(id = "option:$id", style = TvSourceRowStyle.Option, title = title, icon = icon, action = action)

/** 内容里 rail 的这一项在表头 (命令按钮), 不在胶囊行: 「筛选」与几个操作. */
internal fun isCommandKey(key: String): Boolean = key == TvSourceRailKeys.FILTER || key.startsWith(TvSourceRailKeys.ACTION_PREFIX)
