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
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.data.models.episode.displayName
import me.him188.ani.app.data.models.subject.ContinueWatchingStatus
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.subscription.subscriptionProgress
import me.him188.ani.app.domain.episode.isMainStory
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.download.DownloadSnapshot
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.UTC9
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.httpdownloader.DownloadRejection

/*
 * 订阅详情里的字 (纯函数, 字都从 [TvSubscribeHeroTexts] 取): 卡右边的放送、版本两行, 播哪一集.
 * 更新状态那一行在 TvSubscribeHeroUpdate.kt; 偏好那一行、列表上面那行已下载、播放底下那行小字是「下」的那一份, 在 TvSubscribeDownloadHero.kt; 剧集列表每集一行在 TvSubscribeEpisodeRows.kt.
 */

/**
 * 这部番本机的一份下载 (MediaDownload 的快照取出来的): [cacheId] 是这一份展示用的编号 (界面里认是哪一份用; 交给命令的是 [key]). [totalBytes] / [progress] 说不准时为 null;
 * [speedBytes] 每秒 (不知道为 null: 读的是不带速度的快照, 或速度还没算出来; 不写速度, 也不当没速度); [title] 资源原名; [media] 下的那条资源; [unreadable] 所在的盘没接上、在搬、没权限 (读不到, 见 [DownloadSnapshot.locationUnreadable]):
 * 这时下没下好看调度记的 ([tvSubscribeWithUnreadableFinished]); [paused] 停着 (缓存层报暂停: 用户停的、空间不够停的; 订阅这一集没有任务时行上与卡上写「已暂停」,
 * 见 [tvSubscribeShownProgressOf]); [key] 这一份的完整身份 (资源 + 作品 + 分集; 交给命令删、换的就是它: cacheId 是名字加散列, 两份会撞上)
 */
@Immutable
internal data class TvSubscribeDownload(
    val episodeId: Int,
    val cacheId: String,
    val mediaId: String,
    val completed: Boolean,
    val totalBytes: Long?,
    val progress: Float?,
    val speedBytes: Long?,
    val title: String = "",
    val media: Media? = null,
    val unreadable: Boolean = false,
    val paused: Boolean = false,
    val key: MediaCacheKey? = null,
)

/**
 * 下载快照换成 [TvSubscribeDownload] (这一份是 [cacheId], 下的是 [media]); 分集 id 认不出为 null. 下好了只认缓存层说下好了
 * ([MediaCacheState.COMPLETED], 同下载监督记的下好了): 字节满了、还在合并分段的照在下算 (卡上、订阅详情、下载管理与它的确认都照它).
 */
internal fun DownloadSnapshot.toSubscribeDownload(cacheId: String, media: Media): TvSubscribeDownload? {
    val episodeId = metadata.episodeId.toIntOrNull() ?: return null
    return TvSubscribeDownload(
        episodeId = episodeId,
        cacheId = cacheId,
        mediaId = media.mediaId,
        completed = status == MediaCacheState.COMPLETED,
        totalBytes = totalSize.takeUnless { it.isUnspecified }?.inBytes,
        progress = progress.getOrNull(),
        speedBytes = downloadSpeed.takeUnless { it.isUnspecified }?.inBytes,
        title = media.originalTitle,
        media = media,
        unreadable = locationUnreadable,
        paused = status == MediaCacheState.PAUSED,
        key = MediaCacheKey(media.mediaId, metadata),
    )
}

/**
 * 读不到的那几份 ([TvSubscribeDownload.unreadable]: 盘没接上时缓存层只报失败、看不出下没下好、多大), 调度记着下好过的 ([finished]: 这一部下好了的各份
 * → 调度知道的大小, 不知道为 0; 见 [me.him188.ani.app.domain.subscription.schedule.EpisodeCopy]) 照旧算下好了, 大小照调度知道的 —— 卡片、订阅详情、
 * 下载管理都照它, 行上与播放键下写「已下载 · 存储设备未连接」; 别的原样. 大小还是不知道的, 写大小的那几句不写大小.
 */
internal fun tvSubscribeWithUnreadableFinished(downloads: List<TvSubscribeDownload>, finished: Map<String, Long>): List<TvSubscribeDownload> =
    downloads.map { copy ->
        val bytes = finished[copy.cacheId]
        if (copy.unreadable && !copy.completed && bytes != null) copy.copy(completed = true, totalBytes = copy.totalBytes ?: bytes.takeIf { it > 0 }) else copy
    }

/**
 * 订阅详情里一部作品的数据: 这一部的全貌 [subscribed] (下载计划、引擎状态、条目与这个用户档对它记着的, 见 [TvSubscribed]), 这部作品本机的下载 [downloads]
 * (见 [TvSubscribeModel.downloadsOf]), 此刻 [nowMillis] 与时区 [zone]. 没有自动下载的不写版本、偏好, 列表只写看没看、本机有没有.
 * [episodes] 是「下」的那一份里调度现算的各集 (集 → 状态; 还没算到为空).
 */
internal class TvSubscribeHeroInput(
    val subscribed: TvSubscribed,
    val downloads: List<TvSubscribeDownload>,
    val nowMillis: Long,
    val zone: TimeZone,
) {
    val subscription: SubscribedSubject = subscribed.subscription
    val episodes: Map<Int, EpisodeStatus> = subscribed.download.episodes
    val info: SubjectCollectionInfo? = subscribed.info
    val autoDownload: Boolean = subscribed.autoDownload

    /**
     * 调度算的 [episodeId] 这一集的完整状态: 要下的 ([episodes]) 与不下的、交付过的 ([TvSubscribed.tracked]) 都在 (失效的资源与种子、手上那份
     * 都照它读; 取消下载、下好了的集不在 [episodes] 里); 调度没列为 null
     */
    fun stateOf(episodeId: Int): EpisodeStatus? = episodes[episodeId] ?: subscribed.tracked[episodeId]
}

/**
 * 一行字: [label] 打头、次要色 (「当前版本」「更新状态」, 没有为空), 接着 [warn] 提醒色, 再接 [normal] 照常的颜色 (两样都有时中间隔「 · 」).
 */
@Immutable
internal data class TvSubscribeLine(val normal: String, val warn: String = "", val label: String = "") {
    /** 一个字都没有: 这一行不占地方 */
    val isEmpty: Boolean get() = normal.isEmpty() && warn.isEmpty() && label.isEmpty()
}

/** 每集那一行的行键 (从这一行开播离开、返回时回到这一行) */
internal fun tvSubscribeEpisodeRowKey(episodeId: Int): String = "episode-$episodeId"

/** 「播放第 N 集」播哪一集; [special] = 特别篇 (SP / OVA / OAD, [sort] 是「SP1」这样的, 键上写「播放 SP1」) */
@Immutable
internal data class TvSubscribePlay(val episodeId: Int, val sort: String, val special: Boolean = false)

/** hero 的字 (模板里的占位符算的时候填, 见 [tvFill]) */
@Immutable
internal class TvSubscribeHeroTexts(
    val versionLabel: String,
    val noVersionAuto: String,
    /** 照「播出后」通知、不在后台选版本时版本那一行 (见 [tvSubscribeVersionMissLine]) */
    val noVersionAired: String = "",
    /** 在选版本时那一行写的 (见 [tvSubscribePickingText]) */
    val picking: TvSubscribePickingTexts = TvSubscribePickingTexts(),
    /** 版本是哪一种的名字 (自动 / 指定) */
    val modes: Map<VersionMode, String> = emptyMap(),
    /** 查完后仍未选定版本的总述，见 [tvSubscribeMissSummary]。 */
    val versionMiss: String = "",
    val miss: TvSubscribeMissTexts = TvSubscribeMissTexts(),
    /** 还没有能查的集: 「暂时无法查找版本」与为什么 (见 [tvSubscribeUnlistedText]) */
    val versionUnlisted: String = "",
    val unlisted: Map<MissReason, String> = emptyMap(),
    /** 更新状态那一行自己的字 (见 [tvSubscribeUpdateLine]) */
    val update: TvSubscribeUpdateTexts = TvSubscribeUpdateTexts(),
    /** 更新延迟: 「第 N 集已延迟 N 天」「第 N 集已延迟 N 小时」; 不知道预计更新时刻的只写哪一集 [lateEpisodePlain] */
    val lateEpisode: TvCountText,
    val lateEpisodeHours: TvCountText,
    val lateEpisodePlain: String = "%1\$s",
    val preferenceLabel: String,
    val anyHeight: String,
    /** 分辨率在设置的「数据源」里排成了别的样子 */
    val customHeight: String = "",
    /** 类别不限 */
    val anyKind: String = "",
    val heightAtLeast: String,
    val include: String,
    val exclude: String,
    val keywordsMore: String,
    val weeklyAt: TvCountText,
    val weeklyOn: TvCountText,
    val nextOn: TvCountText,
    val nextUnknown: TvCountText,
    val premiere: TvCountText,
    val completed: TvCountText,
    val noEpisodes: String,
    val date: String,
    val weekdays: List<String>,
    val play: String,
    val playSpecial: String,
    val notAiredYet: String,
    val playLocal: String,
    /** 下好了而所在的盘没接上 (读不到): 行上、播放键下都写「已下载 · 存储设备未连接」 */
    val doneStorageMissing: String = "",
    /** 下好的是别的版本的, 照当前版本另下的还没查到: 已下载其他版本 · 等待当前版本 */
    val awaitingNewCopy: String = "",
    val playOnline: String,
    /** 照「播出后」通知、还没下的那一集 (不知道有没有资源): 未下载 · 播放时查找资源 */
    val playAired: String = "",
    val episodesHeader: String,
    val downloaded: String,
    val downloadedSize: String,
    val downloading: String,
    val episode: String,
    val stages: Map<EpisodeStage, String>,
    val downloadingPercent: String,
    val pausedAt: String,
    /** BT 还在获取种子信息的那一集写的 (不写「下载中 0%」, 见 [TvSubscribeShownProgress.awaitingInfo]) */
    val awaitingInfo: String = "",
    val airsAt: String,
    val airedHours: String,
    val airedDays: TvCountText,
    /** 在等更新的那一集 (更新状态那一行): 再过几天 / 几小时还没有就查找其他版本, 或 (不会为它找的) 提醒 */
    val searchInDays: TvCountText = TvCountText(""),
    val searchInHours: TvCountText = TvCountText(""),
    val alertInDays: TvCountText = TvCountText(""),
    val alertInHours: TvCountText = TvCountText(""),
    /** 同一件事在这一集详情里的整句: 当前版本通常晚几天 / 几小时; 到哪一刻还没有会怎样 */
    val usualLagDays: TvCountText = TvCountText(""),
    val usualLagHours: TvCountText = TvCountText(""),
    val searchNote: String = "",
    val alertNote: String = "",
    val remainingMinutes: String,
    val remainingHours: String,
    val sizeOf: String,
    val watched: String,
    /** 照「播出后」通知算能看的集 ([me.him188.ani.app.domain.subscription.schedule.EpisodeStatus.byAiring]) 那一行写的「已播出」(不写「可播放」) */
    val aired: String = "",
    /** 用的那一路已经出到后面的集、唯独没找到这一集的 ([me.him188.ani.app.domain.subscription.schedule.EpisodeStatus.missingOnRoute]) 写的「当前版本未找到」 */
    val missingOnRoute: String = "",
    val followStats: String,
    val otherVersions: String,
    val attempts: TvCountText,
    val lookLimit: String,
    val lookBlocked: String,
    val lookLimitNote: String,
    val lookBlockedNote: String,
    val hintPlay: String,
    val kinds: Map<SourceCategory, String>,
    /** 并列几项之间的分隔 (「、」「, 」) */
    val listSeparator: String,
    /**
     * 每集一行的状态里写原因的几种 (阶段名见 [stages]): 出了问题的只写原因 (下载失败同通知右栏那一句, 见 [failReasonText]: 拿不到种子信息 [failNoInfo]、
     * BT 没进度 [failStalledHours] (几小时)、网盘与在线没进度 [failStalled]、视频地址那边拒绝 [failRejected]、你挑的资源取不回来 [failReleaseGone]、种子里没有这一集 [failNoFile]、别的 [failFailed]; 断更 [lateReason]) / 等待下载 · 原因 (挡着的整机的事 [holdReasons])
     */
    val failNoInfo: String = "",
    val failStalledHours: TvCountText = TvCountText(""),
    val failStalled: String = "",
    val failFailed: String = "",
    val failReleaseGone: String = "",
    val failNoFile: String = "",
    val failNotOnVersion: String = "",
    /** 视频地址那边明确拒绝的几种 (见 [TvFailReason.Rejected]), 每种一句 */
    val failRejected: Map<DownloadRejection, String> = emptyMap(),
    val lateReason: String = "",
    val holdReasons: Map<DeviceHold, String> = emptyMap(),
    val hintDetails: String = "",
)

/** 分辨率给人看的写法 (同偏好弹窗的几档) */
internal fun tvSubscribeHeightLabel(height: Int): String = if (height >= 2160) "4K" else "${height}P"

/**
 * 偏好的一行 ([prefs], 开播选源那一份): 分辨率 · 类别 (按先后) · 要 · 不要. 分辨率与类别恒在 (分辨率在设置里排成别的样子的写「已自定义」,
 * 类别不限的写「类别不限」); 要 / 不要设了才有, 关键字多于三个写「A、B、C 等 N 个」, 正则原样.
 */
internal fun tvSubscribeRuleSummary(prefs: TvSubscribeMediaPrefs, texts: TvSubscribeHeroTexts): String = buildList {
    add(
        when {
            prefs.customResolutions -> texts.customHeight
            prefs.minHeight > 0 -> tvFill(texts.heightAtLeast, tvSubscribeHeightLabel(prefs.minHeight))
            else -> texts.anyHeight
        },
    )
    add(prefs.kinds?.joinToString(texts.listSeparator) { texts.kinds[it].orEmpty() } ?: texts.anyKind)
    fun keywords(list: List<String>): String =
        if (list.size <= TV_SUBSCRIBE_KEYWORDS_SHOWN) list.joinToString(texts.listSeparator)
        else tvFill(texts.keywordsMore, list.take(TV_SUBSCRIBE_KEYWORDS_SHOWN).joinToString(texts.listSeparator), list.size)
    if (prefs.include.isNotEmpty()) add(tvFill(texts.include, keywords(prefs.include)))
    if (prefs.exclude.isNotEmpty()) add(tvFill(texts.exclude, keywords(prefs.exclude)))
}.joinToString(" · ")

/**
 * 订阅详情的版本那行 (产品设计「订阅详情」): 照版本是哪一种写「自动 · X」「指定 · X」(X 是用的那一路: 类别 · 版本名, 版本名里重复的番名去掉;
 * 本机有没有下好的不写, 单集里才写; 断更写在更新状态那一行, 见 [tvSubscribeUpdateLine]).
 * 没有用的那一路的: 查完了也定不下的
 * 「暂无符合版本偏好的版本 · 找到 3 个（720P）」, 还没定下的「尚未选择版本 · 找到后自动选择」; 在查版本的队里的盖过这两句, 写「正在查找版本」
 * 「等待查找版本 · 排第 3 位，共 9 部」或「部分数据源无法访问，稍后重新查找」 (见 [tvSubscribePickingText]).
 */
internal fun tvSubscribeVersionLine(input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): TvSubscribeLine {
    val subscription = input.subscription
    val label = texts.versionLabel
    val version = subscription.version.inUse ?: return TvSubscribeLine(
        input.subscribed.selection?.let { tvSubscribePickingText(it, texts.picking) }
            ?: tvSubscribeVersionMissLine(subscription.version.miss, texts, input.subscribed.airedOnly),
        label = label,
    )
    val titles = input.titles()
    val versionName = { v: PickedVersion ->
        listOfNotNull(texts.kinds[v.kind], tvSubscribeShortVersionLabel(v.label, titles)).joinToString(" · ")
    }
    return TvSubscribeLine(listOfNotNull(texts.modes[subscription.version.mode], versionName(version)).joinToString(" · "), label = label)
}

/**
 * 没有用的那一路时版本那一行: 查完了也定不下的写原因 (见 [tvSubscribeMissSummary]);
 * 还没有能查的集的「暂时无法查找版本 · Bangumi 上还没有分集信息」(告诉没告诉都写);
 * 还没定下的、刚开播还在等资源的 ([VersionMiss.waiting])「尚未选择版本 · 找到后自动选择」; 照「播出后」通知、不在后台选版本的 ([airedOnly])
 * 「不在后台查找版本 · 播出后通知」
 */
internal fun tvSubscribeVersionMissLine(miss: VersionMiss?, texts: TvSubscribeHeroTexts, airedOnly: Boolean = false): String {
    if (airedOnly) return texts.noVersionAired
    if (miss == null) return texts.noVersionAuto
    if (miss.reason != MissReason.NO_MATCH) return listOfNotNull(texts.versionUnlisted, texts.unlisted[miss.reason]).filter { it.isNotEmpty() }.joinToString(" · ")
    if (miss.waiting) return texts.noVersionAuto
    return tvSubscribeMissSummary(texts.miss, miss, texts.versionMiss)
}

/**
 * 版本名去掉里面重复的番名 ([titles] 里最长的那个对得上的; 网盘分享的名字多半是「番名 (年份) 1080P 更新至5集」), 去掉后两头的分隔符也去掉;
 * 去完什么都不剩就原样. 番名挨着英文字母或数字的那一处不算 (番名只有一两个字母时, 别把字幕组名字里同样的字母挖掉).
 */
internal fun tvSubscribeShortVersionLabel(label: String, titles: List<String>): String {
    for (title in titles.filter { it.isNotBlank() }.sortedByDescending { it.length }) {
        val rest = label.withoutWhole(title) ?: continue
        return rest.trim(*TV_SUBSCRIBE_LABEL_TRIM).replace(TV_SUBSCRIBE_SPACES, " ").ifEmpty { label }
    }
    return label
}

/** 去掉单独出现的 [word] (前后不挨着英文字母或数字), 各换成一个空格; 一处都没有为 null */
private fun String.withoutWhole(word: String): String? {
    val result = StringBuilder()
    var found = false
    var from = 0
    while (true) {
        val at = indexOf(word, from)
        if (at < 0) break
        val end = at + word.length
        val whole = getOrNull(at - 1)?.isAsciiLetterOrDigit() != true && getOrNull(end)?.isAsciiLetterOrDigit() != true
        result.append(this, from, at).append(if (whole) " " else word)
        found = found || whole
        from = end
    }
    return if (found) result.append(this, from, length).toString() else null
}

private fun Char.isAsciiLetterOrDigit(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

internal fun TvSubscribeHeroInput.titles(): List<String> =
    info?.subjectInfo?.let { listOf(it.displayName, it.nameCn, it.name) }.orEmpty()

/**
 * 放送那行打头写这部在哪一格 ([tabLabel], 订阅详情里标签栏藏着): 「有新集 · 连载中 · …」; 放送说明本来就以它开头的 (「已完结 · 共 28 集」) 不重复写.
 * 两样都空的为空.
 */
internal fun tvSubscribeAiringWithTab(tabLabel: String?, airing: String): String = when {
    tabLabel.isNullOrEmpty() -> airing
    airing.isEmpty() -> tabLabel
    airing.startsWith(tabLabel) -> airing
    else -> "$tabLabel · $airing"
}

/**
 * 卡右边的放送那行: 连载中 · 每周几几点更新 (下一集与上一集差一周左右时; 否则写下一集哪天, 日期未定的写未定) · 共几集; 没开播写哪天开播; 播完了写已完结.
 * 知道准确时刻的按本机时区写几点, 只知道日期的按日本那天写周几.
 */
internal fun tvSubscribeAiringLine(input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): String {
    val progress = input.info?.subscriptionProgress(Instant.fromEpochMilliseconds(input.nowMillis)) ?: return texts.noEpisodes
    val total = progress.mains.size
    val aired = progress.airedIndex
    if (aired < 0) {
        val first = progress.airTimes.firstOrNull() ?: return texts.noEpisodes
        return tvFill(texts.premiere.of(total), tvSubscribeDate(first, input.zone, texts), total)
    }
    val next = progress.airTimes.getOrNull(aired + 1) ?: run {
        // 后面还有集、只是日期未定, 最近还在播的: 连载中. 播完了的、列着没日期的集而早就停了的 (见 AiringProgress.isAiring) 写已完结
        val undated = aired < progress.mains.lastIndex && progress.isAiring
        return tvFill((if (undated) texts.nextUnknown else texts.completed).of(total), total)
    }
    val previous = progress.airTimes[aired]
    val gap = previous?.let { next.instant - it.instant }
    if (gap != null && gap in TV_SUBSCRIBE_WEEKLY_MIN..TV_SUBSCRIBE_WEEKLY_MAX) {
        return if (next.exact) {
            val local = next.instant.toLocalDateTime(input.zone)
            tvFill(texts.weeklyAt.of(total), texts.weekdays[local.dayOfWeek.ordinal], tvSubscribeClock(local.hour, local.minute), total)
        } else {
            tvFill(texts.weeklyOn.of(total), texts.weekdays[next.instant.toLocalDateTime(UTC9).dayOfWeek.ordinal], total)
        }
    }
    return tvFill(texts.nextOn.of(total), tvSubscribeDate(next, input.zone, texts), total)
}

/**
 * 「播放第 N 集」: 接着看的那集 (收藏进度给的续播点, 能看的), 没有就看过的下一集, 下一集还不能看 (都看完了) 停在它前面最近一集能看的; 一集都不能看为 null.
 * 追平了 (收藏进度是 [ContinueWatchingStatus.Watched]) 时收藏进度给的是看过的最后一集, 不算续播点: 先看下一集能不能看 (先行配信的), 不能再退回它.
 * 新剧集通知、卡片、播放键都照它, 是同一个目标.
 * 能看同剧集列表行上 ([tvSubscribeCanPlay]): 播出了的、本机有一份的, 与资源比放送表早出、订阅说能看了的 (放送表上还没播的第 9 集先有了就播第 9 集).
 * 开播了而正片都没写播出日期 (本篇没写日期的剧场版) 或只有特别篇的, 见 [tvSubscribeUndatedPlayTarget].
 */
internal fun tvSubscribePlayTarget(input: TvSubscribeHeroInput): TvSubscribePlay? {
    val info = input.info ?: return null
    val now = Instant.fromEpochMilliseconds(input.nowMillis)
    val progress = info.subscriptionProgress(now) ?: return tvSubscribeUndatedPlayTarget(info, now)
    val early = tvSubscribeEarlyIds(input)
    val local = tvSubscribeLocalOf(input.downloads)
    fun playable(index: Int): Boolean {
        val id = progress.mains.getOrNull(index)?.episodeInfo?.episodeId ?: return false
        return tvSubscribeCanPlay(id, aired = index <= progress.airedIndex, local = id in local.completed || id in local.downloading, early = early)
    }
    val next = info.progressInfo.takeIf { it.continueWatchingStatus !is ContinueWatchingStatus.Watched }?.nextEpisodeIdToPlay
        ?.let { id -> progress.mains.indexOfFirst { it.episodeInfo.episodeId == id } }
        ?.takeIf(::playable)
    val index = next ?: (progress.watchedIndex + 1 downTo 0).firstOrNull(::playable) ?: return tvSubscribeUndatedPlayTarget(info, now)
    val episode = progress.mains[index]
    return TvSubscribePlay(episode.episodeInfo.episodeId, episode.episodeInfo.sort.toString())
}

/**
 * 开播了 ([hasPremiered]) 而正片一集都没写播出日期 ([tvSubscribeHasDatedMainEpisodes] 为 false) 的番播哪一集: 没写日期的正片, 没有正片的挑特别篇;
 * 接着看的那集 (收藏进度给的), 没有就第一集没看过的, 都看过了最后一集. 这类订阅不会自动下载 (订阅详情里有提醒), 播放在线找资源.
 */
private fun tvSubscribeUndatedPlayTarget(info: SubjectCollectionInfo, now: Instant): TvSubscribePlay? {
    if (info.tvSubscribeHasDatedMainEpisodes() != false || !info.hasPremiered(now)) return null
    val mains = info.episodes.filter { it.isMainStory() }
    val candidates = mains.ifEmpty { info.episodes.filter { it.episodeInfo.type in TV_SUBSCRIBE_SPECIAL_TYPES } }
        .sortedBy { it.episodeInfo.sort }
    val episode = candidates.firstOrNull { it.episodeInfo.episodeId == info.progressInfo.nextEpisodeIdToPlay }
        ?: candidates.firstOrNull { it.collectionType != UnifiedCollectionType.DONE && it.collectionType != UnifiedCollectionType.DROPPED }
        ?: candidates.lastOrNull()
        ?: return null
    return TvSubscribePlay(episode.episodeInfo.episodeId, episode.episodeInfo.sort.toString(), special = mains.isEmpty())
}

/** 只有特别篇的番播放键挑的分集类型 */
private val TV_SUBSCRIBE_SPECIAL_TYPES = setOf(EpisodeType.SP, EpisodeType.OVA, EpisodeType.OAD)

/**
 * 播放键上的字: 「播放第 N 集」, 特别篇「播放 SP1」; 没有能播的: 开播了而本地没有能播的集 (分集还没取到) 写「暂无剧集信息」,
 * 其余 (有写了日期的正片、都还没播) 写「尚未开播」.
 */
internal fun tvSubscribePlayLabel(input: TvSubscribeHeroInput?, play: TvSubscribePlay?, texts: TvSubscribeHeroTexts): String {
    if (play != null) return tvFill(if (play.special) texts.playSpecial else texts.play, play.sort)
    val info = input?.info ?: return texts.notAiredYet
    val premiered = info.tvSubscribeHasDatedMainEpisodes() != true && info.hasPremiered(Instant.fromEpochMilliseconds(input.nowMillis))
    return if (premiered) texts.noEpisodes else texts.notAiredYet
}

/** 某集放送的日子: 几月几日（周几）, 知道准确时刻的加几点 (本机时区); 只知道日期的按日本那天 */
internal fun tvSubscribeDate(air: EpisodeAirTime, zone: TimeZone, texts: TvSubscribeHeroTexts): String {
    val local = air.instant.toLocalDateTime(if (air.exact) zone else UTC9)
    val day = tvFill(texts.date, local.month.ordinal + 1, local.day, texts.weekdays[local.dayOfWeek.ordinal])
    return if (air.exact) day + " " + tvSubscribeClock(local.hour, local.minute) else day
}

internal fun tvSubscribeClock(hour: Int, minute: Int): String = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

/** 关键字写几个, 多的写「等 N 个」 */
private const val TV_SUBSCRIBE_KEYWORDS_SHOWN = 3

/** 版本名去掉番名后两头要去的字 (空白、分隔符) */
private val TV_SUBSCRIBE_LABEL_TRIM = charArrayOf(' ', '\u3000', '·', '-', '/', '|', '_', '：', ':')
private val TV_SUBSCRIBE_SPACES = Regex("\\s+")

/** 下一集与上一集差这么多算每周更新 */
private val TV_SUBSCRIBE_WEEKLY_MIN = 6.days
private val TV_SUBSCRIBE_WEEKLY_MAX = 8.days
